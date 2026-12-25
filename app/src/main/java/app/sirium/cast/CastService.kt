package app.sirium.cast

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.sirium.MainActivity
import app.sirium.R
import app.sirium.SiriumApp
import app.sirium.app
import app.sirium.playback.CastPhase
import app.sirium.playback.CastState
import app.sirium.playback.SessionHold
import app.sirium.upnp.Renderer
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Captures what this phone plays and has the speaker play it instead. */
class CastService : LifecycleService() {
    private val session by lazy { SessionHold(this) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    @Suppress("DEPRECATION")
    private val wifiLock by lazy {
        getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "sirium:cast")
    }
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sirium:cast")
    }
    private var projection: MediaProjection? = null
    private var recorder: AudioRecord? = null
    private var server: WavStreamServer? = null
    private var renderer: Renderer? = null
    private var phoneVolume: Int? = null
    private var job: Job? = null
    private var problem = ""

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val consent = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_CONSENT, Intent::class.java) }
        if (intent?.action == ACTION_STOP || consent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (job != null) return START_NOT_STICKY
        startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        app.cast.value = CastState(CastPhase.STARTING)
        job = lifecycleScope.launch {
            try {
                cast(consent)
            } catch (e: IOException) {
                problem = e.message ?: "Casting failed"
            } catch (e: SecurityException) {
                problem = "Android did not allow the capture"
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private suspend fun cast(consent: Intent) {
        val wifi = app.speaker.wifi.value ?: throw IOException("This phone is not on Wi-Fi")
        val speakerIp = app.speaker.selected?.ip ?: throw IOException("No speaker selected")
        session.start()
        wifiLock.acquire()
        wakeLock.acquire(12 * 60 * 60 * 1000L)

        val granted = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent)
            ?: throw IOException("Android did not allow the capture")
        projection = granted
        granted.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf() // ended from the status bar
        }, Handler(Looper.getMainLooper()))

        val recorder = record(granted).also { recorder = it }
        val server = withContext(Dispatchers.IO) { WavStreamServer(wifi.ip, speakerIp, SAMPLE_RATE) }.also { server = it }
        // The sound should come from the speaker, not from both
        phoneVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        recorder.startRecording()
        val pump = lifecycleScope.launch(Dispatchers.IO) { pump(recorder, server) }

        val renderer = Renderer(speakerIp, wifi).also { renderer = it }
        withContext(Dispatchers.IO) { renderer.play(server.url, "Audio from this phone", "audio/wav") }

        var missing = 0
        var everConnected = false
        while (pump.isActive) {
            delay(500)
            // Outside this app Android insists that the volume keys mean the phone while it plays something
            if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            if (server.connected) {
                if (!everConnected) app.cast.value = CastState(CastPhase.PLAYING)
                everConnected = true
                missing = 0
            } else if (++missing > if (everConnected) 8 else 30) {
                throw IOException(if (everConnected) "The speaker stopped listening" else "The speaker did not start playing")
            }
        }
        throw IOException("Android stopped the capture")
    }

    @SuppressLint("MissingPermission") // the screen asks before starting this service
    private fun record(projection: MediaProjection): AudioRecord {
        val capture = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val format = AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
        val r = try {
            AudioRecord.Builder().setAudioFormat(format).setBufferSizeInBytes(CHUNK * 10)
                .setAudioPlaybackCaptureConfig(capture).build()
        } catch (e: UnsupportedOperationException) {
            throw IOException("This phone cannot capture its sound", e)
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) throw IOException("This phone cannot capture its sound")
        return r
    }

    private fun pump(recorder: AudioRecord, server: WavStreamServer) {
        var silentChunks = 0
        while (job?.isActive == true) {
            val pcm = ByteArray(CHUNK)
            val n = recorder.read(pcm, 0, CHUNK, AudioRecord.READ_BLOCKING)
            if (n <= 0) return
            server.write(if (n == CHUNK) pcm else pcm.copyOf(n))
            silentChunks = if (pcm.any { it != 0.toByte() }) 0 else silentChunks + 1
            if (silentChunks % 50 == 0) { // once a second while silent, and right after any sound
                val blocked = silentChunks >= 300 && audio.isMusicActive
                app.cast.value.let { if (it.phase == CastPhase.PLAYING && it.blockedApp != blocked) app.cast.value = it.copy(blockedApp = blocked) }
            }
        }
    }

    override fun onDestroy() {
        job?.cancel()
        phoneVolume?.let { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
        val (r, s, u) = Triple(recorder, server, renderer)
        runCatching { r?.stop() }
        projection?.stop()
        app.scope.launch(Dispatchers.IO) {
            if (s?.connected == true) runCatching { u?.stop() }
            s?.close()
            r?.release()
        }
        if (wifiLock.isHeld) wifiLock.release()
        if (wakeLock.isHeld) wakeLock.release()
        session.stop()
        app.cast.value = if (problem.isEmpty()) CastState() else CastState(CastPhase.PROBLEM, problem)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2, Intent(this, CastService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, SiriumApp.CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_phone_audio)
            .setContentTitle("Playing this phone's sound on the speaker")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        private const val SAMPLE_RATE = 48_000
        private const val CHUNK = SAMPLE_RATE / 50 * 4 // 20 ms
        private const val NOTIFICATION_ID = 11
        private const val ACTION_STOP = "app.sirium.CAST_STOP"
        private const val EXTRA_CONSENT = "consent"

        fun start(context: Context, consent: Intent) =
            ContextCompat.startForegroundService(context, Intent(context, CastService::class.java).putExtra(EXTRA_CONSENT, consent))

        fun stop(context: Context) { context.stopService(Intent(context, CastService::class.java)) }
    }
}

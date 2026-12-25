package app.sirium.airplay

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.sirium.MainActivity
import app.sirium.R
import app.sirium.SiriumApp
import app.sirium.app
import app.sirium.playback.SessionHold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps the AirPlay bridge alive while the switch is on, also with the screen off. */
class AirPlayService : LifecycleService() {
    private val multicast by lazy {
        getSystemService(WifiManager::class.java).createMulticastLock("sirium:airplay").apply { setReferenceCounted(false) }
    }
    @Suppress("DEPRECATION") // its replacement only works while the screen is on
    private val fullWifi by lazy {
        getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "sirium:airplay")
            .apply { setReferenceCounted(false) }
    }
    private val awake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sirium:airplay")
            .apply { setReferenceCounted(false) }
    }
    private val session by lazy { SessionHold(this) }
    private var running = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_OFF) {
            app.setAirPlay(false)
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification(app.airPlay.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: IllegalStateException) { // not allowed from the background; opening the app starts it again
            Log.w("AirPlayService", "Could not start in the background")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            multicast.acquire()
            lifecycleScope.launch {
                val speaker = app.prefs.speaker.map { it?.ip }.distinctUntilChanged()
                combine(speaker, app.speaker.wifi) { ip, wifi -> ip to wifi }.distinctUntilChanged()
                    .collectLatest { (ip, wifi) -> app.airPlay.run(wifi, ip) }
            }
            lifecycleScope.launch {
                app.airPlay.state.map { it.active }.distinctUntilChanged().collect(::holdAwake)
            }
            lifecycleScope.launch {
                app.airPlay.state.map { notification(it) to (it.phase to it.problem) }.distinctUntilChanged { a, b -> a.second == b.second }
                    .collect { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, it.first) }
            }
        }
        return START_STICKY
    }

    private fun holdAwake(active: Boolean) {
        if (active) {
            fullWifi.acquire()
            awake.acquire(12 * 60 * 60 * 1000L)
            session.start()
        } else {
            if (fullWifi.isHeld) fullWifi.release()
            if (awake.isHeld) awake.release()
            session.stop()
        }
    }

    override fun onDestroy() {
        if (running) {
            holdAwake(false)
            multicast.release()
        }
        super.onDestroy()
        val bridge = app.airPlay
        app.scope.launch(Dispatchers.Main) { bridge.off() }
    }

    private fun notification(state: AirPlayState): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val off = PendingIntent.getService(this, 1, Intent(this, AirPlayService::class.java).setAction(ACTION_OFF), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, SiriumApp.CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_airplay)
            .setContentTitle(state.summary)
            .setContentText(state.problem.ifEmpty { "This phone forwards AirPlay to the speaker" })
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Turn off", off).build())
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 10
        private const val ACTION_OFF = "app.sirium.AIRPLAY_OFF"

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, AirPlayService::class.java))
            } catch (e: IllegalStateException) {
                Log.w("AirPlayService", "Android refused a background start")
            }
        }

        fun stop(context: Context) { context.stopService(Intent(context, AirPlayService::class.java)) }
    }
}

val AirPlayState.summary get() = when (phase) {
    AirPlayPhase.OFF -> "AirPlay is off"
    AirPlayPhase.STARTING -> "Starting AirPlay…"
    AirPlayPhase.READY -> "AirPlay is ready"
    AirPlayPhase.CONNECTED -> "An Apple device is connected"
    AirPlayPhase.PLAYING -> "Playing over AirPlay"
    AirPlayPhase.PROBLEM -> "AirPlay has a problem"
}

/** Brings AirPlay back after a restart of the phone or an app update, if it was on. */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        context.app.scope.launch { try { context.app.startAirPlayIfWanted() } finally { pending.finish() } }
    }
}

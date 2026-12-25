package app.sirium.playback

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import app.sirium.MainActivity
import app.sirium.R
import app.sirium.app
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Puts the speaker in Android's media controls: notification, lock screen and volume keys. */
@OptIn(UnstableApi::class)
class SpeakerService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: SpeakerPlayer
    private lateinit var session: MediaSession

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_speaker) })
        player = SpeakerPlayer(app)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setCallback(VolumeButtons()).setSessionActivity(open).build()
        app.speaker.hold()
        scope.launch {
            app.playback.map { it.origin == Origin.CAST }.distinctUntilChanged()
                .collect { session.setMediaButtonPreferences(if (it) listOf(quieter, louder) else emptyList()) }
        }
        scope.launch {
            val volume = app.speaker.state.map { Triple(it.volume, it.muted, it.name) }.distinctUntilChanged()
            combine(app.playback, app.artwork, volume) { _, _, _ -> }.collect { player.refresh() }
        }
    }

    /**
     * Android keeps the volume keys for the phone while the phone itself plays something, which is
     * always so when casting. These buttons in the media controls take their place then.
     */
    private val quieter = volumeButton("Quieter", CommandButton.ICON_VOLUME_DOWN, CommandButton.SLOT_BACK)
    private val louder = volumeButton("Louder", CommandButton.ICON_VOLUME_UP, CommandButton.SLOT_FORWARD)

    private fun volumeButton(label: String, icon: Int, slot: Int) = CommandButton.Builder(icon)
        .setDisplayName(label).setSessionCommand(SessionCommand(label, Bundle.EMPTY)).setSlots(slot).build()

    private inner class VolumeButtons : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(quieter.sessionCommand!!).add(louder.sessionCommand!!).build(),
            ).build()

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            app.speaker.changeVolume(if (customCommand == louder.sessionCommand) VOLUME_STEP else -VOLUME_STEP)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session.takeIf { controllerInfo.packageName == packageName || controllerInfo.isTrusted }

    override fun onDestroy() {
        scope.cancel()
        app.speaker.release()
        session.release()
        player.release()
        super.onDestroy()
    }
}

/** Keeps [SpeakerService] running while a screen or another service needs it. */
class SessionHold(private val context: Context) {
    private var controller: ListenableFuture<MediaController>? = null

    fun start() {
        if (controller != null) return
        controller = MediaController.Builder(context, SessionToken(context, ComponentName(context, SpeakerService::class.java))).buildAsync()
    }

    fun stop() {
        controller?.let(MediaController::releaseFuture)
        controller = null
    }
}

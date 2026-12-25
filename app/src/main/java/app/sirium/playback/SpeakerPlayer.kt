package app.sirium.playback

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import app.sirium.SiriumApp
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Presents the speaker to Android as a remote player, which is what makes the volume keys work. */
@UnstableApi
class SpeakerPlayer(private val app: SiriumApp) : SimpleBasePlayer(Looper.getMainLooper()) {

    fun refresh() = invalidateState()

    override fun getState(): State {
        val p = app.playback.value
        val speaker = app.speaker.state.value
        val commands = Player.Commands.Builder().addAll(
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA, Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_DEVICE_VOLUME, Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
            Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS, Player.COMMAND_RELEASE,
        )
            .addIf(Player.COMMAND_PLAY_PAUSE, p.canPlayPause || p.canStop)
            .addIf(Player.COMMAND_STOP, p.canPlayPause || p.canStop)
            .addIf(Player.COMMAND_SEEK_TO_NEXT, p.canNext)
            .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, p.canPrevious)
            .addIf(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, p.canSeek)
            .build()
        val state = State.Builder()
            .setAvailableCommands(commands)
            .setDeviceInfo(DEVICE)
            .setDeviceVolume(speaker.volume)
            .setIsDeviceMuted(speaker.muted)
        if (p.origin == Origin.IDLE) return state.setPlaybackState(Player.STATE_IDLE).build()

        val metadata = MediaMetadata.Builder()
            .setTitle(p.title.ifEmpty { p.origin.label })
            .setArtist(p.artist.ifEmpty { speaker.name })
            .setAlbumTitle(p.album.ifEmpty { null })
            .apply { app.artwork.value?.let { setArtworkData(it.jpeg, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
            .build()
        val item = MediaItemData.Builder(p.origin to p.title)
            .setMediaItem(MediaItem.Builder().setMediaId(p.origin.name).setMediaMetadata(metadata).build())
            .setMediaMetadata(metadata)
            .setDurationUs(if (p.durationMs > 0) p.durationMs * 1000 else C.TIME_UNSET)
            .setIsSeekable(p.canSeek)
            .build()
        return state
            .setPlaybackState(Player.STATE_READY)
            .setPlayWhenReady(p.playing, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            .setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(
                if (p.playing) PositionSupplier.getExtrapolating(p.positionMs, 1f) else PositionSupplier.getConstant(p.positionMs),
            )
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean) = done { app.controls.setPlaying(playWhenReady) }
    override fun handleStop() = done { app.controls.stop() }
    override fun handleRelease() = done { }
    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int) = done { app.speaker.setVolume(deviceVolume) }
    override fun handleIncreaseDeviceVolume(flags: Int) = done { app.speaker.changeVolume(VOLUME_STEP) }
    override fun handleDecreaseDeviceVolume(flags: Int) = done { app.speaker.changeVolume(-VOLUME_STEP) }
    override fun handleSetDeviceMuted(muted: Boolean, flags: Int) = done { app.speaker.setMuted(muted) }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = done {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT -> app.controls.next()
            Player.COMMAND_SEEK_TO_PREVIOUS -> app.controls.previous()
            else -> if (positionMs != C.TIME_UNSET) app.speaker.seek(positionMs)
        }
    }

    private inline fun done(block: () -> Unit): ListenableFuture<*> { block(); return Futures.immediateVoidFuture() }

    companion object {
        private val DEVICE = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(100).build()
    }
}

val Origin.label get() = when (this) {
    Origin.IDLE -> "Nothing playing"
    Origin.AIRPLAY -> "AirPlay"
    Origin.CAST -> "This phone"
    Origin.SPOTIFY -> "Spotify"
    Origin.BLUETOOTH -> "Bluetooth"
    Origin.EXTERNAL -> "Wired or Bluetooth input"
    Origin.ALEXA -> "Alexa"
    Origin.STREAM -> "Stream"
}

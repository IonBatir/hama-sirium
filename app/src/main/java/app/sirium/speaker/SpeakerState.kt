package app.sirium.speaker

import app.sirium.protocol.Channel
import app.sirium.protocol.LuciPacket
import app.sirium.protocol.Mid
import app.sirium.protocol.NowPlayingParser
import app.sirium.protocol.PlayState
import app.sirium.protocol.Source

enum class Link { CONNECTING, ONLINE, OFFLINE, NO_WIFI }

data class SpeakerState(
    val ip: String = "",
    val name: String = "",
    val link: Link = Link.CONNECTING,
    val model: String = "",
    val firmware: String = "",
    val rssi: Int? = null,
    val volume: Int = 0,
    val muted: Boolean = false,
    val source: Source = Source.NONE,
    val playState: PlayState = PlayState.IDLE,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artUrl: String = "",
    val playUrl: String = "",
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val canSeek: Boolean = false,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val channel: Channel = Channel.STEREO,
    val speechTone: Boolean? = null,
) {
    /** The state after a message from the speaker. Unknown or malformed messages change nothing. */
    fun apply(packet: LuciPacket): SpeakerState {
        if (packet.unavailable) return this
        val text = packet.text
        return when (packet.mid) {
            Mid.VOLUME -> text.toDoubleOrNull()?.toInt()?.coerceIn(0, 100)
                ?.let { copy(volume = it, muted = muted && it == volume) } ?: this
            Mid.MUTE -> when {
                text == "1" || text.uppercase().endsWith("ON") -> copy(muted = true)
                text == "0" || "OFF" in text.uppercase() -> copy(muted = false)
                else -> this
            }
            Mid.SOURCE, Mid.NEW_SOURCE -> text.toIntOrNull()?.let { copy(source = Source.of(it)) } ?: this
            Mid.PLAY_STATE -> text.toIntOrNull()?.let { copy(playState = PlayState.of(it)) } ?: this
            Mid.PLAY_TIME -> text.toDoubleOrNull()?.let { copy(positionMs = it.toLong().coerceAtLeast(0)) } ?: this
            // Not SCENE_NAME: Wi-Fi setup changes only the device name and leaves the old scene name.
            Mid.DEVICE_NAME -> if (text.isEmpty()) this else copy(name = text)
            Mid.RSSI -> copy(rssi = text.split(',').firstNotNullOfOrNull { it.trim().toIntOrNull() } ?: rssi)
            Mid.SPEECH_TONE -> when (text.substringAfterLast(':').trim()) {
                "1" -> copy(speechTone = true)
                "0" -> copy(speechTone = false)
                else -> this
            }
            Mid.ENV_READ -> if (text.startsWith("Model:", true)) copy(model = text.substringAfter(':').trim()) else this
            Mid.NOW_PLAYING -> NowPlayingParser.parse(text)?.let {
                copy(
                    title = it.title, artist = it.artist, album = it.album, artUrl = it.artUrl, playUrl = it.playUrl,
                    source = it.source?.let(Source::of) ?: source,
                    playState = it.playState?.let(PlayState::of) ?: playState,
                    durationMs = it.durationMs, canSeek = it.canSeek, canPrevious = it.canPrevious, canNext = it.canNext,
                    positionMs = if (it.title != title) 0 else positionMs,
                )
            } ?: this
            else -> this
        }
    }
}

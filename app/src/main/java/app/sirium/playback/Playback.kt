package app.sirium.playback

import app.sirium.airplay.AirPlayPhase
import app.sirium.airplay.AirPlayState
import app.sirium.protocol.PlayState
import app.sirium.protocol.Source
import app.sirium.speaker.Link
import app.sirium.speaker.SpeakerState

enum class CastPhase { OFF, STARTING, PLAYING, PROBLEM }
data class CastState(
    val phase: CastPhase = CastPhase.OFF,
    val problem: String = "",
    /** Something is playing, but Android hands us silence: that app forbids capture. */
    val blockedApp: Boolean = false,
) {
    val active get() = phase == CastPhase.STARTING || phase == CastPhase.PLAYING
}

enum class Origin { IDLE, AIRPLAY, CAST, SPOTIFY, BLUETOOTH, EXTERNAL, ALEXA, STREAM }

/** The one thing the speaker is doing, whichever part of the system knows about it. */
data class Playback(
    val origin: Origin = Origin.IDLE,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val canPlayPause: Boolean = false,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val canSeek: Boolean = false,
    val canStop: Boolean = false,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    /** Where to load the cover from: a file path or an address. */
    val artSource: String = "",
    val artVersion: Int = 0,
)

fun playbackOf(speaker: SpeakerState, airplay: AirPlayState, cast: CastState): Playback {
    if (cast.active) return Playback(Origin.CAST, playing = cast.phase == CastPhase.PLAYING, canStop = true)
    if (speaker.link != Link.ONLINE && !airplay.active) return Playback()
    // Spotify or Bluetooth can take the speaker over while a sender is still connected
    val takenOver = speaker.playState == PlayState.PLAYING &&
        speaker.source in setOf(Source.SPOTIFY, Source.BLUETOOTH, Source.ALEXA)
    if (airplay.active && !takenOver) return Playback(
        Origin.AIRPLAY, airplay.title, airplay.artist, airplay.album,
        playing = airplay.phase == AirPlayPhase.PLAYING && speaker.playState != PlayState.PAUSED,
        canPlayPause = true, canPrevious = true, canNext = true,
        artSource = airplay.artPath, artVersion = airplay.artVersion,
    )
    val origin = when (speaker.source) {
        Source.SPOTIFY -> Origin.SPOTIFY
        Source.BLUETOOTH -> Origin.BLUETOOTH
        Source.EXTERNAL -> Origin.EXTERNAL
        Source.ALEXA -> Origin.ALEXA
        Source.NONE -> Origin.IDLE
        else -> Origin.STREAM
    }
    val stopped = speaker.playState == PlayState.STOPPED || speaker.playState == PlayState.IDLE
    // The speaker keeps the last track after stopping; showing it as current would be misleading
    if (origin == Origin.IDLE || (stopped && origin != Origin.SPOTIFY)) return Playback()
    // It reports "playing" for external input even when nothing is, and cannot control it
    if (origin == Origin.EXTERNAL || origin == Origin.ALEXA) return Playback(origin)
    return Playback(
        origin, speaker.title, speaker.artist, speaker.album,
        playing = speaker.playState == PlayState.PLAYING,
        canPlayPause = true,
        canPrevious = speaker.canPrevious || origin == Origin.SPOTIFY,
        canNext = speaker.canNext || origin == Origin.SPOTIFY,
        canSeek = speaker.canSeek && speaker.durationMs > 0,
        durationMs = speaker.durationMs, positionMs = speaker.positionMs,
        artSource = speaker.artUrl,
    )
}

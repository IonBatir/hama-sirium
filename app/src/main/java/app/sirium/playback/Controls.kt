package app.sirium.playback

import app.sirium.SiriumApp

/** How far one press of a volume key goes, out of 100. */
const val VOLUME_STEP = 3

/** Sends play, pause and skip to whoever controls the current sound. */
class Controls(private val app: SiriumApp) {
    private val now get() = app.playback.value

    fun setPlaying(play: Boolean) {
        if (now.origin != Origin.CAST) app.speaker.transport(if (play) "RESUME" else "PAUSE")
        else if (!play) app.stopCast()
    }

    fun toggle() = setPlaying(!now.playing)
    fun next() = skip("NEXT")
    fun previous() = skip("PREV")
    fun stop() = setPlaying(false)

    private fun skip(command: String) { if (now.origin != Origin.CAST) app.speaker.transport(command) }
}

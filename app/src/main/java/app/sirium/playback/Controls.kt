package app.sirium.playback

import app.sirium.SiriumApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** How far one press of a volume key goes, out of 100. */
const val VOLUME_STEP = 3

/** Sends play, pause and skip to whoever controls the current sound. */
class Controls(private val app: SiriumApp) {
    private val now get() = app.playback.value

    fun setPlaying(play: Boolean) {
        when (now.origin) {
            Origin.CAST -> if (!play) app.stopCast()
            Origin.AIRPLAY -> app.scope.launchIo { app.airPlay.remote(if (play) "play" else "pause") }
            else -> app.speaker.transport(if (play) "RESUME" else "PAUSE")
        }
    }

    fun toggle() = setPlaying(!now.playing)

    fun next() = skip("nextitem", "NEXT")
    fun previous() = skip("previtem", "PREV")

    private fun skip(airPlay: String, speaker: String) {
        when (now.origin) {
            Origin.CAST -> Unit
            Origin.AIRPLAY -> app.scope.launchIo { app.airPlay.remote(airPlay) }
            else -> app.speaker.transport(speaker)
        }
    }

    fun stop() {
        if (now.origin == Origin.CAST) app.stopCast() else setPlaying(false)
    }

    private fun CoroutineScope.launchIo(block: () -> Unit) = launch(Dispatchers.IO) { block() }
}

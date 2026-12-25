package app.sirium.speaker

import app.sirium.protocol.LuciCommand
import app.sirium.protocol.LuciPacket
import app.sirium.protocol.Mid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A pretend speaker, so that the app can be tried without one. Nothing leaves the phone. */
class DemoSpeaker(private val onLink: (Link) -> Unit, private val onPacket: (LuciPacket) -> Unit) : SpeakerLink {
    private val songs = listOf(
        Triple("Harbour Lights", "The Paper Boats", 214), Triple("Slow Train North", "Mara Lind", 187),
        Triple("Glass Garden", "Otto & The Weather", 243),
    )
    private var song = 0
    private var position = 41_000L
    private var playing = true
    private var volume = 32
    private var job: Job? = null

    override fun start(scope: CoroutineScope) {
        job = scope.launch {
            onLink(Link.CONNECTING)
            delay(600)
            onLink(Link.ONLINE)
            push(Mid.ENV_READ, "Model:Demo")
            push(Mid.VOLUME, "$volume")
            push(Mid.RSSI, "-52,-50")
            push(Mid.SPEECH_TONE, "1")
            pushSong()
            while (true) {
                delay(1000)
                if (!playing) continue
                position += 1000
                if (position > songs[song].third * 1000L) skip(1) else push(Mid.PLAY_TIME, "$position")
            }
        }
    }

    override fun stop() { job?.cancel() }
    override fun retryNow() = Unit

    override fun send(mid: Int, payload: String, command: LuciCommand): Boolean {
        when (mid) {
            Mid.VOLUME -> payload.toIntOrNull()?.let { volume = it; push(mid, payload) }
            Mid.MUTE -> push(mid, if (payload == "MUTEON") "MUTEON" else "MUTEOFF")
            Mid.DEVICE_NAME, Mid.SPEECH_TONE -> if (payload.isNotEmpty()) push(mid, payload)
            Mid.PLAY_CONTROL -> when {
                payload == "PAUSE" -> { playing = false; push(Mid.PLAY_STATE, "2") }
                payload == "RESUME" -> { playing = true; push(Mid.PLAY_STATE, "0") }
                payload == "NEXT" -> skip(1)
                payload == "PREV" -> skip(-1)
                payload.startsWith("SEEK:") -> { position = payload.drop(5).toLong(); push(Mid.PLAY_TIME, "$position") }
            }
        }
        return true
    }

    private fun skip(by: Int) {
        song = (song + by).mod(songs.size)
        position = 0
        pushSong()
        push(Mid.PLAY_TIME, "0")
    }

    private fun pushSong() {
        val (title, artist, seconds) = songs[song]
        push(
            Mid.NOW_PLAYING,
            """{"CMD ID":3,"Window CONTENTS":{"TrackName":"$title","Artist":"$artist","Album":"Demo","Current Source":4,
            "PlayState":${if (playing) 0 else 2},"TotalTime":${seconds * 1000},"Seek":true,"Prev":true,"Next":true}}""",
        )
        push(Mid.PLAY_TIME, "$position")
    }

    private fun push(mid: Int, text: String) = onPacket(LuciPacket(mid, 2, 0, text))
}

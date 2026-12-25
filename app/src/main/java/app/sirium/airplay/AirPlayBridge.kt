package app.sirium.airplay

import android.content.Context
import app.sirium.speaker.Wifi
import app.sirium.upnp.Renderer
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * Runs AirConnect's airupnp (built by android/bridge/build.sh) as a child process. It announces the
 * speaker over AirPlay and forwards the audio to it. If this app dies, the closed input pipe ends it.
 */
class AirPlayBridge(private val context: Context) {
    private val _state = MutableStateFlow(AirPlayState())
    val state: StateFlow<AirPlayState> = _state
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    @Volatile private var process: Process? = null

    /** Keeps the bridge running for this speaker until cancelled. */
    suspend fun run(wifi: Wifi?, speakerIp: String?) {
        if (wifi == null || speakerIp == null) {
            _state.value = AirPlayState(
                AirPlayPhase.PROBLEM, problem = if (wifi == null) "This phone is not on Wi-Fi" else "No speaker selected",
            )
            awaitCancellation()
        }
        var failures = 0
        while (true) {
            _state.value = AirPlayState(AirPlayPhase.STARTING)
            val started = System.nanoTime()
            val reason = runOnce(wifi, speakerIp)
            failures = if (System.nanoTime() - started > 60_000_000_000) 0 else failures + 1
            addLog("Bridge ended: $reason")
            _state.value = AirPlayState(AirPlayPhase.PROBLEM, problem = "AirPlay stopped. Restarting…")
            delay(minOf(30_000L, 1000L shl minOf(failures, 5)))
        }
    }

    fun off() { _state.value = AirPlayState() }

    private suspend fun runOnce(wifi: Wifi, speakerIp: String): String = coroutineScope {
        val url = withContext(Dispatchers.IO) { Renderer(speakerIp, wifi).descriptionUrl() }
        val command = listOf(
            File(context.applicationInfo.nativeLibraryDir, "libairupnp.so").path,
            "-b", wifi.ip, "-N", "%s", "-c", "wav",
            "-x", File(context.filesDir, "airupnp.xml").path, "-d", "all=info",
        )
        val p = try {
            withContext(Dispatchers.IO) {
                ProcessBuilder(command).redirectErrorStream(true).directory(context.filesDir).apply {
                    environment()["AIRUPNP_PLAYER_URL"] = url
                    environment()["AIRUPNP_ARTWORK_DIR"] = context.cacheDir.path
                }.start()
            }
        } catch (e: IOException) {
            return@coroutineScope e.message ?: "could not start"
        }
        process = p
        val watchdog = launch {
            delay(45_000)
            _state.update { if (it.phase == AirPlayPhase.STARTING) it.copy(phase = AirPlayPhase.PROBLEM, problem = "The speaker is not answering. Still trying…") else it }
        }
        // The read cannot be interrupted, so cancellation closes the process instead.
        val closer = launch(Dispatchers.IO) {
            try { awaitCancellation() } finally { stop(p) }
        }
        try {
            withContext(Dispatchers.IO) {
                try {
                    p.inputStream.bufferedReader().forEachLine(::onLine)
                } catch (e: IOException) {
                    // process closed
                }
            }
            "exit code ${runInterruptible(Dispatchers.IO) { p.waitFor() }}"
        } finally {
            process = null
            watchdog.cancel()
            closer.cancel()
        }
    }

    private fun onLine(line: String) {
        if (line.startsWith("@")) _state.update { it.apply(line) }
        else if (line.isNotBlank() && "device is NULL" !in line) addLog(line)
    }

    private fun addLog(line: String) = _log.update { (it + line.take(300)).takeLast(300) }

    private fun stop(p: Process) {
        // A clean exit withdraws the AirPlay announcement
        runCatching { p.outputStream.run { write("exit\n".toByteArray()); flush() } }
        if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroyForcibly()
    }

    /** Ask the iPhone or Mac to do something: play, pause, nextitem, previtem. */
    fun remote(command: String) {
        runCatching { process?.outputStream?.run { write("remote $command\n".toByteArray()); flush() } }
    }
}

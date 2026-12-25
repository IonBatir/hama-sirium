package app.sirium.speaker

import app.sirium.protocol.LuciCodec
import app.sirium.protocol.LuciCommand
import app.sirium.protocol.LuciDecoder
import app.sirium.protocol.LuciPacket
import app.sirium.protocol.Mid
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/** A session with a speaker, real or simulated. */
interface SpeakerLink {
    fun start(scope: CoroutineScope)
    fun stop()

    /** Skip the current back-off, e.g. when the app comes to the front. */
    fun retryNow()

    /** Blocking; call from a background thread. False when the speaker is not connected. */
    fun send(mid: Int, payload: String = "", command: LuciCommand = LuciCommand.SET): Boolean
}

/**
 * Keeps one LUCI session (TCP 7777) open and reconnects as needed. The speaker's Wi-Fi sometimes
 * ignores the first attempts, so it only counts as offline after several failures.
 */
class SpeakerConnection(
    private val host: String,
    private val port: Int,
    private val newSocket: () -> Socket,
    private val onLink: (Link) -> Unit,
    private val onPacket: (LuciPacket) -> Unit,
    private val timing: Timing = Timing(),
) : SpeakerLink {
    data class Timing(
        val connectTimeoutMs: Int = 4000,
        val retryDelaysMs: List<Long> = listOf(500, 1000, 2000, 5000, 10_000, 15_000),
        // A speaker that is switched off says nothing, so only unanswered questions reveal it.
        // Two may go unanswered before the session is dropped.
        val heartbeatAfterMs: Long = 4_000,
        val deadAfterMs: Long = 12_000,
        val readTimeoutMs: Int = 1000,
        val settleMs: Long = 300,
    )

    private val lock = Any()
    private var socket: Socket? = null
    private val retryNow = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null

    override fun start(scope: CoroutineScope) {
        job = scope.launch(Dispatchers.IO) {
            try {
                run()
            } finally {
                send(Mid.DEREGISTER)
                closeSocket()
            }
        }
    }

    override fun stop() {
        job?.cancel()
        // Unblocks a pending read; the job's finally block tidies up the rest.
        Thread { send(Mid.DEREGISTER); closeSocket() }.start()
    }

    override fun retryNow() { retryNow.trySend(Unit) }

    private suspend fun run() {
        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            if (open()) {
                failures = 0
                onLink(Link.ONLINE)
                session()
                closeSocket()
            } else {
                failures++
            }
            onLink(if (failures >= FAILURES_BEFORE_OFFLINE) Link.OFFLINE else Link.CONNECTING)
            val wait = timing.retryDelaysMs[minOf(failures, timing.retryDelaysMs.lastIndex)]
            withTimeoutOrNull(wait) { retryNow.receive() }
        }
    }

    private suspend fun open(): Boolean {
        val s = newSocket()
        return try {
            runInterruptible { s.connect(InetSocketAddress(host, port), timing.connectTimeoutMs) }
            s.tcpNoDelay = true
            s.keepAlive = true
            s.soTimeout = timing.readTimeoutMs
            synchronized(lock) { socket = s }
            send(Mid.REGISTER, "${s.localAddress.hostAddress},3333")
        } catch (e: IOException) {
            s.close()
            false
        }
    }

    private suspend fun session() {
        val s = synchronized(lock) { socket } ?: return
        val sync = CoroutineScope(currentCoroutineContext()).launch { initialSync() }
        val decoder = LuciDecoder()
        val chunk = ByteArray(8192)
        var lastHeard = now()
        var lastPing = lastHeard
        try {
            val input = s.getInputStream()
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = try {
                    input.read(chunk)
                } catch (e: SocketTimeoutException) {
                    if (now() - lastHeard > timing.deadAfterMs) return
                    if (now() - maxOf(lastHeard, lastPing) > timing.heartbeatAfterMs) {
                        lastPing = now()
                        send(Mid.VOLUME, command = LuciCommand.GET)
                    }
                    continue
                }
                if (n < 0) return
                lastHeard = now()
                decoder.feed(chunk, n).forEach(onPacket)
            }
        } catch (e: IOException) {
            return
        } finally {
            sync.cancel()
        }
    }

    private suspend fun initialSync() {
        delay(timing.settleMs) // queries sent while it still handles MID 3 are dropped
        for ((mid, payload) in SYNC_QUERIES) {
            send(mid, payload, LuciCommand.GET)
            delay(80)
        }
        send(Mid.REMOTE_UI, "GETUI:PLAY")
    }

    override fun send(mid: Int, payload: String, command: LuciCommand): Boolean {
        val frame = LuciCodec.encode(mid, payload, command)
        synchronized(lock) {
            val s = socket ?: return false
            return try {
                s.getOutputStream().write(frame)
                true
            } catch (e: IOException) {
                closeSocket()
                false
            }
        }
    }

    private fun closeSocket() = synchronized(lock) {
        socket?.runCatching { close() }
        socket = null
    }

    private fun now() = System.nanoTime() / 1_000_000

    private companion object {
        const val FAILURES_BEFORE_OFFLINE = 3
        val SYNC_QUERIES = listOf(
            Mid.ENV_READ to "READ_Model", Mid.VOLUME to "", Mid.SOURCE to "", Mid.PLAY_STATE to "",
            Mid.RSSI to "", Mid.SPEECH_TONE to "", Mid.DEVICE_NAME to "",
        )
    }
}

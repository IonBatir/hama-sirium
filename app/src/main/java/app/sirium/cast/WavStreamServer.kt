package app.sirium.cast

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Serves live 16-bit stereo audio as an endless WAV to one client: the speaker. */
class WavStreamServer(bindIp: String, private val clientIp: String, private val sampleRate: Int) : AutoCloseable {
    private val token = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(bindIp, 0), 2) }
    private val queue = ArrayBlockingQueue<ByteArray>(QUEUE_CHUNKS)
    @Volatile private var closed = false
    @Volatile private var client: Socket? = null

    val url = "http://$bindIp:${server.localPort}/$token.wav"
    val connected get() = client != null

    init {
        thread(name = "wav-server", isDaemon = true) {
            while (!closed) {
                val s = try { server.accept() } catch (e: IOException) { break }
                if (s.inetAddress != InetAddress.getByName(clientIp)) { s.close(); continue }
                thread(name = "wav-client", isDaemon = true) { s.use(::serve) }
            }
        }
    }

    /** Never blocks: if the speaker falls behind, the oldest audio is dropped to keep the delay short. */
    fun write(pcm: ByteArray) {
        while (!queue.offer(pcm)) queue.poll()
    }

    private fun serve(s: Socket) {
        try {
            s.soTimeout = 5000
            s.tcpNoDelay = true
            val request = readRequestHead(s) ?: return
            val (method, path) = request.lineSequence().first().split(' ').let { it[0] to it.getOrElse(1) { "" } }
            val out = s.getOutputStream()
            if (path != "/$token.wav" || method !in setOf("GET", "HEAD")) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                return
            }
            out.write("HTTP/1.1 200 OK\r\nContent-Type: audio/wav\r\nAccept-Ranges: none\r\ntransferMode.dlna.org: Streaming\r\nConnection: close\r\n\r\n".toByteArray())
            if (method == "HEAD") return
            client?.close()
            client = s
            queue.clear()
            out.write(wavHeader(sampleRate))
            while (!closed && client === s) out.write(queue.poll(500, TimeUnit.MILLISECONDS) ?: continue)
        } catch (e: IOException) {
            // the speaker hung up
        } finally {
            if (client === s) client = null
        }
    }

    private fun readRequestHead(s: Socket): String? {
        val head = StringBuilder()
        val input = s.getInputStream()
        while (!head.endsWith("\r\n\r\n")) {
            val c = input.read()
            if (c < 0 || head.length > 8192) return null
            head.append(c.toChar())
        }
        return head.toString()
    }

    override fun close() {
        closed = true
        runCatching { server.close() }
        runCatching { client?.close() }
    }

    companion object {
        /** 20 ms chunks, so at most about a second waits here. */
        private const val QUEUE_CHUNKS = 50

        fun wavHeader(sampleRate: Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(0xFFFFFF24.toInt()).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(2).putInt(sampleRate).putInt(sampleRate * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(0xFFFFFF00.toInt()).array()
    }
}

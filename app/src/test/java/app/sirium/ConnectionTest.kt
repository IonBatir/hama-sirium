package app.sirium

import app.sirium.protocol.LuciPacket
import app.sirium.speaker.Link
import app.sirium.speaker.SpeakerConnection
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ConnectionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val links = CopyOnWriteArrayList<Link>()
    private val packets = CopyOnWriteArrayList<LuciPacket>()
    private val fast = SpeakerConnection.Timing(500, listOf(10, 20, 30), 150, 400, 30, 20)
    private fun connect(port: Int) = SpeakerConnection("127.0.0.1", port, { Socket() }, links::add, packets::add, fast).also { it.start(scope) }
    private fun until(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (!ok()) { if (System.currentTimeMillis() > end) fail("timed out: $what; links=$links"); Thread.sleep(5) }
    }
    @After fun done() = scope.cancel()

    @Test fun registersFirstThenSyncsAndReconnectsAfterADrop() {
        ServerSocket(0).use { server ->
            val c = connect(server.localPort)
            repeat(2) {
                server.accept().use { s ->
                    val head = ByteArray(10).also { s.getInputStream().readNBytes(it, 0, 10) }
                    assertEquals("registers first", 3, head[3].toInt())
                    until("online") { links.last() == Link.ONLINE }
                    s.getOutputStream().write(speakerFrame(64, "3$it"))
                    until("packet") { packets.lastOrNull()?.text == "3$it" }
                }
                until("notices the drop") { links.last() != Link.ONLINE }
            }
            c.stop()
        }
    }

    @Test fun offlineOnlyAfterThreeFailures() {
        val port = ServerSocket(0).use { it.localPort }
        val c = connect(port)
        until("offline") { Link.OFFLINE in links }
        assertEquals(listOf(Link.CONNECTING, Link.CONNECTING, Link.OFFLINE), links.take(3))
        assertFalse(c.send(64, "10"))
        c.stop()
    }

    @Test fun quietSpeakerThatAnswersStaysOnline() {
        ServerSocket(0).use { server ->
            val c = connect(server.localPort)
            server.accept().use { s ->
                until("online") { links.lastOrNull() == Link.ONLINE }
                s.soTimeout = 1500
                val end = System.currentTimeMillis() + 1500 // well past the 400 ms limit
                while (System.currentTimeMillis() < end) {
                    s.getInputStream().read(ByteArray(1024))
                    s.getOutputStream().write(speakerFrame(64, "30"))
                }
                assertEquals(listOf(Link.ONLINE), links.toList())
            }
            c.stop()
        }
    }

    @Test fun silentSpeakerIsPingedThenDropped() {
        ServerSocket(0).use { server ->
            val c = connect(server.localPort)
            server.accept().use {
                until("online") { links.lastOrNull() == Link.ONLINE }
                until("gives up on a silent speaker") { links.last() == Link.CONNECTING }
            }
            c.stop()
        }
    }
}

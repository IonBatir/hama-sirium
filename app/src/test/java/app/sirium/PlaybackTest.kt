package app.sirium

import app.sirium.cast.WavStreamServer
import app.sirium.playback.CastPhase
import app.sirium.playback.CastState
import app.sirium.playback.Origin
import app.sirium.playback.playbackOf
import app.sirium.protocol.PlayState
import app.sirium.protocol.Source
import app.sirium.setup.HomeNetwork
import app.sirium.setup.SetupPages
import app.sirium.speaker.Link
import app.sirium.speaker.SpeakerRepository
import app.sirium.speaker.SpeakerState
import app.sirium.speaker.VolumeGate
import app.sirium.ui.isIpv4
import app.sirium.upnp.Renderer
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTest {
    private val online = SpeakerState("10.0.0.2", "Kitchen", Link.ONLINE)

    @Test fun castingWinsOverWhatTheSpeakerReports() {
        val stream = online.copy(source = Source.STREAM, playState = PlayState.PLAYING, title = "Song")
        assertEquals(Origin.STREAM, playbackOf(stream, CastState()).origin)
        assertEquals("Song", playbackOf(stream, CastState()).title)
        assertEquals(Origin.CAST, playbackOf(stream, CastState(CastPhase.PLAYING)).origin)
    }

    @Test fun airPlayThroughAirConnectHasNoFakeTrack() {
        val s = online.copy(source = Source.STREAM, playState = PlayState.PLAYING, title = "Streaming from AirConnect", durationMs = 24_347_000)
        val p = playbackOf(s, CastState())
        assertEquals(Origin.AIRPLAY, p.origin)
        assertEquals("" to 0L, p.title to p.durationMs)
        assertTrue(p.playing && p.canPlayPause)
        assertFalse(playbackOf(s.copy(playState = PlayState.PAUSED), CastState()).playing)
        assertEquals(Origin.IDLE, playbackOf(s.copy(playState = PlayState.STOPPED), CastState()).origin)
    }

    @Test fun nothingStaleIsShown() {
        val old = online.copy(source = Source.STREAM, playState = PlayState.STOPPED, title = "Yesterday")
        assertEquals(Origin.IDLE, playbackOf(old, CastState()).origin)
        val gone = online.copy(link = Link.OFFLINE, source = Source.SPOTIFY, playState = PlayState.PLAYING, title = "S")
        assertEquals(Origin.IDLE, playbackOf(gone, CastState()).origin)
    }

    @Test fun volumeHoldsBackEchoesThenSettles() {
        var t = 0L
        val gate = VolumeGate(700) { t }
        assertTrue(gate.accept(30))
        gate.localChange()
        t = 100; assertFalse(gate.accept(31))
        assertNull(gate.settle())
        t = 300; assertFalse(gate.accept(35))
        t = 700; assertEquals(35, gate.settle())
        assertNull(gate.settle())
        assertTrue(gate.accept(20))
    }

    @Test fun wavHeaderIsValid() {
        val h = ByteBuffer.wrap(WavStreamServer.wavHeader(48000)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(44, h.capacity())
        assertEquals("RIFF", String(h.array(), 0, 4)); assertEquals("WAVEfmt ", String(h.array(), 8, 8))
        assertEquals(1, h.getShort(20).toInt()); assertEquals(2, h.getShort(22).toInt())
        assertEquals(48000, h.getInt(24)); assertEquals(192000, h.getInt(28))
        assertEquals(4, h.getShort(32).toInt()); assertEquals(16, h.getShort(34).toInt())
    }

    @Test fun streamIsServedOnlyAtItsSecretAddress() {
        WavStreamServer("127.0.0.1", "127.0.0.1", 48000).use { server ->
            val wrong = URL(server.url.substringBeforeLast('/') + "/guess.wav").openConnection() as HttpURLConnection
            assertEquals(404, wrong.responseCode)
            val right = URL(server.url).openConnection() as HttpURLConnection
            right.readTimeout = 3000
            val input = right.inputStream
            assertArrayEquals(WavStreamServer.wavHeader(48000), input.readNBytes(44))
            val pcm = ByteArray(3840) { it.toByte() }
            server.write(pcm)
            assertArrayEquals(pcm, input.readNBytes(pcm.size))
        }
    }

    @Test fun streamRefusesOtherComputers() {
        WavStreamServer("127.0.0.1", "192.0.2.1", 48000).use { server ->
            assertThrows(IOException::class.java) { (URL(server.url).openConnection() as HttpURLConnection).responseCode }
        }
    }

    @Test fun metadataIsEscaped() {
        assertTrue(Renderer.didl("http://a/b?x=1&y=2", "Tom & <Jerry>", "audio/wav").contains("Tom &amp; &lt;Jerry&gt;"))
        val xml = """<root><device><serviceList><service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/R</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/AVTransport</controlURL></service></serviceList></device></root>"""
        assertEquals("/AVTransport", Renderer.parseControlPath(xml.toByteArray()))
    }

    @Test fun setupFormMatchesTheVendorApp() {
        assertEquals(
            "data=Caf%C3%A9&SSID=My+Net&Passphrase=a%26b%3Dc+&Security=WPA2-PSK&Devicename=Caf%C3%A9",
            SetupPages.form(HomeNetwork("My Net", "WPA2-PSK"), "a&b=c ", "Café"),
        )
    }

    @Test fun setupReadsTheScanList() {
        val list = SetupPages.parseNetworks("""{"Items":[{"SSID":"b","Security":"WPA/WPA2"},{"SSID":"A","Security":"NONE"},{"SSID":"b","Security":"x"},{"SSID":""}]}""")
        assertEquals(listOf("A", "b"), list.map { it.ssid })
        assertTrue(list[0].open); assertFalse(list[1].open)
        assertEquals(emptyList<HomeNetwork>(), SetupPages.parseNetworks("{}"))
        assertThrows(IOException::class.java) { SetupPages.parseNetworks("<html>") }
    }

    @Test fun setupDecodesNamesAsTheSpeakerWritesThem() {
        val list = SetupPages.parseNetworks("""{"Items":[{"SSID":"FRITZ&#33;Box&#32;7490","Security":"WPA2&#45;PSK"},{"SSID":"I&#39;m","Security":"WPA&#47;WPA2"}]}""")
        assertEquals(listOf(HomeNetwork("FRITZ!Box 7490", "WPA2-PSK"), HomeNetwork("I'm", "WPA/WPA2")), list)
        assertEquals("a&#33;b < é 😀 &x; &", SetupPages.unescape("a&amp;#33;b &lt; &#xe9; &#128512; &x; &"))
    }

    @Test fun inputChecks() {
        assertTrue(isIpv4(" 192.168.0.41 ")); assertFalse(isIpv4("192.168.0")); assertFalse(isIpv4("1.2.3.256")); assertFalse(isIpv4("a.b.c.d"))
        assertFalse(SpeakerRepository.isValidName("  ")); assertFalse(SpeakerRepository.isValidName("é".repeat(26)))
        assertTrue(SpeakerRepository.isValidName("é".repeat(25)))
    }
}

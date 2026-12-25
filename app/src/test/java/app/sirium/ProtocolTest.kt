package app.sirium

import app.sirium.protocol.*
import app.sirium.speaker.SpeakerState
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

/** A speaker -> client frame: big-endian, unlike what the client sends. */
fun speakerFrame(mid: Int, text: String = "", status: Int = 0): ByteArray {
    val b = text.toByteArray()
    return ByteBuffer.allocate(10 + b.size).putShort(0).put(2).putShort(mid.toShort()).put(status.toByte())
        .putShort(0).putShort(b.size.toShort()).put(b).array()
}

class ProtocolTest {
    private fun hex(s: String) = s.split(' ').map { it.toInt(16).toByte() }.toByteArray()

    @Test fun outgoingFramesAreLittleEndian() {
        val f = LuciCodec.encode(Mid.ENV_READ, "READ_Model", LuciCommand.GET)
        assertArrayEquals(hex("00 00 01 d0 00 00 00 00 0a 00") + "READ_Model".toByteArray(), f)
    }

    @Test fun decodesFrameCapturedFromTheRealSpeaker() {
        val f = hex("00 00 02 00 d0 00 ff c5 00 0d 4d 6f 64 65 6c 3a 31 30 30 30 41 42 54")
        assertEquals(listOf(LuciPacket(208, 2, 0, "Model:1000ABT")), LuciDecoder().feed(f))
    }

    @Test fun decoderHandlesEverySplitPoint() {
        val all = speakerFrame(64, "42") + speakerFrame(145, "", 2) + speakerFrame(42, "x".repeat(300))
        for (cut in 0..all.size) {
            val d = LuciDecoder()
            val got = d.feed(all.copyOfRange(0, cut)) + d.feed(all.copyOfRange(cut, all.size))
            assertEquals("cut at $cut", listOf(64, 145, 42), got.map { it.mid })
            assertTrue(got[1].unavailable)
        }
    }

    @Test fun decoderRecoversAfterGarbage() {
        val d = LuciDecoder()
        assertTrue(d.feed(ByteArray(40) { 0x7f }).isEmpty())
        assertEquals("7", d.feed(speakerFrame(64, "7")).single().text)
    }

    @Test fun firmwareAndTokenCommandsCannotBeSent() {
        for (mid in listOf(65, 69)) assertThrows(IllegalArgumentException::class.java) { LuciCodec.encode(mid, "Internet,0,0,0") }
        assertThrows(IllegalArgumentException::class.java) { LuciCodec.encode(208, "READ_AlexaRefreshToken", LuciCommand.GET) }
    }

    @Test fun parsesDiscoveryReply() {
        val s = Lssdp.parse("HTTP/1.1 200 OK\r\nDeviceName: Kitchen\r\nUSN: D8F7\r\nPORT:7777\r\nSPEAKERTYPE: 2\r\nFWVERSION:p6746.062.0\r\n\r\n", "10.0.0.5")!!
        assertEquals(FoundSpeaker("10.0.0.5", 7777, "Kitchen", "D8F7", "p6746.062.0", Channel.RIGHT), s)
        assertNull(Lssdp.parse("M-SEARCH * HTTP/1.1\r\nUSN: x\r\n\r\n", "10.0.0.5"))
        assertEquals(7777, Lssdp.parse("NOTIFY * HTTP/1.1\r\nUSN: x\r\nPORT: 99999\r\n", "a")!!.port)
    }

    @Test fun nowPlayingTreatsNullStringsAsMissing() {
        val s = SpeakerState().apply(LuciPacket(42, 2, 0, """{"CMD ID":3,"Window CONTENTS":{"TrackName":"Blue in Green","Artist":"null","Current Source":4,"PlayState":0,"TotalTime":337000,"Seek":true,"Next":1}}"""))
        assertEquals("Blue in Green", s.title); assertEquals("", s.artist)
        assertEquals(Source.SPOTIFY, s.source); assertEquals(PlayState.PLAYING, s.playState)
        assertEquals(337000L, s.durationMs); assertTrue(s.canSeek && s.canNext && !s.canPrevious)
    }

    @Test fun badMessagesChangeNothing() {
        val s = SpeakerState(volume = 30, name = "A")
        for (p in listOf(LuciPacket(42, 2, 0, "{oops"), LuciPacket(42, 2, 0, "[]"), LuciPacket(64, 2, 0, "loud"), LuciPacket(64, 1, 2, ""), LuciPacket(107, 1, 0, ""), LuciPacket(999, 2, 0, "x")))
            assertEquals(s, s.apply(p))
    }

    @Test fun appliesSimpleUpdates() {
        val s = listOf(64 to "150", 218 to "MUTEON", 50 to "25", 51 to "1", 151 to "-55,-52", 247 to "1", 208 to "Model:1000ABT")
            .fold(SpeakerState()) { a, (m, t) -> a.apply(LuciPacket(m, 2, 0, t)) }
        assertEquals(100, s.volume); assertTrue(s.muted); assertEquals(Source.EXTERNAL, s.source)
        assertEquals(PlayState.STOPPED, s.playState); assertEquals(-55, s.rssi); assertEquals(true, s.speechTone); assertEquals("1000ABT", s.model)
        assertFalse(s.apply(LuciPacket(218, 2, 0, "MUTEOFFF")).muted)
        assertFalse(s.apply(LuciPacket(64, 2, 0, "20")).muted) // changing the volume unmutes
    }

    @Test fun nameComesFromTheDeviceNameNotTheStaleSceneName() {
        val state = SpeakerState().apply(LuciPacket(90, 1, 0, "New")).apply(LuciPacket(107, 1, 0, "Old"))
        assertEquals("New", state.name)
    }
}

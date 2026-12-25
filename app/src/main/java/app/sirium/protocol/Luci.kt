package app.sirium.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** LUCI message box ids this app uses (see sirium1000abt_protocol_spec.md). */
object Mid {
    const val REGISTER = 3
    const val DEREGISTER = 4
    const val NEW_SOURCE = 10
    const val PLAY_CONTROL = 40
    const val REMOTE_UI = 41
    const val NOW_PLAYING = 42
    const val PLAY_TIME = 49
    const val SOURCE = 50
    const val PLAY_STATE = 51
    const val ALERT = 54
    const val VOLUME = 64
    const val DEVICE_NAME = 90
    const val CHANNEL = 106
    const val SCENE_NAME = 107
    const val RSSI = 151
    const val ENV_READ = 208
    const val BLUETOOTH = 209
    const val MUTE = 218
    const val SPEECH_TONE = 247

    /** Firmware commands. 65 dropped the real speaker into its bootloader; never send these. */
    val BLOCKED = setOf(65, 69)
}

enum class LuciCommand(val code: Int) { GET(1), SET(2) }

data class LuciPacket(val mid: Int, val command: Int, val status: Int, val text: String) {
    /** The speaker answers unsupported or currently unavailable queries with status 2 and no payload. */
    val unavailable get() = status == 2 && text.isEmpty()
}

object LuciCodec {
    const val HEADER_SIZE = 10

    /** Client -> speaker frame. 16-bit fields are little-endian in this direction. */
    fun encode(mid: Int, payload: String = "", command: LuciCommand = LuciCommand.SET): ByteArray {
        require(mid !in Mid.BLOCKED) { "MID $mid is a firmware command and must not be sent" }
        require(!payload.contains("AlexaRefreshToken", ignoreCase = true)) { "The Alexa token must not be requested" }
        val body = payload.toByteArray()
        require(body.size <= 0xFFFF) { "Payload too long" }
        return ByteBuffer.allocate(HEADER_SIZE + body.size).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0).put(command.code.toByte()).putShort(mid.toShort()).put(0)
            .putShort(0).putShort(body.size.toShort()).put(body).array()
    }
}

/** Reassembles speaker -> client frames from a TCP stream. 16-bit fields are big-endian here. */
class LuciDecoder {
    private var buffer = ByteArray(0)

    fun feed(chunk: ByteArray, length: Int = chunk.size): List<LuciPacket> {
        buffer += chunk.copyOf(length)
        val packets = mutableListOf<LuciPacket>()
        var at = 0
        while (buffer.size - at >= LuciCodec.HEADER_SIZE) {
            val mid = u16(at + 3)
            if (mid > MAX_MID) { // lost sync; same guard as the vendor app
                at = buffer.size
                break
            }
            val size = u16(at + 8)
            val end = at + LuciCodec.HEADER_SIZE + size
            if (buffer.size < end) break
            val text = String(buffer, at + LuciCodec.HEADER_SIZE, size).trim('\u0000', ' ', '\r', '\n', '\t')
            packets += LuciPacket(mid, buffer[at + 2].toInt() and 0xFF, buffer[at + 5].toInt() and 0xFF, text)
            at = end
        }
        buffer = buffer.copyOfRange(at, buffer.size)
        return packets
    }

    private fun u16(i: Int) = ((buffer[i].toInt() and 0xFF) shl 8) or (buffer[i + 1].toInt() and 0xFF)

    private companion object { const val MAX_MID = 1200 }
}

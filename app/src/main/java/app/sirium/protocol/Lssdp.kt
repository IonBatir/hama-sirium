package app.sirium.protocol

/** Libre's SSDP variant on UDP 1800, used only to find speakers. */
object Lssdp {
    const val ADDRESS = "239.255.255.250"
    const val PORT = 1800
    val SEARCH = ("M-SEARCH * HTTP/1.1\r\nMX: 10\r\nST: urn:schemas-upnp-org:device:DDMSServer:1\r\n" +
        "HOST: 239.255.255.250:1800\r\nMAN: \"ssdp:discover\"\r\n\r\n").toByteArray()

    fun parse(message: String, ip: String): FoundSpeaker? {
        val lines = message.lines()
        if (lines.first().trim() !in setOf("HTTP/1.1 200 OK", "NOTIFY * HTTP/1.1")) return null
        val headers = lines.drop(1).filter { ':' in it }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val usn = headers["usn"].orEmpty()
        val name = headers["devicename"].orEmpty()
        if (usn.isEmpty() && name.isEmpty()) return null
        return FoundSpeaker(
            ip = ip,
            port = headers["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 7777,
            name = name.ifEmpty { "Speaker" },
            id = usn,
            firmware = headers["fwversion"].orEmpty(),
            channel = Channel.entries.firstOrNull { it.code == headers["speakertype"] } ?: Channel.STEREO,
        )
    }
}

data class FoundSpeaker(
    val ip: String,
    val port: Int = 7777,
    val name: String = "Speaker",
    val id: String = "",
    val firmware: String = "",
    val channel: Channel = Channel.STEREO,
)

enum class Channel(val code: String, val command: String) {
    STEREO("0", "SETSTEREO"), LEFT("1", "SETLEFT"), RIGHT("2", "SETRIGHT")
}

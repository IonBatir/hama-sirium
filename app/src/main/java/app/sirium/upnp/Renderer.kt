package app.sirium.upnp

import app.sirium.speaker.Wifi
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

class RendererException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** The speaker's UPnP MediaRenderer: makes it fetch and play a stream address. Calls block. */
class Renderer(private val ip: String, private val wifi: Wifi) {
    private var controlUrl: URL? = null

    /** Where the speaker describes itself; the usual port is tried before asking over SSDP. */
    fun descriptionUrl(): String {
        val usual = "http://$ip:$DEFAULT_PORT/description.xml"
        return if (runCatching { get(usual) }.isSuccess) usual else askLocation() ?: usual
    }

    fun play(url: String, title: String, mime: String) {
        action(
            "SetAVTransportURI",
            "<CurrentURI>${escape(url)}</CurrentURI><CurrentURIMetaData>${escape(didl(url, title, mime))}</CurrentURIMetaData>",
        )
        try {
            action("Play", "<Speed>1</Speed>")
        } catch (e: Rejected) {
            // It can answer "Action Failed" while still buffering, then plays anyway.
        }
    }

    fun resume() { action("Play", "<Speed>1</Speed>") }
    fun pause() { action("Pause") }
    fun stop() { action("Stop") }

    private class Rejected(code: Int) : IOException("Speaker answered $code")

    private fun action(name: String, arguments: String = "") {
        val url = controlUrl ?: findControlUrl().also { controlUrl = it }
        val body = """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$name xmlns:u="$AV_TRANSPORT"><InstanceID>0</InstanceID>$arguments</u:$name></s:Body></s:Envelope>"""
        try {
            open(url).run {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                setRequestProperty("SOAPACTION", "\"$AV_TRANSPORT#$name\"")
                outputStream.use { it.write(body.toByteArray()) }
                if (responseCode != 200) throw Rejected(responseCode)
                inputStream.use { it.readBytes() }
            }
        } catch (e: Rejected) {
            throw e
        } catch (e: IOException) {
            controlUrl = null // the port may have changed
            throw RendererException("The speaker did not answer", e)
        }
    }

    private fun findControlUrl(): URL {
        val description = descriptionUrl()
        val xml = try { get(description) } catch (e: IOException) { throw RendererException("The speaker did not answer", e) }
        val path = parseControlPath(xml) ?: throw RendererException("The speaker does not offer streaming")
        return URI(description).resolve(path).toURL()
    }

    private fun get(url: String): ByteArray = open(URL(url)).run {
        if (responseCode != 200) throw IOException("HTTP $responseCode")
        inputStream.use { it.readBytes() }
    }

    private fun open(url: URL) = (wifi.network.openConnection(url) as HttpURLConnection).apply {
        connectTimeout = 4000
        readTimeout = 8000
        instanceFollowRedirects = false
    }

    private fun askLocation(): String? = runCatching {
        DatagramSocket(null).use { s ->
            wifi.network.bindSocket(s)
            s.bind(InetSocketAddress(wifi.ip, 0))
            s.soTimeout = 1500
            val m = "M-SEARCH * HTTP/1.1\r\nHOST: $ip:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n".toByteArray()
            s.send(DatagramPacket(m, m.size, InetAddress.getByName(ip), 1900))
            val p = DatagramPacket(ByteArray(2048), 2048)
            s.receive(p)
            String(p.data, 0, p.length).lines()
                .first { it.startsWith("location:", true) }.substringAfter(':').trim()
                .takeIf { URI(it).host == ip }
        }
    }.getOrNull()

    companion object {
        const val DEFAULT_PORT = 38400
        private const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"

        fun parseControlPath(xml: ByteArray): String? {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(xml))
            val services = doc.getElementsByTagName("service")
            for (i in 0 until services.length) {
                val s = services.item(i) as Element
                fun field(n: String) = s.getElementsByTagName(n).item(0)?.textContent?.trim()
                if (field("serviceType") == AV_TRANSPORT) return field("controlURL")
            }
            return null
        }

        fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        fun didl(url: String, title: String, mime: String) =
            """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="0" parentID="-1" restricted="1"><dc:title>${escape(title)}</dc:title><upnp:class>object.item.audioItem.audioBroadcast</upnp:class><res protocolInfo="http-get:*:$mime:*">${escape(url)}</res></item></DIDL-Lite>"""
    }
}

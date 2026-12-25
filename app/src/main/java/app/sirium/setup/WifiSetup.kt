package app.sirium.setup

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.PatternMatcher
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** [security] is repeated to the speaker as it reported it. */
data class HomeNetwork(val ssid: String, val security: String) {
    val open get() = security.isBlank() || security.equals("open", true) || security.equals("none", true)
}

/** The speaker's own setup pages, as the vendor app uses them. Calls block. */
class SetupPages(private val open: (URL) -> HttpURLConnection) {
    fun deviceName(): String = unescape(get("/devicename.asp")).trim()

    fun networks(): List<HomeNetwork> = parseNetworks(get("/scanresult.asp"))

    fun configure(network: HomeNetwork, password: String, name: String) {
        val body = form(network, password, name).toByteArray()
        try {
            open(URL("$BASE/goform/HandleSACConfiguration")).run {
                connectTimeout = 10_000
                readTimeout = 15_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                outputStream.use { it.write(body) }
                val code = try {
                    responseCode
                } catch (e: IOException) {
                    return // it received everything, then left its hotspot before answering
                }
                if (code >= 400) throw IOException("The speaker rejected the settings ($code)")
            }
        } finally {
            body.fill(0)
        }
    }

    private fun get(path: String): String = open(URL(BASE + path)).run {
        connectTimeout = 10_000
        readTimeout = 40_000 // scanning takes a while
        if (responseCode != 200) throw IOException("The speaker answered $responseCode")
        inputStream.use { it.readBytes().decodeToString() }
    }

    companion object {
        private const val BASE = "http://192.168.43.1"

        fun form(network: HomeNetwork, password: String, name: String) = listOf(
            "data" to name, "SSID" to network.ssid, "Passphrase" to password,
            "Security" to network.security, "Devicename" to name,
        ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

        private val ENTITY = Regex("&(?:#(\\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|(amp|lt|gt|quot|apos));")
        private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'")

        /** The speaker writes "FRITZ!Box" as "FRITZ&#33;Box", also in the security type. */
        fun unescape(text: String): String = ENTITY.replace(text) { m ->
            val (decimal, hex, name) = m.destructured
            NAMED[name] ?: (decimal.toIntOrNull() ?: hex.toIntOrNull(16))
                ?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: m.value
        }

        fun parseNetworks(json: String): List<HomeNetwork> {
            val root = runCatching { Json.parseToJsonElement(json.trim()) as? JsonObject }.getOrNull()
                ?: throw IOException("The speaker sent an unreadable network list")
            return (root["Items"] as? JsonArray).orEmpty().mapNotNull { item ->
                fun text(key: String) = ((item as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull?.let(::unescape).orEmpty()
                HomeNetwork(text("SSID"), text("Security")).takeIf { it.ssid.isNotBlank() }
            }.distinctBy { it.ssid }.sortedBy { it.ssid.lowercase() }
        }
    }
}

/** Joins the speaker's hotspot for this app only; Android shows its own dialog to confirm it. */
class SetupHotspot(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    suspend fun join(): Network {
        leave()
        val result = CompletableDeferred<Network>()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { result.complete(network) }
            override fun onUnavailable() { result.completeExceptionally(IOException("The speaker's setup network was not found")) }
        }
        val specifier = WifiNetworkSpecifier.Builder()
            .setSsidPattern(PatternMatcher(SSID_PREFIX, PatternMatcher.PATTERN_PREFIX)).build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier).build()
        callback = cb
        connectivity.requestNetwork(request, cb, 90_000)
        return result.await()
    }

    /** Releasing the request makes the phone return to its normal Wi-Fi. */
    fun leave() {
        callback?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        callback = null
    }

    companion object { const val SSID_PREFIX = "SIRIUMSetup_" }
}

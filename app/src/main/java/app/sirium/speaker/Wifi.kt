package app.sirium.speaker

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.Inet4Address
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The Wi-Fi network and this phone's address on it. */
data class Wifi(val network: Network, val ip: String)

/** Follows Wi-Fi directly, because the default network may be mobile data or a VPN. */
class WifiMonitor(context: Context) {
    private val _wifi = MutableStateFlow<Wifi?>(null)
    val wifi: StateFlow<Wifi?> = _wifi

    init {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
            // Leaves out the speaker's own setup hotspot, which has no internet
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        context.getSystemService(ConnectivityManager::class.java)
            .registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
                    val ip = link.linkAddresses.firstOrNull { it.address is Inet4Address }?.address?.hostAddress
                    if (ip != null) _wifi.value = Wifi(network, ip)
                }

                override fun onLost(network: Network) {
                    if (_wifi.value?.network == network) _wifi.value = null
                }
            })
    }
}

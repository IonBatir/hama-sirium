package app.sirium.speaker

import app.sirium.protocol.FoundSpeaker
import app.sirium.protocol.Lssdp
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

object Discovery {
    /** Emits the growing list of speakers that answer within [durationMs]. */
    fun search(wifi: Wifi, durationMs: Long = 5000): Flow<List<FoundSpeaker>> = flow {
        val found = LinkedHashMap<String, FoundSpeaker>()
        try {
            DatagramSocket(null).use { socket ->
                wifi.network.bindSocket(socket)
                socket.bind(InetSocketAddress(wifi.ip, 0))
                socket.soTimeout = 250
                val group = InetSocketAddress(InetAddress.getByName(Lssdp.ADDRESS), Lssdp.PORT)
                val start = System.nanoTime()
                val buffer = ByteArray(4096)
                var sent = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val elapsed = (System.nanoTime() - start) / 1_000_000
                    if (elapsed >= durationMs) break
                    if (elapsed >= sent * 800L) { // Wi-Fi often loses multicast, so ask repeatedly
                        socket.send(DatagramPacket(Lssdp.SEARCH, Lssdp.SEARCH.size, group))
                        sent++
                    }
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (e: SocketTimeoutException) {
                        continue
                    }
                    val ip = packet.address.hostAddress ?: continue
                    val speaker = Lssdp.parse(String(packet.data, 0, packet.length), ip) ?: continue
                    if (found.put(ip, speaker) != speaker) emit(found.values.toList())
                }
            }
        } catch (e: IOException) {
            // Wi-Fi went away mid-search; report what we have.
        }
        emit(found.values.toList())
    }.flowOn(Dispatchers.IO)
}

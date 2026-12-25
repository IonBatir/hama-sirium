package app.sirium.speaker

import android.os.SystemClock
import app.sirium.protocol.Channel
import app.sirium.protocol.FoundSpeaker
import app.sirium.protocol.LuciPacket
import app.sirium.protocol.Mid
import java.net.Socket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel as Queue

/** The chosen speaker: its live state, and everything the app can tell it to do. */
class SpeakerRepository(val prefs: Prefs, private val wifiMonitor: WifiMonitor, private val scope: CoroutineScope) {
    sealed interface Selection {
        data object Loading : Selection
        data class Ready(val speaker: FoundSpeaker?) : Selection
    }

    val wifi: StateFlow<Wifi?> = wifiMonitor.wifi
    val selection: StateFlow<Selection> =
        prefs.speaker.map { Selection.Ready(it) }.stateIn(scope, SharingStarted.Eagerly, Selection.Loading)
    val selected: FoundSpeaker? get() = (selection.value as? Selection.Ready)?.speaker

    private val _state = MutableStateFlow(SpeakerState())
    val state: StateFlow<SpeakerState> = _state

    @Volatile private var link: SpeakerLink? = null
    private val commands = Queue<Pair<Int, String>>(Queue.UNLIMITED)
    private val volumes = Queue<Int>(Queue.CONFLATED)
    private val gate = VolumeGate { SystemClock.elapsedRealtime() }
    private val users = MutableStateFlow(0)

    init {
        // Stay connected only while something shows or uses the speaker, plus a short grace period.
        val wanted = users.map { it > 0 }.distinctUntilChanged()
            .transformLatest { if (!it) delay(20_000); emit(it) }.distinctUntilChanged()
        val target = prefs.speaker.map { it?.let { s -> s.ip to s.port } }.distinctUntilChanged()
        scope.launch {
            combine(target, wifi, wanted) { t, w, on -> Triple(t, w, on) }.distinctUntilChanged()
                .collectLatest { (t, w, on) -> if (on && t != null) session(t.first, t.second, w) }
        }
        scope.launch(Dispatchers.IO) { for ((mid, text) in commands) link?.send(mid, text) }
        scope.launch(Dispatchers.IO) {
            for (v in volumes) {
                link?.send(Mid.VOLUME, "$v")
                delay(80) // the speaker lags behind if a drag sends every step
            }
        }
    }

    /** Call [release] once for every hold. */
    fun hold() = users.update { it + 1 }
    fun release() = users.update { it - 1 }

    private suspend fun session(ip: String, port: Int, wifi: Wifi?): Unit = coroutineScope {
        val known = prefs.speaker.first()
        _state.update { if (it.ip == ip) it.copy(link = Link.CONNECTING) else SpeakerState(ip, known?.name.orEmpty()) }
        _state.update { it.copy(firmware = known?.firmware.orEmpty(), channel = known?.channel ?: Channel.STEREO) }
        if (ip != DEMO_IP && wifi == null) {
            delay(1500) // right after launch, Android has not reported Wi-Fi yet
            _state.update { it.copy(link = Link.NO_WIFI) }
            awaitCancellation()
        }
        val session =
            if (ip == DEMO_IP) DemoSpeaker(::onLink, ::onPacket)
            else SpeakerConnection(ip, port, { Socket().also(wifi!!.network::bindSocket) }, ::onLink, ::onPacket)
        link = session
        session.start(this)
        if (ip != DEMO_IP) launch { keepIdentity(wifi!!) }
        try {
            awaitCancellation()
        } finally {
            link = null
            session.stop()
        }
    }

    /** Learns firmware and channel, and follows the speaker when the router gives it a new address. */
    private suspend fun keepIdentity(wifi: Wifi) {
        while (true) {
            val link = state.map { it.link }.first { it == Link.ONLINE || it == Link.OFFLINE }
            val saved = selected ?: return
            Discovery.search(wifi, 4000).collect { found ->
                val match = found.firstOrNull { it.ip == saved.ip }
                    ?: found.firstOrNull { link == Link.OFFLINE && saved.id.isNotEmpty() && it.id == saved.id }
                    ?: return@collect
                if (match != selected) prefs.setSpeaker(match)
                _state.update { it.copy(firmware = match.firmware, channel = match.channel) }
            }
            if (link == Link.ONLINE) return
            delay(30_000)
        }
    }

    private fun onLink(link: Link) = _state.update { it.copy(link = link) }

    private fun onPacket(packet: LuciPacket) {
        if (packet.mid == Mid.VOLUME && !packet.unavailable) {
            val volume = packet.text.toDoubleOrNull()?.toInt() ?: return
            if (!gate.accept(volume)) return
        }
        _state.update { it.apply(packet) }
    }

    fun setVolume(volume: Int) {
        val v = volume.coerceIn(0, 100)
        gate.localChange()
        _state.update { it.copy(volume = v, muted = false) }
        volumes.trySend(v)
        scope.launch {
            delay(720)
            gate.settle()?.let { settled -> _state.update { it.copy(volume = settled) } }
        }
    }

    fun changeVolume(by: Int) = setVolume(_state.value.volume + by)

    fun setMuted(muted: Boolean) {
        _state.update { it.copy(muted = muted) }
        // The triple F is what the vendor app sends, and the speaker only accepts that.
        commands.trySend(Mid.MUTE to if (muted) "MUTEON" else "MUTEOFFF")
    }

    fun transport(command: String) { commands.trySend(Mid.PLAY_CONTROL to command) }

    fun seek(positionMs: Long) {
        _state.update { it.copy(positionMs = positionMs) }
        transport("SEEK:$positionMs")
    }

    fun setSpeechTone(on: Boolean) {
        _state.update { it.copy(speechTone = on) }
        commands.trySend(Mid.SPEECH_TONE to if (on) "1" else "0")
    }

    fun setChannel(channel: Channel) {
        _state.update { it.copy(channel = channel) }
        commands.trySend(Mid.CHANNEL to channel.command)
        scope.launch { selected?.let { prefs.setSpeaker(it.copy(channel = channel)) } }
    }

    fun rename(name: String) {
        val clean = name.trim()
        if (!isValidName(clean)) return
        _state.update { it.copy(name = clean) }
        commands.trySend(Mid.DEVICE_NAME to clean)
        scope.launch { selected?.let { prefs.setSpeaker(it.copy(name = clean)) } }
    }

    fun select(speaker: FoundSpeaker?) { scope.launch { prefs.setSpeaker(speaker) } }

    fun retryNow() { link?.retryNow() }

    companion object {
        /** The vendor app's limit is 50 bytes. */
        fun isValidName(name: String) = name.isNotBlank() && name.trim().toByteArray().size <= 50
    }
}

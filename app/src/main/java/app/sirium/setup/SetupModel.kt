package app.sirium.setup

import android.app.Application
import android.net.Network
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.sirium.app
import app.sirium.protocol.FoundSpeaker
import app.sirium.speaker.Discovery
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface SetupStep {
    data class Start(val problem: String = "") : SetupStep
    data object Joining : SetupStep
    data class Choose(val name: String, val networks: List<HomeNetwork>, val problem: String = "") : SetupStep
    data object Sending : SetupStep
    data object Waiting : SetupStep
    data class Done(val speaker: FoundSpeaker) : SetupStep
    data class NotFound(val ssid: String) : SetupStep
}

/** Walks a speaker onto Wi-Fi. The password lives only in the text field and the one request. */
class SetupModel(application: Application) : AndroidViewModel(application) {
    private val hotspot = SetupHotspot(application)
    private val _step = MutableStateFlow<SetupStep>(SetupStep.Start())
    val step: StateFlow<SetupStep> = _step
    private var pages: SetupPages? = null
    private var job: Job? = null

    fun join() = run {
        _step.value = SetupStep.Joining
        try {
            val network = hotspot.join()
            val p = pagesOn(network).also { pages = it }
            _step.value = withContext(Dispatchers.IO) {
                val name = runCatching { p.deviceName() }.getOrDefault("")
                SetupStep.Choose(name.ifEmpty { "Sirium" }, p.networks())
            }
        } catch (e: IOException) {
            hotspot.leave()
            _step.value = SetupStep.Start(e.message ?: "Could not reach the speaker")
        }
    }

    fun rescan() = run {
        val before = _step.value as? SetupStep.Choose ?: return@run
        val p = pages ?: return@run
        _step.value = try {
            before.copy(networks = withContext(Dispatchers.IO) { p.networks() }, problem = "")
        } catch (e: IOException) {
            before.copy(problem = "Could not refresh the list")
        }
    }

    fun send(network: HomeNetwork, password: String, name: String) = run {
        val before = _step.value as? SetupStep.Choose ?: return@run
        val p = pages ?: return@run
        _step.value = SetupStep.Sending
        try {
            withContext(Dispatchers.IO) { p.configure(network, password, name.trim()) }
        } catch (e: IOException) {
            _step.value = before.copy(problem = e.message ?: "The speaker did not answer")
            return@run
        }
        hotspot.leave()
        _step.value = SetupStep.Waiting
        val speaker = withTimeoutOrNull(120_000) { waitForSpeaker(name.trim()) }
        _step.value = if (speaker != null) SetupStep.Done(speaker) else SetupStep.NotFound(network.ssid)
    }

    private suspend fun waitForSpeaker(name: String): FoundSpeaker {
        while (true) {
            val wifi = app().speaker.wifi.filterNotNull().first()
            var match: FoundSpeaker? = null
            Discovery.search(wifi, 5000).collect { found -> match = found.firstOrNull { it.name == name } ?: match }
            match?.let { return it }
            delay(2000)
        }
    }

    fun reset() {
        job?.cancel()
        hotspot.leave()
        pages = null
        _step.value = SetupStep.Start()
    }

    private fun app() = getApplication<Application>().app

    private fun run(block: suspend () -> Unit) {
        job?.cancel()
        job = viewModelScope.launch { block() }
    }

    private fun pagesOn(network: Network) = SetupPages { network.openConnection(it) as HttpURLConnection }

    override fun onCleared() = hotspot.leave()
}

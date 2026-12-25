package app.sirium.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sirium.R
import app.sirium.protocol.FoundSpeaker
import app.sirium.setup.HomeNetwork
import app.sirium.setup.SetupStep
import app.sirium.speaker.SpeakerRepository

class SetupActions(
    val join: () -> Unit, val rescan: () -> Unit, val send: (HomeNetwork, String, String) -> Unit,
    val reset: () -> Unit, val done: (FoundSpeaker) -> Unit, val close: () -> Unit,
)

@Composable
fun SetupScreen(step: SetupStep, actions: SetupActions, modifier: Modifier = Modifier) = Page("Set up on Wi-Fi", actions.close, modifier) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (step) {
            is SetupStep.Start -> {
                if (step.problem.isNotEmpty()) Card(color = MaterialTheme.colorScheme.errorContainer) { Text(step.problem, color = MaterialTheme.colorScheme.onErrorContainer) }
                Card {
                    Heading("Before you start")
                    Text("1. Switch the speaker on and hold its SETUP button, on the back, for 7 seconds until the light flashes slowly. If it flashes fast, hold the button longer.")
                    Text("2. Have your Wi-Fi password ready. The speaker only works with 2.4 GHz Wi-Fi.")
                    Text("3. Tap Continue, then choose the network that starts with SIRIUMSetup_.")
                    Text("This phone leaves your Wi-Fi for a minute and returns by itself.", color = soft)
                }
                Button(actions.join, Modifier.fillMaxWidth()) { Text("Continue") }
            }
            SetupStep.Joining -> Busy("Connecting to the speaker", "Confirm the connection when Android asks. Reading the list of networks can take half a minute.")
            is SetupStep.Choose -> Choose(step, actions)
            SetupStep.Sending -> Busy("Sending the settings", "")
            SetupStep.Waiting -> Busy("Waiting for the speaker", "It restarts and joins your Wi-Fi. This takes about a minute.")
            is SetupStep.Done -> {
                Text("${step.speaker.name} is on your Wi-Fi", style = MaterialTheme.typography.headlineSmall)
                Button({ actions.done(step.speaker) }, Modifier.fillMaxWidth()) { Text("Start using it") }
            }
            is SetupStep.NotFound -> {
                Text("The speaker did not appear", style = MaterialTheme.typography.headlineSmall)
                Text("Most often the password was wrong. Also check that this phone is on “${step.ssid}” or the same router.", color = soft)
                Button(actions.reset, Modifier.fillMaxWidth()) { Text("Start again") }
            }
        }
    }
}

@Composable
private fun Choose(step: SetupStep.Choose, actions: SetupActions) {
    var network by remember { mutableStateOf<HomeNetwork?>(null) }
    var password by remember { mutableStateOf("") } // deliberately not saved across process restarts
    var visible by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(step.name) }
    if (step.problem.isNotEmpty()) Text(step.problem, color = MaterialTheme.colorScheme.error)
    val chosen = network
    if (chosen == null) {
        Card {
            Heading("Which Wi-Fi should it use?")
            if (step.networks.isEmpty()) Text("The speaker sees no networks.")
            step.networks.forEach { Line(it.ssid, if (it.open) "No password" else null, icon = R.drawable.ic_wifi, onClick = { network = it }) }
        }
        TextButton(actions.rescan) { Text("Search again") }
    } else {
        Card {
            Line(chosen.ssid, "Tap to choose another", icon = R.drawable.ic_wifi, onClick = { network = null; password = "" })
            if (!chosen.open) OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Wi-Fi password") },
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                trailingIcon = { TextButton({ visible = !visible }) { Text(if (visible) "Hide" else "Show") } },
            )
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Speaker name") })
        }
        Text(
            "The password goes straight to the speaker over its own setup network, which is not encrypted. The app does not keep it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            { actions.send(chosen, password, name) }, Modifier.fillMaxWidth(),
            enabled = SpeakerRepository.isValidName(name) && (chosen.open || password.length >= 8),
        ) { Text("Connect the speaker") }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Busy(title: String, detail: String) = Column(
    Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    LoadingIndicator(Modifier.size(96.dp))
    Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    if (detail.isNotEmpty()) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

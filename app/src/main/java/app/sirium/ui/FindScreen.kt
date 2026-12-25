package app.sirium.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sirium.R
import app.sirium.protocol.FoundSpeaker
import app.sirium.speaker.DEMO_IP
import app.sirium.speaker.Discovery
import app.sirium.speaker.Wifi

/** First launch, or when choosing another speaker. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FindScreen(wifi: Wifi?, onPick: (FoundSpeaker) -> Unit, onSetup: () -> Unit, modifier: Modifier = Modifier) {
    var round by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(true) }
    var found by remember { mutableStateOf(emptyList<FoundSpeaker>()) }
    var manual by remember { mutableStateOf(false) }
    LaunchedEffect(wifi, round) {
        found = emptyList()
        searching = wifi != null
        if (wifi != null) Discovery.search(wifi, 6000).collect { found = it }
        searching = false
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(160.dp), contentAlignment = Alignment.Center) {
            if (searching) LoadingIndicator(Modifier.size(120.dp))
            Symbol(R.drawable.ic_speaker, Modifier.size(48.dp), if (searching) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary)
        }
        Text(
            when {
                found.isNotEmpty() -> "Choose your speaker"
                wifi == null -> "Connect to Wi-Fi first"
                searching -> "Looking for your speaker"
                else -> "No speaker found"
            },
            style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
        )
        if (found.isEmpty()) Text(
            if (wifi == null) "The phone and the speaker must be on the same Wi-Fi."
            else "Make sure it is switched on and on the same Wi-Fi as this phone.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        found.forEach { Card { Line(it.name, it.ip, icon = R.drawable.ic_speaker, onClick = { onPick(it) }) } }
        if (!searching && wifi != null) Button({ round++ }) { Text("Search again") }
        Card {
            Line("Set it up on Wi-Fi", "For a new speaker, a reset one or a new router", icon = R.drawable.ic_wifi, onClick = onSetup)
            Line("Enter its address", "If you know the IP address", icon = R.drawable.ic_tune, onClick = { manual = true })
            Line("Try the app without a speaker", "Uses a pretend one", icon = R.drawable.ic_play, onClick = { onPick(FoundSpeaker(DEMO_IP, name = "Demo speaker")) })
        }
    }
    if (manual) {
        var text by remember { mutableStateOf("") }
        val valid = isIpv4(text)
        AlertDialog(
            onDismissRequest = { manual = false },
            title = { Text("Speaker address") },
            text = {
                OutlinedTextField(
                    text, { text = it }, singleLine = true, label = { Text("IP address") }, placeholder = { Text("192.168.0.10") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            },
            confirmButton = { TextButton({ manual = false; onPick(FoundSpeaker(text.trim())) }, enabled = valid) { Text("Connect") } },
            dismissButton = { TextButton({ manual = false }) { Text("Cancel") } },
        )
    }
}

fun isIpv4(text: String): Boolean {
    val parts = text.trim().split('.')
    return parts.size == 4 && parts.all { p -> p.length in 1..3 && p.all { it in '0'..'9' } && p.toInt() <= 255 }
}

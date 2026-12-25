package app.sirium.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.sirium.BuildConfig
import app.sirium.R
import app.sirium.protocol.Channel
import app.sirium.speaker.DEMO_IP
import app.sirium.speaker.Link
import app.sirium.speaker.SpeakerRepository
import app.sirium.speaker.SpeakerState

class SettingsActions(
    val rename: (String) -> Unit, val channel: (Channel) -> Unit, val speechTone: (Boolean) -> Unit, val artColors: (Boolean) -> Unit,
    val changeSpeaker: () -> Unit, val setup: () -> Unit, val log: () -> Unit, val licences: () -> Unit,
)

@Composable
fun SettingsScreen(speaker: SpeakerState, artColors: Boolean, actions: SettingsActions, modifier: Modifier = Modifier) {
    val online = speaker.link == Link.ONLINE
    var renaming by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineMedium)
        Card {
            Heading("Speaker")
            Line("Name", speaker.name, onClick = if (online) ({ renaming = true }) else null)
            Line("Plays", when (speaker.channel) {
                Channel.STEREO -> "Both channels"
                Channel.LEFT -> "The left channel, as half of a pair"
                Channel.RIGHT -> "The right channel, as half of a pair"
            })
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Channel.entries.forEachIndexed { i, c ->
                    SegmentedButton(speaker.channel == c, { actions.channel(c) }, SegmentedButtonDefaults.itemShape(i, Channel.entries.size), enabled = online) {
                        Text(c.name.lowercase().replaceFirstChar(Char::uppercase))
                    }
                }
            }
            if (speaker.speechTone != null) Line("Alexa tone", "The sound when you press the speaker’s Alexa button") {
                Switch(speaker.speechTone, actions.speechTone, Modifier.semantics { contentDescription = "Alexa tone" }, enabled = online)
            }
        }
        Card {
            Heading("Connection")
            speaker.rssi?.let { Line("Wi-Fi signal", signal(it), icon = R.drawable.ic_wifi) }
            if (speaker.ip != DEMO_IP) Line("Address", speaker.ip)
            if (speaker.firmware.isNotEmpty()) Line("Firmware", speaker.firmware)
            Line("Use another speaker", "Search again or enter an address", onClick = actions.changeSpeaker)
            Line("Set up a speaker on Wi-Fi", "For a new speaker, a reset one or a new router", onClick = actions.setup)
        }
        Card {
            Heading("App")
            Line("Colours from the album cover", "Otherwise from your wallpaper") {
                Switch(artColors, actions.artColors, Modifier.semantics { contentDescription = "Colours from the album cover" })
            }
            Line("AirPlay log", "For finding out why something does not work", onClick = actions.log)
            Line("Open-source licences", "Version ${BuildConfig.VERSION_NAME}", onClick = actions.licences)
        }
    }

    if (renaming) {
        var text by remember { mutableStateOf(speaker.name) }
        val valid = SpeakerRepository.isValidName(text)
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename the speaker") },
            text = {
                OutlinedTextField(
                    text, { text = it }, singleLine = true, isError = !valid, label = { Text("Name") },
                    supportingText = { Text(if (valid || text.isBlank()) "Also shown in Spotify and AirPlay" else "That name is too long") },
                )
            },
            confirmButton = { TextButton({ actions.rename(text); renaming = false }, enabled = valid) { Text("Save") } },
            dismissButton = { TextButton({ renaming = false }) { Text("Cancel") } },
        )
    }
}

private fun signal(rssi: Int) = when {
    rssi >= -55 -> "Excellent"
    rssi >= -67 -> "Good"
    rssi >= -75 -> "Weak. Music may stutter"
    else -> "Very weak. Move the speaker or the router"
}

/** A plain page with a back arrow. */
@Composable
fun Page(title: String, back: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxSize()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(painterResource(R.drawable.ic_back), "Back") }
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        content()
    }
}

@Composable
fun LogPage(lines: List<String>, back: () -> Unit, modifier: Modifier = Modifier) = Page("AirPlay log", back, modifier) {
    if (lines.isEmpty()) Text("Nothing yet. Turn AirPlay on first.", Modifier.padding(20.dp))
    SelectionContainer(Modifier.horizontalScroll(rememberScrollState())) {
        LazyColumn(Modifier.padding(horizontal = 16.dp)) {
            items(lines) { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, softWrap = false) }
        }
    }
}

@Composable
fun LicencesPage(text: String, back: () -> Unit, modifier: Modifier = Modifier) = Page("Open-source licences", back, modifier) {
    Text(text, Modifier.verticalScroll(rememberScrollState()).padding(20.dp), style = MaterialTheme.typography.bodySmall)
}

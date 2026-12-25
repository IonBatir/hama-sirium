package app.sirium.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.sirium.R
import app.sirium.airplay.AirPlayPhase
import app.sirium.airplay.AirPlayState
import app.sirium.airplay.summary
import app.sirium.playback.CastPhase
import app.sirium.playback.CastState

class SourceActions(
    val airPlay: (Boolean) -> Unit, val cast: () -> Unit, val stopCast: () -> Unit,
    val spotify: () -> Unit, val battery: () -> Unit,
)

@Composable
fun SourcesScreen(
    speakerName: String, demo: Boolean, online: Boolean, airPlayOn: Boolean, airPlay: AirPlayState, cast: CastState,
    batteryRestricted: Boolean, spotifyInstalled: Boolean, actions: SourceActions, modifier: Modifier = Modifier,
) {
    var askToReplace by remember { mutableStateOf(false) }
    val error = MaterialTheme.colorScheme.error
    val soft = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Sources", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineMedium)

        Card {
            Title(R.drawable.ic_airplay, "AirPlay", "Play from an iPhone, iPad or Mac") {
                Switch(airPlayOn && !demo, actions.airPlay, Modifier.semantics { contentDescription = "AirPlay" }, enabled = !demo)
            }
            if (demo) {
                Text("Not available with the demo speaker.", color = soft)
            } else if (airPlayOn) {
                Text(airPlay.summary, style = MaterialTheme.typography.titleSmall, color = if (airPlay.phase == AirPlayPhase.PROBLEM) error else MaterialTheme.colorScheme.primary)
                if (airPlay.problem.isNotEmpty()) Text(airPlay.problem, color = soft)
                else Text("On the Apple device, choose “${airPlay.name.ifEmpty { speakerName }}” in the AirPlay menu.", color = soft)
                if (batteryRestricted) {
                    Text("Android may stop AirPlay when the screen is off, to save battery.", color = soft)
                    FilledTonalButton(actions.battery) { Text("Let it run in the background") }
                }
            } else {
                Text("This phone does the forwarding, so it has to be at home and switched on.", color = soft)
            }
        }

        Card {
            Title(R.drawable.ic_phone_audio, "This phone", "Send what this phone plays to the speaker")
            when (cast.phase) {
                CastPhase.PLAYING, CastPhase.STARTING -> {
                    Text(if (cast.phase == CastPhase.PLAYING) "Playing on the speaker" else "Starting…", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    if (cast.blockedApp) Text("Silent: the app that is playing does not allow its sound to be captured.", color = error)
                    Button(actions.stopCast) { Text("Stop") }
                }
                else -> {
                    if (cast.phase == CastPhase.PROBLEM) Text(cast.problem, color = error)
                    Text("Android asks to share the screen, but only sound is sent. Some apps do not allow this and stay silent.", color = soft)
                    Button({ if (airPlay.active) askToReplace = true else actions.cast() }, enabled = online && !demo) { Text("Start casting") }
                }
            }
        }

        Card {
            Title(R.drawable.ic_music, "Spotify", "The speaker has Spotify Connect built in")
            Text("In Spotify, tap the devices button and choose “$speakerName”.", color = soft)
            if (spotifyInstalled) FilledTonalButton(actions.spotify) { Text("Open Spotify") }
        }
    }

    if (askToReplace) AlertDialog(
        onDismissRequest = { askToReplace = false },
        title = { Text("Interrupt AirPlay?") },
        text = { Text("An Apple device is using the speaker. Casting this phone takes over.") },
        confirmButton = { TextButton({ askToReplace = false; actions.cast() }) { Text("Cast this phone") } },
        dismissButton = { TextButton({ askToReplace = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Title(@DrawableRes icon: Int, title: String, detail: String, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            Symbol(icon, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

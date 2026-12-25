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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sirium.R
import app.sirium.playback.CastPhase
import app.sirium.playback.CastState

class SourceActions(
    val cast: () -> Unit, val stopCast: () -> Unit, val spotify: () -> Unit,
)

@Composable
fun SourcesScreen(
    speakerName: String, demo: Boolean, online: Boolean, cast: CastState,
    spotifyInstalled: Boolean, actions: SourceActions, modifier: Modifier = Modifier,
) {
    val error = MaterialTheme.colorScheme.error
    val soft = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Sources", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineMedium)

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
                    Button(actions.cast, enabled = online && !demo) { Text("Start casting") }
                }
            }
        }

        Card {
            Title(R.drawable.ic_music, "Spotify", "The speaker has Spotify Connect built in")
            Text("In Spotify, tap the devices button and choose “$speakerName”.", color = soft)
            if (spotifyInstalled) FilledTonalButton(actions.spotify) { Text("Open Spotify") }
        }
    }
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

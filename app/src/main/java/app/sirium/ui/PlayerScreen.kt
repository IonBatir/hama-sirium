package app.sirium.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sirium.R
import app.sirium.playback.Artwork
import app.sirium.playback.CastState
import app.sirium.playback.Origin
import app.sirium.playback.Playback
import app.sirium.playback.label
import app.sirium.speaker.Link
import app.sirium.speaker.SpeakerState
import kotlinx.coroutines.delay

class PlayerActions(
    val toggle: () -> Unit, val next: () -> Unit, val previous: () -> Unit, val seek: (Long) -> Unit,
    val volume: (Int) -> Unit, val mute: (Boolean) -> Unit, val retry: () -> Unit, val sources: () -> Unit,
)

@Composable
fun PlayerScreen(speaker: SpeakerState, playback: Playback, cast: CastState, art: Artwork?, actions: PlayerActions, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        val pictureWidth = minOf(maxWidth - 48.dp, maxHeight * 0.31f)
        val picture: @Composable (Modifier) -> Unit = { Picture(playback, art, it) }
        if (wide) {
            Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                picture(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Status(speaker, actions.retry)
                    Details(speaker, playback, cast, actions)
                    Volume(speaker, actions)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Status(speaker, actions.retry)
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    picture(Modifier.widthIn(max = pictureWidth).aspectRatio(1f))
                    Details(speaker, playback, cast, actions)
                }
                Volume(speaker, actions) // outside the scrolling part, so it is always in reach
            }
        }
    }
}

@Composable
private fun Status(speaker: SpeakerState, retry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(speaker.name.ifEmpty { "Speaker" }, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val dot = when (speaker.link) {
                    Link.ONLINE -> colors.primary
                    Link.CONNECTING -> colors.outline
                    else -> colors.error
                }
                Box(Modifier.size(8.dp).background(dot, CircleShape))
                Text(
                    when (speaker.link) {
                        Link.ONLINE -> "Connected"
                        Link.CONNECTING -> "Connecting…"
                        Link.OFFLINE -> "Not reachable. Is it switched on?"
                        Link.NO_WIFI -> "This phone is not on Wi-Fi"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                )
            }
        }
        if (speaker.link == Link.OFFLINE) FilledTonalButton(onClick = retry) { Text("Try again") }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Picture(playback: Playback, art: Artwork?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    AnimatedContent(art to playback.origin, modifier, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "picture") { (cover, origin) ->
        if (cover != null) {
            Image(
                cover.bitmap.asImageBitmap(), contentDescription = "Album cover", contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(36.dp)),
            )
        } else {
            val (shape, icon) = when (origin) {
                Origin.IDLE -> MaterialShapes.Cookie9Sided to R.drawable.ic_speaker
                Origin.AIRPLAY -> MaterialShapes.Cookie12Sided to R.drawable.ic_airplay
                Origin.CAST -> MaterialShapes.Cookie7Sided to R.drawable.ic_phone_audio
                Origin.BLUETOOTH, Origin.EXTERNAL -> MaterialShapes.Cookie6Sided to R.drawable.ic_bluetooth
                else -> MaterialShapes.Cookie4Sided to R.drawable.ic_music
            }
            val idle = origin == Origin.IDLE
            Box(
                Modifier.fillMaxSize().padding(12.dp).clip(shape.toShape())
                    .background(if (idle) colors.surfaceContainerHigh else colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Symbol(icon, Modifier.fillMaxSize(0.36f), if (idle) colors.onSurfaceVariant else colors.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun Details(speaker: SpeakerState, playback: Playback, cast: CastState, actions: PlayerActions) {
    val online = speaker.link == Link.ONLINE
    Column(Modifier.fillMaxWidth().widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                playback.title.ifEmpty { playback.origin.label }, Modifier.basicMarquee(),
                style = MaterialTheme.typography.headlineMedium, maxLines = 1,
            )
            val second = when {
                playback.origin == Origin.IDLE -> "Pick a source to start listening"
                playback.origin == Origin.CAST && cast.blockedApp -> "Silent: the app that is playing does not allow its sound to be captured"
                playback.origin == Origin.CAST -> if (playback.playing) "Everything you play here comes out of the speaker" else "Starting…"
                playback.artist.isNotEmpty() -> playback.artist
                playback.origin == Origin.AIRPLAY -> "From an Apple device"
                playback.origin == Origin.EXTERNAL -> "Controlled on the connected device"
                playback.title.isNotEmpty() -> playback.album
                else -> ""
            }
            if (second.isNotEmpty()) Text(second, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (playback.title.isNotEmpty()) Text("via ${playback.origin.label}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        if (playback.durationMs > 0) Progress(playback, online, actions.seek)
        if (playback.origin == Origin.IDLE) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Button(onClick = actions.sources, enabled = true) { Text("Choose a source") }
            }
        } else if (playback.canPlayPause || playback.canStop) {
            Transport(playback, actions)
        }
    }
}

@Composable
private fun Volume(speaker: SpeakerState, actions: PlayerActions) =
    VolumeBar(speaker.volume, speaker.muted, speaker.link == Link.ONLINE, actions.volume, actions.mute)

@Composable
private fun Progress(playback: Playback, online: Boolean, seek: (Long) -> Unit) {
    var position by remember { mutableLongStateOf(playback.positionMs) }
    var dragged by remember { mutableStateOf(false) }
    var dragTo by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playback.positionMs, playback.playing) {
        position = playback.positionMs
        while (playback.playing) { delay(500); position = (position + 500).coerceAtMost(playback.durationMs) }
    }
    val shown = if (dragged) dragTo.toLong() else position
    Column {
        Slider(
            value = shown.toFloat().coerceIn(0f, playback.durationMs.toFloat()),
            onValueChange = { dragged = true; dragTo = it },
            onValueChangeFinished = { seek(dragTo.toLong()); position = dragTo.toLong(); dragged = false },
            valueRange = 0f..playback.durationMs.toFloat(),
            enabled = online && playback.canSeek,
            modifier = Modifier.semantics { contentDescription = "Position in the song" },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clock(shown), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(clock(playback.durationMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Transport(playback: Playback, actions: PlayerActions) {
    // Square while playing, round while paused, as in Android's own media controls
    val corner by animateDpAsState(if (playback.playing) 28.dp else 44.dp, label = "corner")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        if (playback.canPrevious) FilledTonalIconButton(actions.previous, Modifier.size(width = 72.dp, height = 64.dp)) {
            Icon(painterResource(R.drawable.ic_previous), "Previous", Modifier.size(32.dp))
        }
        FilledIconButton(actions.toggle, Modifier.size(width = 112.dp, height = 88.dp), shape = RoundedCornerShape(corner)) {
            val (icon, label) = when {
                playback.canStop -> R.drawable.ic_stop to "Stop"
                playback.playing -> R.drawable.ic_pause to "Pause"
                else -> R.drawable.ic_play to "Play"
            }
            Icon(painterResource(icon), label, Modifier.size(44.dp))
        }
        if (playback.canNext) FilledTonalIconButton(actions.next, Modifier.size(width = 72.dp, height = 64.dp)) {
            Icon(painterResource(R.drawable.ic_next), "Next", Modifier.size(32.dp))
        }
    }
}

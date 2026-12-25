package app.sirium.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sirium.R
import kotlin.math.roundToInt

@Composable
fun Symbol(@DrawableRes id: Int, modifier: Modifier = Modifier.size(24.dp), tint: Color = androidx.compose.material3.LocalContentColor.current) =
    Icon(painterResource(id), contentDescription = null, modifier = modifier, tint = tint)

@Composable
fun Card(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = color) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** One settings line. */
@Composable
fun Line(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = { if (onClick != null) Symbol(R.drawable.ic_chevron, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
) {
    Row(
        modifier.fillMaxWidth().let { if (onClick != null) it.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick) else it }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (icon != null) Symbol(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!detail.isNullOrEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)

/** The whole bar is the handle: drag anywhere, or tap to jump a little way. */
@Composable
fun VolumeBar(volume: Int, muted: Boolean, enabled: Boolean, onVolume: (Int) -> Unit, onMute: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val current by rememberUpdatedState(volume)
    val send by rememberUpdatedState(onVolume)
    var dragging by remember { mutableStateOf(false) }
    var exact by remember { mutableFloatStateOf(0f) }
    val shown = if (dragging) exact.roundToInt() else volume
    val track = colors.surfaceContainerHighest
    val fill = if (!enabled || muted) colors.onSurface.copy(alpha = 0.24f) else colors.primary

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(onClick = { onMute(!muted) }, enabled = enabled, modifier = Modifier.size(56.dp)) {
            Icon(
                painterResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume),
                contentDescription = if (muted) "Unmute" else "Mute",
            )
        }
        Box(
            Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(20.dp))
                .drawBehind {
                    drawRect(track)
                    val w = size.width * shown / 100f
                    if (w > 0) drawRoundRect(fill, Offset(-size.height, 0f), Size(w + size.height, size.height), CornerRadius(12.dp.toPx()))
                }
                .semantics {
                    contentDescription = "Speaker volume"
                    stateDescription = if (muted) "Muted" else "$shown percent"
                    progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), 0f..100f)
                    setProgress { send(it.roundToInt()); true }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    // Relative drag: touching the bar must never make the speaker suddenly loud
                    detectHorizontalDragGestures(
                        onDragStart = { exact = current.toFloat(); dragging = true },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, amount ->
                        change.consume()
                        val before = exact.roundToInt()
                        exact = (exact + amount / size.width * 100f).coerceIn(0f, 100f)
                        val after = exact.roundToInt()
                        if (after != before) {
                            if (after / 10 != before / 10) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            send(after)
                        }
                    }
                }
                .pointerInput(enabled) {
                    if (enabled) detectTapGestures { send(current + if (it.x > size.width * current / 100f) 2 else -2) }
                },
        )
        // As wide as the mute button, which keeps the bar in the middle
        Text(
            "$shown",
            Modifier.width(56.dp).clearAndSetSemantics {}, // the bar already says it
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface.copy(alpha = if (enabled && !muted) 1f else 0.38f),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

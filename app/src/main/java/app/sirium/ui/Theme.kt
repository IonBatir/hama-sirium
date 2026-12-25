package app.sirium.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils

/** Wallpaper colours, or colours built around [seed] (taken from the album cover). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SiriumTheme(seed: Int?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = remember(seed, dark) {
        when {
            seed != null -> schemeFrom(seed, dark)
            dark -> dynamicDarkColorScheme(context)
            else -> dynamicLightColorScheme(context)
        }
    }
    MaterialExpressiveTheme(colorScheme = scheme.animated(), motionScheme = MotionScheme.expressive(), content = content)
}

private fun schemeFrom(seed: Int, dark: Boolean): ColorScheme {
    val hct = FloatArray(3).also { ColorUtils.colorToM3HCT(seed, it) }
    val hue = hct[0]
    val chroma = hct[1]
    // A nearly grey cover should give a nearly grey theme
    val strength = (chroma / 36f).coerceAtMost(1f)
    fun p(tone: Int) = tone(hue, 44f * strength, tone)
    fun s(tone: Int) = tone(hue, 18f * strength, tone)
    fun t(tone: Int) = tone((hue + 60f) % 360f, 26f * strength, tone)
    fun n(tone: Int) = tone(hue, 6f * strength, tone)
    fun v(tone: Int) = tone(hue, 9f * strength, tone)
    return if (dark) darkColorScheme(
        primary = p(80), onPrimary = p(20), primaryContainer = p(30), onPrimaryContainer = p(90), inversePrimary = p(40),
        secondary = s(80), onSecondary = s(20), secondaryContainer = s(30), onSecondaryContainer = s(90),
        tertiary = t(80), onTertiary = t(20), tertiaryContainer = t(30), onTertiaryContainer = t(90),
        background = n(6), onBackground = n(90), surface = n(6), onSurface = n(90),
        surfaceVariant = v(30), onSurfaceVariant = v(80), surfaceTint = p(80),
        inverseSurface = n(90), inverseOnSurface = n(20), outline = v(60), outlineVariant = v(30),
        surfaceBright = n(24), surfaceDim = n(6), surfaceContainerLowest = n(4), surfaceContainerLow = n(10),
        surfaceContainer = n(12), surfaceContainerHigh = n(17), surfaceContainerHighest = n(22),
    ) else lightColorScheme(
        primary = p(40), onPrimary = p(100), primaryContainer = p(90), onPrimaryContainer = p(30), inversePrimary = p(80),
        secondary = s(40), onSecondary = s(100), secondaryContainer = s(90), onSecondaryContainer = s(30),
        tertiary = t(40), onTertiary = t(100), tertiaryContainer = t(90), onTertiaryContainer = t(30),
        background = n(98), onBackground = n(10), surface = n(98), onSurface = n(10),
        surfaceVariant = v(90), onSurfaceVariant = v(30), surfaceTint = p(40),
        inverseSurface = n(20), inverseOnSurface = n(95), outline = v(50), outlineVariant = v(80),
        surfaceBright = n(98), surfaceDim = n(87), surfaceContainerLowest = n(100), surfaceContainerLow = n(96),
        surfaceContainer = n(94), surfaceContainerHigh = n(92), surfaceContainerHighest = n(90),
    )
}

private fun tone(hue: Float, chroma: Float, tone: Int) = Color(ColorUtils.M3HCTToColor(hue, chroma, tone.toFloat()))

/** Fades between covers instead of flashing. */
@Composable
private fun ColorScheme.animated(): ColorScheme {
    @Composable fun a(c: Color) = animateColorAsState(c, tween(600), label = "theme").value
    return copy(
        primary = a(primary), onPrimary = a(onPrimary), primaryContainer = a(primaryContainer), onPrimaryContainer = a(onPrimaryContainer),
        secondary = a(secondary), secondaryContainer = a(secondaryContainer), onSecondaryContainer = a(onSecondaryContainer),
        tertiaryContainer = a(tertiaryContainer), onTertiaryContainer = a(onTertiaryContainer),
        background = a(background), onBackground = a(onBackground), surface = a(surface), onSurface = a(onSurface),
        onSurfaceVariant = a(onSurfaceVariant), surfaceContainer = a(surfaceContainer), surfaceContainerHigh = a(surfaceContainerHigh),
        surfaceContainerHighest = a(surfaceContainerHighest), surfaceContainerLow = a(surfaceContainerLow),
    )
}

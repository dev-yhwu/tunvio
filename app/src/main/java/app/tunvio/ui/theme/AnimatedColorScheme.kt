package app.tunvio.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color

/**
 * Full-app dynamic theme crossfade (v1.6.0): when the playing song changes,
 * the whole MaterialTheme shifts to the new artwork palette. Every colour
 * token tweens over 450ms instead of swapping instantly, so the change
 * reads as a smooth shift, not a flash.
 *
 * One short tween, no blur, no extra layers: the animation only re-runs
 * composables that actually read a colour, and it costs nothing once the
 * tween settles. On first composition each token starts at its target, so
 * cold start shows no animation at all.
 */
@Composable
fun animatedColorScheme(target: ColorScheme): ColorScheme {
    return ColorScheme(
        primary = animatedThemeColor(target.primary),
        onPrimary = animatedThemeColor(target.onPrimary),
        primaryContainer = animatedThemeColor(target.primaryContainer),
        onPrimaryContainer = animatedThemeColor(target.onPrimaryContainer),
        inversePrimary = animatedThemeColor(target.inversePrimary),
        secondary = animatedThemeColor(target.secondary),
        onSecondary = animatedThemeColor(target.onSecondary),
        secondaryContainer = animatedThemeColor(target.secondaryContainer),
        onSecondaryContainer = animatedThemeColor(target.onSecondaryContainer),
        tertiary = animatedThemeColor(target.tertiary),
        onTertiary = animatedThemeColor(target.onTertiary),
        tertiaryContainer = animatedThemeColor(target.tertiaryContainer),
        onTertiaryContainer = animatedThemeColor(target.onTertiaryContainer),
        background = animatedThemeColor(target.background),
        onBackground = animatedThemeColor(target.onBackground),
        surface = animatedThemeColor(target.surface),
        onSurface = animatedThemeColor(target.onSurface),
        surfaceVariant = animatedThemeColor(target.surfaceVariant),
        onSurfaceVariant = animatedThemeColor(target.onSurfaceVariant),
        surfaceTint = animatedThemeColor(target.surfaceTint),
        inverseSurface = animatedThemeColor(target.inverseSurface),
        inverseOnSurface = animatedThemeColor(target.inverseOnSurface),
        error = animatedThemeColor(target.error),
        onError = animatedThemeColor(target.onError),
        errorContainer = animatedThemeColor(target.errorContainer),
        onErrorContainer = animatedThemeColor(target.onErrorContainer),
        outline = animatedThemeColor(target.outline),
        outlineVariant = animatedThemeColor(target.outlineVariant),
        scrim = animatedThemeColor(target.scrim),
        surfaceBright = animatedThemeColor(target.surfaceBright),
        surfaceContainer = animatedThemeColor(target.surfaceContainer),
        surfaceContainerHigh = animatedThemeColor(target.surfaceContainerHigh),
        surfaceContainerHighest = animatedThemeColor(target.surfaceContainerHighest),
        surfaceContainerLow = animatedThemeColor(target.surfaceContainerLow),
        surfaceContainerLowest = animatedThemeColor(target.surfaceContainerLowest),
        surfaceDim = animatedThemeColor(target.surfaceDim),
        primaryFixed = animatedThemeColor(target.primaryFixed),
        primaryFixedDim = animatedThemeColor(target.primaryFixedDim),
        onPrimaryFixed = animatedThemeColor(target.onPrimaryFixed),
        onPrimaryFixedVariant = animatedThemeColor(target.onPrimaryFixedVariant),
        secondaryFixed = animatedThemeColor(target.secondaryFixed),
        secondaryFixedDim = animatedThemeColor(target.secondaryFixedDim),
        onSecondaryFixed = animatedThemeColor(target.onSecondaryFixed),
        onSecondaryFixedVariant = animatedThemeColor(target.onSecondaryFixedVariant),
        tertiaryFixed = animatedThemeColor(target.tertiaryFixed),
        tertiaryFixedDim = animatedThemeColor(target.tertiaryFixedDim),
        onTertiaryFixed = animatedThemeColor(target.onTertiaryFixed),
        onTertiaryFixedVariant = animatedThemeColor(target.onTertiaryFixedVariant),
    )
}

@Composable
private fun animatedThemeColor(target: Color): Color {
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 450),
        label = "tunvio-theme-color",
    )
    return animated
}

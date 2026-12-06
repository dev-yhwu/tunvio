package app.tunvio.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import app.tunvio.data.local.AccentMode
import app.tunvio.data.local.ThemeMode
import app.tunvio.data.repository.ThemeUiState
import app.tunvio.shared.platform.ApplySystemBars
import app.tunvio.shared.platform.rememberSystemDynamicScheme

/** Shared composition local indicating whether the active theme is dark mode. */
val LocalIsDarkTheme = staticCompositionLocalOf { true }

/** Shared composition local indicating whether navigation tabs are hidden. */
val LocalHideNavTabs = staticCompositionLocalOf { false }

/**
 * Liquid-glass material switch, shared so both platforms' chrome agrees.
 * Android keeps the Backdrop-backed rendering (ui/theme/LiquidGlass.kt in
 * :app); desktop reads the same token for its tonal surfaces.
 *
 * The no-provider fallback is TRUE (v1.18.0): glass is the product default,
 * so a surface composed before the theme state lands — or outside the
 * provider entirely — must render the glass (Modern) look, never silently
 * fall back to the flat Classic rendering. TunvioTheme always provides the
 * stored value explicitly; this default only governs the unprovided case.
 */
val LocalLiquidGlass = staticCompositionLocalOf { true }

/** Material 3 (rather than glass) navigation bar switch. */
val LocalMd3NavBar = staticCompositionLocalOf { false }

/**
 * The single KatMusic theme used by Android and desktop alike.
 *
 * Android's existing Kyant0 Backdrop sources still wrap this at the app root;
 * the theme only decides schemes, typography, shapes and the shared
 * composition locals.
 */
@Composable
fun TunvioTheme(
    themeState: ThemeUiState,
    content: @Composable () -> Unit,
) {
    val isSystemDark = isSystemInDarkTheme()
    val isDark = when (themeState.themeMode) {
        ThemeMode.SYSTEM -> isSystemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    // Dynamic accent (Android 12+ wallpaper palette) only applies when nothing
    // more specific is active: now-playing artwork and the KatMusic signature
    // theme both win over the wallpaper.
    val useSystemDynamic = themeState.mode == AccentMode.DYNAMIC &&
        !themeState.isNowPlayingThemed &&
        !themeState.isTunvioTheme
    val systemDynamic = if (useSystemDynamic) rememberSystemDynamicScheme(isDark, themeState.amoled) else null

    val activeColorScheme = when {
        themeState.isTunvioTheme && isDark -> themeState.darkColorScheme
        themeState.isTunvioTheme && !isDark -> themeState.lightColorScheme
        systemDynamic != null -> systemDynamic
        isDark -> themeState.darkColorScheme
        else -> themeState.lightColorScheme
    }

    ApplySystemBars(isDark)

    MaterialTheme(
        colorScheme = activeColorScheme,
        typography = rememberKatMusicTypography(
            customFont = themeState.useCustomFont,
            boldFont = themeState.useBoldFont,
        ),
        shapes = TunvioShapes,
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            CompositionLocalProvider(
                LocalLiquidGlass provides themeState.liquidGlass,
                LocalMd3NavBar provides themeState.md3NavBar,
                LocalHideNavTabs provides themeState.hideNavTabs,
                LocalIsDarkTheme provides isDark,
            ) {
                content()
            }
        }
    }
}

package app.tunvio.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Rebuilds the app's Material You scheme from a single source hue, mirroring
 * `_applyMaterialYouScheme()` / `_applyMonochromeScheme()` in the legacy
 * app.js. This is intentionally NOT Android's HCT dynamic colour: using that
 * here would shift every colour relationship in the app and count as a
 * redesign. This is a literal, faithful port so nothing has to be
 * re-approved visually — and it is pure Compose, so desktop gets the same
 * palettes for free.
 */
object PaletteBuilder {

    /** Chroma levels (CSS HSL %), match app.js constants exactly. */
    private const val CHROMA_PRIMARY = 30
    private const val CHROMA_SECONDARY = 14
    private const val CHROMA_TERTIARY = 22
    private const val CHROMA_NEUTRAL = 5
    private const val CHROMA_NEUTRAL_VARIANT = 8

    /** Extracts just the hue (0-360) from a hex colour — the only component
     *  app.js's _hexToHsl() result that _applyMaterialYouScheme() uses. */
    fun hueOf(hex: String): Int {
        val clean = hex.removePrefix("#")
        if (clean.length < 6) return 0
        val rgb = clean.take(6).toIntOrNull(16) ?: return 0
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        if (max == min) return 0
        val d = max - min
        val h = when (max) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f))
            g -> ((b - r) / d + 2f)
            else -> ((r - g) / d + 4f)
        } / 6f
        return (h * 360f).roundToInt().let { ((it % 360) + 360) % 360 }
    }

    /** Full dynamic dark scheme, seeded from [hex]'s hue. Matches _applyMaterialYouScheme(). */
    fun buildScheme(hex: String, amoled: Boolean, liquidGlass: Boolean = false): ColorScheme =
        buildDarkScheme(hex, amoled, liquidGlass)

    /** Dark scheme, seeded from [hex]'s hue. */
    fun buildDarkScheme(hex: String, amoled: Boolean, liquidGlass: Boolean = false): ColorScheme {
        val h = hueOf(hex)
        val hT = (h + 60) % 360
        return build(
            primaryHue = h,
            secondaryHue = h,
            tertiaryHue = hT,
            neutralHue = h,
            amoled = amoled,
        )
    }

    /** Full dynamic light scheme, seeded from [hex]'s hue. */
    fun buildLightScheme(hex: String, liquidGlass: Boolean = false): ColorScheme {
        val h = hueOf(hex)
        val hT = (h + 60) % 360
        return buildLight(
            primaryHue = h,
            secondaryHue = h,
            tertiaryHue = hT,
            neutralHue = h,
            monochrome = false,
        )
    }

    /** Pure grayscale dark scheme (all chroma = 0). Matches _applyMonochromeScheme(). */
    fun buildMonochromeScheme(amoled: Boolean, liquidGlass: Boolean = false): ColorScheme =
        buildMonochromeDarkScheme(amoled, liquidGlass)

    /** Pure grayscale dark scheme. */
    fun buildMonochromeDarkScheme(amoled: Boolean, liquidGlass: Boolean = false): ColorScheme = build(
        primaryHue = 0,
        secondaryHue = 0,
        tertiaryHue = 0,
        neutralHue = 0,
        amoled = amoled,
        monochrome = true,
    )

    /** Pure grayscale light scheme (all chroma = 0). */
    fun buildMonochromeLightScheme(liquidGlass: Boolean = false): ColorScheme = buildLight(
        primaryHue = 0,
        secondaryHue = 0,
        tertiaryHue = 0,
        neutralHue = 0,
        monochrome = true,
    )

    /**
     * Tunvio Signature Dark Scheme: cyan primary flowing to violet
     * secondary — the same ramp as the Tunvio wave-bars logo — on a deep
     * navy near-black. This is Tunvio's own identity palette; it replaces
     * the upstream KatMusic blue signature scheme.
     */
    fun buildTunvioDarkScheme(amoled: Boolean, liquidGlass: Boolean = false): ColorScheme {
        val cyan = Color(0xFF4CC9F0)
        val violet = Color(0xFF9D7BFF)
        val deepNavy = Color(0xFF0B0A18)
        val navySurface = Color(0xFF131022)

        val backgroundCol = if (amoled) Color.Black else deepNavy
        val surfaceCol = if (amoled) Color.Black else navySurface
        val surfaceLowCol = if (amoled) Color.Black else Color(0xFF0F0D1E)
        val surfaceLowestCol = if (amoled) Color.Black else Color(0xFF070613)

        return darkColorScheme(
            primary = cyan,
            onPrimary = Color(0xFF06222E),
            primaryContainer = Color(0xFF0E4A63),
            onPrimaryContainer = Color(0xFFD3F2FF),

            secondary = violet,
            onSecondary = Color(0xFF240A52),
            secondaryContainer = Color(0xFF3E2683),
            onSecondaryContainer = Color(0xFFE7DEFF),

            tertiary = Color(0xFFB79CFF),
            onTertiary = Color(0xFF2B0A54),
            tertiaryContainer = Color(0xFF4B2A86),
            onTertiaryContainer = Color(0xFFEFE7FF),

            error = Color(0xFFFFB4AB),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),
            onError = Color(0xFF690005),

            background = backgroundCol,
            onBackground = Color(0xFFEFEDFF),
            surface = surfaceCol,
            onSurface = Color(0xFFEFEDFF),
            surfaceContainer = Color(0xFF181430),
            surfaceContainerHigh = Color(0xFF201B40),
            surfaceContainerHighest = Color(0xFF2B2452),
            surfaceContainerLow = surfaceLowCol,
            surfaceContainerLowest = surfaceLowestCol,
            surfaceVariant = Color(0xFF231D42),
            onSurfaceVariant = Color(0xFFBDB6DE),

            outline = Color(0xFF7E76A8),
            outlineVariant = Color(0xFF37315C),

            inverseSurface = Color(0xFFEFEDFF),
            inverseOnSurface = deepNavy,
            inversePrimary = Color(0xFF0284C7),
            scrim = Color.Black,
        )
    }

    /**
     * Tunvio Signature Light Scheme: deep sky-cyan primary and violet
     * secondary over faintly navy-tinted near-white surfaces — the light
     * side of the logo's cyan-to-violet ramp.
     */
    fun buildTunvioLightScheme(liquidGlass: Boolean = false): ColorScheme {
        val cyan = Color(0xFF0284C7)
        val violet = Color(0xFF6D28D9)
        val deepNavy = Color(0xFF12101F)

        return lightColorScheme(
            primary = cyan,
            onPrimary = Color.White,
            primaryContainer = Color(0xFFD8F1FD),
            onPrimaryContainer = Color(0xFF062A3D),

            secondary = violet,
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFE9E2FF),
            onSecondaryContainer = Color(0xFF240A52),

            tertiary = Color(0xFF7C3AED),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFEFE7FF),
            onTertiaryContainer = Color(0xFF2B0A54),

            error = Color(0xFFBA1A1A),
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410002),
            onError = Color.White,

            background = Color(0xFFF8F9FF),
            onBackground = deepNavy,
            surface = Color(0xFFF8F9FF),
            onSurface = deepNavy,
            surfaceContainer = Color(0xFFE9E8F6),
            surfaceContainerHigh = Color(0xFFDFDDF0),
            surfaceContainerHighest = Color(0xFFD2CFEA),
            surfaceContainerLow = Color(0xFFF1F0FA),
            surfaceContainerLowest = Color.White,
            surfaceVariant = Color(0xFFE4E2F2),
            onSurfaceVariant = Color(0xFF45415E),

            outline = Color(0xFF6F6A8C),
            outlineVariant = Color(0xFFC9C5DE),

            inverseSurface = deepNavy,
            inverseOnSurface = Color(0xFFEFEDFF),
            inversePrimary = Color(0xFF4CC9F0),
            scrim = Color.Black,
        )
    }

    private fun build(
        primaryHue: Int,
        secondaryHue: Int,
        tertiaryHue: Int,
        neutralHue: Int,
        amoled: Boolean,
        monochrome: Boolean = false,
    ): ColorScheme {
        val cP = if (monochrome) 0 else CHROMA_PRIMARY
        val cS = if (monochrome) 0 else CHROMA_SECONDARY
        val cT = if (monochrome) 0 else CHROMA_TERTIARY
        val cN = if (monochrome) 0 else CHROMA_NEUTRAL
        val cNV = if (monochrome) 0 else CHROMA_NEUTRAL_VARIANT

        val bgL = if (amoled) 0 else 6
        val sc1L = if (amoled) 4 else 11
        val sc2L = if (amoled) 8 else 16
        val sc3L = if (amoled) 12 else 20

        val backgroundCol = if (amoled) Color.Black else hsl(neutralHue, cN, bgL)
        val surfaceCol = if (amoled) Color.Black else hsl(neutralHue, cN, bgL)
        val surfaceLowCol = if (amoled) Color.Black else hsl(neutralHue, cN, bgL)
        val surfaceLowestCol = if (amoled) Color.Black else hsl(neutralHue, cN, (bgL - 2).coerceAtLeast(0))

        return darkColorScheme(
            primary = hsl(primaryHue, cP, 82),
            onPrimary = hsl(primaryHue, cP, 16),
            primaryContainer = hsl(primaryHue, cP, if (amoled) 24 else 30),
            onPrimaryContainer = hsl(primaryHue, (cP - 5).coerceAtLeast(0), 90),

            secondary = hsl(secondaryHue, cS, 80),
            onSecondary = hsl(secondaryHue, cS, 16),
            secondaryContainer = hsl(secondaryHue, cS, if (amoled) 22 else 28),
            onSecondaryContainer = hsl(secondaryHue, (cS - 4).coerceAtLeast(0), 90),

            tertiary = hsl(tertiaryHue, cT, 80),
            onTertiary = hsl(tertiaryHue, cT, 16),
            tertiaryContainer = hsl(tertiaryHue, cT, if (amoled) 22 else 28),
            onTertiaryContainer = hsl(tertiaryHue, (cT - 6).coerceAtLeast(0), 90),

            error = hsl(0, 45, 80),
            errorContainer = hsl(0, 30, 25),
            onErrorContainer = hsl(0, 25, 88),
            onError = hsl(0, 45, 16),

            background = backgroundCol,
            onBackground = hsl(neutralHue, cNV, 90),
            surface = surfaceCol,
            onSurface = hsl(neutralHue, cNV, 90),
            surfaceContainer = hsl(neutralHue, cN, sc1L),
            surfaceContainerHigh = hsl(neutralHue, cN, sc2L),
            surfaceContainerHighest = hsl(neutralHue, cN, sc3L),
            surfaceContainerLow = surfaceLowCol,
            surfaceContainerLowest = surfaceLowestCol,
            surfaceVariant = hsl(neutralHue, cNV, sc2L + 4),
            onSurfaceVariant = hsl(neutralHue, cNV, 80),

            outline = hsl(neutralHue, cNV, 60),
            outlineVariant = hsl(neutralHue, cNV, 28),

            inverseSurface = hsl(neutralHue, cNV, 90),
            inverseOnSurface = hsl(neutralHue, cNV, 20),
            inversePrimary = hsl(primaryHue, cP, 40),
            scrim = Color.Black,
        )
    }

    private fun buildLight(
        primaryHue: Int,
        secondaryHue: Int,
        tertiaryHue: Int,
        neutralHue: Int,
        monochrome: Boolean = false,
    ): ColorScheme {
        val cP = if (monochrome) 0 else CHROMA_PRIMARY + 15
        val cS = if (monochrome) 0 else CHROMA_SECONDARY + 8
        val cT = if (monochrome) 0 else CHROMA_TERTIARY + 12
        val cN = if (monochrome) 0 else 4
        val cNV = if (monochrome) 0 else 6

        return lightColorScheme(
            primary = hsl(primaryHue, cP, 40),
            onPrimary = Color.White,
            primaryContainer = hsl(primaryHue, cP, 90),
            onPrimaryContainer = hsl(primaryHue, cP, 10),

            secondary = hsl(secondaryHue, cS, 40),
            onSecondary = Color.White,
            secondaryContainer = hsl(secondaryHue, cS, 90),
            onSecondaryContainer = hsl(secondaryHue, cS, 10),

            tertiary = hsl(tertiaryHue, cT, 40),
            onTertiary = Color.White,
            tertiaryContainer = hsl(tertiaryHue, cT, 90),
            onTertiaryContainer = hsl(tertiaryHue, cT, 10),

            error = hsl(0, 70, 40),
            errorContainer = hsl(0, 70, 90),
            onErrorContainer = hsl(0, 70, 12),
            onError = Color.White,

            background = hsl(neutralHue, cN, 98),
            onBackground = hsl(neutralHue, cNV, 10),
            surface = hsl(neutralHue, cN, 98),
            onSurface = hsl(neutralHue, cNV, 10),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = hsl(neutralHue, cN, 96),
            surfaceContainer = hsl(neutralHue, cN, 94),
            surfaceContainerHigh = hsl(neutralHue, cN, 92),
            surfaceContainerHighest = hsl(neutralHue, cN, 90),
            surfaceVariant = hsl(neutralHue, cNV, 90),
            onSurfaceVariant = hsl(neutralHue, cNV, 30),

            outline = hsl(neutralHue, cNV, 50),
            outlineVariant = hsl(neutralHue, cNV, 80),

            inverseSurface = hsl(neutralHue, cNV, 20),
            inverseOnSurface = hsl(neutralHue, cNV, 95),
            inversePrimary = hsl(primaryHue, cP, 80),
            scrim = Color.Black,
        )
    }

    /**
     * HSL(h in 0-360, s in 0-100, l in 0-100) -> Compose Color.
     * Standard conversion — must match browsers' CSS hsl() exactly so every
     * token lines up with the values app.css previously rendered.
     */
    private fun hsl(h: Int, s: Int, l: Int): Color {
        val hf = ((h % 360) + 360) % 360 / 360f
        val sf = (s.coerceIn(0, 100)) / 100f
        val lf = (l.coerceIn(0, 100)) / 100f

        if (sf == 0f) return Color(lf, lf, lf)

        val q = if (lf < 0.5f) lf * (1 + sf) else lf + sf - lf * sf
        val p = 2 * lf - q

        fun hueToRgb(t: Float): Float {
            var tt = t
            if (tt < 0f) tt += 1f
            if (tt > 1f) tt -= 1f
            return when {
                tt < 1f / 6f -> p + (q - p) * 6f * tt
                tt < 1f / 2f -> q
                tt < 2f / 3f -> p + (q - p) * (2f / 3f - tt) * 6f
                else -> p
            }
        }

        val r = hueToRgb(hf + 1f / 3f)
        val g = hueToRgb(hf)
        val b = hueToRgb(hf - 1f / 3f)
        return Color(r, g, b)
    }
}

/** Kept for readability at call sites that only care about hue distance. */
internal fun hueDelta(a: Int, b: Int): Int = abs(a - b).let { minOf(it, 360 - it) }

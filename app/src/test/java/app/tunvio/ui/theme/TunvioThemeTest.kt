package app.tunvio.ui.theme

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TunvioThemeTest {

    @Test
    fun tunvioDarkScheme_usesBrandColors() {
        val scheme = PaletteBuilder.buildTunvioDarkScheme(amoled = false)

        // 29 Nov 2026 identity: pure monochrome — white primary on near-black.
        assertThat(scheme.primary).isEqualTo(Color.White)
        assertThat(scheme.onPrimary).isEqualTo(Color.Black)
        assertThat(scheme.surface).isEqualTo(Color(0xFF121212))
        assertThat(scheme.background).isEqualTo(Color(0xFF0A0A0A))
    }

    @Test
    fun tunvioDarkScheme_amoled_pureBlackSurfaces() {
        val scheme = PaletteBuilder.buildTunvioDarkScheme(amoled = true)

        assertThat(scheme.primary).isEqualTo(Color.White)
        assertThat(scheme.onPrimary).isEqualTo(Color.Black)
        assertThat(scheme.background).isEqualTo(Color.Black)
        assertThat(scheme.surface).isEqualTo(Color.Black)
        assertThat(scheme.surfaceContainerLowest).isEqualTo(Color.Black)
        assertThat(scheme.surfaceContainerLow).isEqualTo(Color.Black)
    }

    @Test
    fun tunvioLightScheme_usesBrandHighlights() {
        val scheme = PaletteBuilder.buildTunvioLightScheme()

        assertThat(scheme.onPrimaryContainer).isEqualTo(Color(0xFF111111))
        assertThat(scheme.inversePrimary).isEqualTo(Color.White)
        assertThat(scheme.inverseSurface).isEqualTo(Color(0xFF111111))
    }

    // Full-app dynamic theme (v1.6.0): black-and-white artwork must theme
    // the app black/white, not invent a colour from a meaningless hue.

    @Test
    fun saturationOf_greyIsZero_pureColourIsOne() {
        assertThat(PaletteBuilder.saturationOf("#808080")).isWithin(0.001f).of(0f)
        assertThat(PaletteBuilder.saturationOf("#1A1A1A")).isWithin(0.001f).of(0f)
        assertThat(PaletteBuilder.saturationOf("#FF0000")).isWithin(0.001f).of(1f)
        assertThat(PaletteBuilder.saturationOf("#E2483D")).isGreaterThan(0.5f)
    }

    @Test
    fun artworkDarkScheme_greyscaleArtwork_staysMonochrome() {
        // "Prague" case: grey artwork hex -> the monochrome scheme, whose
        // primary is a plain grey (no invented hue), on a near-black field.
        val scheme = PaletteBuilder.buildArtworkDarkScheme("#8A8A8A", amoled = false)
        val mono = PaletteBuilder.buildMonochromeDarkScheme(amoled = false)

        assertThat(scheme.primary).isEqualTo(mono.primary)
        assertThat(scheme.background).isEqualTo(mono.background)
        assertThat(scheme.surface).isEqualTo(mono.surface)
        assertThat(scheme.primary.red).isWithin(0.001f).of(scheme.primary.blue)
    }

    @Test
    fun artworkDarkScheme_colourfulArtwork_keepsItsHue() {
        // A saturated red cover must NOT collapse to monochrome: the
        // primary is a light red, not white or grey.
        val scheme = PaletteBuilder.buildArtworkDarkScheme("#E2483D", amoled = false)

        assertThat(scheme.primary.red).isGreaterThan(scheme.primary.blue)
        assertThat(scheme.primary).isNotEqualTo(Color.White)
    }

    @Test
    fun artworkLightScheme_greyscaleArtwork_staysMonochrome() {
        val scheme = PaletteBuilder.buildArtworkLightScheme("#8A8A8A")
        val mono = PaletteBuilder.buildMonochromeLightScheme()

        assertThat(scheme.primary).isEqualTo(mono.primary)
        assertThat(scheme.background).isEqualTo(mono.background)
        assertThat(scheme.primary.red).isWithin(0.001f).of(scheme.primary.blue)
    }
}

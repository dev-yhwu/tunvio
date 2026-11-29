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
}

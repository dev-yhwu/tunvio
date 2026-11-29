package app.tunvio.ui.theme

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TunvioThemeTest {

    @Test
    fun tunvioDarkScheme_usesBrandColors() {
        val scheme = PaletteBuilder.buildTunvioDarkScheme(amoled = false)

        assertThat(scheme.primary).isEqualTo(Color(0xFF4CC9F0))
        assertThat(scheme.onPrimary).isEqualTo(Color(0xFF06222E))
        assertThat(scheme.surface).isEqualTo(Color(0xFF131022))
        assertThat(scheme.background).isEqualTo(Color(0xFF0B0A18))
    }

    @Test
    fun tunvioDarkScheme_amoled_pureBlackSurfaces() {
        val scheme = PaletteBuilder.buildTunvioDarkScheme(amoled = true)

        assertThat(scheme.primary).isEqualTo(Color(0xFF4CC9F0))
        assertThat(scheme.onPrimary).isEqualTo(Color(0xFF06222E))
        assertThat(scheme.background).isEqualTo(Color.Black)
        assertThat(scheme.surface).isEqualTo(Color.Black)
        assertThat(scheme.surfaceContainerLowest).isEqualTo(Color.Black)
        assertThat(scheme.surfaceContainerLow).isEqualTo(Color.Black)
    }

    @Test
    fun tunvioLightScheme_usesBrandHighlights() {
        val scheme = PaletteBuilder.buildTunvioLightScheme()

        assertThat(scheme.onPrimaryContainer).isEqualTo(Color(0xFF062A3D))
        assertThat(scheme.inversePrimary).isEqualTo(Color(0xFF4CC9F0))
        assertThat(scheme.inverseSurface).isEqualTo(Color(0xFF12101F))
    }
}

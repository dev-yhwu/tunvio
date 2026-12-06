package app.tunvio.data.local

import app.tunvio.shared.settings.AppSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fresh-install appearance defaults (v1.18.0): the glass (Modern) look is
 * the auto-selected interface style. The Settings "Interface Style" card
 * derives its label from these two flags — liquidGlass on reads "Liquid
 * Glass", both off reads "Classic" — so a fresh install must start with
 * glass ON and the MD3 bar OFF, and the shared store's defaults must
 * agree, or the two stores would show different styles on first launch.
 * Users who stored a choice keep it; these defaults only apply where
 * nothing is stored.
 */
class ThemeDefaultsTest {

    @Test
    fun themePrefsDefaultToGlassNotClassic() {
        val prefs = ThemePrefs()
        assertTrue("fresh install must auto-select the glass effect", prefs.liquidGlass)
        assertFalse("MD3 nav bar must stay off by default (it is the other non-glass style)", prefs.md3NavBar)
    }

    @Test
    fun sharedAppSettingsDefaultToGlassToo() {
        val settings = AppSettings()
        assertTrue(settings.liquidGlass)
        assertFalse(settings.md3NavBar)
    }
}

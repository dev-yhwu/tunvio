package app.tunvio.data.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Every create-playlist entry point (player picker, Library dialog)
 * funnels through [PlaylistNames.cleaned]: the name is trimmed, and a
 * blank name is rejected outright so no nameless playlist can be made.
 */
class PlaylistNamesTest {

    @Test
    fun keepsAPlainName() {
        assertEquals("Chill", PlaylistNames.cleaned("Chill"))
    }

    @Test
    fun trimsSurroundingWhitespace() {
        assertEquals("Chill", PlaylistNames.cleaned("  Chill  "))
    }

    @Test
    fun keepsInnerWhitespace() {
        assertEquals("My  Mix", PlaylistNames.cleaned("My  Mix"))
    }

    @Test
    fun blankNamesAreRejected() {
        assertNull(PlaylistNames.cleaned(""))
        assertNull(PlaylistNames.cleaned("   "))
        assertNull(PlaylistNames.cleaned("\t \n"))
    }
}

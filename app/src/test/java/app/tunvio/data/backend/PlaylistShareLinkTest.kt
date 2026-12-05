package app.tunvio.data.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The share link is the playlist feature's public face: it must be the
 * exact backend URL for a real token, and it must refuse to fabricate
 * a link out of no token (the UI shows "couldn't get a link" instead).
 */
class PlaylistShareLinkTest {

    @Test
    fun buildsTheBackendUrlForAToken() {
        assertEquals(
            "https://tunvio-backend.vercel.app/p/abc123",
            PlaylistShareLink.urlFor("abc123"),
        )
    }

    @Test
    fun trimsSurroundingWhitespace() {
        assertEquals(
            "https://tunvio-backend.vercel.app/p/abc123",
            PlaylistShareLink.urlFor("  abc123  "),
        )
    }

    @Test
    fun nullTokenYieldsNoLink() {
        assertNull(PlaylistShareLink.urlFor(null))
    }

    @Test
    fun blankTokenYieldsNoLink() {
        assertNull(PlaylistShareLink.urlFor(""))
        assertNull(PlaylistShareLink.urlFor("   "))
    }
}

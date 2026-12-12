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

    // ---- tokenFrom: the import side. Only our backend host (or a
    // bare token) may yield a token; anything else must be rejected
    // before the app fetches anything.

    private val token = "AbC123_-xYz09AbC123_-xYz09AbC123" // 32 chars, backend-shaped

    @Test
    fun extractsTokenFromFullUrl() {
        assertEquals(token, PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app/p/$token"))
    }

    @Test
    fun extractsTokenFromJsonUrlWithQueryAndFragment() {
        assertEquals(
            token,
            PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app/p/$token.json?ref=chat#top"),
        )
        assertEquals(
            token,
            PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app/p/$token?utm_source=x"),
        )
    }

    @Test
    fun extractsTokenFromTextContainingTheLink() {
        assertEquals(
            token,
            PlaylistShareLink.tokenFrom("yo check this playlist https://tunvio-backend.vercel.app/p/$token it's fire"),
        )
    }

    @Test
    fun acceptsBareToken() {
        assertEquals(token, PlaylistShareLink.tokenFrom(token))
        assertEquals(token, PlaylistShareLink.tokenFrom("  $token  "))
        assertEquals(token, PlaylistShareLink.tokenFrom("$token.json"))
    }

    @Test
    fun acceptsSchemelessAndUppercaseHost() {
        assertEquals(token, PlaylistShareLink.tokenFrom("tunvio-backend.vercel.app/p/$token"))
        assertEquals(token, PlaylistShareLink.tokenFrom("HTTPS://TUNVIO-BACKEND.VERCEL.APP/p/$token"))
    }

    @Test
    fun rejectsOtherHosts() {
        assertNull(PlaylistShareLink.tokenFrom("https://evil.example/p/$token"))
        assertNull(PlaylistShareLink.tokenFrom("https://eviltunvio-backend.vercel.app/p/$token"))
        assertNull(PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app.evil.example/p/$token"))
        assertNull(PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app@evil.example/p/$token"))
    }

    @Test
    fun rejectsOtherPathsOnOurHost() {
        assertNull(PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app/api/library"))
        assertNull(PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app/x/$token"))
    }

    @Test
    fun rejectsMalformedTokens() {
        assertNull(PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app/p/short"))
        assertNull(PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app/p/bad!!tokenbad!!token"))
        // Over-long: must not silently truncate to 64 chars.
        assertNull(PlaylistShareLink.tokenFrom("https://tunvio-backend.vercel.app/p/${"a".repeat(65)}"))
        assertNull(PlaylistShareLink.tokenFrom("a".repeat(65)))
        assertNull(PlaylistShareLink.tokenFrom("not a link at all"))
    }

    @Test
    fun rejectsEmptyInput() {
        assertNull(PlaylistShareLink.tokenFrom(null))
        assertNull(PlaylistShareLink.tokenFrom(""))
        assertNull(PlaylistShareLink.tokenFrom("   "))
    }

    @Test
    fun tokenShapeValidationMatchesBackend() {
        assertEquals(true, PlaylistShareLink.isValidToken(token))
        assertEquals(true, PlaylistShareLink.isValidToken("a".repeat(16)))
        assertEquals(true, PlaylistShareLink.isValidToken("a".repeat(64)))
        assertEquals(false, PlaylistShareLink.isValidToken("a".repeat(15)))
        assertEquals(false, PlaylistShareLink.isValidToken("a".repeat(65)))
        assertEquals(false, PlaylistShareLink.isValidToken("has space in it......"))
        assertEquals(false, PlaylistShareLink.isValidToken(null))
        assertEquals(false, PlaylistShareLink.isValidToken(""))
    }
}

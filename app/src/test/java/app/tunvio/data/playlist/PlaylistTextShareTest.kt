package app.tunvio.data.playlist

import app.tunvio.data.generate.GeneratedTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Share as text" is what lands in a friend's chat: name first,
 * numbered Title — Artist lines, share link last so they can import
 * it instead of re-typing. These tests pin that shape and the cap
 * that keeps a huge playlist paste-able.
 */
class PlaylistTextShareTest {

    private fun track(name: String, artist: String) = GeneratedTrack(name = name, artist = artist)

    @Test
    fun formatsNameNumberedTracksAndLink() {
        val text = PlaylistTextShare.format(
            title = "Chill Mix",
            tracks = listOf(track("Prague", "A"), track("Century", "B")),
            shareUrl = "https://tunvio-backend.vercel.app/p/abc",
        )
        assertEquals(
            "Chill Mix\n\n1. Prague — A\n2. Century — B\n\nhttps://tunvio-backend.vercel.app/p/abc",
            text,
        )
    }

    @Test
    fun omitsLinkWhenThereIsNoToken() {
        val text = PlaylistTextShare.format("Mix", listOf(track("Prague", "A")), shareUrl = null)
        assertEquals("Mix\n\n1. Prague — A", text)
        assertFalse(text.contains("http"))
    }

    @Test
    fun blankArtistLeavesJustTheTitle() {
        val text = PlaylistTextShare.format("Mix", listOf(track("Prague", "  ")))
        assertEquals("Mix\n\n1. Prague", text)
    }

    @Test
    fun blankTrackTitlesAreDroppedAndNumberingClosesUp() {
        val text = PlaylistTextShare.format(
            "Mix",
            listOf(track("", "Ghost"), track("Prague", "A"), track("Century", "B")),
        )
        assertEquals("Mix\n\n1. Prague — A\n2. Century — B", text)
    }

    @Test
    fun emptyPlaylistIsJustTheNameAndLink() {
        assertEquals("Mix", PlaylistTextShare.format("Mix", emptyList()))
        assertEquals(
            "Mix\n\nhttps://tunvio-backend.vercel.app/p/abc",
            PlaylistTextShare.format("Mix", emptyList(), "https://tunvio-backend.vercel.app/p/abc"),
        )
    }

    @Test
    fun blankPlaylistTitleFallsBack() {
        assertEquals("Playlist\n\n1. Prague — A", PlaylistTextShare.format("  ", listOf(track("Prague", "A"))))
    }

    @Test
    fun capsLongPlaylistsWithAnAndMoreTail() {
        val tracks = (1..205).map { track("Song $it", "A") }
        val text = PlaylistTextShare.format("Big", tracks, "https://tunvio-backend.vercel.app/p/abc")
        assertTrue(text.contains("200. Song 200 — A"))
        assertFalse(text.contains("Song 201"))
        assertTrue(text.contains("…and 5 more"))
        // The link still comes last, after the tail.
        assertTrue(text.endsWith("https://tunvio-backend.vercel.app/p/abc"))
    }
}

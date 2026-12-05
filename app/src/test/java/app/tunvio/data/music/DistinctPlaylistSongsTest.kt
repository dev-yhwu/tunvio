package app.tunvio.data.music

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests for [distinctPlaylistSongs] — the playlist display boundary.
 *
 * Identity is the videoId only: two uploads of the same song (official
 * audio vs a "lyrical video" upload) are DIFFERENT tracks the user can
 * see and tap, so both rows must survive — collapsing by title+artist
 * made a tap play whichever upload came first instead of the one
 * tapped. (The title+artist collapse existed for doubled rows from the
 * authenticated browse, removed with the account connection in
 * v1.10.0.) Exact duplicate rows — the same videoId twice — still
 * collapse to the first occurrence.
 */
class DistinctPlaylistSongsTest {

    @Test
    fun exactDuplicateVideoIdCollapsesAndDistinctUploadsAreKept() {
        val tracks = listOf(
            YouTubeMusicTrack("vid1", "Song", "Artist"),
            YouTubeMusicTrack("vid1", "Song", "Artist"),
            YouTubeMusicTrack("vid2", "Song", "Artist"),
            YouTubeMusicTrack("vid3", "Other Song", "Artist"),
        )

        val result = tracks.distinctPlaylistSongs()

        assertEquals(3, result.size)
        assertEquals("vid1", result[0].videoId)
        assertEquals("vid2", result[1].videoId)
        assertEquals("vid3", result[2].videoId)
    }

    @Test
    fun distinctSongsAreAllKeptInOrder() {
        val tracks = listOf(
            YouTubeMusicTrack("a", "One", "Artist"),
            YouTubeMusicTrack("b", "Two", "Artist"),
            YouTubeMusicTrack("c", "Three", "Artist"),
        )

        assertEquals(tracks, tracks.distinctPlaylistSongs())
    }

    @Test
    fun whitespaceAndCaseVariantsUnderDifferentIdsAreKept() {
        val tracks = listOf(
            YouTubeMusicTrack("a", "  Song ", "Artist"),
            YouTubeMusicTrack("b", "song", " artist "),
        )

        val result = tracks.distinctPlaylistSongs()

        assertEquals(2, result.size)
        assertEquals("a", result[0].videoId)
        assertEquals("b", result[1].videoId)
    }

    @Test
    fun sameTitleDifferentArtistsAreKept() {
        val tracks = listOf(
            YouTubeMusicTrack("a", "Song", "Artist One"),
            YouTubeMusicTrack("b", "Song", "Artist Two"),
        )

        val result = tracks.distinctPlaylistSongs()

        assertEquals(2, result.size)
    }

    @Test
    fun singleTrackAndEmptyListPassThrough() {
        val single = listOf(YouTubeMusicTrack("a", "Song", "Artist"))

        assertEquals(single, single.distinctPlaylistSongs())
        assertEquals(emptyList<YouTubeMusicTrack>(), emptyList<YouTubeMusicTrack>().distinctPlaylistSongs())
    }
}

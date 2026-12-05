package app.tunvio.data.feed

import app.tunvio.data.music.HomeShelf
import app.tunvio.data.music.HomeShelfItem
import app.tunvio.data.music.YouTubeMusicTrack
import app.tunvio.data.music.YouTubePlaylistSummary
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Personal-first Home decisions (v1.14.0): which anonymous browse
 * shelves survive once the device holds local listening signals, and
 * what New Releases falls back to. Pure logic — no Android runtime.
 */
class HomePersonalizationTest {

    private fun track(artist: String, title: String = "Song") =
        YouTubeMusicTrack(videoId = "v_$title", title = title, artist = artist)

    private fun trackShelf(title: String, vararg artists: String) = HomeShelf(
        title = title,
        items = artists.map { HomeShelfItem.Track(track(it)) },
    )

    private fun playlist(id: String, author: String?) =
        YouTubePlaylistSummary(id = id, title = "Release $id", author = author)

    @Test
    fun shelfArtistKeys_splitsCollabsAndReadsPlaylistAuthorsAndPreviews() {
        val shelf = HomeShelf(
            title = "Mixed",
            items = listOf(
                HomeShelfItem.Track(track("Drake, Future")),
                HomeShelfItem.Playlist(
                    playlist = playlist("PL1", "Lana Del Rey"),
                    previewSongs = listOf(track("EsDeeKid")),
                ),
                HomeShelfItem.PodcastShow(browseId = "show1", title = "Show", author = "Some Host"),
            ),
        )

        assertThat(HomePersonalization.shelfArtistKeys(shelf))
            .containsExactly("drake", "future", "lana del rey", "esdeekid", "some host")
    }

    @Test
    fun shelfArtistKeys_noArtistBearingItems_isEmpty() {
        val shelf = HomeShelf(
            title = "Indian Music",
            items = listOf(
                HomeShelfItem.Playlist(playlist = playlist("PL9", null)),
            ),
        )

        assertThat(HomePersonalization.shelfArtistKeys(shelf)).isEmpty()
        assertThat(
            HomePersonalization.shelfOverlapsPersonalArtists(shelf, setOf("drake")),
        ).isFalse()
    }

    @Test
    fun visibleNativeShelves_noSignals_returnsShelvesUntouched() {
        val regional = trackShelf("Indian Music", "Khem Century")
        val his = trackShelf("New releases", "Drake")

        val result = HomePersonalization.visibleNativeShelves(
            shelves = listOf(regional, his),
            personalArtistKeys = setOf("drake"),
            hasPersonalSignals = false,
        )

        assertThat(result).containsExactly(regional, his).inOrder()
    }

    @Test
    fun visibleNativeShelves_withSignals_keepsOnlyOverlappingShelves() {
        val regional = trackShelf("Indian Music", "Khem Century")
        val his = trackShelf("New releases", "Drake")
        val viaPlaylistAuthor = HomeShelf(
            title = "Albums",
            items = listOf(
                HomeShelfItem.Playlist(playlist = playlist("PL2", "Lana Del Rey")),
            ),
        )

        val result = HomePersonalization.visibleNativeShelves(
            shelves = listOf(regional, his, viaPlaylistAuthor),
            personalArtistKeys = setOf("drake", "lana del rey"),
            hasPersonalSignals = true,
        )

        assertThat(result).containsExactly(his, viaPlaylistAuthor).inOrder()
    }

    @Test
    fun visibleNativeShelves_withSignalsAndEmptyArtistSet_dropsEverything() {
        val shelf = trackShelf("New releases", "Drake")

        val result = HomePersonalization.visibleNativeShelves(
            shelves = listOf(shelf),
            personalArtistKeys = emptySet(),
            hasPersonalSignals = true,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun resolveNewReleases_matchedAlwaysWins() {
        val matched = listOf(playlist("M1", "Drake"))
        val raw = listOf(playlist("R1", "Khem Century"))

        assertThat(
            HomePersonalization.resolveNewReleases(matched, raw, emptyList(), hasLocalSignals = true),
        ).isEqualTo(matched)
        assertThat(
            HomePersonalization.resolveNewReleases(matched, raw, emptyList(), hasLocalSignals = false),
        ).isEqualTo(matched)
    }

    @Test
    fun resolveNewReleases_noSignals_fallsBackToRawThenPrevious() {
        val raw = listOf(playlist("R1", "Someone"))
        val previous = listOf(playlist("P1", "Earlier"))

        assertThat(
            HomePersonalization.resolveNewReleases(emptyList(), raw, previous, hasLocalSignals = false),
        ).isEqualTo(raw)
        assertThat(
            HomePersonalization.resolveNewReleases(emptyList(), emptyList(), previous, hasLocalSignals = false),
        ).isEqualTo(previous)
    }

    @Test
    fun resolveNewReleases_withSignalsAndNoMatch_hidesShelf() {
        val raw = listOf(playlist("R1", "Khem Century"))
        val previous = listOf(playlist("P1", "Earlier Regional"))

        assertThat(
            HomePersonalization.resolveNewReleases(emptyList(), raw, previous, hasLocalSignals = true),
        ).isEmpty()
    }
}

package app.tunvio.data.feed

import app.tunvio.data.music.HomeShelf
import app.tunvio.data.music.HomeShelfItem
import app.tunvio.data.music.YouTubePlaylistSummary
import app.tunvio.util.ArtistHelper

/**
 * Pure decisions for the personal-first Home (v1.14.0).
 *
 * The anonymous YouTube Music browse leads with whatever the locale is
 * pushing — regional shelves the user never asked for ("Indian Music",
 * a "New releases" shelf full of regional acts). Once the device holds
 * ANY real local signal (Room play stats, liked or saved tracks), Home
 * must lead with the user's own shelves and the generic browse may only
 * appear below them — and a browse shelf whose items share no artist
 * with anything the user plays or keeps does not appear at all.
 *
 * Every decision here runs on data that provably exists on device:
 * the artist names carried by the feed payloads themselves and the
 * artist set built from on-device play stats / library. Nothing is
 * inferred from locale, titles, or genres.
 */
object HomePersonalization {

    /** Normalised artist keys for one raw artist string ("A, B & C" → {a, b, c}). */
    fun artistKeysOf(rawArtist: String?): Set<String> =
        ArtistHelper.splitArtists(rawArtist.orEmpty())
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() && !it.equals("unknown artist", ignoreCase = true) }
            .toSet()

    /**
     * Every artist a native shelf actually carries, from its real items:
     * track artists, playlist authors, playlist preview-song artists and
     * podcast show/episode names. A shelf with no artist-bearing items
     * yields an empty set — overlap can never be claimed for it.
     */
    fun shelfArtistKeys(shelf: HomeShelf): Set<String> = buildSet {
        shelf.items.forEach { item ->
            when (item) {
                is HomeShelfItem.Track -> addAll(artistKeysOf(item.track.artist))
                is HomeShelfItem.Playlist -> {
                    addAll(artistKeysOf(item.playlist.author))
                    item.previewSongs.forEach { addAll(artistKeysOf(it.artist)) }
                }
                is HomeShelfItem.PodcastShow -> addAll(artistKeysOf(item.author))
                is HomeShelfItem.PodcastEpisode -> addAll(artistKeysOf(item.showName))
            }
        }
    }

    /** True only when at least one of the shelf's real artists is one of his. */
    fun shelfOverlapsPersonalArtists(shelf: HomeShelf, personalArtistKeys: Set<String>): Boolean {
        if (personalArtistKeys.isEmpty()) return false
        return shelfArtistKeys(shelf).any { it in personalArtistKeys }
    }

    /**
     * The native browse shelves Home may show.
     *
     * No local signals (fresh install): the browse is all there is —
     * returned untouched, exactly as before. With signals: only shelves
     * whose real content overlaps his artists survive; a purely regional
     * shelf with zero overlap is dropped, never just demoted, because
     * the personal sections already fill the page above it.
     */
    fun visibleNativeShelves(
        shelves: List<HomeShelf>,
        personalArtistKeys: Set<String>,
        hasPersonalSignals: Boolean,
    ): List<HomeShelf> {
        if (!hasPersonalSignals) return shelves
        return shelves.filter { shelfOverlapsPersonalArtists(it, personalArtistKeys) }
    }

    /**
     * New Releases content decision.
     *
     * [matched] is the affinity-ranked list (releases by/liked artists
     * first). When nothing matched: a user WITH local signals gets an
     * empty shelf — the raw list is purely regional for him and the
     * shelf hides instead of showing it lower down. A user WITHOUT
     * signals keeps the old behaviour (raw candidates, then the
     * previous load's shelf) because there is nothing to rank against.
     */
    fun resolveNewReleases(
        matched: List<YouTubePlaylistSummary>,
        rawCandidates: List<YouTubePlaylistSummary>,
        previous: List<YouTubePlaylistSummary>,
        hasLocalSignals: Boolean,
    ): List<YouTubePlaylistSummary> {
        if (matched.isNotEmpty()) return matched
        if (hasLocalSignals) return emptyList()
        return rawCandidates.ifEmpty { previous }
    }
}

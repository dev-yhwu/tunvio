package app.tunvio.data.backend

import app.tunvio.data.generate.normalizeTrackText

/**
 * Deterministic merge rules for the listening-history restore
 * (v1.19.0): how the server's per-track totals (GET /api/history)
 * combine with this device's play-stats rows. Pure functions over
 * plain shapes, mirroring [LibraryMerge]'s style, so the rules are
 * unit-testable without Room or the network.
 *
 * Identity is (title, artist) — the backend's listening_events table
 * never stored a video id, so a history entry is matched to a local
 * row by the same keys the app already compares track metadata with:
 * first the play-stats store's own key ([statsKey], the formula
 * SongPlayStatsRepository keys its rows by), then the cross-source
 * normalised key ([normalisedKey], GeneratedTrack.key's formula) for
 * entries whose spacing drifted between devices.
 *
 * The merge is a UNION with max semantics, exactly like the library
 * restore: a local row is never deleted and a local count never goes
 * down. Per matched track the merged row takes
 * max(local, server) completions and the later of the two
 * last-played times. That makes the restore idempotent — signing in
 * again on the same device, where local already reflects everything
 * the server knows, is a no-op.
 *
 * Count semantics: the local store's `playCount` counts COMPLETED
 * play-throughs (SongPlayStatsRepository only increments it on a
 * completion, and the home insights label its sum "completedPlays"),
 * so the server's `completedCount` is its counterpart and is what
 * merges into it. The server's `playCount` (play starts) has no
 * field in the local store and is deliberately not written anywhere:
 * starts are never fabricated into completions or skips. Listening
 * time (`totalPlayTimeMs`) and skips are likewise local-only signals
 * the server cannot supply, so they pass through untouched.
 */
object HistoryMerge {

    /**
     * Pure view of one local play-stats row (song_play_stats). Field
     * order and meaning mirror SongPlayStatsEntity exactly so the
     * mapping in LibrarySyncManager is a field-by-field copy.
     */
    data class LocalStat(
        val trackKey: String,
        val title: String,
        val artist: String,
        val videoId: String?,
        val artworkUrl: String?,
        val playCount: Int,
        val totalPlayTimeMs: Long,
        val skipCount: Int,
        val lastPlayedAtMillis: Long,
    )

    /** The play-stats store's own key: SongPlayStatsRepository.trackKeyOf. */
    fun statsKey(title: String, artist: String): String =
        "${title.trim()}|${artist.trim()}".lowercase()

    /** GeneratedTrack.key's formula: trims, collapses inner whitespace, lowercases. */
    fun normalisedKey(title: String, artist: String): String =
        "${title.normalizeTrackText()}|${artist.normalizeTrackText()}".lowercase()

    /**
     * Merges [server] history into [local] stats rows.
     *
     * [libraryVideoIds] maps stats/normalised keys (the caller indexes
     * both forms) to YouTube video ids taken from the user's own
     * library, and is used ONLY to heal a row that has no video id of
     * its own — the shelves can only render a stats row as a playable
     * card when it carries one. A local row's own video id is
     * authoritative and is never overwritten, and no id is ever
     * invented: a server-only track whose song is not in the library
     * is still recorded, keyed by its (title, artist), with a null
     * video id — its counts attach to the real row the next time the
     * song is played on this device, because the play path keys its
     * lookup exactly the same way.
     *
     * Output order mirrors [LibraryMerge]: local rows first in local
     * order (merged in place), then server-only rows appended in
     * server order.
     */
    fun merge(
        local: List<LocalStat>,
        server: List<BackendPayloads.HistoryTrack>,
        libraryVideoIds: Map<String, String> = emptyMap(),
    ): List<LocalStat> {
        val rows = LinkedHashMap<String, LocalStat>()
        // normalisedKey → trackKey, first local row wins on collision.
        val normalisedIndex = HashMap<String, String>()
        for (row in local) {
            if (rows.putIfAbsent(row.trackKey, row) == null) {
                normalisedIndex.putIfAbsent(normalisedKey(row.title, row.artist), row.trackKey)
            }
        }
        for (entry in server) {
            if (entry.title.isBlank() && entry.artist.isBlank()) continue
            val key = statsKey(entry.title, entry.artist)
            val existing = rows[key]
                ?: normalisedIndex[normalisedKey(entry.title, entry.artist)]?.let { rows[it] }
            if (existing == null) {
                val created = LocalStat(
                    trackKey = key,
                    title = entry.title,
                    artist = entry.artist,
                    videoId = libraryVideoIds[key]
                        ?: libraryVideoIds[normalisedKey(entry.title, entry.artist)],
                    artworkUrl = null,
                    playCount = entry.completedCount,
                    totalPlayTimeMs = 0L,
                    skipCount = 0,
                    lastPlayedAtMillis = entry.lastPlayedAtMillis,
                )
                rows[key] = created
                normalisedIndex.putIfAbsent(normalisedKey(entry.title, entry.artist), key)
            } else {
                rows[existing.trackKey] = existing.copy(
                    videoId = existing.videoId
                        ?: libraryVideoIds[existing.trackKey]
                        ?: libraryVideoIds[normalisedKey(existing.title, existing.artist)],
                    playCount = maxOf(existing.playCount, entry.completedCount),
                    lastPlayedAtMillis = maxOf(
                        existing.lastPlayedAtMillis,
                        entry.lastPlayedAtMillis,
                    ),
                )
            }
        }
        return rows.values.toList()
    }
}

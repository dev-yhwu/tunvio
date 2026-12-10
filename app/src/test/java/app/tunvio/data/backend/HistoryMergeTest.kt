package app.tunvio.data.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * History restore rules (v1.19.0): the server's per-track totals merge
 * into the local play-stats rows by (title, artist) identity, counts
 * only ever rise (max), last-played takes the later time, and a local
 * row is never dropped — the same union discipline as LibraryMerge.
 */
class HistoryMergeTest {

    private fun local(
        title: String,
        artist: String,
        videoId: String? = null,
        playCount: Int = 0,
        totalPlayTimeMs: Long = 0L,
        skipCount: Int = 0,
        lastPlayedAtMillis: Long = 0L,
    ) = HistoryMerge.LocalStat(
        trackKey = HistoryMerge.statsKey(title, artist),
        title = title,
        artist = artist,
        videoId = videoId,
        artworkUrl = null,
        playCount = playCount,
        totalPlayTimeMs = totalPlayTimeMs,
        skipCount = skipCount,
        lastPlayedAtMillis = lastPlayedAtMillis,
    )

    private fun server(
        title: String,
        artist: String,
        playCount: Int = 0,
        completedCount: Int = 0,
        lastPlayedAtMillis: Long = 0L,
    ) = BackendPayloads.HistoryTrack(
        videoId = "",
        title = title,
        artist = artist,
        playCount = playCount,
        completedCount = completedCount,
        lastPlayedAtMillis = lastPlayedAtMillis,
    )

    @Test
    fun localOnlyTrackKeptUntouched() {
        val local = listOf(local("Mist", "EsDeeKid", videoId = "v1", playCount = 4, lastPlayedAtMillis = 100L))
        assertEquals(local, HistoryMerge.merge(local, emptyList()))
    }

    @Test
    fun emptyServerChangesNothing() {
        val local = listOf(
            local("A", "Artist", playCount = 3, totalPlayTimeMs = 500L, skipCount = 1, lastPlayedAtMillis = 9L),
            local("B", "Artist", playCount = 1, lastPlayedAtMillis = 5L),
        )
        assertEquals(local, HistoryMerge.merge(local, emptyList()))
    }

    @Test
    fun serverOnlyEntryCreatesRowKeyedByTitleArtist() {
        val merged = HistoryMerge.merge(
            emptyList(),
            listOf(server("Tartan", "EsDeeKid", playCount = 9, completedCount = 7, lastPlayedAtMillis = 1234L)),
        )
        assertEquals(1, merged.size)
        val row = merged.single()
        assertEquals(HistoryMerge.statsKey("Tartan", "EsDeeKid"), row.trackKey)
        assertEquals("Tartan", row.title)
        assertEquals("EsDeeKid", row.artist)
        // The local store's playCount counts completions, so the
        // server's completedCount is what lands — never its starts.
        assertEquals(7, row.playCount)
        assertEquals(1234L, row.lastPlayedAtMillis)
        // No library entry for it: no video id is fabricated.
        assertNull(row.videoId)
    }

    @Test
    fun serverOnlyEntryHealsVideoIdFromLibrary() {
        val library = mapOf(HistoryMerge.statsKey("Tartan", "EsDeeKid") to "abc123")
        val merged = HistoryMerge.merge(
            emptyList(),
            listOf(server("Tartan", "EsDeeKid", completedCount = 2, lastPlayedAtMillis = 5L)),
            library,
        )
        assertEquals("abc123", merged.single().videoId)
    }

    @Test
    fun matchingEntryTakesMaxCountsAndLatestTime() {
        val local = listOf(
            local("Mist", "EsDeeKid", videoId = "v1", playCount = 5, totalPlayTimeMs = 900L, skipCount = 2, lastPlayedAtMillis = 100L),
        )
        val merged = HistoryMerge.merge(
            local,
            listOf(server("Mist", "EsDeeKid", playCount = 8, completedCount = 3, lastPlayedAtMillis = 250L)),
        )
        val row = merged.single()
        // Local completions (5) beat the server's (3): counts never drop.
        assertEquals(5, row.playCount)
        // The server's later last-played wins.
        assertEquals(250L, row.lastPlayedAtMillis)
        // Local-only signals pass through untouched.
        assertEquals(900L, row.totalPlayTimeMs)
        assertEquals(2, row.skipCount)
        assertEquals("v1", row.videoId)
    }

    @Test
    fun serverHigherCompletionsWin() {
        val local = listOf(local("Mist", "EsDeeKid", playCount = 2, lastPlayedAtMillis = 500L))
        val merged = HistoryMerge.merge(
            local,
            listOf(server("Mist", "EsDeeKid", playCount = 10, completedCount = 7, lastPlayedAtMillis = 300L)),
        )
        val row = merged.single()
        assertEquals(7, row.playCount)
        // Local last-played is later here: it wins.
        assertEquals(500L, row.lastPlayedAtMillis)
    }

    @Test
    fun caseAndPaddingDifferencesStillMatch() {
        val local = listOf(local("Mist", "EsDeeKid", playCount = 4, lastPlayedAtMillis = 10L))
        val merged = HistoryMerge.merge(
            local,
            listOf(server("  mist ", "ESDEEKID", completedCount = 6, lastPlayedAtMillis = 20L)),
        )
        assertEquals(1, merged.size)
        assertEquals(6, merged.single().playCount)
        assertEquals(20L, merged.single().lastPlayedAtMillis)
    }

    @Test
    fun innerWhitespaceDriftMatchesViaNormalisedKey() {
        // The local row was keyed from a title with a double space; the
        // server's copy collapsed it. The normalised key still matches,
        // so no duplicate row appears.
        val local = listOf(local("My  Song", "Some Artist", playCount = 3, lastPlayedAtMillis = 10L))
        val merged = HistoryMerge.merge(
            local,
            listOf(server("My Song", "Some Artist", completedCount = 8, lastPlayedAtMillis = 30L)),
        )
        assertEquals(1, merged.size)
        assertEquals(8, merged.single().playCount)
        assertEquals(HistoryMerge.statsKey("My  Song", "Some Artist"), merged.single().trackKey)
    }

    @Test
    fun differentTitlesDoNotMerge() {
        val local = listOf(local("One", "Artist", playCount = 1))
        val merged = HistoryMerge.merge(local, listOf(server("Two", "Artist", completedCount = 2)))
        assertEquals(2, merged.size)
        assertEquals(local.first(), merged.first())
    }

    @Test
    fun duplicateServerEntriesCollapseWithMax() {
        val merged = HistoryMerge.merge(
            emptyList(),
            listOf(
                server("Mist", "EsDeeKid", completedCount = 3, lastPlayedAtMillis = 10L),
                server("Mist", "EsDeeKid", completedCount = 9, lastPlayedAtMillis = 5L),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals(9, merged.single().playCount)
        assertEquals(10L, merged.single().lastPlayedAtMillis)
    }

    @Test
    fun localVideoIdIsNeverOverwrittenByLibrary() {
        val local = listOf(local("Mist", "EsDeeKid", videoId = "mine", playCount = 1))
        val library = mapOf(HistoryMerge.statsKey("Mist", "EsDeeKid") to "theirs")
        val merged = HistoryMerge.merge(
            local,
            listOf(server("Mist", "EsDeeKid", completedCount = 2)),
            library,
        )
        assertEquals("mine", merged.single().videoId)
    }

    @Test
    fun matchedRowWithoutVideoIdHealsFromLibrary() {
        val local = listOf(local("Mist", "EsDeeKid", videoId = null, playCount = 1))
        val library = mapOf(HistoryMerge.statsKey("Mist", "EsDeeKid") to "healed")
        val merged = HistoryMerge.merge(
            local,
            listOf(server("Mist", "EsDeeKid", completedCount = 2)),
            library,
        )
        assertEquals("healed", merged.single().videoId)
    }

    @Test
    fun remergeIsIdempotent_sameDeviceReloginIsNoOp() {
        val local = listOf(
            local("Mist", "EsDeeKid", videoId = "v1", playCount = 2, totalPlayTimeMs = 100L, lastPlayedAtMillis = 10L),
            local("Local Only", "Artist", playCount = 1, lastPlayedAtMillis = 3L),
        )
        val server = listOf(
            server("Mist", "EsDeeKid", playCount = 6, completedCount = 5, lastPlayedAtMillis = 40L),
            server("Tartan", "EsDeeKid", playCount = 4, completedCount = 4, lastPlayedAtMillis = 30L),
        )
        val once = HistoryMerge.merge(local, server)
        val twice = HistoryMerge.merge(once, server)
        assertEquals(once, twice)
    }

    @Test
    fun serverDataAlreadyReflectedLocallyChangesNothing() {
        // Same-device re-login: local already holds everything the
        // server knows (it reported those events itself).
        val local = listOf(
            local("Mist", "EsDeeKid", videoId = "v1", playCount = 5, totalPlayTimeMs = 700L, skipCount = 1, lastPlayedAtMillis = 100L),
        )
        val merged = HistoryMerge.merge(
            local,
            listOf(server("Mist", "EsDeeKid", playCount = 5, completedCount = 5, lastPlayedAtMillis = 100L)),
        )
        assertEquals(local, merged)
    }

    @Test
    fun blankMetadataEntryIsSkipped() {
        val merged = HistoryMerge.merge(
            emptyList(),
            listOf(server("", "", completedCount = 5, lastPlayedAtMillis = 10L)),
        )
        assertEquals(emptyList<HistoryMerge.LocalStat>(), merged)
    }

    @Test
    fun serverOnlyRowsAppendAfterLocalRowsInServerOrder() {
        val local = listOf(local("B", "Artist", playCount = 1))
        val merged = HistoryMerge.merge(
            local,
            listOf(
                server("Z", "Artist", completedCount = 1),
                server("A", "Artist", completedCount = 1),
            ),
        )
        assertEquals(listOf("B", "Z", "A"), merged.map { it.title })
    }
}

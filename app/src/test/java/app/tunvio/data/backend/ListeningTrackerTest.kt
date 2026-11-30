package app.tunvio.data.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Play / complete / skip scoring: the same rules the own app ships,
 * verified against the pure tracker without a player.
 */
class ListeningTrackerTest {

    private fun snap(
        key: String?,
        positionMs: Long = 0,
        durationMs: Long = 180_000,
        isPlaying: Boolean = true,
        title: String = "Mist",
        artist: String = "EsDeeKid",
    ) = TrackSnapshot(
        key = key,
        title = title,
        artist = artist,
        positionMs = positionMs,
        durationMs = durationMs,
        isPlaying = isPlaying,
    )

    private fun types(events: List<ListeningEvent>) = events.map { it.type }

    @Test
    fun trackBecomingCurrentIsAPlay() {
        val tracker = ListeningTracker()
        val events = tracker.onSnapshot(snap("v1"))
        assertEquals(listOf("play"), types(events))
        assertEquals("Mist", events[0].trackTitle)
        assertEquals("EsDeeKid", events[0].artist)
        assertEquals(180, events[0].durationSec)
    }

    @Test
    fun switchingEarlyIsASkipForTheOldTrack() {
        val tracker = ListeningTracker()
        tracker.onSnapshot(snap("v1"))
        tracker.onSnapshot(snap("v1", positionMs = 30_000))
        val events = tracker.onSnapshot(snap("v2", title = "Tartan"))
        assertEquals(listOf("skip", "play"), types(events))
        assertEquals("Mist", events[0].trackTitle)
        assertEquals("Tartan", events[1].trackTitle)
    }

    @Test
    fun switchingAfterNinetyPercentIsAComplete() {
        val tracker = ListeningTracker()
        tracker.onSnapshot(snap("v1"))
        tracker.onSnapshot(snap("v1", positionMs = 170_000))
        val events = tracker.onSnapshot(snap("v2", title = "Tartan"))
        assertEquals(listOf("complete", "play"), types(events))
    }

    @Test
    fun queueEndingOnTheTrackIsACompleteNotASkip() {
        val tracker = ListeningTracker()
        tracker.onSnapshot(snap("v1"))
        tracker.onSnapshot(snap("v1", positionMs = 179_500))
        val endEvents = tracker.onSnapshot(snap("v1", positionMs = 179_800, isPlaying = false))
        assertEquals(listOf("complete"), types(endEvents))
        // Clearing the queue afterwards must not double-report.
        val clearEvents = tracker.onSnapshot(snap(null))
        assertTrue(clearEvents.isEmpty())
    }

    @Test
    fun clearingEarlyIsASkip() {
        val tracker = ListeningTracker()
        tracker.onSnapshot(snap("v1"))
        tracker.onSnapshot(snap("v1", positionMs = 10_000))
        val events = tracker.onSnapshot(snap(null))
        assertEquals(listOf("skip"), types(events))
    }

    @Test
    fun repeatOneWrapCountsACompleteAndANewPlay() {
        val tracker = ListeningTracker()
        tracker.onSnapshot(snap("v1"))
        tracker.onSnapshot(snap("v1", positionMs = 175_000))
        val events = tracker.onSnapshot(snap("v1", positionMs = 500))
        assertEquals(listOf("complete", "play"), types(events))
    }

    @Test
    fun seekBackMidTrackIsNotAWrap() {
        val tracker = ListeningTracker()
        tracker.onSnapshot(snap("v1"))
        tracker.onSnapshot(snap("v1", positionMs = 60_000))
        val events = tracker.onSnapshot(snap("v1", positionMs = 5_000))
        assertTrue(events.isEmpty())
    }

    @Test
    fun unknownDurationScoresAsSkipAndOmitsDuration() {
        val tracker = ListeningTracker()
        tracker.onSnapshot(snap("v1", durationMs = 0))
        val events = tracker.onSnapshot(snap(null, durationMs = 0))
        assertEquals(listOf("skip"), types(events))
        assertEquals(null, events[0].durationSec)
    }

    @Test
    fun nothingLoadedProducesNothing() {
        val tracker = ListeningTracker()
        assertTrue(tracker.onSnapshot(snap(null)).isEmpty())
        assertTrue(tracker.onSnapshot(snap(null)).isEmpty())
    }

    @Test
    fun blankMetadataIsNeverReported() {
        val tracker = ListeningTracker()
        // No title or no artist: not a play — the local stats store
        // refuses these rows too, so the two can never disagree.
        assertTrue(tracker.onSnapshot(snap("v1", title = "")).isEmpty())
        assertTrue(tracker.onSnapshot(snap("v1", artist = "  ")).isEmpty())
        // A real track afterwards still starts cleanly.
        assertEquals(listOf("play"), types(tracker.onSnapshot(snap("v1"))))
    }
}

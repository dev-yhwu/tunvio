package app.tunvio.data.stats

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeeklyListeningStatsEngineTest {
    private val zone: ZoneId = ZoneId.of("Asia/Kathmandu")
    // Wednesday 9 Dec 2026; ISO week is Mon 7 Dec to Sun 13 Dec.
    private val today: LocalDate = LocalDate.of(2026, 12, 9)

    private fun event(
        title: String,
        artist: String,
        dateTime: LocalDateTime,
        minutes: Long = 4,
        completed: Boolean = true,
    ) = ListeningEventInput(
        title = title,
        artist = artist,
        listenedMs = minutes * 60_000,
        completed = completed,
        playedAtMillis = dateTime.atZone(zone).toInstant().toEpochMilli(),
    )

    @Test
    fun weeklyWindowUsesMondayToSundayAndRealMinutes() {
        val stats = WeeklyListeningStatsEngine.compute(
            events = listOf(
                event("Before", "Old", LocalDateTime.of(2026, 12, 6, 23, 59), minutes = 90),
                event("Song A", "Artist A", LocalDateTime.of(2026, 12, 7, 0, 1), minutes = 3),
                event("Song A", "Artist A", LocalDateTime.of(2026, 12, 8, 12, 0), minutes = 4),
                event("Song B", "Artist B", LocalDateTime.of(2026, 12, 13, 23, 59), minutes = 5),
                event("After", "Future", LocalDateTime.of(2026, 12, 14, 0, 1), minutes = 90),
            ),
            aggregates = listOf(
                ListeningTrackAggregateInput(
                    title = "song a",
                    artist = "artist a",
                    artworkUrl = "https://example.invalid/a.jpg",
                    videoId = "abc123",
                    totalPlayTimeMs = 600_000,
                    playCount = 9,
                ),
            ),
            today = today,
            zoneId = zone,
        )

        assertEquals(ListeningStatsMode.WEEK, stats.mode)
        assertEquals(LocalDate.of(2026, 12, 7), stats.weekStart)
        assertEquals(LocalDate.of(2026, 12, 13), stats.weekEnd)
        assertEquals(12L, stats.totalMinutes)
        assertEquals(3, stats.totalPlays)
        assertEquals("Song A", stats.topSong?.title)
        assertEquals(2, stats.topSong?.plays)
        assertEquals("abc123", stats.topSong?.videoId)
        assertEquals("Artist A", stats.topArtist?.name)
    }

    @Test
    fun sparseWeekFallsBackToHonestAllTimeAggregates() {
        val stats = WeeklyListeningStatsEngine.compute(
            events = listOf(
                event("Only", "One", LocalDateTime.of(2026, 12, 9, 10, 0), minutes = 2),
            ),
            aggregates = listOf(
                ListeningTrackAggregateInput(
                    title = "Old Favourite",
                    artist = "Artist A",
                    artworkUrl = "https://example.invalid/old.jpg",
                    totalPlayTimeMs = 61 * 60_000,
                    playCount = 14,
                ),
                ListeningTrackAggregateInput(
                    title = "Second",
                    artist = "Artist A",
                    totalPlayTimeMs = 20 * 60_000,
                    playCount = 5,
                ),
            ),
            today = today,
            zoneId = zone,
        )

        assertEquals(ListeningStatsMode.ALL_TIME, stats.mode)
        assertEquals(81L, stats.totalMinutes)
        assertEquals(19, stats.totalPlays)
        assertEquals("Old Favourite", stats.topSong?.title)
        assertEquals("Artist A", stats.topArtist?.name)
        assertTrue(stats.insights.isEmpty())
    }

    @Test
    fun emptyListeningProducesEmptyState() {
        val stats = WeeklyListeningStatsEngine.compute(
            events = emptyList(),
            aggregates = emptyList(),
            today = today,
            zoneId = zone,
        )
        assertEquals(ListeningStatsMode.EMPTY, stats.mode)
        assertEquals(0L, stats.totalMinutes)
        assertNull(stats.topSong)
        assertNull(stats.topArtist)
    }

    @Test
    fun insightsOnlyAppearAfterThresholds() {
        val events = mutableListOf<ListeningEventInput>()
        // Six Monday night plays, five completed.
        repeat(6) { index ->
            events += event(
                title = "Night $index",
                artist = if (index < 3) "Known" else "Fresh $index",
                dateTime = LocalDateTime.of(2026, 12, 7, 23, index),
                minutes = 5,
                completed = index != 0,
            )
        }
        // Four Tuesday plays makes busiest day and completion meaningful.
        repeat(4) { index ->
            events += event(
                title = "Day $index",
                artist = "Known",
                dateTime = LocalDateTime.of(2026, 12, 8, 12, index),
                minutes = 5,
            )
        }
        // Prior history proves Fresh artists are actually new this week.
        events += event(
            "Earlier",
            "Known",
            LocalDateTime.of(2026, 11, 30, 12, 0),
            minutes = 5,
        )

        val stats = WeeklyListeningStatsEngine.compute(
            events = events,
            aggregates = emptyList(),
            today = today,
            zoneId = zone,
        )
        val byKind = stats.insights.associateBy { it.kind }

        assertEquals("Monday", byKind[ListeningInsight.Kind.BUSIEST_DAY]?.value)
        assertEquals("60%", byKind[ListeningInsight.Kind.NIGHT_SHARE]?.value)
        assertEquals("3", byKind[ListeningInsight.Kind.NEW_ARTISTS]?.value)
        assertEquals("90%", byKind[ListeningInsight.Kind.COMPLETION_RATE]?.value)
    }

    @Test
    fun firstWeekCannotClaimNewArtists() {
        val events = (0 until 4).map { index ->
            event(
                "Song $index",
                "Artist $index",
                LocalDateTime.of(2026, 12, 7 + index, 12, 0),
                minutes = 4,
            )
        }
        val stats = WeeklyListeningStatsEngine.compute(events, emptyList(), today, zone)
        assertTrue(stats.insights.none { it.kind == ListeningInsight.Kind.NEW_ARTISTS })
    }
}

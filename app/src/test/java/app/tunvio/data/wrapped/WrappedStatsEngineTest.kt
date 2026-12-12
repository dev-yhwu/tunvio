package app.tunvio.data.wrapped

import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Test

class WrappedStatsEngineTest {

    private val utc: ZoneId = ZoneId.of("UTC")

    private fun track(
        title: String,
        artist: String,
        plays: Int,
        minutes: Long = plays * 3L,
        skips: Int = 0,
        artwork: String? = null,
    ) = WrappedTrackInput(
        title = title,
        artist = artist,
        artworkUrl = artwork,
        totalPlayTimeMs = minutes * 60_000L,
        playCount = plays,
        skipCount = skips,
    )

    private fun event(day: Int, hour: Int, minutes: Long = 3L) = WrappedEventInput(
        playedAtMillis = LocalDateTime.of(2026, 12, day, hour, 0)
            .atZone(utc).toInstant().toEpochMilli(),
        listenedMs = minutes * 60_000L,
        completed = true,
    )

    // ---- totals / minutes math ----

    @Test
    fun minutesAndTotalsComeFromRealAggregates() {
        val stats = WrappedStatsEngine.compute(
            tracks = listOf(
                track("A", "X", plays = 4, minutes = 13),
                track("B", "Y", plays = 6, minutes = 17, skips = 2),
            ),
            events = emptyList(),
            likedSongs = 9,
            zoneId = utc,
        )
        assertThat(stats.totalMinutes).isEqualTo(30L)
        assertThat(stats.totalListenedMs).isEqualTo(30L * 60_000L)
        assertThat(stats.totalPlays).isEqualTo(10)
        assertThat(stats.totalSkips).isEqualTo(2)
        assertThat(stats.uniqueSongs).isEqualTo(2)
        assertThat(stats.uniqueArtists).isEqualTo(2)
        assertThat(stats.likedSongs).isEqualTo(9)
    }

    @Test
    fun blankAndNeverPlayedRowsAreIgnored() {
        val stats = WrappedStatsEngine.compute(
            tracks = listOf(
                track("", "X", plays = 5),
                track("A", " ", plays = 5),
                track("B", "Y", plays = 0, minutes = 0),
                track("C", "Z", plays = 3),
            ),
            events = emptyList(),
            zoneId = utc,
        )
        assertThat(stats.uniqueSongs).isEqualTo(1)
        assertThat(stats.topSong?.title).isEqualTo("C")
    }

    // ---- top lists ----

    @Test
    fun topSongsOrderByPlaysThenMinutesThenTitle() {
        val stats = WrappedStatsEngine.compute(
            tracks = listOf(
                track("Beta", "X", plays = 5, minutes = 10),
                track("Alpha", "X", plays = 5, minutes = 10),
                track("Gamma", "X", plays = 5, minutes = 20),
                track("Delta", "X", plays = 9, minutes = 5),
                track("Epsilon", "X", plays = 1),
                track("Zeta", "X", plays = 2),
            ),
            events = emptyList(),
            zoneId = utc,
        )
        assertThat(stats.topSongs.map { it.title })
            .containsExactly("Delta", "Gamma", "Alpha", "Beta", "Zeta")
            .inOrder()
    }

    @Test
    fun topArtistsAggregateCaseInsensitively() {
        val stats = WrappedStatsEngine.compute(
            tracks = listOf(
                track("A", "The Band", plays = 3, artwork = "art-a"),
                track("B", "the band", plays = 4),
                track("C", "Solo", plays = 6, artwork = "art-c"),
            ),
            events = emptyList(),
            zoneId = utc,
        )
        assertThat(stats.uniqueArtists).isEqualTo(2)
        assertThat(stats.topArtist?.playCount).isEqualTo(7)
        assertThat(stats.topArtist?.songCount).isEqualTo(2)
        // Artwork comes from the artist's most-played song that has art.
        assertThat(stats.topArtist?.artworkUrl).isEqualTo("art-a")
        assertThat(stats.topArtists[1].name).isEqualTo("Solo")
    }

    @Test
    fun repeatAndSkipRates() {
        val stats = WrappedStatsEngine.compute(
            tracks = listOf(
                track("A", "X", plays = 8, skips = 2),
                track("B", "Y", plays = 2, skips = 8),
            ),
            events = emptyList(),
            zoneId = utc,
        )
        // 10 plays, 2 unique songs -> 80% replays.
        assertThat(stats.repeatRate).isWithin(0.001).of(0.8)
        // 10 skips out of 20 attempts.
        assertThat(stats.skipRate).isWithin(0.001).of(0.5)
    }

    // ---- time buckets ----

    @Test
    fun bucketBoundaries() {
        assertThat(WrappedStatsEngine.bucketForHour(0)).isEqualTo(TimeBucket.LATE_NIGHT)
        assertThat(WrappedStatsEngine.bucketForHour(4)).isEqualTo(TimeBucket.LATE_NIGHT)
        assertThat(WrappedStatsEngine.bucketForHour(5)).isEqualTo(TimeBucket.EARLY_MORNING)
        assertThat(WrappedStatsEngine.bucketForHour(8)).isEqualTo(TimeBucket.EARLY_MORNING)
        assertThat(WrappedStatsEngine.bucketForHour(9)).isEqualTo(TimeBucket.MORNING)
        assertThat(WrappedStatsEngine.bucketForHour(11)).isEqualTo(TimeBucket.MORNING)
        assertThat(WrappedStatsEngine.bucketForHour(12)).isEqualTo(TimeBucket.AFTERNOON)
        assertThat(WrappedStatsEngine.bucketForHour(16)).isEqualTo(TimeBucket.AFTERNOON)
        assertThat(WrappedStatsEngine.bucketForHour(17)).isEqualTo(TimeBucket.EVENING)
        assertThat(WrappedStatsEngine.bucketForHour(21)).isEqualTo(TimeBucket.EVENING)
        assertThat(WrappedStatsEngine.bucketForHour(22)).isEqualTo(TimeBucket.NIGHT)
        assertThat(WrappedStatsEngine.bucketForHour(23)).isEqualTo(TimeBucket.NIGHT)
    }

    @Test
    fun timePatternNeedsEnoughEvents() {
        val tracks = listOf(track("A", "X", plays = 30))
        val few = WrappedStatsEngine.compute(
            tracks, events = (1..10).map { event(day = 1 + it % 3, hour = 23) }, zoneId = utc,
        )
        assertThat(few.peakBucket).isNull()
        assertThat(few.bucketShares).isEmpty()

        val enough = WrappedStatsEngine.compute(
            tracks, events = (1..24).map { event(day = 1 + it % 4, hour = 23) }, zoneId = utc,
        )
        assertThat(enough.peakBucket).isEqualTo(TimeBucket.NIGHT)
        assertThat(enough.bucketShares.values.sum()).isWithin(0.001).of(1.0)
        assertThat(enough.bucketShares[TimeBucket.NIGHT]).isWithin(0.001).of(1.0)
    }

    // ---- busiest day ----

    @Test
    fun busiestDayPicksMostMinutes() {
        val events = buildList {
            repeat(4) { add(event(day = 2, hour = 20, minutes = 10)) } // 40 min
            repeat(4) { add(event(day = 3, hour = 20, minutes = 5)) } // 20 min
            repeat(4) { add(event(day = 4, hour = 20, minutes = 5)) } // 20 min
        }
        val stats = WrappedStatsEngine.compute(
            listOf(track("A", "X", plays = 30)), events, zoneId = utc,
        )
        assertThat(stats.busiestDay).isEqualTo(LocalDate.of(2026, 12, 2))
        assertThat(stats.busiestDayMinutes).isEqualTo(40L)
        assertThat(stats.busiestDayPlays).isEqualTo(4)
        assertThat(stats.slides).contains(WrappedSlide.BUSIEST_DAY)
    }

    @Test
    fun busiestDaySkippedWhenEventsTooFewOrTooConcentrated() {
        val tracks = listOf(track("A", "X", plays = 30))
        val tooFew = WrappedStatsEngine.compute(
            tracks, events = (1..9).map { event(day = 1 + it % 3, hour = 20) }, zoneId = utc,
        )
        assertThat(tooFew.busiestDay).isNull()
        assertThat(tooFew.slides).doesNotContain(WrappedSlide.BUSIEST_DAY)

        // Plenty of events, but all on two days — not a pattern yet.
        val concentrated = WrappedStatsEngine.compute(
            tracks, events = (1..20).map { event(day = 1 + it % 2, hour = 20) }, zoneId = utc,
        )
        assertThat(concentrated.busiestDay).isNull()
    }

    // ---- archetypes ----

    private fun archetypeOf(
        tracks: List<WrappedTrackInput>,
        events: List<WrappedEventInput> = emptyList(),
    ) = WrappedStatsEngine.compute(tracks, events, zoneId = utc).archetype

    @Test
    fun archetypeJustStartingBelowThreshold() {
        assertThat(archetypeOf(listOf(track("A", "X", plays = 9))))
            .isEqualTo(WrappedArchetype.JUST_STARTING)
        assertThat(archetypeOf(emptyList())).isEqualTo(WrappedArchetype.JUST_STARTING)
    }

    @Test
    fun archetypeNightOwlAndEarlyBirdNeedRealEvents() {
        // Balanced library so no other rule fires first.
        val tracks = (1..20).map { track("S$it", "Artist$it", plays = 2) }
        val nightEvents = (1..24).map { event(day = 1 + it % 4, hour = if (it % 2 == 0) 23 else 1) }
        assertThat(archetypeOf(tracks, nightEvents)).isEqualTo(WrappedArchetype.NIGHT_OWL)

        val earlyEvents = (1..24).map { event(day = 1 + it % 4, hour = 6) }
        assertThat(archetypeOf(tracks, earlyEvents)).isEqualTo(WrappedArchetype.EARLY_BIRD)

        // Same library, no timestamps: never claims a time-of-day type.
        assertThat(archetypeOf(tracks)).isNotEqualTo(WrappedArchetype.NIGHT_OWL)
        assertThat(archetypeOf(tracks)).isNotEqualTo(WrappedArchetype.EARLY_BIRD)
    }

    @Test
    fun archetypeRepeatOffender() {
        val tracks = listOf(
            track("A", "X", plays = 20),
            track("B", "Y", plays = 10),
            track("C", "Z", plays = 10),
        )
        assertThat(archetypeOf(tracks)).isEqualTo(WrappedArchetype.REPEAT_OFFENDER)
    }

    @Test
    fun archetypeLoyalist() {
        // 10 unique songs / 20 plays keeps repeat rate under the repeat rule,
        // but one artist owns half the plays.
        val tracks = buildList {
            repeat(5) { add(track("Fav$it", "Favourite", plays = 2)) }
            repeat(5) { add(track("Other$it", "Artist$it", plays = 2)) }
        }
        assertThat(archetypeOf(tracks)).isEqualTo(WrappedArchetype.LOYALIST)
    }

    @Test
    fun archetypeExplorer() {
        val tracks = (1..20).map { track("S$it", "Artist$it", plays = 2) }
        assertThat(archetypeOf(tracks)).isEqualTo(WrappedArchetype.EXPLORER)
    }

    @Test
    fun archetypeRestlessSkipper() {
        // Repeat/loyalist/explorer all stay under their bars; skips dominate.
        val tracks = buildList {
            repeat(4) { add(track("A$it", "ArtistA", plays = 2, skips = 3)) }
            repeat(4) { add(track("B$it", "ArtistB", plays = 2, skips = 3)) }
            repeat(4) { add(track("C$it", "ArtistC", plays = 2, skips = 3)) }
        }
        assertThat(archetypeOf(tracks)).isEqualTo(WrappedArchetype.RESTLESS_SKIPPER)
    }

    @Test
    fun archetypeAllRounderFallback() {
        val tracks = buildList {
            repeat(4) { add(track("A$it", "ArtistA", plays = 2)) }
            repeat(4) { add(track("B$it", "ArtistB", plays = 2)) }
            repeat(4) { add(track("C$it", "ArtistC", plays = 2)) }
        }
        assertThat(archetypeOf(tracks)).isEqualTo(WrappedArchetype.ALL_ROUNDER)
    }

    // ---- slide plans / sparse data ----

    @Test
    fun emptyDataGetsFriendlyTwoSlideStory() {
        val stats = WrappedStatsEngine.compute(emptyList(), emptyList(), zoneId = utc)
        assertThat(stats.isEmpty).isTrue()
        assertThat(stats.slides)
            .containsExactly(WrappedSlide.OPENER, WrappedSlide.STARTING).inOrder()
        assertThat(stats.topSong).isNull()
        assertThat(stats.totalMinutes).isEqualTo(0L)
    }

    @Test
    fun sparseDataGetsShortStoryWithSummary() {
        val stats = WrappedStatsEngine.compute(
            listOf(track("A", "X", plays = 3), track("B", "Y", plays = 2)),
            emptyList(),
            zoneId = utc,
        )
        assertThat(stats.slides).containsExactly(
            WrappedSlide.OPENER,
            WrappedSlide.MINUTES,
            WrappedSlide.TOP_SONG,
            WrappedSlide.STARTING,
            WrappedSlide.SUMMARY,
        ).inOrder()
    }

    @Test
    fun fullStorySkipsListSlidesWithTooFewEntries() {
        // 12 plays but only 2 songs / 1 artist: no top-5 list slides,
        // no busiest day without events.
        val stats = WrappedStatsEngine.compute(
            listOf(track("A", "X", plays = 7), track("B", "X", plays = 5)),
            emptyList(),
            zoneId = utc,
        )
        assertThat(stats.slides).containsExactly(
            WrappedSlide.OPENER,
            WrappedSlide.MINUTES,
            WrappedSlide.TOP_SONG,
            WrappedSlide.TOP_ARTIST,
            WrappedSlide.ARCHETYPE,
            WrappedSlide.SUMMARY,
        ).inOrder()
    }

    @Test
    fun fullStoryWithEverything() {
        val tracks = (1..8).map { track("S$it", "Artist${it % 4}", plays = 6 - it / 2) }
        val events = (1..24).map { event(day = 1 + it % 4, hour = 20) }
        val stats = WrappedStatsEngine.compute(tracks, events, zoneId = utc)
        assertThat(stats.slides).containsExactly(
            WrappedSlide.OPENER,
            WrappedSlide.MINUTES,
            WrappedSlide.TOP_SONG,
            WrappedSlide.TOP_SONGS,
            WrappedSlide.TOP_ARTIST,
            WrappedSlide.TOP_ARTISTS,
            WrappedSlide.BUSIEST_DAY,
            WrappedSlide.ARCHETYPE,
            WrappedSlide.SUMMARY,
        ).inOrder()
    }
}

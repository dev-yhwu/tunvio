package app.tunvio.data.wrapped

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Tunvio Wrapped stats engine — pure and deterministic.
 *
 * Every number comes from real local data only:
 *  - per-track aggregates from `song_play_stats` (play counts, real
 *    accumulated listened milliseconds, skip counts), and
 *  - per-play events from `play_events` (timestamps), which only exist
 *    from the version that introduced the table onward.
 *
 * Nothing is estimated or fabricated. When a signal does not exist yet
 * (no events, too few plays), the corresponding slide is simply left out
 * of [WrappedStats.slides] instead of being filled with a guess.
 */

/** One row of `song_play_stats`, decoupled from Room for testability. */
data class WrappedTrackInput(
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    val totalPlayTimeMs: Long = 0L,
    val playCount: Int = 0,
    val skipCount: Int = 0,
    val lastPlayedAtMillis: Long = 0L,
)

/** One row of `play_events`: a single track transition that was listened to. */
data class WrappedEventInput(
    val playedAtMillis: Long,
    val listenedMs: Long,
    val completed: Boolean,
)

data class WrappedSong(
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val playCount: Int,
    val minutes: Long,
)

data class WrappedArtist(
    val name: String,
    val artworkUrl: String?,
    val playCount: Int,
    val minutes: Long,
    val songCount: Int,
)

/** Part of day a play happened in, by local hour. */
enum class TimeBucket {
    LATE_NIGHT, // 00:00–04:59
    EARLY_MORNING, // 05:00–08:59
    MORNING, // 09:00–11:59
    AFTERNOON, // 12:00–16:59
    EVENING, // 17:00–21:59
    NIGHT, // 22:00–23:59
}

enum class WrappedArchetype {
    NIGHT_OWL,
    EARLY_BIRD,
    REPEAT_OFFENDER,
    LOYALIST,
    EXPLORER,
    RESTLESS_SKIPPER,
    ALL_ROUNDER,
    JUST_STARTING,
}

enum class WrappedSlide {
    OPENER,
    MINUTES,
    TOP_SONG,
    TOP_SONGS,
    TOP_ARTIST,
    TOP_ARTISTS,
    BUSIEST_DAY,
    ARCHETYPE,
    STARTING,
    SUMMARY,
}

data class WrappedStats(
    val totalListenedMs: Long,
    val totalMinutes: Long,
    val totalPlays: Int,
    val totalSkips: Int,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val likedSongs: Int,
    /** Share of plays that were replays of an already-played song, 0..1. */
    val repeatRate: Double,
    /** Share of started songs that were skipped, 0..1. */
    val skipRate: Double,
    val topSongs: List<WrappedSong>,
    val topArtists: List<WrappedArtist>,
    /** Null until enough timestamped events exist to name a real day. */
    val busiestDay: LocalDate?,
    val busiestDayMinutes: Long,
    val busiestDayPlays: Int,
    /** Null until enough timestamped events exist. Shares are of listened ms. */
    val peakBucket: TimeBucket?,
    val bucketShares: Map<TimeBucket, Double>,
    val archetype: WrappedArchetype,
    val slides: List<WrappedSlide>,
) {
    val topSong: WrappedSong? get() = topSongs.firstOrNull()
    val topArtist: WrappedArtist? get() = topArtists.firstOrNull()
    val isEmpty: Boolean get() = totalPlays == 0 && totalListenedMs == 0L
}

object WrappedStatsEngine {

    /** Below this many completed plays the story stays in "just starting" mode. */
    const val MIN_PLAYS_FOR_FULL_STORY = 10

    /** Timestamped events needed before a busiest day is named. */
    const val MIN_EVENTS_FOR_BUSIEST_DAY = 10
    const val MIN_DAYS_FOR_BUSIEST_DAY = 3

    /** Timestamped events needed before a time-of-day pattern is claimed. */
    const val MIN_EVENTS_FOR_TIME_PATTERN = 20

    fun bucketForHour(hour: Int): TimeBucket = when (hour.coerceIn(0, 23)) {
        in 0..4 -> TimeBucket.LATE_NIGHT
        in 5..8 -> TimeBucket.EARLY_MORNING
        in 9..11 -> TimeBucket.MORNING
        in 12..16 -> TimeBucket.AFTERNOON
        in 17..21 -> TimeBucket.EVENING
        else -> TimeBucket.NIGHT
    }

    fun compute(
        tracks: List<WrappedTrackInput>,
        events: List<WrappedEventInput>,
        likedSongs: Int = 0,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): WrappedStats {
        val real = tracks.filter {
            it.title.isNotBlank() && it.artist.isNotBlank() &&
                (it.playCount > 0 || it.totalPlayTimeMs > 0L)
        }

        val totalListenedMs = real.sumOf { it.totalPlayTimeMs.coerceAtLeast(0L) }
        val totalPlays = real.sumOf { it.playCount.coerceAtLeast(0) }
        val totalSkips = real.sumOf { it.skipCount.coerceAtLeast(0) }
        val uniqueSongs = real.size

        // Deterministic ordering: plays, then listened time, then title.
        val sortedSongs = real.sortedWith(
            compareByDescending<WrappedTrackInput> { it.playCount }
                .thenByDescending { it.totalPlayTimeMs }
                .thenBy { it.title.lowercase() }
                .thenBy { it.artist.lowercase() },
        )
        val topSongs = sortedSongs.take(5).map {
            WrappedSong(
                title = it.title.trim(),
                artist = it.artist.trim(),
                artworkUrl = it.artworkUrl?.takeIf(String::isNotBlank),
                playCount = it.playCount,
                minutes = it.totalPlayTimeMs.coerceAtLeast(0L) / 60_000L,
            )
        }

        val byArtist = real.groupBy { it.artist.trim().lowercase() }
        val topArtists = byArtist.values.map { rows ->
            val best = rows.maxWithOrNull(
                compareBy<WrappedTrackInput> { it.playCount }
                    .thenBy { it.totalPlayTimeMs },
            )
            WrappedArtist(
                name = rows.first().artist.trim(),
                artworkUrl = rows.sortedByDescending { it.playCount }
                    .firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) },
                playCount = rows.sumOf { it.playCount.coerceAtLeast(0) },
                minutes = rows.sumOf { it.totalPlayTimeMs.coerceAtLeast(0L) } / 60_000L,
                songCount = rows.size,
            ) to (best?.totalPlayTimeMs ?: 0L)
        }.sortedWith(
            compareByDescending<Pair<WrappedArtist, Long>> { it.first.playCount }
                .thenByDescending { it.first.minutes }
                .thenByDescending { it.second }
                .thenBy { it.first.name.lowercase() },
        ).take(5).map { it.first }

        val uniqueArtists = byArtist.size
        val repeatRate = if (totalPlays > 0) {
            (1.0 - uniqueSongs.toDouble() / totalPlays).coerceIn(0.0, 1.0)
        } else 0.0
        val attempts = totalPlays + totalSkips
        val skipRate = if (attempts > 0) totalSkips.toDouble() / attempts else 0.0

        // ---- Timestamped events: busiest day + time-of-day pattern ----
        val realEvents = events.filter { it.playedAtMillis > 0L && it.listenedMs > 0L }
        var busiestDay: LocalDate? = null
        var busiestDayMinutes = 0L
        var busiestDayPlays = 0
        if (realEvents.size >= MIN_EVENTS_FOR_BUSIEST_DAY) {
            val byDay = realEvents.groupBy {
                Instant.ofEpochMilli(it.playedAtMillis).atZone(zoneId).toLocalDate()
            }
            if (byDay.size >= MIN_DAYS_FOR_BUSIEST_DAY) {
                val (day, dayEvents) = byDay.entries.maxWithOrNull(
                    compareBy<Map.Entry<LocalDate, List<WrappedEventInput>>> {
                        it.value.sumOf { e -> e.listenedMs }
                    }.thenBy { it.value.size }.thenBy { it.key },
                )!!
                busiestDay = day
                busiestDayMinutes = dayEvents.sumOf { it.listenedMs } / 60_000L
                busiestDayPlays = dayEvents.size
            }
        }

        var peakBucket: TimeBucket? = null
        var bucketShares: Map<TimeBucket, Double> = emptyMap()
        if (realEvents.size >= MIN_EVENTS_FOR_TIME_PATTERN) {
            val totalEventMs = realEvents.sumOf { it.listenedMs }.toDouble()
            if (totalEventMs > 0.0) {
                val msByBucket = realEvents.groupBy {
                    bucketForHour(Instant.ofEpochMilli(it.playedAtMillis).atZone(zoneId).hour)
                }.mapValues { (_, evts) -> evts.sumOf { it.listenedMs } }
                bucketShares = TimeBucket.entries.associateWith {
                    (msByBucket[it] ?: 0L) / totalEventMs
                }
                peakBucket = bucketShares.maxByOrNull { it.value }?.key
            }
        }

        val archetype = archetype(
            totalPlays = totalPlays,
            uniqueArtists = uniqueArtists,
            repeatRate = repeatRate,
            skipRate = skipRate,
            totalSkips = totalSkips,
            topArtistShare = if (totalPlays > 0) {
                (topArtists.firstOrNull()?.playCount ?: 0).toDouble() / totalPlays
            } else 0.0,
            bucketShares = bucketShares,
        )

        val slides = slidePlan(
            isEmpty = totalPlays == 0 && totalListenedMs == 0L,
            totalPlays = totalPlays,
            totalListenedMs = totalListenedMs,
            songCount = topSongs.size,
            artistCount = topArtists.size,
            hasBusiestDay = busiestDay != null,
        )

        return WrappedStats(
            totalListenedMs = totalListenedMs,
            totalMinutes = totalListenedMs / 60_000L,
            totalPlays = totalPlays,
            totalSkips = totalSkips,
            uniqueSongs = uniqueSongs,
            uniqueArtists = uniqueArtists,
            likedSongs = likedSongs.coerceAtLeast(0),
            repeatRate = repeatRate,
            skipRate = skipRate,
            topSongs = topSongs,
            topArtists = topArtists,
            busiestDay = busiestDay,
            busiestDayMinutes = busiestDayMinutes,
            busiestDayPlays = busiestDayPlays,
            peakBucket = peakBucket,
            bucketShares = bucketShares,
            archetype = archetype,
            slides = slides,
        )
    }

    /**
     * Deterministic archetype rules, checked in priority order. Time-of-day
     * archetypes only fire when real timestamped events back them.
     */
    internal fun archetype(
        totalPlays: Int,
        uniqueArtists: Int,
        repeatRate: Double,
        skipRate: Double,
        totalSkips: Int,
        topArtistShare: Double,
        bucketShares: Map<TimeBucket, Double>,
    ): WrappedArchetype {
        if (totalPlays < MIN_PLAYS_FOR_FULL_STORY) return WrappedArchetype.JUST_STARTING

        val nightShare = (bucketShares[TimeBucket.NIGHT] ?: 0.0) +
            (bucketShares[TimeBucket.LATE_NIGHT] ?: 0.0)
        if (bucketShares.isNotEmpty() && nightShare >= 0.40) return WrappedArchetype.NIGHT_OWL

        val earlyShare = bucketShares[TimeBucket.EARLY_MORNING] ?: 0.0
        if (bucketShares.isNotEmpty() && earlyShare >= 0.35) return WrappedArchetype.EARLY_BIRD

        if (repeatRate >= 0.55) return WrappedArchetype.REPEAT_OFFENDER
        if (topArtistShare >= 0.40) return WrappedArchetype.LOYALIST
        if (uniqueArtists >= 15 && uniqueArtists.toDouble() / totalPlays >= 0.35) {
            return WrappedArchetype.EXPLORER
        }
        if (totalSkips >= 10 && skipRate >= 0.45) return WrappedArchetype.RESTLESS_SKIPPER
        return WrappedArchetype.ALL_ROUNDER
    }

    internal fun slidePlan(
        isEmpty: Boolean,
        totalPlays: Int,
        totalListenedMs: Long,
        songCount: Int,
        artistCount: Int,
        hasBusiestDay: Boolean,
    ): List<WrappedSlide> {
        if (isEmpty) return listOf(WrappedSlide.OPENER, WrappedSlide.STARTING)
        if (totalPlays < MIN_PLAYS_FOR_FULL_STORY) {
            return buildList {
                add(WrappedSlide.OPENER)
                if (totalListenedMs > 0L) add(WrappedSlide.MINUTES)
                if (songCount > 0) add(WrappedSlide.TOP_SONG)
                add(WrappedSlide.STARTING)
                add(WrappedSlide.SUMMARY)
            }
        }
        return buildList {
            add(WrappedSlide.OPENER)
            if (totalListenedMs > 0L) add(WrappedSlide.MINUTES)
            if (songCount > 0) add(WrappedSlide.TOP_SONG)
            if (songCount >= 3) add(WrappedSlide.TOP_SONGS)
            if (artistCount > 0) add(WrappedSlide.TOP_ARTIST)
            if (artistCount >= 3) add(WrappedSlide.TOP_ARTISTS)
            if (hasBusiestDay) add(WrappedSlide.BUSIEST_DAY)
            add(WrappedSlide.ARCHETYPE)
            add(WrappedSlide.SUMMARY)
        }
    }
}

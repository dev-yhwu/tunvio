package app.tunvio.data.stats

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Weekly listening stats, computed only from real on-device signals:
 * timestamped `play_events` for the current ISO week and
 * `song_play_stats` aggregates for artwork / the honest all-time fallback.
 *
 * The engine never invents a weekly number from all-time aggregates. If the
 * current week does not have enough timestamped listening yet, the result
 * switches to [ListeningStatsMode.ALL_TIME] and the UI labels it that way.
 */

data class ListeningEventInput(
    val title: String,
    val artist: String,
    val listenedMs: Long,
    val completed: Boolean,
    val playedAtMillis: Long,
)

data class ListeningTrackAggregateInput(
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    val videoId: String? = null,
    val totalPlayTimeMs: Long = 0L,
    val playCount: Int = 0,
)

enum class ListeningStatsMode {
    WEEK,
    ALL_TIME,
    EMPTY,
}

data class ListeningTopSong(
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val videoId: String? = null,
    val plays: Int,
    val minutes: Long,
)

data class ListeningTopArtist(
    val name: String,
    val artworkUrl: String?,
    val plays: Int,
    val minutes: Long,
    val songCount: Int,
)

data class ListeningInsight(
    val kind: Kind,
    val value: String,
    val detail: String,
) {
    enum class Kind {
        BUSIEST_DAY,
        NIGHT_SHARE,
        NEW_ARTISTS,
        COMPLETION_RATE,
    }
}

data class WeeklyListeningStats(
    val mode: ListeningStatsMode,
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    val totalListenedMs: Long,
    val totalMinutes: Long,
    val totalPlays: Int,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val topSong: ListeningTopSong?,
    val topArtist: ListeningTopArtist?,
    val insights: List<ListeningInsight>,
)

object WeeklyListeningStatsEngine {

    /** A week needs a few real events before its cards are claimed. */
    const val MIN_WEEK_EVENTS = 3
    const val MIN_WEEK_LISTENED_MS = 60_000L

    fun compute(
        events: List<ListeningEventInput>,
        aggregates: List<ListeningTrackAggregateInput>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): WeeklyListeningStats {
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(6)
        val startMillis = weekStart.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMillis = weekEnd.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val realEvents = events.filter {
            it.title.isNotBlank() && it.artist.isNotBlank() &&
                it.playedAtMillis > 0L && it.listenedMs > 0L
        }
        val weekEvents = realEvents.filter { it.playedAtMillis in startMillis until endMillis }
        val weekListenedMs = weekEvents.sumOf { it.listenedMs.coerceAtLeast(0L) }

        if (weekEvents.size >= MIN_WEEK_EVENTS && weekListenedMs >= MIN_WEEK_LISTENED_MS) {
            return weekly(
                weekStart = weekStart,
                weekEnd = weekEnd,
                weekEvents = weekEvents,
                priorEvents = realEvents.filter { it.playedAtMillis < startMillis },
                aggregates = aggregates,
                zoneId = zoneId,
            )
        }

        val realAggregates = aggregates.filter {
            it.title.isNotBlank() && it.artist.isNotBlank() &&
                (it.playCount > 0 || it.totalPlayTimeMs > 0L)
        }
        if (realAggregates.isEmpty()) {
            return WeeklyListeningStats(
                mode = ListeningStatsMode.EMPTY,
                weekStart = weekStart,
                weekEnd = weekEnd,
                totalListenedMs = 0L,
                totalMinutes = 0L,
                totalPlays = 0,
                uniqueSongs = 0,
                uniqueArtists = 0,
                topSong = null,
                topArtist = null,
                insights = emptyList(),
            )
        }
        return allTime(weekStart, weekEnd, realAggregates)
    }

    private fun weekly(
        weekStart: LocalDate,
        weekEnd: LocalDate,
        weekEvents: List<ListeningEventInput>,
        priorEvents: List<ListeningEventInput>,
        aggregates: List<ListeningTrackAggregateInput>,
        zoneId: ZoneId,
    ): WeeklyListeningStats {
        val artworkByTrack = aggregates
            .filter { !it.artworkUrl.isNullOrBlank() }
            .associateBy { trackKey(it.title, it.artist) }
        val artworkByArtist = aggregates
            .filter { !it.artworkUrl.isNullOrBlank() }
            .sortedByDescending { it.playCount }
            .groupBy { artistKey(it.artist) }
            .mapValues { (_, rows) -> rows.first().artworkUrl }

        val byTrack = weekEvents.groupBy { trackKey(it.title, it.artist) }
        val topSong = byTrack.values.map { rows ->
            val first = rows.first()
            ListeningTopSong(
                title = first.title.trim(),
                artist = first.artist.trim(),
                artworkUrl = artworkByTrack[trackKey(first.title, first.artist)]?.artworkUrl,
                videoId = artworkByTrack[trackKey(first.title, first.artist)]?.videoId,
                plays = rows.size,
                minutes = rows.sumOf { it.listenedMs } / 60_000L,
            ) to rows.sumOf { it.listenedMs }
        }.sortedWith(
            compareByDescending<Pair<ListeningTopSong, Long>> { it.first.plays }
                .thenByDescending { it.second }
                .thenBy { it.first.title.lowercase() },
        ).firstOrNull()?.first

        val byArtist = weekEvents.groupBy { artistKey(it.artist) }
        val topArtist = byArtist.values.map { rows ->
            val name = rows.first().artist.trim()
            ListeningTopArtist(
                name = name,
                artworkUrl = artworkByArtist[artistKey(name)]
                    ?: rows.firstNotNullOfOrNull {
                        artworkByTrack[trackKey(it.title, it.artist)]?.artworkUrl
                    },
                plays = rows.size,
                minutes = rows.sumOf { it.listenedMs } / 60_000L,
                songCount = rows.map { trackKey(it.title, it.artist) }.distinct().size,
            ) to rows.sumOf { it.listenedMs }
        }.sortedWith(
            compareByDescending<Pair<ListeningTopArtist, Long>> { it.first.plays }
                .thenByDescending { it.second }
                .thenBy { it.first.name.lowercase() },
        ).firstOrNull()?.first

        val totalListenedMs = weekEvents.sumOf { it.listenedMs.coerceAtLeast(0L) }
        return WeeklyListeningStats(
            mode = ListeningStatsMode.WEEK,
            weekStart = weekStart,
            weekEnd = weekEnd,
            totalListenedMs = totalListenedMs,
            totalMinutes = totalListenedMs / 60_000L,
            totalPlays = weekEvents.size,
            uniqueSongs = byTrack.size,
            uniqueArtists = byArtist.size,
            topSong = topSong,
            topArtist = topArtist,
            insights = insights(weekEvents, priorEvents, totalListenedMs, zoneId),
        )
    }

    private fun insights(
        weekEvents: List<ListeningEventInput>,
        priorEvents: List<ListeningEventInput>,
        totalListenedMs: Long,
        zoneId: ZoneId,
    ): List<ListeningInsight> {
        val result = mutableListOf<ListeningInsight>()

        // Busiest day: only when the week actually spans multiple days.
        val byDay = weekEvents.groupBy {
            Instant.ofEpochMilli(it.playedAtMillis).atZone(zoneId).toLocalDate()
        }
        if (weekEvents.size >= 5 && byDay.size >= 2) {
            val (day, rows) = byDay.entries.maxWithOrNull(
                compareBy<Map.Entry<LocalDate, List<ListeningEventInput>>> {
                    it.value.sumOf { event -> event.listenedMs }
                }.thenBy { it.value.size }.thenBy { it.key },
            )!!
            result += ListeningInsight(
                kind = ListeningInsight.Kind.BUSIEST_DAY,
                value = day.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() },
                detail = "${rows.sumOf { it.listenedMs } / 60_000L} min · ${rows.size} plays",
            )
        }

        // Night share: 22:00–04:59, only with enough listening to mean it.
        if (weekEvents.size >= 10 && totalListenedMs >= 30L * 60_000L) {
            val nightMs = weekEvents.filter {
                val hour = Instant.ofEpochMilli(it.playedAtMillis).atZone(zoneId).hour
                hour >= 22 || hour < 5
            }.sumOf { it.listenedMs }
            val share = ((nightMs.toDouble() / totalListenedMs) * 100).toInt()
            result += ListeningInsight(
                kind = ListeningInsight.Kind.NIGHT_SHARE,
                value = "$share%",
                detail = "of your listening happened at night",
            )
        }

        // New artists: only claimable when earlier timestamped history exists
        // to compare against. A first week of events proves nothing.
        if (priorEvents.isNotEmpty()) {
            val priorArtists = priorEvents.map { artistKey(it.artist) }.toSet()
            val newArtists = weekEvents.map { artistKey(it.artist) }
                .distinct()
                .count { it !in priorArtists }
            if (newArtists > 0) {
                result += ListeningInsight(
                    kind = ListeningInsight.Kind.NEW_ARTISTS,
                    value = newArtists.toString(),
                    detail = if (newArtists == 1) {
                        "new artist entered your rotation"
                    } else {
                        "new artists entered your rotation"
                    },
                )
            }
        }

        // Completion rate from the completed flag on real events.
        if (weekEvents.size >= 10) {
            val completed = weekEvents.count { it.completed }
            val rate = ((completed.toDouble() / weekEvents.size) * 100).toInt()
            result += ListeningInsight(
                kind = ListeningInsight.Kind.COMPLETION_RATE,
                value = "$rate%",
                detail = "of songs played through",
            )
        }

        return result
    }

    private fun allTime(
        weekStart: LocalDate,
        weekEnd: LocalDate,
        aggregates: List<ListeningTrackAggregateInput>,
    ): WeeklyListeningStats {
        val sortedSongs = aggregates.sortedWith(
            compareByDescending<ListeningTrackAggregateInput> { it.playCount }
                .thenByDescending { it.totalPlayTimeMs }
                .thenBy { it.title.lowercase() },
        )
        val topSong = sortedSongs.firstOrNull()?.let {
            ListeningTopSong(
                title = it.title.trim(),
                artist = it.artist.trim(),
                artworkUrl = it.artworkUrl?.takeIf(String::isNotBlank),
                videoId = it.videoId?.takeIf(String::isNotBlank),
                plays = it.playCount,
                minutes = it.totalPlayTimeMs.coerceAtLeast(0L) / 60_000L,
            )
        }
        val byArtist = aggregates.groupBy { artistKey(it.artist) }
        val topArtist = byArtist.values.map { rows ->
            ListeningTopArtist(
                name = rows.first().artist.trim(),
                artworkUrl = rows.sortedByDescending { it.playCount }
                    .firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) },
                plays = rows.sumOf { it.playCount.coerceAtLeast(0) },
                minutes = rows.sumOf { it.totalPlayTimeMs.coerceAtLeast(0L) } / 60_000L,
                songCount = rows.size,
            )
        }.sortedWith(
            compareByDescending<ListeningTopArtist> { it.plays }
                .thenByDescending { it.minutes }
                .thenBy { it.name.lowercase() },
        ).firstOrNull()

        val totalListenedMs = aggregates.sumOf { it.totalPlayTimeMs.coerceAtLeast(0L) }
        return WeeklyListeningStats(
            mode = ListeningStatsMode.ALL_TIME,
            weekStart = weekStart,
            weekEnd = weekEnd,
            totalListenedMs = totalListenedMs,
            totalMinutes = totalListenedMs / 60_000L,
            totalPlays = aggregates.sumOf { it.playCount.coerceAtLeast(0) },
            uniqueSongs = aggregates.size,
            uniqueArtists = byArtist.size,
            topSong = topSong,
            topArtist = topArtist,
            insights = emptyList(),
        )
    }

    private fun trackKey(title: String, artist: String): String =
        "${title.trim().lowercase()}|${artist.trim().lowercase()}"

    private fun artistKey(artist: String): String = artist.trim().lowercase()
}

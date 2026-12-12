package app.tunvio.data.autopicks

import kotlin.math.pow
import kotlin.random.Random

/**
 * Auto Picks segment engine — pure Kotlin, no Android, no player, no TTS.
 *
 * A session is a sequence of segments (4–6 tracks each) rotating through
 * [AutoPicksSegmentType]s. The planner is fed plain candidate pools built
 * by the glue layer (local play stats, liked songs, saved playlists, the
 * cached Home feed's popular shelves, and related/radio tracks fetched
 * asynchronously for discovery) and answers one question: "what plays
 * next, and what kind of segment is it?"
 *
 * Rules baked in here:
 *  - No track repeats within a session until the fresh pool for every
 *    segment type is exhausted; only then are played tracks reshuffled
 *    back in, still avoiding the previous segment and the track that
 *    just played (no immediate repeats).
 *  - Skips teach the session: a track skipped early (or manually skipped
 *    at all) and its artist are down-weighted for every later segment.
 *    The persistent skip count already stored in SongPlayStatsEntity
 *    counts too, softened by how often the track was actually played.
 *  - A small or empty library degrades gracefully: personal types relax
 *    their thresholds, then popular shelves carry the session. The
 *    planner returns null only when there is literally nothing to play.
 */

enum class AutoPicksSegmentType {
    HEAVY_ROTATION,
    LIKED_MIX,
    DISCOVERY,
    THROWBACKS,
    ARTIST_DEEP_DIVE,

    /** Cold-start fallback from the cached Home shelves; only rotates in
     *  while the personal library is still thin. */
    POPULAR,
}

/** One playable candidate plus every signal the planner scores on. The
 *  glue layer builds these from stats/likes/playlists/feed/radio rows and
 *  converts the chosen ones back to PlayableTrack. */
data class AutoPicksCandidate(
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    val videoId: String? = null,
    /** Local imported file path, when the track plays from disk. */
    val playbackUrl: String? = null,
    val album: String? = null,
    val durationMs: Long? = null,
    val playCount: Int = 0,
    val totalPlayTimeMs: Long = 0L,
    val lastPlayedAtMillis: Long = 0L,
    /** Persistent early-skip count (SongPlayStatsEntity.skipCount). */
    val skipCount: Int = 0,
    val liked: Boolean = false,
    val inLibrary: Boolean = false,
    val popular: Boolean = false,
    val discovery: Boolean = false,
) {
    val key: String get() = autoPicksKey(title, artist)
    val artistKey: String get() = normalizeAutoPicksText(artist)
}

/** Mirrors GeneratedTrack.key ("$title|$artist", whitespace-collapsed,
 *  lowercased) without depending on that file's Android types, so this
 *  engine stays unit-testable on the JVM. */
fun autoPicksKey(title: String, artist: String): String =
    "${normalizeAutoPicksText(title)}|${normalizeAutoPicksText(artist)}"

fun normalizeAutoPicksText(raw: String): String =
    raw.trim().replace(WHITESPACE_RUN, " ").lowercase()

private val WHITESPACE_RUN = Regex("\\s+")

/** Candidate pools as the glue layer found them. Overlaps are expected
 *  (a liked track also has stats); the planner merges by key. */
data class AutoPicksPools(
    val stats: List<AutoPicksCandidate> = emptyList(),
    val liked: List<AutoPicksCandidate> = emptyList(),
    val library: List<AutoPicksCandidate> = emptyList(),
    val popular: List<AutoPicksCandidate> = emptyList(),
)

data class PlannedSegment(
    val type: AutoPicksSegmentType,
    val tracks: List<AutoPicksCandidate>,
    /** Set for ARTIST_DEEP_DIVE: the artist the segment is about. */
    val artistName: String? = null,
    /** Set for DISCOVERY when known: the artist whose radio seeded it. */
    val seedArtist: String? = null,
)

class AutoPicksPlanner(
    pools: AutoPicksPools,
    private val random: Random = Random.Default,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val candidates = LinkedHashMap<String, AutoPicksCandidate>()

    /** Keys already planned into this session (queued or played). */
    private val plannedKeys = mutableSetOf<String>()

    /** Keys of the most recently planned segment — never reshuffled
     *  straight back in, even after the pool is exhausted. */
    private var lastSegmentKeys: Set<String> = emptySet()
    private var lastTrackKey: String? = null
    private var lastType: AutoPicksSegmentType? = null
    private val deepDiveArtistsUsed = mutableSetOf<String>()

    /** Session skip learning: weighted counts, early skips count double. */
    private val sessionTrackSkips = mutableMapOf<String, Double>()
    private val sessionArtistSkips = mutableMapOf<String, Double>()

    var segmentCount: Int = 0
        private set

    init {
        pools.stats.forEach { merge(it) }
        pools.liked.forEach { merge(it.copy(liked = true)) }
        pools.library.forEach { merge(it.copy(inLibrary = true)) }
        pools.popular.forEach { merge(it.copy(popular = true)) }
    }

    val totalCandidates: Int get() = candidates.size

    /** Candidates backed by the user's own listening/likes/library. */
    val personalCandidates: Int
        get() = candidates.values.count {
            it.playCount > 0 || it.totalPlayTimeMs > 0L || it.liked || it.inLibrary
        }

    /** Fresh discovery tracks still unplanned — the glue layer refills
     *  the discovery pool when this runs low. */
    fun discoveryRemaining(): Int =
        candidates.values.count { it.discovery && it.key !in plannedKeys }

    /** Top personal tracks with a videoId, best first — radio seeds for
     *  the discovery pool. Heavily skipped tracks never seed. */
    fun discoverySeeds(limit: Int = 5): List<AutoPicksCandidate> =
        candidates.values
            .filter { !it.videoId.isNullOrBlank() && (it.playCount > 0 || it.liked) }
            .filter { skipPenalty(it) > 0.5 }
            .sortedByDescending { it.playCount * 3.0 + it.totalPlayTimeMs / 60_000.0 }
            .take(limit)

    /** Merges asynchronously fetched related/radio tracks into the pool.
     *  A track the user already plays a lot is not "discovery", so it
     *  keeps its personal identity instead of joining that segment. */
    fun addDiscovery(tracks: List<AutoPicksCandidate>) {
        tracks.forEach { track ->
            val existing = candidates[track.key]
            val isKnown = existing != null &&
                (existing.playCount >= 3 || existing.liked)
            merge(track.copy(discovery = !isKnown))
        }
    }

    /**
     * Records a skip observed during the session. [early] is a skip in
     * the opening seconds (the strong signal); a later manual skip still
     * counts, at half weight.
     */
    fun recordSkip(title: String, artist: String, early: Boolean) {
        val weight = if (early) 1.0 else 0.5
        val key = autoPicksKey(title, artist)
        sessionTrackSkips[key] = (sessionTrackSkips[key] ?: 0.0) + weight
        val artistKey = normalizeAutoPicksText(artist)
        sessionArtistSkips[artistKey] = (sessionArtistSkips[artistKey] ?: 0.0) + weight * 0.5
    }

    /**
     * Plans the next segment in the rotation, or null when there is
     * nothing playable at all. [excludeType] backs "Switch it up": the
     * new segment is never the type that was just playing.
     * [queueKeys] are tracks already sitting in the player queue — the
     * queue dedupes appends, so reshuffled repeats must avoid them.
     */
    fun nextSegment(
        excludeType: AutoPicksSegmentType? = null,
        queueKeys: Set<String> = emptySet(),
    ): PlannedSegment? {
        if (candidates.isEmpty()) return null
        val order = rotationOrder().filter { it != excludeType }
        if (order.isEmpty()) return null
        val targetSize = MIN_SEGMENT_SIZE + random.nextInt(MAX_SEGMENT_SIZE - MIN_SEGMENT_SIZE + 1)

        // Pass 1: a full segment of fresh tracks, in rotation order.
        for (type in order) {
            buildSegment(type, targetSize, minSize = MIN_SEGMENT_SIZE - 1, allowReuse = false, queueKeys)
                ?.let { return commit(it) }
        }
        // Pass 2: fresh tracks ran thin everywhere — a short fresh
        // segment still beats repeating anything.
        for (type in order) {
            buildSegment(type, targetSize, minSize = 1, allowReuse = false, queueKeys)
                ?.let { return commit(it) }
        }
        // Pass 3: the fresh pool is exhausted — reshuffle played tracks
        // (never the last segment, never queued duplicates).
        for (type in order) {
            buildSegment(type, targetSize, minSize = 1, allowReuse = true, queueKeys)
                ?.let { return commit(it) }
        }
        return null
    }

    private fun commit(segment: PlannedSegment): PlannedSegment {
        plannedKeys += segment.tracks.map { it.key }
        lastSegmentKeys = segment.tracks.mapTo(mutableSetOf()) { it.key }
        lastTrackKey = segment.tracks.lastOrNull()?.key
        lastType = segment.type
        segmentCount++
        if (segment.type == AutoPicksSegmentType.ARTIST_DEEP_DIVE) {
            segment.artistName?.let { deepDiveArtistsUsed += normalizeAutoPicksText(it) }
        }
        return segment
    }

    /** Rotation starting just after the last segment's type, so types
     *  cycle instead of clustering. POPULAR only joins the rotation
     *  while the personal library is thin (cold start). */
    private fun rotationOrder(): List<AutoPicksSegmentType> {
        val base = mutableListOf(
            AutoPicksSegmentType.HEAVY_ROTATION,
            AutoPicksSegmentType.LIKED_MIX,
            AutoPicksSegmentType.DISCOVERY,
            AutoPicksSegmentType.THROWBACKS,
            AutoPicksSegmentType.ARTIST_DEEP_DIVE,
        )
        if (personalCandidates < POPULAR_ROTATION_THRESHOLD) {
            base.add(2, AutoPicksSegmentType.POPULAR)
        }
        val last = lastType ?: return base
        val start = base.indexOf(last)
        if (start < 0) return base
        return base.drop(start + 1) + base.take(start + 1)
    }

    private fun buildSegment(
        type: AutoPicksSegmentType,
        targetSize: Int,
        minSize: Int,
        allowReuse: Boolean,
        queueKeys: Set<String>,
    ): PlannedSegment? {
        if (type == AutoPicksSegmentType.ARTIST_DEEP_DIVE) {
            return buildDeepDive(targetSize, minSize, allowReuse, queueKeys)
        }
        val pool = poolFor(type)
        if (pool.isEmpty()) return null
        val picked = pickWeighted(pool, targetSize, allowReuse, queueKeys) { scoreFor(type, it) }
        if (picked.size < minSize) return null
        return PlannedSegment(
            type = type,
            tracks = picked,
            seedArtist = if (type == AutoPicksSegmentType.DISCOVERY) discoverySeedArtist else null,
        )
    }

    /** Artist whose radio most recently fed the discovery pool, for the
     *  intro line. Set by the glue layer via [noteDiscoverySeed]. */
    private var discoverySeedArtist: String? = null

    fun noteDiscoverySeed(artist: String?) {
        if (!artist.isNullOrBlank()) discoverySeedArtist = artist
    }

    private fun poolFor(type: AutoPicksSegmentType): List<AutoPicksCandidate> {
        val now = nowMillis()
        val all = candidates.values
        return when (type) {
            AutoPicksSegmentType.HEAVY_ROTATION -> {
                val recent = all.filter {
                    it.lastPlayedAtMillis >= now - RECENT_WINDOW_MS &&
                        (it.playCount > 0 || it.totalPlayTimeMs >= 60_000L)
                }
                // Relax only for a young library: anything played at all
                // counts. With a real history behind them, old tracks
                // belong to Throwbacks, not a fake "heavy rotation".
                recent.ifEmpty {
                    if (personalCandidates < POPULAR_ROTATION_THRESHOLD) {
                        all.filter { it.lastPlayedAtMillis > 0L }
                    } else {
                        emptyList()
                    }
                }
            }
            AutoPicksSegmentType.THROWBACKS -> {
                val old = all.filter {
                    it.lastPlayedAtMillis in 1 until now - THROWBACK_AGE_MS &&
                        (it.playCount >= 2 || it.totalPlayTimeMs >= 8 * 60_000L)
                }
                old.ifEmpty {
                    all.filter {
                        it.lastPlayedAtMillis in 1 until now - THROWBACK_RELAXED_AGE_MS &&
                            (it.playCount > 0 || it.totalPlayTimeMs >= 60_000L)
                    }
                }
            }
            AutoPicksSegmentType.LIKED_MIX -> all.filter { it.liked }
            AutoPicksSegmentType.DISCOVERY -> all.filter { it.discovery && it.playCount < 3 }
            AutoPicksSegmentType.POPULAR -> all.filter { it.popular }
            AutoPicksSegmentType.ARTIST_DEEP_DIVE -> emptyList() // built separately
        }
    }

    private fun scoreFor(type: AutoPicksSegmentType, track: AutoPicksCandidate): Double {
        val listenScore = track.playCount * 2.0 + track.totalPlayTimeMs / 180_000.0
        return when (type) {
            AutoPicksSegmentType.HEAVY_ROTATION -> 0.5 + listenScore
            AutoPicksSegmentType.THROWBACKS -> 0.5 + listenScore
            AutoPicksSegmentType.LIKED_MIX -> 1.0 + track.playCount * 0.3
            // Discovery should feel new: library tracks rank below unknowns.
            AutoPicksSegmentType.DISCOVERY -> if (track.inLibrary) 0.6 else 1.0
            AutoPicksSegmentType.POPULAR -> 1.0
            AutoPicksSegmentType.ARTIST_DEEP_DIVE -> 0.5 + listenScore + if (track.liked) 1.0 else 0.0
        }
    }

    private fun buildDeepDive(
        targetSize: Int,
        minSize: Int,
        allowReuse: Boolean,
        queueKeys: Set<String>,
    ): PlannedSegment? {
        val byArtist = candidates.values
            .filter { it.totalPlayTimeMs > 0L || it.playCount > 0 || it.liked || it.inLibrary }
            .groupBy { it.artistKey }
        if (byArtist.isEmpty()) return null

        fun freshCount(tracks: List<AutoPicksCandidate>) =
            tracks.count { it.key !in plannedKeys }
        fun usableCount(tracks: List<AutoPicksCandidate>) =
            if (allowReuse) tracks.count { it.key !in queueKeys && it.key !in lastSegmentKeys }
            else freshCount(tracks)

        val eligible = byArtist.entries
            .filter { (_, tracks) -> usableCount(tracks) >= maxOf(minSize, 2) }
            .map { (artistKey, tracks) ->
                val score = tracks.sumOf { it.totalPlayTimeMs / 60_000.0 + it.playCount * 2.0 } +
                    tracks.count { it.liked } * 5.0
                val artistPenalty = 0.55.pow(sessionArtistSkips[artistKey] ?: 0.0)
                val repeatPenalty = if (artistKey in deepDiveArtistsUsed) 0.15 else 1.0
                Triple(artistKey, tracks, (0.5 + score) * artistPenalty * repeatPenalty)
            }
            .sortedByDescending { it.third }
            .take(5)
        if (eligible.isEmpty()) return null

        val chosen = weightedPick(eligible) { it.third } ?: return null
        val picked = pickWeighted(chosen.second, targetSize, allowReuse, queueKeys) {
            scoreFor(AutoPicksSegmentType.ARTIST_DEEP_DIVE, it)
        }
        if (picked.size < minSize) return null
        return PlannedSegment(
            type = AutoPicksSegmentType.ARTIST_DEEP_DIVE,
            tracks = picked,
            artistName = picked.firstOrNull()?.artist ?: chosen.second.firstOrNull()?.artist,
        )
    }

    /**
     * Weighted sampling without replacement. Fresh tracks always come
     * first; played tracks only top the segment up when [allowReuse] and
     * the fresh pool cannot fill it — and even then never from the last
     * segment, never the track that just played, never a queued duplicate.
     */
    private fun pickWeighted(
        pool: List<AutoPicksCandidate>,
        targetSize: Int,
        allowReuse: Boolean,
        queueKeys: Set<String>,
        score: (AutoPicksCandidate) -> Double,
    ): List<AutoPicksCandidate> {
        val fresh = pool.filter { it.key !in plannedKeys }
        val picked = sample(fresh, targetSize, score).toMutableList()
        if (picked.size < targetSize && allowReuse) {
            val pickedKeys = picked.mapTo(mutableSetOf()) { it.key }
            val reusable = pool.filter {
                it.key in plannedKeys &&
                    it.key !in pickedKeys &&
                    it.key !in lastSegmentKeys &&
                    it.key != lastTrackKey &&
                    it.key !in queueKeys
            }
            picked += sample(reusable, targetSize - picked.size, score)
        }
        return picked
    }

    private fun sample(
        pool: List<AutoPicksCandidate>,
        count: Int,
        score: (AutoPicksCandidate) -> Double,
    ): List<AutoPicksCandidate> {
        if (pool.isEmpty() || count <= 0) return emptyList()
        val remaining = pool.toMutableList()
        val out = ArrayList<AutoPicksCandidate>(minOf(count, pool.size))
        while (out.size < count && remaining.isNotEmpty()) {
            val pick = weightedPick(remaining) { (0.2 + score(it)) * skipPenalty(it) }
                ?: break
            out += pick
            remaining.remove(pick)
        }
        return out
    }

    private fun <T> weightedPick(items: List<T>, weight: (T) -> Double): T? {
        if (items.isEmpty()) return null
        val weights = items.map { weight(it).coerceAtLeast(0.001) }
        var roll = random.nextDouble() * weights.sum()
        for ((index, w) in weights.withIndex()) {
            roll -= w
            if (roll <= 0.0) return items[index]
        }
        return items.last()
    }

    /**
     * Skip down-weighting, session + persistent. An early skip in this
     * session cuts a track to ~20% weight, its artist to ~55%; the
     * stored skipCount is softened by real plays so a much-loved track
     * with a few skips is not buried.
     */
    private fun skipPenalty(track: AutoPicksCandidate): Double {
        val session = 0.2.pow(sessionTrackSkips[track.key] ?: 0.0) *
            0.55.pow(sessionArtistSkips[track.artistKey] ?: 0.0)
        val persistentRatio = track.skipCount.toDouble() /
            (track.playCount + track.skipCount + 1).toDouble()
        return session * (1.0 - 0.7 * persistentRatio)
    }

    private fun merge(incoming: AutoPicksCandidate) {
        if (incoming.title.isBlank() || incoming.artist.isBlank()) return
        val existing = candidates[incoming.key]
        candidates[incoming.key] = if (existing == null) {
            incoming
        } else {
            existing.copy(
                artworkUrl = existing.artworkUrl ?: incoming.artworkUrl,
                videoId = existing.videoId ?: incoming.videoId,
                playbackUrl = existing.playbackUrl ?: incoming.playbackUrl,
                album = existing.album ?: incoming.album,
                durationMs = existing.durationMs ?: incoming.durationMs,
                playCount = maxOf(existing.playCount, incoming.playCount),
                totalPlayTimeMs = maxOf(existing.totalPlayTimeMs, incoming.totalPlayTimeMs),
                lastPlayedAtMillis = maxOf(existing.lastPlayedAtMillis, incoming.lastPlayedAtMillis),
                skipCount = maxOf(existing.skipCount, incoming.skipCount),
                liked = existing.liked || incoming.liked,
                inLibrary = existing.inLibrary || incoming.inLibrary,
                popular = existing.popular || incoming.popular,
                discovery = existing.discovery || incoming.discovery,
            )
        }
    }

    companion object {
        const val MIN_SEGMENT_SIZE = 4
        const val MAX_SEGMENT_SIZE = 6

        /** Below this many personal candidates, popular shelves rotate in. */
        const val POPULAR_ROTATION_THRESHOLD = 24

        private const val RECENT_WINDOW_MS = 30L * 24 * 60 * 60 * 1000
        private const val THROWBACK_AGE_MS = 21L * 24 * 60 * 60 * 1000
        private const val THROWBACK_RELAXED_AGE_MS = 14L * 24 * 60 * 60 * 1000
    }
}

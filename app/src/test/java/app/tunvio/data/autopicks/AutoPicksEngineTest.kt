package app.tunvio.data.autopicks

import com.google.common.truth.Truth.assertThat
import kotlin.random.Random
import org.junit.Test

class AutoPicksEngineTest {

    private val now = 1_700_000_000_000L
    private val dayMs = 24L * 60 * 60 * 1000

    private fun track(
        title: String,
        artist: String,
        playCount: Int = 0,
        playTimeMin: Long = 0,
        lastPlayedDaysAgo: Long? = null,
        skipCount: Int = 0,
        videoId: String? = null,
    ) = AutoPicksCandidate(
        title = title,
        artist = artist,
        videoId = videoId,
        playCount = playCount,
        totalPlayTimeMs = playTimeMin * 60_000L,
        lastPlayedAtMillis = lastPlayedDaysAgo?.let { now - it * dayMs } ?: 0L,
        skipCount = skipCount,
    )

    /** A rich library where every segment type can fill a segment. */
    private fun richPools(): AutoPicksPools {
        val stats = (1..24).map { i ->
            track("Recent $i", "Recent Artist $i", playCount = 5, playTimeMin = 20, lastPlayedDaysAgo = 2)
        } + (1..12).map { i ->
            track("Old $i", "Old Artist $i", playCount = 9, playTimeMin = 40, lastPlayedDaysAgo = 90)
        }
        val liked = (1..12).map { i -> track("Liked $i", "Liked Artist $i") }
        val library = (1..6).map { i -> track("Dive $i", "Dive Artist") }
        return AutoPicksPools(stats = stats, liked = liked, library = library)
    }

    private fun planner(pools: AutoPicksPools, seed: Int = 42) =
        AutoPicksPlanner(pools, random = Random(seed), nowMillis = { now })

    @Test
    fun rotationCyclesSegmentTypesWithFullSegments() {
        val planner = planner(richPools())
        planner.addDiscovery((1..12).map { track("New $it", "New Artist $it") })

        val segments = (1..5).map { planner.nextSegment()!! }

        assertThat(segments.map { it.type }).containsExactly(
            AutoPicksSegmentType.HEAVY_ROTATION,
            AutoPicksSegmentType.LIKED_MIX,
            AutoPicksSegmentType.DISCOVERY,
            AutoPicksSegmentType.THROWBACKS,
            AutoPicksSegmentType.ARTIST_DEEP_DIVE,
        ).inOrder()
        segments.forEach { segment ->
            assertThat(segment.tracks.size)
                .isIn(AutoPicksPlanner.MIN_SEGMENT_SIZE..AutoPicksPlanner.MAX_SEGMENT_SIZE)
        }
    }

    @Test
    fun deepDiveSegmentIsOneArtistAndNamesIt() {
        val planner = planner(richPools())
        planner.addDiscovery((1..12).map { track("New $it", "New Artist $it") })

        val segments = (1..5).map { planner.nextSegment()!! }
        val deepDive = segments.single { it.type == AutoPicksSegmentType.ARTIST_DEEP_DIVE }

        assertThat(deepDive.artistName).isEqualTo("Dive Artist")
        assertThat(deepDive.tracks.map { it.artist }.distinct()).containsExactly("Dive Artist")
    }

    @Test
    fun noTrackRepeatsUntilPoolExhaustedThenReshufflesWithoutImmediateRepeat() {
        val liked = (1..12).map { track("Liked $it", "Artist $it") }
        val planner = planner(AutoPicksPools(liked = liked))

        val plannedKeys = mutableListOf<String>()
        var lastSegmentKeys: Set<String> = emptySet()
        // Plan until every track has been used once.
        while (plannedKeys.size < 12) {
            val segment = planner.nextSegment()!!
            val keys = segment.tracks.map { it.key }
            assertThat(keys.intersect(plannedKeys.toSet())).isEmpty()
            plannedKeys += keys
            lastSegmentKeys = keys.toSet()
        }
        assertThat(plannedKeys.distinct()).hasSize(12)

        // Pool exhausted: repeats allowed, but never straight from the
        // previous segment.
        val reshuffled = planner.nextSegment()!!
        assertThat(reshuffled.tracks.map { it.key }.intersect(lastSegmentKeys)).isEmpty()
    }

    @Test
    fun discoveryMissingSubstitutesAnotherType() {
        // No discovery pool ever added (fetch failed / offline): the
        // rotation must skip DISCOVERY, never stall or repeat a type.
        val planner = planner(richPools())
        val types = (1..6).map { planner.nextSegment()!!.type }

        assertThat(types).doesNotContain(AutoPicksSegmentType.DISCOVERY)
        types.zipWithNext().forEach { (a, b) -> assertThat(a).isNotEqualTo(b) }
    }

    @Test
    fun switchItUpExcludesCurrentType() {
        val planner = planner(richPools())
        val first = planner.nextSegment()!!
        val switched = planner.nextSegment(excludeType = first.type)!!
        assertThat(switched.type).isNotEqualTo(first.type)
    }

    @Test
    fun emptyLibraryPlansNothing() {
        val planner = planner(AutoPicksPools())
        assertThat(planner.totalCandidates).isEqualTo(0)
        assertThat(planner.nextSegment()).isNull()
    }

    @Test
    fun popularOnlyColdStartStillPlays() {
        val popular = (1..20).map { track("Hit $it", "Star $it", videoId = "vid$it") }
        val planner = planner(AutoPicksPools(popular = popular))

        val segment = planner.nextSegment()!!
        assertThat(segment.type).isEqualTo(AutoPicksSegmentType.POPULAR)
        assertThat(segment.tracks.size).isAtLeast(AutoPicksPlanner.MIN_SEGMENT_SIZE)
    }

    @Test
    fun tinyLikedLibraryStillPlays() {
        val liked = (1..3).map { track("Liked $it", "Artist $it") }
        val planner = planner(AutoPicksPools(liked = liked))

        val segment = planner.nextSegment()!!
        assertThat(segment.tracks).hasSize(3)
    }

    @Test
    fun throwbacksComeFromOldHighPlayTracks() {
        // Only old, much-played tracks, each a different artist: heavy
        // rotation has nothing recent (and the library is big enough not
        // to relax), so Throwbacks leads.
        val stats = (1..30).map { i ->
            track("Old $i", "Old Artist $i", playCount = 12, playTimeMin = 50, lastPlayedDaysAgo = 120)
        }
        val planner = planner(AutoPicksPools(stats = stats))

        val segment = planner.nextSegment()!!
        assertThat(segment.type).isEqualTo(AutoPicksSegmentType.THROWBACKS)
        assertThat(segment.tracks.all { it.lastPlayedAtMillis < now - 21 * dayMs }).isTrue()
    }

    @Test
    fun earlySkipsDownWeightTrackInLaterSegments() {
        val liked = (1..8).map { track("Liked $it", "Artist $it") }
        var baselineHits = 0
        var skippedHits = 0
        repeat(200) { trial ->
            val baseline = planner(AutoPicksPools(liked = liked), seed = trial)
            if (baseline.nextSegment()!!.tracks.any { it.title == "Liked 1" }) baselineHits++

            val skipped = planner(AutoPicksPools(liked = liked), seed = trial)
            skipped.recordSkip("Liked 1", "Artist 1", early = true)
            skipped.recordSkip("Liked 1", "Artist 1", early = true)
            if (skipped.nextSegment()!!.tracks.any { it.title == "Liked 1" }) skippedHits++
        }
        assertThat(baselineHits).isGreaterThan(80)
        assertThat(skippedHits).isLessThan(baselineHits / 3)
    }

    @Test
    fun earlySkipAlsoDownWeightsTheArtist() {
        val liked = (1..4).map { track("A Song $it", "Artist A") } +
            (1..4).map { track("B Song $it", "Artist B") }
        var aPicks = 0
        var bPicks = 0
        repeat(300) { trial ->
            val planner = planner(AutoPicksPools(liked = liked), seed = trial)
            planner.recordSkip("A Song 1", "Artist A", early = true)
            val segment = planner.nextSegment()!!
            aPicks += segment.tracks.count { it.artist == "Artist A" }
            bPicks += segment.tracks.count { it.artist == "Artist B" }
        }
        assertThat(aPicks).isLessThan(bPicks)
    }

    @Test
    fun persistentSkipCountDownWeightsTrack() {
        val liked = listOf(track("Skipped A Lot", "Artist 0", skipCount = 20)) +
            (1..7).map { track("Liked $it", "Artist $it") }
        var hits = 0
        repeat(200) { trial ->
            val planner = planner(AutoPicksPools(liked = liked), seed = trial)
            if (planner.nextSegment()!!.tracks.any { it.title == "Skipped A Lot" }) hits++
        }
        // Baseline inclusion for one of eight in a 4-6 track segment is
        // well over half (~125/200); a 20-skip history must bury it far
        // below that.
        assertThat(hits).isLessThan(85)
    }

    @Test
    fun discoverySeedsPreferTopPlayedAndSkipTheSkipped() {
        val stats = listOf(
            track("Top", "Star", playCount = 30, playTimeMin = 120, lastPlayedDaysAgo = 1, videoId = "top"),
            track("Skipped", "Star", playCount = 1, playTimeMin = 2, lastPlayedDaysAgo = 1, skipCount = 15, videoId = "skip"),
            track("No Video", "Star", playCount = 50, playTimeMin = 200, lastPlayedDaysAgo = 1),
        )
        val planner = planner(AutoPicksPools(stats = stats))

        val seeds = planner.discoverySeeds()
        assertThat(seeds.map { it.title }).containsExactly("Top")
    }

    @Test
    fun knownTracksDoNotBecomeDiscovery() {
        val stats = listOf(
            track("Known", "Star", playCount = 10, playTimeMin = 40, lastPlayedDaysAgo = 3),
        ) + (1..12).map { i ->
            track("Recent $i", "Recent Artist $i", playCount = 5, playTimeMin = 20, lastPlayedDaysAgo = 2)
        }
        val planner = planner(AutoPicksPools(stats = stats))
        planner.addDiscovery(
            listOf(track("Known", "Star")) + (1..8).map { track("Fresh $it", "Fresh Artist $it") },
        )

        assertThat(planner.discoveryRemaining()).isEqualTo(8)
    }
}

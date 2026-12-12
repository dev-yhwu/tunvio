package app.tunvio.data.autopicks

import android.content.Context
import androidx.media3.common.Player
import app.tunvio.R
import app.tunvio.data.feed.FeedRepository
import app.tunvio.data.generate.GeneratedTrack
import app.tunvio.data.generate.LocalAudioFormats
import app.tunvio.data.generate.isLocalFile
import app.tunvio.data.generate.youtubeVideoIdOrNull
import app.tunvio.data.local.SettingsPreferences
import app.tunvio.data.music.HomeShelfItem
import app.tunvio.data.music.StreamApi
import app.tunvio.data.music.YouTubeMusicTrack
import app.tunvio.data.playlist.LikedSongsManager
import app.tunvio.data.playlist.PlaylistRepository
import app.tunvio.data.repository.SongPlayStatsRepository
import app.tunvio.playback.MusicPlayer
import app.tunvio.playback.MusicPlayerState
import app.tunvio.playback.PlayableTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AutoPicksPhase { IDLE, STARTING, ACTIVE, EMPTY }

data class AutoPicksState(
    val phase: AutoPicksPhase = AutoPicksPhase.IDLE,
    val segmentType: AutoPicksSegmentType? = null,
    /** Deep-dive artist, when the current segment has one. */
    val segmentArtist: String? = null,
    /** The exact DJ line for the current segment (spoken + shown). */
    val introLine: String = "",
    /** 1-based segment number within the session. */
    val segmentIndex: Int = 0,
    val segmentTracks: List<PlayableTrack> = emptyList(),
    val nextSegmentType: AutoPicksSegmentType? = null,
    val voiceEnabled: Boolean = true,
    val voiceSpeaking: Boolean = false,
)

/**
 * Owns a live Auto Picks session: builds candidate pools from local
 * stats / likes / playlists / the cached Home feed, asks
 * [AutoPicksPlanner] for segments, queues them through the existing
 * [MusicPlayer] (so notification, lock screen, Glass player and dynamic
 * colours all keep working untouched), speaks each segment's intro via
 * [DjVoice] with the music ducked, and learns from skips.
 *
 * Lifecycle rules:
 *  - Starting replaces the queue; the following segment is appended
 *    immediately and each segment transition appends the next one, so
 *    playback never waits on planning or the network.
 *  - Leaving the Auto Picks screen does nothing to the session — the
 *    radio keeps playing (and talking) in the background. Only an
 *    explicit end, the user taking over playback (playing something
 *    else, clearing the queue, enabling shuffle/repeat), or the queue
 *    running dry ends the session, and ending never stops the music.
 *  - Segment transitions and skips are detected from the player's
 *    state flow, never by polling.
 */
@Singleton
class AutoPicksSessionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val player: MusicPlayer,
    private val songPlayStatsRepository: SongPlayStatsRepository,
    private val likedSongsManager: LikedSongsManager,
    private val playlistRepository: PlaylistRepository,
    private val feedRepository: FeedRepository,
    private val streamApi: StreamApi,
    private val settingsPreferences: SettingsPreferences,
    private val djVoice: DjVoice,
    private val applicationScope: CoroutineScope,
) {
    private val _state = MutableStateFlow(AutoPicksState())
    val state: StateFlow<AutoPicksState> = _state.asStateFlow()

    /** Guards planner + segment bookkeeping; planner work is pure and
     *  fast, so a plain lock beats coroutine confinement here. */
    private val lock = Any()
    private var planner: AutoPicksPlanner? = null
    private var currentSegment: SegmentRecord? = null
    private var nextSegment: SegmentRecord? = null
    private var popularSeeds: List<AutoPicksCandidate> = emptyList()

    @Volatile private var sessionActive = false
    @Volatile private var generation = 0

    /** True once the player state first shows our queue adopted; before
     *  that, stale state from the previous queue is ignored. */
    @Volatile private var queueAdopted = false
    @Volatile private var adoptedAtMillis = 0L
    @Volatile private var nextSegmentSeenInQueue = false

    private var observerJob: Job? = null
    private var voiceJob: Job? = null
    private var discoveryJob: Job? = null
    private var discoverySeedIndex = 0
    private var discoveryFailures = 0

    // Outgoing-track observation for skip learning.
    private var lastTrackKey: String? = null
    private var lastTrackTitle: String = ""
    private var lastTrackArtist: String = ""
    private var lastPositionMs: Long = 0L
    private var lastDurationMs: Long = 0L
    private var suppressSkipForKey: String? = null

    private data class SegmentRecord(
        val planned: PlannedSegment,
        val tracks: List<PlayableTrack>,
        val introLine: String,
        val index: Int,
    ) {
        val keys: Set<String> = tracks.mapTo(mutableSetOf()) { autoPicksKey(it.title, it.artist) }
        val firstKey: String? = tracks.firstOrNull()?.let { autoPicksKey(it.title, it.artist) }
    }

    init {
        applicationScope.launch {
            settingsPreferences.autoPicksVoiceEnabled.collect { enabled ->
                _state.update { it.copy(voiceEnabled = enabled) }
            }
        }
    }

    /** Warms the TTS engine while the user is looking at the screen, so
     *  the first intro is spoken instead of text-only. */
    fun prepareVoice() {
        if (_state.value.voiceEnabled) djVoice.ensureInit()
    }

    fun setVoiceEnabled(enabled: Boolean) {
        _state.update { it.copy(voiceEnabled = enabled) }
        applicationScope.launch { settingsPreferences.setAutoPicksVoiceEnabled(enabled) }
        if (enabled) {
            djVoice.ensureInit()
        } else {
            cancelVoice()
        }
    }

    fun start() {
        val phase = _state.value.phase
        if (phase == AutoPicksPhase.ACTIVE || phase == AutoPicksPhase.STARTING) return
        val gen = ++generation
        _state.update { it.copy(phase = AutoPicksPhase.STARTING, introLine = "") }
        prepareVoice()
        applicationScope.launch(Dispatchers.IO) {
            try {
                val pools = loadPools()
                if (gen != generation) return@launch
                val newPlanner = AutoPicksPlanner(pools)
                if (newPlanner.totalCandidates == 0) {
                    _state.update { it.copy(phase = AutoPicksPhase.EMPTY) }
                    return@launch
                }
                val first = synchronized(lock) {
                    planner = newPlanner
                    currentSegment = null
                    nextSegment = null
                    discoverySeedIndex = 0
                    discoveryFailures = 0
                    newPlanner.nextSegment()
                }
                if (first == null) {
                    _state.update { it.copy(phase = AutoPicksPhase.EMPTY) }
                    return@launch
                }
                val firstRecord = recordOf(first, index = 1)
                val secondRecord = synchronized(lock) {
                    newPlanner.nextSegment(queueKeys = firstRecord.keys)
                }?.let { recordOf(it, index = 2) }

                synchronized(lock) {
                    currentSegment = firstRecord
                    nextSegment = secondRecord
                }
                sessionActive = true
                queueAdopted = false
                nextSegmentSeenInQueue = false
                lastTrackKey = null
                suppressSkipForKey = null

                // The radio owns the queue order: shuffle/repeat would
                // scramble segment boundaries and intros.
                player.setShuffleEnabled(false)
                player.setRepeatMode(Player.REPEAT_MODE_OFF)
                player.playQueue(
                    tracks = firstRecord.tracks + (secondRecord?.tracks ?: emptyList()),
                    startIndex = 0,
                    sourceLabel = SOURCE_LABEL,
                )
                _state.update {
                    it.copy(
                        phase = AutoPicksPhase.ACTIVE,
                        segmentType = first.type,
                        segmentArtist = first.artistName,
                        introLine = firstRecord.introLine,
                        segmentIndex = 1,
                        segmentTracks = firstRecord.tracks,
                        nextSegmentType = secondRecord?.planned?.type,
                    )
                }
                startObserver(gen)
                speakIntro(firstRecord)
                fetchDiscoveryIfNeeded(gen)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                android.util.Log.w(TAG, "Auto Picks start failed", error)
                if (gen == generation) {
                    sessionActive = false
                    _state.update { it.copy(phase = AutoPicksPhase.IDLE) }
                }
            }
        }
    }

    /** Ends the session without touching playback: the queued music
     *  plays out, no more segments or intros are added. */
    fun endSession() {
        if (!sessionActive && _state.value.phase == AutoPicksPhase.IDLE) return
        generation++
        sessionActive = false
        observerJob?.cancel()
        observerJob = null
        discoveryJob?.cancel()
        discoveryJob = null
        cancelVoice()
        djVoice.release()
        synchronized(lock) {
            planner = null
            currentSegment = null
            nextSegment = null
        }
        _state.update {
            it.copy(
                phase = AutoPicksPhase.IDLE,
                segmentType = null,
                segmentArtist = null,
                introLine = "",
                segmentIndex = 0,
                segmentTracks = emptyList(),
                nextSegmentType = null,
                voiceSpeaking = false,
            )
        }
    }

    /**
     * "Switch it up": abandons the rest of the current segment (and the
     * queued next one) and jumps straight into a different segment type
     * with its intro. The outgoing track is not counted as a skip —
     * switching segments is a mood change, not a verdict on the song.
     */
    fun switchItUp() {
        if (!sessionActive) return
        val gen = generation
        applicationScope.launch(Dispatchers.IO) {
            val current = synchronized(lock) { currentSegment } ?: return@launch
            val activePlanner = synchronized(lock) { planner } ?: return@launch
            val queueKeys = player.state.value.queue
                .mapTo(mutableSetOf()) { autoPicksKey(it.title, it.artist) }
            val upcomingKeys = synchronized(lock) { nextSegment?.keys ?: emptySet() }
            val planned = synchronized(lock) {
                activePlanner.nextSegment(
                    excludeType = current.planned.type,
                    queueKeys = queueKeys - upcomingKeys,
                )
            } ?: return@launch
            if (gen != generation || !sessionActive) return@launch

            val record = recordOf(planned, index = current.index + 1)
            val following = synchronized(lock) {
                activePlanner.nextSegment(queueKeys = (queueKeys - upcomingKeys) + record.keys)
            }?.let { recordOf(it, index = record.index + 1) }

            suppressSkipForKey = lastTrackKey
            synchronized(lock) {
                currentSegment = record
                nextSegment = following
            }
            nextSegmentSeenInQueue = false
            // All three land on the player's main-thread queue in order:
            // drop the old upcoming, append the new segments, advance.
            player.clearUpcoming()
            player.appendTracksToQueue(record.tracks + (following?.tracks ?: emptyList()))
            player.next()
            _state.update {
                it.copy(
                    segmentType = planned.type,
                    segmentArtist = planned.artistName,
                    introLine = record.introLine,
                    segmentIndex = record.index,
                    segmentTracks = record.tracks,
                    nextSegmentType = following?.planned?.type,
                )
            }
            speakIntro(record)
            fetchDiscoveryIfNeeded(gen)
        }
    }

    // ── Player observation ─────────────────────────────────────────────

    private fun startObserver(gen: Int) {
        observerJob?.cancel()
        observerJob = applicationScope.launch {
            player.state.collect { playerState ->
                if (gen != generation || !sessionActive) return@collect
                runCatching { onPlayerState(playerState, gen) }
                    .onFailure { android.util.Log.w(TAG, "Auto Picks observer failed", it) }
            }
        }
    }

    private fun onPlayerState(playerState: MusicPlayerState, gen: Int) {
        val current = playerState.current
        val currentKey = current?.let { autoPicksKey(it.title, it.artist) }

        if (!queueAdopted) {
            val ours = synchronized(lock) {
                (currentSegment?.keys ?: emptySet()) + (nextSegment?.keys ?: emptySet())
            }
            if (playerState.sourceLabel == SOURCE_LABEL && currentKey != null && currentKey in ours) {
                queueAdopted = true
                adoptedAtMillis = System.currentTimeMillis()
                lastTrackKey = currentKey
                lastTrackTitle = current.title
                lastTrackArtist = current.artist
                lastPositionMs = playerState.positionMs
                lastDurationMs = playerState.durationMs
            }
            return
        }

        // The user took over: something else is playing, the queue was
        // stopped/cleared, shuffle/repeat would scramble segments, or
        // the player's own endless radio refilled a drained queue.
        // End cleanly and let the music be.
        val graceOver = System.currentTimeMillis() - adoptedAtMillis > ADOPTION_GRACE_MS
        if (playerState.sourceLabel != SOURCE_LABEL ||
            current == null ||
            playerState.isEndlessQueue ||
            (graceOver && (playerState.shuffleEnabled ||
                playerState.repeatMode != Player.REPEAT_MODE_OFF))
        ) {
            endSession()
            return
        }
        if (current == null || currentKey == null) {
            endSession()
            return
        }

        // User cleared the upcoming queue (our next segment vanished
        // after having been seen in the queue): session ends, current
        // segment plays out.
        val queueKeys = playerState.queue.mapTo(mutableSetOf()) { autoPicksKey(it.title, it.artist) }
        val upcoming = synchronized(lock) { nextSegment }
        if (upcoming != null) {
            if (upcoming.keys.any { it in queueKeys }) {
                nextSegmentSeenInQueue = true
            } else if (nextSegmentSeenInQueue) {
                endSession()
                return
            }
        }

        if (currentKey == lastTrackKey) {
            lastPositionMs = playerState.positionMs
            if (playerState.durationMs > 0L) lastDurationMs = playerState.durationMs
            return
        }

        // Track transition.
        recordOutgoingSkip()
        lastTrackKey = currentKey
        lastTrackTitle = current.title
        lastTrackArtist = current.artist
        lastPositionMs = playerState.positionMs
        lastDurationMs = playerState.durationMs
        if (currentKey == null) return

        val (currentSeg, nextSeg) = synchronized(lock) { currentSegment to nextSegment }
        when {
            currentSeg != null && currentKey in currentSeg.keys -> {
                // Still inside the segment; an intro still talking over
                // the second track has outstayed its welcome.
                cancelVoice()
            }
            nextSeg != null && currentKey in nextSeg.keys -> {
                advanceToNextSegment(nextSeg, gen)
            }
            else -> {
                // Jumped to a track outside the planned segments (an old
                // queue entry, a manual pick): the user is driving now.
                endSession()
            }
        }
    }

    private fun recordOutgoingSkip() {
        val outgoingKey = lastTrackKey ?: return
        if (outgoingKey == suppressSkipForKey) {
            suppressSkipForKey = null
            return
        }
        val inCurrentSegment = synchronized(lock) {
            currentSegment?.keys?.contains(outgoingKey) == true
        }
        if (!inCurrentSegment || lastPositionMs <= 0L) return
        val early = lastPositionMs < EARLY_SKIP_MS
        val manual = lastDurationMs > 0L && lastPositionMs < lastDurationMs - NATURAL_END_SLACK_MS
        if (early || manual) {
            synchronized(lock) {
                planner?.recordSkip(lastTrackTitle, lastTrackArtist, early = early)
            }
        }
    }

    private fun advanceToNextSegment(nextSeg: SegmentRecord, gen: Int) {
        synchronized(lock) {
            currentSegment = nextSeg
            nextSegment = null
        }
        nextSegmentSeenInQueue = false
        _state.update {
            it.copy(
                segmentType = nextSeg.planned.type,
                segmentArtist = nextSeg.planned.artistName,
                introLine = nextSeg.introLine,
                segmentIndex = nextSeg.index,
                segmentTracks = nextSeg.tracks,
                nextSegmentType = null,
            )
        }
        speakIntro(nextSeg)
        // Plan and append the following segment now, while this one
        // plays — the queue never runs dry waiting on the planner.
        applicationScope.launch(Dispatchers.IO) {
            if (gen != generation || !sessionActive) return@launch
            val activePlanner = synchronized(lock) { planner } ?: return@launch
            var following: SegmentRecord? = null
            // A planned track the user already queued by hand would be
            // deduped out of the append; filter and re-plan if that
            // gutted the segment.
            repeat(3) {
                if (following != null) return@repeat
                val queueKeys = player.state.value.queue
                    .mapTo(mutableSetOf()) { autoPicksKey(it.title, it.artist) }
                val planned = synchronized(lock) {
                    activePlanner.nextSegment(queueKeys = queueKeys)
                } ?: return@repeat
                val freshTracks = planned.tracks.filter { it.key !in queueKeys }
                if (freshTracks.size >= 2 || planned.tracks.size < 2) {
                    following = recordOf(
                        planned.copy(tracks = freshTracks.ifEmpty { planned.tracks }),
                        index = nextSeg.index + 1,
                    )
                }
            }
            val record = following ?: return@launch
            if (gen != generation || !sessionActive) return@launch
            synchronized(lock) { nextSegment = record }
            player.appendTracksToQueue(record.tracks)
            _state.update { it.copy(nextSegmentType = record.planned.type) }
            fetchDiscoveryIfNeeded(gen)
        }
    }

    // ── Voice ──────────────────────────────────────────────────────────

    private fun speakIntro(record: SegmentRecord) {
        if (!_state.value.voiceEnabled || record.introLine.isBlank()) return
        voiceJob?.cancel()
        voiceJob = applicationScope.launch {
            _state.update { it.copy(voiceSpeaking = true) }
            // Duck, never pause: pausing would fight a user pause and
            // cancel the player's pending stream resolution. Volume
            // restore is harmless even if the user paused mid-intro.
            val ducked = player.state.value.isPlaying
            if (ducked) player.setOutputVolume(DUCK_VOLUME)
            try {
                djVoice.speak(record.introLine)
            } finally {
                if (ducked) player.setOutputVolume(1f)
                _state.update { it.copy(voiceSpeaking = false) }
            }
        }
    }

    private fun cancelVoice() {
        if (voiceJob?.isActive == true) {
            voiceJob?.cancel()
            djVoice.stop()
            player.setOutputVolume(1f)
            _state.update { it.copy(voiceSpeaking = false) }
        }
    }

    private fun introLineFor(planned: PlannedSegment, segmentIndex: Int): String {
        val templates = runCatching {
            val arrayRes = when (planned.type) {
                AutoPicksSegmentType.HEAVY_ROTATION -> R.array.auto_picks_intro_heavy
                AutoPicksSegmentType.THROWBACKS -> R.array.auto_picks_intro_throwbacks
                AutoPicksSegmentType.ARTIST_DEEP_DIVE -> R.array.auto_picks_intro_deep_dive
                AutoPicksSegmentType.LIKED_MIX -> R.array.auto_picks_intro_liked
                AutoPicksSegmentType.DISCOVERY ->
                    if (planned.seedArtist.isNullOrBlank()) R.array.auto_picks_intro_discovery
                    else R.array.auto_picks_intro_discovery_named
                AutoPicksSegmentType.POPULAR -> R.array.auto_picks_intro_popular
            }
            context.resources.getStringArray(arrayRes).toList()
        }.getOrDefault(emptyList())
        val artist = planned.artistName ?: planned.seedArtist
        return AutoPicksIntro.line(templates, variant = segmentIndex, artistName = artist)
    }

    private fun recordOf(planned: PlannedSegment, index: Int): SegmentRecord =
        SegmentRecord(
            planned = planned,
            tracks = planned.tracks.map { it.toPlayableTrack() },
            introLine = introLineFor(planned, index),
            index = index,
        )

    // ── Pools & discovery ──────────────────────────────────────────────

    private suspend fun loadPools(): AutoPicksPools = withContext(Dispatchers.IO) {
        val stats = runCatching { songPlayStatsRepository.allStats() }
            .getOrDefault(emptyList())
            .map { entity ->
                AutoPicksCandidate(
                    title = entity.title,
                    artist = entity.artist,
                    artworkUrl = entity.artworkUrl,
                    videoId = entity.videoId,
                    playCount = entity.playCount,
                    totalPlayTimeMs = entity.totalPlayTimeMs,
                    lastPlayedAtMillis = entity.lastPlayedAtMillis,
                    skipCount = entity.skipCount,
                )
            }
        val liked = runCatching { likedSongsManager.likedTracks() }
            .getOrDefault(emptyList())
            .map { it.toCandidate() }
        val library = runCatching { playlistRepository.getAll() }
            .getOrDefault(emptyList())
            .flatMap { it.tracks }
            .map { it.toCandidate() }

        // Popular shelves come from the already-cached Home feed — zero
        // network. A cold start with no cache yet simply has no popular
        // pool and leans on whatever personal data exists.
        val feed = runCatching { feedRepository.getCachedFeed() }.getOrNull()
        val popularTracks = if (feed == null) {
            emptyList()
        } else {
            (feed.charts + feed.quickPicks + feed.freshFinds +
                feed.nativeShelves.flatMap { shelf ->
                    shelf.items.filterIsInstance<HomeShelfItem.Track>().map { it.track }
                })
                .distinctBy { it.videoId }
                .map { it.toCandidate() }
        }
        popularSeeds = popularTracks.filter { !it.videoId.isNullOrBlank() }
        val feedLiked = feed?.ytLikedSongs?.map { it.toCandidate() }.orEmpty()
        val feedLibrary = (feed?.ytRecentSongs?.map { it.toCandidate() }.orEmpty() +
            feed?.heavyRotation?.map { it.toCandidate() }.orEmpty())

        AutoPicksPools(
            stats = stats,
            liked = liked + feedLiked,
            library = library + feedLibrary,
            popular = popularTracks,
        )
    }

    /**
     * Refills the discovery pool from related/radio tracks seeded by a
     * top personal track (or a popular one on cold start), using the
     * same anonymous StreamApi radio the player's endless queue uses.
     * Fully async and failure-proof: if the fetch fails, the rotation
     * simply substitutes another segment type.
     */
    private fun fetchDiscoveryIfNeeded(gen: Int) {
        if (discoveryJob?.isActive == true || discoveryFailures >= MAX_DISCOVERY_FAILURES) return
        val activePlanner = synchronized(lock) { planner } ?: return
        if (synchronized(lock) { activePlanner.discoveryRemaining() } >= DISCOVERY_LOW_WATER) return
        val seeds = synchronized(lock) { activePlanner.discoverySeeds() }
            .ifEmpty { popularSeeds.take(5) }
        if (seeds.isEmpty()) return
        val seed = seeds[discoverySeedIndex % seeds.size]
        discoverySeedIndex++
        val seedVideoId = seed.videoId?.takeIf { it.isNotBlank() } ?: return
        discoveryJob = applicationScope.launch(Dispatchers.IO) {
            try {
                val related = streamApi.fetchRelatedSongs(seedVideoId, limit = 30)
                if (gen != generation || !sessionActive) return@launch
                if (related.isEmpty()) {
                    discoveryFailures++
                    return@launch
                }
                discoveryFailures = 0
                synchronized(lock) {
                    activePlanner.addDiscovery(related.map { it.toCandidate() })
                    activePlanner.noteDiscoverySeed(seed.artist)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                android.util.Log.d(TAG, "Discovery fetch failed; rotating without it", error)
                discoveryFailures++
            }
        }
    }

    // ── Conversions ────────────────────────────────────────────────────

    private fun GeneratedTrack.toCandidate(): AutoPicksCandidate = AutoPicksCandidate(
        title = name,
        artist = artist,
        artworkUrl = artworkUrl,
        videoId = youtubeVideoIdOrNull(),
        playbackUrl = url.takeIf { isLocalFile() },
        album = album,
    )

    private fun YouTubeMusicTrack.toCandidate(): AutoPicksCandidate = AutoPicksCandidate(
        title = title,
        artist = artist,
        artworkUrl = artworkUrl,
        videoId = videoId.takeIf { it.isNotBlank() },
        album = album,
        durationMs = durationSeconds?.takeIf { it > 0 }?.times(1_000L),
    )

    /** Mirrors GeneratedTrack.toPlayableTrack() in MusicPlayer.kt. */
    private fun AutoPicksCandidate.toPlayableTrack(): PlayableTrack {
        val localPath = playbackUrl?.takeIf { it.startsWith("/") }
        return PlayableTrack(
            title = title,
            artist = artist,
            album = album,
            artworkUrl = artworkUrl ?: videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" },
            videoId = if (localPath != null) null else videoId,
            playbackUrl = localPath,
            playbackMimeType = localPath?.let { LocalAudioFormats.mimeFor(it) },
            durationMs = durationMs,
        )
    }

    companion object {
        private const val TAG = "AutoPicks"
        const val SOURCE_LABEL = "Auto Picks"
        private const val DUCK_VOLUME = 0.15f
        private const val EARLY_SKIP_MS = 30_000L
        private const val NATURAL_END_SLACK_MS = 3_000L
        private const val ADOPTION_GRACE_MS = 3_000L
        private const val DISCOVERY_LOW_WATER = 6
        private const val MAX_DISCOVERY_FAILURES = 3
    }
}

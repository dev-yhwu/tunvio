package app.tunvio.data.backend

import app.tunvio.data.generate.GeneratedTrack
import app.tunvio.data.generate.youtubeVideoIdOrNull
import app.tunvio.data.local.db.SongPlayStatsEntity
import app.tunvio.data.playlist.LIKED_SONGS_MODE
import app.tunvio.data.playlist.LOCAL_SONGS_MODE
import app.tunvio.data.playlist.PlaylistRepository
import app.tunvio.data.playlist.SavedPlaylist
import app.tunvio.data.playlist.isYouTubeOnly
import app.tunvio.data.repository.SongPlayStatsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the backend's copy of the user's library in step with the
 * local one — in BOTH directions since v1.17.0:
 *
 * - Push: the liked set goes to /api/sync/likes, the user's own
 *   playlists to /api/sync/playlists, both full-replace (the complete
 *   current set on every sync, so deletions propagate).
 * - Pull: GET /api/library fetches the server's copy and merges it
 *   into the local library (see [LibraryMerge] for the rules — the
 *   server can only ADD, never delete a local item). This is what
 *   makes a sign-in on a new phone, or a reinstall, bring the user's
 *   old likes and playlists back.
 * - History pull (v1.19.0): GET /api/history fetches the server's
 *   per-track listening totals and merges them into the local
 *   play-stats store (see [HistoryMerge]), so Most Played / Jump
 *   back in / Top artists survive a reinstall too. It has its OWN
 *   hydration marker: the two pulls succeed or fail independently,
 *   a failed history pull leaves local stats untouched, and neither
 *   pull can block sign-in — everything here is fire-and-forget
 *   behind the same triggers as the library restore.
 *
 * WIPE PROTECTION (the reason the pull had to land together with the
 * gate): a full-replace push from an install that has not pulled yet
 * would replace the server's library with this device's — possibly
 * empty — one. So no push runs until a successful pull has completed
 * for the CURRENT effective user id ([HydrationGate]); the marker is
 * persisted in [BackendPreferences]. While the gate is closed the
 * sync simply waits: the pull is retried on every trigger, and once
 * it lands the merged state is pushed so both sides converge.
 *
 * Triggers: the playlist repository's flow (any like/unlike or
 * playlist change), debounced; any effective-identity change
 * (registration completing, account sign-in/sign-up, sign-out); and
 * once at start when a session already exists. Identical payloads
 * are not re-sent, and the payload guards are keyed by user id —
 * they reset whenever the identity changes. Everything is
 * fire-and-forget: unregistered users and ANY failure (offline, or a
 * 404/503 while an endpoint is still deploying) are silent no-ops,
 * and nothing here can block UI or playback.
 */
@Singleton
class LibrarySyncManager @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val client: TunvioBackendClient,
    private val preferences: BackendPreferences,
    private val applicationScope: CoroutineScope,
    private val songPlayStatsRepository: SongPlayStatsRepository,
) {
    @Volatile private var started = false
    @Volatile private var latest: List<SavedPlaylist> = emptyList()
    @Volatile private var lastLikesJson: String? = null
    @Volatile private var lastPlaylistsJson: String? = null
    /** The user id [lastLikesJson]/[lastPlaylistsJson] were recorded under. */
    @Volatile private var guardUserId: String? = null
    private val restoreMutex = Mutex()

    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        applicationScope.launch {
            playlistRepository.playlists
                .debounce(DEBOUNCE_MS)
                .collect { playlists ->
                    latest = playlists
                    syncNow()
                }
        }
        // Any identity change re-arms the restore for the new identity:
        // guest registration completing mid-session, an account
        // sign-in/sign-up (the account session replaces the guest as
        // the effective identity), or a sign-out falling back to guest.
        applicationScope.launch {
            var lastUserId: String? = null
            preferences.account.collect { account ->
                val userId = account.effectiveUserId
                if (userId != lastUserId) {
                    lastUserId = userId
                    if (userId != null) restoreIfNeeded()
                }
            }
        }
        // A session that already exists when the process starts (the
        // common case: returning user) restores here if it hasn't yet.
        applicationScope.launch { restoreIfNeeded() }
    }

    /**
     * Pulls the server's library and merges it into the local one,
     * unless a successful pull already happened for the current
     * effective user id. On success the merged state is pushed once so
     * the server converges to it. Returns true when this install is
     * hydrated for the current identity afterwards; false on any
     * failure (offline, endpoint not live yet, no session) — callers
     * treat false as "not yet", never as an error worth surfacing.
     * Never throws.
     */
    suspend fun restoreIfNeeded(): Boolean = restoreMutex.withLock {
        runCatching {
            val userId = preferences.current().effectiveUserId ?: return@withLock false
            resetGuardsIfIdentityChanged(userId)
            if (HydrationGate.isHydrated(preferences.libraryHydratedForUserId(), userId)) {
                // Library already restored for this identity (e.g. an
                // install hydrated under v1.17.0): the history restore
                // has its own marker and still gets its chance.
                restoreHistoryIfNeeded(userId)
                return@withLock true
            }
            val server = client.fetchLibrary() ?: return@withLock false
            applyServerLibrary(server)
            // The marker is set only AFTER the merge is in Room: any
            // push that passes the gate from here on reads the merged
            // state, never the pre-restore snapshot.
            preferences.setLibraryHydratedForUserId(userId)
            latest = runCatching { playlistRepository.playlists.first() }.getOrDefault(latest)
            restoreHistoryIfNeeded(userId)
            syncNow()
            true
        }.getOrDefault(false)
    }

    /**
     * Pulls the server's listening history and merges it into the
     * local play-stats store, unless a successful pull already
     * happened for [userId]. Independent of the library gate by
     * design: any failure (offline, endpoint not live yet) leaves
     * local stats untouched and the marker unset, so the next trigger
     * retries. Never throws; the caller wraps it in the same
     * runCatching as the library restore.
     */
    private suspend fun restoreHistoryIfNeeded(userId: String) {
        if (HydrationGate.isHydrated(preferences.historyHydratedForUserId(), userId)) return
        // A 401 during the library pull may have dropped the account
        // session mid-flow, changing the effective identity: never
        // pull (or mark) history for an identity no longer held.
        if (preferences.current().effectiveUserId != userId) return
        val server = client.fetchHistory() ?: return
        applyServerHistory(server)
        preferences.setHistoryHydratedForUserId(userId)
    }

    /**
     * Merges pulled history into the play-stats store through the
     * repository the shelves already read. Only rows the merge
     * actually changed (or created) are written back.
     */
    private suspend fun applyServerHistory(server: List<BackendPayloads.HistoryTrack>) {
        if (server.isEmpty()) return
        val local = songPlayStatsRepository.allStats().map { it.toLocalStat() }

        // Video-id healing from the user's own library: a stats row
        // whose song sits in a playlist or the liked set inherits that
        // row's YouTube id, so the shelves can render it as a playable
        // card. The id always comes from the library — never invented.
        val libraryVideoIds = HashMap<String, String>()
        val playlists = runCatching { playlistRepository.playlists.first() }
            .getOrDefault(emptyList())
        for (playlist in playlists) {
            for (track in playlist.tracks) {
                val videoId = track.youtubeVideoIdOrNull() ?: continue
                libraryVideoIds.putIfAbsent(
                    HistoryMerge.statsKey(track.name, track.artist),
                    videoId,
                )
                libraryVideoIds.putIfAbsent(
                    HistoryMerge.normalisedKey(track.name, track.artist),
                    videoId,
                )
            }
        }

        val merged = HistoryMerge.merge(local, server, libraryVideoIds)
        val localByKey = local.associateBy { it.trackKey }
        val changed = merged.filter { row -> localByKey[row.trackKey] != row }
        songPlayStatsRepository.restoreMerged(changed.map { it.toEntity() })
    }

    private fun SongPlayStatsEntity.toLocalStat(): HistoryMerge.LocalStat =
        HistoryMerge.LocalStat(
            trackKey = trackKey,
            title = title,
            artist = artist,
            videoId = videoId,
            artworkUrl = artworkUrl,
            playCount = playCount,
            totalPlayTimeMs = totalPlayTimeMs,
            skipCount = skipCount,
            lastPlayedAtMillis = lastPlayedAtMillis,
        )

    private fun HistoryMerge.LocalStat.toEntity(): SongPlayStatsEntity =
        SongPlayStatsEntity(
            trackKey = trackKey,
            title = title,
            artist = artist,
            videoId = videoId,
            artworkUrl = artworkUrl,
            totalPlayTimeMs = totalPlayTimeMs,
            playCount = playCount,
            skipCount = skipCount,
            lastPlayedAtMillis = lastPlayedAtMillis,
        )

    /**
     * Merges the pulled library into Room. Local data always wins
     * presence: server items are added, local items are never removed
     * (see [LibraryMerge]). Playlists are recreated under their server
     * ids so their share tokens stay valid.
     */
    private suspend fun applyServerLibrary(server: LibraryData) {
        val playlists = runCatching { playlistRepository.playlists.first() }
            .getOrDefault(emptyList())
        latest = playlists

        // Likes: union into the built-in Liked Songs list.
        val likedPlaylist = playlists.firstOrNull { it.mode == LIKED_SONGS_MODE }
        val localLikes = likedPlaylist?.tracks.orEmpty().map { it.toSyncTrack() }
        val mergedLikes = LibraryMerge.mergeLikes(localLikes, server.likes)
        if (mergedLikes != localLikes) {
            val target = likedPlaylist ?: playlistRepository.ensureLikedSongs()
            playlistRepository.replaceTracksForSync(
                target.id,
                mergedLikes.mapBackToGenerated(likedPlaylist?.tracks.orEmpty()),
            )
        }

        // Playlists: matched by id; server-only ones are recreated.
        val localOwn = playlists.filter {
            it.mode != LIKED_SONGS_MODE && it.mode != LOCAL_SONGS_MODE && !it.isYouTubeOnly
        }
        for (serverPlaylist in server.playlists) {
            val serverId = serverPlaylist.id.toLongOrNull() ?: continue
            val local = localOwn.firstOrNull { it.id == serverId }
            if (local == null) {
                playlistRepository.createRestoredPlaylist(
                    id = serverId,
                    title = serverPlaylist.name,
                    tracks = serverPlaylist.tracks.map { it.toGeneratedTrack() },
                )
            } else {
                val localSync = local.tracks.map { it.toSyncTrack() }
                val merged = LibraryMerge.mergeTracks(localSync, serverPlaylist.tracks)
                if (merged != localSync) {
                    playlistRepository.replaceTracksForSync(
                        local.id,
                        merged.mapBackToGenerated(local.tracks),
                    )
                }
            }
        }
    }

    /**
     * Maps merged sync tracks back to full local tracks: a track that
     * exists locally keeps its rich local row (artwork, album, pinned
     * url); a server-only track is rebuilt from the wire shape.
     */
    private fun List<BackendPayloads.SyncTrack>.mapBackToGenerated(
        localTracks: List<GeneratedTrack>,
    ): List<GeneratedTrack> {
        val localByKey = localTracks.associateBy { LibraryMerge.trackKey(it.toSyncTrack()) }
        return map { syncTrack ->
            localByKey[LibraryMerge.trackKey(syncTrack)] ?: syncTrack.toGeneratedTrack()
        }
    }

    private fun BackendPayloads.SyncTrack.toGeneratedTrack(): GeneratedTrack =
        GeneratedTrack(
            name = title,
            artist = artist,
            url = if (videoId.isNotBlank()) {
                "https://music.youtube.com/watch?v=$videoId"
            } else {
                ""
            },
        )

    /**
     * Runs a sync on demand (the playlist Share button) and reports
     * whether the playlists leg actually reached the backend. Unlike
     * the debounced background pass this bypasses the identical-payload
     * guard — the caller needs fresh share tokens, and an unchanged
     * payload may never have been answered with tokens (e.g. the user
     * registered after the last background sync). The wipe gate still
     * applies: an un-hydrated install pulls first, and if the pull
     * fails this returns false rather than force-pushing over the
     * server's copy. Returns false on any failure, including "not
     * registered yet"; never throws.
     */
    suspend fun syncLibraryNow(): Boolean {
        latest = runCatching { playlistRepository.playlists.first() }.getOrDefault(latest)
        return syncNow(forcePlaylists = true)
    }

    private suspend fun syncNow(forcePlaylists: Boolean = false): Boolean {
        val userId = runCatching { preferences.current().effectiveUserId }.getOrNull()
        resetGuardsIfIdentityChanged(userId)
        if (userId != null &&
            !HydrationGate.mayPush(
                runCatching { preferences.libraryHydratedForUserId() }.getOrNull(),
                userId,
            )
        ) {
            // Not hydrated for this identity: pull first. If the pull
            // fails, push NOTHING — see the class doc.
            if (!restoreIfNeeded()) return false
        }
        // Read the library as it stands NOW (post-merge), not the
        // debounced collector's possibly-stale snapshot.
        latest = runCatching { playlistRepository.playlists.first() }.getOrDefault(latest)
        var playlistsSynced = false
        runCatching {
            val playlists = latest

            val liked = playlists.firstOrNull { it.mode == LIKED_SONGS_MODE }
            val likes = liked?.tracks.orEmpty().map { it.toSyncTrack() }
            val likesJson = BackendPayloads.likesJson(likes)
            if (likesJson != lastLikesJson && client.syncLikes(likes)) {
                lastLikesJson = likesJson
            }

            // The user's own playlists only: the built-in Liked Songs
            // list IS the likes payload, Local Songs are device files,
            // and YouTube-only rows are remote mirrors, not user data
            // for our backend.
            val own = playlists.filter {
                it.mode != LIKED_SONGS_MODE &&
                    it.mode != LOCAL_SONGS_MODE &&
                    !it.isYouTubeOnly
            }.map { playlist ->
                BackendPayloads.SyncPlaylist(
                    id = playlist.id.toString(),
                    name = playlist.title,
                    tracks = playlist.tracks.map { it.toSyncTrack() },
                )
            }
            val playlistsJson = BackendPayloads.playlistsJson(own)
            if (forcePlaylists || playlistsJson != lastPlaylistsJson) {
                val response = client.syncPlaylists(own)
                if (response != null) {
                    lastPlaylistsJson = playlistsJson
                    playlistsSynced = true
                    val tokens = BackendPayloads.shareTokensFrom(response)
                    if (tokens.isNotEmpty()) preferences.saveShareTokens(tokens)
                }
            } else {
                // Unchanged payload: the previous pass already landed it.
                playlistsSynced = true
            }
        }
        return playlistsSynced
    }

    /** The identical-payload guards belong to one identity only. */
    private fun resetGuardsIfIdentityChanged(userId: String?) {
        if (HydrationGate.guardsAreStale(guardUserId, userId)) {
            guardUserId = userId
            lastLikesJson = null
            lastPlaylistsJson = null
        }
    }

    private fun GeneratedTrack.toSyncTrack(): BackendPayloads.SyncTrack =
        BackendPayloads.SyncTrack(
            // Local files and unpinned rows have no YouTube id; the
            // field stays present-but-empty so title/artist still land
            // in the admin. Durations aren't persisted on playlist
            // tracks in the fork, so durationSec is omitted.
            videoId = youtubeVideoIdOrNull() ?: "",
            title = name,
            artist = artist,
        )

    private companion object {
        const val DEBOUNCE_MS = 2_500L
    }
}

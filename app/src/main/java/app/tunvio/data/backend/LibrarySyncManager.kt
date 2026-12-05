package app.tunvio.data.backend

import app.tunvio.data.generate.GeneratedTrack
import app.tunvio.data.generate.youtubeVideoIdOrNull
import app.tunvio.data.playlist.LIKED_SONGS_MODE
import app.tunvio.data.playlist.LOCAL_SONGS_MODE
import app.tunvio.data.playlist.PlaylistRepository
import app.tunvio.data.playlist.SavedPlaylist
import app.tunvio.data.playlist.isYouTubeOnly
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps the backend's copy of the user's library in step with the
 * local one: the liked set goes to /api/sync/likes, the user's own
 * playlists to /api/sync/playlists, both full-replace (the complete
 * current set on every sync, so deletions propagate).
 *
 * Triggers: the playlist repository's flow (any like/unlike or
 * playlist change), debounced, plus once when registration completes.
 * Identical payloads are not re-sent. Everything is fire-and-forget:
 * unregistered users and ANY failure (offline, or a 404/503 while the
 * endpoints are still deploying) are silent no-ops, and nothing here
 * can block UI or playback or retry on its own.
 */
@Singleton
class LibrarySyncManager @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val client: TunvioBackendClient,
    private val preferences: BackendPreferences,
    private val applicationScope: CoroutineScope,
) {
    @Volatile private var started = false
    @Volatile private var latest: List<SavedPlaylist> = emptyList()
    @Volatile private var lastLikesJson: String? = null
    @Volatile private var lastPlaylistsJson: String? = null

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
        // Registration can complete long after the library's first
        // emission (guest name given mid-session): sync once then too.
        applicationScope.launch {
            var wasRegistered = runCatching { preferences.current().isRegistered }
                .getOrDefault(false)
            preferences.account.collect { account ->
                if (account.isRegistered && !wasRegistered) syncNow()
                wasRegistered = account.isRegistered
            }
        }
    }

    /**
     * Runs a sync on demand (the playlist Share button) and reports
     * whether the playlists leg actually reached the backend. Unlike
     * the debounced background pass this bypasses the identical-payload
     * guard — the caller needs fresh share tokens, and an unchanged
     * payload may never have been answered with tokens (e.g. the user
     * registered after the last background sync). Returns false on any
     * failure, including "not registered yet"; never throws.
     */
    suspend fun syncLibraryNow(): Boolean {
        latest = runCatching { playlistRepository.playlists.first() }.getOrDefault(latest)
        return syncNow(forcePlaylists = true)
    }

    private suspend fun syncNow(forcePlaylists: Boolean = false): Boolean {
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

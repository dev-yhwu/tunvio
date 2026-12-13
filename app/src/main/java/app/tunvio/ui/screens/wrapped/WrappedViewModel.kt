package app.tunvio.ui.screens.wrapped

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tunvio.R
import app.tunvio.data.backend.BackendPreferences
import app.tunvio.data.playlist.PlaylistRepository
import app.tunvio.data.repository.NowPlayingPaletteExtractor
import app.tunvio.data.repository.SongPlayStatsRepository
import app.tunvio.data.wrapped.WrappedEventInput
import app.tunvio.data.wrapped.WrappedStats
import app.tunvio.data.wrapped.WrappedStatsEngine
import app.tunvio.data.wrapped.WrappedTrackInput
import app.tunvio.util.FileExportHelper
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class WrappedUiState(
    val stats: WrappedStats? = null,
    /** Palette accent (hex) from the top song's artwork, if extractable. */
    val songAccentHex: String? = null,
    /** Palette accent (hex) from the top artist's artwork, if extractable. */
    val artistAccentHex: String? = null,
    /** Signed-in Tunvio username for the personalised opener; null for guests. */
    val username: String? = null,
    val sharing: Boolean = false,
)

/**
 * Loads Wrapped from local data only — `song_play_stats` aggregates,
 * `play_events` timestamps and the Liked Songs count. No network calls of
 * its own; artwork colours reuse the player's palette extractor (Coil
 * cache hit in the common case).
 */
@HiltViewModel
class WrappedViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songPlayStatsRepository: SongPlayStatsRepository,
    private val playlistRepository: PlaylistRepository,
    private val paletteExtractor: NowPlayingPaletteExtractor,
    private val fileExportHelper: FileExportHelper,
    private val backendPreferences: BackendPreferences,
) : ViewModel() {

    private val _state = MutableStateFlow(WrappedUiState())
    val state: StateFlow<WrappedUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            backendPreferences.account.collect { account ->
                _state.value = _state.value.copy(
                    username = if (account.isAccountSignedIn) account.accountUsername else null,
                )
            }
        }
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                val tracks = runCatching { songPlayStatsRepository.allStats() }
                    .getOrDefault(emptyList())
                    .map {
                        WrappedTrackInput(
                            title = it.title,
                            artist = it.artist,
                            artworkUrl = it.artworkUrl,
                            totalPlayTimeMs = it.totalPlayTimeMs,
                            playCount = it.playCount,
                            skipCount = it.skipCount,
                            lastPlayedAtMillis = it.lastPlayedAtMillis,
                        )
                    }
                val events = runCatching { songPlayStatsRepository.playEvents() }
                    .getOrDefault(emptyList())
                    .map {
                        WrappedEventInput(
                            playedAtMillis = it.playedAtMillis,
                            listenedMs = it.listenedMs,
                            completed = it.completed,
                        )
                    }
                val liked = runCatching {
                    playlistRepository.getLikedSongs()?.tracks?.size ?: 0
                }.getOrDefault(0)
                WrappedStatsEngine.compute(tracks, events, likedSongs = liked)
            }
            _state.value = _state.value.copy(stats = stats)

            // Dynamic colours land after the story is already showing;
            // slides cross-fade to them when they arrive.
            val songAccent = stats.topSong?.artworkUrl?.let {
                runCatching { paletteExtractor.extractAccentHex(it) }.getOrNull()
            }
            val artistAccent = stats.topArtist?.artworkUrl?.let {
                runCatching { paletteExtractor.extractAccentHex(it) }.getOrNull()
            }
            _state.value = _state.value.copy(
                songAccentHex = songAccent,
                artistAccentHex = artistAccent,
            )
        }
    }

    /** Renders the summary card to a bitmap and opens the share sheet. */
    fun share(activityContext: Context, accentColorInt: Int) {
        val stats = _state.value.stats ?: return
        if (_state.value.sharing) return
        _state.value = _state.value.copy(sharing = true)
        viewModelScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    // Summary layout leads with the top artist photo,
                    // matching the on-screen card; top-song art is the
                    // fallback when no artist artwork is stored.
                    val artwork = (stats.topArtist?.artworkUrl ?: stats.topSong?.artworkUrl)
                        ?.let { loadArtworkBitmap(it) }
                    val logo = runCatching {
                        BitmapFactory.decodeResource(context.resources, R.drawable.tunvio_logo)
                    }.getOrNull()
                    WrappedShareCardRenderer.render(
                        context = context,
                        stats = stats,
                        accentColorInt = accentColorInt,
                        artwork = artwork,
                        logo = logo,
                    )
                }
                fileExportHelper.shareImage(
                    activityContext = activityContext,
                    bitmap = bitmap,
                    title = context.getString(R.string.wrapped_title),
                    filePrefix = "tunvio_wrapped",
                    shareLabel = context.getString(R.string.wrapped_share),
                )
            } catch (e: Exception) {
                // Share sheet failing must never crash the story.
            } finally {
                _state.value = _state.value.copy(sharing = false)
            }
        }
    }

    private suspend fun loadArtworkBitmap(url: String): Bitmap? = try {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(640)
            .allowHardware(false)
            .build()
        val result = context.imageLoader.execute(request)
        ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
            ?.takeUnless { it.isRecycled }
    } catch (e: Throwable) {
        null
    }
}

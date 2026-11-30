package app.tunvio.ui.screens.genres

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tunvio.data.generate.GenerateRepository
import app.tunvio.data.generate.GeneratedTrack
import app.tunvio.data.generate.GenreStat
import app.tunvio.data.generate.GenresRepository
import app.tunvio.data.naming.PlaylistNamer
import app.tunvio.data.playlist.PlaylistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Exact period options from genres.html's dropdown. */
val GENRE_PERIODS = listOf("7day" to "Past 7 Days", "1month" to "This Month", "12month" to "Last 12 Months", "overall" to "Overall")

enum class GenreDetailSort { POPULAR, NEWEST, AZ }

/** One row of the played-songs list: a song the local play-stats store
 *  has actually recorded, most recent first. */
@Immutable
data class PlayedSong(
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val videoId: String?,
    val playCount: Int,
    val lastPlayedAtMillis: Long,
)

@Immutable
data class GenresUiState(
    val isLoading: Boolean = true,
    val period: String = "overall",
    val stats: List<GenreStat> = emptyList(),
    /** Songs actually played on this device, from the same local
     *  play-stats store the Home counters read — the detail behind
     *  the count, so the two can never disagree. */
    val playedSongs: List<PlayedSong> = emptyList(),
    val error: String? = null,
    // Detail sheet
    val detailGenre: String? = null,
    val detailTracks: List<GeneratedTrack> = emptyList(),
    val isDiscoverMode: Boolean = false,
    val detailLoading: Boolean = false,
    val detailPage: Int = 1,
    val detailSort: GenreDetailSort = GenreDetailSort.POPULAR,
    val detailHasMore: Boolean = true,
    val navigateToPlaylist: Boolean = false,
)

@HiltViewModel
class GenresViewModel @Inject constructor(
    private val genresRepository: GenresRepository,
    private val generateRepository: GenerateRepository,
    private val playlistRepository: PlaylistRepository,
    private val genreExplorer: GenreExplorer,
    private val musicPlayer: app.tunvio.playback.MusicPlayer,
    private val songPlayStatsRepository: app.tunvio.data.repository.SongPlayStatsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(GenresUiState())
    val uiState: StateFlow<GenresUiState> = _uiState.asStateFlow()

    init {
        loadGenres()
        loadPlayedSongs()
        // A genre tapped from any track's context menu app-wide (Home,
        // Discover, Playlist, Search) — see GenreExplorer's doc comment.
        // Consumed immediately so navigating back to this screen normally
        // doesn't reopen the sheet.
        genreExplorer.pendingGenre.value?.let { genre ->
            genreExplorer.consume()
            openDetail(genre)
        }
    }

    fun setPeriod(period: String) {
        if (period == _uiState.value.period) return
        _uiState.update { it.copy(period = period) }
        loadGenres()
        loadPlayedSongs()
    }

    /**
     * The per-song detail behind the play counters: every song the
     * local stats store recorded, most recently played first. Genre
     * data comes from Last.fm tags and is empty for most local plays
     * (YouTube Music items carry no genre) — this list is what the
     * screen falls back to so a counted play always has its songs
     * behind it.
     */
    private fun loadPlayedSongs() {
        viewModelScope.launch {
            val songs = runCatching { songPlayStatsRepository.recentlyPlayed(limit = 50) }
                .getOrDefault(emptyList())
                .filter { it.title.isNotBlank() && it.artist.isNotBlank() }
                .map {
                    PlayedSong(
                        title = it.title,
                        artist = it.artist,
                        artworkUrl = it.artworkUrl,
                        videoId = it.videoId,
                        playCount = it.playCount,
                        lastPlayedAtMillis = it.lastPlayedAtMillis,
                    )
                }
            _uiState.update { it.copy(playedSongs = songs) }
        }
    }

    /** Tapping a played song plays it (and queues the rest of the list). */
    fun playPlayedSong(song: PlayedSong) {
        val songs = _uiState.value.playedSongs
        val queue = songs.map {
            app.tunvio.playback.PlayableTrack(
                title = it.title,
                artist = it.artist,
                artworkUrl = it.artworkUrl,
                videoId = it.videoId,
            )
        }
        val index = songs.indexOf(song).coerceAtLeast(0)
        if (queue.isNotEmpty()) {
            musicPlayer.playQueue(queue, startIndex = index, sourceLabel = "Played Songs")
        }
    }

    private fun loadGenres() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val stats = genresRepository.fetchGenreStats(_uiState.value.period)
                _uiState.update { it.copy(isLoading = false, stats = stats) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "Couldn't load genres") }
            }
        }
    }

    fun openDetail(genre: String) {
        _uiState.update {
            it.copy(
                detailGenre = genre,
                detailTracks = emptyList(),
                isDiscoverMode = false,
                detailLoading = true,
                detailPage = 1,
                detailSort = GenreDetailSort.POPULAR,
                detailHasMore = true,
            )
        }
        loadDetailPage(reset = true)
    }

    fun closeDetail() {
        _uiState.update { it.copy(detailGenre = null, detailTracks = emptyList(), isDiscoverMode = false) }
    }

    fun setDetailSort(sort: GenreDetailSort) {
        if (sort == _uiState.value.detailSort) return
        _uiState.update { it.copy(detailSort = sort) }
        if (sort == GenreDetailSort.AZ) {
            _uiState.update { it.copy(detailTracks = it.detailTracks.sortedBy { t -> t.name.lowercase() }) }
        }
    }

    fun showYourTracks(genre: String) {
        _uiState.update {
            it.copy(
                isDiscoverMode = false,
                detailTracks = emptyList(),
                detailLoading = true,
                detailPage = 1,
                detailHasMore = true,
            )
        }
        loadDetailPage(reset = true)
    }

    fun loadDetailPage(reset: Boolean = false) {
        val genre = _uiState.value.detailGenre ?: return
        if (_uiState.value.isDiscoverMode) return
        if (_uiState.value.detailLoading && !reset) return
        if (!reset && !_uiState.value.detailHasMore) return
        viewModelScope.launch {
            _uiState.update { it.copy(detailLoading = true) }
            try {
                val page = if (reset) 1 else _uiState.value.detailPage
                val fetched = genresRepository.fetchGenreTracks(genre, page)
                _uiState.update { s ->
                    val merged = if (reset) fetched else s.detailTracks + fetched
                    val ordered = if (s.detailSort == GenreDetailSort.AZ) merged.sortedBy { it.name.lowercase() } else merged
                    s.copy(detailTracks = ordered, detailLoading = false, detailPage = page + 1, detailHasMore = fetched.isNotEmpty())
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(detailLoading = false, detailHasMore = false) }
            }
        }
    }

    /** §5.3's "Start Mix" — instantly begins playback of the visible genre queue and saves to playlists. */
    fun startMix(genre: String) {
        val currentTracks = _uiState.value.detailTracks
        val isDiscover = _uiState.value.isDiscoverMode
        viewModelScope.launch {
            _uiState.update { it.copy(detailLoading = true) }
            try {
                val tracks = if (currentTracks.isNotEmpty()) {
                    currentTracks
                } else {
                    genresRepository.explorePersonalizedGenre(genre)
                }
                val playable = tracks.map { track ->
                    app.tunvio.playback.PlayableTrack(
                        title = track.name,
                        artist = track.artist,
                        album = track.album,
                        artworkUrl = track.artworkUrl,
                    )
                }
                if (playable.isNotEmpty()) {
                    musicPlayer.playQueue(
                        playable,
                        startIndex = 0,
                        sourceLabel = "${genre.replaceFirstChar { it.uppercase() }} ${if (isDiscover) "Discovery" else "Mix"}",
                    )
                }
                val finalTracks = generateRepository.precheck(tracks).take(35).ifEmpty { tracks.take(35) }
                val title = PlaylistNamer.generateUniqueName(playlistRepository.titles())
                val subtitle = PlaylistNamer.subtitleFor("tag", tagInput = genre)
                playlistRepository.save(title, subtitle, "tag", finalTracks)
                _uiState.update { it.copy(detailGenre = null, detailLoading = false) }
            } catch (e: Exception) {
                _uiState.update { it.copy(detailLoading = false, error = e.message) }
            }
        }
    }

    /** §5.5 "Discover More" — directly loads and displays 30-35 fresh undiscovered genre recommendations. */
    fun discoverMore(genre: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(detailLoading = true, isDiscoverMode = true) }
            try {
                val fresh = genresRepository.discoverMore(genre)
                _uiState.update { s ->
                    s.copy(
                        detailTracks = fresh.ifEmpty { s.detailTracks },
                        isDiscoverMode = true,
                        detailLoading = false,
                        detailHasMore = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(detailLoading = false, error = e.message ?: "Failed to discover genre tracks") }
            }
        }
    }

    /** §5.4 "Explore This Genre" — reachable from any track's context menu app-wide. */
    fun exploreGenre(genre: String) {
        viewModelScope.launch {
            try {
                val tracks = genresRepository.explorePersonalizedGenre(genre)
                val title = PlaylistNamer.generateUniqueName(playlistRepository.titles())
                val subtitle = PlaylistNamer.subtitleFor("tag", tagInput = genre)
                playlistRepository.save(title, subtitle, "tag", tracks)
                _uiState.update { it.copy(navigateToPlaylist = true) }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    fun consumeNavigateToPlaylist() = _uiState.update { it.copy(navigateToPlaylist = false) }
    fun dismissError() = _uiState.update { it.copy(error = null) }
}

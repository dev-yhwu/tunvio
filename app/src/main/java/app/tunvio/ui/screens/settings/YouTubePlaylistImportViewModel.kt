package app.tunvio.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tunvio.data.music.StreamApi
import app.tunvio.data.music.YouTubePlaylistResult
import app.tunvio.data.music.YouTubePlaylistSummary
import app.tunvio.data.playlist.PlaylistImportManager
import app.tunvio.data.playlist.SavedPlaylist
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ImportTab(val titleRes: Int) {
    SEARCH(app.tunvio.R.string.ytimp_tab_search),
    LINK(app.tunvio.R.string.ytimp_tab_link),
    CSV(app.tunvio.R.string.ytimp_tab_csv),
}

data class YouTubeImportUiState(
    // Default to LINK so the paste-URL flow is front and center; it works
    // anonymously (there is no YouTube Music account connection).
    val selectedTab: ImportTab = ImportTab.LINK,
    val query: String = "",
    val directLink: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<YouTubePlaylistSummary> = emptyList(),
    val previewPlaylist: YouTubePlaylistResult? = null,
    val isPreviewLoading: Boolean = false,
    val selectedPlaylistIds: Set<String> = emptySet(),
    val isImporting: Boolean = false,
    val importProgress: String? = null,
    val errorMessage: String? = null,
    val importedCount: Int = 0,
    val csvFilename: String? = null,
    val isCsvImporting: Boolean = false,
)

@HiltViewModel
class YouTubePlaylistImportViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val innerTube: StreamApi,
    private val importManager: PlaylistImportManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(YouTubeImportUiState())
    val uiState: StateFlow<YouTubeImportUiState> = _uiState.asStateFlow()

    init {
        // Initial popular playlists search for instant inspiration
        search("Top Hits 2024")
    }

    fun selectTab(tab: ImportTab) {
        _uiState.update { it.copy(selectedTab = tab, errorMessage = null) }
    }

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query, errorMessage = null) }
    }

    fun onDirectLinkChange(link: String) {
        _uiState.update { it.copy(directLink = link, errorMessage = null) }
    }

    fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun search(query: String = _uiState.value.query) {
        if (query.isBlank()) return
        val clean = query.trim()

        // Check if query is a direct YouTube link or playlist ID
        val extractedId = innerTube.extractPlaylistId(clean)
        if (extractedId.startsWith("PL") || extractedId.startsWith("VL") || extractedId.startsWith("RDCLAK") ||
            PlaylistImportManager.isYtLikedId(extractedId) || clean.contains("list=")
        ) {
            loadPreview(extractedId)
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, errorMessage = null) }
            try {
                val results = innerTube.searchPlaylists(clean)
                _uiState.update {
                    it.copy(
                        searchResults = results,
                        isSearching = false,
                        errorMessage = if (results.isEmpty()) "No playlists found for \"$clean\"" else null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        errorMessage = e.localizedMessage ?: "Failed to search playlists",
                    )
                }
            }
        }
    }

    fun resolveDirectLink(link: String = _uiState.value.directLink) {
        if (link.isBlank()) return
        val clean = link.trim()
        val extractedId = innerTube.extractPlaylistId(clean)
        loadPreview(extractedId)
    }

    fun loadPreview(playlistIdOrUrl: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isPreviewLoading = true, errorMessage = null) }
            try {
                val result = innerTube.fetchPlaylist(playlistIdOrUrl)
                if (result != null && result.tracks.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            previewPlaylist = result,
                            isPreviewLoading = false,
                            selectedPlaylistIds = it.selectedPlaylistIds + result.id,
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isPreviewLoading = false,
                            errorMessage = "Couldn't load playlist songs. Only public/unlisted playlists can be imported — check the link and its sharing settings.",
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPreviewLoading = false,
                        errorMessage = e.localizedMessage ?: "Failed to load playlist preview",
                    )
                }
            }
        }
    }

    fun dismissPreview() {
        _uiState.update { it.copy(previewPlaylist = null) }
    }

    fun togglePlaylistSelection(playlistId: String) {
        _uiState.update {
            val current = it.selectedPlaylistIds
            val updated = if (playlistId in current) current - playlistId else current + playlistId
            it.copy(selectedPlaylistIds = updated)
        }
    }

    /** Select/deselect all across the ACTIVE tab's list (library or search). */
    fun selectAll(select: Boolean) {
        _uiState.update { current ->
            val activeList = when (current.selectedTab) {
                else -> current.searchResults
            }
            val activeIds = activeList.map { it.id }.toSet()
            val updated =
                if (select) current.selectedPlaylistIds + activeIds
                else current.selectedPlaylistIds - activeIds
            current.copy(selectedPlaylistIds = updated)
        }
    }

    fun importSelected(onSuccess: (List<SavedPlaylist>) -> Unit) {
        val selectedIds = _uiState.value.selectedPlaylistIds
        if (selectedIds.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true, importProgress = "Starting import...") }
            val savedList = mutableListOf<SavedPlaylist>()
            // No account library exists anymore, so nothing counts as an
            // account-owned playlist here; imports take the public route.
            val ownedIds = emptySet<String>()

            try {
                val preview = _uiState.value.previewPlaylist
                if (preview != null && selectedIds.contains(preview.id) && selectedIds.size == 1) {
                    val saved = if (PlaylistImportManager.isYtLikedId(preview.id)) {
                        importManager.importYtLikedIntoLikedSongs(preview)
                    } else if (preview.id in ownedIds) {
                        importManager.importOwnedYouTubePlaylist(preview)
                    } else {
                        importManager.importYouTubePlaylist(preview)
                    }
                    savedList.add(saved)
                } else {
                    var count = 0
                    // LM/VLLM/LL aliases all resolve to the same Liked Music
                    // collection — importing more than one stacks duplicates.
                    var likedImported = false
                    for (id in selectedIds) {
                        count++
                        _uiState.update { it.copy(importProgress = "Importing playlist $count of ${selectedIds.size}...") }
                        val playlistResult = innerTube.fetchPlaylist(id)
                        if (playlistResult != null && playlistResult.tracks.isNotEmpty()) {
                            val saved = if (PlaylistImportManager.isYtLikedId(playlistResult.id) ||
                                PlaylistImportManager.isYtLikedId(id)
                            ) {
                                if (likedImported) continue
                                likedImported = true
                                importManager.importYtLikedIntoLikedSongs(playlistResult)
                            } else if (playlistResult.id in ownedIds) {
                                importManager.importOwnedYouTubePlaylist(playlistResult)
                            } else {
                                importManager.importYouTubePlaylist(playlistResult)
                            }
                            savedList.add(saved)
                        }
                    }
                }

                _uiState.update {
                    it.copy(
                        isImporting = false,
                        importProgress = null,
                        importedCount = savedList.size,
                    )
                }
                onSuccess(savedList)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        importProgress = null,
                        errorMessage = appContext.getString(app.tunvio.R.string.ytimp_fail, e.localizedMessage ?: e.message),
                    )
                }
            }
        }
    }

    fun importCsv(
        inputStream: java.io.InputStream,
        filename: String,
        onSuccess: (SavedPlaylist) -> Unit,
    ) {
        val fileType = filename.substringAfterLast('.', "File").uppercase()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCsvImporting = true,
                    csvFilename = filename,
                    importProgress = "Parsing & matching $fileType tracks...",
                    errorMessage = null,
                )
            }
            try {
                val (savedPlaylist, result) = inputStream.use {
                    importManager.importCsvStream(it, filename)
                }
                _uiState.update {
                    it.copy(
                        isCsvImporting = false,
                        importProgress = null,
                        importedCount = 1,
                    )
                }
                onSuccess(savedPlaylist)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCsvImporting = false,
                        importProgress = null,
                        errorMessage = appContext.getString(app.tunvio.R.string.ytimp_type_fail, fileType, e.localizedMessage ?: e.message),
                    )
                }
            } catch (error: LinkageError) {
                _uiState.update {
                    it.copy(
                        isCsvImporting = false,
                        importProgress = null,
                        errorMessage = appContext.getString(app.tunvio.R.string.ytimp_type_rom, fileType),
                    )
                }
            }
        }
    }
}

package app.tunvio.data.localmusic

import app.tunvio.data.generate.GeneratedTrack
import app.tunvio.data.generate.LocalAudioFormats
import app.tunvio.data.generate.isLocalFile
import java.io.File

/** One folder of on-device songs in the Local songs folder browser. */
data class LocalFolderGroup(
    val name: String,
    val tracks: List<GeneratedTrack>,
)

/**
 * Folder grouping for the Local songs library (pure, unit-tested).
 *
 * Imported songs are COPIES in one flat app-private folder with hash names,
 * so their on-device folder is the SAF origin recorded at import time
 * ([LocalMusicLibrary.origins]) — e.g. "Music/Albums". Any other local file
 * in the library (a downloaded song added to a playlist, a file picked
 * elsewhere) has no recorded origin and is grouped by the folder its path
 * actually lives in, keeping one level of context for the well-known roots:
 * "Music/Tunvio", "Music/KatMusic", "Download/…".
 */
object LocalFolderGrouping {

    /** Group for imported copies whose origin is unknown (imported before
     *  origins were recorded and not rescanned since). */
    const val IMPORTED_LABEL = "Imported songs"

    fun folderNameFor(track: GeneratedTrack, origins: Map<String, String>): String {
        val path = track.url.removePrefix("file://")
        origins[path]?.takeIf { it.isNotBlank() }?.let { return it }
        return folderNameForPath(path)
    }

    fun folderNameForPath(path: String): String {
        val parent = File(path).parentFile ?: return IMPORTED_LABEL
        if (parent.name == LocalAudioFormats.IMPORT_DIR) return IMPORTED_LABEL
        val grand = parent.parentFile
        return if (grand != null &&
            (grand.name.equals("Music", ignoreCase = true) || grand.name.startsWith("Download", ignoreCase = true))
        ) {
            "${grand.name}/${parent.name}"
        } else {
            parent.name.ifBlank { IMPORTED_LABEL }
        }
    }

    /** Local-file tracks grouped by folder: folders sorted A–Z, tracks keep library order. */
    fun group(tracks: List<GeneratedTrack>, origins: Map<String, String>): List<LocalFolderGroup> =
        tracks.filter { it.isLocalFile() }
            .groupBy { folderNameFor(it, origins) }
            .map { (name, inFolder) -> LocalFolderGroup(name, inFolder) }
            .sortedBy { it.name.lowercase() }

    /**
     * "Recently added": newest file first. [modifiedMillis] receives the
     * plain file path; files that can't be stat'ed report 0 and sink to the
     * end. The sort is stable, so equal timestamps keep library order.
     */
    fun byRecentlyAdded(
        tracks: List<GeneratedTrack>,
        modifiedMillis: (String) -> Long,
    ): List<GeneratedTrack> =
        tracks.sortedByDescending { modifiedMillis(it.url.removePrefix("file://")) }
}

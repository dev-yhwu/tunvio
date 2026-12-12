package app.tunvio.data.playlist

import app.tunvio.data.generate.GeneratedTrack

/**
 * Plain-text rendering of a playlist for the share sheet ("Share as
 * text"): the playlist name, a numbered "Title — Artist" list, and
 * the share link at the end when one exists, so the receiver can
 * import it in Tunvio instead of re-typing songs. Pure and total —
 * blank titles are dropped (and the numbering closes up), a blank
 * artist just leaves the title, and long playlists cap at
 * [MAX_TRACK_LINES] lines with an "…and N more" tail so the shared
 * text stays paste-able into a chat.
 */
object PlaylistTextShare {
    const val MAX_TRACK_LINES = 200

    fun format(title: String, tracks: List<GeneratedTrack>, shareUrl: String? = null): String {
        val named = tracks.filter { it.name.isNotBlank() }
        val shown = named.take(MAX_TRACK_LINES)
        val builder = StringBuilder()
        builder.append(title.trim().ifBlank { "Playlist" })
        if (shown.isNotEmpty()) {
            builder.append("\n\n")
            shown.forEachIndexed { index, track ->
                if (index > 0) builder.append('\n')
                builder.append(index + 1).append(". ").append(track.name.trim())
                val artist = track.artist.trim()
                if (artist.isNotBlank()) builder.append(" — ").append(artist)
            }
            val hidden = named.size - shown.size
            if (hidden > 0) builder.append("\n…and ").append(hidden).append(" more")
        }
        val url = shareUrl?.trim().orEmpty()
        if (url.isNotEmpty()) builder.append("\n\n").append(url)
        return builder.toString()
    }
}

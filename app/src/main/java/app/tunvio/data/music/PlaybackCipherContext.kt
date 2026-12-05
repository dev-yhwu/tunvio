package app.tunvio.data.music

import kotlinx.coroutines.CancellationException

/** One player request and its cipher decoder must share this configuration. */
internal class PlaybackCipherContext(
    val videoId: String,
    val playerUrl: String,
    val signatureTimestamp: Int,
) {
    fun requireMatches(requestedVideoId: String) {
        if (requestedVideoId != videoId) {
            throw CancellationException("Playback cipher context changed")
        }
    }

    // Never include cipher material in diagnostics.
    override fun toString(): String = "PlaybackCipherContext(timestampPresent=true)"
}

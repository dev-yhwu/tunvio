package app.tunvio.playback

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import app.tunvio.data.music.ConfirmedUnplayableMediaException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * The one place a playback failure becomes words the user sees.
 *
 * The error banner renders [app.tunvio.playback.MusicPlayerState.error]
 * on a single ellipsised line with a fixed "Tap to retry" caption under
 * it, so these messages are short, plain, and never carry the raw
 * exception text: provider messages embed signed URLs, HTTP status
 * lines, extractor internals and error-code names ("Source error",
 * "ERROR_CODE_IO_BAD_HTTP_STATUS", a googlevideo URL) that tell the user
 * nothing and read as the app being broken. The full failure still goes
 * to logcat and the Share-diagnostics journal at every call site — only
 * the banner is translated.
 */
internal fun humanPlaybackError(error: Throwable?, offline: Boolean = false): String {
    if (offline) return "Not available offline"
    val chain = generateSequence(error) { it.cause }.take(12).toList()
    if (chain.any { it is ConfirmedUnplayableMediaException }) {
        return "This song isn't available"
    }
    if (chain.any {
            it is UnknownHostException ||
                it is ConnectException ||
                it is SocketTimeoutException ||
                it is NoRouteToHostException
        }
    ) {
        return "No connection"
    }
    val httpStatus = chain.filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()?.responseCode
    if (httpStatus == 404 || httpStatus == 410) return "This song isn't available"
    val playbackError = chain.filterIsInstance<PlaybackException>().firstOrNull()
    return when (playbackError?.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> "No connection"
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        -> "Couldn't open this file"
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        -> "This song can't play on this device"
        else -> "Couldn't load this song"
    }
}

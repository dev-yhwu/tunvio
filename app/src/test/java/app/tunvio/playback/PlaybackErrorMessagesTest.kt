package app.tunvio.playback

import androidx.media3.common.PlaybackException
import app.tunvio.data.music.ConfirmedUnplayableMediaException
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import java.net.UnknownHostException
import org.junit.Test

/**
 * Pins the error-banner translation: the banner is one ellipsised line
 * with a fixed "Tap to retry" caption, so every failure must become a
 * short human sentence and raw exception text (signed URLs, status
 * lines, error-code names) must never reach it.
 */
class PlaybackErrorMessagesTest {

    @Test
    fun `offline wins over the underlying failure`() {
        assertThat(humanPlaybackError(IOException("boom"), offline = true))
            .isEqualTo("Not available offline")
    }

    @Test
    fun `confirmed unplayable reads as unavailable, even wrapped`() {
        val wrapped = IOException("resolve failed", ConfirmedUnplayableMediaException("LOGIN_REQUIRED"))
        assertThat(humanPlaybackError(wrapped)).isEqualTo("This song isn't available")
    }

    @Test
    fun `network failures read as no connection, even wrapped`() {
        val wrapped = IOException("open failed", UnknownHostException("rr1---sn.googlevideo.com"))
        assertThat(humanPlaybackError(wrapped)).isEqualTo("No connection")
        val timeout = PlaybackException(
            "Source error",
            null,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        )
        assertThat(humanPlaybackError(timeout)).isEqualTo("No connection")
    }

    @Test
    fun `missing local file reads as a file problem`() {
        val missing = PlaybackException(
            "Source error",
            null,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        )
        assertThat(humanPlaybackError(missing)).isEqualTo("Couldn't open this file")
    }

    @Test
    fun `decode and container failures read as device limits`() {
        val decoding = PlaybackException(
            "Decoder failed",
            null,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )
        assertThat(humanPlaybackError(decoding))
            .isEqualTo("This song can't play on this device")
        val malformed = PlaybackException(
            "Source error",
            null,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        )
        assertThat(humanPlaybackError(malformed))
            .isEqualTo("This song can't play on this device")
    }

    @Test
    fun `raw exception text never reaches the banner`() {
        val raw = IOException(
            "Unable to connect to https://rr1---sn.googlevideo.com/videoplayback?expire=123&sig=secret",
        )
        val message = humanPlaybackError(raw)
        assertThat(message).isEqualTo("Couldn't load this song")
        assertThat(message).doesNotContain("googlevideo")
        assertThat(message).doesNotContain("http")
    }

    @Test
    fun `null and unknown failures get the plain fallback`() {
        assertThat(humanPlaybackError(null)).isEqualTo("Couldn't load this song")
        assertThat(humanPlaybackError(RuntimeException("ERROR_CODE_IO_UNSPECIFIED")))
            .isEqualTo("Couldn't load this song")
    }
}

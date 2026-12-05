package app.tunvio.data.music

import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class PlaybackCipherContextTest {
    private val context = PlaybackCipherContext("video-a", "https://www.youtube.com/s/player/player-a/base.js", 20800)

    @Test fun sameVideoKeepsThePairedScriptAndTimestamp() {
        context.requireMatches("video-a")
        assertEquals(20800, context.signatureTimestamp)
        assertTrue(context.playerUrl.contains("player-a"))
    }

    @Test fun aDifferentVideoCannotReuseTheContext() {
        assertThrows(CancellationException::class.java) { context.requireMatches("video-b") }
    }

    @Test fun diagnosticsDoNotExposeThePlayerUrl() {
        assertFalse(context.toString().contains("youtube.com"))
    }
}

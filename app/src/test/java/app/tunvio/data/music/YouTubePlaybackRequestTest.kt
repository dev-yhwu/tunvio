package app.tunvio.data.music

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

class YouTubePlaybackRequestTest {
    private val context = buildJsonObject {
        put("client", buildJsonObject { put("clientName", "WEB_REMIX") })
    }

    @Test fun playerTokenIsSentAtRootAlongsideContext() {
        val body = playbackPlayerBody("video-id", context, 20345, "player-token")
        assertEquals("player-token", body["serviceIntegrityDimensions"]!!.jsonObject["poToken"]!!.jsonPrimitive.content)
        assertFalse(body["context"]!!.jsonObject.containsKey("serviceIntegrityDimensions"))
        assertEquals(context, body["context"])
        assertEquals(20345, body["playbackContext"]!!.jsonObject["contentPlaybackContext"]!!.jsonObject["signatureTimestamp"]!!.jsonPrimitive.int)
    }

    @Test fun missingTokenAndTimestampAreOmitted() {
        val body = playbackPlayerBody("video-id", context, null, null)
        assertFalse(body.containsKey("serviceIntegrityDimensions"))
        assertFalse(body.containsKey("playbackContext"))
        assertFalse(playbackPlayerBody("video-id", context, null, "  ").containsKey("serviceIntegrityDimensions"))
    }

    @Test fun anonymousPlaybackKeepsPreviousWinnerFirst() {
        val ordered = listOf("ANDROID_VR", "IOS", "WEB_REMIX")
            .sortedBy { playbackClientPriority(it, "IOS") }
        assertEquals(listOf("IOS", "ANDROID_VR", "WEB_REMIX"), ordered)
    }

    @Test fun webRemixIsNeverPromotedWithoutAWinner() {
        // The connected-mode WEB_REMIX promotion is gone: with no previous
        // winner, every client shares the default priority and the stable
        // sort keeps the roster's own order (WEB_REMIX last).
        val ordered = listOf("ANDROID_VR", "IOS", "TVHTML5_SIMPLY_EMBEDDED_PLAYER", "WEB_REMIX")
            .sortedBy { playbackClientPriority(it, null) }
        assertEquals(listOf("ANDROID_VR", "IOS", "TVHTML5_SIMPLY_EMBEDDED_PLAYER", "WEB_REMIX"), ordered)
    }

    @Test fun onlyRetryableStatusesIndictTheClient() {
        // The statuses that mean YouTube refused or aged out this client's
        // URL: only these bench the client that minted the stream.
        for (status in listOf(403, 404, 410, 416)) {
            assertTrue("status $status should be retryable", isRetryableClientStatus(status))
        }
        // Server/network/other failures say nothing about the client.
        for (status in listOf(400, 401, 429, 500, 502, 503)) {
            assertFalse("status $status should not be retryable", isRetryableClientStatus(status))
        }
        // No HTTP response at all, and no status reported, indict nobody.
        assertFalse(isRetryableClientStatus(PLAYBACK_HTTP_STATUS_NONE))
        assertFalse(isRetryableClientStatus(null))
    }
}

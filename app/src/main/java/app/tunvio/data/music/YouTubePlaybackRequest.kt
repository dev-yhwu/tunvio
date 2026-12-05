package app.tunvio.data.music

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Anonymous order only: the client that last succeeded goes first; the rest follow. */
internal fun playbackClientPriority(name: String, lastSuccessful: String?): Int = when {
    name == lastSuccessful -> 1
    else -> 2
}

/**
 * Sentinel HTTP status for a playback failure that carried no HTTP response
 * at all (network drop, decoder failure). Distinct from a null status,
 * which means the reporter had no status concept to report.
 */
internal const val PLAYBACK_HTTP_STATUS_NONE = 0

private val RETRYABLE_CLIENT_STATUSES = setOf(403, 404, 410, 416)

/**
 * Only these statuses indict the client that minted the stream: YouTube
 * refused or aged out that client's URL. Any other status (5xx, 429) is the
 * server or the network, and [PLAYBACK_HTTP_STATUS_NONE] means no response
 * ever arrived — neither says the client would fail again on a fresh song.
 */
internal fun isRetryableClientStatus(httpStatus: Int?): Boolean =
    httpStatus != null && httpStatus in RETRYABLE_CLIENT_STATUSES

/** Player integrity is a top-level field, separate from the client context. */
internal fun playbackPlayerBody(
    videoId: String,
    context: JsonObject,
    signatureTimestamp: Int?,
    playerPoToken: String?,
): JsonObject = buildJsonObject {
    put("context", context)
    put("videoId", videoId)
    put("contentCheckOk", true)
    put("racyCheckOk", true)
    if (!playerPoToken.isNullOrBlank()) {
        put("serviceIntegrityDimensions", buildJsonObject { put("poToken", playerPoToken) })
    }
    // Only a timestamp extracted from the current player is valid; omit it on extraction failure.
    if (signatureTimestamp != null) {
        put("playbackContext", buildJsonObject {
            put("contentPlaybackContext", buildJsonObject { put("signatureTimestamp", signatureTimestamp) })
        })
    }
}

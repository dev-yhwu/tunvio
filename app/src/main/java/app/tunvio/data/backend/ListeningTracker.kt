package app.tunvio.data.backend

/** One listening event ready to hand to [TunvioBackendClient]. */
data class ListeningEvent(
    val type: String,
    val trackTitle: String,
    val artist: String,
    val durationSec: Int?,
)

/** A point-in-time view of the player, reduced to what scoring needs. */
data class TrackSnapshot(
    /** Stable identity of the loaded track (videoId, else title|artist). Null = nothing loaded. */
    val key: String?,
    val title: String = "",
    val artist: String = "",
    val positionMs: Long = 0,
    /** Best known duration: live player duration, else the track's own. 0 = unknown. */
    val durationMs: Long = 0,
    val isPlaying: Boolean = false,
)

/**
 * Pure play / complete / skip scoring, lifted out of the reporter so it
 * can be unit-tested without a player: a track becoming current is a
 * "play"; leaving it at or past [COMPLETE_FRACTION] of its length is a
 * "complete"; leaving it before that is a "skip". Repeat-one wraps and
 * a queue that ends on the current track count as completes too.
 *
 * Not thread-safe by design — the reporter feeds it from one collector.
 */
class ListeningTracker {

    private var activeKey: String? = null
    private var activeTitle = ""
    private var activeArtist = ""
    private var maxPositionMs = 0L
    private var lastPositionMs = 0L
    private var durationMs = 0L
    private var endReported = false

    /** Feeds one snapshot; returns the events it produced (usually 0–2). */
    fun onSnapshot(snapshot: TrackSnapshot): List<ListeningEvent> {
        // A track without a real title AND artist is not a reportable
        // play: the local play-stats store refuses exactly those rows,
        // and the backend must never carry a blank-metadata event the
        // on-device counter disowns. Treat it as "nothing loaded".
        val key = snapshot.key?.takeIf {
            snapshot.title.isNotBlank() && snapshot.artist.isNotBlank()
        }
        val active = activeKey
        return when {
            key == null -> {
                if (active != null) closeOut() else emptyList()
            }
            active == null -> startTrack(key, snapshot)
            key != active -> closeOut() + startTrack(key, snapshot)
            else -> onSameTrack(snapshot)
        }
    }

    /** Same track still current: watch for a repeat-one wrap or a natural end. */
    private fun onSameTrack(snapshot: TrackSnapshot): List<ListeningEvent> {
        if (snapshot.durationMs > 0L) durationMs = snapshot.durationMs
        val wrapped = durationMs > 0L &&
            lastPositionMs >= durationMs * COMPLETE_FRACTION &&
            snapshot.positionMs < lastPositionMs - WRAP_DROP_MS &&
            snapshot.positionMs <= START_ZONE_MS
        if (!endReported && wrapped) {
            // Repeat-one looped the track: the old play-through ended,
            // a new one just began. Capture the key first — closeOut
            // clears it.
            val key = activeKey ?: return emptyList()
            val events = closeOut()
            return events + startTrack(key, snapshot)
        }
        if (!endReported && !snapshot.isPlaying && durationMs > 0L &&
            snapshot.positionMs >= durationMs - END_SLACK_MS
        ) {
            // Playback stopped on the track's final moment (the queue
            // ended here): that play-through is complete.
            endReported = true
            return listOf(event(EVENT_COMPLETE))
        }
        if (snapshot.positionMs > maxPositionMs) maxPositionMs = snapshot.positionMs
        lastPositionMs = snapshot.positionMs
        return emptyList()
    }

    private fun startTrack(key: String, snapshot: TrackSnapshot): List<ListeningEvent> {
        activeKey = key
        activeTitle = snapshot.title
        activeArtist = snapshot.artist
        maxPositionMs = snapshot.positionMs
        lastPositionMs = snapshot.positionMs
        durationMs = snapshot.durationMs
        endReported = false
        return listOf(event(EVENT_PLAY))
    }

    /** Scores the active play-through as complete or skip and clears it. */
    private fun closeOut(): List<ListeningEvent> {
        if (activeKey == null) return emptyList()
        activeKey = null
        if (endReported) return emptyList()
        val progress = if (durationMs > 0L) {
            maxPositionMs.toDouble() / durationMs.toDouble()
        } else {
            0.0
        }
        return listOf(event(if (progress >= COMPLETE_FRACTION) EVENT_COMPLETE else EVENT_SKIP))
    }

    private fun event(type: String): ListeningEvent = ListeningEvent(
        type = type,
        trackTitle = activeTitle,
        artist = activeArtist,
        durationSec = if (durationMs > 0L) (durationMs / 1000L).toInt() else null,
    )

    companion object {
        const val EVENT_PLAY = "play"
        const val EVENT_COMPLETE = "complete"
        const val EVENT_SKIP = "skip"

        /** Leaving a track at or past this fraction of its length counts as a complete. */
        const val COMPLETE_FRACTION = 0.90

        /** Position drop that, paired with a start-zone landing, means repeat-one wrapped. */
        const val WRAP_DROP_MS = 5_000L

        /** A wrapped position at or below this counts as "back at the start". */
        const val START_ZONE_MS = 2_000L

        /** How close to the duration a stopped playhead must sit to count as the end. */
        const val END_SLACK_MS = 1_000L
    }
}

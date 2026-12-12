package app.tunvio.playback

/**
 * Decision logic for the mid-track buffering-stall safety net.
 *
 * The gap this covers: a track that already played audibly drops into
 * BUFFERING and neither recovers nor errors for minutes. Neither older
 * watchdog can see that shape — [PrepareStallWatchdog] only owns starts
 * (position still 0), and the render watchdog's parked branch resets its
 * clock whenever the loader reports `isLoading`, which a hung loader does
 * forever. The load-error policy makes it worse before it makes it
 * better: five retries against a slow-drip chunk (20s call timeout each)
 * can spend ~2 minutes before `onPlayerError` ever fires, so the song
 * just sits buffering with no message and no recovery.
 *
 * This watchdog owns exactly one shape: wanted playback, BUFFERING, a
 * position already past the start, and BOTH the position and the buffered
 * amount frozen. A growing buffer is a slow network making progress and
 * must never be interrupted, so any buffered growth (or position
 * movement) resets the window. Past [STALL_TIMEOUT_MS] of total freeze
 * the caller gets one [Recover] — re-resolve in place at the same
 * position via the existing keep-alive loop, which is itself bounded and
 * skips honestly when its attempts run out. The recovery latches until
 * the position genuinely advances past the stall point, so one wedge can
 * never re-trigger recovery in a loop.
 */
internal enum class BufferingStallAction { Wait, Recover }

internal class BufferingStallWatchdog(
    private val stallTimeoutMs: Long = STALL_TIMEOUT_MS,
) {
    private var windowKey: String? = null
    private var stallSinceMs: Long = 0L
    private var lastPositionMs: Long = -1L
    private var lastBufferedMs: Long = -1L
    private var recoveredAtPositionMs: Long = -1L

    /**
     * @param nowMs monotonic clock (elapsedRealtime).
     * @param key identity of the buffering item (media id + index);
     *   null when no mid-track buffering is being monitored.
     * @param stalled true while that item wants to play but is BUFFERING
     *   past its start with no error showing.
     */
    fun onTick(
        nowMs: Long,
        key: String?,
        stalled: Boolean,
        positionMs: Long,
        bufferedMs: Long,
    ): BufferingStallAction {
        if (key == null || !stalled) {
            reset()
            return BufferingStallAction.Wait
        }
        if (key != windowKey) {
            windowKey = key
            stallSinceMs = nowMs
            lastPositionMs = positionMs
            lastBufferedMs = bufferedMs
            recoveredAtPositionMs = -1L
            return BufferingStallAction.Wait
        }
        // Genuine progress past where we already recovered once: this is a
        // new stretch of track, so a later wedge earns its own recovery.
        if (recoveredAtPositionMs >= 0L &&
            positionMs > recoveredAtPositionMs + PROGRESS_EPSILON_MS
        ) {
            recoveredAtPositionMs = -1L
            stallSinceMs = nowMs
            lastPositionMs = positionMs
            lastBufferedMs = bufferedMs
            return BufferingStallAction.Wait
        }
        val progressed = positionMs != lastPositionMs || bufferedMs > lastBufferedMs
        lastPositionMs = positionMs
        if (bufferedMs > lastBufferedMs) lastBufferedMs = bufferedMs
        if (progressed) {
            stallSinceMs = nowMs
            return BufferingStallAction.Wait
        }
        if (recoveredAtPositionMs >= 0L) return BufferingStallAction.Wait
        if (nowMs - stallSinceMs < stallTimeoutMs) return BufferingStallAction.Wait
        recoveredAtPositionMs = positionMs
        return BufferingStallAction.Recover
    }

    fun reset() {
        windowKey = null
        stallSinceMs = 0L
        lastPositionMs = -1L
        lastBufferedMs = -1L
        recoveredAtPositionMs = -1L
    }

    companion object {
        /**
         * One full chunk call timeout (20s in MusicPlayer's media client):
         * a loader that has produced zero bytes for that long is hung, not
         * slow — a slow one grows the buffer and resets the window. Well
         * below the ~2 minutes the load-retry policy can otherwise spend
         * before surfacing an error.
         */
        const val STALL_TIMEOUT_MS = 20_000L

        /** Position must move this far past a recovered stall before the
         *  same window may recover again. */
        const val PROGRESS_EPSILON_MS = 2_000L
    }
}

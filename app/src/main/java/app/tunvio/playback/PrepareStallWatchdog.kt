package app.tunvio.playback

/**
 * Decision logic for the prepare-stall safety net.
 *
 * The reported failure this guards: on some devices a tapped song sits at
 * 0:00 with an unknown duration ("--:--") forever — ExoPlayer never reaches
 * READY, never calls onPlayerError, and nothing in the UI explains why. The
 * older render-stall watchdog cannot see that shape: it only evaluates
 * windows the state flow reports as *playing*, while refresh() publishes
 * isPlaying=false for exactly the stuck-BUFFERING window, and its parked
 * branch treats a still-loading player as "making progress" no matter how
 * long the load has been running. A load that neither completes nor errors
 * (a signed URL whose chunks never arrive, a loader parked inside a
 * blocking resolve, a cache/source wedge on a new OEM stack) therefore had
 * no exit at all.
 *
 * This watchdog owns that one shape: the player wants to play
 * (playWhenReady), a current item exists, no error is showing, and the
 * player has produced no position and no READY transition. The deadline is
 * deliberately longer than every internal resolve budget (30s total
 * resolve cap, 35s recovery resolve cap), so a slow-but-legitimate start
 * is never interrupted. Past the deadline the caller gets one [Recover]
 * (re-resolve + re-prepare the same item in place), and if the window
 * stalls again after that, [Fail] — the caller publishes a real error with
 * tap-to-retry. Never a silent 0:00.
 */
internal enum class PrepareStallAction { Wait, Recover, Fail }

internal class PrepareStallWatchdog(
    private val stallTimeoutMs: Long = STALL_TIMEOUT_MS,
    private val maxRecoveries: Int = MAX_RECOVERIES,
) {
    private var windowKey: String? = null
    private var stallSinceMs: Long = 0L
    private var recoveries: Int = 0
    private var failed: Boolean = false

    /**
     * @param nowMs monotonic clock (elapsedRealtime).
     * @param key identity of the item trying to start (media id + index);
     *   null when no start is pending.
     * @param stalled true while that item is wanted but has produced no
     *   position, no READY and no error.
     */
    fun onTick(nowMs: Long, key: String?, stalled: Boolean): PrepareStallAction {
        if (key == null || !stalled) {
            reset()
            return PrepareStallAction.Wait
        }
        if (key != windowKey) {
            windowKey = key
            stallSinceMs = nowMs
            recoveries = 0
            failed = false
            return PrepareStallAction.Wait
        }
        if (failed) return PrepareStallAction.Wait
        if (nowMs - stallSinceMs < stallTimeoutMs) return PrepareStallAction.Wait
        return if (recoveries < maxRecoveries) {
            recoveries++
            stallSinceMs = nowMs
            PrepareStallAction.Recover
        } else {
            failed = true
            PrepareStallAction.Fail
        }
    }

    fun reset() {
        windowKey = null
        stallSinceMs = 0L
        recoveries = 0
        failed = false
    }

    companion object {
        /**
         * Longer than the 30s total resolve cap and the 35s recovery
         * resolve cap: a start still inside those budgets is slow, not
         * stalled, and must not be interrupted.
         */
        const val STALL_TIMEOUT_MS = 45_000L

        /** One in-place re-resolve, then the failure is surfaced honestly. */
        const val MAX_RECOVERIES = 1
    }
}

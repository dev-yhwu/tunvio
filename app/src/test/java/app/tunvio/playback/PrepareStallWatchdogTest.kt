package app.tunvio.playback

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Pins the prepare-stall decisions behind the "stuck at 0:00 with --:--
 * duration and no error" report: a start that never reaches READY and
 * never errors must first get one in-place recovery and then fail loudly —
 * it must never sit silent forever, and a slow-but-legitimate start inside
 * the resolve budgets must never be interrupted.
 */
class PrepareStallWatchdogTest {

    private fun watchdog(timeoutMs: Long = 1_000L, maxRecoveries: Int = 1) =
        PrepareStallWatchdog(stallTimeoutMs = timeoutMs, maxRecoveries = maxRecoveries)

    @Test
    fun `no pending start never acts`() {
        val watchdog = watchdog()
        assertThat(watchdog.onTick(0L, null, stalled = false)).isEqualTo(PrepareStallAction.Wait)
        assertThat(watchdog.onTick(60_000L, null, stalled = true)).isEqualTo(PrepareStallAction.Wait)
    }

    @Test
    fun `a stall inside the deadline is left alone`() {
        val watchdog = watchdog()
        assertThat(watchdog.onTick(0L, "song|0", stalled = true)).isEqualTo(PrepareStallAction.Wait)
        assertThat(watchdog.onTick(999L, "song|0", stalled = true)).isEqualTo(PrepareStallAction.Wait)
    }

    @Test
    fun `crossing the deadline recovers once then fails loudly`() {
        val watchdog = watchdog()
        watchdog.onTick(0L, "song|0", stalled = true)
        assertThat(watchdog.onTick(1_000L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Recover)
        // The recovery restarts the window: a fresh deadline applies.
        assertThat(watchdog.onTick(1_999L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Wait)
        assertThat(watchdog.onTick(2_000L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Fail)
    }

    @Test
    fun `failure latches so the error is published once`() {
        val watchdog = watchdog()
        watchdog.onTick(0L, "song|0", stalled = true)
        watchdog.onTick(1_000L, "song|0", stalled = true)
        assertThat(watchdog.onTick(2_000L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Fail)
        assertThat(watchdog.onTick(3_000L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Wait)
        assertThat(watchdog.onTick(30_000L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Wait)
    }

    @Test
    fun `a new item gets a fresh window and a fresh recovery`() {
        val watchdog = watchdog()
        watchdog.onTick(0L, "song|0", stalled = true)
        watchdog.onTick(1_000L, "song|0", stalled = true)
        assertThat(watchdog.onTick(2_000L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Fail)
        // Next track: the whole cycle is available again.
        assertThat(watchdog.onTick(2_100L, "next|1", stalled = true))
            .isEqualTo(PrepareStallAction.Wait)
        assertThat(watchdog.onTick(3_100L, "next|1", stalled = true))
            .isEqualTo(PrepareStallAction.Recover)
    }

    @Test
    fun `any progress clears the window`() {
        val watchdog = watchdog()
        watchdog.onTick(0L, "song|0", stalled = true)
        // Position arrived / READY reached: the start unstuck itself.
        assertThat(watchdog.onTick(900L, "song|0", stalled = false))
            .isEqualTo(PrepareStallAction.Wait)
        // A later stall on the same item starts a brand-new window.
        assertThat(watchdog.onTick(950L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Wait)
        assertThat(watchdog.onTick(1_949L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Wait)
        assertThat(watchdog.onTick(1_950L, "song|0", stalled = true))
            .isEqualTo(PrepareStallAction.Recover)
    }

    @Test
    fun `the shipped deadline stays above every internal resolve budget`() {
        // 30s total resolve cap and 35s recovery resolve cap live in
        // MusicPlayer: a start still inside them is slow, not stalled.
        assertThat(PrepareStallWatchdog.STALL_TIMEOUT_MS).isGreaterThan(35_000L)
        assertThat(PrepareStallWatchdog.MAX_RECOVERIES).isEqualTo(1)
    }
}

package app.tunvio.playback

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Pins the mid-track buffering-stall decisions: a song that already
 * played and then sits BUFFERING with position and buffer both frozen
 * must recover once instead of waiting minutes for the load-retry policy
 * to surface an error — while a slow network whose buffer is still
 * growing must never be interrupted.
 */
class BufferingStallWatchdogTest {

    private fun watchdog(timeoutMs: Long = 1_000L) =
        BufferingStallWatchdog(stallTimeoutMs = timeoutMs)

    private fun tick(
        watchdog: BufferingStallWatchdog,
        nowMs: Long,
        key: String? = "song|0",
        stalled: Boolean = true,
        positionMs: Long = 60_000L,
        bufferedMs: Long = 60_000L,
    ) = watchdog.onTick(nowMs, key, stalled, positionMs, bufferedMs)

    @Test
    fun `no monitored buffering never acts`() {
        val watchdog = watchdog()
        assertThat(tick(watchdog, 0L, key = null)).isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 60_000L, stalled = false)).isEqualTo(BufferingStallAction.Wait)
    }

    @Test
    fun `a freeze inside the deadline is left alone`() {
        val watchdog = watchdog()
        assertThat(tick(watchdog, 0L)).isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 999L)).isEqualTo(BufferingStallAction.Wait)
    }

    @Test
    fun `a frozen position and buffer recovers once at the deadline`() {
        val watchdog = watchdog()
        tick(watchdog, 0L)
        assertThat(tick(watchdog, 1_000L)).isEqualTo(BufferingStallAction.Recover)
        // Latched: the same wedge must not re-trigger recovery in a loop
        // while the keep-alive loop owns the window.
        assertThat(tick(watchdog, 5_000L)).isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 60_000L)).isEqualTo(BufferingStallAction.Wait)
    }

    @Test
    fun `a growing buffer is a slow network and resets the window`() {
        val watchdog = watchdog()
        tick(watchdog, 0L, bufferedMs = 60_000L)
        // Bytes keep arriving, just slowly: never recover.
        assertThat(tick(watchdog, 900L, bufferedMs = 61_000L))
            .isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 1_800L, bufferedMs = 62_000L))
            .isEqualTo(BufferingStallAction.Wait)
        // Growth stops: the deadline runs from the last progress.
        assertThat(tick(watchdog, 2_799L, bufferedMs = 62_000L))
            .isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 2_800L, bufferedMs = 62_000L))
            .isEqualTo(BufferingStallAction.Recover)
    }

    @Test
    fun `position movement resets the window`() {
        val watchdog = watchdog()
        tick(watchdog, 0L, positionMs = 60_000L, bufferedMs = 90_000L)
        assertThat(tick(watchdog, 900L, positionMs = 60_500L, bufferedMs = 90_000L))
            .isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 1_899L, positionMs = 60_500L, bufferedMs = 90_000L))
            .isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 1_900L, positionMs = 60_500L, bufferedMs = 90_000L))
            .isEqualTo(BufferingStallAction.Recover)
    }

    @Test
    fun `genuine progress past a recovered stall earns a fresh recovery`() {
        val watchdog = watchdog()
        tick(watchdog, 0L)
        assertThat(tick(watchdog, 1_000L)).isEqualTo(BufferingStallAction.Recover)
        // Playback resumed and moved well past the stall point, then
        // wedged again later in the same track.
        assertThat(tick(watchdog, 2_000L, positionMs = 70_000L, bufferedMs = 70_000L))
            .isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 2_999L, positionMs = 70_000L, bufferedMs = 70_000L))
            .isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 3_000L, positionMs = 70_000L, bufferedMs = 70_000L))
            .isEqualTo(BufferingStallAction.Recover)
    }

    @Test
    fun `a new item and a cleared stall both start fresh`() {
        val watchdog = watchdog()
        tick(watchdog, 0L)
        assertThat(tick(watchdog, 1_000L)).isEqualTo(BufferingStallAction.Recover)
        assertThat(tick(watchdog, 1_100L, key = "next|1")).isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 2_100L, key = "next|1")).isEqualTo(BufferingStallAction.Recover)
        // Buffering ended (playing again): the window clears entirely.
        assertThat(tick(watchdog, 2_200L, key = "next|1", stalled = false))
            .isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 2_300L, key = "next|1")).isEqualTo(BufferingStallAction.Wait)
        assertThat(tick(watchdog, 3_300L, key = "next|1")).isEqualTo(BufferingStallAction.Recover)
    }

    @Test
    fun `the shipped deadline matches one chunk call timeout`() {
        // 20s is the media client's whole-call cap in MusicPlayer: zero
        // bytes for that long is a hung loader, and recovery must land
        // well before the load-retry policy's ~2 minute error.
        assertThat(BufferingStallWatchdog.STALL_TIMEOUT_MS).isEqualTo(20_000L)
    }
}

package app.tunvio.ui.screens.autopicks

import androidx.lifecycle.ViewModel
import app.tunvio.data.autopicks.AutoPicksSessionManager
import app.tunvio.data.autopicks.AutoPicksState
import app.tunvio.playback.MusicPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/**
 * Thin bridge over [AutoPicksSessionManager]: the session outlives this
 * screen (leaving it keeps the radio playing), so all state and logic
 * live in the singleton manager, not here.
 */
@HiltViewModel
class AutoPicksViewModel @Inject constructor(
    private val sessionManager: AutoPicksSessionManager,
    val player: MusicPlayer,
) : ViewModel() {

    val state: StateFlow<AutoPicksState> = sessionManager.state

    /** Warm the TTS engine while the user reads the Auto Picks screen
     *  so the first DJ intro is spoken, not text-only. Called from the
     *  screen, not init: the Home/Library entry card shares this
     *  ViewModel type and must not spin up TTS just by composing. */
    fun prepareVoice() = sessionManager.prepareVoice()

    /** Jumps to a track inside the current segment; the session
     *  observer treats in-segment jumps as normal playback. */
    fun playSegmentTrack(track: app.tunvio.playback.PlayableTrack) {
        val key = app.tunvio.data.autopicks.autoPicksKey(track.title, track.artist)
        val index = player.state.value.queue.indexOfFirst {
            app.tunvio.data.autopicks.autoPicksKey(it.title, it.artist) == key
        }
        if (index >= 0) player.seekToQueueItem(index)
    }

    fun start() = sessionManager.start()
    fun switchItUp() = sessionManager.switchItUp()
    fun endSession() = sessionManager.endSession()
    fun setVoiceEnabled(enabled: Boolean) = sessionManager.setVoiceEnabled(enabled)
}

package app.tunvio.data.backend

import android.util.Log
import app.tunvio.playback.MediaType
import app.tunvio.playback.MusicPlayer
import app.tunvio.playback.MusicPlayerState
import app.tunvio.playback.PlayableTrack
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Turns [MusicPlayer] state into listening events for the Tunvio
 * backend, scored by [ListeningTracker]: play / complete (≥90%) /
 * skip, with ONLY {type, trackTitle, artist, durationSec} on the wire.
 *
 * The reporter is a pure observer in the same mould as
 * [app.tunvio.data.presence.DiscordPresenceManager]: it reads state
 * the player already publishes and hands events to
 * [TunvioBackendClient], which is fire-and-forget. Nothing here calls
 * back into the player, blocks, or throws — stats can fail in every
 * way imaginable and playback will never notice. Podcast episodes are
 * not reported: the backend's stats are music stats ("most listened"
 * on the website), and an hour-long episode is not a song play.
 *
 * Starting it also retries a pending guest registration (a name given
 * while offline registers on a later launch) and sends the
 * once-per-session heartbeat once credentials exist.
 */
@Singleton
class ListeningReporter @Inject constructor(
    private val musicPlayer: MusicPlayer,
    private val backend: TunvioBackendClient,
    private val applicationScope: CoroutineScope,
) {
    private var observer: Job? = null
    private var started = false
    private var heartbeatSent = false
    private val tracker = ListeningTracker()

    @Synchronized
    fun start() {
        if (started) return
        started = true
        applicationScope.launch(Dispatchers.Default) {
            if (backend.ensureRegistered() && !heartbeatSent) {
                heartbeatSent = true
                backend.heartbeat()
            }
        }
        observer = applicationScope.launch(Dispatchers.Default) {
            try {
                musicPlayer.state.collect { state ->
                    val events = tracker.onSnapshot(state.toSnapshot())
                    for (event in events) {
                        backend.reportEvent(event.type, event.trackTitle, event.artist, event.durationSec)
                    }
                    // A name given mid-session (the guest prompt) registers
                    // through reportEvent above; piggyback the session
                    // heartbeat on the first event batch after that.
                    if (events.isNotEmpty() && !heartbeatSent) {
                        heartbeatSent = true
                        if (backend.ensureRegistered()) {
                            backend.heartbeat()
                        } else {
                            heartbeatSent = false
                        }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                Log.e(TAG, "Listening reporter stopped", error)
            }
        }
    }

    private fun MusicPlayerState.toSnapshot(): TrackSnapshot {
        val track = current
        return TrackSnapshot(
            key = track?.backendKey(),
            title = track?.title.orEmpty(),
            artist = track?.artist.orEmpty(),
            positionMs = positionMs,
            durationMs = when {
                durationMs > 0L -> durationMs
                track?.durationMs != null && track.durationMs > 0L -> track.durationMs
                else -> 0L
            },
            isPlaying = isPlaying,
        )
    }

    /** Stable per-track identity; null for anything that isn't a song. */
    private fun PlayableTrack.backendKey(): String? {
        if (mediaType != MediaType.SONG) return null
        val id = videoId?.takeIf { it.isNotBlank() }
            ?: internalTrackId?.takeIf { it.isNotBlank() }
        return id ?: "meta:${title.trim().lowercase()}|${artist.trim().lowercase()}"
    }

    private companion object {
        const val TAG = "ListeningReporter"
    }
}

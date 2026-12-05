package app.tunvio.data.playlist

import app.tunvio.playback.PlayableTrack
import app.tunvio.playback.toGeneratedTrack
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow

/**
 * The player's heart: a like lands in the local Liked Songs playlist and
 * nowhere else. Shared by the in-app player and the playback service, so a
 * heart on an external controller (the OriginOS music card) does exactly
 * what the in-app heart does.
 */
@Singleton
class TrackLikeController @Inject constructor(
    private val likedSongsManager: LikedSongsManager,
) {
    val likedTrackKeys: StateFlow<Set<String>> get() = likedSongsManager.likedTrackKeys

    fun isLiked(track: PlayableTrack, likedKeys: Set<String> = likedTrackKeys.value): Boolean =
        track.toGeneratedTrack().key in likedKeys

    /** Throws when Liked Songs could not be updated. */
    suspend fun toggle(track: PlayableTrack): LikeChange {
        val liked = likedSongsManager.toggle(track.toGeneratedTrack())
        return LikeChange(liked = liked)
    }

    /** Idempotent like for artwork double-tap: it never unlikes. */
    suspend fun like(track: PlayableTrack): LikeChange {
        likedSongsManager.like(track.toGeneratedTrack())
        return LikeChange(liked = true)
    }
}

data class LikeChange(val liked: Boolean)

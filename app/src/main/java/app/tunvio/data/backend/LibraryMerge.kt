package app.tunvio.data.backend

import app.tunvio.data.generate.normalizeTrackText

/**
 * Deterministic merge rules for the library restore (v1.17.0): how the
 * server's copy of the library (GET /api/library) combines with what is
 * already on this device. Pure functions over the sync wire shapes so
 * the rules are unit-testable without Room or the network.
 *
 * The one inviolable rule: **a local item is never deleted because the
 * server lacks it.** The server copy can only ADD. (The reverse
 * direction — a fresh install's empty local state replacing a rich
 * server library — is what the hydration gate in [LibrarySyncManager]
 * exists to prevent.)
 */
object LibraryMerge {

    /**
     * Identity of one track for merging: its YouTube video id when it
     * has one; otherwise its normalised title|artist (local files and
     * unpinned rows sync with a blank video id, and two of those must
     * still recognise each other).
     */
    fun trackKey(track: BackendPayloads.SyncTrack): String =
        if (track.videoId.isNotBlank()) {
            "id:${track.videoId.trim()}"
        } else {
            "ta:${track.title.normalizeTrackText()}|${track.artist.normalizeTrackText()}".lowercase()
        }

    /**
     * Union of two track lists: every local track in local order first,
     * then the server-only tracks appended in server order. Duplicates
     * (by [trackKey]) collapse to their first occurrence.
     */
    fun mergeTracks(
        local: List<BackendPayloads.SyncTrack>,
        server: List<BackendPayloads.SyncTrack>,
    ): List<BackendPayloads.SyncTrack> {
        val seen = HashSet<String>()
        val merged = ArrayList<BackendPayloads.SyncTrack>(local.size + server.size)
        for (track in local) {
            if (seen.add(trackKey(track))) merged.add(track)
        }
        for (track in server) {
            if (seen.add(trackKey(track))) merged.add(track)
        }
        return merged
    }

    /** The liked set merges exactly like a playlist's tracks. */
    fun mergeLikes(
        local: List<BackendPayloads.SyncTrack>,
        server: List<BackendPayloads.SyncTrack>,
    ): List<BackendPayloads.SyncTrack> = mergeTracks(local, server)
}

/**
 * The wipe-protection gate (v1.17.0), as pure decisions so they can be
 * pinned by tests: full-replace pushes may only run once this install
 * has completed a successful library pull **for the identity it would
 * push as**. Before that, a push — above all an EMPTY one from a fresh
 * install whose user just signed in — could erase the server library
 * the pull exists to restore.
 */
object HydrationGate {

    /** True when a successful pull has completed for [effectiveUserId]. */
    fun isHydrated(hydratedForUserId: String?, effectiveUserId: String?): Boolean =
        !effectiveUserId.isNullOrBlank() && hydratedForUserId == effectiveUserId

    /** A full-replace push is allowed only once hydrated. */
    fun mayPush(hydratedForUserId: String?, effectiveUserId: String?): Boolean =
        isHydrated(hydratedForUserId, effectiveUserId)

    /**
     * The in-memory identical-payload guards are only meaningful for
     * the identity they were recorded under; when the effective user id
     * changes (sign-in, sign-out, guest registration completing) they
     * must be reset, or the new identity's first sync could be wrongly
     * skipped as "unchanged".
     */
    fun guardsAreStale(guardUserId: String?, effectiveUserId: String?): Boolean =
        guardUserId != effectiveUserId
}

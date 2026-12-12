package app.tunvio.data.backend

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One-slot mailbox for a shared-playlist deep link
 * (https://tunvio-backend.vercel.app/p/<token>) arriving through
 * MainActivity. The activity offers the token here and routes to the
 * main shell; MainShell switches to the Library tab while a token is
 * pending, and the Library screen consumes it and opens the import
 * dialog prefilled. StateFlow (not a one-shot event) so a cold start
 * works: the token is still sitting here when the Library first
 * composes, however long onboarding took. In-memory only — a process
 * death drops a not-yet-acted-on link rather than resurfacing it days
 * later.
 */
@Singleton
class SharedPlaylistImportRequests @Inject constructor() {
    private val _pendingToken = MutableStateFlow<String?>(null)
    val pendingToken: StateFlow<String?> = _pendingToken.asStateFlow()

    /** Parks [token] for the Library. Shape-checked: only a real
     *  share token is ever parked. A second link replaces the first. */
    fun offer(token: String) {
        if (PlaylistShareLink.isValidToken(token)) {
            _pendingToken.value = token
        }
    }

    /** Takes the pending token, clearing the slot. Null when empty. */
    fun consume(): String? {
        val token = _pendingToken.value
        _pendingToken.value = null
        return token
    }
}

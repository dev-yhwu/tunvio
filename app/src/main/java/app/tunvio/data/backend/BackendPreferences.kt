package app.tunvio.data.backend

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.tunvio.data.local.readSafely
import app.tunvio.data.local.recoverPreferences
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Snapshot of everything the app persists about its backend identity. */
data class BackendAccount(
    /** The display name the user chose as a guest. Null until asked. */
    val guestName: String? = null,
    /** Backend-issued GUEST user id. Null until /api/guest succeeds. */
    val userId: String? = null,
    /** Backend-issued GUEST bearer token. Never logged, never shared. */
    val token: String? = null,
    /** True once the in-app "what should we call you?" prompt was answered
     *  or skipped, so existing installs are asked exactly once. */
    val namePromptDone: Boolean = false,
    /** Tunvio account user id (signup/login). Null while signed out. */
    val accountUserId: String? = null,
    /** Tunvio account session token. Survives app updates and restarts;
     *  login rotates it server-side, a password reset revokes it. */
    val accountToken: String? = null,
    /** Tunvio account username (normalised). Null while signed out. */
    val accountUsername: String? = null,
    /** Last account username used on this device — kept across sign-outs
     *  and token drops so the sign-in form can prefill it. */
    val lastAccountUsername: String? = null,
) {
    /** The identity the backend calls act as: the Tunvio account while
     *  signed in, the guest registration otherwise. */
    val effectiveUserId: String? get() = accountUserId ?: userId
    val effectiveToken: String? get() = accountToken ?: token

    val isRegistered: Boolean
        get() = !effectiveUserId.isNullOrBlank() && !effectiveToken.isNullOrBlank()

    /** True while a Tunvio account session is held. */
    val isAccountSignedIn: Boolean
        get() = !accountUsername.isNullOrBlank() && !accountToken.isNullOrBlank()
}

/**
 * The fork's identity with the Tunvio backend (guest registry + listening
 * stats at tunvio-backend.vercel.app). Stored in the same preferences
 * DataStore as every other feature's prefs, under `backend_*` keys.
 *
 * Deliberately separate from [app.tunvio.data.local.SessionPreferences]:
 * that file is the Last.fm session and clearing it (Settings → Clear
 * Session / log out) must not silently orphan the backend identity or
 * re-trigger the guest-name prompt.
 */
@Singleton
class BackendPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val GUEST_NAME = stringPreferencesKey("backend_guest_name")
        val USER_ID = stringPreferencesKey("backend_user_id")
        val TOKEN = stringPreferencesKey("backend_token")
        val NAME_PROMPT_DONE = booleanPreferencesKey("backend_name_prompt_done")
        val SHARE_TOKENS = stringPreferencesKey("backend_share_tokens")
        val ACCOUNT_USER_ID = stringPreferencesKey("backend_account_user_id")
        val ACCOUNT_TOKEN = stringPreferencesKey("backend_account_token")
        val ACCOUNT_USERNAME = stringPreferencesKey("backend_account_username")
        val LAST_ACCOUNT_USERNAME = stringPreferencesKey("backend_last_account_username")
        val LIBRARY_HYDRATED_FOR_USER_ID = stringPreferencesKey("backend_library_hydrated_for_user_id")
        val HISTORY_HYDRATED_FOR_USER_ID = stringPreferencesKey("backend_history_hydrated_for_user_id")
    }

    /**
     * Playlist share tokens handed back by /api/sync/playlists, keyed by
     * the playlist id string the sync payload sent. Empty until the
     * backend returns tokens; the playlist screen only shows share UI
     * for playlists present here.
     */
    val shareTokens: Flow<Map<String, String>> = dataStore.data
        .recoverPreferences("BackendPreferences")
        .map { prefs ->
            val raw = prefs.readSafely(Keys.SHARE_TOKENS)?.takeIf { it.isNotBlank() }
                ?: return@map emptyMap()
            runCatching {
                val json = org.json.JSONObject(raw)
                buildMap {
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val id = keys.next()
                        val token = json.optString(id)
                        if (token.isNotBlank()) put(id, token)
                    }
                }
            }.getOrDefault(emptyMap())
        }

    suspend fun saveShareTokens(tokens: Map<String, String>) {
        if (tokens.isEmpty()) return
        val json = org.json.JSONObject()
        tokens.forEach { (id, token) -> json.put(id, token) }
        dataStore.edit { it[Keys.SHARE_TOKENS] = json.toString() }
    }

    val account: Flow<BackendAccount> = dataStore.data
        .recoverPreferences("BackendPreferences")
        .map { prefs ->
            BackendAccount(
                guestName = prefs.readSafely(Keys.GUEST_NAME)?.takeIf { it.isNotBlank() },
                userId = prefs.readSafely(Keys.USER_ID)?.takeIf { it.isNotBlank() },
                token = prefs.readSafely(Keys.TOKEN)?.takeIf { it.isNotBlank() },
                namePromptDone = prefs.readSafely(Keys.NAME_PROMPT_DONE) ?: false,
                accountUserId = prefs.readSafely(Keys.ACCOUNT_USER_ID)?.takeIf { it.isNotBlank() },
                accountToken = prefs.readSafely(Keys.ACCOUNT_TOKEN)?.takeIf { it.isNotBlank() },
                accountUsername = prefs.readSafely(Keys.ACCOUNT_USERNAME)?.takeIf { it.isNotBlank() },
                lastAccountUsername = prefs.readSafely(Keys.LAST_ACCOUNT_USERNAME)?.takeIf { it.isNotBlank() },
            )
        }

    /** One-shot read for the reporter/client hot paths. */
    suspend fun current(): BackendAccount = account.first()

    suspend fun saveGuestName(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        dataStore.edit {
            it[Keys.GUEST_NAME] = trimmed
            it[Keys.NAME_PROMPT_DONE] = true
        }
    }

    suspend fun markNamePromptDone() {
        dataStore.edit { it[Keys.NAME_PROMPT_DONE] = true }
    }

    suspend fun saveCredentials(userId: String, token: String) {
        dataStore.edit {
            it[Keys.USER_ID] = userId
            it[Keys.TOKEN] = token
        }
    }

    /**
     * Stores a Tunvio account session from signup/login. The guest
     * registration is deliberately kept untouched underneath: signing
     * out (or a dropped token) falls straight back to it.
     */
    suspend fun saveAccountSession(userId: String, token: String, username: String) {
        dataStore.edit {
            it[Keys.ACCOUNT_USER_ID] = userId
            it[Keys.ACCOUNT_TOKEN] = token
            it[Keys.ACCOUNT_USERNAME] = username
            it[Keys.LAST_ACCOUNT_USERNAME] = username
        }
    }

    /**
     * Drops the Tunvio account session only — guest credentials, the
     * guest name and local library data are NOT touched, and the last
     * username is kept for the sign-in form's prefill.
     */
    suspend fun clearAccountSession() {
        dataStore.edit {
            it.remove(Keys.ACCOUNT_USER_ID)
            it.remove(Keys.ACCOUNT_TOKEN)
            it.remove(Keys.ACCOUNT_USERNAME)
        }
    }

    /**
     * The effective user id this install has already pulled the server
     * library for (see LibrarySyncManager.restoreIfNeeded), or null when
     * no successful pull has happened yet. The sync's wipe gate compares
     * this against the CURRENT effective user id: a new sign-in (or a
     * fresh install) must pull before it may push.
     */
    suspend fun libraryHydratedForUserId(): String? =
        dataStore.data.recoverPreferences("BackendPreferences").first()[Keys.LIBRARY_HYDRATED_FOR_USER_ID]?.takeIf { it.isNotBlank() }

    suspend fun setLibraryHydratedForUserId(userId: String) {
        dataStore.edit { it[Keys.LIBRARY_HYDRATED_FOR_USER_ID] = userId }
    }

    /**
     * The history restore's own hydration marker (v1.19.0), kept
     * separate from the library one: the two pulls succeed or fail
     * independently (an install hydrated under v1.17.0 has the library
     * marker but must still pull its history once), and neither one's
     * failure may re-trigger or block the other.
     */
    suspend fun historyHydratedForUserId(): String? =
        dataStore.data.recoverPreferences("BackendPreferences").first()[Keys.HISTORY_HYDRATED_FOR_USER_ID]?.takeIf { it.isNotBlank() }

    suspend fun setHistoryHydratedForUserId(userId: String) {
        dataStore.edit { it[Keys.HISTORY_HYDRATED_FOR_USER_ID] = userId }
    }
}

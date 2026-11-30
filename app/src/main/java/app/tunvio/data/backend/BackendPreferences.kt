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
    /** Backend-issued user id. Null until /api/guest succeeds. */
    val userId: String? = null,
    /** Backend-issued bearer token. Never logged, never shared. */
    val token: String? = null,
    /** True once the in-app "what should we call you?" prompt was answered
     *  or skipped, so existing installs are asked exactly once. */
    val namePromptDone: Boolean = false,
) {
    val isRegistered: Boolean get() = !userId.isNullOrBlank() && !token.isNullOrBlank()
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
}

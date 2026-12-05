package app.tunvio.data.backup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The backup credential deny-list (review finding S1, fixed v1.17.0):
 * every credential key the app holds must be refused by BOTH the
 * export filter and the import filter — they share this one
 * predicate, so pinning it pins both.
 */
class BackupSensitiveKeysTest {

    @Test
    fun tunvioBackendSessionKeysAreDenied() {
        // The v1.13.0 leak: these rode out in every exported backup.
        assertTrue(BackupSensitiveKeys.isSensitive("backend_token"))
        assertTrue(BackupSensitiveKeys.isSensitive("backend_account_token"))
        assertTrue(BackupSensitiveKeys.isSensitive("backend_account_user_id"))
        assertTrue(BackupSensitiveKeys.isSensitive("backend_user_id"))
        assertTrue(BackupSensitiveKeys.isSensitive("backend_share_tokens"))
    }

    @Test
    fun legacyCredentialKeysAreDenied() {
        assertTrue(BackupSensitiveKeys.isSensitive("ytm_cookies"))
        assertTrue(BackupSensitiveKeys.isSensitive("lw_apikey"))
        assertTrue(BackupSensitiveKeys.isSensitive("lw_apisecret"))
        assertTrue(BackupSensitiveKeys.isSensitive("lw_sessionkey"))
        assertTrue(BackupSensitiveKeys.isSensitive("lw_addon_url"))
    }

    @Test
    fun spotifyTokensAreDenied() {
        assertTrue(BackupSensitiveKeys.isSensitive("spotify_client_token"))
        assertTrue(BackupSensitiveKeys.isSensitive("spotify_personal_token"))
    }

    @Test
    fun futureCredentialKeysAreDeniedByPattern() {
        // The safety net: a credential key added tomorrow is denied by
        // default instead of leaking by omission.
        assertTrue(BackupSensitiveKeys.isSensitive("backend_refresh_token"))
        assertTrue(BackupSensitiveKeys.isSensitive("account_password_hash"))
        assertTrue(BackupSensitiveKeys.isSensitive("oauth_session_id"))
        assertTrue(BackupSensitiveKeys.isSensitive("some_api_secret"))
        assertTrue(BackupSensitiveKeys.isSensitive("tracking_cookie_consent_id"))
    }

    @Test
    fun ordinaryPreferencesAreNotDenied() {
        assertFalse(BackupSensitiveKeys.isSensitive("backend_guest_name"))
        assertFalse(BackupSensitiveKeys.isSensitive("backend_name_prompt_done"))
        assertFalse(BackupSensitiveKeys.isSensitive("backend_library_hydrated_for_user_id"))
        assertFalse(BackupSensitiveKeys.isSensitive("lw_home_background_uri"))
        assertFalse(BackupSensitiveKeys.isSensitive("lw_liquidGlass"))
        assertFalse(BackupSensitiveKeys.isSensitive("taste_pick_artists"))
        assertFalse(BackupSensitiveKeys.isSensitive("taste_pick_done"))
        assertFalse(BackupSensitiveKeys.isSensitive("lw_username"))
    }
}

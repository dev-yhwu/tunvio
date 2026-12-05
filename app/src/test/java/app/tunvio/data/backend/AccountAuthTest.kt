package app.tunvio.data.backend

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the app-side half of the auth-endpoint contract: the client
 * validation mirrors the backend's validators (tunvio-backend
 * src/security.js), the wire payloads carry exactly the fields each
 * endpoint accepts, and every backend error code maps to the intended
 * plain-words failure.
 */
class AccountAuthTest {

    // --- validation: usernames ---

    @Test
    fun usernameAcceptsBackendLegalForms() {
        assertNull(AccountValidation.usernameError("anmol"))
        assertNull(AccountValidation.usernameError("yhwu_dev"))
        assertNull(AccountValidation.usernameError("ABC123"))
        assertNull(AccountValidation.usernameError("  padded_name  "))
        assertNull(AccountValidation.usernameError("a".repeat(20)))
        assertNull(AccountValidation.usernameError("abc"))
    }

    @Test
    fun usernameRejectsWhatTheBackendRejects() {
        assertTrue(AccountValidation.usernameError("") != null)
        assertTrue(AccountValidation.usernameError("ab") != null)
        assertTrue(AccountValidation.usernameError("a".repeat(21)) != null)
        assertTrue(AccountValidation.usernameError("has space") != null)
        assertTrue(AccountValidation.usernameError("dash-name") != null)
        assertTrue(AccountValidation.usernameError("dot.name") != null)
    }

    // --- validation: emails ---

    @Test
    fun emailAcceptsBasicAddresses() {
        assertNull(AccountValidation.emailError("dev.yhwu@gmail.com"))
        assertNull(AccountValidation.emailError("  a@b.co  "))
    }

    @Test
    fun emailRejectsMalformedAddresses() {
        assertTrue(AccountValidation.emailError("") != null)
        assertTrue(AccountValidation.emailError("not-an-email") != null)
        assertTrue(AccountValidation.emailError("missing@dot") != null)
        assertTrue(AccountValidation.emailError("two@@x.com") != null)
        assertTrue(AccountValidation.emailError("space in@x.com") != null)
    }

    // --- validation: passwords + codes ---

    @Test
    fun passwordBoundsMatchTheBackend() {
        assertTrue(AccountValidation.passwordError("") != null)
        assertTrue(AccountValidation.passwordError("12345") != null)
        assertNull(AccountValidation.passwordError("123456"))
        assertNull(AccountValidation.passwordError("x".repeat(128)))
        assertTrue(AccountValidation.passwordError("x".repeat(129)) != null)
    }

    @Test
    fun resetCodeMustBeSixDigits() {
        assertNull(AccountValidation.codeError("012345"))
        assertTrue(AccountValidation.codeError("") != null)
        assertTrue(AccountValidation.codeError("12345") != null)
        assertTrue(AccountValidation.codeError("1234567") != null)
        assertTrue(AccountValidation.codeError("12a456") != null)
    }

    @Test
    fun normalisationMatchesTheBackend() {
        assertEquals("anmol", AccountValidation.normalizeUsername("  Anmol "))
        assertEquals("dev.yhwu@gmail.com", AccountValidation.normalizeEmail(" Dev.Yhwu@Gmail.COM "))
    }

    // --- wire payloads ---

    @Test
    fun signUpJsonCarriesExactlyTheThreeFields() {
        val json = JSONObject(BackendPayloads.signUpJson("anmol", "a@b.co", "secret1"))
        assertEquals(3, json.length())
        assertEquals("anmol", json.getString("username"))
        assertEquals("a@b.co", json.getString("email"))
        assertEquals("secret1", json.getString("password"))
    }

    @Test
    fun signInJsonCarriesExactlyTheTwoFields() {
        val json = JSONObject(BackendPayloads.signInJson("anmol", "secret1"))
        assertEquals(2, json.length())
        assertEquals("anmol", json.getString("username"))
        assertEquals("secret1", json.getString("password"))
    }

    @Test
    fun forgotJsonCarriesOnlyTheEmail() {
        val json = JSONObject(BackendPayloads.forgotJson("a@b.co"))
        assertEquals(1, json.length())
        assertEquals("a@b.co", json.getString("email"))
    }

    @Test
    fun resetJsonCarriesEmailCodeAndNewPassword() {
        val json = JSONObject(BackendPayloads.resetJson("a@b.co", "012345", "newpass1"))
        assertEquals(3, json.length())
        assertEquals("a@b.co", json.getString("email"))
        assertEquals("012345", json.getString("code"))
        assertEquals("newpass1", json.getString("newPassword"))
    }

    // --- error mapping ---

    @Test
    fun notReadyWinsOn503AndOnTheCode() {
        assertEquals(AccountError.NOT_READY, AccountErrors.fromResponse(503, "accounts_not_ready"))
        assertEquals(AccountError.NOT_READY, AccountErrors.fromResponse(503, null))
        assertEquals(AccountError.NOT_READY, AccountErrors.fromResponse(500, "accounts_not_ready"))
    }

    @Test
    fun credentialFailuresMapOn401() {
        assertEquals(AccountError.INVALID_CREDENTIALS, AccountErrors.fromResponse(401, "invalid_credentials"))
        assertEquals(AccountError.INVALID_CREDENTIALS, AccountErrors.fromResponse(401, null))
    }

    @Test
    fun conflictAndValidationCodesMapByName() {
        assertEquals(AccountError.USERNAME_TAKEN, AccountErrors.fromResponse(409, "username_taken"))
        assertEquals(AccountError.EMAIL_TAKEN, AccountErrors.fromResponse(409, "email_taken"))
        assertEquals(AccountError.INVALID_USERNAME, AccountErrors.fromResponse(400, "invalid_username"))
        assertEquals(AccountError.INVALID_EMAIL, AccountErrors.fromResponse(400, "invalid_email"))
        assertEquals(AccountError.INVALID_PASSWORD, AccountErrors.fromResponse(400, "invalid_password"))
        assertEquals(AccountError.INVALID_CODE, AccountErrors.fromResponse(400, "invalid_code"))
    }

    @Test
    fun rateLimitAndUnknownFallbacks() {
        assertEquals(AccountError.RATE_LIMITED, AccountErrors.fromResponse(429, "too many tries"))
        assertEquals(AccountError.UNKNOWN, AccountErrors.fromResponse(500, null))
        assertEquals(AccountError.UNKNOWN, AccountErrors.fromResponse(400, "something_new"))
    }

    // --- identity resolution on the stored snapshot ---

    @Test
    fun accountSessionOverridesTheGuestIdentity() {
        val signedIn = BackendAccount(
            userId = "guest-id",
            token = "guest-token",
            accountUserId = "account-id",
            accountToken = "account-token",
            accountUsername = "anmol",
        )
        assertEquals("account-id", signedIn.effectiveUserId)
        assertEquals("account-token", signedIn.effectiveToken)
        assertTrue(signedIn.isRegistered)
        assertTrue(signedIn.isAccountSignedIn)
    }

    @Test
    fun guestOnlySnapshotStaysGuest() {
        val guest = BackendAccount(userId = "guest-id", token = "guest-token")
        assertEquals("guest-id", guest.effectiveUserId)
        assertEquals("guest-token", guest.effectiveToken)
        assertTrue(guest.isRegistered)
        assertFalse(guest.isAccountSignedIn)
    }

    @Test
    fun accountUsernameWithoutTokenIsNotSignedIn() {
        val half = BackendAccount(accountUsername = "anmol")
        assertFalse(half.isAccountSignedIn)
        assertFalse(half.isRegistered)
    }

    @Test
    fun googleSignInStaysUnconfiguredInThisBuild() {
        assertTrue(GOOGLE_WEB_CLIENT_ID.isBlank())
    }
}

package app.tunvio.data.backend

/**
 * Tunvio's OWN accounts (the backend auth endpoints) — the pure half: the
 * client-side validation rules, the wire-error → plain-words mapping,
 * and the config constant for the (not yet configured) Google button.
 *
 * Nothing here knows about YouTube. The account is a Tunvio-backend
 * identity used ONLY for the library sync (likes/playlists) and the
 * admin/stats registry; playback never reads any of it and stays
 * anonymous exactly as before.
 *
 * The validation rules mirror the backend's validators
 * (tunvio-backend src/security.js) so the app can complain before a
 * round trip; the backend stays the authority and its error codes are
 * mapped by [AccountErrors] when they come back anyway.
 */

/**
 * Google sign-in for TUNVIO accounts rides on a Google Cloud OAuth web
 * client id. Until the project owner creates one, this stays empty and
 * the Google buttons in the account screens answer honestly ("isn't
 * set up yet") instead of pretending. Mirrors how the sibling app
 * gates the same button on one constant.
 */
const val GOOGLE_WEB_CLIENT_ID = ""

/** A live Tunvio account session, as issued by signup/login. */
data class AccountSession(
    val userId: String,
    val token: String,
    val username: String,
)

/** Outcome of one auth call: either a value or one plain error. */
sealed interface AccountCallResult<out T> {
    data class Success<T>(val value: T) : AccountCallResult<T>
    data class Failure(val error: AccountError) : AccountCallResult<Nothing>
}

/** Every way an account call can fail, each with its plain-words text. */
enum class AccountError(val message: String) {
    NOT_READY("Accounts aren't live yet — you can keep using the app as a guest."),
    INVALID_CREDENTIALS("That username or password doesn't match. Try again."),
    USERNAME_TAKEN("That username is taken — try another one."),
    EMAIL_TAKEN("That email already has an account — try signing in instead."),
    INVALID_USERNAME("Usernames are 3–20 characters: letters, numbers and underscores only."),
    INVALID_EMAIL("That email doesn't look right."),
    INVALID_PASSWORD("Passwords need to be 6–128 characters."),
    INVALID_CODE("That code isn't right, or it has expired. Codes last 15 minutes."),
    RATE_LIMITED("Too many tries — wait a bit and try again."),
    NETWORK("Couldn't reach the server. Check your connection and try again."),
    UNKNOWN("Something went wrong. Try again."),
}

/** Maps an HTTP status + the backend's `{error:"<code>"}` body to an [AccountError]. */
object AccountErrors {
    fun fromResponse(statusCode: Int, errorCode: String?): AccountError = when {
        statusCode == 503 || errorCode == "accounts_not_ready" -> AccountError.NOT_READY
        statusCode == 401 || errorCode == "invalid_credentials" -> AccountError.INVALID_CREDENTIALS
        statusCode == 429 -> AccountError.RATE_LIMITED
        errorCode == "username_taken" -> AccountError.USERNAME_TAKEN
        errorCode == "email_taken" -> AccountError.EMAIL_TAKEN
        errorCode == "invalid_username" -> AccountError.INVALID_USERNAME
        errorCode == "invalid_email" -> AccountError.INVALID_EMAIL
        errorCode == "invalid_password" -> AccountError.INVALID_PASSWORD
        errorCode == "invalid_code" -> AccountError.INVALID_CODE
        else -> AccountError.UNKNOWN
    }
}

/**
 * Client-side mirrors of the backend validators. Each returns a
 * plain-words problem, or null when the value would pass. Username and
 * email are validated in the form the backend normalises to (trimmed;
 * case-insensitive), passwords exactly as typed.
 */
object AccountValidation {
    private val USERNAME_RE = Regex("^[A-Za-z0-9_]{3,20}$")
    private val EMAIL_RE = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

    fun usernameError(username: String): String? {
        val trimmed = username.trim()
        return when {
            trimmed.isEmpty() -> "Enter a username."
            trimmed.length < 3 -> "Usernames are at least 3 characters."
            trimmed.length > 20 -> "Usernames are at most 20 characters."
            !USERNAME_RE.matches(trimmed) ->
                "Letters, numbers and underscores only — no spaces."
            else -> null
        }
    }

    fun emailError(email: String): String? {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> "Enter your email."
            trimmed.length > 254 || !EMAIL_RE.matches(trimmed) ->
                "Enter a valid email address."
            else -> null
        }
    }

    fun passwordError(password: String): String? = when {
        password.isEmpty() -> "Enter a password."
        password.length < 6 -> "Passwords are at least 6 characters."
        password.length > 128 -> "Passwords are at most 128 characters."
        else -> null
    }

    fun codeError(code: String): String? {
        val trimmed = code.trim()
        return when {
            trimmed.isEmpty() -> "Enter the 6-digit code from your email."
            trimmed.length != 6 || !trimmed.all { it.isDigit() } ->
                "The code is 6 digits — check your email."
            else -> null
        }
    }

    /** The username as the backend stores it (trimmed, lowercased). */
    fun normalizeUsername(username: String): String = username.trim().lowercase()

    /** The email as the backend stores it (trimmed, lowercased). */
    fun normalizeEmail(email: String): String = email.trim().lowercase()
}

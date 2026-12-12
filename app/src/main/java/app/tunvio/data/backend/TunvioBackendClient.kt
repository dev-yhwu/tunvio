package app.tunvio.data.backend

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Where the Tunvio backend lives (Vercel, backed by the Supabase stats
 *  tables). The own app points at the same deployment; this one line is
 *  the only place the URL appears in the fork. */
const val BACKEND_BASE_URL = "https://tunvio-backend.vercel.app"

/**
 * The exact JSON bodies the backend accepts, built in one place so the
 * wire format has a single definition (and a unit test). Nothing here
 * ever carries more than what each endpoint needs: a display name for a
 * guest, and type / title / artist / duration for a listening event.
 * No device identifiers, no email, nothing personal.
 */
object BackendPayloads {

    /** POST /api/guest body: `{ "name": "<display name>" }`. */
    fun guestJson(name: String): String =
        JSONObject().put("name", name).toString()

    /** POST /api/auth/signup body. Values go in exactly as typed; the
     *  backend normalises (trim/lowercase) and validates. */
    fun signUpJson(username: String, email: String, password: String): String =
        JSONObject()
            .put("username", username)
            .put("email", email)
            .put("password", password)
            .toString()

    /** POST /api/auth/login body. */
    fun signInJson(username: String, password: String): String =
        JSONObject()
            .put("username", username)
            .put("password", password)
            .toString()

    /** POST /api/auth/forgot body. */
    fun forgotJson(email: String): String =
        JSONObject().put("email", email).toString()

    /** POST /api/auth/reset body. */
    fun resetJson(email: String, code: String, newPassword: String): String =
        JSONObject()
            .put("email", email)
            .put("code", code)
            .put("newPassword", newPassword)
            .toString()

    /**
     * POST /api/events body. [durationSec] is omitted when the track's
     * length is unknown — the backend stores null for it then. This is
     * the exact shape the own app's client sends and the backend is
     * deployed against.
     */
    fun eventJson(type: String, trackTitle: String, artist: String, durationSec: Int?): String {
        val json = JSONObject()
            .put("type", type)
            .put("trackTitle", trackTitle)
            .put("artist", artist)
        if (durationSec != null) json.put("durationSec", durationSec)
        return json.toString()
    }

    /** One track in a sync payload. [durationSec] null = unknown (the
     *  fork doesn't persist per-track durations in playlists). */
    data class SyncTrack(
        val videoId: String,
        val title: String,
        val artist: String,
        val durationSec: Int? = null,
    )

    /** One playlist in the /api/sync/playlists payload. */
    data class SyncPlaylist(
        val id: String,
        val name: String,
        val tracks: List<SyncTrack>,
    )

    /**
     * One track in a GET /api/history response (v1.19.0): the server's
     * per-track listening totals, aggregated from the events this app
     * reported. Identity is (title, artist) — the backend's
     * listening_events table never stored a video id, so [videoId]
     * arrives as the empty string (its "match me" convention) and is
     * carried only so the wire shape stays uniform with [SyncTrack].
     * [playCount] counts play starts, [completedCount] counts
     * completions, [lastPlayedAtMillis] is the newest event's time.
     */
    data class HistoryTrack(
        val videoId: String,
        val title: String,
        val artist: String,
        val playCount: Int,
        val completedCount: Int,
        val lastPlayedAtMillis: Long,
    )

    /**
     * Decodes a GET /api/history response:
     * `{ "tracks": [{videoId, title, artist, playCount, completedCount,
     * lastPlayedAt}] }`. Tolerant like [parseLibrary]: a missing array
     * decodes as empty, malformed or metadata-less entries are skipped,
     * negative counts clamp to zero, and an unparseable timestamp
     * decodes as 0 (the merge's max() then keeps the local value).
     */
    fun parseHistory(json: JSONObject): List<HistoryTrack> {
        val tracks = mutableListOf<HistoryTrack>()
        val array = json.optJSONArray("tracks") ?: return tracks
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val title = item.optString("title")
            val artist = item.optString("artist")
            if (title.isBlank() && artist.isBlank()) continue
            tracks.add(
                HistoryTrack(
                    videoId = item.optString("videoId"),
                    title = title,
                    artist = artist,
                    playCount = item.optInt("playCount").coerceAtLeast(0),
                    completedCount = item.optInt("completedCount").coerceAtLeast(0),
                    lastPlayedAtMillis = parseIsoToMillis(item.optString("lastPlayedAt")),
                ),
            )
        }
        return tracks
    }

    /**
     * One shared playlist as GET /p/<token>.json serves it (v1.20.0):
     * `{ "name", "ownerName", "tracks": [{videoId, title, artist,
     * durationSec}] }`. Tracks reuse [SyncTrack]; an empty videoId is
     * the backend's "match me by title/artist" convention.
     */
    data class SharedPlaylist(
        val name: String,
        val ownerName: String,
        val tracks: List<SyncTrack>,
    )

    /** Import cap: a shared playlist longer than this is truncated, so
     *  a hostile or corrupted payload can't stuff the library (or the
     *  import's match pass) with unbounded rows. */
    const val MAX_SHARED_TRACKS = 500

    private val VIDEO_ID_REGEX = Regex("[A-Za-z0-9_-]{11}")

    /**
     * Decodes a GET /p/<token>.json response. Tolerant like
     * [parseLibrary]: malformed or metadata-less track entries are
     * skipped, strings are trimmed and clamped, a videoId that isn't
     * YouTube-shaped degrades to "" (match-me) instead of being
     * trusted, and the track list caps at [MAX_SHARED_TRACKS].
     * Returns null only when the payload carries neither a name nor a
     * track list — i.e. it isn't a shared playlist at all.
     */
    fun parseSharedPlaylist(json: JSONObject): SharedPlaylist? {
        val name = json.optString("name").trim().take(200)
        val array = json.optJSONArray("tracks")
        if (name.isBlank() && array == null) return null
        val tracks = mutableListOf<SyncTrack>()
        if (array != null) {
            for (i in 0 until array.length()) {
                if (tracks.size >= MAX_SHARED_TRACKS) break
                val item = array.optJSONObject(i) ?: continue
                val title = item.optString("title").trim().take(200)
                val artist = item.optString("artist").trim().take(200)
                if (title.isBlank() && artist.isBlank()) continue
                val videoId = item.optString("videoId").trim()
                    .takeIf { VIDEO_ID_REGEX.matches(it) } ?: ""
                val durationSec = if (item.has("durationSec")) {
                    item.optInt("durationSec").takeIf { it in 1..86_400 }
                } else {
                    null
                }
                tracks.add(SyncTrack(videoId, title, artist, durationSec))
            }
        }
        return SharedPlaylist(
            name = name,
            ownerName = json.optString("ownerName").trim().take(100),
            tracks = tracks,
        )
    }

    /** ISO-8601 → epoch millis; 0 when the value is absent or unreadable. */
    private fun parseIsoToMillis(value: String): Long {
        val text = value.trim()
        if (text.isBlank()) return 0L
        runCatching { return java.time.Instant.parse(text).toEpochMilli() }
        runCatching { return java.time.OffsetDateTime.parse(text).toInstant().toEpochMilli() }
        return 0L
    }

    private fun trackJson(track: SyncTrack): JSONObject {
        val json = JSONObject()
            .put("videoId", track.videoId)
            .put("title", track.title)
            .put("artist", track.artist)
        if (track.durationSec != null) json.put("durationSec", track.durationSec)
        return json
    }

    /** POST /api/sync/likes body: the complete current liked set. */
    fun likesJson(likes: List<SyncTrack>): String {
        val array = org.json.JSONArray()
        likes.forEach { array.put(trackJson(it)) }
        return JSONObject().put("likes", array).toString()
    }

    /** POST /api/sync/playlists body: the complete current playlist set. */
    fun playlistsJson(playlists: List<SyncPlaylist>): String {
        val array = org.json.JSONArray()
        playlists.forEach { playlist ->
            val tracks = org.json.JSONArray()
            playlist.tracks.forEach { tracks.put(trackJson(it)) }
            array.put(
                JSONObject()
                    .put("id", playlist.id)
                    .put("name", playlist.name)
                    .put("tracks", tracks),
            )
        }
        return JSONObject().put("playlists", array).toString()
    }

    /**
     * Decodes a GET /api/library response — the server's copy of the
     * user's library, in exactly the shapes the sync payloads use:
     * `{ "likes": [track…], "playlists": [{id, name, tracks: […]}] }`.
     * Tolerant by design: missing arrays decode as empty, malformed
     * entries are skipped, so a partial server answer still restores
     * what it can.
     */
    fun parseLibrary(json: JSONObject): LibraryData {
        fun track(obj: JSONObject?): SyncTrack? {
            obj ?: return null
            val title = obj.optString("title")
            val artist = obj.optString("artist")
            if (title.isBlank() && artist.isBlank()) return null
            return SyncTrack(
                videoId = obj.optString("videoId"),
                title = title,
                artist = artist,
                durationSec = if (obj.has("durationSec")) obj.optInt("durationSec") else null,
            )
        }
        val likes = mutableListOf<SyncTrack>()
        json.optJSONArray("likes")?.let { array ->
            for (i in 0 until array.length()) {
                track(array.optJSONObject(i))?.let { likes.add(it) }
            }
        }
        val playlists = mutableListOf<SyncPlaylist>()
        json.optJSONArray("playlists")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val tracks = mutableListOf<SyncTrack>()
                item.optJSONArray("tracks")?.let { trackArray ->
                    for (j in 0 until trackArray.length()) {
                        track(trackArray.optJSONObject(j))?.let { tracks.add(it) }
                    }
                }
                playlists.add(
                    SyncPlaylist(
                        id = id,
                        name = item.optString("name"),
                        tracks = tracks,
                    ),
                )
            }
        }
        return LibraryData(likes = likes, playlists = playlists)
    }

    /**
     * Extracts per-playlist share tokens from a /api/sync/playlists
     * response, tolerating either shape the backend may use:
     * `{"playlists":[{"id":..,"shareToken":..}]}` or
     * `{"shareTokens":{"<id>":"<token>"}}`. Returns id → token; empty
     * when the response carries none.
     */
    fun shareTokensFrom(response: JSONObject): Map<String, String> {
        val tokens = mutableMapOf<String, String>()
        val array = response.optJSONArray("playlists")
        if (array != null) {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val token = item.optString("shareToken").ifBlank { item.optString("token") }
                if (token.isNotBlank()) tokens[id] = token
            }
        }
        val map = response.optJSONObject("shareTokens")
        if (map != null) {
            val keys = map.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val token = map.optString(id)
                if (token.isNotBlank()) tokens[id] = token
            }
        }
        return tokens
    }
}

/** The server's copy of one user's library (GET /api/library). */
data class LibraryData(
    val likes: List<BackendPayloads.SyncTrack>,
    val playlists: List<BackendPayloads.SyncPlaylist>,
)

/**
 * Outcome of fetching a shared playlist (GET /p/<token>.json). Unlike
 * the fire-and-forget sync calls, the import dialog needs to tell
 * "that link is dead" apart from "you're offline", so the failure
 * kinds stay distinct instead of collapsing to null.
 */
sealed interface SharedPlaylistResult {
    data class Success(val playlist: BackendPayloads.SharedPlaylist) : SharedPlaylistResult

    /** The backend answered 404: no playlist behind that token. */
    data object NotFound : SharedPlaylistResult

    /** Transport failure, rate limit, or an unreadable payload. */
    data object Failed : SharedPlaylistResult
}

/**
 * The fork's one line to the Tunvio backend (guest registry + listening
 * stats). Deliberately boring and deliberately silent:
 *
 * - Registration only ever happens under the display name the user
 *   typed at the guest prompt — never a random placeholder. Until the
 *   user has given a name, every method here is a quiet no-op.
 * - Once registered, the user id + bearer token live in
 *   [BackendPreferences] (app-private DataStore, never logged).
 * - Events and the once-per-session heartbeat are fire-and-forget:
 *   they run on IO, failures are dropped without a sound, there are no
 *   retries, and nothing in here can block, throw into, or otherwise
 *   touch playback.
 */
@Singleton
class TunvioBackendClient @Inject constructor(
    private val httpClient: OkHttpClient,
    private val preferences: BackendPreferences,
) {
    /** Serialises registration so parallel callers can't register twice. */
    private val registerMutex = Mutex()

    /**
     * Registers the stored guest name if credentials aren't held yet.
     * Returns true when credentials are held afterwards. A no-op
     * returning false while no name has been given. Never throws.
     */
    suspend fun ensureRegistered(): Boolean {
        if (preferences.current().isRegistered) return true
        return registerMutex.withLock {
            val account = preferences.current()
            if (account.isRegistered) return true
            val name = account.guestName ?: return false
            val response = postJson(path = "/api/guest", body = BackendPayloads.guestJson(name), token = null)
                ?: return false
            val userId = response.optString("userId").takeIf { it.isNotBlank() } ?: return false
            val token = response.optString("token").takeIf { it.isNotBlank() } ?: return false
            preferences.saveCredentials(userId, token)
            true
        }
    }

    /**
     * Reports one listening event ([type] is "play", "complete" or
     * "skip"). Fire-and-forget: registers first if a name is on file,
     * then drops the event silently on any failure. Never throws.
     */
    suspend fun reportEvent(type: String, trackTitle: String, artist: String, durationSec: Int?) {
        if (!ensureRegistered()) return
        val token = preferences.current().effectiveToken ?: return
        postAuthed(
            path = "/api/events",
            body = BackendPayloads.eventJson(type, trackTitle, artist, durationSec),
            token = token,
        )
    }

    /** One liveness ping for this app session. Fire-and-forget, never throws. */
    suspend fun heartbeat() {
        if (!ensureRegistered()) return
        val token = preferences.current().effectiveToken ?: return
        postAuthed(path = "/api/heartbeat", body = "{}", token = token)
    }

    /**
     * Full-replace sync of the liked set. Returns true on a 2xx.
     * Silent no-op (false) while unregistered or on ANY failure —
     * including a 404/503 while the backend endpoint is still
     * deploying. Never throws, never retries on its own.
     */
    suspend fun syncLikes(likes: List<BackendPayloads.SyncTrack>): Boolean {
        if (!ensureRegistered()) return false
        val token = preferences.current().effectiveToken ?: return false
        return postAuthed(
            path = "/api/sync/likes",
            body = BackendPayloads.likesJson(likes),
            token = token,
        ) != null
    }

    /**
     * Full-replace sync of the playlist set. Returns the decoded
     * response on a 2xx (it may carry per-playlist share tokens — see
     * [BackendPayloads.shareTokensFrom]), null on any failure.
     * Never throws.
     */
    suspend fun syncPlaylists(playlists: List<BackendPayloads.SyncPlaylist>): JSONObject? {
        if (!ensureRegistered()) return null
        val token = preferences.current().effectiveToken ?: return null
        return postAuthed(
            path = "/api/sync/playlists",
            body = BackendPayloads.playlistsJson(playlists),
            token = token,
        )
    }

    /**
     * Pulls the server's copy of the user's library (GET /api/library)
     * for the restore-on-sign-in path. Returns null on ANY failure —
     * offline, a 404 while the endpoint is still deploying, or a dead
     * session (a 401 drops a held account session exactly like
     * [postAuthed] does, so the app falls back to the guest identity).
     * Never throws.
     */
    suspend fun fetchLibrary(): LibraryData? {
        if (!ensureRegistered()) return null
        val token = preferences.current().effectiveToken ?: return null
        val raw = getRaw(path = "/api/library", token = token) ?: return null
        if (raw.statusCode == 401) {
            if (preferences.current().isAccountSignedIn) {
                preferences.clearAccountSession()
            }
            return null
        }
        if (raw.statusCode !in 200..299) return null
        val json = raw.json ?: return null
        return BackendPayloads.parseLibrary(json)
    }

    /**
     * Pulls the server's per-track listening totals (GET /api/history)
     * for the history restore (v1.19.0). The exact twin of
     * [fetchLibrary]: null on ANY failure, and a 401 drops a held
     * account session the same way, so the app falls back to the guest
     * identity. Never throws.
     */
    suspend fun fetchHistory(): List<BackendPayloads.HistoryTrack>? {
        if (!ensureRegistered()) return null
        val token = preferences.current().effectiveToken ?: return null
        val raw = getRaw(path = "/api/history", token = token) ?: return null
        if (raw.statusCode == 401) {
            if (preferences.current().isAccountSignedIn) {
                preferences.clearAccountSession()
            }
            return null
        }
        if (raw.statusCode !in 200..299) return null
        val json = raw.json ?: return null
        return BackendPayloads.parseHistory(json)
    }

    /**
     * Fetches a shared playlist by token (GET /p/<token>.json) for the
     * Library import. Public and unauthenticated — a share link works
     * for guests and signed-out installs alike, and no identity is
     * sent. The token is shape-checked first and the URL is always
     * built from [BACKEND_BASE_URL] + token, so a pasted link can
     * never steer this at another host. Never throws.
     */
    suspend fun fetchSharedPlaylist(token: String): SharedPlaylistResult {
        if (!PlaylistShareLink.isValidToken(token)) return SharedPlaylistResult.NotFound
        val raw = getRaw(path = "/p/$token.json", token = null)
            ?: return SharedPlaylistResult.Failed
        return when {
            raw.statusCode == 404 -> SharedPlaylistResult.NotFound
            raw.statusCode in 200..299 -> raw.json
                ?.let { BackendPayloads.parseSharedPlaylist(it) }
                ?.let { SharedPlaylistResult.Success(it) }
                ?: SharedPlaylistResult.Failed
            else -> SharedPlaylistResult.Failed
        }
    }

    // ------------------------------------------------------------------
    // Tunvio accounts (/api/auth/*). Unlike everything above these are
    // NOT fire-and-forget: the account screens need the real outcome.
    // They still never throw — every failure is an [AccountCallResult].
    // Until the backend deploy + migration land, all four answer
    // 503 accounts_not_ready, mapped to [AccountError.NOT_READY].
    // ------------------------------------------------------------------

    /** Creates a Tunvio account and stores the issued session. */
    suspend fun signUp(username: String, email: String, password: String): AccountCallResult<AccountSession> =
        authSessionCall("/api/auth/signup", BackendPayloads.signUpJson(username, email, password))

    /**
     * Signs in. The backend rotates the token on every login (one live
     * session per account), so the fresh one replaces the stored one.
     */
    suspend fun signIn(username: String, password: String): AccountCallResult<AccountSession> =
        authSessionCall("/api/auth/login", BackendPayloads.signInJson(username, password))

    /**
     * Asks the backend to email a 6-digit reset code. The endpoint
     * answers 200 whether or not the email has an account (no
     * enumeration), so Success only means "if it exists, it's sent".
     */
    suspend fun requestPasswordReset(email: String): AccountCallResult<Unit> =
        when (val raw = postRaw("/api/auth/forgot", BackendPayloads.forgotJson(email), token = null)) {
            null -> AccountCallResult.Failure(AccountError.NETWORK)
            else -> if (raw.statusCode in 200..299) {
                AccountCallResult.Success(Unit)
            } else {
                AccountCallResult.Failure(AccountErrors.fromResponse(raw.statusCode, raw.errorCode))
            }
        }

    /**
     * Completes a password reset. Success revokes the account's live
     * session server-side, so any session stored here is dropped too —
     * the user signs in again with the new password.
     */
    suspend fun resetPassword(email: String, code: String, newPassword: String): AccountCallResult<Unit> =
        when (val raw = postRaw("/api/auth/reset", BackendPayloads.resetJson(email, code, newPassword), token = null)) {
            null -> AccountCallResult.Failure(AccountError.NETWORK)
            else -> if (raw.statusCode in 200..299) {
                preferences.clearAccountSession()
                AccountCallResult.Success(Unit)
            } else {
                AccountCallResult.Failure(AccountErrors.fromResponse(raw.statusCode, raw.errorCode))
            }
        }

    private suspend fun authSessionCall(path: String, body: String): AccountCallResult<AccountSession> {
        val raw = postRaw(path, body, token = null)
            ?: return AccountCallResult.Failure(AccountError.NETWORK)
        if (raw.statusCode !in 200..299) {
            return AccountCallResult.Failure(AccountErrors.fromResponse(raw.statusCode, raw.errorCode))
        }
        val json = raw.json ?: return AccountCallResult.Failure(AccountError.UNKNOWN)
        val userId = json.optString("userId").takeIf { it.isNotBlank() }
            ?: return AccountCallResult.Failure(AccountError.UNKNOWN)
        val token = json.optString("token").takeIf { it.isNotBlank() }
            ?: return AccountCallResult.Failure(AccountError.UNKNOWN)
        val username = json.optString("username").takeIf { it.isNotBlank() }
            ?: return AccountCallResult.Failure(AccountError.UNKNOWN)
        preferences.saveAccountSession(userId, token, username)
        return AccountCallResult.Success(AccountSession(userId, token, username))
    }

    /**
     * POSTs with the effective identity token, like [postJson], but a
     * 401 while a Tunvio account session is held means that session is
     * dead (rotated by a login elsewhere, or revoked by a password
     * reset): drop to signed-out state so the app falls back to the
     * guest identity and the account row offers sign-in again. A guest
     * token's 401 keeps the old swallow-it behaviour.
     */
    private suspend fun postAuthed(path: String, body: String, token: String): JSONObject? {
        val raw = postRaw(path, body, token) ?: return null
        if (raw.statusCode == 401) {
            if (preferences.current().isAccountSignedIn) {
                preferences.clearAccountSession()
            }
            return null
        }
        return if (raw.statusCode in 200..299) raw.json else null
    }

    /** Raw outcome of one POST: status, decoded body (if any), and the
     *  body's `error` code (if any). */
    private data class RawResponse(
        val statusCode: Int,
        val json: JSONObject?,
        val errorCode: String?,
    )

    /**
     * POSTs [body] and returns the raw outcome, or null on a transport
     * failure (offline, DNS, timeout). Runs on IO; swallows everything.
     */
    private suspend fun postRaw(path: String, body: String, token: String?): RawResponse? =
        withContext(Dispatchers.IO) {
            runCatching {
                val builder = Request.Builder()
                    .url(BACKEND_BASE_URL + path)
                    .post(body.toRequestBody(JSON_MEDIA_TYPE))
                if (token != null) builder.header("Authorization", "Bearer $token")
                httpClient.newCall(builder.build()).execute().use { response ->
                    val text = response.body?.string()
                    val json = text?.let { runCatching { JSONObject(it) }.getOrNull() }
                    RawResponse(
                        statusCode = response.code,
                        json = json,
                        errorCode = json?.optString("error")?.takeIf { it.isNotBlank() },
                    )
                }
            }.getOrNull()
        }

    /**
     * GETs [path] with an optional bearer token and returns the raw
     * outcome, or null on a transport failure. The read-side twin of
     * [postRaw]; runs on IO, swallows everything.
     */
    private suspend fun getRaw(path: String, token: String?): RawResponse? =
        withContext(Dispatchers.IO) {
            runCatching {
                val builder = Request.Builder()
                    .url(BACKEND_BASE_URL + path)
                    .get()
                if (token != null) builder.header("Authorization", "Bearer $token")
                httpClient.newCall(builder.build()).execute().use { response ->
                    val text = response.body?.string()
                    val json = text?.let { runCatching { JSONObject(it) }.getOrNull() }
                    RawResponse(
                        statusCode = response.code,
                        json = json,
                        errorCode = json?.optString("error")?.takeIf { it.isNotBlank() },
                    )
                }
            }.getOrNull()
        }

    /**
     * POSTs [body] and returns the decoded JSON object on a 2xx, or
     * null on any failure whatsoever. Runs on IO; swallows everything.
     */
    private suspend fun postJson(path: String, body: String, token: String?): JSONObject? {
        val raw = postRaw(path, body, token) ?: return null
        return if (raw.statusCode in 200..299) raw.json else null
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

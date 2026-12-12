package app.tunvio.data.backend

/**
 * Builds and parses the public share URL for a playlist. The token is
 * the one the backend handed back during library sync. Pure and total:
 * a blank token yields no URL (never a fabricated link), and
 * [tokenFrom] only ever extracts a token for OUR backend host — the
 * import flow must never fetch an arbitrary user-supplied URL, so a
 * pasted link to anywhere else is rejected here, before any network.
 */
object PlaylistShareLink {
    const val BASE_URL: String = "https://tunvio-backend.vercel.app/p/"

    /** Same charset/length the backend enforces (SHARE_TOKEN_RE in
     *  tunvio-backend src/library.js): base64url, 16–64 chars. Real
     *  tokens are 32 chars (192-bit); the range leaves headroom. */
    private val TOKEN_REGEX = Regex("[A-Za-z0-9_-]{16,64}")

    /**
     * Finds our share URL inside arbitrary text (a pasted message, a
     * share-sheet blob). The lookbehind stops a lookalike host such as
     * `eviltunvio-backend.vercel.app` matching as a substring, the
     * literal `/p/` after the host stops
     * `tunvio-backend.vercel.app.evil.example/p/…`, and the lookahead
     * stops an over-long token being silently truncated to 64 chars.
     */
    private val URL_REGEX = Regex(
        """(?i)(?<![A-Za-z0-9.-])(?:https?://)?tunvio-backend\.vercel\.app/p/([A-Za-z0-9_-]{16,64})(?![A-Za-z0-9_-])(?:\.json)?""",
    )

    /** Returns the share URL for [token], or null when the token is blank. */
    fun urlFor(token: String?): String? =
        token?.trim()?.takeIf { it.isNotEmpty() }?.let { BASE_URL + it }

    /** True when [token] has the backend's share-token shape. */
    fun isValidToken(token: String?): Boolean =
        token != null && TOKEN_REGEX.matches(token)

    /**
     * Extracts a share token from whatever the user pasted or the OS
     * handed us: a full share URL (with or without `.json`, query or
     * fragment), text containing that URL, or a bare token on its own.
     * Returns null for anything else — other hosts, other paths,
     * malformed tokens, empty input.
     */
    fun tokenFrom(input: String?): String? {
        val text = input?.trim().orEmpty()
        if (text.isEmpty()) return null
        // Bare token (optionally with the .json suffix someone copied
        // from the import URL). Whole-input only: a token-shaped word
        // buried in a sentence is not treated as a code.
        val bare = text.trim('<', '>', '"', '\'', '(', ')', '[', ']')
            .removeSuffix(".")
            .removeSuffix(".json")
        if (TOKEN_REGEX.matches(bare)) return bare
        return URL_REGEX.find(text)?.groupValues?.get(1)
    }
}

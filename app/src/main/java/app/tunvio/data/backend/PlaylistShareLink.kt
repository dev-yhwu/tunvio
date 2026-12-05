package app.tunvio.data.backend

/**
 * Builds the public share URL for a playlist from the share token the
 * backend handed back during library sync. Pure and total: a blank
 * token yields null, never a fabricated link — callers must treat null
 * as "no share link exists yet" and say so instead of sharing a
 * dead URL.
 */
object PlaylistShareLink {
    const val BASE_URL: String = "https://tunvio-backend.vercel.app/p/"

    /** Returns the share URL for [token], or null when the token is blank. */
    fun urlFor(token: String?): String? =
        token?.trim()?.takeIf { it.isNotEmpty() }?.let { BASE_URL + it }
}

package app.tunvio.data.playlist

/**
 * The one rule every create-playlist entry point shares (player picker,
 * Library dialog): a name is the user's text trimmed, and blank-after-trim
 * is not a name at all. Pure so the rule is unit-testable and the three
 * call sites can't drift apart.
 */
object PlaylistNames {
    /** Returns the trimmed name, or null when nothing usable remains. */
    fun cleaned(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() }
}

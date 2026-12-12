package app.tunvio.data.autopicks

/**
 * DJ intro lines. The wording lives in strings.xml (one string-array of
 * variants per segment type, `%1$s` for the artist where a line names
 * one); this object only picks a variant and fills the artist in, so the
 * exact same line can be spoken by TTS and shown on the segment card.
 * Pure Kotlin — unit-testable without resources.
 */
object AutoPicksIntro {

    /**
     * Picks [templates]\[[variant] mod size] and substitutes [artistName]
     * for `%1$s` / `%s`. A missing artist never leaves a dangling
     * placeholder or broken punctuation behind: "Deep dive into %1$s."
     * with no artist becomes "Deep dive into." rather than crashing or
     * reading the placeholder aloud. (Callers still prefer the generic
     * template array when no artist is known.)
     */
    fun line(templates: List<String>, variant: Int, artistName: String?): String {
        if (templates.isEmpty()) return ""
        val template = templates[((variant % templates.size) + templates.size) % templates.size]
        return format(template, artistName)
    }

    fun format(template: String, artistName: String?): String {
        val artist = artistName?.trim().orEmpty()
        var out = template
            .replace("%1\$s", artist)
            .replace("%s", artist)
        // Tidy the gaps a missing artist leaves: double spaces, a space
        // before punctuation, an empty pair of quotes.
        out = out.replace(WHITESPACE_RUN, " ")
            .replace(" .", ".")
            .replace(" !", "!")
            .replace(" ?", "?")
            .replace(" ,", ",")
            .replace("\"\"", "")
            .trim()
        return out
    }

    private val WHITESPACE_RUN = Regex("\\s+")
}

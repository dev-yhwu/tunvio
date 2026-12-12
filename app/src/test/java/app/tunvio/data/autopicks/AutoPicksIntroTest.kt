package app.tunvio.data.autopicks

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AutoPicksIntroTest {

    private val deepDiveTemplates = listOf(
        "Now a deep dive into %1\$s. A few in a row.",
        "Spotlight time. We are staying with %1\$s.",
    )

    @Test
    fun artistNameIsSubstituted() {
        val line = AutoPicksIntro.line(deepDiveTemplates, variant = 0, artistName = "Arijit Singh")
        assertThat(line).isEqualTo("Now a deep dive into Arijit Singh. A few in a row.")
    }

    @Test
    fun variantRotatesAndWraps() {
        val first = AutoPicksIntro.line(deepDiveTemplates, variant = 1, artistName = "X")
        val wrapped = AutoPicksIntro.line(deepDiveTemplates, variant = 3, artistName = "X")
        val negative = AutoPicksIntro.line(deepDiveTemplates, variant = -1, artistName = "X")
        assertThat(first).isEqualTo("Spotlight time. We are staying with X.")
        assertThat(wrapped).isEqualTo(first)
        assertThat(negative).isEqualTo(first)
    }

    @Test
    fun missingArtistLeavesNoPlaceholderOrBrokenPunctuation() {
        val line = AutoPicksIntro.line(deepDiveTemplates, variant = 0, artistName = null)
        assertThat(line).doesNotContain("%")
        assertThat(line).isEqualTo("Now a deep dive into. A few in a row.")
    }

    @Test
    fun blankArtistAndEmptyTemplatesAreSafe() {
        assertThat(AutoPicksIntro.line(emptyList(), variant = 0, artistName = "X")).isEmpty()
        assertThat(
            AutoPicksIntro.format("Discovery time. Because you have been into %1\$s, here is more.", "  "),
        ).isEqualTo("Discovery time. Because you have been into, here is more.")
    }

    @Test
    fun plainTemplatePassesThrough() {
        val line = AutoPicksIntro.line(
            listOf("Your liked mix now. Straight from the songs you saved."),
            variant = 5,
            artistName = null,
        )
        assertThat(line).isEqualTo("Your liked mix now. Straight from the songs you saved.")
    }
}

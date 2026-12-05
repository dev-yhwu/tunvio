package app.tunvio.data.search

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests for [parseSuggestions] — the boundary between the
 * suggest endpoint and the search UI.
 *
 * The endpoint can repeat a string (repeated/localized variants of the
 * same suggestion), and the suggestions list is keyed by the raw string in
 * a LazyColumn, where a duplicate key is a composition crash while typing.
 * Parsing therefore dedupes: first occurrence wins, order preserved.
 */
class SearchSuggestionsParseTest {

    @Test
    fun duplicateSuggestionsCollapseToFirstOccurrence() {
        val body = """["kat",["katy perry","katy perry","katmandu","katy perry"]]"""

        val result = parseSuggestions(body)

        assertEquals(listOf("katy perry", "katmandu"), result)
    }

    @Test
    fun distinctSuggestionsPassThroughInOrder() {
        val body = """["ab",["abc","abd","abe"]]"""

        assertEquals(listOf("abc", "abd", "abe"), parseSuggestions(body))
    }

    @Test
    fun caseVariantsAreNotDuplicates() {
        // Keys in the list are the raw strings, so case variants produce
        // different keys and must both survive.
        val body = """["kat",["Kat","kat"]]"""

        assertEquals(listOf("Kat", "kat"), parseSuggestions(body))
    }

    @Test
    fun malformedBodiesYieldEmptyList() {
        assertEquals(emptyList<String>(), parseSuggestions("not json"))
        assertEquals(emptyList<String>(), parseSuggestions("""["onlyquery"]"""))
        assertEquals(emptyList<String>(), parseSuggestions("""{"a":1}"""))
        assertEquals(emptyList<String>(), parseSuggestions("""["q","notalist"]"""))
    }

    @Test
    fun nonStringPrimitivesSurfaceAsTheirContent() {
        // Pre-existing parser behaviour, unchanged by the dedupe: every
        // JsonPrimitive maps to its content, so a number or null in the
        // payload would surface literally. The real endpoint returns only
        // strings; this pins the behaviour so the dedupe changes nothing
        // but duplication.
        val body = """["q",["one",42,"two",null]]"""

        assertEquals(listOf("one", "42", "two", "null"), parseSuggestions(body))
    }

    @Test
    fun emptySuggestionArrayYieldsEmptyList() {
        assertEquals(emptyList<String>(), parseSuggestions("""["q",[]]"""))
    }
}

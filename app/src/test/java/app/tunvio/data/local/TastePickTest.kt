package app.tunvio.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * First-launch taste pick rules (v1.17.0): the ≥5 gate and the
 * normalisation that lands a picked artist on the same affinity key
 * as a played artist.
 */
class TastePickTest {

    @Test
    fun nextStaysLockedBelowFivePicks() {
        assertFalse(TastePick.canContinue(0))
        assertFalse(TastePick.canContinue(4))
        assertTrue(TastePick.canContinue(5))
        assertTrue(TastePick.canContinue(12))
    }

    @Test
    fun starterGridHasEnoughArtistsToPickFrom() {
        assertTrue(TastePick.STARTER_ARTISTS.size >= TastePick.MIN_PICKS * 3)
        assertEquals(
            TastePick.STARTER_ARTISTS.size,
            TastePick.STARTER_ARTISTS.distinctBy { it.lowercase() }.size,
        )
    }

    @Test
    fun affinityKeysNormaliseCaseAndWhitespace() {
        assertEquals(
            setOf("drake", "lana del rey"),
            TastePick.affinityKeys(listOf(" Drake ", "Lana Del Rey")),
        )
    }

    @Test
    fun affinityKeysSplitCollabsLikePlayStatsDo() {
        assertEquals(
            setOf("drake", "future"),
            TastePick.affinityKeys(listOf("Drake, Future")),
        )
    }

    @Test
    fun affinityKeysDropBlanks() {
        assertEquals(emptySet<String>(), TastePick.affinityKeys(listOf("", "  ")))
        assertEquals(emptySet<String>(), TastePick.affinityKeys(emptyList()))
    }
}

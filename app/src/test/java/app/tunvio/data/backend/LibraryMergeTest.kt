package app.tunvio.data.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Library restore rules (v1.17.0): the server copy can only ADD to the
 * local library, local order leads, and the wipe gate opens only after
 * a successful pull for the current identity.
 */
class LibraryMergeTest {

    private fun track(videoId: String, title: String = "Song $videoId", artist: String = "Artist") =
        BackendPayloads.SyncTrack(videoId = videoId, title = title, artist = artist)

    @Test
    fun emptyLocalAdoptsServerCopyWholesale() {
        val server = listOf(track("a"), track("b"), track("c"))
        assertEquals(server, LibraryMerge.mergeTracks(emptyList(), server))
    }

    @Test
    fun emptyServerKeepsLocalUntouched() {
        val local = listOf(track("a"), track("b"))
        assertEquals(local, LibraryMerge.mergeTracks(local, emptyList()))
    }

    @Test
    fun unionByVideoId_localOrderFirst_serverOnlyAppended() {
        val local = listOf(track("b"), track("a"))
        val server = listOf(track("a"), track("c"), track("b"), track("d"))
        assertEquals(
            listOf(track("b"), track("a"), track("c"), track("d")),
            LibraryMerge.mergeTracks(local, server),
        )
    }

    @Test
    fun localItemsAreNeverDroppedWhenServerLacksThem() {
        val local = listOf(track("only-local-1"), track("only-local-2"))
        val merged = LibraryMerge.mergeTracks(local, listOf(track("server")))
        assertEquals(local + track("server"), merged)
    }

    @Test
    fun blankVideoIdTracksMatchByNormalisedTitleAndArtist() {
        val localFile = BackendPayloads.SyncTrack("", "My Rip", "Some  Artist")
        val sameFromServer = BackendPayloads.SyncTrack("", "my rip", "some artist")
        val merged = LibraryMerge.mergeTracks(listOf(localFile), listOf(sameFromServer))
        assertEquals(listOf(localFile), merged)
    }

    @Test
    fun blankVideoIdTracksWithDifferentTitlesDoNotCollapse() {
        val a = BackendPayloads.SyncTrack("", "One", "Artist")
        val b = BackendPayloads.SyncTrack("", "Two", "Artist")
        assertEquals(listOf(a, b), LibraryMerge.mergeTracks(listOf(a), listOf(b)))
    }

    @Test
    fun serverDuplicatesCollapseToFirstOccurrence() {
        val server = listOf(track("a"), track("a"), track("b"))
        assertEquals(listOf(track("a"), track("b")), LibraryMerge.mergeTracks(emptyList(), server))
    }

    @Test
    fun likesMergeUsesTheSameUnionRules() {
        val local = listOf(track("x"))
        val server = listOf(track("x"), track("y"))
        assertEquals(listOf(track("x"), track("y")), LibraryMerge.mergeLikes(local, server))
    }
}

/** The wipe gate's decisions, pinned independently of the merge. */
class HydrationGateTest {

    @Test
    fun pushBlockedBeforeAnyPull() {
        assertFalse(HydrationGate.mayPush(hydratedForUserId = null, effectiveUserId = "user-1"))
    }

    @Test
    fun pushAllowedAfterPullForSameUser() {
        assertTrue(HydrationGate.mayPush(hydratedForUserId = "user-1", effectiveUserId = "user-1"))
    }

    @Test
    fun pullForAnotherUserDoesNotOpenTheGate() {
        // Signed in as user-2 after user-1's pull: user-2's server
        // library is still unrestored, so pushes stay gated.
        assertFalse(HydrationGate.mayPush(hydratedForUserId = "user-1", effectiveUserId = "user-2"))
    }

    @Test
    fun noIdentityNoGateDecision() {
        assertFalse(HydrationGate.mayPush(hydratedForUserId = null, effectiveUserId = null))
        assertFalse(HydrationGate.mayPush(hydratedForUserId = "user-1", effectiveUserId = null))
        assertFalse(HydrationGate.mayPush(hydratedForUserId = "user-1", effectiveUserId = ""))
    }

    @Test
    fun guardsGoStaleOnIdentityChangeOnly() {
        assertTrue(HydrationGate.guardsAreStale(guardUserId = "user-1", effectiveUserId = "user-2"))
        assertTrue(HydrationGate.guardsAreStale(guardUserId = null, effectiveUserId = "user-1"))
        assertFalse(HydrationGate.guardsAreStale(guardUserId = "user-1", effectiveUserId = "user-1"))
        assertFalse(HydrationGate.guardsAreStale(guardUserId = null, effectiveUserId = null))
    }
}

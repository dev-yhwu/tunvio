package app.tunvio.data.backend

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The backend wire format is a contract shared with the deployed
 * tunvio-backend (and the own app's client): these tests pin the exact
 * shapes so a refactor can't silently drift them.
 */
class BackendPayloadsTest {

    @Test
    fun guestJsonCarriesOnlyTheName() {
        val json = JSONObject(BackendPayloads.guestJson("Anmol"))
        assertEquals(1, json.length())
        assertEquals("Anmol", json.getString("name"))
    }

    @Test
    fun eventJsonCarriesTheFourFields() {
        val json = JSONObject(BackendPayloads.eventJson("play", "Mist", "EsDeeKid", 187))
        assertEquals(4, json.length())
        assertEquals("play", json.getString("type"))
        assertEquals("Mist", json.getString("trackTitle"))
        assertEquals("EsDeeKid", json.getString("artist"))
        assertEquals(187, json.getInt("durationSec"))
    }

    @Test
    fun eventJsonOmitsUnknownDuration() {
        val json = JSONObject(BackendPayloads.eventJson("skip", "Tartan", "EsDeeKid", null))
        assertEquals(3, json.length())
        assertFalse(json.has("durationSec"))
    }

    @Test
    fun eventJsonEscapesQuotesAndUnicode() {
        val json = JSONObject(BackendPayloads.eventJson("complete", "Say \"Hi\" — नेपाली", "A\\B", 5))
        assertEquals("Say \"Hi\" — नेपाली", json.getString("trackTitle"))
        assertEquals("A\\B", json.getString("artist"))
        assertTrue(json.getString("type") == "complete")
    }

    @Test
    fun likesJsonWrapsTheFullSet() {
        val json = JSONObject(
            BackendPayloads.likesJson(
                listOf(
                    BackendPayloads.SyncTrack("dQw4w9WgXcQ", "Mist", "EsDeeKid"),
                    BackendPayloads.SyncTrack("", "Local Rip", "Unknown", 95),
                ),
            ),
        )
        val likes = json.getJSONArray("likes")
        assertEquals(2, likes.length())
        val first = likes.getJSONObject(0)
        assertEquals("dQw4w9WgXcQ", first.getString("videoId"))
        assertEquals("Mist", first.getString("title"))
        assertFalse(first.has("durationSec"))
        val second = likes.getJSONObject(1)
        assertEquals("", second.getString("videoId"))
        assertEquals(95, second.getInt("durationSec"))
    }

    @Test
    fun playlistsJsonCarriesIdsNamesAndTracks() {
        val json = JSONObject(
            BackendPayloads.playlistsJson(
                listOf(
                    BackendPayloads.SyncPlaylist(
                        id = "1730000000000",
                        name = "Gym",
                        tracks = listOf(BackendPayloads.SyncTrack("abc12345678", "Tartan", "EsDeeKid")),
                    ),
                    BackendPayloads.SyncPlaylist(id = "1730000000001", name = "Empty", tracks = emptyList()),
                ),
            ),
        )
        val playlists = json.getJSONArray("playlists")
        assertEquals(2, playlists.length())
        val gym = playlists.getJSONObject(0)
        assertEquals("1730000000000", gym.getString("id"))
        assertEquals("Gym", gym.getString("name"))
        assertEquals("Tartan", gym.getJSONArray("tracks").getJSONObject(0).getString("title"))
        assertEquals(0, playlists.getJSONObject(1).getJSONArray("tracks").length())
    }

    @Test
    fun shareTokensParseFromPlaylistArrayShape() {
        val response = JSONObject(
            """{"playlists":[{"id":"42","shareToken":"tok42"},{"id":"43"}]}""",
        )
        assertEquals(mapOf("42" to "tok42"), BackendPayloads.shareTokensFrom(response))
    }

    @Test
    fun shareTokensParseFromMapShape() {
        val response = JSONObject("""{"shareTokens":{"7":"tok7","8":""}}""")
        assertEquals(mapOf("7" to "tok7"), BackendPayloads.shareTokensFrom(response))
    }

    @Test
    fun shareTokensAbsentMeansEmpty() {
        assertTrue(BackendPayloads.shareTokensFrom(JSONObject("""{"ok":true}""")).isEmpty())
    }
}

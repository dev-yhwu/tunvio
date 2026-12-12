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

    @Test
    fun parseLibraryReadsLikesAndPlaylistsInSyncShapes() {
        val json = JSONObject(
            """
            {
              "likes": [
                {"videoId": "abc123", "title": "Mist", "artist": "EsDeeKid"},
                {"videoId": "", "title": "Local Rip", "artist": "Unknown", "durationSec": 95}
              ],
              "playlists": [
                {"id": "1730000000000", "name": "Gym", "tracks": [
                  {"videoId": "xyz", "title": "Tartan", "artist": "EsDeeKid"}
                ]},
                {"id": "1730000000001", "name": "Empty", "tracks": []}
              ]
            }
            """.trimIndent(),
        )
        val library = BackendPayloads.parseLibrary(json)
        assertEquals(2, library.likes.size)
        assertEquals("abc123", library.likes[0].videoId)
        assertEquals(95, library.likes[1].durationSec)
        assertEquals(2, library.playlists.size)
        assertEquals("1730000000000", library.playlists[0].id)
        assertEquals("Gym", library.playlists[0].name)
        assertEquals("Tartan", library.playlists[0].tracks.single().title)
        assertTrue(library.playlists[1].tracks.isEmpty())
    }

    @Test
    fun parseLibraryToleratesMissingAndMalformedEntries() {
        val empty = BackendPayloads.parseLibrary(JSONObject("""{"ok":true}"""))
        assertTrue(empty.likes.isEmpty())
        assertTrue(empty.playlists.isEmpty())

        val messy = BackendPayloads.parseLibrary(
            JSONObject(
                """{"likes": [{"videoId": "v"}, {"title": "Kept", "artist": "A"}],
                   "playlists": [{"name": "No id"}, {"id": "9", "name": "Ok"}]}""",
            ),
        )
        // A track with neither title nor artist is skipped; one with a
        // title survives even without a videoId.
        assertEquals(1, messy.likes.size)
        assertEquals("Kept", messy.likes.single().title)
        // A playlist without an id can't be restored under a stable id.
        assertEquals(listOf("9"), messy.playlists.map { it.id })
    }

    @Test
    fun parseHistoryDecodesTheContractShape() {
        // The backend's listening_events never stored a video id, so
        // identity is (title, artist) and videoId arrives empty.
        val tracks = BackendPayloads.parseHistory(
            JSONObject(
                """{"tracks": [
                    {"videoId": "", "title": "Mist", "artist": "EsDeeKid",
                     "playCount": 12, "completedCount": 9,
                     "lastPlayedAt": "2026-12-01T10:15:30.000Z"},
                    {"videoId": "", "title": "Tartan", "artist": "EsDeeKid",
                     "playCount": 4, "completedCount": 4,
                     "lastPlayedAt": "2026-11-30T08:00:00+05:45"}
                ]}""",
            ),
        )
        assertEquals(2, tracks.size)
        assertEquals("", tracks[0].videoId)
        assertEquals("Mist", tracks[0].title)
        assertEquals("EsDeeKid", tracks[0].artist)
        assertEquals(12, tracks[0].playCount)
        assertEquals(9, tracks[0].completedCount)
        assertEquals(
            java.time.Instant.parse("2026-12-01T10:15:30.000Z").toEpochMilli(),
            tracks[0].lastPlayedAtMillis,
        )
        assertEquals(
            java.time.Instant.parse("2026-11-30T02:15:00.000Z").toEpochMilli(),
            tracks[1].lastPlayedAtMillis,
        )
    }

    @Test
    fun parseHistoryToleratesMissingAndMalformedEntries() {
        assertTrue(BackendPayloads.parseHistory(JSONObject("""{"ok":true}""")).isEmpty())

        val messy = BackendPayloads.parseHistory(
            JSONObject(
                """{"tracks": [
                    {"playCount": 3},
                    {"title": "Kept", "artist": "A", "playCount": -2,
                     "completedCount": 3, "lastPlayedAt": "not-a-date"},
                    "junk"
                ]}""",
            ),
        )
        // The metadata-less entry and the non-object are skipped; the
        // kept entry clamps its negative count and zeroes its bad date.
        assertEquals(1, messy.size)
        assertEquals("Kept", messy.single().title)
        assertEquals(0, messy.single().playCount)
        assertEquals(3, messy.single().completedCount)
        assertEquals(0L, messy.single().lastPlayedAtMillis)
    }

    @Test
    fun parseSharedPlaylistReadsNameOwnerAndTracks() {
        val shared = BackendPayloads.parseSharedPlaylist(
            JSONObject(
                """{"name": "Chill Mix", "ownerName": "Alice", "tracks": [
                    {"videoId": "dQw4w9WgXcQ", "title": "Prague", "artist": "A", "durationSec": 142},
                    {"videoId": "", "title": "Local Rip", "artist": "B"}
                ]}""",
            ),
        )
        assertEquals("Chill Mix", shared?.name)
        assertEquals("Alice", shared?.ownerName)
        assertEquals(2, shared?.tracks?.size)
        assertEquals("dQw4w9WgXcQ", shared?.tracks?.get(0)?.videoId)
        assertEquals(142, shared?.tracks?.get(0)?.durationSec)
        // Empty videoId is the backend's "match me" convention, kept as-is.
        assertEquals("", shared?.tracks?.get(1)?.videoId)
        assertEquals(null, shared?.tracks?.get(1)?.durationSec)
    }

    @Test
    fun parseSharedPlaylistToleratesMalformedEntries() {
        val shared = BackendPayloads.parseSharedPlaylist(
            JSONObject(
                """{"name": "  Messy  ", "tracks": [
                    {"title": "", "artist": ""},
                    "junk",
                    {"videoId": "not a video id!", "title": " Kept ", "artist": " C ",
                     "durationSec": -5},
                    {"videoId": "dQw4w9WgXcQ", "title": "Also kept", "artist": "D",
                     "durationSec": 999999}
                ]}""",
            ),
        )
        assertEquals("Messy", shared?.name)
        assertEquals("", shared?.ownerName)
        assertEquals(2, shared?.tracks?.size)
        // A non-YouTube-shaped videoId degrades to match-me, strings
        // trim, and out-of-range durations drop to null.
        assertEquals("", shared?.tracks?.get(0)?.videoId)
        assertEquals("Kept", shared?.tracks?.get(0)?.title)
        assertEquals("C", shared?.tracks?.get(0)?.artist)
        assertEquals(null, shared?.tracks?.get(0)?.durationSec)
        assertEquals(null, shared?.tracks?.get(1)?.durationSec)
    }

    @Test
    fun parseSharedPlaylistCapsTrackCountAndClampsStrings() {
        val tracksJson = (1..600).joinToString(",") {
            """{"videoId": "", "title": "Song $it", "artist": "A"}"""
        }
        val shared = BackendPayloads.parseSharedPlaylist(
            JSONObject("""{"name": "${"n".repeat(300)}", "tracks": [$tracksJson]}"""),
        )
        assertEquals(BackendPayloads.MAX_SHARED_TRACKS, shared?.tracks?.size)
        assertEquals(200, shared?.name?.length)
    }

    @Test
    fun parseSharedPlaylistRejectsNonPlaylistPayloads() {
        assertEquals(null, BackendPayloads.parseSharedPlaylist(JSONObject("""{"ok": true}""")))
        assertEquals(null, BackendPayloads.parseSharedPlaylist(JSONObject("""{"error": "not found"}""")))
        // A name with no track list is still a (empty) shared playlist.
        val empty = BackendPayloads.parseSharedPlaylist(JSONObject("""{"name": "Empty One"}"""))
        assertEquals("Empty One", empty?.name)
        assertTrue(empty?.tracks?.isEmpty() == true)
    }
}

package app.tunvio.data.localmusic

import com.google.common.truth.Truth.assertThat
import app.tunvio.data.generate.GeneratedTrack
import app.tunvio.data.generate.LocalAudioFormats
import app.tunvio.data.generate.isLocalFile
import app.tunvio.playback.toPlayableTrack
import org.junit.Test

/** "Local songs" helpers (format filter, naming fallback, playback mapping). */
class LocalSongsTest {

    private val path = "/data/user/0/app.tunvio/files/local_music/0123abcd.flac"

    @Test
    fun supportedFormatsCoverTheCommonOnes() {
        listOf("a.mp3", "b.FLAC", "c.wav", "d.ogg", "e.opus", "f.m4a", "g.aac").forEach {
            assertThat(LocalAudioFormats.isSupported(it)).isTrue()
        }
        listOf("a.aiff", "b.ape", "c.wma", "d.dsf", "cover.jpg", "lyrics.lrc", "noext").forEach {
            assertThat(LocalAudioFormats.isSupported(it)).isFalse()
        }
        assertThat(LocalAudioFormats.UNSUPPORTED_AUDIO).containsAtLeast("aiff", "ape", "wma", "dsf")
        assertThat(LocalAudioFormats.mimeFor("x.FLAC")).isEqualTo("audio/flac")
        assertThat(LocalAudioFormats.mimeFor("x.mp3")).isEqualTo("audio/mpeg")
    }

    @Test
    fun lrcSidecarSharesTheBaseName() {
        assertThat(LocalAudioFormats.lrcPathFor(path))
            .isEqualTo("/data/user/0/app.tunvio/files/local_music/0123abcd.lrc")
    }

    @Test
    fun importedPathAcceptsPlainAndFileUriForms() {
        assertThat(LocalAudioFormats.importedPathOrNull(path)).isEqualTo(path)
        assertThat(LocalAudioFormats.importedPathOrNull("file://$path")).isEqualTo(path)
        // Downloads, YouTube urls and content URIs are not imports.
        assertThat(LocalAudioFormats.importedPathOrNull("/storage/emulated/0/Music/Tunvio/a.flac")).isNull()
        assertThat(LocalAudioFormats.importedPathOrNull("https://music.youtube.com/watch?v=abcdefghijk")).isNull()
        assertThat(LocalAudioFormats.importedPathOrNull("content://x/local_music/a.flac")).isNull()
        assertThat(LocalAudioFormats.importedPathOrNull(null)).isNull()
    }

    @Test
    fun localTrackMapsToDirectFilePlayback() {
        val track = GeneratedTrack(name = "Song", artist = "Band", album = "LP", artworkUrl = "file:///x/art/1.img", url = path)
        assertThat(track.isLocalFile()).isTrue()
        val playable = track.toPlayableTrack()
        assertThat(playable.playbackUrl).isEqualTo(path)
        assertThat(playable.playbackMimeType).isEqualTo("audio/flac")
        assertThat(playable.videoId).isNull()
        assertThat(playable.artworkUrl).isEqualTo("file:///x/art/1.img")
    }

    @Test
    fun streamingTrackIsNotLocal() {
        assertThat(GeneratedTrack(name = "a", artist = "b", url = "").isLocalFile()).isFalse()
        assertThat(GeneratedTrack(name = "a", artist = "b", url = "https://www.last.fm/x").isLocalFile()).isFalse()
    }

    @Test
    fun fileNameFallbackSplitsArtistAndTitle() {
        assertThat(LocalMusicNaming.fromFileName("01 - Daft Punk - One More Time.flac"))
            .isEqualTo(LocalMusicNaming.Names("One More Time", "Daft Punk"))
        assertThat(LocalMusicNaming.fromFileName("Air - La Femme d'Argent.mp3"))
            .isEqualTo(LocalMusicNaming.Names("La Femme d'Argent", "Air"))
        assertThat(LocalMusicNaming.fromFileName("07. Intro.wav"))
            .isEqualTo(LocalMusicNaming.Names("Intro", null))
        // A number that is part of the name stays.
        assertThat(LocalMusicNaming.fromFileName("2Pac - Changes.mp3"))
            .isEqualTo(LocalMusicNaming.Names("Changes", "2Pac"))
        assertThat(LocalMusicNaming.fromFileName("1999.flac"))
            .isEqualTo(LocalMusicNaming.Names("1999", null))
    }

    @Test
    fun garbledTagTitlesFallBackToFileName() {
        // Title tag that just repeats the file name (with or without extension) is garbled.
        assertThat(LocalMusicNaming.cleanTagTitle("01 - Daft Punk - One More Time.flac", "01 - Daft Punk - One More Time.flac")).isNull()
        assertThat(LocalMusicNaming.cleanTagTitle("01 - Daft Punk - One More Time", "01 - Daft Punk - One More Time.flac")).isNull()
        assertThat(LocalMusicNaming.cleanTagTitle("/storage/emulated/0/Music/Song.mp3", "Song.mp3")).isNull()
        assertThat(LocalMusicNaming.cleanTagTitle(null, "x.mp3")).isNull()
        assertThat(LocalMusicNaming.cleanTagTitle("  ", "x.mp3")).isNull()
        // A different file name as title keeps its de-extended form.
        assertThat(LocalMusicNaming.cleanTagTitle("Song.mp3", "Other Name.flac")).isEqualTo("Song")
        // Real titles pass through untouched, dots and all.
        assertThat(LocalMusicNaming.cleanTagTitle("One More Time", "x.flac")).isEqualTo("One More Time")
        assertThat(LocalMusicNaming.cleanTagTitle("B.Y.O.B", "x.mp3")).isEqualTo("B.Y.O.B")
    }

    @Test
    fun garbledTagArtistsAreDropped() {
        assertThat(LocalMusicNaming.cleanTagArtist("x.mp3", "x.mp3")).isNull()
        assertThat(LocalMusicNaming.cleanTagArtist("/storage/emulated/0/Music", "x.mp3")).isNull()
        assertThat(LocalMusicNaming.cleanTagArtist(null, "x.mp3")).isNull()
        assertThat(LocalMusicNaming.cleanTagArtist("Daft Punk", "x.flac")).isEqualTo("Daft Punk")
    }

    @Test
    fun folderGroupingUsesOriginThenPath() {
        val imported = GeneratedTrack(name = "A", artist = "x", url = "/data/user/0/app.tunvio/files/local_music/aa.flac")
        val downloaded = GeneratedTrack(name = "B", artist = "x", url = "/storage/emulated/0/Music/Tunvio/b.mp3")
        val legacy = GeneratedTrack(name = "C", artist = "x", url = "/storage/emulated/0/Music/KatMusic/c.mp3")
        val stream = GeneratedTrack(name = "D", artist = "x", url = "")
        val groups = LocalFolderGrouping.group(
            listOf(imported, downloaded, legacy, stream),
            origins = mapOf(imported.url to "Music/Albums"),
        )
        // Streaming tracks are excluded; folders sort A-Z.
        assertThat(groups.map { it.name })
            .containsExactly("Music/Albums", "Music/KatMusic", "Music/Tunvio")
            .inOrder()
        assertThat(groups.first { it.name == "Music/Albums" }.tracks).containsExactly(imported)
        // No origin recorded: the flat import folder reads as one group.
        assertThat(LocalFolderGrouping.folderNameFor(imported, emptyMap()))
            .isEqualTo(LocalFolderGrouping.IMPORTED_LABEL)
        assertThat(LocalFolderGrouping.folderNameForPath("/storage/emulated/0/Download/song.mp3"))
            .isEqualTo("Download")
        assertThat(LocalFolderGrouping.folderNameForPath("/storage/emulated/0/Music/Tunvio/Album/song.mp3"))
            .isEqualTo("Album")
    }

    @Test
    fun recentlyAddedSortsNewestFirstAndSinksUnknown() {
        val a = GeneratedTrack(name = "A", artist = "x", url = "/a.mp3")
        val b = GeneratedTrack(name = "B", artist = "x", url = "/b.mp3")
        val c = GeneratedTrack(name = "C", artist = "x", url = "/c.mp3")
        val mtimes = mapOf("/a.mp3" to 100L, "/b.mp3" to 300L)
        assertThat(LocalFolderGrouping.byRecentlyAdded(listOf(a, b, c)) { mtimes[it] ?: 0L })
            .containsExactly(b, a, c)
            .inOrder()
    }

    @Test
    fun stableIdIsDeterministicAndDistinct() {
        val a = LocalMusicNaming.stableId("tree|doc:1")
        assertThat(a).hasLength(24)
        assertThat(LocalMusicNaming.stableId("tree|doc:1")).isEqualTo(a)
        assertThat(LocalMusicNaming.stableId("tree|doc:2")).isNotEqualTo(a)
    }
}

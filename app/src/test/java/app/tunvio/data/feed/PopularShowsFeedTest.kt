package app.tunvio.data.feed

import com.google.common.truth.Truth.assertThat
import app.tunvio.data.generate.TasteProfileProvider
import app.tunvio.data.local.MiscSettings
import app.tunvio.data.local.SettingsPreferences
import app.tunvio.data.music.HomeChip
import app.tunvio.data.music.HomePage
import app.tunvio.data.music.HomeShelf
import app.tunvio.data.music.HomeShelfItem
import app.tunvio.data.music.StreamApi
import app.tunvio.data.playlist.PlaylistRepository
import app.tunvio.data.podcast.PodcastRepository
import app.tunvio.data.repository.HomeRepository
import app.tunvio.data.repository.RelatedGraphRepository
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class PopularShowsFeedTest {

    private val innerTube: StreamApi = mockk(relaxed = true)
    private val relatedGraph: RelatedGraphRepository = mockk(relaxed = true)
    private val homeRepository: HomeRepository = mockk(relaxed = true)
    private val tasteProfileProvider: TasteProfileProvider = mockk(relaxed = true)
    private val playlistRepository: PlaylistRepository = mockk(relaxed = true)
    private val podcastRepository: PodcastRepository = mockk(relaxed = true)
    private val settingsPreferences: SettingsPreferences = mockk(relaxed = true)
    private val songPlayStatsRepository: app.tunvio.data.repository.SongPlayStatsRepository = mockk(relaxed = true)
    private val tastePickPreferences: app.tunvio.data.local.TastePickPreferences = mockk(relaxed = true)

    private fun createRepository(): FeedRepository {
        return FeedRepository(
            innerTube,
            relatedGraph,
            homeRepository,
            tasteProfileProvider,
            playlistRepository,
            podcastRepository,
            settingsPreferences,
            songPlayStatsRepository,
            tastePickPreferences,
        )
    }

    private fun createShows(count: Int): List<HomeShelfItem.PodcastShow> {
        return (1..count).map { i ->
            HomeShelfItem.PodcastShow(
                browseId = "MPSP_show_$i",
                title = "Show Number $i",
                author = "Author $i",
                artworkUrl = "https://example.com/show_$i.jpg",
            )
        }
    }

    @Before
    fun setUp() {
        coEvery { settingsPreferences.settings } returns MutableStateFlow(MiscSettings(podcastsEnabled = true))
        coEvery { tastePickPreferences.current() } returns app.tunvio.data.local.TastePickState()
        coEvery { homeRepository.fetchRecentTracks(any(), any(), any(), any()) } returns Result.success(
            app.tunvio.data.repository.RecentTracksPage(
                nowPlaying = null,
                tracks = emptyList(),
                page = 1,
                totalPages = 1,
            )
        )
        coEvery { homeRepository.fetchFriends(any()) } returns Result.success(emptyList())
        coEvery { innerTube.fetchHomePage() } returns HomePage(
            shelves = emptyList(),
            chips = listOf(HomeChip(title = "Podcasts", params = "podcast_params_1")),
        )
    }

    @Test
    fun popularShows_sampleSize_isAtMost10() = runTest {
        val raw28Shows = createShows(28)
        coEvery { innerTube.fetchHomeChip(any()) } returns HomePage(
            shelves = listOf(
                HomeShelf(
                    title = "Shows for you",
                    items = raw28Shows,
                )
            )
        )

        val repository = createRepository()
        val feed = repository.loadFeed("test_user")

        assertThat(feed.podcastShows).hasSize(10)
        assertThat(feed.podcastShelfTitle).isEqualTo("Shows for you")
        val ids = feed.podcastShows.map { it.showId }
        val rawIds = raw28Shows.map { it.browseId }
        assertThat(rawIds).containsAtLeastElementsIn(ids)
    }

    @Test
    fun popularShows_refreshGivesDifferentSample() = runTest {
        val raw28Shows = createShows(28)
        coEvery { innerTube.fetchHomeChip(any()) } returns HomePage(
            shelves = listOf(
                HomeShelf(
                    title = "Shows for you",
                    items = raw28Shows,
                )
            )
        )

        val repository = createRepository()
        val feed1 = repository.loadFeed("test_user")
        val ids1 = feed1.podcastShows.map { it.showId }

        // Second load simulates refresh
        val feed2 = repository.loadFeed("test_user")
        val ids2 = feed2.podcastShows.map { it.showId }

        assertThat(ids1).hasSize(10)
        assertThat(ids2).hasSize(10)
        // With 28 items, choosing 10 uniformly at random has negligible probability of exact identical ordered match
        val exactlyIdentical = ids1 == ids2
        assertThat(exactlyIdentical).isFalse()
    }

    @Test
    fun popularShows_remainsCachedWithinSession() = runTest {
        val raw28Shows = createShows(28)
        coEvery { innerTube.fetchHomeChip(any()) } returns HomePage(
            shelves = listOf(
                HomeShelf(
                    title = "Shows for you",
                    items = raw28Shows,
                )
            )
        )

        val repository = createRepository()
        val feed = repository.loadFeed("test_user")
        val cached = repository.getCachedFeed()

        assertThat(cached).isNotNull()
        assertThat(cached?.podcastShows).isEqualTo(feed.podcastShows)
        assertThat(cached?.podcastShelfTitle).isEqualTo(feed.podcastShelfTitle)
    }

    @Test
    fun popularShows_emptyResultHidesRow() = runTest {
        coEvery { innerTube.fetchHomeChip(any()) } returns HomePage(
            shelves = emptyList(),
        )

        val repository = createRepository()
        val feed = repository.loadFeed("test_user")

        assertThat(feed.podcastShows).isEmpty()
        assertThat(feed.podcastShelfTitle).isNull()
    }
}

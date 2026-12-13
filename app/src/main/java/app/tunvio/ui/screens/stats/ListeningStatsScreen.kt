package app.tunvio.ui.screens.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tunvio.data.repository.SongPlayStatsRepository
import app.tunvio.data.stats.ListeningEventInput
import app.tunvio.data.stats.ListeningInsight
import app.tunvio.data.stats.ListeningStatsMode
import app.tunvio.data.stats.ListeningTrackAggregateInput
import app.tunvio.data.stats.WeeklyListeningStats
import app.tunvio.data.stats.WeeklyListeningStatsEngine
import app.tunvio.playback.PlayableTrack
import app.tunvio.ui.components.ArtworkImage
import app.tunvio.ui.components.ScreenHeader
import app.tunvio.ui.components.TunvioGlassSurface
import app.tunvio.ui.screens.player.LocalMusicPlayer
import app.tunvio.ui.screens.shell.FloatingNavDefaults
import app.tunvio.ui.theme.SquircleShape
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ListeningStatsUiState(
    val loading: Boolean = true,
    val stats: WeeklyListeningStats? = null,
)

@HiltViewModel
class ListeningStatsViewModel @Inject constructor(
    private val songPlayStatsRepository: SongPlayStatsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ListeningStatsUiState())
    val state: StateFlow<ListeningStatsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                val events = runCatching { songPlayStatsRepository.playEvents() }
                    .getOrDefault(emptyList())
                    .map {
                        ListeningEventInput(
                            title = it.title,
                            artist = it.artist,
                            listenedMs = it.listenedMs,
                            completed = it.completed,
                            playedAtMillis = it.playedAtMillis,
                        )
                    }
                val aggregates = runCatching { songPlayStatsRepository.allStats() }
                    .getOrDefault(emptyList())
                    .map {
                        ListeningTrackAggregateInput(
                            title = it.title,
                            artist = it.artist,
                            artworkUrl = it.artworkUrl,
                            videoId = it.videoId,
                            totalPlayTimeMs = it.totalPlayTimeMs,
                            playCount = it.playCount,
                        )
                    }
                WeeklyListeningStatsEngine.compute(events, aggregates)
            }
            _state.value = ListeningStatsUiState(loading = false, stats = stats)
        }
    }
}

/**
 * Spotify-familiar listening-stats structure — week heading, minutes/top
 * song/top artist cards, insights row — rendered in Tunvio liquid glass.
 * Every value is real local listening data; sparse weeks fall back to an
 * honestly labelled all-time view instead of invented weekly numbers.
 */
@Composable
fun ListeningStatsScreen(
    onBack: () -> Unit,
    onOpenWrapped: () -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    viewModel: ListeningStatsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stats = state.stats
    val player = LocalMusicPlayer.current

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Listening stats",
            subtitle = "Your Tunvio week",
            onBack = onBack,
        )
        when {
            state.loading || stats == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            stats.mode == ListeningStatsMode.EMPTY -> {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = FloatingNavDefaults.contentBottomPadding(),
                    ),
                ) {
                    item(key = "empty") {
                        TunvioGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            tintColor = MaterialTheme.colorScheme.primary,
                        ) {
                            Column(
                                Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    Icons.Filled.BarChart,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "Your week starts with one song",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Text(
                                    "Play something and Tunvio will build your minutes, top song, top artist and insights from real listening.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = FloatingNavDefaults.contentBottomPadding(),
                    ),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "heading") {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                if (stats.mode == ListeningStatsMode.WEEK) "This week" else "All time",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                if (stats.mode == ListeningStatsMode.WEEK) {
                                    formatWeekRange(stats)
                                } else {
                                    "Your week is still warming up · ${formatWeekRange(stats)}"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    item(key = "hero_cards") {
                        Row(
                            Modifier.fillMaxWidth().height(392.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                Modifier.weight(1f).fillMaxHeight(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                MinutesCard(stats, Modifier.weight(0.82f))
                                TopArtistCard(
                                    stats = stats,
                                    modifier = Modifier.weight(1.18f),
                                    onClick = { stats.topArtist?.let { onOpenArtist(it.name) } },
                                )
                            }
                            TopSongCard(
                                stats = stats,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                onClick = {
                                    stats.topSong?.let { song ->
                                        player.play(
                                            PlayableTrack(
                                                title = song.title,
                                                artist = song.artist,
                                                artworkUrl = song.artworkUrl,
                                                videoId = song.videoId,
                                            ),
                                            sourceLabel = "Listening stats",
                                            startRadio = true,
                                        )
                                    }
                                },
                            )
                        }
                    }

                    item(key = "insights_heading") {
                        Text(
                            "Your latest insights",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    item(key = "insights") {
                        val cards = remember(stats) { insightCards(stats) }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(end = 4.dp),
                        ) {
                            items(cards, key = { it.title }) { card ->
                                InsightCard(card)
                            }
                        }
                    }

                    item(key = "wrapped") {
                        TunvioGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            tintColor = Color(0xFF7C4DFF),
                            onClick = onOpenWrapped,
                        ) {
                            Row(
                                Modifier.padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(Color(0xFF7C4DFF), Color(0xFF00BFA5)),
                                            ),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        tint = Color.White,
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Your Wrapped",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        "Your year in music, told as a story",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForwardIos,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MinutesCard(stats: WeeklyListeningStats, modifier: Modifier = Modifier) {
    TunvioGlassSurface(
        modifier = modifier.fillMaxWidth(),
        tintColor = MaterialTheme.colorScheme.primary,
    ) {
        Column(
            Modifier.fillMaxSize().padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "Minutes listened",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
            Column {
                Text(
                    formatCount(stats.totalMinutes),
                    fontSize = 52.sp,
                    lineHeight = 54.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                )
                Text(
                    "${formatCount(stats.totalPlays.toLong())} plays",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TopSongCard(
    stats: WeeklyListeningStats,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val song = stats.topSong
    TunvioGlassSurface(
        modifier = modifier,
        tintColor = MaterialTheme.colorScheme.secondary,
        onClick = if (song != null) onClick else null,
    ) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Top song",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForwardIos,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                song?.title ?: "Keep listening",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                song?.artist ?: "Your top song will land here",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                ArtworkImage(
                    name = song?.title ?: "Tunvio",
                    artist = song?.artist ?: "",
                    embeddedUrl = song?.artworkUrl,
                    fallbackIcon = Icons.Filled.MusicNote,
                    modifier = Modifier.fillMaxSize().clip(SquircleShape(18.dp)),
                )
                if (song != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = "Play top song",
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
            if (song != null) {
                Text(
                    "${song.plays} plays · ${song.minutes} min",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun TopArtistCard(
    stats: WeeklyListeningStats,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val artist = stats.topArtist
    TunvioGlassSurface(
        modifier = modifier.fillMaxWidth(),
        tintColor = MaterialTheme.colorScheme.tertiary,
        onClick = if (artist != null) onClick else null,
    ) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Top artist",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForwardIos,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                artist?.name ?: "Keep listening",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                ArtworkImage(
                    name = artist?.name ?: "Tunvio",
                    artist = artist?.name ?: "",
                    embeddedUrl = artist?.artworkUrl,
                    fallbackIcon = Icons.Filled.Mic,
                    modifier = Modifier.size(132.dp).clip(CircleShape),
                )
            }
            if (artist != null) {
                Text(
                    "${artist.plays} plays · ${artist.songCount} songs",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

private data class InsightCardData(
    val title: String,
    val value: String,
    val detail: String,
    val icon: ImageVector,
    val tint: Color,
)

private fun insightCards(stats: WeeklyListeningStats): List<InsightCardData> {
    val cards = stats.insights.map { insight ->
        when (insight.kind) {
            ListeningInsight.Kind.BUSIEST_DAY -> InsightCardData(
                "Busiest day", insight.value, insight.detail,
                Icons.Filled.History, Color(0xFF00BFA5),
            )
            ListeningInsight.Kind.NIGHT_SHARE -> InsightCardData(
                "Night listening", insight.value, insight.detail,
                Icons.Filled.Nightlight, Color(0xFF7C4DFF),
            )
            ListeningInsight.Kind.NEW_ARTISTS -> InsightCardData(
                "New artists", insight.value, insight.detail,
                Icons.Filled.AutoAwesome, Color(0xFFFF8A00),
            )
            ListeningInsight.Kind.COMPLETION_RATE -> InsightCardData(
                "Played through", insight.value, insight.detail,
                Icons.Filled.CheckCircle, Color(0xFF00C853),
            )
        }
    }.toMutableList()
    if (cards.size < 3) {
        cards += InsightCardData(
            "Songs in rotation",
            formatCount(stats.uniqueSongs.toLong()),
            "different songs ${if (stats.mode == ListeningStatsMode.WEEK) "this week" else "all time"}",
            Icons.Filled.MusicNote,
            Color(0xFF2979FF),
        )
        cards += InsightCardData(
            "Artists in rotation",
            formatCount(stats.uniqueArtists.toLong()),
            "different artists ${if (stats.mode == ListeningStatsMode.WEEK) "this week" else "all time"}",
            Icons.Filled.Mic,
            Color(0xFFD500F9),
        )
    }
    return cards
}

@Composable
private fun InsightCard(card: InsightCardData) {
    TunvioGlassSurface(
        modifier = Modifier.size(width = 168.dp, height = 196.dp),
        tintColor = card.tint,
    ) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(card.tint.copy(alpha = 0.28f), Color.Transparent),
                ),
            ),
        ) {
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape)
                        .background(card.tint.copy(alpha = 0.24f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(card.icon, contentDescription = null, tint = card.tint)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        card.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        card.value,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        card.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun formatWeekRange(stats: WeeklyListeningStats): String {
    val start = stats.weekStart
    val end = stats.weekEnd
    val month = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())
    return if (start.month == end.month) {
        "${start.format(month)} ${start.dayOfMonth}–${end.dayOfMonth}"
    } else {
        "${start.format(month)} ${start.dayOfMonth} – ${end.format(month)} ${end.dayOfMonth}"
    }
}

private fun formatCount(value: Long): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

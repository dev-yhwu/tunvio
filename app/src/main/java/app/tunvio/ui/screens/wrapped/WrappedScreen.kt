package app.tunvio.ui.screens.wrapped

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunvio.R
import app.tunvio.data.wrapped.TimeBucket
import app.tunvio.data.wrapped.WrappedSlide
import app.tunvio.data.wrapped.WrappedStats
import app.tunvio.ui.components.TunvioGlassSurface
import app.tunvio.ui.theme.SquircleShape
import coil.compose.AsyncImage
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private const val SLIDE_DURATION_MS = 6_000

private val Ink = Color(0xFF0B0B10)
private val MutedWhite = Color.White.copy(alpha = 0.78f)

private fun parseHexColor(hex: String?): Color? =
    hex?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }

/** Deep, readable version of an artwork accent for slide backgrounds. */
private fun deepened(accent: Color): Color = lerp(accent, Ink, 0.45f)

private fun slideBackground(
    slide: WrappedSlide,
    songAccent: Color?,
    artistAccent: Color?,
): Color = when (slide) {
    WrappedSlide.OPENER -> Color(0xFF3B1D6E)
    WrappedSlide.MINUTES -> Color(0xFF0E4D4A)
    WrappedSlide.TOP_SONG -> songAccent?.let(::deepened) ?: Color(0xFF6E1D3B)
    WrappedSlide.TOP_SONGS -> Color(0xFF1D3B6E)
    WrappedSlide.TOP_ARTIST -> artistAccent?.let(::deepened) ?: Color(0xFF6E4A1D)
    WrappedSlide.TOP_ARTISTS -> Color(0xFF1E4D2E)
    WrappedSlide.BUSIEST_DAY -> Color(0xFF14456E)
    WrappedSlide.ARCHETYPE -> Color(0xFF5A1D6E)
    WrappedSlide.STARTING -> Color(0xFF2E2E3A)
    WrappedSlide.SUMMARY -> songAccent?.let(::deepened) ?: Color(0xFF3B1D6E)
}

/**
 * Tunvio Wrapped: a full-screen listening story built only from real
 * local stats. Tap right/left or swipe to move, hold to pause,
 * auto-advances like a story. Animations are deliberately light —
 * animate*AsState / Animatable only, no blur, no infinite loops.
 */
@Composable
fun WrappedScreen(
    onBack: () -> Unit,
    viewModel: WrappedViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stats = state.stats
    val context = LocalContext.current

    Box(Modifier.fillMaxSize().background(Ink)) {
        if (stats == null) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = Color.White)
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.wrapped_loading),
                    color = MutedWhite,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            return@Box
        }

        val slides = stats.slides
        var index by remember(slides) { mutableIntStateOf(0) }
        var forward by remember { mutableStateOf(true) }
        var held by remember { mutableStateOf(false) }
        val progress = remember { Animatable(0f) }
        val current = slides[index.coerceIn(0, slides.lastIndex)]
        val isLast = index >= slides.lastIndex

        fun goTo(target: Int) {
            val clamped = target.coerceIn(0, slides.lastIndex)
            if (clamped != index) {
                forward = clamped > index
                index = clamped
            }
        }

        // Auto-advance with pause-on-hold. The summary slide waits for
        // the user (share / replay), it never advances away.
        LaunchedEffect(index) { progress.snapTo(0f) }
        LaunchedEffect(index, held) {
            if (held || isLast) return@LaunchedEffect
            val remaining = ((1f - progress.value) * SLIDE_DURATION_MS).toInt()
            if (remaining <= 0) {
                goTo(index + 1)
            } else {
                progress.animateTo(1f, tween(remaining, easing = FastOutSlowInEasing))
                if (progress.value >= 1f) goTo(index + 1)
            }
        }

        val songAccent = parseHexColor(state.songAccentHex)
        val artistAccent = parseHexColor(state.artistAccentHex)
        val background by animateColorAsState(
            targetValue = slideBackground(current, songAccent, artistAccent),
            animationSpec = tween(600),
            label = "wrappedBackground",
        )

        val topBarPx = with(LocalDensity.current) { 110.dp.toPx() }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(listOf(background, lerp(background, Ink, 0.55f))),
                )
                .pointerInput(slides, index) {
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDrag = 0f },
                        onDragEnd = {
                            when {
                                totalDrag < -80f -> goTo(index + 1)
                                totalDrag > 80f -> goTo(index - 1)
                            }
                        },
                    ) { _, dragAmount -> totalDrag += dragAmount }
                }
                .pointerInput(slides, index) {
                    detectTapGestures(
                        onPress = {
                            held = true
                            tryAwaitRelease()
                            held = false
                        },
                        onTap = { offset ->
                            // Top bar (close button) and the summary
                            // slide's buttons own their taps.
                            if (offset.y < topBarPx) return@detectTapGestures
                            if (current == WrappedSlide.SUMMARY) return@detectTapGestures
                            if (offset.x < size.width * 0.32f) goTo(index - 1)
                            else goTo(index + 1)
                        },
                    )
                },
        ) {
            AnimatedContent(
                targetState = current,
                transitionSpec = {
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(tween(380)) { dir * it / 3 } + fadeIn(tween(380)))
                        .togetherWith(
                            slideOutHorizontally(tween(380)) { -dir * it / 3 } + fadeOut(tween(300)),
                        )
                },
                label = "wrappedSlide",
            ) { slide ->
                SlideContent(
                    slide = slide,
                    stats = stats,
                    username = state.username,
                    songAccent = songAccent,
                    artistAccent = artistAccent,
                    sharing = state.sharing,
                    onShare = {
                        val accent = (artistAccent ?: songAccent ?: Color(0xFF7C4DFF)).toArgb()
                        viewModel.share(context, accent)
                    },
                    onReplay = { goTo(0) },
                )
            }

            // Story progress bars + close.
            Column(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    slides.forEachIndexed { i, _ ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.28f)),
                        ) {
                            val fraction = when {
                                i < index -> 1f
                                i == index -> if (isLast) 1f else progress.value
                                else -> 0f
                            }
                            Box(
                                Modifier
                                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .background(Color.White),
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(R.drawable.tunvio_logo),
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(R.string.wrapped_opener_kicker),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.wrapped_close),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

/** Staggered fade-and-rise entrance for slide text blocks. */
@Composable
private fun Stagger(order: Int, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(order * 130L)
        shown = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "staggerAlpha",
    )
    val rise by animateFloatAsState(
        targetValue = if (shown) 0f else 36f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "staggerRise",
    )
    Box(Modifier.alpha(alpha).offset { IntOffset(0, rise.roundToInt()) }) { content() }
}

/** Artwork with a scale/fade entrance; plain surface when no stored art. */
@Composable
private fun WrappedArtwork(url: String?, modifier: Modifier = Modifier) {
    var shown by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url) { shown = true }
    val scale by animateFloatAsState(
        targetValue = if (shown) 1f else 0.82f,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "artworkScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(700),
        label = "artworkAlpha",
    )
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            .clip(RoundedCornerShape(28.dp))
            .background(Color.White.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Filled.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(72.dp),
            )
        }
    }
}

@Composable
private fun Kicker(text: String) {
    Text(
        text.uppercase(Locale.ROOT),
        color = MutedWhite,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.sp,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun playsLabel(count: Int): String =
    if (count == 1) stringResource(R.string.wrapped_play_count_one)
    else stringResource(R.string.wrapped_plays_count, count)

private fun formatCount(value: Long): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

@Composable
private fun SlideContent(
    slide: WrappedSlide,
    stats: WrappedStats,
    username: String?,
    songAccent: Color?,
    artistAccent: Color?,
    sharing: Boolean,
    onShare: () -> Unit,
    onReplay: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 28.dp)
            .padding(top = 96.dp, bottom = 40.dp),
    ) {
        when (slide) {
            WrappedSlide.OPENER -> OpenerSlide(username)
            WrappedSlide.MINUTES -> MinutesSlide(stats)
            WrappedSlide.TOP_SONG -> stats.topSong?.let { song ->
                TopOneSlide(
                    kicker = stringResource(R.string.wrapped_top_song_kicker),
                    title = song.title,
                    subtitle = song.artist,
                    detail = playsLabel(song.playCount),
                    artworkUrl = song.artworkUrl,
                )
            }
            WrappedSlide.TOP_ARTIST -> stats.topArtist?.let { artist ->
                TopOneSlide(
                    kicker = stringResource(R.string.wrapped_top_artist_kicker),
                    title = artist.name,
                    subtitle = stringResource(
                        R.string.wrapped_artist_detail, artist.songCount, artist.playCount,
                    ),
                    detail = null,
                    artworkUrl = artist.artworkUrl,
                )
            }
            WrappedSlide.TOP_SONGS -> TopListSlide(
                title = stringResource(R.string.wrapped_top_songs_title),
                rows = stats.topSongs.map {
                    TopRow(it.title, it.artist, it.playCount, it.artworkUrl)
                },
            )
            WrappedSlide.TOP_ARTISTS -> TopListSlide(
                title = stringResource(R.string.wrapped_top_artists_title),
                rows = stats.topArtists.map {
                    TopRow(it.name, playsLabel(it.playCount), it.playCount, it.artworkUrl)
                },
            )
            WrappedSlide.BUSIEST_DAY -> BusiestDaySlide(stats)
            WrappedSlide.ARCHETYPE -> ArchetypeSlide(stats)
            WrappedSlide.STARTING -> StartingSlide()
            WrappedSlide.SUMMARY -> SummarySlide(stats, sharing, onShare, onReplay, songAccent, artistAccent)
        }
    }
}

@Composable
private fun ColumnScope.OpenerSlide(username: String?) {
    Spacer(Modifier.weight(1f))
    Stagger(0) {
        Box(
            Modifier.fillMaxWidth().height(300.dp),
            contentAlignment = Alignment.Center,
        ) {
            RippleRings(Modifier.fillMaxSize())
            Image(
                painter = painterResource(R.drawable.tunvio_logo),
                contentDescription = null,
                modifier = Modifier.size(104.dp),
            )
        }
    }
    Spacer(Modifier.height(24.dp))
    Stagger(1) { Kicker(stringResource(R.string.wrapped_opener_kicker)) }
    Spacer(Modifier.height(12.dp))
    Stagger(2) {
        Text(
            if (username.isNullOrBlank()) {
                stringResource(R.string.wrapped_buckle_up_guest)
            } else {
                stringResource(R.string.wrapped_buckle_up, username)
            },
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 52.sp,
            lineHeight = 56.sp,
        )
    }
    Spacer(Modifier.height(14.dp))
    Stagger(3) {
        Column {
        Text(
            stringResource(R.string.wrapped_opener_title),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            stringResource(R.string.wrapped_opener_subtitle),
            color = MutedWhite,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 6.dp),
        )
        }
    }
    Spacer(Modifier.weight(1f))
    Stagger(4) {
        Text(
            stringResource(R.string.wrapped_tap_hint),
            color = MutedWhite,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** Lightweight concentric ripple rings: one canvas, no blur stacks. */
@Composable
private fun RippleRings(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "wrappedRipples")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2_800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wrappedRipplePhase",
    )
    Canvas(modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxRadius = minOf(size.width, size.height) * 0.52f
        repeat(6) { index ->
            val fraction = (phase + index / 6f) % 1f
            drawCircle(
                color = Color.White.copy(alpha = (1f - fraction) * 0.34f),
                radius = maxRadius * fraction,
                center = center,
                style = Stroke(width = 3f),
            )
        }
        // Static inner rings keep the mark grounded between pulses.
        listOf(0.30f, 0.46f, 0.62f).forEach { fraction ->
            drawCircle(
                color = Color.White.copy(alpha = 0.16f),
                radius = maxRadius * fraction,
                center = center,
                style = Stroke(width = 2f),
            )
        }
    }
}

@Composable
private fun ColumnScope.MinutesSlide(stats: WrappedStats) {
    val useMinutes = stats.totalMinutes >= 1L
    val target = if (useMinutes) stats.totalMinutes else stats.totalListenedMs / 1_000L
    val counter = remember(target) { Animatable(0f) }
    LaunchedEffect(target) {
        counter.animateTo(target.toFloat(), tween(1_600, easing = FastOutSlowInEasing))
    }
    Spacer(Modifier.weight(1f))
    Stagger(0) { Kicker(stringResource(R.string.wrapped_minutes_kicker)) }
    Spacer(Modifier.height(8.dp))
    Text(
        formatCount(counter.value.toLong()),
        color = Color.White,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 84.sp,
        lineHeight = 88.sp,
        maxLines = 1,
    )
    Stagger(1) {
        Text(
            stringResource(
                if (useMinutes) R.string.wrapped_minutes_unit else R.string.wrapped_seconds_unit,
            ),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 32.sp,
        )
    }
    Spacer(Modifier.height(20.dp))
    Stagger(2) {
        Text(
            stringResource(
                R.string.wrapped_minutes_sub,
                formatCount(stats.totalPlays.toLong()),
                stats.uniqueSongs,
                stats.uniqueArtists,
            ),
            color = MutedWhite,
            style = MaterialTheme.typography.titleMedium,
        )
    }
    Spacer(Modifier.weight(1f))
}

@Composable
private fun ColumnScope.TopOneSlide(
    kicker: String,
    title: String,
    subtitle: String,
    detail: String?,
    artworkUrl: String?,
) {
    Stagger(0) { Kicker(kicker) }
    Spacer(Modifier.height(24.dp))
    WrappedArtwork(artworkUrl, Modifier.fillMaxWidth().height(320.dp))
    Spacer(Modifier.height(28.dp))
    Stagger(1) {
        Text(
            title,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 40.sp,
            lineHeight = 44.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(8.dp))
    Stagger(2) {
        Text(
            subtitle,
            color = MutedWhite,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (detail != null) {
        Spacer(Modifier.height(6.dp))
        Stagger(3) {
            Text(
                detail,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
    Spacer(Modifier.weight(1f))
}

private data class TopRow(
    val title: String,
    val subtitle: String,
    val plays: Int,
    val artworkUrl: String?,
)

@Composable
private fun ColumnScope.TopListSlide(title: String, rows: List<TopRow>) {
    Stagger(0) {
        Text(
            title,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 38.sp,
            lineHeight = 42.sp,
        )
    }
    Spacer(Modifier.height(28.dp))
    val maxPlays = rows.maxOfOrNull { it.plays }?.coerceAtLeast(1) ?: 1
    rows.forEachIndexed { i, row ->
        Stagger(i + 1) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${i + 1}",
                        color = MutedWhite,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp,
                        modifier = Modifier.size(width = 36.dp, height = 28.dp),
                    )
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!row.artworkUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = row.artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                Icons.Filled.MusicNote,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.7f),
                            )
                        }
                    }
                    Spacer(Modifier.size(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            row.title,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            row.subtitle,
                            color = MutedWhite,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        playsLabel(row.plays),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(8.dp))
                // Growing bar, proportional to the #1 row.
                var grown by remember(row.title) { mutableStateOf(false) }
                LaunchedEffect(row.title) {
                    delay(200L + i * 140L)
                    grown = true
                }
                val fraction by animateFloatAsState(
                    targetValue = if (grown) row.plays.toFloat() / maxPlays else 0f,
                    animationSpec = tween(800, easing = FastOutSlowInEasing),
                    label = "topBar",
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.White.copy(alpha = 0.18f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(Color.White),
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
    Spacer(Modifier.weight(1f))
}

@Composable
private fun ColumnScope.BusiestDaySlide(stats: WrappedStats) {
    val day = stats.busiestDay ?: return
    val formatted = remember(day) {
        day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()))
    }
    Spacer(Modifier.weight(1f))
    Stagger(0) { Kicker(stringResource(R.string.wrapped_busiest_kicker)) }
    Spacer(Modifier.height(14.dp))
    Stagger(1) {
        Text(
            formatted,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 44.sp,
            lineHeight = 48.sp,
        )
    }
    Spacer(Modifier.height(14.dp))
    Stagger(2) {
        Text(
            stringResource(
                R.string.wrapped_busiest_sub,
                formatCount(stats.busiestDayMinutes),
                stats.busiestDayPlays,
            ),
            color = MutedWhite,
            style = MaterialTheme.typography.titleLarge,
        )
    }
    stats.peakBucket?.let { peak ->
        Spacer(Modifier.height(18.dp))
        Stagger(3) {
            Text(
                stringResource(peak.peakLineRes()),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
    if (stats.bucketShares.isNotEmpty()) {
        Spacer(Modifier.height(32.dp))
        // Time-of-day bars: share of listened time per bucket.
        Row(
            Modifier.fillMaxWidth().height(110.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            val maxShare = stats.bucketShares.values.maxOrNull()?.coerceAtLeast(0.01) ?: 1.0
            TimeBucket.entries.forEachIndexed { i, bucket ->
                val share = stats.bucketShares[bucket] ?: 0.0
                var grown by remember(bucket) { mutableStateOf(false) }
                LaunchedEffect(bucket) {
                    delay(250L + i * 110L)
                    grown = true
                }
                val heightFraction by animateFloatAsState(
                    targetValue = if (grown) (share / maxShare).toFloat() else 0f,
                    animationSpec = tween(750, easing = FastOutSlowInEasing),
                    label = "bucketBar",
                )
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height((84f * heightFraction.coerceIn(0.04f, 1f)).dp)
                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                            .background(
                                if (bucket == stats.peakBucket) Color.White
                                else Color.White.copy(alpha = 0.35f),
                            ),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        bucketHourLabel(bucket),
                        color = MutedWhite,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
    Spacer(Modifier.weight(1f))
}

private fun bucketHourLabel(bucket: TimeBucket): String = when (bucket) {
    TimeBucket.LATE_NIGHT -> "0–5"
    TimeBucket.EARLY_MORNING -> "5–9"
    TimeBucket.MORNING -> "9–12"
    TimeBucket.AFTERNOON -> "12–17"
    TimeBucket.EVENING -> "17–22"
    TimeBucket.NIGHT -> "22–0"
}

@Composable
private fun ColumnScope.ArchetypeSlide(stats: WrappedStats) {
    Spacer(Modifier.weight(1f))
    Stagger(0) { Kicker(stringResource(R.string.wrapped_archetype_kicker)) }
    Spacer(Modifier.height(16.dp))
    Stagger(1) {
        Text(
            stringResource(stats.archetype.nameRes()),
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 52.sp,
            lineHeight = 56.sp,
        )
    }
    Spacer(Modifier.height(16.dp))
    Stagger(2) {
        Text(
            stringResource(stats.archetype.descriptionRes()),
            color = MutedWhite,
            style = MaterialTheme.typography.titleLarge,
        )
    }
    Spacer(Modifier.height(32.dp))
    Stagger(3) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(
                    R.string.wrapped_repeat_line,
                    (stats.repeatRate * 100).roundToInt(),
                ),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(
                    R.string.wrapped_skip_line,
                    (stats.skipRate * 100).roundToInt(),
                ),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
    Spacer(Modifier.weight(1f))
}

@Composable
private fun ColumnScope.StartingSlide() {
    Spacer(Modifier.weight(1f))
    Stagger(0) {
        Icon(
            Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(64.dp),
        )
    }
    Spacer(Modifier.height(24.dp))
    Stagger(1) {
        Text(
            stringResource(R.string.wrapped_starting_title),
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 42.sp,
            lineHeight = 46.sp,
        )
    }
    Spacer(Modifier.height(16.dp))
    Stagger(2) {
        Text(
            stringResource(R.string.wrapped_starting_body),
            color = MutedWhite,
            style = MaterialTheme.typography.titleMedium,
        )
    }
    Spacer(Modifier.weight(1f))
}

@Composable
private fun ColumnScope.SummarySlide(
    stats: WrappedStats,
    sharing: Boolean,
    onShare: () -> Unit,
    onReplay: () -> Unit,
    songAccent: Color?,
    artistAccent: Color?,
) {
    val swirlA = artistAccent ?: Color(0xFF7C4DFF)
    val swirlB = songAccent ?: Color(0xFF00BFA5)
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Stagger(0) {
            Text(
                stringResource(R.string.wrapped_title),
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 38.sp,
            )
        }
        Stagger(1) {
            TunvioGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = SquircleShape(28.dp),
                tintColor = swirlA,
            ) {
                Box(
                    Modifier.background(
                        Brush.linearGradient(
                            listOf(
                                swirlA.copy(alpha = 0.52f),
                                swirlB.copy(alpha = 0.30f),
                                Ink.copy(alpha = 0.18f),
                            ),
                        ),
                    ),
                ) {
                    Canvas(Modifier.matchParentSize()) {
                        val center = Offset(size.width * 0.5f, size.height * 0.20f)
                        listOf(0.18f, 0.30f, 0.44f, 0.60f).forEachIndexed { index, fraction ->
                            drawCircle(
                                color = Color.White.copy(alpha = 0.13f - index * 0.02f),
                                radius = size.width * fraction,
                                center = center,
                                style = Stroke(width = 18f),
                            )
                        }
                    }
                    Column(
                        Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Image(
                                painter = painterResource(R.drawable.tunvio_logo),
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                            )
                            Spacer(Modifier.size(10.dp))
                            Text(
                                stringResource(R.string.wrapped_opener_kicker).uppercase(Locale.ROOT),
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.5.sp,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Box(
                            Modifier.size(148.dp).clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f))
                                .padding(4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val artistArt = stats.topArtist?.artworkUrl
                            if (!artistArt.isNullOrBlank()) {
                                AsyncImage(
                                    model = artistArt,
                                    contentDescription = stats.topArtist?.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                                )
                            } else {
                                Icon(
                                    Icons.Filled.MusicNote,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.size(56.dp),
                                )
                            }
                        }
                        stats.topArtist?.let { artist ->
                            Text(
                                artist.name,
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            SummaryList(
                                title = stringResource(R.string.wrapped_summary_top_artists),
                                rows = stats.topArtists.map { it.name },
                                modifier = Modifier.weight(1f),
                            )
                            SummaryList(
                                title = stringResource(R.string.wrapped_summary_top_songs),
                                rows = stats.topSongs.map { it.title },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            SummaryRow(
                                stringResource(R.string.wrapped_summary_minutes),
                                formatCount(stats.totalMinutes),
                                Modifier.weight(1f),
                            )
                            SummaryRow(
                                stringResource(R.string.wrapped_summary_personality),
                                stringResource(stats.archetype.nameRes()),
                                Modifier.weight(1f),
                            )
                        }
                        Text(
                            buildString {
                                append(formatCount(stats.uniqueSongs.toLong()))
                                append(" ")
                                append(stringResource(R.string.wrapped_summary_songs).lowercase(Locale.ROOT))
                                append("  ·  ")
                                append(formatCount(stats.uniqueArtists.toLong()))
                                append(" ")
                                append(stringResource(R.string.wrapped_summary_artists).lowercase(Locale.ROOT))
                                if (stats.likedSongs > 0) {
                                    append("  ·  ")
                                    append(formatCount(stats.likedSongs.toLong()))
                                    append(" ")
                                    append(stringResource(R.string.wrapped_summary_liked).lowercase(Locale.ROOT))
                                }
                            },
                            color = MutedWhite,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    Stagger(2) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onShare,
                enabled = !sharing,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Ink,
                ),
                contentPadding = PaddingValues(horizontal = 20.dp),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(10.dp))
                Text(
                    stringResource(R.string.wrapped_share),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            OutlinedButton(
                onClick = onReplay,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(10.dp))
                Text(
                    stringResource(R.string.wrapped_replay),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun SummaryList(title: String, rows: List<String>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(
            title,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            style = MaterialTheme.typography.titleMedium,
        )
        if (rows.isEmpty()) {
            Text("—", color = MutedWhite, style = MaterialTheme.typography.bodyMedium)
        } else {
            rows.take(5).forEachIndexed { index, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${index + 1}",
                        color = MutedWhite,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        row,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            label,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            value,
            color = MutedWhite,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Home/Library entry card, mirroring AutoPicksCard's shape so the two
 * sit together cleanly. Label stays "Your Wrapped" past December.
 */
@Composable
fun WrappedCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            Modifier.background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFF3B1D6E).copy(alpha = 0.55f),
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ),
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF3B1D6E),
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.wrapped_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.wrapped_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

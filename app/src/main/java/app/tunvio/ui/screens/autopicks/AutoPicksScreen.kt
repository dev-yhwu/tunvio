package app.tunvio.ui.screens.autopicks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunvio.R
import app.tunvio.data.autopicks.AutoPicksPhase
import app.tunvio.data.autopicks.AutoPicksSegmentType
import app.tunvio.data.autopicks.autoPicksKey
import app.tunvio.playback.PlayableTrack
import app.tunvio.ui.components.ArtworkImage
import app.tunvio.ui.components.ScreenHeader
import app.tunvio.ui.components.adaptiveContentWidth
import app.tunvio.ui.screens.player.PlayingWaveBars
import app.tunvio.ui.screens.shell.FloatingNavDefaults

/**
 * Auto Picks: the personal radio screen. One segment card (the DJ line,
 * spoken and shown), one big play button, Switch it up, the voice
 * toggle, and the current segment's tracks. Playback itself runs
 * through the shared player, so the mini player, Glass player and
 * notification are the same as everywhere else.
 */
@Composable
fun AutoPicksScreen(
    onBack: () -> Unit,
    viewModel: AutoPicksViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playback by viewModel.player.chromeState.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { viewModel.prepareVoice() }
    val isActive = state.phase == AutoPicksPhase.ACTIVE
    val isStarting = state.phase == AutoPicksPhase.STARTING
    val currentKey = playback.current?.let { autoPicksKey(it.title, it.artist) }

    Column(
        Modifier
            .fillMaxSize()
            .adaptiveContentWidth(maxWidth = 860.dp),
    ) {
        ScreenHeader(
            title = stringResource(R.string.auto_picks_title),
            subtitle = stringResource(R.string.auto_picks_subtitle),
            onBack = onBack,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = FloatingNavDefaults.contentBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "segment_card") {
                SegmentCard(
                    phase = state.phase,
                    segmentType = state.segmentType,
                    segmentArtist = state.segmentArtist,
                    segmentIndex = state.segmentIndex,
                    introLine = state.introLine,
                    voiceSpeaking = state.voiceSpeaking,
                    nextSegmentType = state.nextSegmentType,
                )
            }

            item(key = "controls") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = {
                            when {
                                isActive -> viewModel.player.togglePlayPause()
                                !isStarting -> viewModel.start()
                            }
                        },
                        enabled = !isStarting,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(72.dp),
                    ) {
                        when {
                            isStarting -> CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 3.dp,
                            )
                            isActive && playback.isPlaying -> Icon(
                                Icons.Filled.Pause,
                                contentDescription = stringResource(R.string.auto_picks_pause),
                                modifier = Modifier.size(34.dp),
                            )
                            else -> Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = if (isActive) {
                                    stringResource(R.string.auto_picks_resume)
                                } else {
                                    stringResource(R.string.auto_picks_start)
                                },
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = when {
                                isStarting -> stringResource(R.string.auto_picks_starting)
                                isActive && playback.isPlaying -> stringResource(R.string.auto_picks_now_playing)
                                isActive -> stringResource(R.string.auto_picks_resume)
                                else -> stringResource(R.string.auto_picks_start)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (isActive) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = viewModel::switchItUp,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                ) {
                                    Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(R.string.auto_picks_switch),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                TextButton(onClick = viewModel::endSession) {
                                    Text(stringResource(R.string.auto_picks_end))
                                }
                            }
                        }
                    }
                }
            }

            item(key = "voice_toggle") {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Filled.RecordVoiceOver,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.auto_picks_voice),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                stringResource(
                                    if (state.voiceEnabled) R.string.auto_picks_voice_sub_on
                                    else R.string.auto_picks_voice_sub_off,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.voiceEnabled,
                            onCheckedChange = viewModel::setVoiceEnabled,
                        )
                    }
                }
            }

            if (isActive && playback.current != null) {
                item(key = "now_playing") {
                    NowPlayingRow(
                        track = playback.current!!,
                        isPlaying = playback.isPlaying,
                        onSkipNext = { viewModel.player.next() },
                    )
                }
            }

            if (isActive && state.segmentTracks.isNotEmpty()) {
                items(
                    state.segmentTracks,
                    key = { "segment_${autoPicksKey(it.title, it.artist)}" },
                ) { track ->
                    SegmentTrackRow(
                        track = track,
                        isCurrent = autoPicksKey(track.title, track.artist) == currentKey,
                        isPlaying = playback.isPlaying,
                        onClick = { viewModel.playSegmentTrack(track) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentCard(
    phase: AutoPicksPhase,
    segmentType: AutoPicksSegmentType?,
    segmentArtist: String?,
    segmentIndex: Int,
    introLine: String,
    voiceSpeaking: Boolean,
    nextSegmentType: AutoPicksSegmentType?,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    ),
                ),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (phase) {
                    AutoPicksPhase.ACTIVE, AutoPicksPhase.STARTING -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.auto_picks_segment_label, segmentIndex.coerceAtLeast(1))
                                    .uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (voiceSpeaking) {
                                Icon(
                                    Icons.Filled.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Text(
                            text = segmentTitle(segmentType, segmentArtist),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (introLine.isNotBlank()) {
                            Text(
                                text = introLine,
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (nextSegmentType != null) {
                            Text(
                                text = stringResource(
                                    R.string.auto_picks_up_next,
                                    segmentTitle(nextSegmentType, null),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    AutoPicksPhase.EMPTY -> {
                        Text(
                            text = stringResource(R.string.auto_picks_empty_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.auto_picks_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AutoPicksPhase.IDLE -> {
                        Text(
                            text = stringResource(R.string.auto_picks_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.auto_picks_idle_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun segmentTitle(type: AutoPicksSegmentType?, artist: String?): String = when (type) {
    AutoPicksSegmentType.HEAVY_ROTATION -> stringResource(R.string.auto_picks_segment_heavy)
    AutoPicksSegmentType.THROWBACKS -> stringResource(R.string.auto_picks_segment_throwbacks)
    AutoPicksSegmentType.ARTIST_DEEP_DIVE ->
        if (artist.isNullOrBlank()) stringResource(R.string.auto_picks_segment_deep_dive)
        else stringResource(R.string.auto_picks_segment_deep_dive_named, artist)
    AutoPicksSegmentType.LIKED_MIX -> stringResource(R.string.auto_picks_segment_liked)
    AutoPicksSegmentType.DISCOVERY -> stringResource(R.string.auto_picks_segment_discovery)
    AutoPicksSegmentType.POPULAR -> stringResource(R.string.auto_picks_segment_popular)
    null -> stringResource(R.string.auto_picks_title)
}

@Composable
private fun NowPlayingRow(
    track: PlayableTrack,
    isPlaying: Boolean,
    onSkipNext: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ArtworkImage(
                name = track.title,
                artist = track.artist,
                embeddedUrl = track.artworkUrl,
                fallbackIcon = Icons.Filled.MusicNote,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isPlaying) {
                PlayingWaveBars(modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = onSkipNext) {
                Icon(
                    Icons.Filled.SkipNext,
                    contentDescription = stringResource(R.string.auto_picks_switch),
                )
            }
        }
    }
}

@Composable
private fun SegmentTrackRow(
    track: PlayableTrack,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ArtworkImage(
            name = track.title,
            artist = track.artist,
            embeddedUrl = track.artworkUrl,
            fallbackIcon = Icons.Filled.MusicNote,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp)),
        )
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isCurrent && isPlaying) {
            PlayingWaveBars(modifier = Modifier.size(32.dp))
        }
    }
}

/**
 * Compact entry card shared by Home and Library. Shows live session
 * state when Auto Picks is already playing.
 */
@Composable
fun AutoPicksCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AutoPicksViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isActive = state.phase == AutoPicksPhase.ACTIVE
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
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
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
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (isActive) Icons.Filled.GraphicEq else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.auto_picks_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (isActive) {
                            segmentTitle(state.segmentType, state.segmentArtist)
                        } else {
                            stringResource(R.string.auto_picks_card_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isActive) {
                    PlayingWaveBars(modifier = Modifier.size(36.dp))
                }
            }
        }
    }
}

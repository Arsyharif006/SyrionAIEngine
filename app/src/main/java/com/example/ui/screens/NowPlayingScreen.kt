package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.audio.AudioPlaybackState
import com.example.model.DspSettings
import com.example.model.LrcSearchCandidate
import com.example.model.MusicTrack
import com.example.ui.components.AmbientPlayerBackdrop
import com.example.ui.components.DspSettingsSheet
import com.example.ui.components.FullScreenLyricsView
import com.example.ui.components.LrcEditorSheet
import com.example.ui.components.LyricsSearchSheet
import com.example.ui.components.QueueBottomSheet
import com.example.ui.components.SinusoidalWaveDivider
import com.example.ui.components.WaveformSeekbar
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent
import kotlin.math.roundToInt

@Composable
fun NowPlayingScreen(
    playback: AudioPlaybackState,
    lyricBubbleEnabled: Boolean,
    lrcSearchResults: List<LrcSearchCandidate>,
    isSearchingLyrics: Boolean,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onSelectQueueTrack: (MusicTrack) -> Unit,
    onToggleLike: (MusicTrack) -> Unit,
    onToggleLyricBubble: () -> Unit,
    onUpdateDsp: ((DspSettings) -> DspSettings) -> Unit,
    onSearchLyrics: (String) -> Unit,
    onSelectLyricsCandidate: (MusicTrack, LrcSearchCandidate) -> Unit,
    onSaveEditedLyrics: (MusicTrack, String) -> Unit,
    onStopPlayback: () -> Unit = {}
) {
    LaunchedEffect(playback.currentTrack) {
        if (playback.currentTrack == null) {
            onBack()
        }
    }
    val track = playback.currentTrack ?: return
    var showDspSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showTrackInfo by remember { mutableStateOf(false) }
    var showFullLyrics by remember { mutableStateOf(false) }
    var showLyricsSearchSheet by remember { mutableStateOf(false) }
    var showLrcEditorSheet by remember { mutableStateOf(false) }

    val duration = playback.durationMs.coerceAtLeast(1L)
    val pos = playback.positionMs.coerceIn(0L, duration)
    val remaining = (duration - pos).coerceAtLeast(0L)

    // Subtle track-seeded accent color that shifts cleanly with each song
    val playerAccent = remember(track.id) {
        val accents = listOf(
            Color(0xFF4C8DFF),
            Color(0xFFE0566A),
            Color(0xFF5D9CFF),
            Color(0xFFD96578)
        )
        accents[(track.id.hashCode() and 0x7FFFFFFF) % accents.size]
    }

    val coverScale by animateFloatAsState(
        targetValue = if (playback.isPlaying) 1f else 0.94f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "cover_play_scale"
    )
    val playBtnScale by animateFloatAsState(
        targetValue = if (playback.isPlaying) 1.05f else 0.98f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "play_btn_scale"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientPlayerBackdrop(
            artworkUrl = track.artworkUrl,
            isPlaying = playback.isPlaying,
            accentColor = playerAccent,
            modifier = Modifier.fillMaxSize()
        )

        AnimatedContent(
            targetState = showFullLyrics,
            transitionSpec = {
                (fadeIn(tween(260)) + scaleIn(initialScale = 0.96f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow))) togetherWith
                    (fadeOut(tween(200)) + scaleOut(targetScale = 0.96f))
            },
            label = "now_playing_mode",
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) { isLyricsMode ->
            if (isLyricsMode) {
                FullScreenLyricsView(
                    track = track,
                    playback = playback,
                    onCollapse = { showFullLyrics = false },
                    onTogglePlayPause = onTogglePlayPause,
                    onSeek = onSeek,
                    onOpenLyricsSearch = { showLyricsSearchSheet = true },
                    onOpenLrcEditor = { showLrcEditorSheet = true }
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Bar: Global EQ pill | Source + Collapse | Speaker / Lyric Bubble pill
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Surface(
                                onClick = { showDspSheet = true },
                                shape = RoundedCornerShape(20.dp),
                                color = Color.White.copy(alpha = 0.10f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("player_global_eq_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Tune,
                                        contentDescription = null,
                                        tint = BunnyWhite,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Global",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = BunnyWhite
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = if (track.localPath != null) "From Library" else "From Network",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                                Text(
                                    text = track.album.ifBlank { track.genre },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BunnyWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Surface(
                                onClick = onToggleLyricBubble,
                                shape = RoundedCornerShape(20.dp),
                                color = if (lyricBubbleEnabled) playerAccent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f),
                                border = BorderStroke(
                                    1.dp,
                                    if (lyricBubbleEnabled) playerAccent.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.18f)
                                ),
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("player_lyric_bubble_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (lyricBubbleEnabled) Icons.Outlined.RadioButtonChecked else Icons.Outlined.Speaker,
                                        contentDescription = "Toggle bubble lirik",
                                        tint = BunnyWhite,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (lyricBubbleEnabled) "Lirik On" else "Speaker",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = BunnyWhite
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("player_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = "Tutup",
                                    tint = BunnyWhite
                                )
                            }

                            Surface(
                                onClick = onStopPlayback,
                                shape = RoundedCornerShape(20.dp),
                                color = Color(0x38FF5468),
                                border = BorderStroke(1.dp, Color(0xAAFF6A7A)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("player_stop_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Stop,
                                        contentDescription = "Matikan musik",
                                        tint = BunnyWhite,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Matikan",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = BunnyWhite
                                    )
                                }
                            }
                        }
                    }

                    // Center Cover Art + Live Karaoke Lyric Preview + Wave Divider
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(246.dp)
                                .graphicsLayer {
                                    scaleX = coverScale
                                    scaleY = coverScale
                                }
                                .shadow(24.dp, RoundedCornerShape(22.dp))
                                .clip(RoundedCornerShape(22.dp))
                                .background(BunnySurfaceElevated)
                                .clickable { showFullLyrics = true }
                                .testTag("player_cover_art"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (track.artworkUrl.isNotBlank()) {
                                AsyncImage(
                                    model = track.artworkUrl,
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Image(
                                    painter = painterResource(id = R.drawable.img_player_girl_1797919582908),
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        // Live Karaoke Lyric Preview + Expand Button
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { showFullLyrics = true }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val activeLineText = playback.currentLyric.ifBlank { track.title }
                                val karaokeAnnotated = remember(activeLineText, playback.currentLyricProgress) {
                                    val words = activeLineText.split(" ").filter { it.isNotBlank() }
                                    val splitIdx = if (words.size <= 1) {
                                        words.size
                                    } else {
                                        (words.size * playback.currentLyricProgress).roundToInt().coerceIn(1, words.size)
                                    }
                                    buildAnnotatedString {
                                        withStyle(SpanStyle(color = BunnyWhite, fontWeight = FontWeight.Bold)) {
                                            append(words.take(splitIdx).joinToString(" "))
                                        }
                                        if (splitIdx < words.size) {
                                            append(" ")
                                            withStyle(SpanStyle(color = Color.White.copy(alpha = 0.45f), fontWeight = FontWeight.Bold)) {
                                                append(words.drop(splitIdx).joinToString(" "))
                                            }
                                        }
                                    }
                                }
                                Text(
                                    text = karaokeAnnotated,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (playback.nextLyric.isNotBlank()) {
                                    Text(
                                        text = playback.nextLyric,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.48f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Surface(
                                onClick = { showFullLyrics = true },
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("player_expand_lyrics_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.OpenInFull,
                                        contentDescription = "Buka lirik layar penuh",
                                        tint = BunnyWhite,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        SinusoidalWaveDivider(
                            accentColor = playerAccent,
                            isPlaying = playback.isPlaying,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp)
                        )
                    }

                    // Bottom Metadata, Waveform Seekbar, Controls, and Up Next Bar
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = BunnyWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.artist}${if (track.album.isNotBlank()) " · ${track.album}" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                IconButton(
                                    onClick = { showLrcEditorSheet = true },
                                    modifier = Modifier.testTag("player_edit_lyrics_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = "Edit Lirik LRC",
                                        tint = BunnyWhite
                                    )
                                }

                                IconButton(
                                    onClick = { showTrackInfo = true },
                                    modifier = Modifier.testTag("player_info_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = "Info Lagu",
                                        tint = BunnyWhite
                                    )
                                }

                                Surface(
                                    onClick = { onToggleLike(track) },
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (track.isLiked) playerAccent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f),
                                    border = BorderStroke(1.dp, if (track.isLiked) playerAccent else Color.White.copy(alpha = 0.22f)),
                                    modifier = Modifier
                                        .height(42.dp)
                                        .testTag("player_like_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                            contentDescription = "Simpan ke Library",
                                            tint = if (track.isLiked) playerAccent else BunnyWhite,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = if (track.isLiked) "Library" else "+ Library",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = BunnyWhite
                                        )
                                    }
                                }
                            }
                        }

                        // Waveform Seekbar + Spec Row
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            WaveformSeekbar(
                                trackId = track.id,
                                positionMs = pos,
                                durationMs = duration,
                                accentColor = playerAccent,
                                onSeek = onSeek,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
                                    .testTag("player_waveform_seekbar")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = formatMs(pos),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = track.audioSpec,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.65f)
                                    )
                                    if (track.isHiRes) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = playerAccent.copy(alpha = 0.20f),
                                            border = BorderStroke(1.dp, playerAccent.copy(alpha = 0.75f))
                                        ) {
                                            Text(
                                                text = "Hi-Res",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = BunnyWhite,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "-${formatMs(remaining)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }
                        }

                        val statusHint = when {
                            !playback.errorMessage.isNullOrBlank() -> playback.errorMessage
                            playback.isBuffering -> "Memuat stream audio..."
                            else -> null
                        }
                        if (!statusHint.isNullOrBlank()) {
                            Text(
                                text = statusHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Playback Transport Row: Shuffle | Prev | Play/Pause | Next | Repeat
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = onToggleShuffle,
                                modifier = Modifier.testTag("player_shuffle_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Shuffle,
                                    contentDescription = "Acak",
                                    tint = if (playback.shuffleEnabled) playerAccent else Color.White.copy(alpha = 0.65f)
                                )
                            }

                            IconButton(
                                onClick = onPrevious,
                                modifier = Modifier
                                    .size(54.dp)
                                    .testTag("player_prev_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SkipPrevious,
                                    contentDescription = "Sebelumnya",
                                    tint = BunnyWhite,
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .graphicsLayer {
                                        scaleX = playBtnScale
                                        scaleY = playBtnScale
                                    }
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = onTogglePlayPause
                                    )
                                    .testTag("player_play_pause_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (playback.isBuffering && !playback.isPlaying) {
                                    CircularProgressIndicator(
                                        color = BunnyWhite,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(30.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (playback.isPlaying) "Jeda" else "Putar",
                                        tint = BunnyWhite,
                                        modifier = Modifier.size(40.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = onNext,
                                modifier = Modifier
                                    .size(54.dp)
                                    .testTag("player_next_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SkipNext,
                                    contentDescription = "Berikutnya",
                                    tint = BunnyWhite,
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            IconButton(
                                onClick = onToggleRepeat,
                                modifier = Modifier.testTag("player_repeat_button")
                            ) {
                                Icon(
                                    imageVector = if (playback.repeatOneEnabled) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat,
                                    contentDescription = "Ulangi",
                                    tint = if (playback.repeatOneEnabled) playerAccent else Color.White.copy(alpha = 0.65f)
                                )
                            }
                        }

                        // Up Next Queue Strip
                        val nextTrack = remember(playback.queue, track.id) {
                            val q = playback.queue
                            if (q.size <= 1) null else {
                                val idx = q.indexOfFirst { it.id == track.id }
                                q[(idx + 1).mod(q.size)]
                            }
                        }
                        Surface(
                            onClick = { showQueueSheet = true },
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.06f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .testTag("player_up_next_bar")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.MusicNote,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.7f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (nextTrack != null) "Up next · ${nextTrack.title}" else "Antrean (${playback.queue.size})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Outlined.QueueMusic,
                                    contentDescription = "Buka antrean",
                                    tint = BunnyWhite,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDspSheet) {
        DspSettingsSheet(
            dsp = playback.dsp,
            onUpdateDsp = onUpdateDsp,
            onDismiss = { showDspSheet = false }
        )
    }

    if (showQueueSheet) {
        QueueBottomSheet(
            queue = playback.queue,
            currentTrackId = track.id,
            onSelectTrack = onSelectQueueTrack,
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showTrackInfo) {
        AlertDialog(
            onDismissRequest = { showTrackInfo = false },
            containerColor = BunnySurface,
            title = { Text(track.title, color = BunnyWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Artis: ${track.artist}", color = BunnyTextSecondary)
                    if (track.album.isNotBlank()) Text("Album: ${track.album}", color = BunnyTextSecondary)
                    Text("Genre: ${track.genre}", color = BunnyTextSecondary)
                    Text("Kualitas: ${track.audioSpec}", color = BunnyTextSecondary)
                    Text("Durasi: ${formatMs(duration)}", color = BunnyTextSecondary)
                    Text(
                        text = if (track.localPath != null) "Sumber: Penyimpanan Lokal / Cache" else "Sumber: Streaming Online",
                        color = SyrionElectricBlue
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = {
                                showTrackInfo = false
                                showLyricsSearchSheet = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = SyrionMidnightAccent,
                            border = BorderStroke(1.dp, SyrionElectricBlue),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Outlined.Search, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cari Lirik", style = MaterialTheme.typography.labelMedium, color = BunnyWhite)
                            }
                        }
                        Surface(
                            onClick = {
                                showTrackInfo = false
                                showLrcEditorSheet = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = BunnySurfaceElevated,
                            border = BorderStroke(1.dp, BunnyBorderBright),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Edit LRC", style = MaterialTheme.typography.labelMedium, color = BunnyWhite)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTrackInfo = false }) {
                    Text("Tutup", color = BunnyWhite)
                }
            }
        )
    }

    if (showLyricsSearchSheet) {
        LyricsSearchSheet(
            track = track,
            candidates = lrcSearchResults,
            isSearching = isSearchingLyrics,
            onSearch = onSearchLyrics,
            onSelectCandidate = { cand -> onSelectLyricsCandidate(track, cand) },
            onDismiss = { showLyricsSearchSheet = false }
        )
    }

    if (showLrcEditorSheet) {
        LrcEditorSheet(
            track = track,
            playback = playback,
            onSeek = onSeek,
            onTogglePlayPause = onTogglePlayPause,
            onOpenAutoSearch = { showLyricsSearchSheet = true },
            onSaveLyrics = { raw -> onSaveEditedLyrics(track, raw) },
            onDismiss = { showLrcEditorSheet = false }
        )
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format("%d:%02d", totalSec / 60L, totalSec % 60L)
}

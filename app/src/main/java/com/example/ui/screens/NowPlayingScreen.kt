package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.SurroundSound
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.audio.AudioPlaybackState
import com.example.model.DspSettings
import com.example.model.MusicTrack
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playback: AudioPlaybackState,
    lyricBubbleEnabled: Boolean,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToggleLike: (MusicTrack) -> Unit,
    onToggleLyricBubble: () -> Unit,
    onUpdateDsp: ((DspSettings) -> DspSettings) -> Unit
) {
    val track = playback.currentTrack ?: return
    var showDspSheet by remember { mutableStateOf(false) }

    val duration = playback.durationMs.coerceAtLeast(1L)
    val pos = playback.positionMs.coerceIn(0L, duration)
    val bunnyScale by animateFloatAsState(
        targetValue = if (playback.isPlaying) 1.06f else 0.96f,
        animationSpec = spring(),
        label = "bunny_play_scale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
    ) {
        // Large blended Album Art background
        if (track.artworkUrl.isNotBlank()) {
            AsyncImage(
                model = track.artworkUrl,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.92f)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.85f)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x99000000),
                            Color(0x22000000),
                            Color(0xBB000000),
                            BunnyBlack
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("player_back_button")) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "Tutup",
                        tint = BunnyWhite
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = BunnyWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD0D0D8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row {
                    IconButton(
                        onClick = onToggleLyricBubble,
                        modifier = Modifier.testTag("player_lyric_bubble_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RadioButtonChecked,
                            contentDescription = "Toggle bubble lirik mengambang",
                            tint = if (lyricBubbleEnabled) BunnyWhite else BunnyTextSecondary
                        )
                    }
                    IconButton(
                        onClick = { onToggleLike(track) },
                        modifier = Modifier.testTag("player_like_button")
                    ) {
                        Icon(
                            imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = "Suka",
                            tint = BunnyWhite
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Middle: Lyrics + Hi-Res on left, Anime Headphone Girl + Spectrum Bars on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = playback.currentLyric.ifBlank { track.title },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = BunnyWhite,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (playback.nextLyric.isNotBlank()) {
                            Text(
                                text = playback.nextLyric,
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (track.isHiRes) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = SyrionMidnightAccent.copy(alpha = 0.25f),
                                border = BorderStroke(1.dp, SyrionElectricBlue)
                            ) {
                                Text(
                                    text = "Hi-Res",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = BunnyWhite,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = track.audioSpec,
                        style = MaterialTheme.typography.labelMedium,
                        color = BunnyTextSecondary
                    )
                }

                // Anime headphone girl + animated spectrum visualizer
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.width(156.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_player_girl_1797919582908),
                        contentDescription = "Ilustrasi pemutar musik",
                        contentScale = ContentScale.Crop,
                        colorFilter = ColorFilter.tint(Color(0xFF6B8CD6), BlendMode.Modulate),
                        modifier = Modifier
                            .size(132.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                    ) {
                        val bars = playback.spectrumBars
                        val barCount = bars.size
                        val slot = size.width / barCount
                        val barW = (slot * 0.56f).coerceAtLeast(2f)
                        bars.forEachIndexed { idx, amp ->
                            val barH = (amp * size.height).coerceAtLeast(3.dp.toPx())
                            drawRoundRect(
                                color = SyrionElectricBlue.copy(alpha = 0.9f),
                                topLeft = Offset(idx * slot, size.height - barH),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(2f, 2f)
                            )
                        }
                    }
                }
            }

            // Seekbar + timestamps
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = pos.toFloat(),
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..duration.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = BunnyWhite,
                        activeTrackColor = SyrionElectricBlue,
                        inactiveTrackColor = BunnyBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatMs(pos),
                        style = MaterialTheme.typography.labelMedium,
                        color = BunnyTextSecondary
                    )
                    Text(
                        text = formatMs(duration),
                        style = MaterialTheme.typography.labelMedium,
                        color = BunnyTextSecondary
                    )
                }
            }

            if (!playback.errorMessage.isNullOrBlank()) {
                Text(
                    text = playback.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = BunnyTextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Playback Controls with Iconic Syrion Center Play/Pause Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier
                        .size(56.dp)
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
                        .size(82.dp)
                        .scale(bunnyScale)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onTogglePlayPause
                        )
                        .testTag("player_play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.syrion_logo),
                        contentDescription = if (playback.isPlaying) "Jeda lewat Syrion" else "Putar lewat Syrion",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                IconButton(
                    onClick = onNext,
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("player_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "Berikutnya",
                        tint = BunnyWhite,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            // Bottom 6-Icon DSP Toolbar
            val dsp = playback.dsp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DspActionItem(Icons.Outlined.RadioButtonChecked, "${dsp.bassBoostDb} dB") { showDspSheet = true }
                DspActionItem(Icons.Outlined.ViewInAr, if (dsp.spatialEnabled) "aktif" else "mati") {
                    onUpdateDsp { it.copy(spatialEnabled = !it.spatialEnabled) }
                }
                DspActionItem(Icons.Outlined.Mic, "${dsp.vocalGainDb.toInt()} dB") { showDspSheet = true }
                DspActionItem(Icons.Outlined.SurroundSound, "${dsp.surroundPercent} %") { showDspSheet = true }
                DspActionItem(Icons.Outlined.Equalizer, "${dsp.eqBandsActive} aktif") { showDspSheet = true }
                DspActionItem(Icons.Outlined.MoreHoriz, "Menu") { showDspSheet = true }
            }
        }
    }

    if (showDspSheet) {
        val dsp = playback.dsp
        val presets = listOf("Syrion Studio", "Bass Boost", "Vocal Clarity", "Bright Pop")
        ModalBottomSheet(
            onDismissRequest = { showDspSheet = false },
            containerColor = BunnySurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("DSP & Efek Audio", style = MaterialTheme.typography.titleLarge, color = BunnyWhite)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { preset ->
                        val active = dsp.eqPresetName == preset
                        Surface(
                            onClick = { onUpdateDsp { it.copy(eqPresetName = preset) } },
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) SyrionMidnightAccent else BunnySurfaceElevated
                        ) {
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.labelSmall,
                                color = BunnyWhite,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Column {
                    Text("Bass Boost: ${String.format("%.1f", dsp.bassBoostDb)} dB", color = BunnyWhite)
                    Slider(
                        value = dsp.bassBoostDb,
                        onValueChange = { v -> onUpdateDsp { it.copy(bassBoostDb = v) } },
                        valueRange = 0f..10f
                    )
                }
                Column {
                    Text("Vocal Clarity: ${String.format("%.1f", dsp.vocalGainDb)} dB", color = BunnyWhite)
                    Slider(
                        value = dsp.vocalGainDb,
                        onValueChange = { v -> onUpdateDsp { it.copy(vocalGainDb = v) } },
                        valueRange = 0f..6f
                    )
                }
                Column {
                    Text("Surround Virtualizer: ${dsp.surroundPercent}%", color = BunnyWhite)
                    Slider(
                        value = dsp.surroundPercent.toFloat(),
                        onValueChange = { v -> onUpdateDsp { it.copy(surroundPercent = v.toInt()) } },
                        valueRange = 0f..100f
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Efek Ruang 3D (Spatial)", color = BunnyWhite)
                    Switch(
                        checked = dsp.spatialEnabled,
                        onCheckedChange = { onUpdateDsp { d -> d.copy(spatialEnabled = it) } }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun DspActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = BunnyTextSecondary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = BunnyTextSecondary
        )
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format("%d:%02d", totalSec / 60L, totalSec % 60L)
}

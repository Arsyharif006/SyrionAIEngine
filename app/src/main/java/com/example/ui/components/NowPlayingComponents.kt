package com.example.ui.components

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.audio.AudioPlaybackState
import com.example.data.OnlineMusicRepository
import com.example.model.DspSettings
import com.example.model.LrcSearchCandidate
import com.example.model.LyricLine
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun AmbientPlayerBackdrop(
    artworkUrl: String,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "ambient_rain")
    val drift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ambient_drift"
    )

    Box(modifier = modifier.background(BunnyBlack)) {
        if (artworkUrl.isNotBlank()) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Modifier.blur(56.dp)
                        } else {
                            Modifier.alpha(0.38f)
                        }
                    )
                    .alpha(0.55f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.28f),
                            Color(0xBB090B12),
                            Color(0xEC06070B),
                            Color(0xFF040508)
                        )
                    )
                )
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val streakCount = 16
            for (i in 0 until streakCount) {
                val xFrac = ((i * 37 + 13) % 100) / 100f
                val yOffset = ((drift + i * 0.19f) % 1f) * size.height
                val len = (18f + (i % 4) * 10f).dp.toPx()
                val alpha = if (isPlaying) 0.10f else 0.04f
                drawLine(
                    color = Color.White.copy(alpha = alpha),
                    start = Offset(xFrac * size.width, yOffset),
                    end = Offset(xFrac * size.width - 3f, yOffset + len),
                    strokeWidth = 1.1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
fun SinusoidalWaveDivider(
    accentColor: Color,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "wave_phase")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_offset"
    )
    val activePhase = if (isPlaying) phase else 0.4f

    Canvas(modifier = modifier) {
        val midY = size.height / 2f
        val amp = size.height * 0.34f
        val path = Path()
        val steps = 72
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = t * size.width
            val y = midY + sin(t * 4.5f * PI.toFloat() + activePhase) * amp
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.25f),
                    accentColor.copy(alpha = 0.90f),
                    Color.White.copy(alpha = 0.72f),
                    accentColor.copy(alpha = 0.90f),
                    accentColor.copy(alpha = 0.25f)
                )
            ),
            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun WaveformSeekbar(
    trackId: String,
    positionMs: Long,
    durationMs: Long,
    accentColor: Color,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val fraction = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(fraction) }
    val displayFraction = if (isDragging) dragFraction else fraction

    val heights = remember(trackId) {
        val seed = trackId.hashCode()
        List(46) { idx ->
            val v = abs(sin((seed * 0.017 + idx * 0.63)))
            val envelope = 0.35f + 0.65f * sin(PI * (idx / 45.0)).toFloat()
            (0.22f + 0.78f * v.toFloat() * envelope).coerceIn(0.18f, 1f)
        }
    }

    Canvas(
        modifier = modifier
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(safeDuration) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    onSeek((frac * safeDuration).toLong())
                }
            }
            .pointerInput(safeDuration) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        dragFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        isDragging = false
                        onSeek((dragFraction * safeDuration).toLong())
                    },
                    onDragCancel = {
                        isDragging = false
                    }
                )
            }
    ) {
        val barCount = heights.size
        val slot = size.width / barCount
        val barW = (slot * 0.50f).coerceIn(2.dp.toPx(), 4.dp.toPx())
        val midY = size.height / 2f

        heights.forEachIndexed { idx, amp ->
            val barPos = (idx + 0.5f) / barCount
            val isPlayed = barPos <= displayFraction
            val barH = (amp * size.height * 0.88f).coerceAtLeast(5.dp.toPx())
            drawRoundRect(
                color = if (isPlayed) accentColor else Color.White.copy(alpha = 0.30f),
                topLeft = Offset(idx * slot + (slot - barW) / 2f, midY - barH / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }

        val cursorX = (displayFraction * size.width).coerceIn(2f, size.width - 2f)
        drawLine(
            color = BunnyWhite,
            start = Offset(cursorX, 2.dp.toPx()),
            end = Offset(cursorX, size.height - 2.dp.toPx()),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun FullScreenLyricsView(
    track: MusicTrack,
    playback: AudioPlaybackState,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenLyricsSearch: () -> Unit,
    onOpenLrcEditor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val hasLyrics = track.syncedLyrics.isNotEmpty() || track.plainLyrics.isNotBlank()
    val lines = remember(track.id, track.syncedLyrics, track.plainLyrics) {
        if (track.syncedLyrics.isNotEmpty()) {
            track.syncedLyrics
        } else if (track.plainLyrics.isNotBlank()) {
            track.plainLyrics.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapIndexed { idx, text -> LyricLine(timeMs = idx * 4000L, text = text) }
        } else {
            listOf(
                LyricLine(0L, track.title),
                LyricLine(3000L, track.artist),
                LyricLine(6000L, "Lirik sinkron belum tersedia untuk lagu ini")
            )
        }
    }

    val activeIdx = playback.currentLyricIndex.coerceIn(0, lines.lastIndex.coerceAtLeast(0))

    LaunchedEffect(activeIdx) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(index = activeIdx, scrollOffset = -220)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .testTag("full_screen_lyrics_view")
    ) {
        // Top mini track bar + Auto Search + Edit LRC + Collapse
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BunnySurfaceElevated)
                    .clickable { onCollapse() },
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
                    Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = BunnyTextSecondary)
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = BunnyWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onOpenLyricsSearch,
                modifier = Modifier.testTag("lyrics_auto_search_button")
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Cari lirik otomatis",
                        tint = BunnyWhite,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            IconButton(
                onClick = onOpenLrcEditor,
                modifier = Modifier.testTag("lyrics_edit_lrc_button")
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "Edit Lirik LRC",
                        tint = BunnyWhite,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Surface(
                onClick = onCollapse,
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.14f),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("lyrics_collapse_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Tutup lirik",
                        tint = BunnyWhite,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (!hasLyrics) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onOpenLyricsSearch,
                    shape = RoundedCornerShape(18.dp),
                    color = SyrionMidnightAccent.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, SyrionElectricBlue),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("lyrics_empty_search_cta")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cari Lirik Otomatis", style = MaterialTheme.typography.labelLarge, color = BunnyWhite)
                    }
                }
                Surface(
                    onClick = onOpenLrcEditor,
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("lyrics_empty_edit_cta")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Buat Lirik LRC", style = MaterialTheme.typography.labelLarge, color = BunnyWhite)
                    }
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 72.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            itemsIndexed(lines) { idx, line ->
                val isActive = idx == activeIdx
                val scale by animateFloatAsState(
                    targetValue = if (isActive) 1.03f else 0.97f,
                    animationSpec = spring(stiffness = 380f, dampingRatio = 0.8f),
                    label = "lyric_line_scale"
                )
                val lineAlpha by animateFloatAsState(
                    targetValue = if (isActive) 1f else 0.34f,
                    animationSpec = tween(260),
                    label = "lyric_line_alpha"
                )

                val annotated = remember(line.text, isActive, playback.currentLyricProgress) {
                    if (!isActive) {
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = BunnyWhite, fontWeight = FontWeight.SemiBold)) {
                                append(line.text)
                            }
                        }
                    } else {
                        val words = line.text.split(" ").filter { it.isNotBlank() }
                        val splitIndex = if (words.size <= 1) {
                            words.size
                        } else {
                            (words.size * playback.currentLyricProgress).roundToInt().coerceIn(1, words.size)
                        }
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = BunnyWhite, fontWeight = FontWeight.Bold)) {
                                append(words.take(splitIndex).joinToString(" "))
                            }
                            if (splitIndex < words.size) {
                                append(" ")
                                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.42f), fontWeight = FontWeight.Bold)) {
                                    append(words.drop(splitIndex).joinToString(" "))
                                }
                            }
                        }
                    }
                }

                Text(
                    text = annotated,
                    fontSize = if (isActive) 24.sp else 21.sp,
                    lineHeight = if (isActive) 32.sp else 28.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            alpha = lineAlpha
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            if (track.syncedLyrics.isNotEmpty()) {
                                onSeek(line.timeMs)
                            }
                        }
                        .padding(vertical = 4.dp)
                )
            }
        }

        // Bottom watermark & quick Play/Pause pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.GraphicEq,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (track.syncedLyrics.isNotEmpty()) "SYRION MP · LRC Sinkron" else "SYRION MP",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.65f)
                )
            }

            Surface(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.16f),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Jeda" else "Putar",
                        tint = BunnyWhite
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSearchSheet(
    track: MusicTrack,
    candidates: List<LrcSearchCandidate>,
    isSearching: Boolean,
    onSearch: (String) -> Unit,
    onSelectCandidate: (LrcSearchCandidate) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember(track.id) { mutableStateOf("${track.title} ${track.artist}".trim()) }

    LaunchedEffect(track.id) {
        if (searchQuery.isNotBlank()) {
            onSearch(searchQuery)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BunnySurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Lyrics, contentDescription = null, tint = SyrionElectricBlue)
                    Text(
                        text = "Cari Lirik Otomatis",
                        style = MaterialTheme.typography.titleLarge,
                        color = BunnyWhite
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Tutup", tint = BunnyTextSecondary)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Judul, artis, atau penggalan lirik...", color = BunnyTextSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = BunnyBlack,
                        unfocusedContainerColor = BunnyBlack,
                        focusedBorderColor = SyrionElectricBlue,
                        unfocusedBorderColor = BunnyBorder,
                        focusedTextColor = BunnyWhite,
                        unfocusedTextColor = BunnyWhite
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("lyrics_search_sheet_input")
                )
                Button(
                    onClick = { onSearch(searchQuery) },
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SyrionMidnightAccent),
                    modifier = Modifier
                        .heightIn(min = 52.dp)
                        .testTag("lyrics_search_sheet_submit")
                ) {
                    Icon(Icons.Outlined.Search, contentDescription = "Cari", tint = BunnyWhite)
                }
            }

            if (isSearching) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = SyrionElectricBlue)
                        Text("Mencari di database LRCLIB...", style = MaterialTheme.typography.bodySmall, color = BunnyTextSecondary)
                    }
                }
            } else if (candidates.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Lirik tidak ditemukan. Coba ubah judul/artis atau potong jadi kata kunci pendek.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BunnyTextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(candidates, key = { idx, cand -> "${cand.id}_$idx" }) { _, cand ->
                        val preview = remember(cand.id) {
                            val raw = if (cand.plainLyrics.isNotBlank()) {
                                cand.plainLyrics
                            } else {
                                OnlineMusicRepository.parseLrc(cand.syncedLyricsRaw).joinToString("\n") { it.text }
                            }
                            raw.lines().filter { it.isNotBlank() }.take(2).joinToString(" / ")
                        }
                        Surface(
                            onClick = {
                                onSelectCandidate(cand)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = BunnySurfaceElevated,
                            border = BorderStroke(1.dp, if (cand.hasSynced) SyrionElectricBlue.copy(alpha = 0.5f) else BunnyBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lyrics_candidate_${cand.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = cand.title,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = BunnyWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append(cand.artist)
                                                if (cand.durationSec > 0L) {
                                                    append(" · ")
                                                    append(String.format("%d:%02d", cand.durationSec / 60L, cand.durationSec % 60L))
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BunnyTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (cand.hasSynced) SyrionMidnightAccent else BunnyBlack,
                                        border = BorderStroke(1.dp, if (cand.hasSynced) SyrionElectricBlue else BunnyBorder)
                                    ) {
                                        Text(
                                            text = if (cand.hasSynced) "LRC Sinkron" else "Teks Polos",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BunnyWhite,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                if (preview.isNotBlank()) {
                                    Text(
                                        text = preview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.70f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

private data class EditableLrcRow(
    val uid: Long,
    val timeMs: Long,
    val text: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LrcEditorSheet(
    track: MusicTrack,
    playback: AudioPlaybackState,
    onSeek: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenAutoSearch: () -> Unit,
    onSaveLyrics: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editorMode by remember { mutableIntStateOf(0) } // 0 = Sinkron Baris, 1 = Teks LRC
    var nextUid by remember { mutableStateOf(1L) }

    val rows = remember(track.id) {
        mutableStateListOf<EditableLrcRow>().apply {
            val initial = if (track.syncedLyrics.isNotEmpty()) {
                track.syncedLyrics
            } else if (track.plainLyrics.isNotBlank()) {
                track.plainLyrics.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .mapIndexed { idx, line -> LyricLine(idx * 4000L, line) }
            } else {
                listOf(LyricLine(0L, track.title))
            }
            initial.forEach { line ->
                add(EditableLrcRow(uid = nextUid++, timeMs = line.timeMs, text = line.text))
            }
        }
    }

    var rawLrcText by remember(track.id) {
        mutableStateOf(
            OnlineMusicRepository.serializeLrc(rows.map { LyricLine(it.timeMs, it.text) })
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BunnySurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Editor Lirik LRC",
                        style = MaterialTheme.typography.titleLarge,
                        color = BunnyWhite
                    )
                    Text(
                        text = "${track.title} · ${track.artist}",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Tutup", tint = BunnyTextSecondary)
                }
            }

            // Mode Tabs + Live Playback Controls for Live Syncing
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = {
                        if (editorMode == 1) {
                            val parsed = OnlineMusicRepository.parseLrc(rawLrcText)
                            if (parsed.isNotEmpty()) {
                                rows.clear()
                                parsed.forEach { line ->
                                    rows.add(EditableLrcRow(uid = nextUid++, timeMs = line.timeMs, text = line.text))
                                }
                            }
                        }
                        editorMode = 0
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = if (editorMode == 0) SyrionMidnightAccent else BunnySurfaceElevated,
                    border = BorderStroke(1.dp, if (editorMode == 0) SyrionElectricBlue else BunnyBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("lrc_tab_sync_rows")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("Sinkron Baris", style = MaterialTheme.typography.labelLarge, color = BunnyWhite)
                    }
                }
                Surface(
                    onClick = {
                        rawLrcText = OnlineMusicRepository.serializeLrc(
                            rows.map { LyricLine(it.timeMs, it.text) }
                        )
                        editorMode = 1
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = if (editorMode == 1) SyrionMidnightAccent else BunnySurfaceElevated,
                    border = BorderStroke(1.dp, if (editorMode == 1) SyrionElectricBlue else BunnyBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("lrc_tab_raw_text")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("Teks LRC", style = MaterialTheme.typography.labelLarge, color = BunnyWhite)
                    }
                }
            }

            // Playback position + Global offset controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onTogglePlayPause,
                    shape = RoundedCornerShape(14.dp),
                    color = BunnySurfaceElevated,
                    border = BorderStroke(1.dp, BunnyBorderBright),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Putar/Jeda",
                            tint = BunnyWhite,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = OnlineMusicRepository.formatLrcTimestamp(playback.positionMs)
                                .removePrefix("[").removeSuffix("]"),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = SyrionElectricBlue
                        )
                    }
                }

                Surface(
                    onClick = {
                        for (i in rows.indices) {
                            rows[i] = rows[i].copy(timeMs = (rows[i].timeMs - 500L).coerceAtLeast(0L))
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = BunnySurfaceElevated,
                    border = BorderStroke(1.dp, BunnyBorder),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text("-0.5s", style = MaterialTheme.typography.labelMedium, color = BunnyWhite)
                    }
                }

                Surface(
                    onClick = {
                        for (i in rows.indices) {
                            rows[i] = rows[i].copy(timeMs = rows[i].timeMs + 500L)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = BunnySurfaceElevated,
                    border = BorderStroke(1.dp, BunnyBorder),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                        Text("+0.5s", style = MaterialTheme.typography.labelMedium, color = BunnyWhite)
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Surface(
                    onClick = {
                        onDismiss()
                        onOpenAutoSearch()
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = BunnySurfaceElevated,
                    border = BorderStroke(1.dp, BunnyBorderBright),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(16.dp))
                        Text("Cari", style = MaterialTheme.typography.labelMedium, color = BunnyWhite)
                    }
                }
            }

            if (editorMode == 0) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(rows, key = { _, row -> row.uid }) { idx, row ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = BunnyBlack,
                            border = BorderStroke(1.dp, BunnyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    onClick = { onSeek(row.timeMs) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = SyrionMidnightAccent.copy(alpha = 0.65f),
                                    border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.6f)),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) {
                                        Text(
                                            text = OnlineMusicRepository.formatLrcTimestamp(row.timeMs)
                                                .removePrefix("[").removeSuffix("]"),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = BunnyWhite
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = row.text,
                                    onValueChange = { updatedText ->
                                        rows[idx] = row.copy(text = updatedText)
                                    },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = BunnySurfaceElevated,
                                        unfocusedContainerColor = BunnySurface,
                                        focusedBorderColor = SyrionElectricBlue,
                                        unfocusedBorderColor = Color.Transparent,
                                        focusedTextColor = BunnyWhite,
                                        unfocusedTextColor = BunnyWhite
                                    ),
                                    modifier = Modifier.weight(1f)
                                )

                                IconButton(
                                    onClick = {
                                        rows[idx] = row.copy(timeMs = playback.positionMs)
                                    },
                                    modifier = Modifier.testTag("lrc_stamp_${idx}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Schedule,
                                        contentDescription = "Tandai waktu sekarang",
                                        tint = SyrionElectricBlue
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        if (rows.size > 1) rows.removeAt(idx)
                                    },
                                    modifier = Modifier.testTag("lrc_delete_${idx}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Hapus baris",
                                        tint = BunnyTextSecondary
                                    )
                                }
                            }
                        }
                    }

                    item(key = "add_row_btn") {
                        OutlinedButton(
                            onClick = {
                                rows.add(
                                    EditableLrcRow(
                                        uid = nextUid++,
                                        timeMs = playback.positionMs,
                                        text = ""
                                    )
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, BunnyBorderBright),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("lrc_add_row_button")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Tambah Baris di ${OnlineMusicRepository.formatLrcTimestamp(playback.positionMs)}", color = BunnyWhite)
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = rawLrcText,
                    onValueChange = { rawLrcText = it },
                    placeholder = { Text("[00:12.50] Masukkan lirik LRC di sini...", color = BunnyTextSecondary) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        color = BunnyWhite
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = BunnyBlack,
                        unfocusedContainerColor = BunnyBlack,
                        focusedBorderColor = SyrionElectricBlue,
                        unfocusedBorderColor = BunnyBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .testTag("lrc_raw_text_field")
                )
            }

            // Save / Cancel Actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, BunnyBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Batal", color = BunnyTextSecondary)
                }
                Button(
                    onClick = {
                        val finalPayload = if (editorMode == 1) {
                            rawLrcText
                        } else {
                            OnlineMusicRepository.serializeLrc(
                                rows.map { LyricLine(it.timeMs, it.text) }
                            )
                        }
                        onSaveLyrics(finalPayload)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SyrionMidnightAccent),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("lrc_save_button")
                ) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Simpan Lirik", color = BunnyWhite)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueBottomSheet(
    queue: List<MusicTrack>,
    currentTrackId: String?,
    onSelectTrack: (MusicTrack) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = BunnySurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Antrean Putar (${queue.size})",
                style = MaterialTheme.typography.titleLarge,
                color = BunnyWhite
            )
            LazyColumn(
                modifier = Modifier.height(340.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(queue, key = { idx, t -> "${t.id}_$idx" }) { _, item ->
                    val isCurrent = item.id == currentTrackId
                    Surface(
                        onClick = {
                            onSelectTrack(item)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isCurrent) SyrionMidnightAccent.copy(alpha = 0.55f) else BunnySurfaceElevated,
                        border = BorderStroke(1.dp, if (isCurrent) SyrionElectricBlue else BunnyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(BunnyBlack),
                                contentAlignment = Alignment.Center
                            ) {
                                if (item.artworkUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = item.artworkUrl,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = BunnyTextSecondary)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = BunnyWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BunnyTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DspSettingsSheet(
    dsp: DspSettings,
    onUpdateDsp: ((DspSettings) -> DspSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val presets = listOf("Syrion Studio", "Bass Boost", "Vocal Clarity", "Bright Pop")
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = BunnySurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Global DSP & Efek Audio", style = MaterialTheme.typography.titleLarge, color = BunnyWhite)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { preset ->
                    val active = dsp.eqPresetName == preset
                    Surface(
                        onClick = { onUpdateDsp { it.copy(eqPresetName = preset) } },
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) SyrionMidnightAccent else BunnySurfaceElevated,
                        border = BorderStroke(1.dp, if (active) BunnyBorderBright else BunnyBorder)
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

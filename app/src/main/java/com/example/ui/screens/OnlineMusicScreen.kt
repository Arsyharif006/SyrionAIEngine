package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.audio.AudioPlaybackState
import com.example.model.MusicTrack
import com.example.ui.components.MiniPlayerBar
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent

@Composable
fun OnlineMusicScreen(
    libraryTracks: List<MusicTrack>,
    chartTracks: List<MusicTrack>,
    searchResults: List<MusicTrack>,
    isLoading: Boolean,
    autoDownload: Boolean,
    playback: AudioPlaybackState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleAutoDownload: () -> Unit,
    onSearch: (String, Boolean) -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onAddToLibrary: (MusicTrack) -> Unit,
    onToggleLike: (MusicTrack) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStopPlayback: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var searchLyricsOnly by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Beranda, 1 = Disukai

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("online_back_button")) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Kembali",
                        tint = BunnyWhite
                    )
                }
                Text(
                    text = "Online",
                    style = MaterialTheme.typography.headlineMedium,
                    color = BunnyWhite
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onRefresh, modifier = Modifier.testTag("online_refresh_button")) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Segarkan",
                        tint = BunnyWhite
                    )
                }
                Surface(
                    onClick = onToggleAutoDownload,
                    shape = RoundedCornerShape(20.dp),
                    color = if (autoDownload) SyrionMidnightAccent else BunnySurfaceElevated,
                    border = BorderStroke(1.dp, BunnyBorderBright),
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .heightIn(min = 48.dp)
                        .testTag("online_auto_download_chip")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Auto unduh",
                            style = MaterialTheme.typography.labelMedium,
                            color = BunnyWhite,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Search Bar (Supports title, artist, or lyric snippet)
        OutlinedTextField(
            value = query,
            onValueChange = { nextQuery ->
                query = nextQuery
                if (nextQuery.trim().length >= 2 || nextQuery.isBlank()) {
                    onSearch(nextQuery, searchLyricsOnly)
                }
            },
            placeholder = {
                Text(
                    text = if (searchLyricsOnly) {
                        "Ketik penggalan lirik lagu..."
                    } else {
                        "Cari lagu, artis, atau penggalan lirik..."
                    },
                    color = BunnyTextSecondary
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = if (searchLyricsOnly) Icons.Outlined.Lyrics else Icons.Outlined.Search,
                    contentDescription = null,
                    tint = if (searchLyricsOnly) SyrionElectricBlue else BunnyTextSecondary
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = {
                        query = ""
                        onSearch("", searchLyricsOnly)
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.Clear,
                            contentDescription = "Bersihkan pencarian",
                            tint = BunnyTextSecondary
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    if (query.trim().length >= 2) {
                        onSearch(query, searchLyricsOnly)
                    }
                }
            ),
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = BunnySurface,
                unfocusedContainerColor = BunnySurface,
                focusedBorderColor = BunnyBorderBright,
                unfocusedBorderColor = BunnyBorder,
                focusedTextColor = BunnyWhite,
                unfocusedTextColor = BunnyWhite
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("online_search_field")
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Search mode filter pills: All Official vs Search by Lyrics
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = {
                    if (searchLyricsOnly) {
                        searchLyricsOnly = false
                        if (query.trim().length >= 2) onSearch(query, false)
                    }
                },
                shape = RoundedCornerShape(20.dp),
                color = if (!searchLyricsOnly) SyrionMidnightAccent else BunnySurface,
                border = BorderStroke(1.dp, if (!searchLyricsOnly) SyrionElectricBlue else BunnyBorder),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("online_filter_all")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = BunnyWhite,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Semua",
                        style = MaterialTheme.typography.labelLarge,
                        color = BunnyWhite
                    )
                }
            }

            Surface(
                onClick = {
                    if (!searchLyricsOnly) {
                        searchLyricsOnly = true
                        if (query.trim().length >= 2) onSearch(query, true)
                    }
                },
                shape = RoundedCornerShape(20.dp),
                color = if (searchLyricsOnly) SyrionMidnightAccent else BunnySurface,
                border = BorderStroke(1.dp, if (searchLyricsOnly) SyrionElectricBlue else BunnyBorder),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("online_filter_lyrics")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lyrics,
                        contentDescription = null,
                        tint = BunnyWhite,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Cari dari Lirik",
                        style = MaterialTheme.typography.labelLarge,
                        color = BunnyWhite
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Tabs: Beranda / Disukai
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Column(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable { selectedTab = 0 }
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = "Beranda",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Normal
                    ),
                    color = if (selectedTab == 0) BunnyWhite else BunnyTextSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(2.dp)
                        .background(if (selectedTab == 0) BunnyWhite else Color.Transparent)
                )
            }
            Column(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable { selectedTab = 1 }
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = "Disukai",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Normal
                    ),
                    color = if (selectedTab == 1) BunnyWhite else BunnyTextSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(46.dp)
                        .height(2.dp)
                        .background(if (selectedTab == 1) BunnyWhite else Color.Transparent)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(modifier = Modifier.weight(1f)) {
            if (isLoading && (query.trim().length >= 2 || chartTracks.isEmpty())) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = BunnyWhite)
                        if (query.trim().length >= 2) {
                            Text(
                                text = if (searchLyricsOnly) "Mencocokkan penggalan lirik..." else "Mencari semua lagu...",
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 94.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    if (query.trim().length >= 2) {
                        item(key = "search_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (searchLyricsOnly) {
                                        "Cocok dengan lirik \"$query\""
                                    } else {
                                        "Hasil resmi \"$query\""
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = BunnyWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${searchResults.size} lagu",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BunnyTextSecondary
                                )
                            }
                        }
                        if (searchResults.isEmpty()) {
                            item(key = "search_empty") {
                                Text(
                                    text = if (searchLyricsOnly) {
                                        "Tidak ada lirik yang cocok. Coba penggalan kata lain."
                                    } else {
                                        "Belum ada hasil. Coba ubah kata kunci atau aktifkan Cari dari Lirik."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BunnyTextSecondary,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                        } else {
                            itemsIndexed(searchResults, key = { idx, track -> "search_${track.id}_$idx" }) { _, track ->
                                val inLibrary = libraryTracks.any { it.id == track.id }
                                OnlineSearchRow(
                                    track = track,
                                    inLibrary = inLibrary,
                                    onClick = { onPlayTrack(track, searchResults) },
                                    onAddToLibrary = { onAddToLibrary(track) },
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                        placementSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                    )
                                )
                            }
                        }
                    } else if (selectedTab == 1) {
                        val liked = libraryTracks.filter { it.isLiked }
                        if (liked.isEmpty()) {
                            item(key = "liked_empty") {
                                Text(
                                    text = "Belum ada lagu yang disukai",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BunnyTextSecondary,
                                    modifier = Modifier.padding(24.dp)
                                )
                            }
                        } else {
                            itemsIndexed(liked, key = { idx, track -> "liked_${track.id}_$idx" }) { _, track ->
                                OnlineSearchRow(
                                    track = track,
                                    inLibrary = true,
                                    onClick = { onPlayTrack(track, liked) },
                                    onAddToLibrary = { onAddToLibrary(track) },
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                        placementSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                    )
                                )
                            }
                        }
                    } else {
                        if (libraryTracks.isNotEmpty()) {
                            item(key = "shelf_library") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Library Kamu",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = BunnyWhite,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        itemsIndexed(libraryTracks.take(10), key = { idx, track -> "lib_${track.id}_$idx" }) { _, track ->
                                            OnlineSquareCard(
                                                track = track,
                                                onClick = { onPlayTrack(track, libraryTracks) },
                                                onToggleLike = { onToggleLike(track) },
                                                modifier = Modifier.animateItem(
                                                    fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                                    placementSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (chartTracks.isNotEmpty()) {
                            item(key = "shelf_chart_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Populer Saat Ini",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = BunnyWhite
                                    )
                                    Text(
                                        text = "${chartTracks.size} lagu",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = BunnyTextSecondary
                                    )
                                }
                            }
                            itemsIndexed(chartTracks, key = { idx, track -> "chart_${track.id}_$idx" }) { _, track ->
                                val inLibrary = libraryTracks.any { it.id == track.id }
                                OnlineSearchRow(
                                    track = track,
                                    inLibrary = inLibrary,
                                    onClick = { onPlayTrack(track, chartTracks) },
                                    onAddToLibrary = { onAddToLibrary(track) },
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                        placementSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                    )
                                )
                            }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = playback.currentTrack != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                if (playback.currentTrack != null) {
                    MiniPlayerBar(
                        playback = playback,
                        onOpenNowPlaying = onOpenNowPlaying,
                        onTogglePlayPause = onTogglePlayPause,
                        onPrevious = onPrevious,
                        onNext = onNext
                    )
                }
            }
        }
    }
}

@Composable
private fun OnlineSquareCard(
    track: MusicTrack,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "online_card_press"
    )

    Column(
        modifier = modifier
            .width(126.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(126.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(BunnySurface)
        ) {
            if (track.artworkUrl.isNotBlank()) {
                AsyncImage(
                    model = track.artworkUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            IconButton(
                onClick = onToggleLike,
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (track.isLiked) Color(0xAA000000) else Color(0x88000000)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = if (track.isLiked) "Disukai" else "Suka",
                        tint = if (track.isLiked) BunnyWhite else BunnyTextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            color = BunnyWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = track.artist,
            style = MaterialTheme.typography.bodySmall,
            color = BunnyTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OnlineSearchRow(
    track: MusicTrack,
    inLibrary: Boolean,
    onClick: () -> Unit,
    onAddToLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "online_row_press"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(BunnySurfaceElevated),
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
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = null,
                    tint = BunnyTextSecondary
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                color = BunnyWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (track.durationMs > 0L) {
                    "${track.artist} · ${formatOnlineDuration(track.durationMs)}"
                } else {
                    track.artist
                },
                style = MaterialTheme.typography.bodySmall,
                color = BunnyTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (track.matchedLyricSnippet.isNotBlank()) {
                Text(
                    text = "\"${track.matchedLyricSnippet}\"",
                    style = MaterialTheme.typography.labelSmall.copy(fontStyle = FontStyle.Italic),
                    color = SyrionElectricBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(
            onClick = onAddToLibrary,
            modifier = Modifier.testTag("online_add_library_${track.id}")
        ) {
            Icon(
                imageVector = if (inLibrary) Icons.Outlined.Check else Icons.Outlined.Add,
                contentDescription = if (inLibrary) "Sudah di Library" else "Tambahkan ke Library",
                tint = if (inLibrary) SyrionElectricBlue else BunnyWhite
            )
        }
    }
}

private fun formatOnlineDuration(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return String.format("%d:%02d", sec / 60L, sec % 60L)
}

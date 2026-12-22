package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FavoriteBorder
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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

@Composable
fun OnlineMusicScreen(
    libraryTracks: List<MusicTrack>,
    chartTracks: List<MusicTrack>,
    genreTracks: List<MusicTrack>,
    searchResults: List<MusicTrack>,
    selectedGenre: String,
    isLoading: Boolean,
    autoDownload: Boolean,
    playback: AudioPlaybackState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleAutoDownload: () -> Unit,
    onSelectGenre: (String) -> Unit,
    onSearch: (String) -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onAddToLibrary: (MusicTrack) -> Unit,
    onToggleLike: (MusicTrack) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Beranda, 1 = Disukai
    val genres = listOf("Pop", "Hip-Hop", "Rock", "EDM", "R&B", "K-Pop")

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
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Segarkan",
                        tint = BunnyWhite
                    )
                }
                Surface(
                    onClick = onToggleAutoDownload,
                    shape = RoundedCornerShape(20.dp),
                    color = if (autoDownload) com.example.ui.theme.SyrionMidnightAccent else BunnySurfaceElevated,
                    border = BorderStroke(1.dp, BunnyBorderBright),
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text(
                        text = "Auto unduh",
                        style = MaterialTheme.typography.labelMedium,
                        color = BunnyWhite,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Search Bar
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                if (it.length >= 2) onSearch(it)
            },
            placeholder = { Text("Cari lagu, artis, atau album", color = BunnyTextSecondary) },
            leadingIcon = {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = BunnyTextSecondary)
            },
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
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Tabs: Beranda / Disukai
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Column(modifier = Modifier.clickable { selectedTab = 0 }) {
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
            Column(modifier = Modifier.clickable { selectedTab = 1 }) {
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

        // Genre Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(genres) { genre ->
                val active = genre == selectedGenre
                Surface(
                    onClick = { onSelectGenre(genre) },
                    shape = RoundedCornerShape(20.dp),
                    color = if (active) BunnySurfaceElevated else Color.Transparent,
                    border = BorderStroke(1.dp, if (active) BunnyWhite else BunnyBorder)
                ) {
                    Text(
                        text = genre,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (active) BunnyWhite else BunnyTextSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(modifier = Modifier.weight(1f)) {
            if (isLoading && chartTracks.isEmpty() && genreTracks.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = BunnyWhite)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    if (query.length >= 2) {
                        item {
                            Text(
                                text = "Hasil pencarian \"$query\"",
                                style = MaterialTheme.typography.titleMedium,
                                color = BunnyWhite,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        items(searchResults, key = { it.id }) { track ->
                            val inLibrary = libraryTracks.any { it.id == track.id }
                            OnlineSearchRow(
                                track = track,
                                inLibrary = inLibrary,
                                onClick = { onPlayTrack(track, searchResults) },
                                onAddToLibrary = { onAddToLibrary(track) }
                            )
                        }
                    } else if (selectedTab == 1) {
                        val liked = libraryTracks.filter { it.isLiked }
                        if (liked.isEmpty()) {
                            item {
                                Text(
                                    text = "Belum ada lagu yang disukai",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BunnyTextSecondary,
                                    modifier = Modifier.padding(24.dp)
                                )
                            }
                        } else {
                            items(liked, key = { it.id }) { track ->
                                OnlineSearchRow(
                                    track = track,
                                    inLibrary = true,
                                    onClick = { onPlayTrack(track, liked) },
                                    onAddToLibrary = { onAddToLibrary(track) }
                                )
                            }
                        }
                    } else {
                        // Library / Terakhir ditambahkan shelf (only shown when user has added tracks)
                        if (libraryTracks.isNotEmpty()) {
                            item {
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
                                        items(libraryTracks.take(10), key = { it.id }) { track ->
                                            OnlineSquareCard(
                                                track = track,
                                                onClick = { onPlayTrack(track, libraryTracks) },
                                                onToggleLike = { onToggleLike(track) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Genre Discovery shelf
                        if (genreTracks.isNotEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Pilihan · $selectedGenre",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = BunnyWhite,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(genreTracks, key = { it.id }) { track ->
                                            OnlineSquareCard(
                                                track = track,
                                                onClick = { onPlayTrack(track, genreTracks) },
                                                onToggleLike = { onToggleLike(track) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Global Charts shelf
                        if (chartTracks.isNotEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "Populer Saat Ini",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = BunnyWhite,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(chartTracks, key = { it.id }) { track ->
                                            OnlineSquareCard(
                                                track = track,
                                                onClick = { onPlayTrack(track, chartTracks) },
                                                onToggleLike = { onToggleLike(track) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (playback.currentTrack != null) {
                MiniPlayerBar(
                    playback = playback,
                    onOpenNowPlaying = onOpenNowPlaying,
                    onTogglePlayPause = onTogglePlayPause,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

@Composable
private fun OnlineSquareCard(
    track: MusicTrack,
    onClick: () -> Unit,
    onToggleLike: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(126.dp)
            .clickable { onClick() },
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
            if (track.isLiked) {
                Surface(
                    onClick = onToggleLike,
                    shape = CircleShape,
                    color = Color(0xAA000000),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = "Disukai",
                            tint = BunnyWhite,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            } else {
                Surface(
                    onClick = onToggleLike,
                    shape = CircleShape,
                    color = Color(0x88000000),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.FavoriteBorder,
                            contentDescription = "Suka",
                            tint = BunnyTextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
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
    onAddToLibrary: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(BunnySurfaceElevated)
        ) {
            AsyncImage(
                model = track.artworkUrl,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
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
        IconButton(
            onClick = onAddToLibrary,
            modifier = Modifier.testTag("online_add_library_${track.id}")
        ) {
            Icon(
                imageVector = if (inLibrary) Icons.Outlined.Check else Icons.Outlined.Add,
                contentDescription = if (inLibrary) "Sudah di Library" else "Tambahkan ke Library",
                tint = if (inLibrary) com.example.ui.theme.SyrionElectricBlue else BunnyWhite
            )
        }
    }
}

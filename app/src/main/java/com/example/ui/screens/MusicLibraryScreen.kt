package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import com.example.ui.theme.BunnyDanger
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.audio.AudioPlaybackState
import com.example.model.MusicPlaylist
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
import com.example.ui.theme.SyrionMidnightBlue
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MusicLibraryScreen(
    tracks: List<MusicTrack>,
    playlists: List<MusicPlaylist>,
    playback: AudioPlaybackState,
    onBack: () -> Unit,
    onOpenOnlineMusic: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onToggleTrackInPlaylist: (String, String) -> Unit,
    onDeleteTracks: (Set<String>) -> Unit = {},
    onDeletePlaylist: (String) -> Unit = {},
    onImportLocalAudio: (List<Uri>) -> Unit,
    onStopPlayback: () -> Unit = {}
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Lagu, 1 = Playlist
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortAlpha by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var playlistPickerTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var trackActionTarget by remember { mutableStateOf<MusicTrack?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDeleteIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    BackHandler(enabled = isSelectionMode) {
        isSelectionMode = false
        selectedTrackIds = emptySet()
    }

    LaunchedEffect(tracks) {
        val validIds = tracks.mapTo(hashSetOf()) { it.id }
        val filtered = selectedTrackIds.intersect(validIds)
        if (filtered != selectedTrackIds) {
            selectedTrackIds = filtered
        }
        if (tracks.isEmpty() && isSelectionMode) {
            isSelectionMode = false
        }
    }

    val audioImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) onImportLocalAudio(uris)
        }
    )

    val displayedTracks = remember(tracks, searchQuery, sortAlpha) {
        val base = if (searchQuery.isBlank()) tracks
        else tracks.filter {
            it.title.contains(searchQuery, true) || it.artist.contains(searchQuery, true)
        }
        val unique = base.distinctBy { it.id }
        if (sortAlpha) unique.sortedBy { it.title.lowercase() } else unique
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    // Curved iPhone-style scrubber states
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var scrubberHeightPx by remember { mutableFloatStateOf(1f) }

    val activeLetter by remember(displayedTracks, scrubFraction, isScrubbing, listState) {
        derivedStateOf {
            if (displayedTracks.isEmpty()) "#"
            else {
                val idx = if (isScrubbing) {
                    (scrubFraction * displayedTracks.lastIndex).roundToInt().coerceIn(0, displayedTracks.lastIndex)
                } else {
                    val visible = listState.layoutInfo.visibleItemsInfo
                    val mid = visible.getOrNull(visible.size / 2)?.index ?: listState.firstVisibleItemIndex
                    mid.coerceIn(0, displayedTracks.lastIndex)
                }
                val ch = displayedTracks[idx].title.firstOrNull()?.uppercaseChar() ?: '#'
                if (ch.isLetter()) ch.toString() else "#"
            }
        }
    }

    val headerParallaxScale by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) {
                1f + (listState.firstVisibleItemScrollOffset / 1600f).coerceIn(0f, 0.14f)
            } else 1.14f
        }
    }
    val headerAlpha by remember {
        derivedStateOf {
            val offset = if (listState.firstVisibleItemIndex == 0) {
                (listState.firstVisibleItemScrollOffset / 520f).coerceIn(0f, 0.42f)
            } else 0.42f
            1f - offset
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
    ) {
        // Dramatic Midnight-Blue-Black Header Artwork blending smoothly into Pure Black
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .alpha(headerAlpha)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_music_header_1797919582714),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = ColorFilter.tint(Color(0xFF284694), BlendMode.Modulate),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = headerParallaxScale
                        scaleY = headerParallaxScale
                    }
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0x66000000),
                                Color(0x5504091A),
                                Color(0xD9020308),
                                BunnyBlack
                            )
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            // Top Action Bar (normal or selection mode)
            if (isSelectionMode && selectedTab == 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = {
                            isSelectionMode = false
                            selectedTrackIds = emptySet()
                        },
                        modifier = Modifier.testTag("music_selection_cancel")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Batal pilih",
                            tint = BunnyWhite
                        )
                    }
                    Text(
                        text = "${selectedTrackIds.size} dipilih",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = BunnyWhite,
                        modifier = Modifier.weight(1f)
                    )
                    val allDisplayedSelected = displayedTracks.isNotEmpty() &&
                        displayedTracks.all { it.id in selectedTrackIds }
                    TextButton(
                        onClick = {
                            selectedTrackIds = if (allDisplayedSelected) {
                                emptySet()
                            } else {
                                displayedTracks.mapTo(linkedSetOf()) { it.id }
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("music_select_all_button")
                    ) {
                        Text(
                            text = if (allDisplayedSelected) "Batal Semua" else "Pilih Semua",
                            color = SyrionElectricBlue
                        )
                    }
                    Surface(
                        onClick = {
                            if (selectedTrackIds.isNotEmpty()) {
                                pendingDeleteIds = selectedTrackIds
                            }
                        },
                        enabled = selectedTrackIds.isNotEmpty(),
                        shape = RoundedCornerShape(20.dp),
                        color = if (selectedTrackIds.isNotEmpty()) BunnyDanger else BunnySurface,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("music_delete_selected_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Hapus lagu terpilih",
                                tint = if (selectedTrackIds.isNotEmpty()) BunnyWhite else BunnyTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Hapus",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selectedTrackIds.isNotEmpty()) BunnyWhite else BunnyTextSecondary
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selectedTab == 0 && tracks.isNotEmpty()) {
                            GlassCircleAction(
                                icon = Icons.Outlined.Checklist,
                                contentDescription = "Pilih lagu untuk dihapus",
                                testTag = "music_select_mode_button",
                                onClick = {
                                    isSelectionMode = true
                                    selectedTrackIds = emptySet()
                                }
                            )
                        }
                        GlassCircleAction(
                            icon = Icons.Outlined.CloudDownload,
                            contentDescription = "Musik Online",
                            testTag = "music_online_button",
                            onClick = onOpenOnlineMusic
                        )
                        GlassCircleAction(
                            icon = Icons.Outlined.Search,
                            contentDescription = "Cari lagu",
                            testTag = "music_search_button",
                            onClick = { showSearch = !showSearch }
                        )
                        GlassCircleAction(
                            icon = Icons.Outlined.FilterList,
                            contentDescription = "Urutkan A-Z",
                            testTag = "music_sort_button",
                            onClick = { sortAlpha = !sortAlpha }
                        )
                        GlassCircleAction(
                            icon = Icons.Outlined.Settings,
                            contentDescription = "Pengaturan",
                            testTag = "music_settings_button",
                            onClick = onOpenSettings
                        )
                    }
                }
            }

            // Title & Tabs directly over artwork
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text(
                    text = "Musik",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = BunnyWhite
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    Column(
                        modifier = Modifier
                            .clickable { selectedTab = 0 }
                            .testTag("music_tab_lagu")
                    ) {
                        Text(
                            text = "Lagu",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (selectedTab == 0) BunnyWhite else BunnyTextSecondary
                        )
                        Spacer(modifier = Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(2.5.dp)
                                .background(if (selectedTab == 0) BunnyWhite else Color.Transparent)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .clickable {
                                isSelectionMode = false
                                selectedTrackIds = emptySet()
                                selectedTab = 1
                            }
                            .testTag("music_tab_playlist")
                    ) {
                        Text(
                            text = "Playlist",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (selectedTab == 1) BunnyWhite else BunnyTextSecondary
                        )
                        Spacer(modifier = Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .width(48.dp)
                                .height(2.5.dp)
                                .background(if (selectedTab == 1) BunnyWhite else Color.Transparent)
                        )
                    }
                }
            }

            if (showSearch) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Cari lagu atau artis...", color = BunnyTextSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color(0xDD05070D),
                        unfocusedContainerColor = Color(0xDD05070D),
                        focusedBorderColor = BunnyBorderBright,
                        unfocusedBorderColor = BunnyBorder,
                        focusedTextColor = BunnyWhite,
                        unfocusedTextColor = BunnyWhite
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Main Content Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (selectedTab == 0) {
                    if (displayedTracks.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 28.dp, vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = BunnySurface,
                                border = BorderStroke(1.dp, BunnyBorderBright),
                                modifier = Modifier.size(64.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.MusicNote,
                                        contentDescription = null,
                                        tint = SyrionElectricBlue,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = if (tracks.isEmpty()) "Library Masih Kosong" else "Lagu Tidak Ditemukan",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = BunnyWhite,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (tracks.isEmpty()) {
                                    "Belum ada lagu yang ditambahkan. Cari di Musik Online lalu tekan + atau impor audio lokal."
                                } else {
                                    "Coba kata kunci lain untuk menemukan lagu di library kamu."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary,
                                textAlign = TextAlign.Center
                            )
                            if (tracks.isEmpty()) {
                                Spacer(modifier = Modifier.height(18.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        onClick = onOpenOnlineMusic,
                                        shape = RoundedCornerShape(24.dp),
                                        color = SyrionMidnightAccent,
                                        border = BorderStroke(1.dp, BunnyBorderBright),
                                        modifier = Modifier.testTag("empty_library_online_button")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.CloudDownload,
                                                contentDescription = null,
                                                tint = BunnyWhite,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Musik Online",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = BunnyWhite
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = { audioImportLauncher.launch(arrayOf("audio/*")) },
                                        shape = RoundedCornerShape(24.dp),
                                        color = BunnySurface,
                                        border = BorderStroke(1.dp, BunnyBorder),
                                        modifier = Modifier.testTag("empty_library_import_button")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.AudioFile,
                                                contentDescription = null,
                                                tint = BunnyWhite,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Impor Lokal",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = BunnyWhite
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(64.dp))
                        }
                    } else {
                        val isActivelyScrolling = isScrubbing || listState.isScrollInProgress
                        val curveBlend by animateFloatAsState(
                            targetValue = if (isActivelyScrolling) 1f else 0f,
                            animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
                            label = "music_list_curve_blend"
                        )

                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(start = 14.dp, end = 44.dp, top = 8.dp, bottom = 156.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(displayedTracks, key = { _, t -> t.id }) { index, track ->
                                val isCurrent = playback.currentTrack?.id == track.id
                                val isSelected = track.id in selectedTrackIds

                                // Straight when idle; curves dynamically toward the scrolled alphabet / position while scrolling
                                val curveFocus by remember(index, isScrubbing, scrubFraction, displayedTracks.size) {
                                    derivedStateOf {
                                        if (isScrubbing && displayedTracks.isNotEmpty()) {
                                            val targetIdx = scrubFraction * displayedTracks.lastIndex
                                            val dist = abs(index - targetIdx)
                                            exp(-(dist * dist) / 5.2f)
                                        } else {
                                            val visibleInfo = listState.layoutInfo.visibleItemsInfo
                                            val itemInfo = visibleInfo.find { it.index == index }
                                            val vh = listState.layoutInfo.viewportSize.height
                                            if (itemInfo != null && vh > 0) {
                                                val viewportCenter = vh * 0.44f
                                                val itemCenter = itemInfo.offset + itemInfo.size / 2f
                                                val norm = ((itemCenter - viewportCenter) / (vh * 0.56f)).coerceIn(-1f, 1f)
                                                (1f - norm * norm).coerceIn(0f, 1f)
                                            } else {
                                                0.55f
                                            }
                                        }
                                    }
                                }

                                val animatedFocus by animateFloatAsState(
                                    targetValue = curveFocus,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "barrel_focus"
                                )

                                val arcIndentDp = curveBlend * (animatedFocus * 48f)
                                val rowScale = 1f + curveBlend * (-0.06f + animatedFocus * 0.08f)
                                val rowAlpha = 1f - curveBlend * (1f - (0.48f + animatedFocus * 0.52f))
                                val rowInteraction = remember { MutableInteractionSource() }
                                val rowPressed by rowInteraction.collectIsPressedAsState()
                                val pressScale by animateFloatAsState(
                                    targetValue = if (rowPressed) 0.96f else 1f,
                                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                                    label = "track_press_scale"
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animateItem(
                                            fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                            placementSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                        )
                                        .graphicsLayer {
                                            scaleX = rowScale * pressScale
                                            scaleY = rowScale * pressScale
                                            alpha = rowAlpha
                                            translationX = with(density) { arcIndentDp.dp.toPx() }
                                        }
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isSelectionMode && isSelected) SyrionMidnightBlue.copy(alpha = 0.45f)
                                            else Color.Transparent
                                        )
                                        .combinedClickable(
                                            interactionSource = rowInteraction,
                                            indication = null,
                                            onClick = {
                                                if (isSelectionMode) {
                                                    selectedTrackIds = if (isSelected) {
                                                        selectedTrackIds - track.id
                                                    } else {
                                                        selectedTrackIds + track.id
                                                    }
                                                } else {
                                                    onPlayTrack(track, displayedTracks)
                                                }
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                if (isSelectionMode) {
                                                    selectedTrackIds = if (isSelected) {
                                                        selectedTrackIds - track.id
                                                    } else {
                                                        selectedTrackIds + track.id
                                                    }
                                                } else {
                                                    trackActionTarget = track
                                                }
                                            }
                                        )
                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                        .testTag("music_track_${track.id}"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isSelectionMode) {
                                        Box(
                                            modifier = Modifier
                                                .padding(end = 10.dp)
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(if (isSelected) SyrionElectricBlue else BunnySurface),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Check,
                                                    contentDescription = "Terpilih",
                                                    tint = BunnyWhite,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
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
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = if (isCurrent || animatedFocus > 0.75f) FontWeight.Bold else FontWeight.SemiBold,
                                                fontSize = 15.sp
                                            ),
                                            color = BunnyWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(1.dp))
                                        Text(
                                            text = track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BunnyTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isCurrent && !isSelectionMode) {
                                        val eqPulseTransition = rememberInfiniteTransition(label = "eq_pulse")
                                        val eqScale by eqPulseTransition.animateFloat(
                                            initialValue = 0.88f,
                                            targetValue = 1.16f,
                                            animationSpec = infiniteRepeatable(
                                                animation = tween(550),
                                                repeatMode = RepeatMode.Reverse
                                            ),
                                            label = "eq_scale"
                                        )
                                        Icon(
                                            imageVector = Icons.Outlined.Equalizer,
                                            contentDescription = "Sedang diputar",
                                            tint = SyrionElectricBlue,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .graphicsLayer {
                                                    val s = if (playback.isPlaying) eqScale else 1f
                                                    scaleX = s
                                                    scaleY = s
                                                }
                                        )
                                    }
                                }
                            }
                        }

                        // Right-Edge iPhone-style Curved Index Scrubber + Pop-out White Letter Badge ("F")
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(104.dp)
                                .padding(bottom = 128.dp, top = 12.dp)
                                .onSizeChanged { scrubberHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                                .pointerInput(displayedTracks) {
                                    detectVerticalDragGestures(
                                        onDragStart = { offset ->
                                            isScrubbing = true
                                            scrubFraction = (offset.y / scrubberHeightPx).coerceIn(0f, 1f)
                                            if (displayedTracks.isNotEmpty()) {
                                                val idx = (scrubFraction * displayedTracks.lastIndex).roundToInt()
                                                val anchorOffset = (scrubFraction * 4f).roundToInt()
                                                coroutineScope.launch { listState.scrollToItem((idx - anchorOffset).coerceAtLeast(0)) }
                                            }
                                        },
                                        onVerticalDrag = { change, _ ->
                                            change.consume()
                                            scrubFraction = (change.position.y / scrubberHeightPx).coerceIn(0f, 1f)
                                            if (displayedTracks.isNotEmpty()) {
                                                val idx = (scrubFraction * displayedTracks.lastIndex).roundToInt()
                                                val anchorOffset = (scrubFraction * 4f).roundToInt()
                                                coroutineScope.launch { listState.scrollToItem((idx - anchorOffset).coerceAtLeast(0)) }
                                            }
                                        },
                                        onDragEnd = { isScrubbing = false },
                                        onDragCancel = { isScrubbing = false }
                                    )
                                }
                        ) {
                            val activeFraction = if (isScrubbing) {
                                scrubFraction
                            } else if (displayedTracks.size > 1) {
                                val visible = listState.layoutInfo.visibleItemsInfo
                                val mid = visible.getOrNull(visible.size / 2)?.index ?: listState.firstVisibleItemIndex
                                (mid.toFloat() / displayedTracks.lastIndex.toFloat()).coerceIn(0f, 1f)
                            } else 0f

                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val trackX = size.width - 14.dp.toPx()
                                val activeY = activeFraction * (size.height - 24.dp.toPx()) + 12.dp.toPx()
                                val bulge = 14.dp.toPx() * curveBlend

                                val path = Path().apply {
                                    moveTo(trackX, 10.dp.toPx())
                                    val topAnchor = (activeY - 88.dp.toPx()).coerceAtLeast(10.dp.toPx())
                                    val botAnchor = (activeY + 88.dp.toPx()).coerceAtMost(size.height - 10.dp.toPx())
                                    lineTo(trackX, topAnchor)
                                    cubicTo(
                                        trackX - bulge * 0.4f, (topAnchor + activeY) / 2f,
                                        trackX - bulge, activeY - 16.dp.toPx(),
                                        trackX - bulge, activeY
                                    )
                                    cubicTo(
                                        trackX - bulge, activeY + 16.dp.toPx(),
                                        trackX - bulge * 0.4f, (activeY + botAnchor) / 2f,
                                        trackX, botAnchor
                                    )
                                    lineTo(trackX, size.height - 10.dp.toPx())
                                }
                                drawPath(
                                    path = path,
                                    color = SyrionElectricBlue.copy(alpha = if (isScrubbing) 0.72f else 0.36f),
                                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                                )
                                drawCircle(
                                    color = BunnyWhite,
                                    radius = if (isScrubbing) 4.2.dp.toPx() else 3.2.dp.toPx(),
                                    center = Offset(trackX - bulge, activeY)
                                )
                            }

                            // Floating Solid White Circular Letter Badge ("F") beside the white dot
                            val badgeY = (activeFraction * (scrubberHeightPx - with(density) { 46.dp.toPx() })).roundToInt()
                            androidx.compose.animation.AnimatedVisibility(
                                visible = isScrubbing || listState.isScrollInProgress,
                                enter = fadeIn() + scaleIn(initialScale = 0.65f),
                                exit = fadeOut() + scaleOut(targetScale = 0.65f),
                                modifier = Modifier
                                    .offset { IntOffset(-with(density) { 4.dp.toPx() }.roundToInt(), badgeY) }
                                    .align(Alignment.TopStart)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = BunnyWhite,
                                    shadowElevation = 10.dp,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = activeLetter,
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = BunnyBlack
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Playlist Tab (includes Create Playlist + Impor Audio Lokal)
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 156.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    onClick = { showNewPlaylistDialog = true },
                                    shape = RoundedCornerShape(16.dp),
                                    color = BunnySurface,
                                    border = BorderStroke(1.dp, BunnyBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Outlined.Add, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
                                        Text("Playlist Baru", style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                                    }
                                }
                                Surface(
                                    onClick = { audioImportLauncher.launch(arrayOf("audio/*")) },
                                    shape = RoundedCornerShape(16.dp),
                                    color = BunnySurface,
                                    border = BorderStroke(1.dp, BunnyBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("music_import_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Outlined.AudioFile, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
                                        Text("Impor Lokal", style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                                    }
                                }
                            }
                        }
                        if (playlists.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = BunnySurface,
                                    border = BorderStroke(1.dp, BunnyBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                                            contentDescription = null,
                                            tint = SyrionElectricBlue,
                                            modifier = Modifier.size(30.dp)
                                        )
                                        Text(
                                            text = "Belum Ada Playlist",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = BunnyWhite
                                        )
                                        Text(
                                            text = "Buat playlist baru atau impor lagu lokal untuk mulai menyusun daftar putar.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BunnyTextSecondary
                                        )
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(playlists, key = { idx, p -> "${p.id}_$idx" }) { _, pl ->
                                val plTracks = tracks.filter { it.id in pl.trackIds }
                                val plInteraction = remember { MutableInteractionSource() }
                                val plPressed by plInteraction.collectIsPressedAsState()
                                val plScale by animateFloatAsState(
                                    targetValue = if (plPressed) 0.965f else 1f,
                                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                                    label = "playlist_press_scale"
                                )
                                Surface(
                                    onClick = {
                                        val first = plTracks.firstOrNull() ?: tracks.firstOrNull()
                                        if (first != null) onPlayTrack(first, plTracks.ifEmpty { tracks })
                                    },
                                    interactionSource = plInteraction,
                                    shape = RoundedCornerShape(16.dp),
                                    color = BunnySurface,
                                    border = BorderStroke(1.dp, BunnyBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animateItem(
                                            fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                            placementSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                        )
                                        .graphicsLayer {
                                            scaleX = plScale
                                            scaleY = plScale
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(BunnySurfaceElevated),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.AutoMirrored.Outlined.QueueMusic, contentDescription = null, tint = BunnyWhite)
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(pl.name, style = MaterialTheme.typography.titleMedium, color = BunnyWhite)
                                            Text("${plTracks.size} lagu", style = MaterialTheme.typography.bodySmall, color = BunnyTextSecondary)
                                        }
                                        IconButton(
                                            onClick = { onDeletePlaylist(pl.id) },
                                            modifier = Modifier.testTag("playlist_delete_${pl.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = "Hapus playlist ${pl.name}",
                                                tint = BunnyTextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Floating "^ Sedang diputar" Pill + Bottom Mini-Player
                if (playback.currentTrack != null) {
                    Column(
                        modifier = Modifier.align(Alignment.BottomCenter),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            onClick = onOpenNowPlaying,
                            shape = RoundedCornerShape(24.dp),
                            color = BunnyWhite,
                            shadowElevation = 8.dp,
                            modifier = Modifier
                                .padding(bottom = 10.dp)
                                .testTag("music_now_playing_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.KeyboardArrowUp,
                                    contentDescription = null,
                                    tint = BunnyBlack,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Sedang diputar",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = BunnyBlack
                                )
                            }
                        }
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

    if (showNewPlaylistDialog) {
        var plName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            containerColor = BunnySurface,
            title = { Text("Playlist Baru", color = BunnyWhite) },
            text = {
                OutlinedTextField(
                    value = plName,
                    onValueChange = { plName = it },
                    label = { Text("Nama playlist") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (plName.isNotBlank()) {
                        onCreatePlaylist(plName)
                        showNewPlaylistDialog = false
                    }
                }) {
                    Text("Simpan", color = BunnyWhite)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) {
                    Text("Batal", color = BunnyTextSecondary)
                }
            }
        )
    }

    playlistPickerTrack?.let { targetTrack ->
        AlertDialog(
            onDismissRequest = { playlistPickerTrack = null },
            containerColor = BunnySurface,
            title = {
                Text(
                    text = "Masukkan ke Playlist",
                    style = MaterialTheme.typography.titleMedium,
                    color = BunnyWhite
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${targetTrack.title} · ${targetTrack.artist}",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (playlists.isEmpty()) {
                        Text(
                            text = "Belum ada playlist. Buat di tab Playlist terlebih dahulu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    } else {
                        playlists.forEach { pl ->
                            val inList = targetTrack.id in pl.trackIds
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onToggleTrackInPlaylist(pl.id, targetTrack.id) }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = inList,
                                    onCheckedChange = { onToggleTrackInPlaylist(pl.id, targetTrack.id) }
                                )
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BunnyWhite,
                                    modifier = Modifier.weight(1f)
                                )
                                if (inList) {
                                    Icon(Icons.Outlined.Check, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playlistPickerTrack = null }) {
                    Text("Selesai", color = BunnyWhite)
                }
            }
        )
    }

    trackActionTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { trackActionTarget = null },
            containerColor = BunnySurface,
            title = {
                Text(
                    text = target.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = BunnyWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = target.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        onClick = {
                            trackActionTarget = null
                            isSelectionMode = true
                            selectedTrackIds = setOf(target.id)
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = BunnySurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("music_track_select_action")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.Checklist, contentDescription = null, tint = SyrionElectricBlue, modifier = Modifier.size(18.dp))
                            Text("Pilih Beberapa Lagu", style = MaterialTheme.typography.bodyMedium, color = BunnyWhite)
                        }
                    }
                    Surface(
                        onClick = {
                            trackActionTarget = null
                            playlistPickerTrack = target
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = BunnySurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("music_track_playlist_action")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.QueueMusic, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
                            Text("Masukkan ke Playlist", style = MaterialTheme.typography.bodyMedium, color = BunnyWhite)
                        }
                    }
                    Surface(
                        onClick = {
                            val id = target.id
                            trackActionTarget = null
                            onDeleteTracks(setOf(id))
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = BunnyDanger.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, BunnyDanger.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("music_track_delete_action")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = BunnyDanger, modifier = Modifier.size(18.dp))
                            Text("Hapus dari Library", style = MaterialTheme.typography.bodyMedium, color = BunnyDanger)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { trackActionTarget = null }) {
                    Text("Tutup", color = BunnyTextSecondary)
                }
            }
        )
    }

    if (pendingDeleteIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { pendingDeleteIds = emptySet() },
            containerColor = BunnySurface,
            title = {
                Text(
                    text = "Hapus ${pendingDeleteIds.size} Lagu?",
                    color = BunnyWhite
                )
            },
            text = {
                Text(
                    text = "Lagu yang dipilih akan dihapus dari Music Library dan daftar playlist.",
                    style = MaterialTheme.typography.bodySmall,
                    color = BunnyTextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ids = pendingDeleteIds
                        pendingDeleteIds = emptySet()
                        isSelectionMode = false
                        selectedTrackIds = emptySet()
                        onDeleteTracks(ids)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BunnyDanger,
                        contentColor = BunnyWhite
                    ),
                    modifier = Modifier.testTag("music_confirm_delete_button")
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteIds = emptySet() }) {
                    Text("Batal", color = BunnyTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun GlassCircleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "glass_circle_press"
    )
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = CircleShape,
        color = Color(0x9904060B),
        border = BorderStroke(1.dp, Color(0x40244394)),
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = BunnyWhite,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

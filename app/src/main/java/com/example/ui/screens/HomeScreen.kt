package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ai.SUPPORTED_AI_MODELS
import com.example.data.BunnyPreferences
import com.example.model.AppTab
import com.example.model.SiteShortcut
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyGreenReady
import com.example.ui.theme.BunnyObsidian
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnySurfaceHighlight
import com.example.ui.theme.BunnyTextPrimary
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionBrandFontFamily
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.ui.window.Dialog

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import coil.compose.AsyncImage
import com.example.audio.AudioPlaybackState

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    sites: List<SiteShortcut>,
    prefs: BunnyPreferences,
    playback: AudioPlaybackState,
    showAiModelPicker: Boolean,
    onNavigate: (AppTab) -> Unit,
    onOpenSite: (SiteShortcut) -> Unit,
    onLongPressSite: (SiteShortcut) -> Unit,
    onAddCustomSite: (String, String, Boolean) -> Unit,
    onToggleSiteInBubble: (String) -> Unit,
    onRemoveCustomSite: (String) -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onToggleAiEngine: (Boolean) -> Unit,
    onOpenAiModelPicker: (Boolean) -> Unit,
    onSelectAiModel: (String) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    onStopPlayback: () -> Unit = {},
    onOpenDocumentStudio: (Int) -> Unit = { _ -> onNavigate(AppTab.DOKUMEN) }
) {
    val scrollState = rememberScrollState()
    var showSiteSearch by remember { mutableStateOf(false) }
    var siteFilter by remember { mutableStateOf("") }
    var showAddSiteDialog by remember { mutableStateOf(false) }
    var showBubbleMenuManager by remember { mutableStateOf(false) }

    val filteredSites = remember(sites, siteFilter) {
        if (siteFilter.isBlank()) sites
        else sites.filter { it.name.contains(siteFilter, ignoreCase = true) || it.domain.contains(siteFilter, true) }
    }
    val loggedInCount = remember(sites) { sites.count { it.isLoggedIn } }
    val bubbleCount = remember(sites) { sites.count { it.showInBubble } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Row: Syrion logo + status + Opsi button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .homeStaggeredEntrance(0),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.syrion_logo),
                    contentDescription = "Logo SYRION",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(50.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "SYRION",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = SyrionBrandFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 21.sp,
                            letterSpacing = 3.5.sp
                        ),
                        color = BunnyWhite
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (prefs.aiEngineEnabled) BunnyGreenReady else BunnyTextSecondary)
                        )
                        Text(
                            text = if (prefs.aiEngineEnabled) "Model siap · Gemini AI" else "Mesin AI nonaktif",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary
                        )
                    }
                }
            }

            val settingsInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = { onNavigate(AppTab.SETTINGS) },
                interactionSource = settingsInteraction,
                shape = RoundedCornerShape(18.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorder),
                modifier = Modifier
                    .springPressScale(settingsInteraction)
                    .testTag("home_settings_button")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "Opsi",
                        tint = BunnyWhite,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Opsi",
                        style = MaterialTheme.typography.labelSmall,
                        color = BunnyTextPrimary
                    )
                }
            }
        }

        // Top Bento Grid: Chat AI (Left tall card) + Musik / Video / Unduh (Right 3 stacked cards)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(234.dp)
                .homeStaggeredEntrance(1),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Left Chat AI Card
            val chatCardInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = { onNavigate(AppTab.CHAT_AI) },
                interactionSource = chatCardInteraction,
                shape = RoundedCornerShape(22.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorder),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .springPressScale(chatCardInteraction)
                    .testTag("home_chat_ai_card")
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_chat_card_bg_1797919585377),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color(0x66000000),
                                        Color(0xE6000000)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ChatBubbleOutline,
                                contentDescription = null,
                                tint = BunnyWhite,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "Chat AI",
                                style = MaterialTheme.typography.titleLarge,
                                color = BunnyWhite
                            )
                        }
                        Text(
                            text = "Asisten percakapan Gemini",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary
                        )
                    }
                }
            }

            // Right Stack: Musik, Video, Unduh
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BentoActionTile(
                    icon = Icons.Outlined.MusicNote,
                    label = "Musik",
                    testTag = "home_music_card",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(AppTab.MUSIK) }
                )
                BentoActionTile(
                    icon = Icons.Outlined.VideoLibrary,
                    label = "Video",
                    testTag = "home_video_card",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(AppTab.VIDEOS) }
                )
                BentoActionTile(
                    icon = Icons.Outlined.Download,
                    label = "Unduh",
                    testTag = "home_download_card",
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(AppTab.DOWNLOADS) }
                )
            }
        }

        // Home Now Playing Card (shown directly above Situs login when a track is loaded)
        AnimatedVisibility(
            visible = playback.currentTrack != null,
            enter = fadeIn(tween(240)) + expandVertically(),
            exit = fadeOut(tween(180)) + shrinkVertically()
        ) {
            playback.currentTrack?.let { activeTrack ->
                HomeNowPlayingCard(
                    playback = playback,
                    trackTitle = activeTrack.title,
                    trackArtist = activeTrack.artist,
                    artworkUrl = activeTrack.artworkUrl,
                    onClick = onOpenNowPlaying,
                    onTogglePlayPause = onTogglePlayPause,
                    onNextTrack = onNextTrack,
                    onStopPlayback = onStopPlayback,
                    modifier = Modifier.homeStaggeredEntrance(2)
                )
            }
        }

        // Situs Login & Cookie Switcher Bento Card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = BunnySurface,
            border = BorderStroke(1.dp, BunnyBorder),
            modifier = Modifier
                .fillMaxWidth()
                .homeStaggeredEntrance(2)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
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
                        Text(
                            text = "Situs login",
                            style = MaterialTheme.typography.titleMedium,
                            color = BunnyWhite
                        )
                        Text(
                            text = "$loggedInCount/${sites.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = BunnyTextSecondary
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = { showBubbleMenuManager = true },
                            shape = RoundedCornerShape(16.dp),
                            color = BunnySurfaceElevated,
                            border = BorderStroke(1.dp, BunnyBorderBright),
                            modifier = Modifier.testTag("home_manage_bubble_btn")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Layers,
                                    contentDescription = "Atur menu bubble",
                                    tint = BunnyWhite,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Bubble ($bubbleCount)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BunnyWhite
                                )
                            }
                        }
                        IconButton(
                            onClick = { showSiteSearch = !showSiteSearch },
                            modifier = Modifier.testTag("home_site_search_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = "Cari situs",
                                tint = BunnyTextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = BunnySurfaceElevated,
                            border = BorderStroke(1.dp, BunnyBorder)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        (sites.firstOrNull { it.isLoggedIn } ?: sites.firstOrNull())?.let { onLongPressSite(it) }
                                    },
                                    modifier = Modifier.testTag("home_cookie_quick_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Cookie,
                                        contentDescription = "Kelola cookie",
                                        tint = BunnyTextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { showAddSiteDialog = true },
                                    modifier = Modifier.testTag("home_add_site_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.MoreVert,
                                        contentDescription = "Tambah situs",
                                        tint = BunnyTextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (showSiteSearch) {
                    OutlinedTextField(
                        value = siteFilter,
                        onValueChange = { siteFilter = it },
                        placeholder = { Text("Filter situs login...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    text = "Ketuk untuk buka browser · Tekan & tahan ikon untuk ganti sesi cookie",
                    style = MaterialTheme.typography.bodySmall,
                    color = BunnyTextSecondary
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(filteredSites, key = { it.id }) { site ->
                        SiteShortcutCircle(
                            site = site,
                            onClick = { onOpenSite(site) },
                            onLongClick = { onLongPressSite(site) },
                            modifier = Modifier.animateItem(
                                fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                placementSpec = spring(stiffness = Spring.StiffnessMediumLow)
                            )
                        )
                    }
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .width(58.dp)
                                .clickable { showAddSiteDialog = true }
                                .testTag("home_add_site_circle")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .background(BunnySurfaceElevated)
                                    .border(1.dp, BunnyBorderBright, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Tambah",
                                    tint = BunnyWhite,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(
                                text = "Tambah",
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Dokumen & Remove BG Studio Quick Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .homeStaggeredEntrance(3),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val docInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = { onOpenDocumentStudio(0) },
                interactionSource = docInteraction,
                shape = RoundedCornerShape(20.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorder),
                modifier = Modifier
                    .weight(1f)
                    .springPressScale(docInteraction)
                    .testTag("home_document_card")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = BunnyWhite,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Dokumen",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyWhite
                        )
                        Text(
                            text = "PDF, DOC & Rotate",
                            style = MaterialTheme.typography.labelSmall,
                            color = BunnyTextSecondary
                        )
                    }
                }
            }

            val bgInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = { onOpenDocumentStudio(1) },
                interactionSource = bgInteraction,
                shape = RoundedCornerShape(20.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorder),
                modifier = Modifier
                    .weight(1f)
                    .springPressScale(bgInteraction)
                    .testTag("home_removebg_card")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoFixHigh,
                        contentDescription = null,
                        tint = BunnyWhite,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Remove BG",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyWhite
                        )
                        Text(
                            text = "Hapus latar foto",
                            style = MaterialTheme.typography.labelSmall,
                            color = BunnyTextSecondary
                        )
                    }
                }
            }
        }

        // Tonton Card
        val tontonInteraction = remember { MutableInteractionSource() }
        Surface(
            onClick = { onNavigate(AppTab.TONTON) },
            interactionSource = tontonInteraction,
            shape = RoundedCornerShape(20.dp),
            color = BunnySurface,
            border = BorderStroke(1.dp, BunnyBorder),
            modifier = Modifier
                .fillMaxWidth()
                .homeStaggeredEntrance(3)
                .springPressScale(tontonInteraction)
                .testTag("home_tonton_card")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Movie,
                    contentDescription = null,
                    tint = BunnyWhite,
                    modifier = Modifier.size(24.dp)
                )
                Column {
                    Text(
                        text = "Tonton",
                        style = MaterialTheme.typography.titleMedium,
                        color = BunnyWhite
                    )
                    Text(
                        text = "Anime, film & serial · ekstensi dan plugin",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary
                    )
                }
            }
        }

        // Bottom Toggle Cards: Floating Overlay + Mesin AI
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .homeStaggeredEntrance(4),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val overlayInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorder),
                modifier = Modifier
                    .weight(1f)
                    .springPressScale(overlayInteraction)
                    .clickable(
                        interactionSource = overlayInteraction,
                        indication = null,
                        onClick = { onToggleOverlay(!prefs.overlayEnabled) }
                    )
                    .testTag("home_overlay_toggle_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Layers,
                            contentDescription = null,
                            tint = BunnyWhite,
                            modifier = Modifier.size(22.dp)
                        )
                        Switch(
                            checked = prefs.overlayEnabled,
                            onCheckedChange = onToggleOverlay,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BunnyWhite,
                                checkedTrackColor = SyrionMidnightAccent,
                                uncheckedThumbColor = BunnyTextSecondary,
                                uncheckedTrackColor = BunnySurfaceElevated
                            )
                        )
                    }
                    Text(
                        text = "Overlay Bubble",
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite
                    )
                    Text(
                        text = when {
                            prefs.systemOverlayEnabled -> "Asisten aktif di semua app"
                            prefs.overlayEnabled -> "Ketuk 1x menu · 2x lirik"
                            else -> "Nonaktif"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val aiInteraction = remember { MutableInteractionSource() }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorder),
                modifier = Modifier
                    .weight(1f)
                    .springPressScale(aiInteraction)
                    .clickable(
                        interactionSource = aiInteraction,
                        indication = null,
                        onClick = { onOpenAiModelPicker(true) }
                    )
                    .testTag("home_ai_engine_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = BunnyWhite,
                            modifier = Modifier.size(22.dp)
                        )
                        Switch(
                            checked = prefs.aiEngineEnabled,
                            onCheckedChange = onToggleAiEngine,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BunnyWhite,
                                checkedTrackColor = SyrionMidnightAccent,
                                uncheckedThumbColor = BunnyTextSecondary,
                                uncheckedTrackColor = BunnySurfaceElevated
                            )
                        )
                    }
                    Text(
                        text = "Mesin AI",
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite
                    )
                    Text(
                        text = prefs.selectedAiModelId,
                        style = MaterialTheme.typography.labelSmall,
                        color = BunnyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(72.dp))
    }

    if (showAiModelPicker) {
        AlertDialog(
            onDismissRequest = { onOpenAiModelPicker(false) },
            containerColor = BunnySurface,
            title = {
                Text(
                    text = "Pilih mesin AI",
                    style = MaterialTheme.typography.titleLarge,
                    color = BunnyWhite
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SUPPORTED_AI_MODELS.forEach { spec ->
                        val selected = prefs.selectedAiModelId == spec.modelId
                        Surface(
                            onClick = { onSelectAiModel(spec.modelId) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) BunnySurfaceElevated else Color.Transparent,
                            border = if (selected) BorderStroke(1.dp, BunnyBorderBright) else null
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { onSelectAiModel(spec.modelId) },
                                    colors = RadioButtonDefaults.colors(selectedColor = BunnyWhite)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = spec.modelId,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = BunnyWhite
                                    )
                                    Text(
                                        text = "${spec.label} · ${spec.badge}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BunnyTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onOpenAiModelPicker(false) }) {
                    Text("Tutup", color = BunnyWhite)
                }
            }
        )
    }

    if (showBubbleMenuManager) {
        Dialog(onDismissRequest = { showBubbleMenuManager = false }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorderBright),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bubble_menu_manager_dialog")
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Menu Aplikasi Bubble",
                                style = MaterialTheme.typography.titleLarge,
                                color = BunnyWhite
                            )
                            Text(
                                text = "Pilih aplikasi yang tampil di overlay ($bubbleCount aktif)",
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary
                            )
                        }
                        Surface(
                            onClick = {
                                showBubbleMenuManager = false
                                showAddSiteDialog = true
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = BunnyWhite
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, tint = BunnyBlack, modifier = Modifier.size(16.dp))
                                Text("Tambah", style = MaterialTheme.typography.labelMedium, color = BunnyBlack)
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sites, key = { it.id }) { site ->
                            Surface(
                                onClick = { onToggleSiteInBubble(site.id) },
                                shape = RoundedCornerShape(16.dp),
                                color = if (site.showInBubble) BunnySurfaceElevated else BunnyObsidian,
                                border = BorderStroke(
                                    width = if (site.showInBubble) 1.2.dp else 1.dp,
                                    color = if (site.showInBubble) SyrionElectricBlue.copy(alpha = 0.8f) else BunnyBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Checkbox(
                                        checked = site.showInBubble,
                                        onCheckedChange = { onToggleSiteInBubble(site.id) },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = SyrionMidnightAccent,
                                            checkmarkColor = BunnyWhite,
                                            uncheckedColor = BunnyTextSecondary
                                        )
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = site.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = BunnyWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = site.domain,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BunnyTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (site.id.startsWith("custom_")) {
                                        IconButton(onClick = { onRemoveCustomSite(site.id) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = "Hapus",
                                                tint = BunnyTextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showBubbleMenuManager = false }) {
                            Text("Selesai", color = BunnyWhite)
                        }
                    }
                }
            }
        }
    }

    if (showAddSiteDialog) {
        var newName by remember { mutableStateOf("") }
        var newUrl by remember { mutableStateOf("") }
        var addToBubble by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showAddSiteDialog = false },
            containerColor = BunnySurface,
            title = { Text("Tambah aplikasi / situs", color = BunnyWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Nama (mis. Perplexity)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newUrl,
                        onValueChange = { newUrl = it },
                        label = { Text("URL (mis. https://perplexity.ai)") },
                        singleLine = true
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { addToBubble = !addToBubble },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Tampilkan di Bubble Menu",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BunnyWhite
                        )
                        Switch(
                            checked = addToBubble,
                            onCheckedChange = { addToBubble = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BunnyWhite,
                                checkedTrackColor = SyrionMidnightAccent,
                                uncheckedThumbColor = BunnyTextSecondary,
                                uncheckedTrackColor = BunnySurfaceElevated
                            )
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newUrl.isNotBlank()) {
                            onAddCustomSite(newName, newUrl, addToBubble)
                            showAddSiteDialog = false
                        }
                    }
                ) {
                    Text("Simpan", color = BunnyWhite)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddSiteDialog = false }) {
                    Text("Batal", color = BunnyTextSecondary)
                }
            }
        )
    }
}

private fun Modifier.homeStaggeredEntrance(index: Int): Modifier = composed {
    val alphaAnim = remember { Animatable(0f) }
    val offsetAnim = remember { Animatable(18f) }
    val density = LocalDensity.current

    LaunchedEffect(Unit) {
        delay(index * 42L)
        launch {
            alphaAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
            )
        }
        launch {
            offsetAnim.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
            )
        }
    }

    this.graphicsLayer {
        alpha = alphaAnim.value
        translationY = with(density) { offsetAnim.value.dp.toPx() }
    }
}

private fun Modifier.springPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.965f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "home_press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
private fun BentoActionTile(
    icon: ImageVector,
    label: String,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorder),
        modifier = modifier
            .fillMaxWidth()
            .springPressScale(interactionSource, pressedScale = 0.955f)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = BunnyWhite,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = BunnyWhite
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SiteShortcutCircle(
    site: SiteShortcut,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .width(58.dp)
            .springPressScale(interactionSource, pressedScale = 0.93f)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            )
            .testTag("site_shortcut_${site.id}")
    ) {
        Box(modifier = Modifier.size(54.dp), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(if (site.isLoggedIn) BunnySurfaceElevated else Color.Transparent),
                contentAlignment = Alignment.Center
            ) {
                val accent = Color(site.accentHex)
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = if (site.isLoggedIn) {
                        Stroke(width = 1.6.dp.toPx())
                    } else {
                        Stroke(
                            width = 1.2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        )
                    }
                    drawCircle(
                        color = if (site.isLoggedIn) accent.copy(alpha = 0.72f) else BunnyBorder,
                        style = stroke
                    )
                }
                Text(
                    text = site.badgeChar,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (site.isLoggedIn) accent else BunnyTextSecondary
                )
            }

            if (site.isLoggedIn) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(BunnyWhite)
                )
            }

            if (site.sessionCount > 1) {
                Surface(
                    shape = CircleShape,
                    color = BunnySurfaceHighlight,
                    border = BorderStroke(1.dp, BunnyBlack),
                    modifier = Modifier.align(Alignment.BottomEnd)
                ) {
                    Text(
                        text = site.sessionCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = BunnyWhite,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
        Text(
            text = site.name,
            style = MaterialTheme.typography.bodySmall,
            color = BunnyTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HomeNowPlayingCard(
    playback: AudioPlaybackState,
    trackTitle: String,
    trackArtist: String,
    artworkUrl: String,
    onClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    onStopPlayback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val progress = if (playback.durationMs > 0L) {
        (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val subLine = when {
        playback.isBuffering && !playback.isPlaying -> "Memuat audio..."
        !playback.errorMessage.isNullOrBlank() -> playback.errorMessage
        playback.currentLyric.isNotBlank() && !playback.currentLyric.equals(trackTitle, ignoreCase = true) ->
            "$trackArtist · ${playback.currentLyric}"
        else -> trackArtist
    }

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(22.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .springPressScale(interactionSource)
            .testTag("home_now_playing_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(BunnySurfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    if (artworkUrl.isNotBlank()) {
                        AsyncImage(
                            model = artworkUrl,
                            contentDescription = trackTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.MusicNote,
                            contentDescription = null,
                            tint = SyrionElectricBlue,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (playback.isPlaying) "SEDANG DIPUTAR" else if (playback.isBuffering) "MEMUAT STREAM" else "TERAKHIR DIPUTAR",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        ),
                        color = SyrionElectricBlue
                    )
                    Text(
                        text = trackTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = BunnyWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("home_now_playing_toggle")
                ) {
                    if (playback.isBuffering && !playback.isPlaying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = BunnyWhite
                        )
                    } else {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playback.isPlaying) "Jeda" else "Putar",
                            tint = BunnyWhite
                        )
                    }
                }

                IconButton(
                    onClick = onNextTrack,
                    modifier = Modifier.testTag("home_now_playing_next")
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "Lagu berikutnya",
                        tint = BunnyWhite
                    )
                }

                IconButton(
                    onClick = onStopPlayback,
                    modifier = Modifier.testTag("home_now_playing_stop")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = "Matikan musik",
                        tint = Color(0xFFFF8896)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(BunnySurfaceElevated)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.5.dp)
                        .background(SyrionElectricBlue)
                )
            }
        }
    }
}

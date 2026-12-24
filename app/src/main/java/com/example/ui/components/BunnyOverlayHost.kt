package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.assistant.VoiceAssistantUiState
import com.example.audio.AudioPlaybackState
import com.example.model.CookieSession
import com.example.model.OverlayMode
import com.example.model.SiteShortcut
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.SyrionBlueGlow
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun BunnyOverlayHost(
    overlayEnabled: Boolean,
    overlayMode: OverlayMode,
    lyricBubbleEnabled: Boolean,
    lyricScale: Float = 0.85f,
    bubbleScale: Float = 1.00f,
    playback: AudioPlaybackState,
    sites: List<SiteShortcut>,
    activeSite: SiteShortcut?,
    desktopMode: Boolean,
    adBlockEnabled: Boolean,
    isOnBrowser: Boolean,
    hideLyricPill: Boolean,
    voiceState: VoiceAssistantUiState = VoiceAssistantUiState(),
    onBubbleSingleTap: () -> Unit,
    onBubbleDoubleTap: () -> Unit,
    onBubbleTripleTap: () -> Unit = {},
    onBubbleLongPress: () -> Unit = {},
    onCloseOverlay: () -> Unit,
    onSwitchOverlayMode: (OverlayMode) -> Unit,
    onOpenSite: (SiteShortcut) -> Unit,
    onLongPressSite: (SiteShortcut) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNextTrack: () -> Unit = {},
    onToggleLyricBubble: () -> Unit = {},
    onStopPlayback: () -> Unit = {},
    onDesktopToggle: () -> Unit,
    onDownloadClick: () -> Unit,
    onAdBlockToggle: () -> Unit,
    onSearchBrowserClick: () -> Unit,
    onReloadBrowserClick: () -> Unit,
    onGoHomeClick: () -> Unit,
    onOpenDownloadsClick: () -> Unit,
    onSaveSessionClick: () -> Unit,
    onAiPageClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (!overlayEnabled) return

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hasActiveTrack = playback.currentTrack != null
    val scaleFactor = bubbleScale.coerceIn(0.70f, 1.35f)
    val scaledDiscDp = (54f * scaleFactor).dp
    val scaledLogoDp = (58f * scaleFactor).dp
    val scaledHubDiscDp = scaledDiscDp + 1.5.dp
    val scaledHubLogoDp = scaledLogoDp + 1.5.dp

    var anchoredLeft by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragXFromLeft by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var tapCount by remember { mutableIntStateOf(0) }
    var tapDispatchJob by remember { mutableStateOf<Job?>(null) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)
                    .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            )
    ) {
        val maxWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val maxHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val activeBubbleWidthDp = if (hasActiveTrack) (scaledDiscDp + 14.dp) else scaledLogoDp.coerceAtLeast(48.dp)
        val activeBubbleHeightDp = if (hasActiveTrack) (scaledDiscDp + 18.dp) else scaledLogoDp.coerceAtLeast(48.dp)
        val bubblePx = with(density) { activeBubbleWidthDp.toPx() }
        val edgeMarginPx = with(density) { 8.dp.toPx() }
        val minBubbleX = edgeMarginPx
        val maxBubbleX = (maxWidthPx - bubblePx - edgeMarginPx).coerceAtLeast(minBubbleX)

        val targetBubbleX = when {
            isDragging -> dragXFromLeft.coerceIn(minBubbleX, maxBubbleX)
            anchoredLeft -> minBubbleX
            else -> maxBubbleX
        }
        val animatedBubbleX by animateFloatAsState(
            targetValue = targetBubbleX,
            animationSpec = if (isDragging) snap() else spring(
                dampingRatio = 0.78f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "bubble_snap_x"
        )
        val currentXFromLeft = if (isDragging) targetBubbleX else animatedBubbleX
        val isBubbleOnLeft = anchoredLeft

        val containerAlign = if (isBubbleOnLeft) Alignment.CenterStart else Alignment.CenterEnd
        val edgeHorizontalOffsetPx = if (isBubbleOnLeft) edgeMarginPx else -edgeMarginPx

        val scrimAlpha by animateFloatAsState(
            targetValue = if (overlayMode != OverlayMode.HIDDEN) 0.36f else 0f,
            animationSpec = tween(220),
            label = "overlay_scrim_alpha"
        )
        if (scrimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .then(
                        if (overlayMode != OverlayMode.HIDDEN) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onCloseOverlay
                            )
                        } else {
                            Modifier
                        }
                    )
            )
        }

        val railAnchorPivot = TransformOrigin(if (isBubbleOnLeft) 0.1f else 0.9f, 0.5f)
        val safeLyricMaxWidthDp = (this@BoxWithConstraints.maxWidth - activeBubbleWidthDp - 24.dp).coerceIn(132.dp, 210.dp)

        // Single floating bubble (Syrion logo when idle -> Vinyl when song active)
        AnimatedVisibility(
            visible = overlayMode == OverlayMode.HIDDEN,
            enter = fadeIn(tween(130, delayMillis = 110)) + scaleIn(
                initialScale = 0.88f,
                transformOrigin = TransformOrigin(0.5f, 0.5f),
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
            ),
            exit = ExitTransition.None,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (hasActiveTrack && !hideLyricPill && !isDragging && !voiceState.isAwaitingCommand && !voiceState.isVerifyingSpeaker) {
                    val gapPx = with(density) { 2.dp.toPx() }
                    val lyricOffsetPx = if (isBubbleOnLeft) {
                        (currentXFromLeft + bubblePx + gapPx).roundToInt()
                    } else {
                        -((maxWidthPx - currentXFromLeft) + gapPx).roundToInt()
                    }
                    LyricPillCluster(
                        visible = lyricBubbleEnabled,
                        playback = playback,
                        onTapLyricCard = onOpenNowPlaying,
                        isBubbleOnLeft = isBubbleOnLeft,
                        lyricScale = lyricScale,
                        maxWidthDp = safeLyricMaxWidthDp,
                        modifier = Modifier
                            .align(if (isBubbleOnLeft) Alignment.CenterStart else Alignment.CenterEnd)
                            .offset { IntOffset(lyricOffsetPx, dragY.roundToInt() + with(density) { 8.dp.roundToPx() }) }
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset { IntOffset(currentXFromLeft.roundToInt(), dragY.roundToInt()) }
                        .size(width = activeBubbleWidthDp.coerceAtLeast(48.dp), height = activeBubbleHeightDp.coerceAtLeast(48.dp))
                        .zIndex(2f)
                        .pointerInput(maxWidthPx, maxBubbleX, maxHeightPx) {
                            detectDragGestures(
                                onDragStart = {
                                    tapDispatchJob?.cancel()
                                    tapCount = 0
                                    isDragging = true
                                    dragXFromLeft = animatedBubbleX
                                },
                                onDragEnd = {
                                    val center = dragXFromLeft + bubblePx / 2f
                                    anchoredLeft = center < (maxWidthPx / 2f)
                                    isDragging = false
                                },
                                onDragCancel = {
                                    val center = dragXFromLeft + bubblePx / 2f
                                    anchoredLeft = center < (maxWidthPx / 2f)
                                    isDragging = false
                                }
                            ) { change, dragAmount ->
                                change.consume()
                                dragXFromLeft = (dragXFromLeft + dragAmount.x).coerceIn(minBubbleX, maxBubbleX)
                                val maxY = maxHeightPx * 0.40f
                                dragY = (dragY + dragAmount.y).coerceIn(-maxY, maxY)
                            }
                        }
                        .pointerInput(hasActiveTrack) {
                            detectTapGestures(
                                onLongPress = {
                                    if (!isDragging) {
                                        tapDispatchJob?.cancel()
                                        tapCount = 0
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onBubbleLongPress()
                                    }
                                },
                                onTap = {
                                    if (isDragging) return@detectTapGestures
                                    tapDispatchJob?.cancel()
                                    val nextCount = tapCount + 1
                                    if (nextCount >= 3) {
                                        tapCount = 0
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onBubbleTripleTap()
                                    } else {
                                        tapCount = nextCount
                                        tapDispatchJob = scope.launch {
                                            delay(260L)
                                            val resolvedCount = tapCount
                                            tapCount = 0
                                            when (resolvedCount) {
                                                1 -> onBubbleSingleTap()
                                                2 -> {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onBubbleDoubleTap()
                                                }
                                            }
                                        }
                                    }
                                }
                            )
                        }
                        .testTag("floating_bunny_bubble"),
                    contentAlignment = if (isBubbleOnLeft) Alignment.CenterStart else Alignment.CenterEnd
                ) {
                    if (hasActiveTrack) {
                        VinylDiscBubble(
                            playback = playback,
                            discSize = scaledDiscDp,
                            showDottedHandle = true,
                            isBubbleOnLeft = isBubbleOnLeft
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.syrion_logo),
                            contentDescription = "Ketuk 1x menu, 2x Beranda, 3x Musik, tahan Bicara ke Syrion",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(scaledLogoDp)
                        )
                    }
                }
            }
        }

        // Edge-anchored expanded menus (MENU_RAIL / BROWSER_TOOLS) with spring animations
        Box(
            modifier = Modifier
                .align(containerAlign)
                .offset { IntOffset(edgeHorizontalOffsetPx.roundToInt(), dragY.roundToInt()) },
            contentAlignment = containerAlign
        ) {

            AnimatedVisibility(
                visible = overlayMode == OverlayMode.MENU_RAIL,
                enter = fadeIn(tween(190)) + scaleIn(
                    initialScale = 0.74f,
                    transformOrigin = railAnchorPivot,
                    animationSpec = spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMediumLow)
                ),
                exit = fadeOut(tween(120)) + scaleOut(
                    targetScale = 0.78f,
                    transformOrigin = railAnchorPivot,
                    animationSpec = tween(120)
                )
            ) {
                    // OVERLAY MODE 1: Monochrome Vertical Menu Rail (only sites with showInBubble == true)
                    // Default: NO icons highlighted & NO labels shown.
                    // On hover / finger slide: hovered circle turns solid white + black icon with label on inward side.
                    val railSites = remember(sites) { sites.filter { it.showInBubble } }
                    val splitIndex = (railSites.size + 1) / 2
                    val topSites = railSites.take(splitIndex)
                    val bottomSites = railSites.drop(splitIndex)

                    var hoveredItemId by remember { mutableStateOf<String?>(null) }
                    val itemBounds = remember { mutableStateMapOf<String, Pair<Float, Float>>() }

                    Column(
                        horizontalAlignment = if (isBubbleOnLeft) Alignment.Start else Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .pointerInput(railSites) {
                                awaitPointerEventScope {
                                    var pressY = 0f
                                    var slidBetween = false
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull()
                                        val y = change?.position?.y
                                        val matchedId = if (y != null) {
                                            itemBounds.entries.firstOrNull { (_, range) ->
                                                y >= range.first && y <= range.second
                                            }?.key
                                        } else null

                                        when (event.type) {
                                            PointerEventType.Enter,
                                            PointerEventType.Move -> {
                                                val isPressed = change?.pressed == true
                                                if (isPressed && abs((y ?: pressY) - pressY) > viewConfiguration.touchSlop) {
                                                    slidBetween = true
                                                }
                                                hoveredItemId = matchedId
                                            }
                                            PointerEventType.Press -> {
                                                pressY = y ?: 0f
                                                slidBetween = false
                                                hoveredItemId = matchedId
                                            }
                                            PointerEventType.Release -> {
                                                if (slidBetween && matchedId != null) {
                                                    railSites.firstOrNull { it.id == matchedId }?.let { onOpenSite(it) }
                                                }
                                                slidBetween = false
                                                hoveredItemId = null
                                            }
                                            PointerEventType.Exit -> {
                                                slidBetween = false
                                                hoveredItemId = null
                                            }
                                        }
                                    }
                                }
                            }
                            .testTag("overlay_mode_1_rail")
                    ) {
                        topSites.forEach { site ->
                            MonochromeRailSiteRow(
                                site = site,
                                isHovered = hoveredItemId == site.id,
                                isBubbleOnLeft = isBubbleOnLeft,
                                onPositioned = { top, bottom -> itemBounds[site.id] = top to bottom },
                                onClick = { onOpenSite(site) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onLongPressSite(site)
                                }
                            )
                        }

                        // Center Hub: Vinyl Disc when track active, or Syrion Logo when idle (no extra music title bar)
                        if (hasActiveTrack) {
                            @OptIn(ExperimentalFoundationApi::class)
                            Box(
                                modifier = Modifier
                                    .size(width = scaledHubDiscDp.coerceAtLeast(48.dp), height = scaledHubDiscDp.coerceAtLeast(48.dp))
                                    .combinedClickable(
                                        onClick = onOpenNowPlaying,
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onCloseOverlay()
                                            onBubbleLongPress()
                                        }
                                    )
                                    .testTag("overlay_center_bunny"),
                                contentAlignment = Alignment.Center
                            ) {
                                VinylDiscBubble(
                                    playback = playback,
                                    discSize = scaledHubDiscDp,
                                    showDottedHandle = false,
                                    isBubbleOnLeft = isBubbleOnLeft
                                )
                            }
                        } else {
                            // Idle Center Hub: Pure Syrion Logo (tap closes menu or opens browser tools in browser)
                            @OptIn(ExperimentalFoundationApi::class)
                            Box(
                                modifier = Modifier
                                    .size(width = scaledHubLogoDp.coerceAtLeast(48.dp), height = scaledHubLogoDp.coerceAtLeast(48.dp))
                                    .combinedClickable(
                                        onClick = {
                                            if (isOnBrowser) {
                                                onSwitchOverlayMode(OverlayMode.BROWSER_TOOLS)
                                            } else {
                                                onCloseOverlay()
                                            }
                                        },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onCloseOverlay()
                                            onBubbleLongPress()
                                        }
                                    )
                                    .testTag("overlay_center_bunny"),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.syrion_logo),
                                    contentDescription = "Syrion",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(scaledHubLogoDp)
                                )
                            }
                        }

                        bottomSites.forEach { site ->
                            MonochromeRailSiteRow(
                                site = site,
                                isHovered = hoveredItemId == site.id,
                                isBubbleOnLeft = isBubbleOnLeft,
                                onPositioned = { top, bottom -> itemBounds[site.id] = top to bottom },
                                onClick = { onOpenSite(site) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onLongPressSite(site)
                                }
                            )
                        }
                    }
            }

            AnimatedVisibility(
                visible = overlayMode == OverlayMode.BROWSER_TOOLS,
                enter = fadeIn(tween(190)) + scaleIn(
                    initialScale = 0.74f,
                    transformOrigin = railAnchorPivot,
                    animationSpec = spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMediumLow)
                ),
                exit = fadeOut(tween(120)) + scaleOut(
                    targetScale = 0.78f,
                    transformOrigin = railAnchorPivot,
                    animationSpec = tween(120)
                )
            ) {
                    // OVERLAY MODE 2: Contextual In-Browser Radial & Download Overlay (adaptive Left/Right side)
                    Column(
                        horizontalAlignment = if (isBubbleOnLeft) Alignment.Start else Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("overlay_mode_2_browser")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                onClick = onSaveSessionClick,
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xCC111115),
                                border = BorderStroke(1.dp, BunnyBorder),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = BunnyTextSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text("Simpan", style = MaterialTheme.typography.bodySmall, color = BunnyTextSecondary)
                                }
                            }

                            Surface(
                                onClick = onAiPageClick,
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xEE0C1633),
                                border = BorderStroke(1.dp, Color(0xFF4C8DFF)),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("overlay2_ai_page_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoAwesome,
                                        contentDescription = "AI Halaman",
                                        tint = Color(0xFF7CB2FF),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text("AI", style = MaterialTheme.typography.bodySmall, color = BunnyWhite)
                                }
                            }

                            if (hasActiveTrack) {
                                Surface(
                                    onClick = onStopPlayback,
                                    shape = CircleShape,
                                    color = Color(0xEE080D1C),
                                    border = BorderStroke(1.dp, Color(0xFF3B6FD9)),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("overlay2_stop_music_btn")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Filled.Stop,
                                            contentDescription = "Matikan lagu",
                                            tint = Color(0xFF7CB2FF),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                onClick = onDesktopToggle,
                                shape = RoundedCornerShape(16.dp),
                                color = Color(0xEE08080B),
                                border = BorderStroke(1.5.dp, if (desktopMode) SyrionBlueGlow else BunnyWhite),
                                modifier = Modifier
                                    .width(96.dp)
                                    .height(64.dp)
                                    .testTag("overlay2_desktop_btn")
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (desktopMode) SyrionBlueGlow else BunnyTextSecondary.copy(alpha = 0.45f))
                                    )
                                    Column(
                                        modifier = Modifier.align(Alignment.Center),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Outlined.Computer, contentDescription = "Desktop", tint = BunnyWhite, modifier = Modifier.size(20.dp))
                                        Text("Desktop", style = MaterialTheme.typography.bodySmall, color = BunnyWhite)
                                    }
                                }
                            }

                            Surface(
                                onClick = onDownloadClick,
                                shape = RoundedCornerShape(16.dp),
                                color = Color(0xEE08080B),
                                border = BorderStroke(1.5.dp, BunnyWhite),
                                modifier = Modifier
                                    .width(96.dp)
                                    .height(64.dp)
                                    .testTag("overlay2_download_btn")
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(Icons.Outlined.Download, contentDescription = "Unduh", tint = BunnyWhite, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text("Unduh", style = MaterialTheme.typography.bodySmall, color = BunnyWhite)
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                onClick = { onSwitchOverlayMode(OverlayMode.MENU_RAIL) },
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xEE08080B),
                                border = BorderStroke(1.3.dp, BunnyWhite),
                                modifier = Modifier.testTag("overlay2_situs_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Outlined.GridView, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(16.dp))
                                    Text("Situs", style = MaterialTheme.typography.bodySmall, color = BunnyWhite)
                                }
                            }

                            Surface(
                                onClick = onAdBlockToggle,
                                shape = CircleShape,
                                color = Color(0xEE08080B),
                                border = BorderStroke(1.3.dp, if (adBlockEnabled) BunnyWhite else BunnyBorder),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("overlay2_adblock_btn")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Outlined.Block,
                                        contentDescription = "Adblock",
                                        tint = if (adBlockEnabled) BunnyWhite else BunnyTextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Surface(
                                onClick = onSearchBrowserClick,
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xEE08080B),
                                border = BorderStroke(1.3.dp, BunnyWhite),
                                modifier = Modifier.testTag("overlay2_cari_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Outlined.Search, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(16.dp))
                                    Text("Cari", style = MaterialTheme.typography.bodySmall, color = BunnyWhite)
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val refreshButton: @Composable () -> Unit = {
                                Surface(
                                    onClick = onReloadBrowserClick,
                                    shape = if (isBubbleOnLeft) {
                                        RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp, topEnd = 28.dp, bottomEnd = 28.dp)
                                    } else {
                                        RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = 10.dp, bottomEnd = 10.dp)
                                    },
                                    color = Color(0xEE08080B),
                                    border = BorderStroke(1.5.dp, BunnyWhite),
                                    modifier = Modifier
                                        .width(48.dp)
                                        .height(82.dp)
                                        .testTag("overlay2_refresh_btn")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = "Muat ulang", tint = BunnyWhite, modifier = Modifier.size(22.dp))
                                    }
                                }
                            }

                            val middleToolsColumn: @Composable () -> Unit = {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        onClick = onGoHomeClick,
                                        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 14.dp, bottomStart = 8.dp, bottomEnd = 8.dp),
                                        color = Color(0xEE08080B),
                                        border = BorderStroke(1.5.dp, BunnyWhite),
                                        modifier = Modifier
                                            .width(50.dp)
                                            .height(48.dp)
                                            .testTag("overlay2_home_btn")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Outlined.Home, contentDescription = "Beranda", tint = BunnyWhite, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Surface(
                                        onClick = onOpenDownloadsClick,
                                        shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 18.dp, bottomEnd = 14.dp),
                                        color = Color(0xEE08080B),
                                        border = BorderStroke(1.5.dp, BunnyWhite),
                                        modifier = Modifier
                                            .width(50.dp)
                                            .height(48.dp)
                                            .testTag("overlay2_folder_btn")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Outlined.FolderOpen, contentDescription = "Unduhan", tint = BunnyWhite, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }
                            }

                            val centerHubButton: @Composable () -> Unit = {
                                @OptIn(ExperimentalFoundationApi::class)
                                Box(
                                    modifier = Modifier
                                        .size(width = scaledHubLogoDp.coerceAtLeast(48.dp), height = scaledHubLogoDp.coerceAtLeast(48.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (hasActiveTrack) onTogglePlayPause() else onCloseOverlay()
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                if (hasActiveTrack) onStopPlayback() else onCloseOverlay()
                                            }
                                        )
                                        .testTag("overlay2_center_bunny"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (hasActiveTrack) {
                                        VinylDiscBubble(
                                            playback = playback,
                                            discSize = scaledHubDiscDp,
                                            showDottedHandle = false,
                                            isBubbleOnLeft = isBubbleOnLeft
                                        )
                                    } else {
                                        Image(
                                            painter = painterResource(id = R.drawable.syrion_logo),
                                            contentDescription = "Tutup overlay",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.size(scaledHubLogoDp)
                                        )
                                    }
                                }
                            }

                            if (isBubbleOnLeft) {
                                centerHubButton()
                                middleToolsColumn()
                                refreshButton()
                            } else {
                                refreshButton()
                                middleToolsColumn()
                                centerHubButton()
                            }
                        }
                    }
            }
        }
    }
}

@Composable
fun SyrionDynamicIsland(
    voiceState: VoiceAssistantUiState,
    modifier: Modifier = Modifier
) {
    val isRejected = voiceState.isVerifyingSpeaker && !voiceState.isAwaitingCommand && (
        voiceState.statusBadge.contains("ditolak", ignoreCase = true) ||
            voiceState.statusBadge.contains("bukan pemilik", ignoreCase = true) ||
            voiceState.statusBadge.contains("tidak terdengar", ignoreCase = true)
        )
    val isVerifying = voiceState.isVerifyingSpeaker && !voiceState.isAwaitingCommand && !isRejected

    val accentColor = when {
        isRejected -> Color(0xFFFF5A5F)
        isVerifying -> Color(0xFFFFB74D)
        else -> SyrionBlueGlow
    }
    val badgeBgColor = when {
        isRejected -> Color(0xFF2D0D12)
        isVerifying -> Color(0xFF2A1D08)
        else -> Color(0xFF0C1A3D)
    }

    val pulseTransition = rememberInfiniteTransition(label = "dynamic_island_pulse")
    val borderAlpha by pulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isVerifying) 620 else 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "island_border_alpha"
    )
    val wavePhase by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "island_wave_phase"
    )

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = Color(0xFA03050A),
        border = BorderStroke(1.2.dp, accentColor.copy(alpha = borderAlpha)),
        shadowElevation = 14.dp,
        modifier = modifier
            .widthIn(min = 216.dp, max = 336.dp)
            .testTag("syrion_dynamic_island")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(badgeBgColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isVerifying || isRejected) Icons.Filled.Shield else Icons.Outlined.GraphicEq,
                    contentDescription = if (isVerifying || isRejected) "Verifikasi Suara Pemilik" else "Syrion Voice Aktif",
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = voiceState.statusBadge.ifBlank {
                        if (isVerifying) "Memverifikasi suara pemilik..."
                        else "Syrion aktif · Katakan perintah..."
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    ),
                    color = BunnyWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (voiceState.lastHeardText.isNotBlank()) {
                    Text(
                        text = voiceState.lastHeardText,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                        color = if (isRejected) Color(0xFFFFB4B7) else BunnyTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                modifier = Modifier.padding(end = 2.dp)
            ) {
                for (i in 0 until 3) {
                    val hFrac = if (isRejected) 0.32f else 0.42f + 0.58f * abs(sin((wavePhase + i * 1.15f).toDouble()).toFloat())
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height((14f * hFrac).dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                when {
                                    isRejected -> accentColor.copy(alpha = 0.7f)
                                    isVerifying -> if (i == 1) Color(0xFFFFD580) else accentColor
                                    else -> if (i == 1) Color(0xFF7CB2FF) else SyrionBlueGlow
                                }
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun MonochromeRailActionRow(
    label: String,
    isHovered: Boolean,
    isBubbleOnLeft: Boolean,
    testTag: String,
    onPositioned: (Float, Float) -> Unit,
    onClick: () -> Unit,
    iconContent: @Composable (Color) -> Unit
) {
    val labelPivot = TransformOrigin(if (isBubbleOnLeft) 0f else 1f, 0.5f)
    val labelBadge: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = isHovered,
            enter = fadeIn(tween(140)) + scaleIn(
                initialScale = 0.85f,
                transformOrigin = labelPivot,
                animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium)
            ),
            exit = fadeOut(tween(110)) + scaleOut(
                targetScale = 0.85f,
                transformOrigin = labelPivot,
                animationSpec = tween(110)
            )
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = BunnyWhite,
                shadowElevation = 6.dp
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    ),
                    color = BunnyBlack,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }

    val circleScale by animateFloatAsState(
        targetValue = if (isHovered) 1.10f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "rail_action_scale"
    )
    val circleBg by animateColorAsState(
        targetValue = if (isHovered) BunnyWhite else Color(0xF0050507),
        animationSpec = tween(150),
        label = "rail_action_bg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (isHovered) BunnyBlack else BunnyWhite,
        animationSpec = tween(150),
        label = "rail_action_tint"
    )

    val circleButton: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(onClick = onClick)
                .testTag(testTag),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .graphicsLayer {
                        scaleX = circleScale
                        scaleY = circleScale
                    }
                    .clip(CircleShape)
                    .background(circleBg)
                    .border(
                        width = if (isHovered) 1.8.dp else 1.4.dp,
                        color = BunnyWhite.copy(alpha = if (isHovered) 1f else 0.9f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                iconContent(iconTint)
            }
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.onGloballyPositioned { coords ->
            val bounds = coords.boundsInParent()
            onPositioned(bounds.top, bounds.bottom)
        }
    ) {
        if (isBubbleOnLeft) {
            circleButton()
            labelBadge()
        } else {
            labelBadge()
            circleButton()
        }
    }
}

@Composable
fun MonochromeRailSiteRow(
    site: SiteShortcut,
    isHovered: Boolean,
    isBubbleOnLeft: Boolean = false,
    onPositioned: (Float, Float) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val labelPivot = TransformOrigin(if (isBubbleOnLeft) 0f else 1f, 0.5f)
    val labelBadge: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = isHovered,
            enter = fadeIn(tween(140)) + scaleIn(
                initialScale = 0.85f,
                transformOrigin = labelPivot,
                animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium)
            ),
            exit = fadeOut(tween(110)) + scaleOut(
                targetScale = 0.85f,
                transformOrigin = labelPivot,
                animationSpec = tween(110)
            )
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = BunnyWhite,
                shadowElevation = 6.dp,
                modifier = Modifier.testTag("rail_hover_label_${site.name}")
            ) {
                Text(
                    text = site.name,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    ),
                    color = BunnyBlack,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }

    val circleButton: @Composable () -> Unit = {
        MonochromeRailSiteCircle(
            site = site,
            isHighlighted = isHovered,
            onClick = onClick,
            onLongClick = onLongClick
        )
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.onGloballyPositioned { coords ->
            val bounds = coords.boundsInParent()
            onPositioned(bounds.top, bounds.bottom)
        }
    ) {
        if (isBubbleOnLeft) {
            circleButton()
            labelBadge()
        } else {
            labelBadge()
            circleButton()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MonochromeRailSiteCircle(
    site: SiteShortcut,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    sizeDp: Int = 36
) {
    val circleScale by animateFloatAsState(
        targetValue = if (isHighlighted) 1.12f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "rail_site_scale"
    )
    val circleBg by animateColorAsState(
        targetValue = if (isHighlighted) BunnyWhite else Color(0xF0050507),
        animationSpec = tween(150),
        label = "rail_site_bg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (isHighlighted) BunnyBlack else BunnyWhite,
        animationSpec = tween(150),
        label = "rail_site_tint"
    )

    Box(
        modifier = Modifier
            .size(48.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("rail_site_${site.name}"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .graphicsLayer {
                    scaleX = circleScale
                    scaleY = circleScale
                }
                .clip(CircleShape)
                .background(circleBg)
                .border(
                    width = if (isHighlighted) 1.8.dp else 1.4.dp,
                    color = BunnyWhite.copy(alpha = if (isHighlighted) 1f else 0.9f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            SiteVectorGlyph(
                site = site,
                tint = iconTint,
                modifier = Modifier.size((sizeDp * 0.48f).dp)
            )
        }
    }
}

@Composable
fun SiteVectorGlyph(
    site: SiteShortcut,
    tint: Color = BunnyWhite,
    modifier: Modifier = Modifier
) {
    val id = site.id.lowercase()
    when {
        id.contains("youtube") -> Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.06f, h * 0.18f),
                size = Size(w * 0.88f, h * 0.64f),
                cornerRadius = CornerRadius(w * 0.18f, w * 0.18f),
                style = Stroke(width = 1.9.dp.toPx())
            )
            val play = Path().apply {
                moveTo(w * 0.42f, h * 0.36f)
                lineTo(w * 0.66f, h * 0.50f)
                lineTo(w * 0.42f, h * 0.64f)
                close()
            }
            drawPath(play, color = tint)
        }
        id.contains("facebook") -> Text(
            text = "f",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 22.sp),
            color = tint
        )
        id.contains("chatgpt") -> Canvas(modifier = modifier) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = size.minDimension * 0.25f
            for (k in 0 until 6) {
                val angle = (k * 60.0) * PI / 180.0
                val px = cx + (r * 0.92f * cos(angle)).toFloat()
                val py = cy + (r * 0.92f * sin(angle)).toFloat()
                drawCircle(
                    color = tint,
                    radius = r * 0.72f,
                    center = Offset(px, py),
                    style = Stroke(width = 1.4.dp.toPx())
                )
            }
        }
        id.contains("instagram") -> Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.12f, h * 0.12f),
                size = Size(w * 0.76f, h * 0.76f),
                cornerRadius = CornerRadius(w * 0.22f, w * 0.22f),
                style = Stroke(width = 1.9.dp.toPx())
            )
            drawCircle(
                color = tint,
                radius = w * 0.19f,
                center = Offset(w * 0.5f, h * 0.5f),
                style = Stroke(width = 1.9.dp.toPx())
            )
            drawCircle(
                color = tint,
                radius = w * 0.055f,
                center = Offset(w * 0.72f, h * 0.28f)
            )
        }
        id.contains("claude") -> Canvas(modifier = modifier) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = size.minDimension * 0.44f
            for (k in 0 until 4) {
                val angle = (k * 45.0) * PI / 180.0
                val dx = (r * cos(angle)).toFloat()
                val dy = (r * sin(angle)).toFloat()
                drawLine(
                    color = tint,
                    start = Offset(cx - dx, cy - dy),
                    end = Offset(cx + dx, cy + dy),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        id.contains("pinterest") -> Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            drawCircle(
                color = tint,
                radius = w * 0.40f,
                center = Offset(w * 0.5f, h * 0.5f),
                style = Stroke(width = 1.8.dp.toPx())
            )
            val pPath = Path().apply {
                moveTo(w * 0.41f, h * 0.75f)
                lineTo(w * 0.46f, h * 0.34f)
                lineTo(w * 0.58f, h * 0.34f)
                cubicTo(w * 0.72f, h * 0.34f, w * 0.72f, h * 0.56f, w * 0.56f, h * 0.56f)
                lineTo(w * 0.45f, h * 0.56f)
            }
            drawPath(
                pPath,
                color = tint,
                style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        id.contains("tiktok") -> Text(
            text = "♪",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 20.sp),
            color = tint
        )
        id == "x" -> Text(
            text = "𝕏",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 19.sp),
            color = tint
        )
        id.contains("kick") -> Text(
            text = "K",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 19.sp),
            color = tint
        )
        else -> Text(
            text = site.badgeChar,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp),
            color = tint
        )
    }
}

/**
 * Long-press Cookie Session Switcher anchored cleanly beside the site icon rail, matching Gambar 5:
 * Dark #070709 container, right pointer arrow, "Kelola" + refresh icon, outlined rounded session capsules,
 * and clicking any session swaps cookies and launches directly into that site.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CookieSwitcherPopover(
    site: SiteShortcut,
    allSites: List<SiteShortcut>,
    detectedAccountHint: String? = null,
    onDismiss: () -> Unit,
    onSelectSite: (SiteShortcut) -> Unit,
    onSelectSession: (String) -> Unit,
    onSaveNewSession: (String, String) -> Unit,
    onRenameSession: (String, String, String) -> Unit = { _, _, _ -> },
    onDeleteSession: (String) -> Unit,
    onStartFreshLogin: () -> Unit = {},
    onOpenInChromeTab: (SiteShortcut) -> Unit = {}
) {
    var manageMode by remember { mutableStateOf(false) }
    var showAddSessionDialog by remember { mutableStateOf(false) }
    var editingSession by remember { mutableStateOf<CookieSession?>(null) }
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { isShown = true }
    val backdropAlpha by animateFloatAsState(
        targetValue = if (isShown) 0.6f else 0f,
        animationSpec = tween(220),
        label = "cookie_popover_scrim"
    )
    val listState = rememberLazyListState()
    val rightColumnSites = remember(allSites) { allSites.take(5) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = backdropAlpha))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        AnimatedVisibility(
            visible = isShown,
            enter = fadeIn(tween(200)) + scaleIn(
                initialScale = 0.86f,
                transformOrigin = TransformOrigin(0.92f, 0.5f),
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
            ) + slideInHorizontally(
                animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)
            ) { it / 6 },
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            Row(
                modifier = Modifier
                    .padding(start = 14.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
            // Left Anchored Popover Card + Right-pointing triangle pointer matching Gambar 5
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color(0xF8070709),
                        border = BorderStroke(1.1.dp, Color(0xFF33333C)),
                        shadowElevation = 20.dp,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .testTag("cookie_switcher_popover")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = site.name,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = BunnyWhite
                                    )
                                    Text(
                                        text = "${site.domain} · ${site.sessions.size}/10",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BunnyTextSecondary
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        onClick = { manageMode = !manageMode },
                                        shape = RoundedCornerShape(20.dp),
                                        color = if (manageMode) BunnyWhite else Color(0xFF101014),
                                        border = BorderStroke(1.dp, Color(0xFF3C3C46)),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = if (manageMode) "Selesai" else "Kelola",
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                color = if (manageMode) BunnyBlack else BunnyWhite,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { showAddSessionDialog = true },
                                        modifier = Modifier.testTag("cookie_save_session_btn")
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF101014))
                                                .border(1.dp, Color(0xFF3C3C46), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "Simpan sesi baru", tint = BunnyWhite, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }

                            LazyColumn(
                                state = listState,
                                modifier = Modifier.heightIn(max = 250.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                if (site.sessions.isEmpty()) {
                                    item {
                                        Text(
                                            text = "Belum ada sesi tersimpan. Login di browser atau ketuk Login Akun Baru di bawah, lalu ketuk ↻ untuk menyimpan.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BunnyTextSecondary,
                                            modifier = Modifier.padding(vertical = 10.dp)
                                        )
                                    }
                                } else {
                                    items(site.sessions, key = { it.id }) { session ->
                                        val isActive = site.activeSessionId == session.id
                                        Surface(
                                            onClick = { if (!manageMode) onSelectSession(session.id) },
                                            shape = RoundedCornerShape(20.dp),
                                            color = Color(0xFF0C0C10),
                                            border = BorderStroke(
                                                width = if (isActive) 1.3.dp else 1.dp,
                                                color = if (isActive) BunnyWhite.copy(alpha = 0.8f) else Color(0xFF2D2D36)
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("cookie_session_${session.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(0xFF26262C)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = session.displayName.take(1).uppercase(),
                                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = BunnyWhite
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = session.displayName,
                                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = BunnyWhite,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = session.accountEmail,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = BunnyTextSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                if (manageMode) {
                                                    IconButton(
                                                        onClick = { editingSession = session },
                                                        modifier = Modifier.testTag("cookie_rename_session_${session.id}")
                                                    ) {
                                                        Icon(Icons.Outlined.Edit, contentDescription = "Ubah nama sesi", tint = BunnyWhite)
                                                    }
                                                    IconButton(onClick = { onDeleteSession(session.id) }) {
                                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus", tint = BunnyTextSecondary)
                                                    }
                                                } else {
                                                    if (isActive) {
                                                        Icon(Icons.Outlined.Check, contentDescription = "Aktif", tint = SyrionBlueGlow, modifier = Modifier.size(16.dp))
                                                    }
                                                    IconButton(
                                                        onClick = { editingSession = session },
                                                        modifier = Modifier.testTag("cookie_rename_session_${session.id}")
                                                    ) {
                                                        Icon(
                                                            Icons.Outlined.Edit,
                                                            contentDescription = "Ubah nama sesi",
                                                            tint = BunnyTextSecondary,
                                                            modifier = Modifier.size(17.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Surface(
                                onClick = onStartFreshLogin,
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xFF121218),
                                border = BorderStroke(1.dp, Color(0xFF383844)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("cookie_fresh_login_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PersonAdd,
                                        contentDescription = null,
                                        tint = BunnyWhite,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Login Akun ${site.name} Baru",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = BunnyWhite
                                    )
                                }
                            }

                            Surface(
                                onClick = { onOpenInChromeTab(site) },
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xFF0C1220),
                                border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("cookie_open_chrome_tab_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.OpenInBrowser,
                                        contentDescription = null,
                                        tint = SyrionElectricBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Buka di Chrome / Brave Tab",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = BunnyWhite
                                    )
                                }
                            }
                        }
                    }

                    // Pointer arrow triangle pointing to the active site icon on the right rail
                    Canvas(modifier = Modifier.size(width = 10.dp, height = 18.dp)) {
                        val tri = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(size.width, size.height / 2f)
                            lineTo(0f, size.height)
                            close()
                        }
                        drawPath(tri, color = Color(0xFF33333C))
                    }
                }
            }

            // Right Vertical Site Strip matching Gambar 5 (white dot + count badge + label)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rightColumnSites.forEach { s ->
                    val selected = s.id == site.id
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.clickable { onSelectSite(s) }
                    ) {
                        Box(modifier = Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF0A0A0D))
                                    .border(
                                        width = if (selected) 2.dp else 1.3.dp,
                                        color = if (selected) BunnyWhite else Color(0xFF42424C),
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                SiteVectorGlyph(site = s, modifier = Modifier.size(22.dp))
                            }
                            if (s.isLoggedIn) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(2.dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(BunnyWhite)
                                )
                            }
                            if (s.sessionCount > 0) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF282830),
                                    border = BorderStroke(1.dp, BunnyBlack),
                                    modifier = Modifier.align(Alignment.BottomEnd)
                                ) {
                                    Text(
                                        text = s.sessionCount.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = BunnyWhite,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = s.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) BunnyWhite else BunnyTextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        }
    }

    if (showAddSessionDialog) {
        val suggestedEmail = remember(site.id, detectedAccountHint) {
            detectedAccountHint?.takeIf { it.isNotBlank() }.orEmpty()
        }
        var name by remember(site.id) { mutableStateOf(suggestedEmail) }
        var email by remember(site.id) { mutableStateOf(suggestedEmail) }
        AlertDialog(
            onDismissRequest = { showAddSessionDialog = false },
            containerColor = BunnySurface,
            title = { Text("Simpan Sesi ${site.name}", color = BunnyWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nama / Label Akun (mis. ruangsintaks@gmail.com)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email / Keterangan") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveNewSession(name, email)
                    showAddSessionDialog = false
                }) {
                    Text("Simpan", color = BunnyWhite)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddSessionDialog = false }) {
                    Text("Batal", color = BunnyTextSecondary)
                }
            }
        )
    }

    editingSession?.let { target ->
        var editName by remember(target.id) { mutableStateOf(target.displayName) }
        var editEmail by remember(target.id) { mutableStateOf(target.accountEmail) }
        AlertDialog(
            onDismissRequest = { editingSession = null },
            containerColor = BunnySurface,
            title = { Text("Ubah Nama Sesi ${site.name}", color = BunnyWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("Nama Akun / Email") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = editEmail,
                        onValueChange = { editEmail = it },
                        label = { Text("Keterangan / Email Cadangan") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameSession(target.id, editName, editEmail)
                    editingSession = null
                }) {
                    Text("Simpan", color = BunnyWhite)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingSession = null }) {
                    Text("Batal", color = BunnyTextSecondary)
                }
            }
        )
    }
}

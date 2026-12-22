package com.example

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.configureAppCheck
import com.example.data.BunnyServiceGraph
import com.example.model.AppTab
import com.example.model.OverlayMode
import com.example.overlay.BunnyAssistantOverlayService
import com.example.ui.components.BunnyOverlayHost
import com.example.ui.components.CookieSwitcherPopover
import com.example.ui.components.DownloadLinkSheet
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.ChatAiScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MusicLibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.OnlineMusicScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.screens.WatchScreen
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyTLTheme
import com.example.ui.theme.BunnyWhite
import com.example.viewmodel.BunnyViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: BunnyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            BunnyTLTheme {
                BunnyRootApp(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        BunnyServiceGraph.get(this).isAppForeground.value = true
    }

    override fun onStop() {
        super.onStop()
        val graph = BunnyServiceGraph.get(this)
        graph.isAppForeground.value = false
        val prefs = viewModel.preferences.value
        if (prefs.overlayEnabled && prefs.systemOverlayEnabled && Settings.canDrawOverlays(this)) {
            BunnyAssistantOverlayService.start(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val urlRegex = Regex("""https?://\S+""")
            val extractedUrl = urlRegex.find(sharedText)?.value ?: sharedText
            if (extractedUrl.startsWith("http")) {
                viewModel.inspectUrlForDownload(extractedUrl, fromShare = true)
            }
        }
    }
}

@Composable
private fun BunnyRootApp(viewModel: BunnyViewModel) {
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val sites by viewModel.sites.collectAsStateWithLifecycle()
    val activeSite by viewModel.activeSite.collectAsStateWithLifecycle()
    val browserUrl by viewModel.browserUrl.collectAsStateWithLifecycle()
    val browserTitle by viewModel.browserTitle.collectAsStateWithLifecycle()
    val detectedVideoUrl by viewModel.detectedVideoUrl.collectAsStateWithLifecycle()
    val browserCommandSeq by viewModel.browserCommandSeq.collectAsStateWithLifecycle()

    val overlayMode by viewModel.overlayMode.collectAsStateWithLifecycle()
    val cookiePopoverSite by viewModel.cookiePopoverSite.collectAsStateWithLifecycle()
    val showAiModelPicker by viewModel.showAiModelPicker.collectAsStateWithLifecycle()

    val libraryTracks by viewModel.libraryTracks.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    val onlineChartTracks by viewModel.onlineChartTracks.collectAsStateWithLifecycle()
    val onlineGenreTracks by viewModel.onlineGenreTracks.collectAsStateWithLifecycle()
    val onlineSearchResults by viewModel.onlineSearchResults.collectAsStateWithLifecycle()
    val selectedOnlineGenre by viewModel.selectedOnlineGenre.collectAsStateWithLifecycle()
    val isOnlineLoading by viewModel.isOnlineLoading.collectAsStateWithLifecycle()

    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val isInspectingLink by viewModel.isInspectingLink.collectAsStateWithLifecycle()
    val inspectedLinkInfo by viewModel.inspectedLinkInfo.collectAsStateWithLifecycle()

    val watchItems by viewModel.watchItems.collectAsStateWithLifecycle()
    val selectedWatchPlugin by viewModel.selectedWatchPlugin.collectAsStateWithLifecycle()
    val isWatchLoading by viewModel.isWatchLoading.collectAsStateWithLifecycle()

    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isChatGenerating by viewModel.isChatGenerating.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    var showBrowserUrlBar by remember { mutableStateOf(false) }

    val shouldInterceptBack = currentTab != AppTab.HOME ||
        overlayMode != OverlayMode.HIDDEN ||
        cookiePopoverSite != null ||
        inspectedLinkInfo != null ||
        isInspectingLink

    BackHandler(enabled = shouldInterceptBack) {
        viewModel.navigateBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
    ) {
        when (currentTab) {
            AppTab.HOME -> HomeScreen(
                sites = sites,
                prefs = prefs,
                showAiModelPicker = showAiModelPicker,
                onNavigate = { viewModel.navigateTo(it) },
                onOpenSite = { viewModel.openSiteInBrowser(it) },
                onLongPressSite = { viewModel.showCookiePopover(it) },
                onAddCustomSite = { n, u, showInBubble -> viewModel.addCustomSite(n, u, showInBubble) },
                onToggleSiteInBubble = { viewModel.toggleSiteInBubble(it) },
                onRemoveCustomSite = { viewModel.removeCustomSite(it) },
                onToggleOverlay = { viewModel.setOverlayEnabled(it) },
                onToggleAiEngine = { viewModel.setAiEngineEnabled(it) },
                onOpenAiModelPicker = { viewModel.openAiModelPicker(it) },
                onSelectAiModel = { viewModel.setSelectedAiModel(it) }
            )

            AppTab.CHAT_AI -> ChatAiScreen(
                messages = chatMessages,
                activeModelId = prefs.selectedAiModelId,
                isGenerating = isChatGenerating,
                errorMessage = chatError,
                onBack = { viewModel.navigateBack() },
                onSendMessage = { viewModel.sendChatMessage(it) },
                onClearChat = { viewModel.clearChatHistory() },
                onOpenModelPicker = {
                    viewModel.navigateTo(AppTab.HOME)
                    viewModel.openAiModelPicker(true)
                }
            )

            AppTab.MUSIK -> MusicLibraryScreen(
                tracks = libraryTracks,
                playlists = playlists,
                playback = playback,
                onBack = { viewModel.navigateBack() },
                onOpenOnlineMusic = { viewModel.navigateTo(AppTab.ONLINE_MUSIK) },
                onOpenSettings = { viewModel.navigateTo(AppTab.SETTINGS) },
                onPlayTrack = { track, q -> viewModel.playTrack(track, q) },
                onOpenNowPlaying = { viewModel.navigateTo(AppTab.NOW_PLAYING) },
                onTogglePlayPause = { viewModel.audioPlayer.togglePlayPause() },
                onPrevious = { viewModel.audioPlayer.playPrevious() },
                onNext = { viewModel.audioPlayer.playNext() },
                onCreatePlaylist = { viewModel.musicRepo.createPlaylist(it) },
                onToggleTrackInPlaylist = { plId, trackId -> viewModel.toggleTrackInPlaylist(plId, trackId) },
                onImportLocalAudio = { uris -> viewModel.importLocalAudioUris(uris) }
            )

            AppTab.ONLINE_MUSIK -> OnlineMusicScreen(
                libraryTracks = libraryTracks,
                chartTracks = onlineChartTracks,
                genreTracks = onlineGenreTracks,
                searchResults = onlineSearchResults,
                selectedGenre = selectedOnlineGenre,
                isLoading = isOnlineLoading,
                autoDownload = prefs.autoDownloadOnline,
                playback = playback,
                onBack = { viewModel.navigateBack() },
                onRefresh = { viewModel.loadOnlineMusic(selectedOnlineGenre) },
                onToggleAutoDownload = { viewModel.toggleAutoDownloadOnline() },
                onSelectGenre = { viewModel.loadOnlineMusic(it) },
                onSearch = { viewModel.searchOnlineMusic(it) },
                onPlayTrack = { track, q -> viewModel.playTrack(track, q) },
                onAddToLibrary = { viewModel.addTrackToLibrary(it) },
                onToggleLike = { viewModel.toggleLikeTrack(it) },
                onOpenNowPlaying = { viewModel.navigateTo(AppTab.NOW_PLAYING) },
                onTogglePlayPause = { viewModel.audioPlayer.togglePlayPause() },
                onPrevious = { viewModel.audioPlayer.playPrevious() },
                onNext = { viewModel.audioPlayer.playNext() }
            )

            AppTab.NOW_PLAYING -> NowPlayingScreen(
                playback = playback,
                lyricBubbleEnabled = prefs.lyricBubbleEnabled,
                onBack = { viewModel.navigateBack() },
                onTogglePlayPause = { viewModel.audioPlayer.togglePlayPause() },
                onSeek = { viewModel.audioPlayer.seekTo(it) },
                onPrevious = { viewModel.audioPlayer.playPrevious() },
                onNext = { viewModel.audioPlayer.playNext() },
                onToggleLike = { viewModel.toggleLikeTrack(it) },
                onToggleLyricBubble = { viewModel.setLyricBubbleEnabled(!prefs.lyricBubbleEnabled) },
                onUpdateDsp = { viewModel.updateDsp(it) }
            )

            AppTab.BROWSER -> BrowserScreen(
                url = browserUrl,
                title = browserTitle,
                activeSite = activeSite,
                desktopMode = prefs.desktopUserAgent,
                adBlockEnabled = prefs.adBlockEnabled,
                detectedVideoUrl = detectedVideoUrl,
                commandSeq = browserCommandSeq,
                lastCommand = viewModel.lastBrowserCommand,
                showUrlBar = showBrowserUrlBar,
                onToggleUrlBar = { showBrowserUrlBar = it },
                onPageUpdated = { u, t -> viewModel.onBrowserPageUpdated(u, t) },
                onVideoDetected = { viewModel.onWebViewVideoStreamDetected(it) },
                onNavigateUrl = { viewModel.openUrlInBrowser(it) },
                onOpenCookiePopover = {
                    activeSite?.let { viewModel.showCookiePopover(it) }
                },
                onInspectDownload = {
                    viewModel.inspectUrlForDownload(browserUrl, detectedVideoUrl)
                },
                onBackHome = { viewModel.navigateBack() }
            )

            AppTab.DOWNLOADS -> DownloadsScreen(
                downloads = downloads,
                onBack = { viewModel.navigateBack() },
                onInspectLink = { viewModel.inspectUrlForDownload(it, null) },
                onDeleteDownload = { viewModel.extractorRepo.deleteDownload(it) },
                onRetryDownload = { viewModel.retryDownload(it) },
                onExportDownload = { viewModel.exportDownloadToGalleryOrMusic(it) },
                onPlayVideoItem = { viewModel.navigateTo(AppTab.VIDEOS) }
            )

            AppTab.VIDEOS -> VideosScreen(
                downloads = downloads,
                onBack = { viewModel.navigateBack() },
                onExportDownload = { viewModel.exportDownloadToGalleryOrMusic(it) },
                onDeleteDownload = { viewModel.extractorRepo.deleteDownload(it) }
            )

            AppTab.TONTON -> WatchScreen(
                plugins = viewModel.watchPlugins,
                selectedPlugin = selectedWatchPlugin,
                items = watchItems,
                isLoading = isWatchLoading,
                onBack = { viewModel.navigateBack() },
                onSelectPlugin = { plugin, cat, q -> viewModel.loadWatchCatalog(plugin, cat, q) },
                onOpenDetailUrl = { url, title -> viewModel.openUrlInBrowser(url, title) }
            )

            AppTab.SETTINGS -> SettingsScreen(
                prefs = prefs,
                onBack = { viewModel.navigateBack() },
                onToggleOverlay = { viewModel.setOverlayEnabled(it) },
                onToggleSystemOverlay = { viewModel.setSystemOverlayEnabled(it) },
                onToggleLyricBubble = { viewModel.setLyricBubbleEnabled(it) },
                onChangeLyricScale = { viewModel.setLyricScale(it) },
                onToggleAiEngine = { viewModel.setAiEngineEnabled(it) },
                onToggleDesktopUa = { viewModel.toggleDesktopUa() },
                onToggleAdBlock = { viewModel.toggleAdBlock() },
                onOpenAiPicker = {
                    viewModel.navigateTo(AppTab.HOME)
                    viewModel.openAiModelPicker(true)
                }
            )
        }

        // Unified Floating Bubble (Bunny -> Vinyl when song active) + 1x tap Menu + 2x tap Amber Lyric Pill
        BunnyOverlayHost(
            overlayEnabled = prefs.overlayEnabled,
            overlayMode = overlayMode,
            lyricBubbleEnabled = prefs.lyricBubbleEnabled,
            lyricScale = prefs.lyricScale,
            playback = playback,
            sites = sites,
            activeSite = activeSite,
            desktopMode = prefs.desktopUserAgent,
            adBlockEnabled = prefs.adBlockEnabled,
            isOnBrowser = currentTab == AppTab.BROWSER,
            hideLyricPill = currentTab == AppTab.NOW_PLAYING,
            onBubbleSingleTap = { viewModel.onBubbleTapped() },
            onBubbleDoubleTap = { viewModel.toggleLyricBubbleByDoubleTap() },
            onCloseOverlay = { viewModel.switchOverlayMode(OverlayMode.HIDDEN) },
            onSwitchOverlayMode = { viewModel.switchOverlayMode(it) },
            onOpenSite = { viewModel.openSiteInBrowser(it) },
            onLongPressSite = { viewModel.showCookiePopover(it) },
            onOpenNowPlaying = { viewModel.navigateTo(AppTab.NOW_PLAYING) },
            onTogglePlayPause = { viewModel.audioPlayer.togglePlayPause() },
            onDesktopToggle = { viewModel.toggleDesktopUa() },
            onDownloadClick = {
                if (currentTab == AppTab.BROWSER) {
                    viewModel.inspectUrlForDownload(browserUrl, detectedVideoUrl)
                } else {
                    viewModel.navigateTo(AppTab.DOWNLOADS)
                }
            },
            onAdBlockToggle = { viewModel.toggleAdBlock() },
            onSearchBrowserClick = {
                viewModel.switchOverlayMode(OverlayMode.HIDDEN)
                showBrowserUrlBar = true
            },
            onReloadBrowserClick = {
                viewModel.sendBrowserCommand("RELOAD")
                viewModel.switchOverlayMode(OverlayMode.HIDDEN)
            },
            onGoHomeClick = { viewModel.navigateTo(AppTab.HOME) },
            onOpenDownloadsClick = { viewModel.navigateTo(AppTab.DOWNLOADS) },
            onSaveSessionClick = {
                val target = activeSite ?: sites.firstOrNull()
                if (target != null) {
                    viewModel.cookieVault.captureCurrentWebViewCookies(target.id, browserUrl)
                    viewModel.showToast("Cookie ${target.name} disimpan")
                }
            }
        )

        // Cookie Session Switcher Popover (long-press any site icon)
        cookiePopoverSite?.let { site ->
            CookieSwitcherPopover(
                site = site,
                allSites = sites,
                onDismiss = { viewModel.dismissCookiePopover() },
                onSelectSite = { viewModel.showCookiePopover(it) },
                onSelectSession = { sessionId -> viewModel.switchCookieSession(site.id, sessionId) },
                onSaveNewSession = { name, email -> viewModel.saveCurrentBrowserSession(site.id, name, email) },
                onDeleteSession = { sessionId -> viewModel.deleteCookieSession(site.id, sessionId) }
            )
        }

        // Download Link Inspector & Format Selection Sheet
        DownloadLinkSheet(
            isLoading = isInspectingLink,
            info = inspectedLinkInfo,
            onDismiss = { viewModel.dismissDownloadSheet() },
            onStartDownload = { info, type, label, stream, size, lyrics ->
                viewModel.startDownload(info, type, label, stream, size, lyrics)
            }
        )

        // Sleek Floating Toast Pill
        AnimatedVisibility(
            visible = !toastMessage.isNullOrBlank(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 26.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xF204060B),
                border = BorderStroke(1.dp, BunnyBorderBright),
                shadowElevation = 12.dp
            ) {
                Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        text = toastMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyWhite
                    )
                }
            }
        }
    }
}

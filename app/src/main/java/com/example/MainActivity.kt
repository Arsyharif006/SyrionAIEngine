package com.example

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.BunnyServiceGraph
import com.example.model.AppTab
import com.example.model.OverlayMode
import com.example.overlay.BunnyAssistantOverlayService
import com.example.ui.components.BunnyOverlayHost
import com.example.ui.components.CookieSwitcherPopover
import com.example.ui.components.DownloadLinkSheet
import com.example.ui.components.OfflineAiModelPickerDialog
import com.example.ui.components.SyrionDynamicIsland
import com.example.ui.components.VoiceLockEnrollmentDialog
import com.example.ui.screens.AppControlScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.ChatAiScreen
import com.example.ui.screens.DocumentStudioScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.FileHubScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MusicLibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.OnlineMusicScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WatchScreen
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.SyrionBlueGlow
import com.example.ui.theme.BunnyTLTheme
import com.example.ui.theme.BunnyWhite
import com.example.viewmodel.BunnyViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: BunnyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sanitizeStaleWebViewSeedFiles()
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            BunnyTLTheme {
                BunnyRootApp(viewModel = viewModel)
            }
        }
    }

    private fun sanitizeStaleWebViewSeedFiles() {
        runCatching {
            val dataDirPath = applicationInfo?.dataDir ?: return
            val webViewDir = java.io.File(dataDirPath, "app_webview")
            if (!webViewDir.isDirectory) return
            listOf("variations_seed", "variations_seed_new").forEach { name ->
                val f = java.io.File(webViewDir, name)
                if (f.exists() && f.isFile && f.length() == 0L) {
                    f.delete()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val graph = BunnyServiceGraph.get(this)
        graph.isAppForeground.value = true
        val prefs = viewModel.preferences.value
        val needOverlay = prefs.overlayEnabled && prefs.systemOverlayEnabled && Settings.canDrawOverlays(this)
        val needWake = prefs.wakeWordEnabled && graph.voiceAssistant.hasRecordPermission()
        if (needOverlay || needWake) {
            runCatching { BunnyAssistantOverlayService.start(this) }
        }
    }

    override fun onStop() {
        super.onStop()
        BunnyServiceGraph.get(this).isAppForeground.value = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.getStringExtra(AppLockBlockedActivity.EXTRA_OPEN_TAB) == "APP_CONTROL") {
            viewModel.refreshAppControlAnalytics()
            viewModel.navigateTo(AppTab.APP_CONTROL)
        }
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
    val browserTabs by viewModel.browserTabs.collectAsStateWithLifecycle()
    val activeBrowserTabId by viewModel.activeBrowserTabId.collectAsStateWithLifecycle()
    val activeSite by viewModel.activeSite.collectAsStateWithLifecycle()
    val browserUrl by viewModel.browserUrl.collectAsStateWithLifecycle()
    val browserTitle by viewModel.browserTitle.collectAsStateWithLifecycle()
    val detectedVideoUrl by viewModel.detectedVideoUrl.collectAsStateWithLifecycle()
    val browserNavigationSeq by viewModel.browserNavigationSeq.collectAsStateWithLifecycle()
    val browserCommandSeq by viewModel.browserCommandSeq.collectAsStateWithLifecycle()
    val activePageContext by viewModel.activePageContext.collectAsStateWithLifecycle()

    val overlayMode by viewModel.overlayMode.collectAsStateWithLifecycle()
    val cookiePopoverSite by viewModel.cookiePopoverSite.collectAsStateWithLifecycle()
    val showAiModelPicker by viewModel.showAiModelPicker.collectAsStateWithLifecycle()

    val libraryTracks by viewModel.libraryTracks.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    val onlineChartTracks by viewModel.onlineChartTracks.collectAsStateWithLifecycle()
    val onlineSearchResults by viewModel.onlineSearchResults.collectAsStateWithLifecycle()
    val isOnlineLoading by viewModel.isOnlineLoading.collectAsStateWithLifecycle()
    val lrcSearchResults by viewModel.lrcSearchResults.collectAsStateWithLifecycle()
    val isSearchingLyrics by viewModel.isSearchingLyrics.collectAsStateWithLifecycle()

    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val isInspectingLink by viewModel.isInspectingLink.collectAsStateWithLifecycle()
    val inspectedLinkInfo by viewModel.inspectedLinkInfo.collectAsStateWithLifecycle()

    val docStudioSubTab by viewModel.docStudioSubTab.collectAsStateWithLifecycle()
    val docDraft by viewModel.docDraft.collectAsStateWithLifecycle()
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val bgHistory by viewModel.bgHistory.collectAsStateWithLifecycle()
    val activeBgItem by viewModel.activeBgItem.collectAsStateWithLifecycle()
    val isGeneratingDocument by viewModel.isGeneratingDocument.collectAsStateWithLifecycle()
    val isRemovingBg by viewModel.isRemovingBg.collectAsStateWithLifecycle()

    val watchItems by viewModel.watchItems.collectAsStateWithLifecycle()
    val selectedWatchPlugin by viewModel.selectedWatchPlugin.collectAsStateWithLifecycle()
    val isWatchLoading by viewModel.isWatchLoading.collectAsStateWithLifecycle()

    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val offlineModelStates by viewModel.offlineModelStates.collectAsStateWithLifecycle()
    val isChatGenerating by viewModel.isChatGenerating.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val voiceAssistantState by viewModel.voiceAssistantState.collectAsStateWithLifecycle()
    val speakerModelState by viewModel.speakerModelState.collectAsStateWithLifecycle()
    val ownerVoiceProfile by viewModel.ownerVoiceProfile.collectAsStateWithLifecycle()
    val showVoiceEnrollmentDialog by viewModel.showVoiceEnrollmentDialog.collectAsStateWithLifecycle()
    val isAccessibilityEnabled by viewModel.isAccessibilityEnabled.collectAsStateWithLifecycle()
    val appUsageSummaries by viewModel.appUsageSummaries.collectAsStateWithLifecycle()
    val categoryUsageSummaries by viewModel.categoryUsageSummaries.collectAsStateWithLifecycle()
    val weeklyUsageBars by viewModel.weeklyUsageBars.collectAsStateWithLifecycle()
    val totalTodayUsageMillis by viewModel.totalTodayUsageMillis.collectAsStateWithLifecycle()
    val defaultAppUnlockTime by viewModel.defaultAppUnlockTime.collectAsStateWithLifecycle()
    val hasUsagePermission by viewModel.hasUsagePermission.collectAsStateWithLifecycle()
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
        AnimatedContent(
            targetState = currentTab,
            transitionSpec = {
                if (targetState == AppTab.NOW_PLAYING) {
                    (slideInVertically(
                        animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
                    ) { it / 3 } + fadeIn(tween(240))) togetherWith fadeOut(tween(180))
                } else if (initialState == AppTab.NOW_PLAYING) {
                    fadeIn(tween(220)) togetherWith (slideOutVertically(
                        animationSpec = tween(220)
                    ) { it / 3 } + fadeOut(tween(180)))
                } else {
                    (fadeIn(tween(210)) + scaleIn(
                        initialScale = 0.97f,
                        animationSpec = tween(210)
                    )) togetherWith fadeOut(tween(150))
                }
            },
            label = "main_tab_transition"
        ) { tab ->
            when (tab) {
            AppTab.HOME -> HomeScreen(
                sites = sites,
                prefs = prefs,
                playback = playback,
                onNavigate = { viewModel.navigateTo(it) },
                onOpenSite = { viewModel.openSiteInBrowser(it) },
                onLongPressSite = { viewModel.showCookiePopover(it) },
                onAddCustomSite = { n, u, showInBubble -> viewModel.addCustomSite(n, u, showInBubble) },
                onToggleSiteInBubble = { viewModel.toggleSiteInBubble(it) },
                onRemoveCustomSite = { viewModel.removeCustomSite(it) },
                onToggleOverlay = { viewModel.setOverlayEnabled(it) },
                onToggleAiEngine = { viewModel.setAiEngineEnabled(it) },
                onOpenAiModelPicker = { viewModel.openAiModelPicker(it) },
                onOpenNowPlaying = { viewModel.navigateTo(AppTab.NOW_PLAYING) },
                onTogglePlayPause = { viewModel.audioPlayer.togglePlayPause() },
                onNextTrack = { viewModel.audioPlayer.playNext() },
                onStopPlayback = { viewModel.stopMusicPlayback() },
                onOpenDocumentStudio = { subTab -> viewModel.openDocumentStudio(subTab) },
                lockedAppsCount = appUsageSummaries.count { it.isLocked },
                todayAppUsageMillis = totalTodayUsageMillis
            )

            AppTab.CHAT_AI -> ChatAiScreen(
                messages = chatMessages,
                activeModelId = prefs.selectedAiModelId,
                activeModelState = offlineModelStates[prefs.selectedAiModelId],
                aiEngineEnabled = prefs.aiEngineEnabled,
                isGenerating = isChatGenerating,
                errorMessage = chatError,
                activePageContext = activePageContext,
                playback = playback,
                libraryCount = libraryTracks.size,
                wakeWordEnabled = prefs.wakeWordEnabled,
                voiceLockEnforced = prefs.voiceLockEnabled &&
                    prefs.voiceLockApplyToChatMic &&
                    ownerVoiceProfile?.isValid == true &&
                    speakerModelState.status == com.example.assistant.SpeakerModelStatus.READY,
                onBack = { viewModel.navigateBack() },
                onSendMessage = { viewModel.sendChatMessage(it) },
                onCancelGeneration = { viewModel.cancelChatGeneration() },
                onEnableAiEngine = { viewModel.setAiEngineEnabled(true) },
                onClearChat = { viewModel.clearChatHistory() },
                onClearPageContext = { viewModel.clearActivePageContext() },
                onOpenModelPicker = { viewModel.openAiModelPicker(true) },
                onDownloadActiveModel = { viewModel.downloadOfflineAiModel(prefs.selectedAiModelId) },
                onCancelModelDownload = { viewModel.cancelOfflineAiModelDownload(prefs.selectedAiModelId) },
                onPauseWakeWordForStt = { viewModel.pauseWakeWordForStt(it) },
                onStartLockedVoiceInput = { onStatus, onTranscript, onRejected, onErr ->
                    viewModel.startLockedChatVoiceCapture(onStatus, onTranscript, onRejected, onErr)
                },
                onCancelLockedVoiceInput = { viewModel.cancelLockedChatVoiceCapture() },
                onPlayAiTrack = { rec, list -> viewModel.playAiRecommendedTrack(rec, list) },
                onPlayAllAiTracks = { list -> viewModel.playAllAiRecommendedTracks(list) },
                onAddAiTrackToLibrary = { rec -> viewModel.addAiTrackToLibrary(rec) },
                onOpenNowPlaying = { viewModel.navigateTo(AppTab.NOW_PLAYING) },
                onTogglePlayPause = { viewModel.audioPlayer.togglePlayPause() },
                onPreviousTrack = { viewModel.audioPlayer.playPrevious() },
                onNextTrack = { viewModel.audioPlayer.playNext() },
                onStopTrack = { viewModel.stopMusicPlayback() }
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
                onDeleteTracks = { ids -> viewModel.removeTracksFromLibrary(ids) },
                onDeletePlaylist = { plId -> viewModel.musicRepo.deletePlaylist(plId) },
                onImportLocalAudio = { uris -> viewModel.importLocalAudioUris(uris) },
                onStopPlayback = { viewModel.stopMusicPlayback() }
            )

            AppTab.ONLINE_MUSIK -> OnlineMusicScreen(
                libraryTracks = libraryTracks,
                chartTracks = onlineChartTracks,
                searchResults = onlineSearchResults,
                isLoading = isOnlineLoading,
                autoDownload = prefs.autoDownloadOnline,
                playback = playback,
                onBack = { viewModel.navigateBack() },
                onRefresh = { viewModel.loadOnlineMusic() },
                onToggleAutoDownload = { viewModel.toggleAutoDownloadOnline() },
                onSearch = { q, lyricsOnly -> viewModel.searchOnlineMusic(q, lyricsOnly) },
                onPlayTrack = { track, q -> viewModel.playTrack(track, q) },
                onAddToLibrary = { viewModel.addTrackToLibrary(it) },
                onToggleLike = { viewModel.toggleLikeTrack(it) },
                onOpenNowPlaying = { viewModel.navigateTo(AppTab.NOW_PLAYING) },
                onTogglePlayPause = { viewModel.audioPlayer.togglePlayPause() },
                onPrevious = { viewModel.audioPlayer.playPrevious() },
                onNext = { viewModel.audioPlayer.playNext() },
                onStopPlayback = { viewModel.stopMusicPlayback() }
            )

            AppTab.NOW_PLAYING -> NowPlayingScreen(
                playback = playback,
                lyricBubbleEnabled = prefs.lyricBubbleEnabled,
                lrcSearchResults = lrcSearchResults,
                isSearchingLyrics = isSearchingLyrics,
                onBack = { viewModel.navigateBack() },
                onTogglePlayPause = { viewModel.audioPlayer.togglePlayPause() },
                onSeek = { viewModel.audioPlayer.seekTo(it) },
                onPrevious = { viewModel.audioPlayer.playPrevious() },
                onNext = { viewModel.audioPlayer.playNext() },
                onToggleShuffle = { viewModel.audioPlayer.toggleShuffle() },
                onToggleRepeat = { viewModel.audioPlayer.toggleRepeatOne() },
                onSelectQueueTrack = { track -> viewModel.playTrack(track, playback.queue) },
                onToggleLike = { viewModel.toggleLikeTrack(it) },
                onToggleLyricBubble = { viewModel.setLyricBubbleEnabled(!prefs.lyricBubbleEnabled) },
                onUpdateDsp = { viewModel.updateDsp(it) },
                onSearchLyrics = { viewModel.searchLyricsForTrack(it) },
                onSelectLyricsCandidate = { track, cand -> viewModel.applyLyricsCandidate(track, cand) },
                onSaveEditedLyrics = { track, raw -> viewModel.saveEditedLrcLyrics(track, raw) },
                onStopPlayback = { viewModel.stopMusicPlayback() }
            )

            AppTab.BROWSER -> BrowserScreen(
                tabs = browserTabs,
                activeTabId = activeBrowserTabId,
                url = browserUrl,
                title = browserTitle,
                activeSite = activeSite,
                desktopMode = prefs.desktopUserAgent,
                adBlockEnabled = prefs.adBlockEnabled,
                detectedVideoUrl = detectedVideoUrl,
                navigationSeq = browserNavigationSeq,
                commandSeq = browserCommandSeq,
                lastCommand = viewModel.lastBrowserCommand,
                showUrlBar = showBrowserUrlBar,
                onToggleUrlBar = { showBrowserUrlBar = it },
                onPageUpdated = { u, t -> viewModel.onBrowserPageUpdated(u, t) },
                onPopupPageUpdated = { u -> viewModel.onAuthPopupPageUpdated(u) },
                onAccountIdentityDetected = { pageUrl, identifier, fullName, fromTypedHint ->
                    viewModel.onWebViewAccountIdentity(pageUrl, identifier, fullName, fromTypedHint)
                },
                onVideoDetected = { viewModel.onWebViewVideoStreamDetected(it) },
                onNavigateUrl = { viewModel.openUrlInBrowser(it) },
                onSelectTab = { viewModel.switchBrowserTab(it) },
                onNewTab = { viewModel.openNewBrowserTab() },
                onCloseTab = { viewModel.closeBrowserTab(it) },
                onOpenCookiePopover = {
                    activeSite?.let { viewModel.showCookiePopover(it) }
                },
                onInspectDownload = {
                    viewModel.inspectUrlForDownload(browserUrl, detectedVideoUrl)
                },
                onAskAiAboutPage = { pageTitle, pageUrl, snippet, autoPrompt ->
                    viewModel.attachBrowserPageToChat(pageTitle, pageUrl, snippet, autoPrompt)
                },
                onOpenInChromeTab = { targetUrl ->
                    viewModel.openUrlInChromeTab(targetUrl, activeSite?.name ?: browserTitle)
                },
                onBackHome = { viewModel.navigateBack() }
            )

            AppTab.DOWNLOADS -> DownloadsScreen(
                downloads = downloads,
                onBack = { viewModel.navigateBack() },
                onInspectLink = { viewModel.inspectUrlForDownload(it, null) },
                onDeleteDownload = { viewModel.extractorRepo.deleteDownload(it) },
                onRetryDownload = { viewModel.retryDownload(it) },
                onExportDownload = { viewModel.exportDownloadToGalleryOrMusic(it) }
            )

            AppTab.FILES -> FileHubScreen(
                documents = documents,
                bgHistory = bgHistory,
                downloads = downloads,
                onBack = { viewModel.navigateBack() },
                onOpenDocumentStudio = { subTab -> viewModel.openDocumentStudio(subTab) },
                onOpenDocument = { viewModel.openGeneratedDocument(it) },
                onShareDocument = { viewModel.shareGeneratedDocument(it) },
                onSaveDocumentToDownloads = { viewModel.saveDocumentToDownloads(it) },
                onDeleteDocument = { viewModel.docRepo.deleteDocument(it) },
                onSaveBgToGallery = { viewModel.saveBgResultToGallery(it) },
                onShareBgResult = { viewModel.shareBgResult(it) },
                onDeleteBgHistoryItem = { viewModel.deleteBgHistoryItem(it) },
                onRetryDownload = { viewModel.retryDownload(it) },
                onExportDownload = { viewModel.exportDownloadToGalleryOrMusic(it) },
                onDeleteDownload = { viewModel.extractorRepo.deleteDownload(it) }
            )

            AppTab.DOKUMEN -> DocumentStudioScreen(
                selectedTabIndex = docStudioSubTab,
                draft = docDraft,
                documents = documents,
                bgHistory = bgHistory,
                activeBgItem = activeBgItem,
                isGeneratingDocument = isGeneratingDocument,
                isRemovingBg = isRemovingBg,
                onBack = { viewModel.navigateBack() },
                onSelectSubTab = { viewModel.setDocumentStudioSubTab(it) },
                onPickMediaForDocument = { uris -> viewModel.importMediaToDocumentDraft(uris) },
                onDraftTitleChange = { viewModel.docRepo.updateDraftTitle(it) },
                onDraftDescriptionChange = { viewModel.docRepo.updateDraftDescription(it) },
                onSelectFormat = { viewModel.docRepo.setDraftFormat(it) },
                onRotatePage = { id, deg -> viewModel.rotateDocumentPage(id, deg) },
                onMovePage = { id, dir -> viewModel.moveDocumentPage(id, dir) },
                onReorderPage = { from, to -> viewModel.reorderDocumentPage(from, to) },
                onRemovePage = { id -> viewModel.removeDocumentPage(id) },
                onClearDraft = { viewModel.docRepo.clearDraft() },
                onGenerateDocument = { viewModel.generateCurrentDocument() },
                onOpenDocument = { viewModel.openGeneratedDocument(it) },
                onShareDocument = { viewModel.shareGeneratedDocument(it) },
                onSaveDocumentToDownloads = { viewModel.saveDocumentToDownloads(it) },
                onLoadDocumentToDraft = {
                    viewModel.docRepo.loadDocumentIntoDraft(it)
                    viewModel.setDocumentStudioSubTab(0)
                    viewModel.showToast("Draft dimuat. Atur rotasi lalu buat ulang.")
                },
                onDeleteDocument = { viewModel.docRepo.deleteDocument(it) },
                onUploadImageForBgRemoval = { uri, mode, sens -> viewModel.removeBackgroundFromUri(uri, mode, sens) },
                onReprocessBgItem = { item, mode, sens -> viewModel.reprocessBgItem(item, mode, sens) },
                onSelectBgItem = { viewModel.selectBgHistoryItem(it) },
                onSaveBgToGallery = { viewModel.saveBgResultToGallery(it) },
                onShareBgResult = { viewModel.shareBgResult(it) },
                onSendBgToDocument = { viewModel.sendBgResultToDocument(it) },
                onDeleteBgHistoryItem = { viewModel.deleteBgHistoryItem(it) }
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
                isAccessibilityEnabled = isAccessibilityEnabled,
                speakerModelState = speakerModelState,
                ownerVoiceProfile = ownerVoiceProfile,
                onBack = { viewModel.navigateBack() },
                onToggleOverlay = { viewModel.setOverlayEnabled(it) },
                onToggleSystemOverlay = { viewModel.setSystemOverlayEnabled(it) },
                onToggleLyricBubble = { viewModel.setLyricBubbleEnabled(it) },
                onChangeLyricScale = { viewModel.setLyricScale(it) },
                onChangeBubbleScale = { viewModel.setBubbleScale(it) },
                onToggleWakeWord = { viewModel.setWakeWordEnabled(it) },
                onSelectVoiceWakeMode = { viewModel.setVoiceWakeMode(it) },
                onToggleVoiceLock = { viewModel.setVoiceLockEnabled(it) },
                onSelectVoiceLockStrictness = { viewModel.setVoiceLockStrictness(it) },
                onToggleVoiceLockChatMic = { viewModel.setVoiceLockApplyToChatMic(it) },
                onOpenVoiceEnrollment = { viewModel.openVoiceEnrollmentDialog(true) },
                onOpenAccessibilitySettings = { viewModel.openAccessibilitySettings() },
                onToggleAiEngine = { viewModel.setAiEngineEnabled(it) },
                onToggleDesktopUa = { viewModel.toggleDesktopUa() },
                onToggleAdBlock = { viewModel.toggleAdBlock() },
                onOpenAiPicker = {
                    viewModel.openAiModelPicker(true)
                }
            )

            AppTab.APP_CONTROL -> AppControlScreen(
                appSummaries = appUsageSummaries,
                categorySummaries = categoryUsageSummaries,
                weeklyUsageBars = weeklyUsageBars,
                totalTodayUsageMillis = totalTodayUsageMillis,
                defaultUnlockTime = defaultAppUnlockTime,
                hasUsagePermission = hasUsagePermission,
                isAccessibilityEnabled = isAccessibilityEnabled,
                onBack = { viewModel.navigateBack() },
                onRefresh = { viewModel.refreshAppControlAnalytics() },
                onOpenAccessibilitySettings = { viewModel.openAccessibilitySettings() },
                onSetGlobalUnlockTime = { h, m -> viewModel.setGlobalAppUnlockTime(h, m) },
                onAssignAppCategory = { pkg, lbl, cat -> viewModel.assignAppCategory(pkg, lbl, cat) },
                onSetAppDailyLimit = { pkg, lbl, lim, h, m -> viewModel.setAppDailyLimit(pkg, lbl, lim, h, m) },
                onLockAppUntilTomorrow = { pkg, lbl, h, m -> viewModel.lockAppUntilTomorrow(pkg, lbl, h, m) },
                onLockAppForHours = { pkg, lbl, hrs, mins -> viewModel.lockAppForHours(pkg, lbl, hrs, mins) },
                onUnlockApp = { pkg -> viewModel.unlockAppControl(pkg) },
                onSetCategoryRule = { cat, lim, h, m -> viewModel.setCategoryLimitRule(cat, lim, h, m) },
                onLockCategoryUntilTomorrow = { cat, h, m -> viewModel.lockCategoryUntilTomorrow(cat, h, m) },
                onUnlockCategory = { cat -> viewModel.unlockCategoryControl(cat) }
            )
            }
        }

        // Unified Floating Bubble (Syrion logo when idle -> Vinyl when song active) + revamped multi-tap & menus
        BunnyOverlayHost(
            overlayEnabled = prefs.overlayEnabled,
            overlayMode = overlayMode,
            lyricBubbleEnabled = prefs.lyricBubbleEnabled,
            lyricScale = prefs.lyricScale,
            bubbleScale = prefs.bubbleScale,
            playback = playback,
            sites = sites,
            activeSite = activeSite,
            desktopMode = prefs.desktopUserAgent,
            adBlockEnabled = prefs.adBlockEnabled,
            isOnBrowser = currentTab == AppTab.BROWSER,
            hideLyricPill = currentTab == AppTab.NOW_PLAYING,
            voiceState = voiceAssistantState,
            onBubbleSingleTap = { viewModel.onBubbleTapped() },
            onBubbleDoubleTap = { viewModel.onBubbleDoubleTap() },
            onBubbleTripleTap = { viewModel.onBubbleTripleTap() },
            onBubbleLongPress = { viewModel.onBubbleLongPress() },
            onCloseOverlay = { viewModel.switchOverlayMode(OverlayMode.HIDDEN) },
            onSwitchOverlayMode = { viewModel.switchOverlayMode(it) },
            onOpenSite = { viewModel.openSiteInBrowser(it) },
            onLongPressSite = { viewModel.showCookiePopover(it) },
            onOpenNowPlaying = { viewModel.navigateTo(AppTab.NOW_PLAYING) },
            onTogglePlayPause = { viewModel.audioPlayer.togglePlayPause() },
            onNextTrack = { viewModel.audioPlayer.playNext() },
            onToggleLyricBubble = { viewModel.toggleLyricBubbleByDoubleTap() },
            onStopPlayback = { viewModel.stopMusicPlayback() },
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
                val target = activeSite ?: viewModel.cookieVault.findSiteForUrl(browserUrl)
                if (target != null) {
                    viewModel.saveCurrentBrowserSession(target.id, "${target.name} Sesi", target.domain)
                } else {
                    viewModel.showToast("Buka situs login dulu untuk menyimpan cookie")
                }
            },
            onAiPageClick = {
                viewModel.switchOverlayMode(OverlayMode.HIDDEN)
                viewModel.sendBrowserCommand("OPEN_AI_SHEET")
            }
        )

        // Cookie Session Switcher Popover (long-press any site icon)
        cookiePopoverSite?.let { site ->
            CookieSwitcherPopover(
                site = site,
                allSites = sites,
                detectedAccountHint = viewModel.detectedAccountHintForSite(site.id),
                onDismiss = { viewModel.dismissCookiePopover() },
                onSelectSite = { viewModel.showCookiePopover(it) },
                onSelectSession = { sessionId -> viewModel.switchCookieSession(site.id, sessionId) },
                onSaveNewSession = { name, email -> viewModel.saveCurrentBrowserSession(site.id, name, email) },
                onRenameSession = { sessionId, newName, newEmail ->
                    viewModel.renameCookieSession(site.id, sessionId, newName, newEmail)
                },
                onDeleteSession = { sessionId -> viewModel.deleteCookieSession(site.id, sessionId) },
                onStartFreshLogin = { viewModel.startFreshSiteLogin(site.id) },
                onOpenInChromeTab = { targetSite -> viewModel.openUrlInChromeTab(targetSite.url, targetSite.name) }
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

        if (showAiModelPicker) {
            OfflineAiModelPickerDialog(
                selectedModelId = prefs.selectedAiModelId,
                modelStates = offlineModelStates,
                onDismiss = { viewModel.openAiModelPicker(false) },
                onSelectModel = { viewModel.setSelectedAiModel(it) },
                onDownloadModel = { viewModel.downloadOfflineAiModel(it) },
                onCancelDownload = { viewModel.cancelOfflineAiModelDownload(it) },
                onDeleteModel = { viewModel.deleteOfflineAiModel(it) }
            )
        }

        if (showVoiceEnrollmentDialog) {
            VoiceLockEnrollmentDialog(
                speakerVerifier = viewModel.speakerVerifier,
                modelState = speakerModelState,
                ownerProfile = ownerVoiceProfile,
                strictness = prefs.voiceLockStrictness,
                voiceLockEnabled = prefs.voiceLockEnabled,
                onDismiss = { viewModel.openVoiceEnrollmentDialog(false) },
                onDownloadModel = { viewModel.downloadSpeakerVerificationModel() },
                onCancelDownload = { viewModel.cancelSpeakerModelDownload() },
                onEnableVoiceLock = { viewModel.setVoiceLockEnabled(it) },
                onDeleteProfile = { viewModel.deleteOwnerVoiceProfile() },
                onPauseWakeWord = { viewModel.pauseWakeWordForStt(it) },
                onShowToast = { viewModel.showToast(it) }
            )
        }

        // In-App Dynamic Island Voice Status Pill at top center
        AnimatedVisibility(
            visible = voiceAssistantState.isAwaitingCommand || voiceAssistantState.isVerifyingSpeaker,
            enter = fadeIn(tween(190)) +
                expandHorizontally(
                    expandFrom = Alignment.CenterHorizontally,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
                ) +
                scaleIn(
                    initialScale = 0.84f,
                    transformOrigin = TransformOrigin(0.5f, 0f),
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
                ),
            exit = fadeOut(tween(150)) +
                shrinkHorizontally(
                    shrinkTowards = Alignment.CenterHorizontally,
                    animationSpec = tween(150)
                ) +
                slideOutVertically(tween(150)) { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(top = 6.dp)
        ) {
            SyrionDynamicIsland(voiceState = voiceAssistantState)
        }

        // Sleek Floating Toast Pill
        AnimatedVisibility(
            visible = !toastMessage.isNullOrBlank(),
            enter = fadeIn(tween(200)) + slideInVertically(
                animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMedium)
            ) { it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { it / 2 },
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

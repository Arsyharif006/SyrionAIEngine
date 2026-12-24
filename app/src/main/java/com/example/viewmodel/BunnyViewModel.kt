package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ChatAiRepository
import com.example.assistant.DeviceActionType
import com.example.assistant.DeviceAppLauncher
import com.example.assistant.OwnerVoiceProfile
import com.example.assistant.SpeakerModelState
import com.example.assistant.SpeakerModelStatus
import com.example.assistant.SpeakerVerificationResult
import com.example.assistant.SyrionAccessibilityService
import com.example.assistant.VoiceAssistantUiState
import com.example.assistant.VoiceCommandParser
import com.example.assistant.VoiceLockStrictness
import com.example.audio.AudioPlaybackState
import com.example.data.AppControlRepository
import com.example.data.BunnyPreferences
import com.example.data.BunnyServiceGraph
import com.example.data.OnlineMusicRepository
import com.example.data.VoiceDispatchEvent
import com.example.data.VoiceWakeMode
import com.example.data.WatchPlugin
import com.example.model.AiRecommendedTrack
import com.example.model.AppControlCategory
import com.example.model.AppTab
import com.example.model.AppUsageSummary
import com.example.model.CategoryUsageSummary
import com.example.model.DailyUsageBar
import com.example.model.BgRemovalMode
import com.example.model.BgRemovedImageItem
import com.example.model.BrowserPageContext
import com.example.model.BrowserTab
import com.example.model.ChatAttachment
import com.example.model.ChatAttachmentType
import com.example.model.ChatMessage
import com.example.model.DocumentDraftState
import com.example.model.DocumentOutputFormat
import com.example.model.DownloadItem
import com.example.model.DownloadMediaType
import com.example.model.DownloadStatus
import com.example.model.DspSettings
import com.example.model.GeneratedDocumentItem
import com.example.model.LrcSearchCandidate
import com.example.model.LyricLine
import com.example.model.MediaLinkInfo
import com.example.model.MusicPlaylist
import com.example.model.MusicTrack
import com.example.model.OverlayMode
import com.example.model.SiteShortcut
import com.example.model.WatchItem
import com.example.overlay.BunnyAssistantOverlayService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "BunnyViewModel"

class BunnyViewModel(application: Application) : AndroidViewModel(application) {

    private val graph = BunnyServiceGraph.get(application)
    private val prefsRepo = graph.prefsRepo
    val cookieVault = graph.cookieVault
    val musicRepo = graph.musicRepo
    val extractorRepo = graph.extractorRepo
    private val watchRepo = graph.watchRepo
    val docRepo = graph.docRepo
    val bgRemover = graph.bgRemover
    private val modelManager = graph.offlineModelManager
    private val chatRepo = graph.chatAiRepo
    private val appControlRepo = graph.appControlRepo
    val audioPlayer = graph.audioPlayer
    val speakerVerifier = graph.speakerVerifier

    val preferences: StateFlow<BunnyPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, BunnyPreferences())

    val sites: StateFlow<List<SiteShortcut>> = cookieVault.sites
    val libraryTracks: StateFlow<List<MusicTrack>> = musicRepo.libraryTracks
    val playlists: StateFlow<List<MusicPlaylist>> = musicRepo.playlists
    val downloads: StateFlow<List<DownloadItem>> = extractorRepo.downloads
    val docDraft: StateFlow<DocumentDraftState> = docRepo.draft
    val documents: StateFlow<List<GeneratedDocumentItem>> = docRepo.documents
    val bgHistory: StateFlow<List<BgRemovedImageItem>> = bgRemover.history
    val playbackState: StateFlow<AudioPlaybackState> = audioPlayer.state
    val voiceAssistantState: StateFlow<VoiceAssistantUiState> = graph.voiceAssistant.state
    val speakerModelState: StateFlow<SpeakerModelState> = speakerVerifier.modelState
    val ownerVoiceProfile: StateFlow<OwnerVoiceProfile?> = speakerVerifier.ownerProfile
    val lastVoiceVerificationResult: StateFlow<SpeakerVerificationResult?> = speakerVerifier.lastVerificationResult
    val isAccessibilityEnabled: StateFlow<Boolean> = SyrionAccessibilityService.isServiceConnected

    val appUsageSummaries: StateFlow<List<AppUsageSummary>> = appControlRepo.appUsageSummaries
    val categoryUsageSummaries: StateFlow<List<CategoryUsageSummary>> = appControlRepo.categorySummaries
    val weeklyUsageBars: StateFlow<List<DailyUsageBar>> = appControlRepo.weeklyUsageBars
    val totalTodayUsageMillis: StateFlow<Long> = appControlRepo.totalTodayUsageMillis
    val defaultAppUnlockTime: StateFlow<Pair<Int, Int>> = appControlRepo.defaultUnlockTime
    val hasUsagePermission: StateFlow<Boolean> = appControlRepo.hasUsagePermission

    private val _tabStack = MutableStateFlow(listOf(AppTab.HOME))
    val currentTab: StateFlow<AppTab> = _tabStack
        .let { flow ->
            val out = MutableStateFlow(AppTab.HOME)
            viewModelScope.launch { flow.collect { out.value = it.lastOrNull() ?: AppTab.HOME } }
            out.asStateFlow()
        }

    val canNavigateBack: Boolean get() = _tabStack.value.size > 1

    // Overlay states
    private val _overlayMode = MutableStateFlow(OverlayMode.HIDDEN)
    val overlayMode: StateFlow<OverlayMode> = _overlayMode.asStateFlow()

    private val _cookiePopoverSite = MutableStateFlow<SiteShortcut?>(null)
    val cookiePopoverSite: StateFlow<SiteShortcut?> = _cookiePopoverSite.asStateFlow()

    private val _showAiModelPicker = MutableStateFlow(false)
    val showAiModelPicker: StateFlow<Boolean> = _showAiModelPicker.asStateFlow()

    private val _showVoiceEnrollmentDialog = MutableStateFlow(false)
    val showVoiceEnrollmentDialog: StateFlow<Boolean> = _showVoiceEnrollmentDialog.asStateFlow()

    // Browser multi-tab states
    private val initialBrowserTab = BrowserTab(
        id = "tab_initial",
        title = "YouTube",
        url = "https://m.youtube.com/",
        activeSiteId = "youtube"
    )
    private val _browserTabs = MutableStateFlow(listOf(initialBrowserTab))
    val browserTabs: StateFlow<List<BrowserTab>> = _browserTabs.asStateFlow()

    private val _activeBrowserTabId = MutableStateFlow(initialBrowserTab.id)
    val activeBrowserTabId: StateFlow<String> = _activeBrowserTabId.asStateFlow()

    private val _activeSite = MutableStateFlow<SiteShortcut?>(null)
    val activeSite: StateFlow<SiteShortcut?> = _activeSite.asStateFlow()

    private val _browserUrl = MutableStateFlow(initialBrowserTab.url)
    val browserUrl: StateFlow<String> = _browserUrl.asStateFlow()

    private val _browserTitle = MutableStateFlow(initialBrowserTab.title)
    val browserTitle: StateFlow<String> = _browserTitle.asStateFlow()

    private val _detectedVideoUrl = MutableStateFlow<String?>(null)
    val detectedVideoUrl: StateFlow<String?> = _detectedVideoUrl.asStateFlow()

    private val _browserNavigationSeq = MutableStateFlow(0)
    val browserNavigationSeq: StateFlow<Int> = _browserNavigationSeq.asStateFlow()

    private val _browserCommandSeq = MutableStateFlow(0)
    val browserCommandSeq: StateFlow<Int> = _browserCommandSeq.asStateFlow()
    var lastBrowserCommand: String = ""
        private set

    private val _activePageContext = MutableStateFlow<BrowserPageContext?>(null)
    val activePageContext: StateFlow<BrowserPageContext?> = _activePageContext.asStateFlow()

    // Download inspection bottom sheet
    private val _isInspectingLink = MutableStateFlow(false)
    val isInspectingLink: StateFlow<Boolean> = _isInspectingLink.asStateFlow()

    private val _inspectedLinkInfo = MutableStateFlow<MediaLinkInfo?>(null)
    val inspectedLinkInfo: StateFlow<MediaLinkInfo?> = _inspectedLinkInfo.asStateFlow()

    private val _inspectError = MutableStateFlow<String?>(null)
    val inspectError: StateFlow<String?> = _inspectError.asStateFlow()

    private val _isShareDownloadMode = MutableStateFlow(false)
    val isShareDownloadMode: StateFlow<Boolean> = _isShareDownloadMode.asStateFlow()

    // Online Music
    private val _onlineChartTracks = MutableStateFlow<List<MusicTrack>>(emptyList())
    val onlineChartTracks: StateFlow<List<MusicTrack>> = _onlineChartTracks.asStateFlow()

    private val _onlineSearchResults = MutableStateFlow<List<MusicTrack>>(emptyList())
    val onlineSearchResults: StateFlow<List<MusicTrack>> = _onlineSearchResults.asStateFlow()

    private val _isOnlineLoading = MutableStateFlow(false)
    val isOnlineLoading: StateFlow<Boolean> = _isOnlineLoading.asStateFlow()

    // Auto lyrics search state
    private val _lrcSearchResults = MutableStateFlow<List<LrcSearchCandidate>>(emptyList())
    val lrcSearchResults: StateFlow<List<LrcSearchCandidate>> = _lrcSearchResults.asStateFlow()

    private val _isSearchingLyrics = MutableStateFlow(false)
    val isSearchingLyrics: StateFlow<Boolean> = _isSearchingLyrics.asStateFlow()

    // Tonton / Watch discovery
    val watchPlugins: List<WatchPlugin> = watchRepo.plugins
    private val _selectedWatchPlugin = MutableStateFlow(watchRepo.plugins.first())
    val selectedWatchPlugin: StateFlow<WatchPlugin> = _selectedWatchPlugin.asStateFlow()

    private val _watchItems = MutableStateFlow<List<WatchItem>>(emptyList())
    val watchItems: StateFlow<List<WatchItem>> = _watchItems.asStateFlow()

    private val _isWatchLoading = MutableStateFlow(false)
    val isWatchLoading: StateFlow<Boolean> = _isWatchLoading.asStateFlow()

    // Chat AI (persisted locally)
    private val chatHistoryFile: File
        get() = File(getApplication<Application>().filesDir, "chat_history_v1.json")

    private val defaultWelcomeMessage = ChatMessage(
        id = "welcome",
        isUser = false,
        text = "Halo! Saya asisten AI dari Syrion. Saya siap menjawab pertanyaanmu, mencarikan lagu di library maupun online, serta membuka aplikasi."
    )

    private val _chatMessages = MutableStateFlow(listOf(defaultWelcomeMessage))
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    val offlineModelStates: StateFlow<Map<String, com.example.model.OfflineModelState>> = modelManager.modelStates

    private val _isChatGenerating = MutableStateFlow(false)
    val isChatGenerating: StateFlow<Boolean> = _isChatGenerating.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    // Document & Remove BG Studio
    private val _docStudioSubTab = MutableStateFlow(0)
    val docStudioSubTab: StateFlow<Int> = _docStudioSubTab.asStateFlow()

    private val _isGeneratingDocument = MutableStateFlow(false)
    val isGeneratingDocument: StateFlow<Boolean> = _isGeneratingDocument.asStateFlow()

    private val _isRemovingBg = MutableStateFlow(false)
    val isRemovingBg: StateFlow<Boolean> = _isRemovingBg.asStateFlow()

    private val _activeBgItem = MutableStateFlow<BgRemovedImageItem?>(bgRemover.history.value.firstOrNull())
    val activeBgItem: StateFlow<BgRemovedImageItem?> = _activeBgItem.asStateFlow()

    // Status toast banner
    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private var activePlayJob: Job? = null
    private var activeChatJob: Job? = null
    private var watchLoadJob: Job? = null
    private var onlineSearchJob: Job? = null
    private var onlineSearchSeq: Long = 0L

    init {
        audioPlayer.onRequestPlayTrack = { targetTrack, targetQueue ->
            playTrack(targetTrack, targetQueue)
        }
        loadChatHistory()
        viewModelScope.launch {
            musicRepo.hydrateUnresolvedLibraryTracks()
        }
        viewModelScope.launch {
            libraryTracks.collect { lib ->
                syncRecommendationLibraryBadges(lib)
            }
        }
        viewModelScope.launch {
            graph.pendingExternalSite.collect { site ->
                if (site != null) {
                    graph.pendingExternalSite.value = null
                    openSiteInBrowser(site)
                }
            }
        }
        viewModelScope.launch {
            graph.pendingExternalTab.collect { tab ->
                if (tab != null) {
                    graph.pendingExternalTab.value = null
                    navigateTo(tab)
                }
            }
        }
        viewModelScope.launch {
            graph.pendingDocumentTabIndex.collect { idx ->
                if (idx != null) {
                    graph.pendingDocumentTabIndex.value = null
                    _docStudioSubTab.value = idx
                }
            }
        }
        viewModelScope.launch {
            graph.pendingDownloadInspectUrl.collect { url ->
                if (!url.isNullOrBlank()) {
                    graph.pendingDownloadInspectUrl.value = null
                    inspectUrlForDownload(url, null, fromShare = true)
                }
            }
        }
        viewModelScope.launch {
            graph.pendingCookieSite.collect { site ->
                if (site != null) {
                    graph.pendingCookieSite.value = null
                    showCookiePopover(site)
                }
            }
        }
        viewModelScope.launch {
            var lastWakeEnabled: Boolean? = null
            var lastVoiceMode: VoiceWakeMode? = null
            var lastVoiceLockEnabled: Boolean? = null
            var lastVoiceStrictness: VoiceLockStrictness? = null
            var lastOperational: Boolean? = null
            kotlinx.coroutines.flow.combine(
                prefsRepo.preferencesFlow,
                speakerVerifier.modelState,
                speakerVerifier.ownerProfile
            ) { prefs, _, _ ->
                prefs
            }.collect { prefs ->
                val operational = speakerVerifier.isVerificationOperational()
                if (lastVoiceLockEnabled != prefs.voiceLockEnabled ||
                    lastVoiceStrictness != prefs.voiceLockStrictness ||
                    lastOperational != operational
                ) {
                    lastVoiceLockEnabled = prefs.voiceLockEnabled
                    lastVoiceStrictness = prefs.voiceLockStrictness
                    lastOperational = operational
                    graph.voiceAssistant.setVoiceLockConfig(
                        prefs.voiceLockEnabled,
                        VoiceLockStrictness.BALANCED
                    )
                }
                if (lastVoiceMode != prefs.voiceWakeMode) {
                    lastVoiceMode = prefs.voiceWakeMode
                    graph.voiceAssistant.setVoiceWakeMode(prefs.voiceWakeMode)
                }
                if (lastWakeEnabled != prefs.wakeWordEnabled) {
                    lastWakeEnabled = prefs.wakeWordEnabled
                    graph.voiceAssistant.setWakeWordEnabled(prefs.wakeWordEnabled)
                }
            }
        }
        viewModelScope.launch {
            graph.pendingVoiceCommand.collect { event ->
                if (event != null) {
                    graph.pendingVoiceCommand.value = null
                    handleIncomingVoiceCommand(event)
                }
            }
        }
        viewModelScope.launch {
            graph.pendingScreenContext.collect { pair ->
                if (pair != null) {
                    graph.pendingScreenContext.value = null
                    val (ctx, prompt) = pair
                    attachBrowserPageToChat(
                        title = ctx.title,
                        url = ctx.url,
                        textSnippet = ctx.textSnippet,
                        autoPrompt = prompt
                    )
                }
            }
        }
        viewModelScope.launch {
            graph.closeBrowserTabsSignal.collect { seq ->
                if (seq > 0) {
                    closeAllBrowserTabs()
                }
            }
        }
        viewModelScope.launch {
            graph.asyncToastFeedback.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    graph.asyncToastFeedback.value = null
                    showToast(msg)
                }
            }
        }
        loadOnlineMusic()
        loadWatchCatalog(
            plugin = watchRepo.plugins.first(),
            category = watchRepo.plugins.first().defaultCategory,
            query = "",
            allowWebViewFallback = false
        )
    }

    fun navigateTo(tab: AppTab) {
        _overlayMode.value = OverlayMode.HIDDEN
        _cookiePopoverSite.value = null
        val cur = _tabStack.value
        if (cur.lastOrNull() != tab) {
            _tabStack.value = cur + tab
        }
        if (tab == AppTab.TONTON && _watchItems.value.isEmpty() && !_isWatchLoading.value) {
            val plugin = _selectedWatchPlugin.value
            loadWatchCatalog(plugin, plugin.defaultCategory, "", allowWebViewFallback = true)
        }
    }

    fun navigateBack(): Boolean {
        if (_cookiePopoverSite.value != null) {
            _cookiePopoverSite.value = null
            return true
        }
        if (_overlayMode.value != OverlayMode.HIDDEN) {
            _overlayMode.value = OverlayMode.HIDDEN
            return true
        }
        if (_inspectedLinkInfo.value != null || _isInspectingLink.value) {
            dismissDownloadSheet()
            return true
        }
        val cur = _tabStack.value
        if (cur.size > 1) {
            _tabStack.value = cur.dropLast(1)
            return true
        }
        return false
    }

    private fun syncActiveTabState(tab: BrowserTab) {
        _activeBrowserTabId.value = tab.id
        _browserUrl.value = tab.url
        _browserTitle.value = tab.title
        _detectedVideoUrl.value = tab.detectedVideoUrl
        _activeSite.value = tab.activeSiteId?.let { id -> sites.value.find { it.id == id } }
            ?: cookieVault.findSiteForUrl(tab.url)
    }

    fun openSiteInBrowser(site: SiteShortcut, forceResetSession: Boolean = false) {
        val latestSite = sites.value.find { it.id == site.id } ?: site
        cookieVault.ensureActiveSessionLoaded(latestSite.id)

        val existing = _browserTabs.value.firstOrNull {
            it.activeSiteId == latestSite.id || cookieVault.urlBelongsToSite(it.url, latestSite)
        }
        val targetTab = if (existing != null) {
            existing.copy(
                url = latestSite.url,
                title = latestSite.name,
                activeSiteId = latestSite.id,
                detectedVideoUrl = null
            )
        } else {
            BrowserTab(
                id = "tab_${UUID.randomUUID().toString().take(8)}",
                title = latestSite.name,
                url = latestSite.url,
                activeSiteId = latestSite.id
            )
        }
        _browserTabs.value = if (existing != null) {
            _browserTabs.value.map { if (it.id == existing.id) targetTab else it }
        } else {
            _browserTabs.value + targetTab
        }
        lastBrowserCommand = if (forceResetSession) "RESET_SESSION" else ""
        syncActiveTabState(targetTab)
        _browserNavigationSeq.value = _browserNavigationSeq.value + 1
        _cookiePopoverSite.value = null
        _overlayMode.value = OverlayMode.HIDDEN
        navigateTo(AppTab.BROWSER)
    }

    fun openUrlInBrowser(url: String, title: String = "Browser", openInNewTab: Boolean = false) {
        val clean = if (url.startsWith("http://") || url.startsWith("https://")) {
            url
        } else if (url.contains(".") && !url.contains(" ")) {
            "https://$url"
        } else {
            "https://www.google.com/search?q=${java.net.URLEncoder.encode(url, "UTF-8")}"
        }
        val matchedSite = cookieVault.findSiteForUrl(clean)
        if (matchedSite != null) {
            cookieVault.ensureActiveSessionLoaded(matchedSite.id)
        }
        val updatedTab = if (openInNewTab) {
            val fresh = BrowserTab(
                id = "tab_${UUID.randomUUID().toString().take(8)}",
                title = title,
                url = clean,
                activeSiteId = matchedSite?.id
            )
            _browserTabs.value = _browserTabs.value + fresh
            fresh
        } else {
            val activeId = _activeBrowserTabId.value
            val current = _browserTabs.value.firstOrNull { it.id == activeId }
                ?: _browserTabs.value.first()
            val modified = current.copy(
                url = clean,
                title = title,
                activeSiteId = matchedSite?.id,
                detectedVideoUrl = null
            )
            _browserTabs.value = _browserTabs.value.map { if (it.id == modified.id) modified else it }
            modified
        }
        lastBrowserCommand = ""
        syncActiveTabState(updatedTab)
        _browserNavigationSeq.value = _browserNavigationSeq.value + 1
        _overlayMode.value = OverlayMode.HIDDEN
        navigateTo(AppTab.BROWSER)
    }

    fun openUrlInChromeTab(url: String, label: String = "") {
        _cookiePopoverSite.value = null
        _overlayMode.value = OverlayMode.HIDDEN
        val clean = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        val engine = com.example.browser.CustomTabsHelper.openUrlInChromeOrBrave(getApplication(), clean)
        val targetName = label.ifBlank { "Halaman" }
        showToast("Membuka $targetName di ${engine.displayLabel}")
    }

    fun openNewBrowserTab(
        url: String = "https://www.google.com/",
        title: String = "Tab Baru"
    ) {
        val newTab = BrowserTab(
            id = "tab_${UUID.randomUUID().toString().take(8)}",
            title = title,
            url = url,
            activeSiteId = cookieVault.findSiteForUrl(url)?.id
        )
        _browserTabs.value = _browserTabs.value + newTab
        lastBrowserCommand = ""
        syncActiveTabState(newTab)
        _browserNavigationSeq.value = _browserNavigationSeq.value + 1
    }

    fun switchBrowserTab(tabId: String) {
        val target = _browserTabs.value.firstOrNull { it.id == tabId } ?: return
        syncActiveTabState(target)
    }

    fun closeBrowserTab(tabId: String) {
        val currentList = _browserTabs.value
        if (currentList.size <= 1) {
            val reset = BrowserTab(
                id = currentList.first().id,
                title = "Google",
                url = "https://www.google.com/"
            )
            _browserTabs.value = listOf(reset)
            lastBrowserCommand = ""
            syncActiveTabState(reset)
            _browserNavigationSeq.value = _browserNavigationSeq.value + 1
            return
        }
        val idx = currentList.indexOfFirst { it.id == tabId }
        val remaining = currentList.filterNot { it.id == tabId }
        _browserTabs.value = remaining
        if (_activeBrowserTabId.value == tabId) {
            val next = remaining.getOrElse((idx - 1).coerceAtLeast(0)) { remaining.first() }
            syncActiveTabState(next)
        }
    }

    fun closeAllBrowserTabs() {
        val currentFirst = _browserTabs.value.firstOrNull()
        val reset = BrowserTab(
            id = currentFirst?.id ?: "tab_initial",
            title = "Google",
            url = "https://www.google.com/"
        )
        _browserTabs.value = listOf(reset)
        lastBrowserCommand = ""
        syncActiveTabState(reset)
        _browserNavigationSeq.value = _browserNavigationSeq.value + 1
    }

    fun onBubbleTapped() {
        _cookiePopoverSite.value = null
        if (audioPlayer.state.value.currentTrack != null && _overlayMode.value == OverlayMode.HIDDEN) {
            audioPlayer.togglePlayPause()
            return
        }
        val tab = currentTab.value
        _overlayMode.value = when (_overlayMode.value) {
            OverlayMode.HIDDEN -> {
                if (tab == AppTab.BROWSER) OverlayMode.BROWSER_TOOLS else OverlayMode.MENU_RAIL
            }
            OverlayMode.MENU_RAIL, OverlayMode.BROWSER_TOOLS -> OverlayMode.HIDDEN
        }
    }

    fun switchOverlayMode(mode: OverlayMode) {
        _cookiePopoverSite.value = null
        _overlayMode.value = mode
    }

    fun showCookiePopover(site: SiteShortcut) {
        val fresh = sites.value.find { it.id == site.id } ?: site
        _cookiePopoverSite.value = fresh
    }

    fun dismissCookiePopover() {
        _cookiePopoverSite.value = null
    }

    fun switchCookieSession(siteId: String, sessionId: String) {
        viewModelScope.launch {
            val ok = cookieVault.switchSession(siteId, sessionId)
            _cookiePopoverSite.value = null
            if (ok) {
                val updatedSite = sites.value.find { it.id == siteId }
                if (updatedSite != null) {
                    openSiteInBrowser(updatedSite, forceResetSession = true)
                }
                showToast("Sesi ${updatedSite?.name.orEmpty()} diganti lewat cookie")
            }
        }
    }

    fun startFreshSiteLogin(siteId: String) {
        viewModelScope.launch {
            cookieVault.prepareFreshLoginSession(siteId)
            _cookiePopoverSite.value = null
            val updatedSite = sites.value.find { it.id == siteId }
            if (updatedSite != null) {
                openSiteInBrowser(updatedSite, forceResetSession = true)
                showToast("Browser bersih siap login akun ${updatedSite.name} baru")
            }
        }
    }

    fun saveCurrentBrowserSession(siteId: String, name: String, email: String) {
        viewModelScope.launch {
            val saved = cookieVault.saveNewSessionFromLiveWebView(siteId, name, email, _browserUrl.value)
            val updatedSite = sites.value.find { it.id == siteId }
            _cookiePopoverSite.value = updatedSite
            if (saved) {
                showToast("Sesi cookie ${updatedSite?.name.orEmpty()} disimpan")
            } else {
                showToast("Belum ada cookie login ${updatedSite?.name.orEmpty()}. Login di browser dulu.")
            }
        }
    }

    fun deleteCookieSession(siteId: String, sessionId: String) {
        cookieVault.deleteSession(siteId, sessionId)
        val refreshed = sites.value.find { it.id == siteId }
        _cookiePopoverSite.value = refreshed
        if (_activeSite.value?.id == siteId) {
            _activeSite.value = refreshed
        }
    }

    fun renameCookieSession(siteId: String, sessionId: String, newName: String, newEmail: String) {
        cookieVault.renameSession(siteId, sessionId, newName, newEmail)
        val refreshed = sites.value.find { it.id == siteId }
        _cookiePopoverSite.value = refreshed
        if (_activeSite.value?.id == siteId) {
            _activeSite.value = refreshed
        }
        showToast("Nama sesi cookie diperbarui")
    }

    fun detectedAccountHintForSite(siteId: String): String? =
        cookieVault.getDetectedAccountHint(siteId)

    fun onWebViewAccountIdentity(
        pageUrl: String,
        identifier: String,
        fullName: String,
        fromTypedHint: Boolean
    ) {
        val matchingSite = cookieVault.findSiteForUrl(pageUrl) ?: _activeSite.value ?: return
        cookieVault.recordLiveAccountIdentity(
            siteId = matchingSite.id,
            rawIdentifier = identifier,
            rawFullName = fullName,
            fromTypedHint = fromTypedHint
        )
        val refreshed = sites.value.find { it.id == matchingSite.id }
        if (_activeSite.value?.id == matchingSite.id && refreshed != null) {
            _activeSite.value = refreshed
        }
        if (_cookiePopoverSite.value?.id == matchingSite.id && refreshed != null) {
            _cookiePopoverSite.value = refreshed
        }
    }

    fun addCustomSite(name: String, url: String, showInBubble: Boolean = true) {
        cookieVault.addCustomSite(name, url, showInBubble)
        showToast(if (showInBubble) "Ditambahkan ke Situs & Bubble" else "Situs ditambahkan")
    }

    fun toggleSiteInBubble(siteId: String) {
        cookieVault.toggleShowInBubble(siteId)
    }

    fun removeCustomSite(siteId: String) {
        cookieVault.removeCustomSite(siteId)
        showToast("Situs dihapus")
    }

    fun onAuthPopupPageUpdated(popupUrl: String) {
        val matchingSite = cookieVault.findSiteForUrl(popupUrl) ?: _activeSite.value
        if (matchingSite != null) {
            cookieVault.captureCurrentWebViewCookies(matchingSite.id, popupUrl)
        }
    }

    fun onBrowserPageUpdated(url: String, title: String) {
        val activeId = _activeBrowserTabId.value
        val matchingSite = cookieVault.findSiteForUrl(url)
        val looksLikeVideoPage = url.contains("youtube.com/watch", true) ||
            url.contains("youtube.com/shorts", true) ||
            url.contains("youtu.be/", true) ||
            url.contains("tiktok.com/", true) ||
            url.contains("instagram.com/reel", true) ||
            url.contains("kick.com/", true) ||
            url.contains("facebook.com/watch", true) ||
            url.contains("facebook.com/reel", true)

        _browserUrl.value = url
        if (title.isNotBlank()) _browserTitle.value = title
        if (matchingSite != null) {
            _activeSite.value = matchingSite
            cookieVault.captureCurrentWebViewCookies(matchingSite.id, url)
        } else {
            _activeSite.value = null
        }

        val currentTabObj = _browserTabs.value.firstOrNull { it.id == activeId }
        val prevVideo = currentTabObj?.detectedVideoUrl
        val nextVideo = if (looksLikeVideoPage && prevVideo == null) url else prevVideo
        if (nextVideo != _detectedVideoUrl.value) {
            _detectedVideoUrl.value = nextVideo
        }

        _browserTabs.value = _browserTabs.value.map { tab ->
            if (tab.id == activeId) {
                tab.copy(
                    url = url,
                    title = title.ifBlank { tab.title },
                    activeSiteId = matchingSite?.id,
                    detectedVideoUrl = nextVideo
                )
            } else {
                tab
            }
        }
    }

    fun onWebViewVideoStreamDetected(streamUrl: String) {
        _detectedVideoUrl.value = streamUrl
        val activeId = _activeBrowserTabId.value
        _browserTabs.value = _browserTabs.value.map { tab ->
            if (tab.id == activeId) tab.copy(detectedVideoUrl = streamUrl) else tab
        }
    }

    fun sendBrowserCommand(cmd: String) {
        lastBrowserCommand = cmd
        _browserCommandSeq.value = _browserCommandSeq.value + 1
    }

    fun inspectUrlForDownload(
        rawUrl: String,
        detectedStream: String? = _detectedVideoUrl.value,
        fromShare: Boolean = false
    ) {
        _overlayMode.value = OverlayMode.HIDDEN
        _isShareDownloadMode.value = fromShare
        _isInspectingLink.value = true
        _inspectError.value = null
        _inspectedLinkInfo.value = null
        viewModelScope.launch {
            val result = extractorRepo.inspectLink(rawUrl, detectedStream)
            _isInspectingLink.value = false
            result.onSuccess { info ->
                _inspectedLinkInfo.value = info
            }.onFailure { err ->
                _inspectError.value = err.localizedMessage ?: "Gagal mengambil info link"
                _isShareDownloadMode.value = false
                showToast(_inspectError.value ?: "Gagal mengambil info link")
            }
        }
    }

    fun dismissDownloadSheet() {
        _isInspectingLink.value = false
        _inspectedLinkInfo.value = null
        _inspectError.value = null
        _isShareDownloadMode.value = false
    }

    fun startDownload(
        info: MediaLinkInfo,
        mediaType: DownloadMediaType,
        formatLabel: String,
        streamUrl: String,
        sizeText: String,
        fetchLyrics: Boolean
    ) {
        extractorRepo.enqueueDownload(
            info = info,
            mediaType = mediaType,
            formatLabel = formatLabel,
            streamUrl = streamUrl,
            sizeText = sizeText,
            fetchLyrics = fetchLyrics
        )
        dismissDownloadSheet()
        showToast("Mengunduh ${info.title.take(28)}...")
    }

    fun playTrack(track: MusicTrack, queue: List<MusicTrack> = libraryTracks.value) {
        val activeQueue = queue.ifEmpty { listOf(track) }
        activePlayJob?.cancel()

        if (musicRepo.hasValidDirectStream(track)) {
            audioPlayer.setQueueAndPlay(
                track = track,
                queue = activeQueue,
                awaitExternalResolve = false
            )
            if (track.syncedLyrics.isEmpty() && track.plainLyrics.isBlank()) {
                viewModelScope.launch {
                    val withLyrics = musicRepo.fetchAndAttachLyricsIfMissing(track)
                    if (withLyrics != null && audioPlayer.state.value.currentTrack?.id == withLyrics.id) {
                        audioPlayer.updateCurrentTrackMetadata(withLyrics)
                    }
                }
            }
            maybeAutoDownloadTrack(track)
            return
        }

        audioPlayer.setQueueAndPlay(
            track = track,
            queue = activeQueue,
            awaitExternalResolve = true
        )
        activePlayJob = viewModelScope.launch {
            var resolved = withTimeoutOrNull(12_000L) {
                musicRepo.resolvePlayableTrack(track)
            } ?: track

            if (audioPlayer.state.value.currentTrack?.id != track.id) return@launch

            if (!musicRepo.hasValidDirectStream(resolved)) {
                resolved = withTimeoutOrNull(8_500L) {
                    musicRepo.cacheStreamLocallyOrFallback(resolved, forceRefresh = false)
                } ?: resolved
            }

            if (audioPlayer.state.value.currentTrack?.id != track.id) return@launch

            val updatedQueue = activeQueue.map { if (it.id == resolved.id) resolved else it }
            if (musicRepo.hasValidDirectStream(resolved)) {
                audioPlayer.updateCurrentTrackMetadata(resolved)
                audioPlayer.setQueueAndPlay(resolved, updatedQueue, awaitExternalResolve = false)

                if (resolved.syncedLyrics.isEmpty() && resolved.plainLyrics.isBlank()) {
                    viewModelScope.launch {
                        val withLyrics = musicRepo.fetchAndAttachLyricsIfMissing(resolved)
                        if (withLyrics != null && audioPlayer.state.value.currentTrack?.id == withLyrics.id) {
                            audioPlayer.updateCurrentTrackMetadata(withLyrics)
                        }
                    }
                }
                maybeAutoDownloadTrack(resolved)
            } else {
                audioPlayer.markPlaybackError("Gagal memuat audio. Coba lagu atau sumber lain.")
                showToast("Audio lagu tidak tersedia saat ini")
            }
        }
    }

    private fun maybeAutoDownloadTrack(resolved: MusicTrack) {
        if (!preferences.value.autoDownloadOnline ||
            !resolved.localPath.isNullOrBlank() ||
            !resolved.streamUrl.startsWith("http", ignoreCase = true)
        ) return
        val alreadySaved = extractorRepo.downloads.value.any {
            it.title.equals(resolved.title, ignoreCase = true) && it.status == DownloadStatus.COMPLETED
        }
        if (!alreadySaved) {
            val info = MediaLinkInfo(
                sourceUrl = resolved.streamUrl,
                title = resolved.title,
                author = resolved.artist,
                durationText = "Full",
                thumbnailUrl = resolved.artworkUrl,
                videoFormats = emptyList(),
                audioFormats = emptyList(),
                hasIndonesianSubtitle = false,
                sourcePlatform = "Musik"
            )
            extractorRepo.enqueueDownload(
                info = info,
                mediaType = DownloadMediaType.AUDIO,
                formatLabel = "M4A · Full Audio",
                streamUrl = resolved.streamUrl,
                sizeText = "~4.2 MB",
                fetchLyrics = true
            )
        }
    }

    fun addTrackToLibrary(track: MusicTrack) {
        musicRepo.addOrUpdateTrack(track)
        showToast("\"${track.title}\" ditambahkan ke Library")
    }

    fun removeTracksFromLibrary(trackIds: Set<String>) {
        if (trackIds.isEmpty()) return
        val removed = musicRepo.removeTracksFromLibrary(trackIds)
        if (removed > 0) {
            val activeId = audioPlayer.state.value.currentTrack?.id
            if (activeId != null && activeId in trackIds) {
                stopMusicPlayback()
            }
            showToast(
                if (removed == 1) "1 lagu dihapus dari Library"
                else "$removed lagu dihapus dari Library"
            )
        }
    }

    fun toggleLikeTrack(track: MusicTrack) {
        val updated = musicRepo.toggleLikeOrAddTrack(track)
        if (audioPlayer.state.value.currentTrack?.id == track.id) {
            audioPlayer.updateCurrentTrackMetadata(updated)
        }
    }

    fun updateDsp(transform: (DspSettings) -> DspSettings) {
        audioPlayer.updateDsp(transform)
    }

    fun loadOnlineMusic() {
        viewModelScope.launch {
            _isOnlineLoading.value = true
            _onlineChartTracks.value = musicRepo.fetchDeezerChart()
            _isOnlineLoading.value = false
        }
    }

    fun searchOnlineMusic(query: String, lyricsOnly: Boolean = false) {
        val trimmed = query.trim()
        onlineSearchJob?.cancel()
        val seq = ++onlineSearchSeq
        if (trimmed.length < 2) {
            _onlineSearchResults.value = emptyList()
            _isOnlineLoading.value = false
            return
        }
        _isOnlineLoading.value = true
        onlineSearchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(360L)
            val results = musicRepo.searchOnlineMusic(trimmed, lyricsOnly)
            if (seq == onlineSearchSeq) {
                _onlineSearchResults.value = results
                _isOnlineLoading.value = false
            }
        }
    }

    fun searchLyricsForTrack(query: String) {
        viewModelScope.launch {
            _isSearchingLyrics.value = true
            _lrcSearchResults.value = musicRepo.searchLyricsCandidates(query)
            _isSearchingLyrics.value = false
        }
    }

    fun applyLyricsCandidate(track: MusicTrack, candidate: LrcSearchCandidate) {
        val parsed = OnlineMusicRepository.parseLrc(candidate.syncedLyricsRaw)
        val updated = musicRepo.updateTrackLyrics(
            track = track,
            syncedLyrics = parsed,
            plainLyrics = candidate.plainLyrics
        )
        syncTrackAcrossUiLists(updated)
        showToast(
            if (parsed.isNotEmpty()) "Lirik sinkron diterapkan"
            else "Lirik teks diterapkan"
        )
    }

    fun saveEditedLrcLyrics(track: MusicTrack, rawLrcOrPlain: String) {
        val parsed = OnlineMusicRepository.parseLrc(rawLrcOrPlain)
        val plain = if (parsed.isNotEmpty()) {
            parsed.joinToString("\n") { it.text }
        } else {
            rawLrcOrPlain.trim()
        }
        val updated = musicRepo.updateTrackLyrics(
            track = track,
            syncedLyrics = parsed,
            plainLyrics = plain
        )
        syncTrackAcrossUiLists(updated)
        showToast(
            if (parsed.isNotEmpty()) "Lirik LRC (${parsed.size} baris) disimpan"
            else "Lirik teks disimpan"
        )
    }

    private fun syncTrackAcrossUiLists(updated: MusicTrack) {
        if (audioPlayer.state.value.currentTrack?.id == updated.id) {
            audioPlayer.updateCurrentTrackMetadata(updated)
        }
        _onlineChartTracks.value = _onlineChartTracks.value.map { if (it.id == updated.id) updated else it }
        _onlineSearchResults.value = _onlineSearchResults.value.map { if (it.id == updated.id) updated else it }
    }

    fun loadWatchCatalog(
        plugin: WatchPlugin,
        category: String,
        query: String,
        allowWebViewFallback: Boolean = true
    ) {
        _selectedWatchPlugin.value = plugin
        watchLoadJob?.cancel()
        watchLoadJob = viewModelScope.launch {
            _isWatchLoading.value = true
            _watchItems.value = watchRepo.fetchCatalog(plugin, category, query, allowWebViewFallback)
            _isWatchLoading.value = false
        }
    }

    fun attachBrowserPageToChat(
        title: String,
        url: String,
        textSnippet: String,
        autoPrompt: String? = null
    ) {
        val ctx = BrowserPageContext(
            title = title.ifBlank { url },
            url = url,
            textSnippet = textSnippet
        )
        _activePageContext.value = ctx
        navigateTo(AppTab.CHAT_AI)
        if (!autoPrompt.isNullOrBlank()) {
            sendChatMessage(autoPrompt)
        }
    }

    fun clearActivePageContext() {
        _activePageContext.value = null
    }

    private fun handleIncomingVoiceCommand(event: VoiceDispatchEvent) {
        val result = event.executionResult
        if (event.handledDirectly && result != null) {
            val userMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                isUser = true,
                text = event.command
            )
            val recList = event.playedTrack?.let { t ->
                val inLib = libraryTracks.value.any { it.id == t.id }
                listOf(
                    AiRecommendedTrack(
                        id = "voice_${t.id}",
                        title = t.title,
                        artist = t.artist,
                        artworkUrl = t.artworkUrl,
                        durationMs = t.durationMs,
                        resolvedTrack = t,
                        isInLibrary = inLib,
                        isResolving = false
                    )
                )
            }.orEmpty()
            val botMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = result.message,
                recommendedTracks = recList
            )
            _chatMessages.value = _chatMessages.value + userMsg + botMsg
            saveChatHistoryAsync()
            showToast(result.message)
        } else if (result != null && result.message.isNotBlank()) {
            showToast(result.message)
            navigateTo(AppTab.CHAT_AI)
            if (preferences.value.aiEngineEnabled) {
                sendChatMessage(event.command)
            } else {
                showToast("AI Offline sedang nonaktif")
            }
        } else {
            navigateTo(AppTab.CHAT_AI)
            if (preferences.value.aiEngineEnabled) {
                sendChatMessage(event.command)
            } else {
                showToast("AI Offline sedang nonaktif")
            }
        }
    }

    fun sendChatMessage(prompt: String) {
        if (!preferences.value.aiEngineEnabled) {
            showToast("AI Offline sedang nonaktif. Aktifkan dulu untuk mengirim prompt.")
            return
        }
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank() || _isChatGenerating.value) return
        var attachedCtx = _activePageContext.value

        // Fast-path 1: execute clear device app automation commands immediately
        var heuristicPlan = if (attachedCtx == null) {
            VoiceCommandParser.parseHeuristicDeviceCommand(cleanPrompt)
        } else {
            null
        }
        if (heuristicPlan?.actionType == DeviceActionType.CAPTURE_SCREEN_CONTEXT) {
            val snap = SyrionAccessibilityService.getInstance()?.captureActiveScreenSnapshot()
            if (snap != null && snap.contentText.isNotBlank()) {
                attachedCtx = BrowserPageContext(
                    title = "Layar: ${snap.appLabel}",
                    url = "app://${snap.packageName}",
                    textSnippet = snap.contentText
                )
                heuristicPlan = null
            }
        }
        if (heuristicPlan != null) {
            val execResult = DeviceAppLauncher.executeDeviceCommand(
                context = getApplication(),
                plan = heuristicPlan,
                onCloseSyrionBrowserTabs = { closeAllBrowserTabs() },
                onAsyncFeedback = { msg -> showToast(msg) }
            )
            when (heuristicPlan.actionType) {
                DeviceActionType.OPEN_APP_CONTROL -> {
                    refreshAppControlAnalytics()
                    navigateTo(AppTab.APP_CONTROL)
                }
                DeviceActionType.LOCK_APP, DeviceActionType.UNLOCK_APP -> {
                    refreshAppControlAnalytics()
                }
                else -> Unit
            }
            if (heuristicPlan.awaitDictationPrompt && execResult.launched) {
                graph.voiceAssistant.enterDictationAwaitMode()
            }
            if (execResult.launched || execResult.message.isNotBlank()) {
                val userMsg = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    isUser = true,
                    text = cleanPrompt
                )
                val botMsg = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    isUser = false,
                    text = execResult.message
                )
                _chatMessages.value = _chatMessages.value + userMsg + botMsg
                saveChatHistoryAsync()
                showToast(execResult.message)
                return
            }
        }

        // Fast-path 2: execute direct music play commands (search Library first, then online, then auto-play)
        val musicPlan = if (attachedCtx == null) {
            VoiceCommandParser.parseHeuristicMusicCommand(cleanPrompt)
        } else {
            null
        }
        if (musicPlan != null) {
            executeDirectChatMusicPlay(cleanPrompt, musicPlan.query, musicPlan.preferLibraryOnly)
            return
        }

        // Fast-path 3: execute song search requests across Library & Online catalog
        val searchPlan = if (attachedCtx == null) {
            VoiceCommandParser.parseHeuristicMusicSearchCommand(cleanPrompt)
        } else {
            null
        }
        if (searchPlan != null) {
            executeDirectChatMusicSearch(cleanPrompt, searchPlan.query, searchPlan.preferLibraryOnly)
            return
        }

        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = cleanPrompt,
            contextTitle = attachedCtx?.title,
            contextUrl = attachedCtx?.url
        )
        val botId = UUID.randomUUID().toString()
        val pendingBot = ChatMessage(id = botId, isUser = false, text = "", isStreaming = true)
        val historySnapshot = _chatMessages.value
        _chatMessages.value = historySnapshot + userMsg + pendingBot
        _isChatGenerating.value = true
        _chatError.value = null

        val installedAppNames = DeviceAppLauncher.listInstalledApps(getApplication()).map { it.label }
        val contextualPrompt = chatRepo.buildContextualPrompt(
            userPrompt = cleanPrompt,
            libraryTracks = libraryTracks.value,
            playlists = playlists.value,
            currentTrack = playbackState.value.currentTrack,
            pageContext = attachedCtx,
            installedAppNames = installedAppNames,
            isAccessibilityReady = isAccessibilityEnabled.value
        )
        // Consume one-shot page context after sending so follow-up messages don't bloat unexpectedly
        _activePageContext.value = null

        activeChatJob?.cancel()
        activeChatJob = viewModelScope.launch {
            try {
                val rawReply = chatRepo.streamReply(
                    selectedModelId = preferences.value.selectedAiModelId,
                    history = historySnapshot,
                    contextualPrompt = contextualPrompt
                ) { partial ->
                    val displayPartial = chatRepo.stripSongTagsForDisplay(partial, isStreaming = true)
                    val partialCandidates = chatRepo.extractSongCandidates(partial)
                    val partialRecs = if (partialCandidates.isNotEmpty()) {
                        chatRepo.toPendingRecommendations(partialCandidates, libraryTracks.value)
                    } else {
                        emptyList()
                    }
                    _chatMessages.value = _chatMessages.value.map {
                        if (it.id == botId) {
                            it.copy(
                                text = displayPartial,
                                isStreaming = true,
                                recommendedTracks = partialRecs
                            )
                        } else {
                            it
                        }
                    }
                }

                val candidates = chatRepo.extractSongCandidates(rawReply)
                val deviceActions = VoiceCommandParser.extractDeviceActionsFromAi(rawReply)
                val actionNotes = mutableListOf<String>()
                deviceActions.forEach { action ->
                    val res = DeviceAppLauncher.executeDeviceCommand(
                        context = getApplication(),
                        plan = action,
                        onCloseSyrionBrowserTabs = { closeAllBrowserTabs() },
                        onAsyncFeedback = { msg -> showToast(msg) }
                    )
                    when (action.actionType) {
                        DeviceActionType.OPEN_APP_CONTROL -> {
                            refreshAppControlAnalytics()
                            navigateTo(AppTab.APP_CONTROL)
                        }
                        DeviceActionType.LOCK_APP, DeviceActionType.UNLOCK_APP -> {
                            refreshAppControlAnalytics()
                        }
                        else -> Unit
                    }
                    if (res.needsAccessibilitySetup) {
                        actionNotes.add(res.message)
                    }
                }

                val cleanFinal = chatRepo.stripSongTagsForDisplay(rawReply, isStreaming = false)
                    .ifBlank {
                        when {
                            candidates.isNotEmpty() -> "Ini rekomendasi lagu pilihan untukmu:"
                            actionNotes.isNotEmpty() -> actionNotes.first()
                            deviceActions.isNotEmpty() -> "Membuka aplikasi yang diminta..."
                            else -> "Maaf, tidak ada respons dari model."
                        }
                    }
                val initialRecs = chatRepo.toPendingRecommendations(candidates, libraryTracks.value)

                _chatMessages.value = _chatMessages.value.map {
                    if (it.id == botId) {
                        it.copy(
                            text = cleanFinal,
                            isStreaming = false,
                            recommendedTracks = initialRecs
                        )
                    } else {
                        it
                    }
                }
                saveChatHistoryAsync()

                if (initialRecs.any { it.isResolving }) {
                    resolveAiRecommendations(botId, initialRecs)
                }
            } catch (e: com.example.ai.OfflineModelNotDownloadedException) {
                val guide = "Model offline ${e.spec.label} belum diunduh. " +
                    "Ketuk tombol Unduh di atas (cukup sekali download, setelah itu 100% offline tanpa internet)."
                _chatMessages.value = _chatMessages.value.map {
                    if (it.id == botId) it.copy(text = guide, isStreaming = false) else it
                }
                _chatError.value = null
            } catch (e: CancellationException) {
                _chatMessages.value = _chatMessages.value.map {
                    if (it.id == botId) {
                        it.copy(
                            text = it.text.ifBlank { "Generasi dihentikan." },
                            isStreaming = false
                        )
                    } else {
                        it
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Offline chat failed", e)
                _chatError.value = e.localizedMessage ?: "Gagal menjalankan model AI offline"
                _chatMessages.value = _chatMessages.value.filterNot { it.id == botId }
            } finally {
                _isChatGenerating.value = false
            }
        }
    }

    private fun executeDirectChatMusicPlay(
        rawPrompt: String,
        query: String,
        preferLibraryOnly: Boolean
    ) {
        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = rawPrompt
        )
        val botId = UUID.randomUUID().toString()
        val pendingBot = ChatMessage(
            id = botId,
            isUser = false,
            text = "Mencari \"$query\" di Library Syrion...",
            isStreaming = true
        )
        _chatMessages.value = _chatMessages.value + userMsg + pendingBot
        _isChatGenerating.value = true
        _chatError.value = null

        viewModelScope.launch {
            try {
                val libMatch = graph.findBestTrackInLibrary(query)
                if (libMatch != null) {
                    val rec = AiRecommendedTrack(
                        id = "lib_${libMatch.id}",
                        title = libMatch.title,
                        artist = libMatch.artist,
                        artworkUrl = libMatch.artworkUrl,
                        durationMs = libMatch.durationMs,
                        resolvedTrack = libMatch,
                        isInLibrary = true,
                        isResolving = false
                    )
                    val msgText = "Memutar \"${libMatch.title}\" - ${libMatch.artist} dari Library Syrion."
                    _chatMessages.value = _chatMessages.value.map {
                        if (it.id == botId) it.copy(text = msgText, isStreaming = false, recommendedTracks = listOf(rec)) else it
                    }
                    saveChatHistoryAsync()
                    playTrack(libMatch, libraryTracks.value)
                    showToast(msgText)
                    return@launch
                }

                if (preferLibraryOnly) {
                    val msgText = "Lagu \"$query\" belum ditemukan di Music Library kamu."
                    _chatMessages.value = _chatMessages.value.map {
                        if (it.id == botId) it.copy(text = msgText, isStreaming = false) else it
                    }
                    saveChatHistoryAsync()
                    return@launch
                }

                val onlineHits = withContext(Dispatchers.IO) {
                    runCatching { musicRepo.searchOnlineMusic(query) }.getOrDefault(emptyList())
                }
                val best = onlineHits.firstOrNull()
                if (best != null) {
                    val inLib = libraryTracks.value.any { it.id == best.id }
                    val rec = AiRecommendedTrack(
                        id = "online_${best.id}",
                        title = best.title,
                        artist = best.artist,
                        artworkUrl = best.artworkUrl,
                        durationMs = best.durationMs,
                        resolvedTrack = best,
                        isInLibrary = inLib,
                        isResolving = false
                    )
                    val msgText = "Lagu tidak ada di Library, langsung memutar \"${best.title}\" - ${best.artist}."
                    _chatMessages.value = _chatMessages.value.map {
                        if (it.id == botId) it.copy(text = msgText, isStreaming = false, recommendedTracks = listOf(rec)) else it
                    }
                    saveChatHistoryAsync()
                    playTrack(best, onlineHits)
                    showToast("Memutar \"${best.title}\"")
                } else {
                    val msgText = "Lagu \"$query\" belum ditemukan di Library maupun katalog online."
                    _chatMessages.value = _chatMessages.value.map {
                        if (it.id == botId) it.copy(text = msgText, isStreaming = false) else it
                    }
                    saveChatHistoryAsync()
                }
            } finally {
                _isChatGenerating.value = false
            }
        }
    }

    private fun executeDirectChatMusicSearch(
        rawPrompt: String,
        query: String,
        preferLibraryOnly: Boolean
    ) {
        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            isUser = true,
            text = rawPrompt
        )
        val botId = UUID.randomUUID().toString()
        val pendingBot = ChatMessage(
            id = botId,
            isUser = false,
            text = "Mencari lagu \"$query\" di Library dan online...",
            isStreaming = true
        )
        _chatMessages.value = _chatMessages.value + userMsg + pendingBot
        _isChatGenerating.value = true
        _chatError.value = null

        viewModelScope.launch {
            try {
                val tokens = query.lowercase().split(Regex("""\s+""")).filter { it.length >= 2 }
                val libMatches = libraryTracks.value.filter { track ->
                    val hay = "${track.title} ${track.artist} ${track.album} ${track.genre}".lowercase()
                    hay.contains(query.lowercase()) || (tokens.isNotEmpty() && tokens.all { hay.contains(it) })
                }.take(4)

                val onlineMatches = if (preferLibraryOnly) {
                    emptyList()
                } else {
                    withContext(Dispatchers.IO) {
                        runCatching { musicRepo.searchOnlineMusic(query) }.getOrDefault(emptyList())
                    }.filter { online ->
                        libMatches.none { lib ->
                            lib.id == online.id || (lib.title.equals(online.title, true) && lib.artist.equals(online.artist, true))
                        }
                    }.take(5)
                }

                val recs = buildList {
                    libMatches.forEachIndexed { idx, t ->
                        add(
                            AiRecommendedTrack(
                                id = "search_lib_${t.id}_$idx",
                                title = t.title,
                                artist = t.artist,
                                artworkUrl = t.artworkUrl,
                                durationMs = t.durationMs,
                                resolvedTrack = t,
                                isInLibrary = true,
                                isResolving = false
                            )
                        )
                    }
                    onlineMatches.forEachIndexed { idx, t ->
                        add(
                            AiRecommendedTrack(
                                id = "search_onl_${t.id}_$idx",
                                title = t.title,
                                artist = t.artist,
                                artworkUrl = t.artworkUrl,
                                durationMs = t.durationMs,
                                resolvedTrack = t,
                                isInLibrary = false,
                                isResolving = false
                            )
                        )
                    }
                }

                val replyText = when {
                    recs.isEmpty() -> "Belum ditemukan lagu untuk \"$query\" di Library maupun online."
                    libMatches.isNotEmpty() && onlineMatches.isNotEmpty() ->
                        "Ditemukan ${libMatches.size} lagu di Library dan ${onlineMatches.size} hasil online untuk \"$query\":"
                    libMatches.isNotEmpty() ->
                        "Ditemukan ${libMatches.size} lagu di Music Library untuk \"$query\":"
                    else ->
                        "Ditemukan ${onlineMatches.size} lagu online untuk \"$query\":"
                }

                _chatMessages.value = _chatMessages.value.map {
                    if (it.id == botId) {
                        it.copy(text = replyText, isStreaming = false, recommendedTracks = recs)
                    } else {
                        it
                    }
                }
                saveChatHistoryAsync()
            } finally {
                _isChatGenerating.value = false
            }
        }
    }

    private fun resolveAiRecommendations(messageId: String, initialRecs: List<AiRecommendedTrack>) {
        viewModelScope.launch {
            val resolvedList = withContext(Dispatchers.IO) {
                initialRecs.map { rec ->
                    async {
                        if (!rec.isResolving && rec.resolvedTrack != null) return@async rec
                        val libMatch = libraryTracks.value.firstOrNull {
                            it.title.equals(rec.title, ignoreCase = true) &&
                                (it.artist.contains(rec.artist, true) || rec.artist.contains(it.artist, true))
                        }
                        if (libMatch != null) {
                            return@async rec.copy(
                                title = libMatch.title,
                                artist = libMatch.artist,
                                artworkUrl = libMatch.artworkUrl,
                                durationMs = libMatch.durationMs,
                                resolvedTrack = libMatch,
                                isInLibrary = true,
                                isResolving = false
                            )
                        }
                        val query = "${rec.title} ${rec.artist}".trim()
                        val searchHits = runCatching { musicRepo.searchOnlineMusic(query) }.getOrDefault(emptyList())
                        val best = searchHits.firstOrNull()
                        if (best != null) {
                            val inLib = libraryTracks.value.any { it.id == best.id || (it.title.equals(best.title, true) && it.artist.equals(best.artist, true)) }
                            rec.copy(
                                title = best.title,
                                artist = best.artist,
                                artworkUrl = best.artworkUrl,
                                durationMs = best.durationMs,
                                resolvedTrack = best,
                                isInLibrary = inLib,
                                isResolving = false
                            )
                        } else {
                            rec.copy(isResolving = false)
                        }
                    }
                }.awaitAll()
            }
            _chatMessages.value = _chatMessages.value.map { msg ->
                if (msg.id == messageId) msg.copy(recommendedTracks = resolvedList) else msg
            }
            saveChatHistoryAsync()
        }
    }

    fun playAiRecommendedTrack(rec: AiRecommendedTrack, messageRecs: List<AiRecommendedTrack>) {
        val queue = messageRecs.mapNotNull { it.resolvedTrack }
        val target = rec.resolvedTrack
        if (target != null) {
            playTrack(target, if (queue.isNotEmpty()) queue else listOf(target))
            return
        }
        viewModelScope.launch {
            showToast("Mencari \"${rec.title}\"...")
            val hits = withContext(Dispatchers.IO) {
                runCatching { musicRepo.searchOnlineMusic("${rec.title} ${rec.artist}") }.getOrDefault(emptyList())
            }
            val found = hits.firstOrNull()
            if (found != null) {
                playTrack(found, listOf(found))
            } else {
                showToast("Lagu \"${rec.title}\" belum ditemukan")
            }
        }
    }

    fun playAllAiRecommendedTracks(recs: List<AiRecommendedTrack>) {
        val queue = recs.mapNotNull { it.resolvedTrack }
        if (queue.isNotEmpty()) {
            playTrack(queue.first(), queue)
            showToast("Memutar ${queue.size} lagu pilihan AI")
        } else {
            showToast("Lagu masih dipersiapkan...")
        }
    }

    fun addAiTrackToLibrary(rec: AiRecommendedTrack) {
        val existing = rec.resolvedTrack
        if (existing != null) {
            addTrackToLibrary(existing)
            return
        }
        viewModelScope.launch {
            val hits = withContext(Dispatchers.IO) {
                runCatching { musicRepo.searchOnlineMusic("${rec.title} ${rec.artist}") }.getOrDefault(emptyList())
            }
            val found = hits.firstOrNull()
            if (found != null) {
                addTrackToLibrary(found)
            } else {
                showToast("Gagal menambahkan \"${rec.title}\"")
            }
        }
    }

    private fun syncRecommendationLibraryBadges(library: List<MusicTrack>) {
        var changed = false
        val updated = _chatMessages.value.map { msg ->
            if (msg.recommendedTracks.isEmpty()) {
                msg
            } else {
                val newRecs = msg.recommendedTracks.map { rec ->
                    val matched = library.firstOrNull { lib ->
                        (rec.resolvedTrack != null && lib.id == rec.resolvedTrack.id) ||
                            (lib.title.equals(rec.title, ignoreCase = true) &&
                                (lib.artist.contains(rec.artist, true) || rec.artist.contains(lib.artist, true)))
                    }
                    val nowInLib = matched != null
                    if (nowInLib != rec.isInLibrary || (matched != null && rec.resolvedTrack == null)) {
                        changed = true
                        rec.copy(
                            isInLibrary = nowInLib,
                            resolvedTrack = matched ?: rec.resolvedTrack,
                            artworkUrl = matched?.artworkUrl?.ifBlank { rec.artworkUrl } ?: rec.artworkUrl,
                            isResolving = if (matched != null) false else rec.isResolving
                        )
                    } else {
                        rec
                    }
                }
                msg.copy(recommendedTracks = newRecs)
            }
        }
        if (changed) {
            _chatMessages.value = updated
        }
    }

    private fun loadChatHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!chatHistoryFile.exists()) return@launch
            try {
                val arr = JSONArray(chatHistoryFile.readText())
                val restored = mutableListOf<ChatMessage>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val recsArr = o.optJSONArray("recommendedTracks") ?: JSONArray()
                    val recs = mutableListOf<AiRecommendedTrack>()
                    for (j in 0 until recsArr.length()) {
                        val r = recsArr.getJSONObject(j)
                        val trackObj = r.optJSONObject("resolvedTrack")
                        val track = trackObj?.let { t ->
                            MusicTrack(
                                id = t.getString("id"),
                                title = t.getString("title"),
                                artist = t.getString("artist"),
                                album = t.optString("album", ""),
                                durationMs = t.optLong("durationMs", 210_000L),
                                artworkUrl = t.optString("artworkUrl", ""),
                                streamUrl = t.optString("streamUrl", ""),
                                localPath = t.optString("localPath").takeIf { it.isNotBlank() },
                                isLiked = t.optBoolean("isLiked", false),
                                genre = t.optString("genre", "Pop")
                            )
                        }
                        val title = r.getString("title")
                        val artist = r.getString("artist")
                        val inLib = libraryTracks.value.any {
                            (track != null && it.id == track.id) ||
                                (it.title.equals(title, true) && it.artist.contains(artist, true))
                        }
                        recs.add(
                            AiRecommendedTrack(
                                id = r.getString("id"),
                                title = title,
                                artist = artist,
                                artworkUrl = r.optString("artworkUrl", ""),
                                durationMs = r.optLong("durationMs", 0L),
                                resolvedTrack = track,
                                isInLibrary = inLib,
                                isResolving = false
                            )
                        )
                    }
                    val attArr = o.optJSONArray("attachments") ?: JSONArray()
                    val restoredAtts = mutableListOf<ChatAttachment>()
                    for (k in 0 until attArr.length()) {
                        val a = attArr.optJSONObject(k) ?: continue
                        val typeStr = a.optString("type", "IMAGE")
                        val attType = runCatching { ChatAttachmentType.valueOf(typeStr) }.getOrDefault(ChatAttachmentType.IMAGE)
                        restoredAtts.add(
                            ChatAttachment(
                                id = a.optString("id", "att_$k"),
                                displayName = a.optString("displayName", "Lampiran"),
                                mimeType = a.optString(
                                    "mimeType",
                                    when (attType) {
                                        ChatAttachmentType.PDF -> "application/pdf"
                                        ChatAttachmentType.DOCUMENT -> "text/plain"
                                        ChatAttachmentType.IMAGE -> "image/jpeg"
                                    }
                                ),
                                localPath = a.optString("localPath", ""),
                                sizeBytes = a.optLong("sizeBytes", 0L),
                                type = attType
                            )
                        )
                    }
                    restored.add(
                        ChatMessage(
                            id = o.getString("id"),
                            isUser = o.getBoolean("isUser"),
                            text = o.getString("text"),
                            isStreaming = false,
                            timestampMillis = o.optLong("timestampMillis", System.currentTimeMillis()),
                            recommendedTracks = recs,
                            contextTitle = o.optString("contextTitle").takeIf { it.isNotBlank() },
                            contextUrl = o.optString("contextUrl").takeIf { it.isNotBlank() },
                            attachments = restoredAtts
                        )
                    )
                }
                if (restored.isNotEmpty()) {
                    _chatMessages.value = restored
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun saveChatHistoryAsync() {
        val snapshot = _chatMessages.value.filterNot { it.isStreaming }.takeLast(40)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val arr = JSONArray()
                snapshot.forEach { m ->
                    val recsArr = JSONArray()
                    m.recommendedTracks.forEach { r ->
                        recsArr.put(JSONObject().apply {
                            put("id", r.id)
                            put("title", r.title)
                            put("artist", r.artist)
                            put("artworkUrl", r.artworkUrl)
                            put("durationMs", r.durationMs)
                            r.resolvedTrack?.let { t ->
                                put("resolvedTrack", JSONObject().apply {
                                    put("id", t.id)
                                    put("title", t.title)
                                    put("artist", t.artist)
                                    put("album", t.album)
                                    put("durationMs", t.durationMs)
                                    put("artworkUrl", t.artworkUrl)
                                    put("streamUrl", t.streamUrl)
                                    put("localPath", t.localPath ?: "")
                                    put("isLiked", t.isLiked)
                                    put("genre", t.genre)
                                })
                            }
                        })
                    }
                    val attArr = JSONArray()
                    m.attachments.forEach { a ->
                        attArr.put(JSONObject().apply {
                            put("id", a.id)
                            put("displayName", a.displayName)
                            put("mimeType", a.mimeType)
                            put("localPath", a.localPath)
                            put("sizeBytes", a.sizeBytes)
                            put("type", a.type.name)
                        })
                    }
                    arr.put(JSONObject().apply {
                        put("id", m.id)
                        put("isUser", m.isUser)
                        put("text", m.text)
                        put("timestampMillis", m.timestampMillis)
                        put("recommendedTracks", recsArr)
                        put("contextTitle", m.contextTitle ?: "")
                        put("contextUrl", m.contextUrl ?: "")
                        put("attachments", attArr)
                    })
                }
                chatHistoryFile.writeText(arr.toString())
            } catch (_: Exception) {
            }
        }
    }

    fun clearChatHistory() {
        _chatMessages.value = listOf(
            ChatMessage(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = "Obrolan baru dimulai. Halo! Saya asisten AI dari Syrion, silakan tulis pertanyaan atau cari lagu yang kamu mau."
            )
        )
        _chatError.value = null
        saveChatHistoryAsync()
    }

    private fun extensionForMime(mime: String): String = when (mime.lowercase()) {
        "application/pdf" -> "pdf"
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
        "application/msword" -> "doc"
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
        "application/vnd.ms-powerpoint" -> "ppt"
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
        "application/vnd.ms-excel" -> "xls"
        "application/vnd.oasis.opendocument.text" -> "odt"
        "application/vnd.oasis.opendocument.presentation" -> "odp"
        "application/rtf", "text/rtf" -> "rtf"
        "text/csv" -> "csv"
        "text/markdown" -> "md"
        else -> "txt"
    }

    private fun mimeForDocumentExtension(ext: String): String = when (ext.lowercase()) {
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "doc" -> "application/msword"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "ppt" -> "application/vnd.ms-powerpoint"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "xls" -> "application/vnd.ms-excel"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "odp" -> "application/vnd.oasis.opendocument.presentation"
        "rtf" -> "application/rtf"
        "csv" -> "text/csv"
        "md" -> "text/markdown"
        else -> "text/plain"
    }

    fun setOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setOverlayEnabled(enabled) }
        if (!enabled) {
            _overlayMode.value = OverlayMode.HIDDEN
            BunnyAssistantOverlayService.stop(getApplication())
        }
    }

    fun setSystemOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setSystemOverlayEnabled(enabled)
            if (enabled) {
                prefsRepo.setOverlayEnabled(true)
                if (Settings.canDrawOverlays(getApplication())) {
                    BunnyAssistantOverlayService.start(getApplication())
                    showToast("Overlay Asisten aktif di seluruh layar")
                }
            } else {
                BunnyAssistantOverlayService.stop(getApplication())
            }
        }
    }

    fun setLyricBubbleEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setLyricBubbleEnabled(enabled) }
    }

    fun setLyricScale(scale: Float) {
        viewModelScope.launch { prefsRepo.setLyricScale(scale) }
    }

    fun setBubbleScale(scale: Float) {
        viewModelScope.launch { prefsRepo.setBubbleScale(scale) }
    }

    fun stopMusicPlayback() {
        activePlayJob?.cancel()
        audioPlayer.stopPlayback()
        _overlayMode.value = OverlayMode.HIDDEN
        if (_tabStack.value.lastOrNull() == AppTab.NOW_PLAYING && _tabStack.value.size > 1) {
            _tabStack.value = _tabStack.value.dropLast(1)
        }
        showToast("Musik dimatikan")
    }

    fun onBubbleDoubleTap() {
        if (audioPlayer.state.value.currentTrack != null) {
            toggleLyricBubbleByDoubleTap()
        } else {
            navigateTo(AppTab.HOME)
        }
    }

    fun onBubbleTripleTap() {
        if (audioPlayer.state.value.currentTrack != null) {
            _cookiePopoverSite.value = null
            val tab = currentTab.value
            _overlayMode.value = when (_overlayMode.value) {
                OverlayMode.HIDDEN -> {
                    if (tab == AppTab.BROWSER) OverlayMode.BROWSER_TOOLS else OverlayMode.MENU_RAIL
                }
                OverlayMode.MENU_RAIL, OverlayMode.BROWSER_TOOLS -> OverlayMode.HIDDEN
            }
        } else {
            navigateTo(AppTab.ONLINE_MUSIK)
        }
    }

    fun onBubbleLongPress() {
        _overlayMode.value = OverlayMode.HIDDEN
        if (graph.voiceAssistant.hasRecordPermission()) {
            graph.voiceAssistant.triggerOneShotCommand()
        } else {
            showToast("Berikan izin mikrofon di Opsi untuk bicara ke Syrion")
            navigateTo(AppTab.SETTINGS)
        }
    }

    fun toggleLyricBubbleByDoubleTap() {
        val next = !preferences.value.lyricBubbleEnabled
        viewModelScope.launch { prefsRepo.setLyricBubbleEnabled(next) }
        if (audioPlayer.state.value.currentTrack != null) {
            showToast(if (next) "Lirik bubble ditampilkan" else "Lirik bubble disembunyikan")
        } else {
            showToast("Putar lagu dulu untuk memunculkan lirik")
        }
    }

    fun importLocalAudioUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            showToast("Mengimpor ${uris.size} file audio...")
            val added = musicRepo.importLocalAudioUris(uris)
            showToast("$added lagu lokal berhasil ditambahkan")
        }
    }

    fun toggleTrackInPlaylist(playlistId: String, trackId: String) {
        musicRepo.toggleTrackInPlaylist(playlistId, trackId)
        showToast("Playlist diperbarui")
    }

    fun retryDownload(item: DownloadItem) {
        extractorRepo.retryDownload(item)
        showToast("Mengulang unduhan...")
    }

    fun exportDownloadToGalleryOrMusic(item: DownloadItem) {
        viewModelScope.launch {
            val ok = extractorRepo.exportDownloadToMediaStore(item)
            if (ok) {
                val folder = if (item.mediaType == DownloadMediaType.AUDIO) "Musik/Syrion" else "Movies/Syrion"
                showToast("Disimpan ke $folder")
            } else {
                showToast("File lokal belum tersedia")
            }
        }
    }

    fun setAiEngineEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAiEngineEnabled(enabled) }
        if (!enabled) {
            chatRepo.cancelActiveGeneration()
            activeChatJob?.cancel()
            activeChatJob = null
            _isChatGenerating.value = false
            chatRepo.unloadModel()
        }
    }

    fun setSelectedAiModel(modelId: String) {
        val normalized = com.example.ai.normalizeAiModelId(modelId)
        viewModelScope.launch { prefsRepo.setSelectedAiModel(normalized) }
        _chatError.value = null
    }

    fun openAiModelPicker(show: Boolean) {
        if (show) modelManager.refreshStates()
        _showAiModelPicker.value = show
    }

    fun downloadOfflineAiModel(modelId: String) {
        val spec = com.example.ai.findAiModelSpec(modelId)
        viewModelScope.launch { prefsRepo.setSelectedAiModel(spec.modelId) }
        modelManager.startDownload(spec.modelId) { res ->
            res.onSuccess {
                showToast("${spec.label} siap digunakan offline!")
            }.onFailure { err ->
                showToast(err.localizedMessage ?: "Gagal mengunduh ${spec.label}")
            }
        }
        showToast("Mengunduh ${spec.label} (${com.example.ai.OfflineModelManager.formatBytesHuman(spec.sizeBytes)})...")
    }

    fun cancelOfflineAiModelDownload(modelId: String) {
        modelManager.cancelDownload(modelId)
        showToast("Unduhan model dibatalkan")
    }

    fun deleteOfflineAiModel(modelId: String) {
        chatRepo.unloadModel()
        modelManager.deleteModel(modelId)
        showToast("File model offline dihapus")
    }

    fun cancelChatGeneration() {
        chatRepo.cancelActiveGeneration()
        activeChatJob?.cancel()
        _isChatGenerating.value = false
    }

    fun toggleAutoDownloadOnline() {
        viewModelScope.launch { prefsRepo.setAutoDownloadOnline(!preferences.value.autoDownloadOnline) }
    }

    fun toggleDesktopUa() {
        viewModelScope.launch {
            prefsRepo.setDesktopUserAgent(!preferences.value.desktopUserAgent)
            sendBrowserCommand("RELOAD")
        }
    }

    fun toggleAdBlock() {
        viewModelScope.launch {
            prefsRepo.setAdBlockEnabled(!preferences.value.adBlockEnabled)
            sendBrowserCommand("RELOAD")
        }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setWakeWordEnabled(enabled)
            graph.voiceAssistant.setWakeWordEnabled(enabled)
            if (enabled) {
                if (graph.voiceAssistant.hasRecordPermission()) {
                    BunnyAssistantOverlayService.start(getApplication())
                    showToast("Asisten suara Syrion aktif (${preferences.value.voiceWakeMode.title})")
                } else {
                    showToast("Berikan izin mikrofon agar \"Hello Syrion\" dapat mendengar")
                }
            } else if (!preferences.value.systemOverlayEnabled) {
                BunnyAssistantOverlayService.stop(getApplication())
            }
        }
    }

    fun setVoiceWakeMode(mode: VoiceWakeMode) {
        viewModelScope.launch {
            prefsRepo.setVoiceWakeMode(mode)
            graph.voiceAssistant.setVoiceWakeMode(mode)
            showToast("Mode panggilan: ${mode.title}")
        }
    }

    fun triggerQuickVoiceCommand() {
        if (graph.voiceAssistant.hasRecordPermission()) {
            graph.voiceAssistant.triggerOneShotCommand()
        } else {
            showToast("Berikan izin mikrofon untuk berbicara dengan Syrion")
        }
    }

    fun pauseWakeWordForStt(paused: Boolean) {
        if (paused) {
            graph.voiceAssistant.pauseForExternalMic()
        } else {
            graph.voiceAssistant.resumeAfterExternalMic()
        }
    }

    fun openVoiceEnrollmentDialog(show: Boolean) {
        if (show) {
            speakerVerifier.refreshState()
        }
        _showVoiceEnrollmentDialog.value = show
    }

    fun downloadSpeakerVerificationModel() {
        speakerVerifier.startModelDownload { res ->
            res.onSuccess {
                showToast("Model Kunci Suara CAM++ siap digunakan!")
            }.onFailure { err ->
                showToast(err.localizedMessage ?: "Gagal mengunduh model Kunci Suara")
            }
        }
    }

    fun cancelSpeakerModelDownload() {
        speakerVerifier.cancelModelDownload()
        showToast("Unduhan model Kunci Suara dibatalkan")
    }

    fun setVoiceLockEnabled(enabled: Boolean) {
        if (enabled && !speakerVerifier.isVerificationOperational()) {
            openVoiceEnrollmentDialog(true)
            showToast("Daftarkan suara pemilik terlebih dahulu untuk mengaktifkan Kunci Suara")
            return
        }
        viewModelScope.launch {
            prefsRepo.setVoiceLockEnabled(enabled)
            if (enabled) {
                prefsRepo.setVoiceLockStrictness(VoiceLockStrictness.BALANCED)
                prefsRepo.setVoiceLockApplyToChatMic(true)
            }
            graph.voiceAssistant.setVoiceLockConfig(enabled, VoiceLockStrictness.BALANCED)
            showToast(
                if (enabled) "Kunci Suara Pemilik aktif (Seimbang 65%)"
                else "Kunci Suara Pemilik dinonaktifkan"
            )
        }
    }

    fun setVoiceLockStrictness(strictness: VoiceLockStrictness) {
        viewModelScope.launch {
            prefsRepo.setVoiceLockStrictness(strictness)
            graph.voiceAssistant.setVoiceLockConfig(preferences.value.voiceLockEnabled, strictness)
            showToast("Sensitivitas Kunci Suara: ${strictness.title}")
        }
    }

    fun setVoiceLockApplyToChatMic(apply: Boolean) {
        viewModelScope.launch {
            prefsRepo.setVoiceLockApplyToChatMic(apply)
        }
    }

    fun deleteOwnerVoiceProfile() {
        speakerVerifier.deleteEnrolledProfile()
        viewModelScope.launch {
            prefsRepo.setVoiceLockEnabled(false)
            graph.voiceAssistant.setVoiceLockConfig(false, VoiceLockStrictness.BALANCED)
        }
        showToast("Profil suara pemilik dihapus")
    }

    fun isChatVoiceLockEnforced(): Boolean {
        val p = preferences.value
        return p.voiceLockEnabled && speakerVerifier.isVerificationOperational()
    }

    fun startLockedChatVoiceCapture(
        onStatus: (String) -> Unit,
        onTranscript: (String) -> Unit,
        onRejected: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        graph.voiceAssistant.triggerLockedChatVoiceCapture(
            onStatus = onStatus,
            onTranscript = onTranscript,
            onRejected = onRejected,
            onError = onError
        )
    }

    fun cancelLockedChatVoiceCapture() {
        graph.voiceAssistant.cancelLockedChatVoiceCapture()
        graph.voiceAssistant.resumeAfterExternalMic()
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { getApplication<Application>().startActivity(intent) }
    }

    fun openDocumentStudio(subTab: Int = 0) {
        _docStudioSubTab.value = subTab
        navigateTo(AppTab.DOKUMEN)
    }

    fun setDocumentStudioSubTab(subTab: Int) {
        _docStudioSubTab.value = subTab
    }

    fun importMediaToDocumentDraft(uris: List<Uri>) {
        viewModelScope.launch {
            val imported = docRepo.importMediaUris(
                uris = uris,
                replaceDraft = false
            )
            if (imported.isNotEmpty()) {
                showToast("${imported.size} lampiran ditambahkan ke draft")
            } else {
                showToast("Gagal membaca media dari galeri")
            }
        }
    }

    fun rotateDocumentPage(pageId: String, deltaDeg: Int) {
        docRepo.rotateDraftPage(pageId, deltaDeg)
    }

    fun moveDocumentPage(pageId: String, dir: Int) {
        docRepo.moveDraftPage(pageId, dir)
    }

    fun reorderDocumentPage(fromIndex: Int, toIndex: Int) {
        docRepo.reorderDraftPage(fromIndex, toIndex)
    }

    fun removeDocumentPage(pageId: String) {
        docRepo.removeDraftPage(pageId)
    }

    fun generateCurrentDocument() {
        val current = docDraft.value
        viewModelScope.launch {
            _isGeneratingDocument.value = true
            val res = docRepo.generateDocument(
                title = current.title,
                description = current.description,
                pages = current.pages,
                format = current.format
            )
            _isGeneratingDocument.value = false
            res.onSuccess { doc ->
                showToast("${doc.format.label} berhasil dibuat (${doc.sizeText})")
            }.onFailure { err ->
                showToast(err.localizedMessage ?: "Gagal membuat dokumen")
            }
        }
    }

    fun openGeneratedDocument(item: GeneratedDocumentItem) {
        val intent = docRepo.buildOpenIntent(item)
        if (intent != null) {
            val started = runCatching { getApplication<Application>().startActivity(intent); true }.getOrDefault(false)
            if (!started) {
                shareGeneratedDocument(item)
            }
        } else {
            showToast("File dokumen tidak ditemukan")
        }
    }

    fun shareGeneratedDocument(item: GeneratedDocumentItem) {
        val share = docRepo.buildShareIntent(item)
        if (share != null) {
            val chooser = Intent.createChooser(share, "Bagikan ${item.title}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { getApplication<Application>().startActivity(chooser) }
        }
    }

    fun saveDocumentToDownloads(item: GeneratedDocumentItem) {
        viewModelScope.launch {
            val res = docRepo.exportDocumentToDownloads(item)
            showToast(res.getOrElse { it.localizedMessage ?: "Gagal menyimpan ke Downloads" })
        }
    }

    fun removeBackgroundFromUri(uri: Uri, mode: BgRemovalMode, sensitivity: Float) {
        viewModelScope.launch {
            _isRemovingBg.value = true
            val res = bgRemover.removeBackgroundFromUri(uri, mode, sensitivity)
            _isRemovingBg.value = false
            res.onSuccess { item ->
                _activeBgItem.value = item
                showToast("Background dihapus (${item.modeLabel})")
            }.onFailure { err ->
                showToast(err.localizedMessage ?: "Gagal menghapus background")
            }
        }
    }

    fun reprocessBgItem(item: BgRemovedImageItem, mode: BgRemovalMode, sensitivity: Float) {
        if (item.originalPath.isBlank()) return
        viewModelScope.launch {
            _isRemovingBg.value = true
            val res = bgRemover.removeBackgroundFromFile(
                filePath = item.originalPath,
                displayName = item.sourceName,
                mode = mode,
                sensitivity = sensitivity
            )
            _isRemovingBg.value = false
            res.onSuccess { updated ->
                _activeBgItem.value = updated
            }.onFailure { err ->
                showToast(err.localizedMessage ?: "Gagal memproses ulang gambar")
            }
        }
    }

    fun selectBgHistoryItem(item: BgRemovedImageItem) {
        _activeBgItem.value = item
    }

    fun deleteBgHistoryItem(id: String) {
        bgRemover.deleteHistoryItem(id)
        if (_activeBgItem.value?.id == id) {
            _activeBgItem.value = bgRemover.history.value.firstOrNull()
        }
    }

    fun saveBgResultToGallery(item: BgRemovedImageItem) {
        viewModelScope.launch {
            val res = bgRemover.saveResultToGallery(item)
            showToast(res.getOrElse { it.localizedMessage ?: "Gagal menyimpan gambar" })
        }
    }

    fun shareBgResult(item: BgRemovedImageItem) {
        val share = bgRemover.buildShareIntent(item)
        if (share != null) {
            val chooser = Intent.createChooser(share, "Bagikan gambar PNG").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { getApplication<Application>().startActivity(chooser) }
        }
    }

    fun sendBgResultToDocument(item: BgRemovedImageItem) {
        viewModelScope.launch {
            val added = docRepo.appendLocalImageFile(item.resultPath, caption = "${item.sourceName} (No BG)")
            if (added != null) {
                _docStudioSubTab.value = 0
                showToast("Gambar ditambahkan ke draft Dokumen")
            } else {
                showToast("File hasil tidak ditemukan")
            }
        }
    }

    fun refreshAppControlAnalytics() {
        viewModelScope.launch(Dispatchers.IO) {
            appControlRepo.refreshUsageAnalytics()
        }
    }

    fun setGlobalAppUnlockTime(hour: Int, minute: Int) {
        appControlRepo.setGlobalUnlockTime(hour, minute)
        showToast("Jam buka kunci otomatis diatur ke %02d:%02d besok".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59)))
    }

    fun assignAppCategory(packageName: String, appLabel: String, category: AppControlCategory) {
        appControlRepo.assignAppCategory(packageName, appLabel, category)
        showToast("$appLabel masuk kategori ${category.label}")
    }

    fun setAppDailyLimit(
        packageName: String,
        appLabel: String,
        limitMinutes: Int,
        unlockHour: Int,
        unlockMinute: Int
    ) {
        appControlRepo.setAppDailyLimit(packageName, appLabel, limitMinutes, unlockHour, unlockMinute)
        val msg = if (limitMinutes > 0) {
            "Batas harian $appLabel: ${AppControlRepository.formatDurationShort(limitMinutes * 60_000L)}"
        } else {
            "Batas harian $appLabel dinonaktifkan"
        }
        showToast(msg)
    }

    fun lockAppUntilTomorrow(
        packageName: String,
        appLabel: String,
        unlockHour: Int,
        unlockMinute: Int
    ) {
        val unlockAt = appControlRepo.lockAppUntilTomorrow(packageName, appLabel, unlockHour, unlockMinute)
        SyrionAccessibilityService.getInstance()?.dismissIfForegroundPackage(packageName)
        showToast("$appLabel dikunci sampai ${AppControlRepository.formatUnlockSchedule(unlockAt)}")
    }

    fun lockAppForHours(
        packageName: String,
        appLabel: String,
        hours: Int,
        minutes: Int = 0
    ) {
        val unlockAt = appControlRepo.lockAppForHours(packageName, appLabel, hours, minutes)
        SyrionAccessibilityService.getInstance()?.dismissIfForegroundPackage(packageName)
        showToast("$appLabel dikunci sampai ${AppControlRepository.formatUnlockSchedule(unlockAt)}")
    }

    fun unlockAppControl(packageName: String) {
        appControlRepo.unlockApp(packageName)
        showToast("Kunci aplikasi dibuka")
    }

    fun setCategoryLimitRule(
        category: AppControlCategory,
        limitMinutes: Int,
        unlockHour: Int,
        unlockMinute: Int
    ) {
        appControlRepo.setCategoryRule(category, limitMinutes, unlockHour, unlockMinute)
        val msg = if (limitMinutes > 0) {
            "Batas kategori ${category.label}: ${AppControlRepository.formatDurationShort(limitMinutes * 60_000L)}"
        } else {
            "Batas kategori ${category.label} dinonaktifkan"
        }
        showToast(msg)
    }

    fun lockCategoryUntilTomorrow(
        category: AppControlCategory,
        unlockHour: Int,
        unlockMinute: Int
    ) {
        val unlockAt = appControlRepo.lockCategoryUntilTomorrow(category, unlockHour, unlockMinute)
        showToast("Kategori ${category.label} dikunci sampai ${AppControlRepository.formatUnlockSchedule(unlockAt)}")
    }

    fun unlockCategoryControl(category: AppControlCategory) {
        appControlRepo.unlockCategory(category)
        showToast("Kunci kategori ${category.label} dibuka")
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
        viewModelScope.launch {
            kotlinx.coroutines.delay(2400L)
            if (_toastMessage.value == msg) _toastMessage.value = null
        }
    }

    override fun onCleared() {
        audioPlayer.onRequestPlayTrack = null
        val prefs = preferences.value
        if (!prefs.systemOverlayEnabled && !prefs.wakeWordEnabled) {
            audioPlayer.releasePlayer()
        }
        super.onCleared()
    }
}

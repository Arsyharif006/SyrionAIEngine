package com.example.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ChatAiRepository
import com.example.audio.AudioPlaybackState
import com.example.data.BunnyPreferences
import com.example.data.BunnyServiceGraph
import com.example.data.WatchPlugin
import com.example.model.AppTab
import com.example.model.ChatMessage
import com.example.model.DownloadItem
import com.example.model.DownloadMediaType
import com.example.model.DownloadStatus
import com.example.model.DspSettings
import com.example.model.MediaLinkInfo
import com.example.model.MusicPlaylist
import com.example.model.MusicTrack
import com.example.model.OverlayMode
import com.example.model.SiteShortcut
import com.example.model.WatchItem
import com.example.overlay.BunnyAssistantOverlayService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "BunnyViewModel"

class BunnyViewModel(application: Application) : AndroidViewModel(application) {

    private val graph = BunnyServiceGraph.get(application)
    private val prefsRepo = graph.prefsRepo
    val cookieVault = graph.cookieVault
    val musicRepo = graph.musicRepo
    val extractorRepo = graph.extractorRepo
    private val watchRepo = graph.watchRepo
    private val chatRepo = ChatAiRepository()
    val audioPlayer = graph.audioPlayer

    val preferences: StateFlow<BunnyPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BunnyPreferences())

    val sites: StateFlow<List<SiteShortcut>> = cookieVault.sites
    val libraryTracks: StateFlow<List<MusicTrack>> = musicRepo.libraryTracks
    val playlists: StateFlow<List<MusicPlaylist>> = musicRepo.playlists
    val downloads: StateFlow<List<DownloadItem>> = extractorRepo.downloads
    val playbackState: StateFlow<AudioPlaybackState> = audioPlayer.state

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

    // Browser states
    private val _activeSite = MutableStateFlow<SiteShortcut?>(null)
    val activeSite: StateFlow<SiteShortcut?> = _activeSite.asStateFlow()

    private val _browserUrl = MutableStateFlow("https://m.youtube.com/")
    val browserUrl: StateFlow<String> = _browserUrl.asStateFlow()

    private val _browserTitle = MutableStateFlow("YouTube")
    val browserTitle: StateFlow<String> = _browserTitle.asStateFlow()

    private val _detectedVideoUrl = MutableStateFlow<String?>(null)
    val detectedVideoUrl: StateFlow<String?> = _detectedVideoUrl.asStateFlow()

    private val _browserCommandSeq = MutableStateFlow(0)
    val browserCommandSeq: StateFlow<Int> = _browserCommandSeq.asStateFlow()
    var lastBrowserCommand: String = ""
        private set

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

    private val _onlineGenreTracks = MutableStateFlow<List<MusicTrack>>(emptyList())
    val onlineGenreTracks: StateFlow<List<MusicTrack>> = _onlineGenreTracks.asStateFlow()

    private val _onlineSearchResults = MutableStateFlow<List<MusicTrack>>(emptyList())
    val onlineSearchResults: StateFlow<List<MusicTrack>> = _onlineSearchResults.asStateFlow()

    private val _isOnlineLoading = MutableStateFlow(false)
    val isOnlineLoading: StateFlow<Boolean> = _isOnlineLoading.asStateFlow()

    private val _selectedOnlineGenre = MutableStateFlow("Pop")
    val selectedOnlineGenre: StateFlow<String> = _selectedOnlineGenre.asStateFlow()

    // Tonton / Watch discovery
    val watchPlugins: List<WatchPlugin> = watchRepo.plugins
    private val _selectedWatchPlugin = MutableStateFlow(watchRepo.plugins.first())
    val selectedWatchPlugin: StateFlow<WatchPlugin> = _selectedWatchPlugin.asStateFlow()

    private val _watchItems = MutableStateFlow<List<WatchItem>>(emptyList())
    val watchItems: StateFlow<List<WatchItem>> = _watchItems.asStateFlow()

    private val _isWatchLoading = MutableStateFlow(false)
    val isWatchLoading: StateFlow<Boolean> = _isWatchLoading.asStateFlow()

    // Chat AI
    private val _chatMessages = MutableStateFlow(
        listOf(
            ChatMessage(
                id = "welcome",
                isUser = false,
                text = "Halo! Aku asisten Chat AI Syrion bertenaga Gemini. Tanyakan apa saja, ringkas halaman, atau bantu cari ide musik dan video."
            )
        )
    )
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isChatGenerating = MutableStateFlow(false)
    val isChatGenerating: StateFlow<Boolean> = _isChatGenerating.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    // Status toast banner
    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        viewModelScope.launch {
            musicRepo.hydrateUnresolvedLibraryTracks()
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
        loadOnlineMusic("Pop")
        loadWatchCatalog(watchRepo.plugins.first(), "Trending Now", "")
    }

    fun navigateTo(tab: AppTab) {
        _overlayMode.value = OverlayMode.HIDDEN
        _cookiePopoverSite.value = null
        val cur = _tabStack.value
        if (cur.lastOrNull() != tab) {
            _tabStack.value = cur + tab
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

    fun openSiteInBrowser(site: SiteShortcut) {
        _activeSite.value = site
        _browserUrl.value = site.url
        _browserTitle.value = site.name
        _detectedVideoUrl.value = null
        _cookiePopoverSite.value = null
        _overlayMode.value = OverlayMode.HIDDEN
        navigateTo(AppTab.BROWSER)
    }

    fun openUrlInBrowser(url: String, title: String = "Browser") {
        val clean = if (url.startsWith("http")) url else "https://www.google.com/search?q=${java.net.URLEncoder.encode(url, "UTF-8")}"
        _browserUrl.value = clean
        _browserTitle.value = title
        _detectedVideoUrl.value = null
        _overlayMode.value = OverlayMode.HIDDEN
        navigateTo(AppTab.BROWSER)
    }

    fun onBubbleTapped() {
        _cookiePopoverSite.value = null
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
                if (currentTab.value == AppTab.BROWSER && _activeSite.value?.id == siteId) {
                    _activeSite.value = updatedSite
                    sendBrowserCommand("RELOAD")
                } else if (updatedSite != null) {
                    openSiteInBrowser(updatedSite)
                }
                showToast("Sesi ${updatedSite?.name.orEmpty()} diganti lewat cookie")
            }
        }
    }

    fun saveCurrentBrowserSession(siteId: String, name: String, email: String) {
        viewModelScope.launch {
            cookieVault.saveNewSessionFromLiveWebView(siteId, name, email, _browserUrl.value)
            _cookiePopoverSite.value = sites.value.find { it.id == siteId }
            showToast("Sesi cookie disimpan")
        }
    }

    fun deleteCookieSession(siteId: String, sessionId: String) {
        cookieVault.deleteSession(siteId, sessionId)
        _cookiePopoverSite.value = sites.value.find { it.id == siteId }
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

    fun onBrowserPageUpdated(url: String, title: String) {
        _browserUrl.value = url
        if (title.isNotBlank()) _browserTitle.value = title
        val matchingSite = sites.value.find { url.contains(it.domain, ignoreCase = true) }
        if (matchingSite != null) {
            _activeSite.value = matchingSite
            cookieVault.captureCurrentWebViewCookies(matchingSite.id, url)
        }
        val looksLikeVideoPage = url.contains("youtube.com/watch", true) ||
            url.contains("youtube.com/shorts", true) ||
            url.contains("youtu.be/", true) ||
            url.contains("tiktok.com/", true) ||
            url.contains("instagram.com/reel", true) ||
            url.contains("kick.com/", true) ||
            url.contains("facebook.com/watch", true) ||
            url.contains("facebook.com/reel", true)
        if (looksLikeVideoPage && _detectedVideoUrl.value == null) {
            _detectedVideoUrl.value = url
        }
    }

    fun onWebViewVideoStreamDetected(streamUrl: String) {
        _detectedVideoUrl.value = streamUrl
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
        val needsExternalCacheOrResolve = track.localPath == null
        audioPlayer.setQueueAndPlay(
            track = track,
            queue = activeQueue,
            awaitExternalResolve = needsExternalCacheOrResolve
        )
        viewModelScope.launch {
            var resolved = musicRepo.resolvePlayableTrack(track)
            if (resolved.localPath == null) {
                resolved = musicRepo.cacheStreamLocallyOrFallback(resolved, forceRefresh = false) ?: resolved
            }
            val updatedQueue = activeQueue.map { if (it.id == resolved.id) resolved else it }
            if (audioPlayer.state.value.currentTrack?.id == resolved.id) {
                audioPlayer.updateCurrentTrackMetadata(resolved)
                if (needsExternalCacheOrResolve ||
                    resolved.localPath != track.localPath ||
                    resolved.streamUrl != track.streamUrl
                ) {
                    if (!resolved.localPath.isNullOrBlank() || resolved.streamUrl.startsWith("http")) {
                        audioPlayer.setQueueAndPlay(resolved, updatedQueue, awaitExternalResolve = false)
                    } else {
                        audioPlayer.markPlaybackError("Audio tidak tersedia saat ini")
                    }
                }
            }
            if (preferences.value.autoDownloadOnline && resolved.localPath == null && resolved.streamUrl.startsWith("http")) {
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
        }
    }

    fun addTrackToLibrary(track: MusicTrack) {
        musicRepo.addOrUpdateTrack(track)
        showToast("\"${track.title}\" ditambahkan ke Library")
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

    fun loadOnlineMusic(genre: String) {
        _selectedOnlineGenre.value = genre
        viewModelScope.launch {
            _isOnlineLoading.value = true
            if (_onlineChartTracks.value.isEmpty()) {
                _onlineChartTracks.value = musicRepo.fetchDeezerChart()
            }
            _onlineGenreTracks.value = musicRepo.fetchChartByGenre(genre)
            _isOnlineLoading.value = false
        }
    }

    fun searchOnlineMusic(query: String) {
        viewModelScope.launch {
            _isOnlineLoading.value = true
            _onlineSearchResults.value = musicRepo.searchOnlineMusic(query)
            _isOnlineLoading.value = false
        }
    }

    fun loadWatchCatalog(plugin: WatchPlugin, category: String, query: String) {
        _selectedWatchPlugin.value = plugin
        viewModelScope.launch {
            _isWatchLoading.value = true
            _watchItems.value = watchRepo.fetchCatalog(plugin, category, query)
            _isWatchLoading.value = false
        }
    }

    fun sendChatMessage(prompt: String) {
        if (prompt.isBlank() || _isChatGenerating.value) return
        val userMsg = ChatMessage(id = UUID.randomUUID().toString(), isUser = true, text = prompt.trim())
        val botId = UUID.randomUUID().toString()
        val pendingBot = ChatMessage(id = botId, isUser = false, text = "", isStreaming = true)
        val historySnapshot = _chatMessages.value
        _chatMessages.value = historySnapshot + userMsg + pendingBot
        _isChatGenerating.value = true
        _chatError.value = null

        viewModelScope.launch {
            try {
                val reply = chatRepo.streamReply(
                    selectedModelId = preferences.value.selectedAiModelId,
                    history = historySnapshot,
                    userPrompt = prompt.trim()
                ) { partial ->
                    _chatMessages.value = _chatMessages.value.map {
                        if (it.id == botId) it.copy(text = partial, isStreaming = true) else it
                    }
                }
                _chatMessages.value = _chatMessages.value.map {
                    if (it.id == botId) it.copy(text = reply.ifBlank { "Maaf, tidak ada respons dari model." }, isStreaming = false) else it
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat timed out", e)
                _chatError.value = "Waktu permintaan AI habis. Coba lagi."
                _chatMessages.value = _chatMessages.value.filterNot { it.id == botId }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat failed", e)
                _chatError.value = e.localizedMessage ?: "Gagal terhubung ke Gemini AI"
                _chatMessages.value = _chatMessages.value.filterNot { it.id == botId }
            } finally {
                _isChatGenerating.value = false
            }
        }
    }

    fun clearChatHistory() {
        _chatMessages.value = listOf(
            ChatMessage(
                id = UUID.randomUUID().toString(),
                isUser = false,
                text = "Obrolan baru dimulai. Ada yang bisa kubantu?"
            )
        )
        _chatError.value = null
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
    }

    fun setSelectedAiModel(modelId: String) {
        viewModelScope.launch { prefsRepo.setSelectedAiModel(modelId) }
        _showAiModelPicker.value = false
    }

    fun openAiModelPicker(show: Boolean) {
        _showAiModelPicker.value = show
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

    fun showToast(msg: String) {
        _toastMessage.value = msg
        viewModelScope.launch {
            kotlinx.coroutines.delay(2400L)
            if (_toastMessage.value == msg) _toastMessage.value = null
        }
    }

    override fun onCleared() {
        if (!preferences.value.systemOverlayEnabled) {
            audioPlayer.releasePlayer()
        }
        super.onCleared()
    }
}

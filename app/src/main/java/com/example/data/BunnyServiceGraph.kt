package com.example.data

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.example.assistant.DeviceActionType
import com.example.assistant.DeviceAppLauncher
import com.example.assistant.DeviceExecutionResult
import com.example.assistant.SyrionAccessibilityService
import com.example.assistant.SyrionVoiceAssistant
import com.example.assistant.VoiceCommandParser
import com.example.audio.BunnyAudioPlayer
import com.example.model.AppTab
import com.example.model.BrowserPageContext
import com.example.model.MusicTrack
import com.example.model.SiteShortcut
import com.example.overlay.BunnyAssistantOverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class VoiceDispatchEvent(
    val id: Long = System.nanoTime(),
    val command: String,
    val handledDirectly: Boolean = false,
    val executionResult: DeviceExecutionResult? = null,
    val playedTrack: MusicTrack? = null
)

/**
 * Shared process-wide service graph so both MainActivity/ViewModel and
 * BunnyAssistantOverlayService stay in real-time sync (playback, lyrics, cookies, voice, navigation).
 */
class BunnyServiceGraph private constructor(private val appContext: Context) {
    private val graphScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val prefsRepo = AppPreferencesRepository(appContext)
    val cookieVault = CookieVaultManager(appContext)
    val musicRepo = OnlineMusicRepository(appContext)
    val extractorRepo = MediaExtractorRepository(appContext, musicRepo)
    val watchRepo = WatchDiscoveryRepository(appContext)
    val docRepo = DocumentStudioRepository(appContext)
    val bgRemover = ImageBackgroundRemover(appContext)
    val audioPlayer = BunnyAudioPlayer(appContext)
    val voiceAssistant = SyrionVoiceAssistant(appContext)
    val offlineModelManager = com.example.ai.OfflineModelManager(appContext)
    val chatAiRepo = com.example.ai.ChatAiRepository(offlineModelManager)
    val appControlRepo = AppControlRepository.get(appContext)

    val isAppForeground = MutableStateFlow(true)
    val pendingExternalTab = MutableStateFlow<AppTab?>(null)
    val pendingDocumentTabIndex = MutableStateFlow<Int?>(null)
    val pendingExternalSite = MutableStateFlow<SiteShortcut?>(null)
    val pendingCookieSite = MutableStateFlow<SiteShortcut?>(null)
    val pendingDownloadInspectUrl = MutableStateFlow<String?>(null)
    val pendingVoiceCommand = MutableStateFlow<VoiceDispatchEvent?>(null)
    val pendingScreenContext = MutableStateFlow<Pair<BrowserPageContext, String>?>(null)
    val closeBrowserTabsSignal = MutableStateFlow(0)
    val asyncToastFeedback = MutableStateFlow<String?>(null)

    private var voiceMusicJob: Job? = null
    private val failedUrlsByTrackId = java.util.Collections.synchronizedMap(mutableMapOf<String, MutableSet<String>>())

    init {
        voiceAssistant.onCommandRecognized = { command ->
            val devicePlan = VoiceCommandParser.parseHeuristicDeviceCommand(command)
            if (devicePlan?.actionType == DeviceActionType.CAPTURE_SCREEN_CONTEXT) {
                val a11y = SyrionAccessibilityService.getInstance()
                val snap = a11y?.captureActiveScreenSnapshot()
                if (snap != null && snap.contentText.isNotBlank()) {
                    val ctx = BrowserPageContext(
                        title = "Layar: ${snap.appLabel}",
                        url = "app://${snap.packageName}",
                        textSnippet = snap.contentText
                    )
                    pendingScreenContext.value = ctx to devicePlan.screenPrompt.ifBlank { command }
                    pendingExternalTab.value = AppTab.CHAT_AI
                    voiceAssistant.speakCommandAck()
                    if (!isAppForeground.value) {
                        launchMainActivityFromBackground()
                    }
                } else if (a11y == null) {
                    val msg = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa membaca layar aplikasi lain."
                    asyncToastFeedback.value = msg
                    pendingVoiceCommand.value = VoiceDispatchEvent(
                        command = command,
                        handledDirectly = true,
                        executionResult = DeviceExecutionResult(
                            launched = false,
                            message = msg,
                            needsAccessibilitySetup = true
                        )
                    )
                } else {
                    val msg = "Tidak ada teks halaman atau chat lain yang terbaca di layar saat ini."
                    asyncToastFeedback.value = msg
                    pendingVoiceCommand.value = VoiceDispatchEvent(
                        command = command,
                        handledDirectly = true,
                        executionResult = DeviceExecutionResult(
                            launched = false,
                            message = msg
                        )
                    )
                }
            } else if (devicePlan != null) {
                if (devicePlan.actionType == DeviceActionType.OPEN_APP_CONTROL) {
                    appControlRepo.refreshUsageAnalytics()
                    pendingExternalTab.value = AppTab.APP_CONTROL
                    voiceAssistant.speakCommandAck()
                    if (!isAppForeground.value) {
                        launchMainActivityFromBackground()
                    }
                    val msg = "Membuka menu Kontrol Aplikasi & Analisis."
                    pendingVoiceCommand.value = VoiceDispatchEvent(
                        command = command,
                        handledDirectly = true,
                        executionResult = DeviceExecutionResult(launched = true, message = msg)
                    )
                } else {
                    val result = DeviceAppLauncher.executeDeviceCommand(
                        context = appContext,
                        plan = devicePlan,
                        onCloseSyrionBrowserTabs = { closeBrowserTabsSignal.value += 1 },
                        onAsyncFeedback = { msg -> asyncToastFeedback.value = msg }
                    )
                    if (devicePlan.actionType == DeviceActionType.LOCK_APP ||
                        devicePlan.actionType == DeviceActionType.UNLOCK_APP
                    ) {
                        appControlRepo.refreshUsageAnalytics()
                    }
                    if (devicePlan.awaitDictationPrompt && result.launched) {
                        voiceAssistant.enterDictationAwaitMode()
                    } else if (result.launched) {
                        voiceAssistant.speakCommandAck()
                    }
                    pendingVoiceCommand.value = VoiceDispatchEvent(
                        command = command,
                        handledDirectly = result.launched,
                        executionResult = result
                    )
                }
            } else {
                val musicPlan = VoiceCommandParser.parseHeuristicMusicCommand(command)
                if (musicPlan != null) {
                    executeMusicVoiceCommand(command, musicPlan.query, musicPlan.preferLibraryOnly)
                } else {
                    if (!isAppForeground.value) {
                        pendingExternalTab.value = AppTab.CHAT_AI
                        launchMainActivityFromBackground()
                    }
                    pendingVoiceCommand.value = VoiceDispatchEvent(
                        command = command,
                        handledDirectly = false
                    )
                }
            }
        }

        audioPlayer.onSourcePlaybackFailed = { failedTrack ->
            graphScope.launch {
                val excludedSnapshot = synchronized(failedUrlsByTrackId) {
                    if (failedUrlsByTrackId.size > 40) {
                        failedUrlsByTrackId.clear()
                    }
                    val set = failedUrlsByTrackId.getOrPut(failedTrack.id) { mutableSetOf() }
                    if (failedTrack.streamUrl.isNotBlank()) {
                        set.add(failedTrack.streamUrl)
                    }
                    set.toSet()
                }

                val altResolved = withTimeoutOrNull(8_500L) {
                    musicRepo.resolvePlayableTrack(
                        track = failedTrack,
                        forceRefresh = true,
                        excludeUrls = excludedSnapshot
                    )
                }?.takeIf {
                    musicRepo.hasValidDirectStream(it) && it.streamUrl !in excludedSnapshot
                }

                val recovered = altResolved ?: withTimeoutOrNull(9_000L) {
                    musicRepo.cacheStreamLocallyOrFallback(failedTrack, forceRefresh = true)
                }

                withContext(Dispatchers.Main) {
                    if (recovered != null && audioPlayer.state.value.currentTrack?.id == failedTrack.id) {
                        audioPlayer.playRecoveredTrack(recovered)
                    } else if (audioPlayer.state.value.currentTrack?.id == failedTrack.id) {
                        audioPlayer.markPlaybackError("Gagal memuat audio. Coba lagu atau sumber lain.")
                    }
                }
                if (recovered != null && recovered.syncedLyrics.isEmpty() && recovered.plainLyrics.isBlank()) {
                    val withLyrics = musicRepo.fetchAndAttachLyricsIfMissing(recovered)
                    if (withLyrics != null && audioPlayer.state.value.currentTrack?.id == withLyrics.id) {
                        withContext(Dispatchers.Main) {
                            audioPlayer.updateCurrentTrackMetadata(withLyrics)
                        }
                    }
                }
            }
        }
    }

    private fun launchMainActivityFromBackground() {
        val intent = Intent(appContext, com.example.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val a11y = SyrionAccessibilityService.getInstance()
        if (a11y != null) {
            val ok = runCatching { a11y.startActivity(intent); true }.getOrDefault(false)
            if (ok) return
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun findBestTrackInLibrary(query: String): MusicTrack? {
        val lib = musicRepo.libraryTracks.value
        if (lib.isEmpty()) return null
        val normQ = query.trim().lowercase()
        val tokens = normQ.split(Regex("\\s+")).filter { it.length >= 2 }

        return lib.firstOrNull { it.title.equals(normQ, ignoreCase = true) }
            ?: lib.firstOrNull { "${it.title} ${it.artist}".equals(normQ, ignoreCase = true) }
            ?: lib.firstOrNull { it.title.lowercase().contains(normQ) }
            ?: lib.firstOrNull {
                val combined = "${it.title} ${it.artist}".lowercase()
                tokens.isNotEmpty() && tokens.all { tok -> combined.contains(tok) }
            }
    }

    suspend fun resolveAndPlayTrack(target: MusicTrack, queue: List<MusicTrack>) {
        failedUrlsByTrackId.remove(target.id)
        val activeQueue = queue.ifEmpty { listOf(target) }
        if (musicRepo.hasValidDirectStream(target)) {
            withContext(Dispatchers.Main) {
                audioPlayer.setQueueAndPlay(target, activeQueue, awaitExternalResolve = false)
            }
            if (target.syncedLyrics.isEmpty() && target.plainLyrics.isBlank()) {
                val withLyrics = musicRepo.fetchAndAttachLyricsIfMissing(target)
                if (withLyrics != null && audioPlayer.state.value.currentTrack?.id == withLyrics.id) {
                    withContext(Dispatchers.Main) {
                        audioPlayer.updateCurrentTrackMetadata(withLyrics)
                    }
                }
            }
            return
        }

        withContext(Dispatchers.Main) {
            audioPlayer.setQueueAndPlay(target, activeQueue, awaitExternalResolve = true)
        }
        var resolved = withTimeoutOrNull(9_500L) {
            musicRepo.resolvePlayableTrack(target)
        } ?: target
        if (audioPlayer.state.value.currentTrack?.id != target.id) return

        if (!musicRepo.hasValidDirectStream(resolved)) {
            resolved = withTimeoutOrNull(8_500L) {
                musicRepo.cacheStreamLocallyOrFallback(resolved, forceRefresh = false)
            } ?: resolved
        }
        if (audioPlayer.state.value.currentTrack?.id != target.id) return

        val updatedQueue = activeQueue.map { if (it.id == resolved.id) resolved else it }
        withContext(Dispatchers.Main) {
            if (musicRepo.hasValidDirectStream(resolved)) {
                audioPlayer.updateCurrentTrackMetadata(resolved)
                audioPlayer.setQueueAndPlay(resolved, updatedQueue, awaitExternalResolve = false)
            } else {
                audioPlayer.markPlaybackError("Gagal memuat audio. Coba lagu atau sumber lain.")
            }
        }
        if (musicRepo.hasValidDirectStream(resolved) && resolved.syncedLyrics.isEmpty() && resolved.plainLyrics.isBlank()) {
            val withLyrics = musicRepo.fetchAndAttachLyricsIfMissing(resolved)
            if (withLyrics != null && audioPlayer.state.value.currentTrack?.id == withLyrics.id) {
                withContext(Dispatchers.Main) {
                    audioPlayer.updateCurrentTrackMetadata(withLyrics)
                }
            }
        }
    }

    private fun executeMusicVoiceCommand(
        rawCommand: String,
        query: String,
        preferLibraryOnly: Boolean
    ) {
        voiceMusicJob?.cancel()
        voiceMusicJob = graphScope.launch {
            val libMatch = findBestTrackInLibrary(query)
            if (libMatch != null) {
                val msg = "Memutar \"${libMatch.title}\" - ${libMatch.artist} dari Library Syrion"
                voiceAssistant.speakCommandAck()
                pendingVoiceCommand.value = VoiceDispatchEvent(
                    command = rawCommand,
                    handledDirectly = true,
                    executionResult = DeviceExecutionResult(launched = true, message = msg),
                    playedTrack = libMatch
                )
                ensureOverlayServiceIfAllowed()
                resolveAndPlayTrack(libMatch, musicRepo.libraryTracks.value)
                return@launch
            }

            if (preferLibraryOnly) {
                val msg = "Lagu \"$query\" belum ada di Library Syrion."
                pendingVoiceCommand.value = VoiceDispatchEvent(
                    command = rawCommand,
                    handledDirectly = true,
                    executionResult = DeviceExecutionResult(launched = false, message = msg)
                )
                return@launch
            }

            val onlineHits = runCatching { musicRepo.searchOnlineMusic(query) }.getOrDefault(emptyList())
            val best = onlineHits.firstOrNull()
            if (best != null) {
                val msg = "Memutar \"${best.title}\" - ${best.artist}"
                voiceAssistant.speakCommandAck()
                pendingVoiceCommand.value = VoiceDispatchEvent(
                    command = rawCommand,
                    handledDirectly = true,
                    executionResult = DeviceExecutionResult(launched = true, message = msg),
                    playedTrack = best
                )
                ensureOverlayServiceIfAllowed()
                resolveAndPlayTrack(best, onlineHits)
            } else {
                val msg = "Lagu \"$query\" belum ditemukan di Library maupun katalog online."
                pendingVoiceCommand.value = VoiceDispatchEvent(
                    command = rawCommand,
                    handledDirectly = true,
                    executionResult = DeviceExecutionResult(launched = false, message = msg)
                )
            }
        }
    }

    private fun ensureOverlayServiceIfAllowed() {
        if (Settings.canDrawOverlays(appContext) || voiceAssistant.hasRecordPermission()) {
            runCatching { BunnyAssistantOverlayService.start(appContext) }
        }
    }

    companion object {
        @Volatile
        private var instance: BunnyServiceGraph? = null

        fun get(context: Context): BunnyServiceGraph {
            return instance ?: synchronized(this) {
                instance ?: BunnyServiceGraph(context.applicationContext).also { instance = it }
            }
        }
    }
}

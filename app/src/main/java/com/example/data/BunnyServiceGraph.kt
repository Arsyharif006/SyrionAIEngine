package com.example.data

import android.content.Context
import android.content.Intent
import com.example.assistant.DeviceAppLauncher
import com.example.assistant.DeviceExecutionResult
import com.example.assistant.SyrionVoiceAssistant
import com.example.assistant.VoiceCommandParser
import com.example.audio.BunnyAudioPlayer
import com.example.model.AppTab
import com.example.model.SiteShortcut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class VoiceDispatchEvent(
    val id: Long = System.nanoTime(),
    val command: String,
    val handledDirectly: Boolean = false,
    val executionResult: DeviceExecutionResult? = null
)

/**
 * Shared process-wide service graph so both MainActivity/ViewModel and
 * BunnyAssistantOverlayService stay in real-time sync (playback, lyrics, cookies, voice, navigation).
 */
class BunnyServiceGraph private constructor(appContext: Context) {
    private val graphScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val prefsRepo = AppPreferencesRepository(appContext)
    val cookieVault = CookieVaultManager(appContext)
    val musicRepo = OnlineMusicRepository(appContext)
    val extractorRepo = MediaExtractorRepository(appContext, musicRepo)
    val watchRepo = WatchDiscoveryRepository()
    val audioPlayer = BunnyAudioPlayer(appContext)
    val voiceAssistant = SyrionVoiceAssistant(appContext)

    val isAppForeground = MutableStateFlow(true)
    val pendingExternalTab = MutableStateFlow<AppTab?>(null)
    val pendingExternalSite = MutableStateFlow<SiteShortcut?>(null)
    val pendingCookieSite = MutableStateFlow<SiteShortcut?>(null)
    val pendingDownloadInspectUrl = MutableStateFlow<String?>(null)
    val pendingVoiceCommand = MutableStateFlow<VoiceDispatchEvent?>(null)

    init {
        voiceAssistant.onCommandRecognized = { command ->
            val devicePlan = VoiceCommandParser.parseHeuristicDeviceCommand(command)
            if (devicePlan != null) {
                val result = DeviceAppLauncher.executeDeviceCommand(appContext, devicePlan)
                pendingVoiceCommand.value = VoiceDispatchEvent(
                    command = command,
                    handledDirectly = result.launched,
                    executionResult = result
                )
            } else {
                if (!isAppForeground.value) {
                    pendingExternalTab.value = AppTab.CHAT_AI
                    runCatching {
                        val intent = Intent(appContext, com.example.MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        appContext.startActivity(intent)
                    }
                }
                pendingVoiceCommand.value = VoiceDispatchEvent(
                    command = command,
                    handledDirectly = false
                )
            }
        }

        audioPlayer.onSourcePlaybackFailed = { failedTrack ->
            graphScope.launch {
                val recovered = withTimeoutOrNull(22_000L) {
                    musicRepo.cacheStreamLocallyOrFallback(failedTrack, forceRefresh = true)
                }
                withContext(Dispatchers.Main) {
                    if (recovered != null && audioPlayer.state.value.currentTrack?.id == failedTrack.id) {
                        audioPlayer.playRecoveredTrack(recovered)
                    } else if (audioPlayer.state.value.currentTrack?.id == failedTrack.id) {
                        audioPlayer.markPlaybackError("Audio tidak tersedia saat ini")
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

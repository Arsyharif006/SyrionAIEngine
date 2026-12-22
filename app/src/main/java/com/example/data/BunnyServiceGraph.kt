package com.example.data

import android.content.Context
import com.example.audio.BunnyAudioPlayer
import com.example.model.AppTab
import com.example.model.SiteShortcut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shared process-wide service graph so both MainActivity/ViewModel and
 * BunnyAssistantOverlayService stay in real-time sync (playback, lyrics, cookies, navigation).
 */
class BunnyServiceGraph private constructor(appContext: Context) {
    private val graphScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val prefsRepo = AppPreferencesRepository(appContext)
    val cookieVault = CookieVaultManager(appContext)
    val musicRepo = OnlineMusicRepository(appContext)
    val extractorRepo = MediaExtractorRepository(appContext, musicRepo)
    val watchRepo = WatchDiscoveryRepository()
    val audioPlayer = BunnyAudioPlayer(appContext)

    val isAppForeground = MutableStateFlow(true)
    val pendingExternalTab = MutableStateFlow<AppTab?>(null)
    val pendingExternalSite = MutableStateFlow<SiteShortcut?>(null)
    val pendingCookieSite = MutableStateFlow<SiteShortcut?>(null)
    val pendingDownloadInspectUrl = MutableStateFlow<String?>(null)

    init {
        audioPlayer.onSourcePlaybackFailed = { failedTrack ->
            graphScope.launch {
                val recovered = musicRepo.cacheStreamLocallyOrFallback(failedTrack, forceRefresh = true)
                withContext(Dispatchers.Main) {
                    if (recovered != null && audioPlayer.state.value.currentTrack?.id == failedTrack.id) {
                        audioPlayer.playRecoveredTrack(recovered)
                    } else if (audioPlayer.state.value.currentTrack?.id == failedTrack.id) {
                        audioPlayer.markPlaybackError("Audio tidak tersedia saat ini")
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

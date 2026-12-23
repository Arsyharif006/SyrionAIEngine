package com.example.model

import androidx.compose.runtime.Immutable

@Immutable
data class CookieSession(
    val id: String,
    val displayName: String,
    val accountEmail: String,
    val cookieHeader: String,
    val originCookies: Map<String, String> = emptyMap(),
    val lastUsedMillis: Long = System.currentTimeMillis(),
    val isActive: Boolean = false
)

@Immutable
data class SiteShortcut(
    val id: String,
    val name: String,
    val badgeChar: String,
    val url: String,
    val domain: String,
    val accentHex: Long = 0xFFFFFFFF,
    val showInBubble: Boolean = false,
    val sessions: List<CookieSession> = emptyList(),
    val activeSessionId: String? = null
) {
    val isLoggedIn: Boolean get() = sessions.isNotEmpty()
    val sessionCount: Int get() = sessions.size
}

@Immutable
data class LyricLine(
    val timeMs: Long,
    val text: String
)

@Immutable
data class LrcSearchCandidate(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSec: Long = 0L,
    val syncedLyricsRaw: String = "",
    val plainLyrics: String = ""
) {
    val hasSynced: Boolean get() = syncedLyricsRaw.isNotBlank()
}

@Immutable
data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 210_000L,
    val artworkUrl: String = "",
    val streamUrl: String = "",
    val localPath: String? = null,
    val isLiked: Boolean = false,
    val genre: String = "Pop",
    val audioSpec: String = "16 bit · 44.1 kHz",
    val isHiRes: Boolean = true,
    val syncedLyrics: List<LyricLine> = emptyList(),
    val plainLyrics: String = "",
    val matchedLyricSnippet: String = ""
)

@Immutable
data class MusicPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<String> = emptyList()
)

@Immutable
data class DspSettings(
    val bassBoostDb: Float = 2.5f,
    val spatialEnabled: Boolean = false,
    val vocalGainDb: Float = 2.0f,
    val surroundPercent: Int = 8,
    val eqBandsActive: Int = 6,
    val eqPresetName: String = "Bunny Studio"
)

@Immutable
data class VideoFormatOption(
    val id: String,
    val resolutionLabel: String,
    val container: String,
    val codec: String,
    val bitrateText: String,
    val sizeText: String,
    val streamUrl: String
)

@Immutable
data class AudioFormatOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val formatExt: String,
    val streamUrl: String
)

@Immutable
data class MediaLinkInfo(
    val sourceUrl: String,
    val title: String,
    val author: String,
    val durationText: String,
    val thumbnailUrl: String,
    val videoFormats: List<VideoFormatOption>,
    val audioFormats: List<AudioFormatOption>,
    val hasIndonesianSubtitle: Boolean = true,
    val sourcePlatform: String = "Web"
)

enum class DownloadMediaType { VIDEO, AUDIO }
enum class DownloadStatus { QUEUED, DOWNLOADING, COMPLETED, FAILED }

@Immutable
data class DownloadItem(
    val id: String,
    val title: String,
    val author: String,
    val sourceUrl: String,
    val thumbnailUrl: String,
    val formatLabel: String,
    val mediaType: DownloadMediaType,
    val localFilePath: String = "",
    val progress: Float = 0f,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val sizeText: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Immutable
data class WatchItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val posterUrl: String,
    val pluginId: String,
    val category: String,
    val score: String = "",
    val detailUrl: String = ""
)

@Immutable
data class AiRecommendedTrack(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String = "",
    val durationMs: Long = 0L,
    val resolvedTrack: MusicTrack? = null,
    val isInLibrary: Boolean = false,
    val isResolving: Boolean = true
)

@Immutable
data class BrowserTab(
    val id: String,
    val title: String,
    val url: String,
    val activeSiteId: String? = null,
    val detectedVideoUrl: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Immutable
data class BrowserPageContext(
    val title: String,
    val url: String,
    val textSnippet: String
)

enum class ChatAttachmentType { IMAGE, PDF, DOCUMENT }

@Immutable
data class ChatAttachment(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val localPath: String,
    val sizeBytes: Long,
    val type: ChatAttachmentType
)

@Immutable
data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val isStreaming: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis(),
    val recommendedTracks: List<AiRecommendedTrack> = emptyList(),
    val contextTitle: String? = null,
    val contextUrl: String? = null,
    val attachments: List<ChatAttachment> = emptyList()
)

enum class AiModelFamily(val label: String) {
    QWEN("Qwen"),
    LLAMA("Llama 3.2"),
    GEMMA("Gemma"),
    CUSTOM("Lokal")
}

enum class AiPromptFormat {
    CHATML,
    QWEN3_THINKING,
    LLAMA3,
    GEMMA2,
    GEMMA3,
    GEMMA4
}

@Immutable
data class AiModelSpec(
    val modelId: String,
    val label: String,
    val subtitle: String,
    val badge: String,
    val fileName: String = "",
    val downloadUrl: String = "",
    val sizeBytes: Long = 0L,
    val isQwen3: Boolean = false,
    val contextSize: Int = 3072,
    val family: AiModelFamily = AiModelFamily.QWEN,
    val promptFormat: AiPromptFormat = if (isQwen3) AiPromptFormat.QWEN3_THINKING else AiPromptFormat.CHATML
)

enum class OfflineModelStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    READY,
    ERROR
}

@Immutable
data class OfflineModelState(
    val modelId: String,
    val status: OfflineModelStatus = OfflineModelStatus.NOT_DOWNLOADED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
    val localFilePath: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

enum class OverlayMode {
    HIDDEN,
    MENU_RAIL,
    BROWSER_TOOLS
}

enum class DocumentOutputFormat(val ext: String, val mimeType: String, val label: String) {
    PDF("pdf", "application/pdf", "PDF"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "DOC (Word)")
}

@Immutable
data class DocumentImagePage(
    val id: String,
    val localImagePath: String,
    val rotationDegrees: Int = 0,
    val sourceIsVideo: Boolean = false,
    val caption: String = ""
)

@Immutable
data class DocumentDraftState(
    val title: String = "",
    val description: String = "",
    val pages: List<DocumentImagePage> = emptyList(),
    val format: DocumentOutputFormat = DocumentOutputFormat.PDF
)

@Immutable
data class GeneratedDocumentItem(
    val id: String,
    val title: String,
    val description: String,
    val format: DocumentOutputFormat,
    val filePath: String,
    val pageCount: Int,
    val sizeText: String,
    val pages: List<DocumentImagePage> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis()
)

enum class BgRemovalMode(val label: String, val subtitle: String) {
    AUTO_SUBJECT("Auto AI", "Pisahkan objek/orang otomatis dengan ML Kit"),
    COLOR_BACKDROP("Latar Polos", "Hapus background putih/polos dari batas tepi")
}

@Immutable
data class BgRemovedImageItem(
    val id: String,
    val sourceName: String,
    val originalPath: String,
    val resultPath: String,
    val modeLabel: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

enum class AppTab {
    HOME,
    CHAT_AI,
    MUSIK,
    ONLINE_MUSIK,
    NOW_PLAYING,
    BROWSER,
    FILES,
    DOWNLOADS,
    DOKUMEN,
    TONTON,
    APP_CONTROL,
    SETTINGS
}

enum class AppControlCategory(
    val storageKey: String,
    val label: String,
    val shortLabel: String
) {
    SOCIAL("social", "Media Sosial", "Sosial"),
    ENTERTAINMENT("entertainment", "Hiburan & Video", "Hiburan"),
    GAMES("games", "Game", "Game"),
    SHOPPING("shopping", "Belanja", "Belanja"),
    PRODUCTIVITY("productivity", "Produktivitas", "Kerja"),
    OTHER("other", "Lainnya", "Lainnya");

    companion object {
        fun fromKey(raw: String?): AppControlCategory {
            return entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: OTHER
        }
    }
}

@Immutable
data class CategoryLimitRule(
    val category: AppControlCategory,
    val dailyLimitMinutes: Int = 0,
    val unlockHour: Int = 7,
    val unlockMinute: Int = 0,
    val manualLockUntilMillis: Long = 0L,
    val limitLockUntilMillis: Long = 0L
)

@Immutable
data class AppLimitRule(
    val packageName: String,
    val appLabel: String,
    val category: AppControlCategory = AppControlCategory.OTHER,
    val dailyLimitMinutes: Int = 0,
    val unlockHour: Int = 7,
    val unlockMinute: Int = 0,
    val manualLockUntilMillis: Long = 0L,
    val limitLockUntilMillis: Long = 0L
)

@Immutable
data class AppUsageSummary(
    val packageName: String,
    val appLabel: String,
    val category: AppControlCategory,
    val todayUsageMillis: Long,
    val dailyLimitMinutes: Int,
    val categoryLimitMinutes: Int,
    val unlockHour: Int,
    val unlockMinute: Int,
    val isLocked: Boolean,
    val isManualLock: Boolean,
    val lockReason: String,
    val lockedUntilMillis: Long
)

@Immutable
data class CategoryUsageSummary(
    val category: AppControlCategory,
    val appCount: Int,
    val todayUsageMillis: Long,
    val dailyLimitMinutes: Int,
    val unlockHour: Int,
    val unlockMinute: Int,
    val isLocked: Boolean,
    val lockedUntilMillis: Long
)

@Immutable
data class DailyUsageBar(
    val dayLabel: String,
    val dateMillis: Long,
    val totalMillis: Long
)

@Immutable
data class AppBlockCheckResult(
    val blocked: Boolean,
    val packageName: String = "",
    val appLabel: String = "",
    val category: AppControlCategory = AppControlCategory.OTHER,
    val reason: String = "",
    val todayUsageMillis: Long = 0L,
    val limitMinutes: Int = 0,
    val unlockAtMillis: Long = 0L
)


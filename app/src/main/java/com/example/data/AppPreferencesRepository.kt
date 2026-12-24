package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.bunnyDataStore by preferencesDataStore(name = "bunny_prefs")

enum class VoiceWakeMode(
    val storageKey: String,
    val title: String,
    val subtitle: String
) {
    SMART_MEDIA_SAFE(
        storageKey = "smart_media_safe",
        title = "Mode Video Aman",
        subtitle = "Dengar saat hening. Saat video/musik main, tahan Bubble."
    ),
    ALWAYS_HANDS_FREE(
        storageKey = "always_hands_free",
        title = "Hands-Free Penuh",
        subtitle = "Tetap siaga mendengar \"Hello Syrion\" saat media main."
    );

    companion object {
        fun fromKey(raw: String?): VoiceWakeMode {
            return entries.firstOrNull { it.storageKey == raw } ?: SMART_MEDIA_SAFE
        }
    }
}

data class BunnyPreferences(
    val overlayEnabled: Boolean = true,
    val systemOverlayEnabled: Boolean = false,
    val lyricBubbleEnabled: Boolean = true,
    val lyricScale: Float = DEFAULT_LYRIC_SCALE,
    val bubbleScale: Float = DEFAULT_BUBBLE_SCALE,
    val wakeWordEnabled: Boolean = false,
    val voiceWakeMode: VoiceWakeMode = VoiceWakeMode.SMART_MEDIA_SAFE,
    val voiceLockEnabled: Boolean = false,
    val voiceLockStrictness: com.example.assistant.VoiceLockStrictness = com.example.assistant.VoiceLockStrictness.BALANCED,
    val voiceLockApplyToChatMic: Boolean = true,
    val aiEngineEnabled: Boolean = true,
    val selectedAiModelId: String = com.example.ai.DEFAULT_OFFLINE_QWEN_MODEL_ID,
    val autoDownloadOnline: Boolean = false,
    val desktopUserAgent: Boolean = false,
    val adBlockEnabled: Boolean = true
) {
    companion object {
        const val MIN_LYRIC_SCALE = 0.70f
        const val MAX_LYRIC_SCALE = 1.35f
        const val DEFAULT_LYRIC_SCALE = 0.85f
        const val MIN_BUBBLE_SCALE = 0.70f
        const val MAX_BUBBLE_SCALE = 1.35f
        const val DEFAULT_BUBBLE_SCALE = 1.00f
    }
}

class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val OVERLAY_ENABLED = booleanPreferencesKey("overlay_enabled")
        val SYSTEM_OVERLAY_ENABLED = booleanPreferencesKey("system_overlay_enabled")
        val LYRIC_BUBBLE_ENABLED = booleanPreferencesKey("lyric_bubble_enabled")
        val LYRIC_SCALE = floatPreferencesKey("lyric_scale")
        val BUBBLE_SCALE = floatPreferencesKey("bubble_scale")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val VOICE_WAKE_MODE = stringPreferencesKey("voice_wake_mode")
        val VOICE_LOCK_ENABLED = booleanPreferencesKey("voice_lock_enabled")
        val VOICE_LOCK_STRICTNESS = stringPreferencesKey("voice_lock_strictness")
        val VOICE_LOCK_CHAT_MIC = booleanPreferencesKey("voice_lock_chat_mic")
        val AI_ENGINE_ENABLED = booleanPreferencesKey("ai_engine_enabled")
        val SELECTED_AI_MODEL = stringPreferencesKey("selected_ai_model")
        val AUTO_DOWNLOAD_ONLINE = booleanPreferencesKey("auto_download_online")
        val DESKTOP_UA = booleanPreferencesKey("desktop_ua")
        val ADBLOCK_ENABLED = booleanPreferencesKey("adblock_enabled")
    }

    val preferencesFlow: Flow<BunnyPreferences> = context.bunnyDataStore.data.map { prefs ->
        BunnyPreferences(
            overlayEnabled = prefs[Keys.OVERLAY_ENABLED] ?: true,
            systemOverlayEnabled = prefs[Keys.SYSTEM_OVERLAY_ENABLED] ?: false,
            lyricBubbleEnabled = prefs[Keys.LYRIC_BUBBLE_ENABLED] ?: true,
            lyricScale = (prefs[Keys.LYRIC_SCALE] ?: BunnyPreferences.DEFAULT_LYRIC_SCALE)
                .coerceIn(BunnyPreferences.MIN_LYRIC_SCALE, BunnyPreferences.MAX_LYRIC_SCALE),
            bubbleScale = (prefs[Keys.BUBBLE_SCALE] ?: BunnyPreferences.DEFAULT_BUBBLE_SCALE)
                .coerceIn(BunnyPreferences.MIN_BUBBLE_SCALE, BunnyPreferences.MAX_BUBBLE_SCALE),
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: false,
            voiceWakeMode = VoiceWakeMode.fromKey(prefs[Keys.VOICE_WAKE_MODE]),
            voiceLockEnabled = prefs[Keys.VOICE_LOCK_ENABLED] ?: false,
            voiceLockStrictness = com.example.assistant.VoiceLockStrictness.fromKey(prefs[Keys.VOICE_LOCK_STRICTNESS]),
            voiceLockApplyToChatMic = prefs[Keys.VOICE_LOCK_CHAT_MIC] ?: true,
            aiEngineEnabled = prefs[Keys.AI_ENGINE_ENABLED] ?: true,
            selectedAiModelId = com.example.ai.normalizeAiModelId(prefs[Keys.SELECTED_AI_MODEL]),
            autoDownloadOnline = prefs[Keys.AUTO_DOWNLOAD_ONLINE] ?: false,
            desktopUserAgent = prefs[Keys.DESKTOP_UA] ?: false,
            adBlockEnabled = prefs[Keys.ADBLOCK_ENABLED] ?: true
        )
    }

    suspend fun setOverlayEnabled(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.OVERLAY_ENABLED] = enabled }
    }

    suspend fun setSystemOverlayEnabled(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.SYSTEM_OVERLAY_ENABLED] = enabled }
    }

    suspend fun setLyricBubbleEnabled(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.LYRIC_BUBBLE_ENABLED] = enabled }
    }

    suspend fun setLyricScale(scale: Float) {
        val clamped = scale.coerceIn(BunnyPreferences.MIN_LYRIC_SCALE, BunnyPreferences.MAX_LYRIC_SCALE)
        context.bunnyDataStore.edit { it[Keys.LYRIC_SCALE] = clamped }
    }

    suspend fun setBubbleScale(scale: Float) {
        val clamped = scale.coerceIn(BunnyPreferences.MIN_BUBBLE_SCALE, BunnyPreferences.MAX_BUBBLE_SCALE)
        context.bunnyDataStore.edit { it[Keys.BUBBLE_SCALE] = clamped }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.WAKE_WORD_ENABLED] = enabled }
    }

    suspend fun setVoiceWakeMode(mode: VoiceWakeMode) {
        context.bunnyDataStore.edit { it[Keys.VOICE_WAKE_MODE] = mode.storageKey }
    }

    suspend fun setVoiceLockEnabled(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.VOICE_LOCK_ENABLED] = enabled }
    }

    suspend fun setVoiceLockStrictness(strictness: com.example.assistant.VoiceLockStrictness) {
        context.bunnyDataStore.edit { it[Keys.VOICE_LOCK_STRICTNESS] = strictness.storageKey }
    }

    suspend fun setVoiceLockApplyToChatMic(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.VOICE_LOCK_CHAT_MIC] = enabled }
    }

    suspend fun setAiEngineEnabled(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.AI_ENGINE_ENABLED] = enabled }
    }

    suspend fun setSelectedAiModel(modelId: String) {
        context.bunnyDataStore.edit { it[Keys.SELECTED_AI_MODEL] = modelId }
    }

    suspend fun setAutoDownloadOnline(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.AUTO_DOWNLOAD_ONLINE] = enabled }
    }

    suspend fun setDesktopUserAgent(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.DESKTOP_UA] = enabled }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) {
        context.bunnyDataStore.edit { it[Keys.ADBLOCK_ENABLED] = enabled }
    }
}

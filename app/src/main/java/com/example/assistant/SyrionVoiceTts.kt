package com.example.assistant

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private const val TTS_TAG = "SyrionVoiceTts"

/**
 * Lightweight local assistant voice responder locked to the fixed preset:
 * - Voice: First offline US English voice ("US · Suara 1")
 * - Pitch: 0.80f (Charon Deep bass tone)
 * - Speech rate: 1.05f (Sigap)
 * - Phrases: "Ready" on wake trigger and "Alright" on command execution
 */
class SyrionVoiceTts(private val appContext: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var isInitialized = false

    @Volatile
    private var initFailed = false

    @Volatile
    var isSpeakingNow: Boolean = false
        private set

    private var pendingCallback: (() -> Unit)? = null
    private var pendingTimeoutRunnable: Runnable? = null
    private var activeUtteranceId: String? = null

    init {
        initTtsSafely()
    }

    private fun initTtsSafely() {
        runCatching {
            lateinit var created: TextToSpeech
            created = TextToSpeech(appContext) { status ->
                if (status != TextToSpeech.SUCCESS) {
                    initFailed = true
                    isInitialized = false
                    Log.w(TTS_TAG, "TextToSpeech init failed with status=$status")
                    return@TextToSpeech
                }
                runCatching {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    created.setAudioAttributes(attrs)
                    created.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId == activeUtteranceId) {
                                isSpeakingNow = true
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            finishUtterance(utteranceId)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            finishUtterance(utteranceId)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            finishUtterance(utteranceId)
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            finishUtterance(utteranceId)
                        }
                    })
                    isInitialized = true
                    initFailed = false
                    applyFixedDeepUsPreset(created)
                }.onFailure { e ->
                    initFailed = true
                    isInitialized = false
                    Log.w(TTS_TAG, "Failed configuring TextToSpeech", e)
                }
            }
            tts = created
        }.onFailure { e ->
            initFailed = true
            isInitialized = false
            Log.w(TTS_TAG, "TextToSpeech unavailable on this runtime", e)
        }
    }

    private fun applyFixedDeepUsPreset(engine: TextToSpeech) {
        engine.setSpeechRate(FIXED_SPEECH_RATE)
        engine.setPitch(FIXED_CHARON_DEEP_PITCH)

        val usVoiceOne = selectUsVoiceOne(runCatching { engine.voices.orEmpty() }.getOrDefault(emptyList()))
        if (usVoiceOne != null) {
            runCatching { engine.voice = usVoiceOne }
            return
        }

        val usRes = engine.setLanguage(Locale.US)
        if (usRes != TextToSpeech.LANG_MISSING_DATA && usRes != TextToSpeech.LANG_NOT_SUPPORTED) {
            return
        }
        val enRes = engine.setLanguage(Locale.ENGLISH)
        if (enRes != TextToSpeech.LANG_MISSING_DATA && enRes != TextToSpeech.LANG_NOT_SUPPORTED) {
            return
        }
        engine.setLanguage(Locale.getDefault())
    }

    fun speakWakeReady(maxWaitMs: Long = 1_800L, onComplete: () -> Unit) {
        speak(text = WAKE_PHRASE, maxWaitMs = maxWaitMs, onComplete = onComplete)
    }

    fun speakCommandAlright(maxWaitMs: Long = 1_400L, onComplete: (() -> Unit)? = null) {
        speak(text = ACK_PHRASE, maxWaitMs = maxWaitMs, onComplete = onComplete)
    }

    fun speak(
        text: String,
        maxWaitMs: Long = 1_800L,
        onComplete: (() -> Unit)? = null
    ) {
        val clean = text.replace(",", "").trim()
        val engine = tts
        if (clean.isBlank() || initFailed || !isInitialized || engine == null) {
            mainHandler.post { onComplete?.invoke() }
            return
        }

        val completed = AtomicBoolean(false)
        fun completeOnce() {
            if (!completed.compareAndSet(false, true)) return
            mainHandler.post {
                pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingTimeoutRunnable = null
                isSpeakingNow = false
                activeUtteranceId = null
                val cb = pendingCallback
                pendingCallback = null
                cb?.invoke()
            }
        }

        mainHandler.post {
            pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingTimeoutRunnable = null
            pendingCallback?.invoke()
            pendingCallback = onComplete?.let { { it.invoke() } }

            runCatching { applyFixedDeepUsPreset(engine) }

            val uttId = "syrion_${UUID.randomUUID()}"
            activeUtteranceId = uttId
            isSpeakingNow = true

            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            val queued = runCatching {
                engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, uttId) == TextToSpeech.SUCCESS
            }.getOrDefault(false)

            if (!queued) {
                completeOnce()
                return@post
            }

            val timeout = Runnable { completeOnce() }
            pendingTimeoutRunnable = timeout
            mainHandler.postDelayed(timeout, maxWaitMs.coerceAtLeast(450L))
        }
    }

    private fun finishUtterance(utteranceId: String?) {
        mainHandler.post {
            if (utteranceId != null && activeUtteranceId != null && utteranceId != activeUtteranceId) {
                return@post
            }
            pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingTimeoutRunnable = null
            isSpeakingNow = false
            activeUtteranceId = null
            val cb = pendingCallback
            pendingCallback = null
            cb?.invoke()
        }
    }

    fun stop() {
        mainHandler.post {
            pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingTimeoutRunnable = null
            isSpeakingNow = false
            activeUtteranceId = null
            pendingCallback = null
            runCatching { tts?.stop() }
        }
    }

    fun shutdown() {
        stop()
        val engine = tts
        tts = null
        isInitialized = false
        runCatching { engine?.shutdown() }
    }

    companion object {
        const val FIXED_CHARON_DEEP_PITCH = 0.80f
        const val FIXED_SPEECH_RATE = 1.05f
        const val WAKE_PHRASE = "Ready"
        const val ACK_PHRASE = "Alright"

        fun selectUsVoiceOne(voices: Collection<Voice>): Voice? {
            if (voices.isEmpty()) return null
            val englishVoices = voices.filter { voice ->
                voice.locale?.language?.equals("en", ignoreCase = true) == true
            }
            if (englishVoices.isEmpty()) return null
            return englishVoices
                .sortedWith(
                    compareBy<Voice>(
                        { if (it.locale?.country?.equals("US", ignoreCase = true) == true) 0 else 1 },
                        { if (!it.isNetworkConnectionRequired) 0 else 1 },
                        { it.name }
                    )
                )
                .firstOrNull()
        }
    }
}

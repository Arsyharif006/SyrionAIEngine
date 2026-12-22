package com.example.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

private const val VOICE_TAG = "SyrionVoiceAssistant"

data class VoiceAssistantUiState(
    val wakeWordEnabled: Boolean = false,
    val isListeningWake: Boolean = false,
    val isAwaitingCommand: Boolean = false,
    val lastHeardText: String = "",
    val statusBadge: String = ""
)

/**
 * Background / Always-available "Hai Syrion" wake-word & command listener using Android SpeechRecognizer.
 * Automatically pauses when Chat AI's manual mic button is active so SpeechRecognizer never collides.
 */
class SyrionVoiceAssistant(private val appContext: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var awaitingCommandUntilMs: Long = 0L
    private var lastCommandText: String = ""
    private var lastCommandAtMs: Long = 0L
    private val isPausedForExternalMic = AtomicBoolean(false)
    private var shouldRun = false
    private var restartScheduled = false

    var onCommandRecognized: ((String) -> Unit)? = null

    private val _state = MutableStateFlow(VoiceAssistantUiState())
    val state: StateFlow<VoiceAssistantUiState> = _state.asStateFlow()

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        shouldRun = enabled
        _state.value = _state.value.copy(
            wakeWordEnabled = enabled,
            isListeningWake = false,
            isAwaitingCommand = false,
            statusBadge = if (enabled) "Siap dipanggil \"Hai Syrion\"" else ""
        )
        mainHandler.post {
            if (enabled && hasRecordPermission() && !isPausedForExternalMic.get()) {
                startListeningCycle()
            } else {
                stopRecognizerInternal()
            }
        }
    }

    fun pauseForExternalMic() {
        isPausedForExternalMic.set(true)
        mainHandler.post {
            stopRecognizerInternal()
        }
    }

    fun resumeAfterExternalMic() {
        isPausedForExternalMic.set(false)
        mainHandler.post {
            if (shouldRun && hasRecordPermission()) {
                scheduleRestart(350L)
            }
        }
    }

    private fun startListeningCycle() {
        if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) return
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            _state.value = _state.value.copy(statusBadge = "SpeechRecognizer tidak tersedia di perangkat")
            return
        }

        stopRecognizerInternal()

        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull() ?: return
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                val awaiting = System.currentTimeMillis() < awaitingCommandUntilMs
                _state.value = _state.value.copy(
                    isListeningWake = true,
                    isAwaitingCommand = awaiting,
                    statusBadge = if (awaiting) "Syrion mendengarkan perintah..." else "Aktif · Ucapkan \"Hai Syrion\""
                )
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                _state.value = _state.value.copy(isListeningWake = false)
                val delayMs = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1200L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        shouldRun = false
                        _state.value = _state.value.copy(wakeWordEnabled = false, statusBadge = "Izin mikrofon ditolak")
                        return
                    }
                    else -> 420L
                }
                scheduleRestart(delayMs)
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val text = matches.firstOrNull().orEmpty().trim()
                if (text.isNotBlank()) {
                    handleTranscript(text, isFinal = true)
                }
                scheduleRestart(260L)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val text = matches.firstOrNull().orEmpty().trim()
                if (text.isNotBlank()) {
                    handleTranscript(text, isFinal = false)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2200L)
        }
        runCatching {
            rec.startListening(intent)
        }.onFailure { e ->
            Log.w(VOICE_TAG, "startListening failed", e)
            scheduleRestart(1000L)
        }
    }

    private fun handleTranscript(text: String, isFinal: Boolean) {
        val now = System.currentTimeMillis()
        val awaiting = now < awaitingCommandUntilMs

        val wake = VoiceCommandParser.parseWakeWordTrigger(text)
        if (wake.triggered) {
            if (wake.trailingCommand.isBlank()) {
                // User only said "Hai Syrion" -> chime and open follow-up window
                if (!awaiting) {
                    playWakeChimeAndHaptic()
                }
                awaitingCommandUntilMs = now + 10_000L
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = text,
                    statusBadge = "Hai! Katakan perintahmu..."
                )
            } else if (isFinal) {
                playWakeChimeAndHaptic()
                awaitingCommandUntilMs = 0L
                dispatchCommand(wake.trailingCommand)
            } else {
                // Show live partial feedback while user speaks the command
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = wake.trailingCommand,
                    statusBadge = "Mendengarkan: \"${wake.trailingCommand}\""
                )
            }
            return
        }

        if (awaiting && isFinal) {
            awaitingCommandUntilMs = 0L
            dispatchCommand(text)
        }
    }

    private fun dispatchCommand(command: String) {
        val clean = command.trim()
        if (clean.length < 2) return
        val now = System.currentTimeMillis()
        if (clean.equals(lastCommandText, ignoreCase = true) && now - lastCommandAtMs < 2500L) {
            return
        }
        lastCommandText = clean
        lastCommandAtMs = now
        _state.value = _state.value.copy(
            isAwaitingCommand = false,
            lastHeardText = clean,
            statusBadge = "Menjalankan: \"$clean\""
        )
        onCommandRecognized?.invoke(clean)
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!shouldRun || isPausedForExternalMic.get() || restartScheduled) return
        restartScheduled = true
        mainHandler.postDelayed({
            restartScheduled = false
            startListeningCycle()
        }, delayMs)
    }

    private fun stopRecognizerInternal() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
        _state.value = _state.value.copy(isListeningWake = false)
    }

    private fun playWakeChimeAndHaptic() {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 130)
            mainHandler.postDelayed({ runCatching { tg.release() } }, 220L)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(45L)
                }
            }
        }
    }

    fun release() {
        shouldRun = false
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post { stopRecognizerInternal() }
    }
}

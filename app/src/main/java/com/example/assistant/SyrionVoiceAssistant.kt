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
 * Background / Always-available "Hello Syrion" / "Hai Syrion" wake-word & command listener using Android SpeechRecognizer.
 * Stops synchronously when Chat AI's manual mic button is active so SpeechRecognizer never collides.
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
    private var activeSessionSeq = 0

    var onCommandRecognized: ((String) -> Unit)? = null

    private val _state = MutableStateFlow(VoiceAssistantUiState())
    val state: StateFlow<VoiceAssistantUiState> = _state.asStateFlow()

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isCurrentlyActive(): Boolean {
        return shouldRun && !isPausedForExternalMic.get() && (recognizer != null || _state.value.isListeningWake)
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        shouldRun = enabled
        _state.value = _state.value.copy(
            wakeWordEnabled = enabled,
            isListeningWake = false,
            isAwaitingCommand = false,
            statusBadge = if (enabled) "Siap dipanggil \"Hello Syrion\"" else ""
        )
        runOnMainSyncOrPost {
            cancelScheduledRestart()
            if (enabled && hasRecordPermission() && !isPausedForExternalMic.get()) {
                startListeningCycle()
            } else {
                stopRecognizerInternal()
            }
        }
    }

    fun pauseForExternalMic() {
        isPausedForExternalMic.set(true)
        runOnMainSyncOrPost {
            cancelScheduledRestart()
            stopRecognizerInternal()
        }
    }

    fun resumeAfterExternalMic() {
        isPausedForExternalMic.set(false)
        mainHandler.post {
            if (shouldRun && hasRecordPermission() && !isPausedForExternalMic.get()) {
                scheduleRestart(400L)
            }
        }
    }

    private fun runOnMainSyncOrPost(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun cancelScheduledRestart() {
        restartScheduled = false
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun startListeningCycle() {
        if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) return
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            _state.value = _state.value.copy(statusBadge = "SpeechRecognizer tidak tersedia di perangkat")
            return
        }

        stopRecognizerInternal()

        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull() ?: return
        val sessionId = ++activeSessionSeq
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val awaiting = System.currentTimeMillis() < awaitingCommandUntilMs
                _state.value = _state.value.copy(
                    isListeningWake = true,
                    isAwaitingCommand = awaiting,
                    statusBadge = if (awaiting) "Syrion aktif · Katakan perintahmu..." else "Aktif · Ucapkan \"Hello Syrion\""
                )
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (sessionId != activeSessionSeq) return
                _state.value = _state.value.copy(isListeningWake = false)
                if (isPausedForExternalMic.get() || !shouldRun) return
                val delayMs = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_AUDIO -> 1200L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        shouldRun = false
                        _state.value = _state.value.copy(wakeWordEnabled = false, statusBadge = "Izin mikrofon ditolak")
                        return
                    }
                    else -> 380L
                }
                scheduleRestart(delayMs)
            }

            override fun onResults(results: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                if (matches.isNotEmpty()) {
                    handleTranscriptCandidates(matches, isFinal = true)
                }
                if (!isPausedForExternalMic.get() && shouldRun) {
                    scheduleRestart(220L)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                if (matches.isNotEmpty()) {
                    handleTranscriptCandidates(matches, isFinal = false)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        runCatching {
            rec.startListening(intent)
        }.onFailure { e ->
            Log.w(VOICE_TAG, "startListening failed", e)
            scheduleRestart(1000L)
        }
    }

    private fun handleTranscriptCandidates(candidates: List<String>, isFinal: Boolean) {
        val cleanedCandidates = candidates.map { it.trim() }.filter { it.isNotBlank() }
        if (cleanedCandidates.isEmpty()) return

        // Check all STT hypotheses for wake word (e.g. "Hello Syrion" / "Hello Shirien")
        for (candidate in cleanedCandidates) {
            val wake = VoiceCommandParser.parseWakeWordTrigger(candidate)
            if (wake.triggered) {
                handleTriggeredWake(candidate, wake, isFinal)
                return
            }
        }

        // No wake word in this utterance; process if we are already awaiting a follow-up command
        val primary = cleanedCandidates.first()
        val now = System.currentTimeMillis()
        if (now < awaitingCommandUntilMs) {
            if (isFinal) {
                awaitingCommandUntilMs = 0L
                dispatchCommand(primary)
            } else {
                // Extend follow-up window while user is actively speaking
                awaitingCommandUntilMs = now + 8_000L
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = primary,
                    statusBadge = "Mendengarkan: \"$primary\""
                )
            }
        }
    }

    private fun handleTriggeredWake(fullText: String, wake: WakeParseResult, isFinal: Boolean) {
        val now = System.currentTimeMillis()
        val awaiting = now < awaitingCommandUntilMs

        if (wake.trailingCommand.isBlank()) {
            if (!awaiting) {
                playWakeChimeAndHaptic()
            }
            awaitingCommandUntilMs = now + 12_000L
            _state.value = _state.value.copy(
                isAwaitingCommand = true,
                lastHeardText = fullText,
                statusBadge = "Syrion aktif! Katakan perintahmu..."
            )
        } else if (isFinal) {
            playWakeChimeAndHaptic()
            awaitingCommandUntilMs = 0L
            dispatchCommand(wake.trailingCommand)
        } else {
            awaitingCommandUntilMs = now + 10_000L
            _state.value = _state.value.copy(
                isAwaitingCommand = true,
                lastHeardText = wake.trailingCommand,
                statusBadge = "Mendengarkan: \"${wake.trailingCommand}\""
            )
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
        activeSessionSeq++
        val old = recognizer
        recognizer = null
        if (old != null) {
            runCatching {
                old.stopListening()
                old.cancel()
                old.destroy()
            }
        }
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
        cancelScheduledRestart()
        runOnMainSyncOrPost { stopRecognizerInternal() }
    }
}

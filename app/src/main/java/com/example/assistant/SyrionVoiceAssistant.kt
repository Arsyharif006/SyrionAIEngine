package com.example.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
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
import kotlin.math.max
import kotlin.math.sqrt

private const val VOICE_TAG = "SyrionVoiceAssistant"

data class VoiceAssistantUiState(
    val wakeWordEnabled: Boolean = false,
    val isListeningWake: Boolean = false,
    val isAwaitingCommand: Boolean = false,
    val lastHeardText: String = "",
    val statusBadge: String = ""
)

/**
 * Background / Always-available "Hello Syrion" / "Hai Syrion" wake-word & command listener.
 *
 * Uses a two-stage pipeline so active YouTube/Music/Voice-Note playback is NEVER interrupted:
 * 1) Passive AudioRecord Voice Activity Detector (VAD) — does NOT acquire AudioFocus, adapts to
 *    ambient speaker loudness, and stays silent during calls or steady media audio.
 * 2) Single-shot Android SpeechRecognizer — invoked ONLY when deliberate near-field speech onset
 *    rises cleanly above the adaptive ambient floor, then releases immediately back to passive VAD.
 */
class SyrionVoiceAssistant(private val appContext: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var recognizer: SpeechRecognizer? = null
    private var awaitingCommandUntilMs: Long = 0L
    private var lastCommandText: String = ""
    private var lastCommandAtMs: Long = 0L
    private var vadCooldownUntilMs: Long = 0L

    private val isPausedForExternalMic = AtomicBoolean(false)
    private val vadRunning = AtomicBoolean(false)
    @Volatile
    private var shouldRun = false
    @Volatile
    private var activeSessionSeq = 0
    @Volatile
    private var recognitionInFlight = false
    private var vadThread: Thread? = null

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
        return shouldRun &&
            !isPausedForExternalMic.get() &&
            (vadRunning.get() || recognizer != null || _state.value.isListeningWake)
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        shouldRun = enabled
        _state.value = _state.value.copy(
            wakeWordEnabled = enabled,
            isListeningWake = false,
            isAwaitingCommand = false,
            statusBadge = if (enabled) "Auto-detect \"Hello Syrion\" aktif" else ""
        )
        runOnMainSyncOrPost {
            cancelScheduledCallbacks()
            if (enabled && hasRecordPermission() && !isPausedForExternalMic.get()) {
                startPassiveVadLoop()
            } else {
                stopPassiveVadLoop()
                stopRecognizerInternal()
            }
        }
    }

    fun pauseForExternalMic() {
        isPausedForExternalMic.set(true)
        stopPassiveVadLoop()
        runOnMainSyncOrPost {
            cancelScheduledCallbacks()
            stopRecognizerInternal()
        }
    }

    fun resumeAfterExternalMic() {
        isPausedForExternalMic.set(false)
        vadCooldownUntilMs = System.currentTimeMillis() + 900L
        mainHandler.post {
            if (shouldRun && hasRecordPermission() && !isPausedForExternalMic.get()) {
                startPassiveVadLoop()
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

    private fun cancelScheduledCallbacks() {
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun isAudioCallOrRecordingBusy(): Boolean {
        val am = audioManager ?: return false
        val mode = am.mode
        return mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
    }

    private fun isMediaPlayingExternallyOrLocally(): Boolean {
        val am = audioManager ?: return false
        if (am.isMusicActive) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val activeConfigs = runCatching { am.activePlaybackConfigurations }.getOrNull().orEmpty()
            return activeConfigs.any { cfg ->
                val usage = cfg.audioAttributes?.usage ?: return@any false
                usage == android.media.AudioAttributes.USAGE_MEDIA ||
                    usage == android.media.AudioAttributes.USAGE_GAME
            }
        }
        return false
    }

    @SuppressLint("MissingPermission")
    private fun startPassiveVadLoop() {
        if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) return
        if (vadRunning.getAndSet(true)) return

        _state.value = _state.value.copy(
            isListeningWake = false,
            statusBadge = if (System.currentTimeMillis() < awaitingCommandUntilMs) {
                "Syrion aktif · Katakan perintahmu..."
            } else {
                "Auto-detect \"Hello Syrion\" siap"
            }
        )

        val thread = Thread {
            val sampleRate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                vadRunning.set(false)
                return@Thread
            }
            val frameSize = 640 // 40ms @ 16kHz
            val bufferSize = max(minBuf, frameSize * 6)

            var record: AudioRecord? = null
            try {
                val sources = listOf(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MediaRecorder.AudioSource.MIC
                )
                for (src in sources) {
                    val candidate = runCatching {
                        AudioRecord(
                            src,
                            sampleRate,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            bufferSize
                        )
                    }.getOrNull()
                    if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                        record = candidate
                        break
                    } else {
                        runCatching { candidate?.release() }
                    }
                }

                val activeRecord = record ?: return@Thread
                activeRecord.startRecording()
                val pcm = ShortArray(frameSize)
                var noiseFloorRms = 240.0
                var consecutiveVoiceFrames = 0

                while (vadRunning.get() && shouldRun && !isPausedForExternalMic.get()) {
                    if (recognitionInFlight || isAudioCallOrRecordingBusy()) {
                        consecutiveVoiceFrames = 0
                        Thread.sleep(160L)
                        continue
                    }

                    val now = System.currentTimeMillis()
                    if (now < vadCooldownUntilMs) {
                        activeRecord.read(pcm, 0, pcm.size)
                        consecutiveVoiceFrames = 0
                        continue
                    }

                    val read = activeRecord.read(pcm, 0, pcm.size)
                    if (read <= 0) {
                        Thread.sleep(50L)
                        continue
                    }

                    // Compute RMS energy & speech zero-crossing ratio in 40ms window
                    var sumSq = 0.0
                    var zeroCrossings = 0
                    var prevSample = pcm[0].toInt()
                    for (i in 0 until read) {
                        val s = pcm[i].toInt()
                        sumSq += s.toDouble() * s.toDouble()
                        if ((s >= 0 && prevSample < 0) || (s < 0 && prevSample >= 0)) {
                            zeroCrossings++
                        }
                        prevSample = s
                    }
                    val rms = sqrt(sumSq / read.toDouble())
                    val zcr = zeroCrossings.toDouble() / read.toDouble()
                    val isMediaBusy = isMediaPlayingExternallyOrLocally()

                    // Higher bar when YouTube/music/VN is active so audio output never falsely opens STT and pauses media
                    val requiredRms = if (isMediaBusy) {
                        max(1750.0, noiseFloorRms * 3.8)
                    } else {
                        max(680.0, noiseFloorRms * 2.7)
                    }
                    val requiredFrames = if (isMediaBusy) 5 else 3 // 200ms sustained vs 120ms quiet onset
                    val isSpeechBand = zcr in 0.02..0.42

                    if (rms >= requiredRms && isSpeechBand) {
                        consecutiveVoiceFrames++
                        if (consecutiveVoiceFrames >= requiredFrames) {
                            consecutiveVoiceFrames = 0
                            // Pause AudioRecord cleanly before handing hardware mic to SpeechRecognizer
                            runCatching { activeRecord.stop() }
                            recognitionInFlight = true
                            mainHandler.post {
                                startTriggeredRecognition()
                            }
                            while (recognitionInFlight && vadRunning.get() && shouldRun && !isPausedForExternalMic.get()) {
                                Thread.sleep(80L)
                            }
                            vadCooldownUntilMs = System.currentTimeMillis() + 1_100L
                            if (vadRunning.get() && shouldRun && !isPausedForExternalMic.get()) {
                                runCatching { activeRecord.startRecording() }
                            }
                        }
                    } else {
                        consecutiveVoiceFrames = 0
                        // Slowly track ambient noise floor when speech isn't spiking
                        val alpha = if (rms < noiseFloorRms) 0.12 else 0.04
                        noiseFloorRms = ((1.0 - alpha) * noiseFloorRms + alpha * rms).coerceIn(140.0, 2200.0)
                    }
                }
            } catch (e: Throwable) {
                Log.w(VOICE_TAG, "VAD loop stopped cleanly", e)
            } finally {
                runCatching { record?.stop() }
                runCatching { record?.release() }
                vadRunning.set(false)
            }
        }.apply {
            name = "SyrionWakeVadThread"
            isDaemon = true
        }
        vadThread = thread
        thread.start()
    }

    private fun stopPassiveVadLoop() {
        vadRunning.set(false)
        vadThread?.interrupt()
        vadThread = null
    }

    private fun startTriggeredRecognition() {
        if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) {
            recognitionInFlight = false
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            recognitionInFlight = false
            _state.value = _state.value.copy(statusBadge = "SpeechRecognizer tidak tersedia di perangkat")
            return
        }

        stopRecognizerInternal()

        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        if (rec == null) {
            recognitionInFlight = false
            return
        }
        val sessionId = ++activeSessionSeq
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val awaiting = System.currentTimeMillis() < awaitingCommandUntilMs
                _state.value = _state.value.copy(
                    isListeningWake = true,
                    isAwaitingCommand = awaiting,
                    statusBadge = if (awaiting) "Syrion aktif · Katakan perintahmu..." else "Memeriksa \"Hello Syrion\"..."
                )
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (sessionId != activeSessionSeq) return
                finishRecognitionShot(continueFollowUp = false)
            }

            override fun onResults(results: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                var needFollowUp = false
                if (matches.isNotEmpty()) {
                    needFollowUp = handleTranscriptCandidates(matches, isFinal = true)
                }
                finishRecognitionShot(continueFollowUp = needFollowUp)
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
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
        }
        runCatching {
            rec.startListening(intent)
        }.onFailure { e ->
            Log.w(VOICE_TAG, "startListening failed", e)
            finishRecognitionShot(continueFollowUp = false)
        }
    }

    private fun finishRecognitionShot(continueFollowUp: Boolean) {
        stopRecognizerInternal()
        if (continueFollowUp && shouldRun && !isPausedForExternalMic.get() && System.currentTimeMillis() < awaitingCommandUntilMs) {
            // Delay briefly so the wake chime finishes before opening follow-up STT
            mainHandler.postDelayed({
                if (shouldRun && !isPausedForExternalMic.get()) {
                    startTriggeredRecognition()
                } else {
                    recognitionInFlight = false
                }
            }, 340L)
            return
        }
        vadCooldownUntilMs = System.currentTimeMillis() + 1_350L
        recognitionInFlight = false
        val awaiting = System.currentTimeMillis() < awaitingCommandUntilMs
        _state.value = _state.value.copy(
            isListeningWake = false,
            isAwaitingCommand = awaiting,
            statusBadge = if (!shouldRun) {
                ""
            } else if (awaiting) {
                "Syrion aktif · Katakan perintahmu..."
            } else {
                "Auto-detect \"Hello Syrion\" siap"
            }
        )
    }

    /**
     * @return true if wake word matched with NO trailing command yet (so follow-up capture should open right away).
     */
    private fun handleTranscriptCandidates(candidates: List<String>, isFinal: Boolean): Boolean {
        val cleanedCandidates = candidates.map { it.trim() }.filter { it.isNotBlank() }
        if (cleanedCandidates.isEmpty()) return false

        for (candidate in cleanedCandidates) {
            val wake = VoiceCommandParser.parseWakeWordTrigger(candidate)
            if (wake.triggered) {
                return handleTriggeredWake(candidate, wake, isFinal)
            }
        }

        val primary = cleanedCandidates.first()
        val now = System.currentTimeMillis()
        if (now < awaitingCommandUntilMs) {
            if (isFinal) {
                awaitingCommandUntilMs = 0L
                dispatchCommand(primary)
            } else {
                awaitingCommandUntilMs = now + 8_000L
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = primary,
                    statusBadge = "Mendengarkan: \"$primary\""
                )
            }
        }
        return false
    }

    private fun handleTriggeredWake(fullText: String, wake: WakeParseResult, isFinal: Boolean): Boolean {
        val now = System.currentTimeMillis()
        val awaiting = now < awaitingCommandUntilMs

        return if (wake.trailingCommand.isBlank()) {
            if (isFinal) {
                if (!awaiting) {
                    playWakeChimeAndHaptic()
                }
                awaitingCommandUntilMs = now + 10_000L
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = fullText,
                    statusBadge = "Syrion aktif! Katakan perintahmu..."
                )
                true
            } else {
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = fullText,
                    statusBadge = "Terdeteksi \"Hello Syrion\"..."
                )
                false
            }
        } else if (isFinal) {
            playWakeChimeAndHaptic()
            awaitingCommandUntilMs = 0L
            dispatchCommand(wake.trailingCommand)
            false
        } else {
            awaitingCommandUntilMs = now + 10_000L
            _state.value = _state.value.copy(
                isAwaitingCommand = true,
                lastHeardText = wake.trailingCommand,
                statusBadge = "Mendengarkan: \"${wake.trailingCommand}\""
            )
            false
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
        stopPassiveVadLoop()
        cancelScheduledCallbacks()
        runOnMainSyncOrPost {
            stopRecognizerInternal()
            recognitionInFlight = false
        }
    }
}

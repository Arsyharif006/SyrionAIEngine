package com.example.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.VoiceWakeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.sqrt

private const val VOICE_TAG = "SyrionVoiceAssistant"
private const val MEDIA_QUIET_HOLD_MS = 2_400L
private const val VAD_SAMPLE_RATE = 16_000
private const val VAD_FRAME_SAMPLES = 640 // 40ms @ 16kHz

data class VoiceAssistantUiState(
    val wakeWordEnabled: Boolean = false,
    val voiceMode: VoiceWakeMode = VoiceWakeMode.SMART_MEDIA_SAFE,
    val isListeningWake: Boolean = false,
    val isAwaitingCommand: Boolean = false,
    val isMediaStandby: Boolean = false,
    val isOneShotActive: Boolean = false,
    val isAwaitingDictation: Boolean = false,
    val lastHeardText: String = "",
    val statusBadge: String = ""
)

/**
 * Multi-mode "Hello Syrion" / "Hello Siri" voice engine with crash-proof mic serialization
 * and media-safe behavior:
 *
 * - SMART_MEDIA_SAFE (default): Uses instant Direct STT when idle/quiet. The moment YouTube, Reels,
 *   Spotify, or Syrion music starts, it releases the microphone cleanly (no video pause, no AudioRecord crash)
 *   and stays ready via Long-Press Floating Bubble / Notification "Bicara".
 * - ALWAYS_HANDS_FREE: Uses Direct STT when quiet, and calibrated serialized `AudioRecord` VAD
 *   with clean mic-handoff when media is playing (no unstable EXTRA_AUDIO_SOURCE pipe).
 */
class SyrionVoiceAssistant(private val appContext: Context) {

    private enum class ListenMode {
        STOPPED,
        DIRECT_STT,
        PASSIVE_VAD,
        ONE_SHOT_STT
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val voiceTts = SyrionVoiceTts(appContext)

    private var recognizer: SpeechRecognizer? = null
    private var awaitingCommandUntilMs: Long = 0L
    private var wakeChimePlayedForWindow: Boolean = false
    @Volatile
    private var wakeTtsPendingForFollowUp: Boolean = false
    @Volatile
    private var voiceReplyTtsEnabled: Boolean = true
    private var lastCommandText: String = ""
    private var lastCommandAtMs: Long = 0L
    private var vadCooldownUntilMs: Long = 0L
    private var lastMediaActiveAtMs: Long = 0L
    private var consecutiveHardErrors: Int = 0
    private var errorBackoffUntilMs: Long = 0L

    private val isPausedForExternalMic = AtomicBoolean(false)
    private val vadRunning = AtomicBoolean(false)
    private val vadLock = Any()

    @Volatile
    private var shouldRun = false
    @Volatile
    private var currentVoiceMode = VoiceWakeMode.SMART_MEDIA_SAFE
    @Volatile
    private var currentMode = ListenMode.STOPPED
    @Volatile
    private var activeSessionSeq = 0
    @Volatile
    private var recognitionInFlight = false
    @Volatile
    private var activeSpeechHeardInSession = false
    @Volatile
    private var oneShotActive = false
    @Volatile
    private var awaitingDictation = false

    private var vadThread: Thread? = null
    @Volatile
    private var activeAudioRecord: AudioRecord? = null

    private var pendingRestartRunnable: Runnable? = null
    private var watchdogRunnable: Runnable? = null
    private var modeMonitorRunnable: Runnable? = null
    private var playbackCallback: Any? = null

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
        val continuousActive = shouldRun &&
            !isPausedForExternalMic.get() &&
            (currentMode != ListenMode.STOPPED || vadRunning.get() || recognizer != null || _state.value.isListeningWake)
        return continuousActive || oneShotActive
    }

    fun setVoiceWakeMode(mode: VoiceWakeMode) {
        if (currentVoiceMode == mode) return
        currentVoiceMode = mode
        consecutiveHardErrors = 0
        errorBackoffUntilMs = 0L
        _state.value = _state.value.copy(voiceMode = mode)
        runOnMainSyncOrPost {
            if (shouldRun && hasRecordPermission() && !isPausedForExternalMic.get()) {
                evaluateListenMode()
            } else {
                _state.value = _state.value.copy(
                    statusBadge = defaultStatusBadge()
                )
            }
        }
    }

    fun setVoiceReplyTtsEnabled(enabled: Boolean) {
        voiceReplyTtsEnabled = enabled
        if (!enabled) {
            voiceTts.stop()
        }
    }

    fun speakCommandAck() {
        if (!voiceReplyTtsEnabled || isAudioCallOrRecordingBusy()) return
        vadCooldownUntilMs = max(vadCooldownUntilMs, System.currentTimeMillis() + 1_350L)
        voiceTts.speakCommandAlright()
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        if (shouldRun == enabled) {
            if (!enabled) return
            if (isCurrentlyActive() || !hasRecordPermission() || isPausedForExternalMic.get()) {
                return
            }
        }

        shouldRun = enabled
        consecutiveHardErrors = 0
        errorBackoffUntilMs = 0L
        if (!enabled && !oneShotActive) {
            awaitingDictation = false
            awaitingCommandUntilMs = 0L
        }
        _state.value = _state.value.copy(
            wakeWordEnabled = enabled,
            voiceMode = currentVoiceMode,
            isListeningWake = false,
            isAwaitingCommand = false,
            isMediaStandby = false,
            isAwaitingDictation = awaitingDictation,
            statusBadge = if (enabled) defaultStatusBadge() else ""
        )

        runOnMainSyncOrPost {
            cancelScheduledRunnables()
            if (enabled && hasRecordPermission() && !isPausedForExternalMic.get()) {
                if (isMediaPlayingExternallyOrLocally()) {
                    lastMediaActiveAtMs = System.currentTimeMillis()
                }
                registerMediaPlaybackMonitor()
                scheduleModeMonitor()
                evaluateListenMode()
            } else {
                unregisterMediaPlaybackMonitor()
                if (!oneShotActive) {
                    stopAllCaptureInternal()
                }
            }
        }
    }

    /**
     * Triggers an immediate single-shot command listener (works in ALL modes, including
     * SMART_MEDIA_SAFE during YouTube/music playback via long-pressing the floating bubble).
     */
    fun triggerOneShotCommand(dictationMode: Boolean = false) {
        if (!hasRecordPermission()) {
            _state.value = _state.value.copy(
                statusBadge = "Izin mikrofon diperlukan untuk bicara ke Syrion"
            )
            return
        }
        if (isAudioCallOrRecordingBusy()) {
            _state.value = _state.value.copy(
                statusBadge = "Mikrofon sedang dipakai panggilan"
            )
            return
        }

        runOnMainSyncOrPost {
            isPausedForExternalMic.set(false)
            cancelScheduledRunnables()
            voiceTts.stop()
            wakeTtsPendingForFollowUp = false
            stopPassiveVadLoop()
            stopRecognizerInternal()
            recognitionInFlight = false
            consecutiveHardErrors = 0
            errorBackoffUntilMs = 0L

            oneShotActive = true
            awaitingDictation = dictationMode
            val now = System.currentTimeMillis()
            awaitingCommandUntilMs = now + 12_000L
            wakeChimePlayedForWindow = true
            currentMode = ListenMode.ONE_SHOT_STT

            if (!isMediaPlayingExternallyOrLocally()) {
                playWakeChimeAndHaptic(soundAllowed = true)
            } else {
                playWakeChimeAndHaptic(soundAllowed = false)
            }

            _state.value = _state.value.copy(
                isListeningWake = false,
                isAwaitingCommand = true,
                isOneShotActive = true,
                isMediaStandby = false,
                isAwaitingDictation = dictationMode,
                statusBadge = if (dictationMode) {
                    "Siap mengetik! Ucapkan pesanmu..."
                } else {
                    "Syrion mendengarkan perintahmu..."
                }
            )
            startRecognitionSession()
        }
    }

    /**
     * Called when user says "Hello Syrion, ketikkan ini" without trailing text yet.
     */
    fun enterDictationAwaitMode() {
        triggerOneShotCommand(dictationMode = true)
    }

    fun pauseForExternalMic() {
        isPausedForExternalMic.set(true)
        oneShotActive = false
        awaitingDictation = false
        stopPassiveVadLoop()
        runOnMainSyncOrPost {
            cancelScheduledRunnables()
            stopRecognizerInternal()
            recognitionInFlight = false
            currentMode = ListenMode.STOPPED
            _state.value = _state.value.copy(
                isListeningWake = false,
                isAwaitingCommand = false,
                isOneShotActive = false,
                isAwaitingDictation = false
            )
        }
    }

    fun resumeAfterExternalMic() {
        isPausedForExternalMic.set(false)
        vadCooldownUntilMs = System.currentTimeMillis() + 650L
        mainHandler.post {
            if (shouldRun && hasRecordPermission() && !isPausedForExternalMic.get()) {
                registerMediaPlaybackMonitor()
                scheduleModeMonitor()
                evaluateListenMode()
            }
        }
    }

    private fun defaultStatusBadge(): String = when {
        !shouldRun -> ""
        currentVoiceMode == VoiceWakeMode.ALWAYS_HANDS_FREE ->
            "Hands-Free \"Hello Syrion\" aktif"
        else ->
            "Auto-detect \"Hello Syrion\" aktif (Tahan Bubble untuk bicara)"
    }

    private fun runOnMainSyncOrPost(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun cancelScheduledRunnables() {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
        modeMonitorRunnable?.let { mainHandler.removeCallbacks(it) }
        modeMonitorRunnable = null
    }

    private fun stopAllCaptureInternal() {
        currentMode = ListenMode.STOPPED
        oneShotActive = false
        awaitingDictation = false
        stopPassiveVadLoop()
        stopRecognizerInternal()
        recognitionInFlight = false
        awaitingCommandUntilMs = 0L
        wakeChimePlayedForWindow = false
        _state.value = _state.value.copy(
            isListeningWake = false,
            isAwaitingCommand = false,
            isMediaStandby = false,
            isOneShotActive = false,
            isAwaitingDictation = false,
            statusBadge = if (shouldRun) defaultStatusBadge() else ""
        )
    }

    private fun registerMediaPlaybackMonitor() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || playbackCallback != null) return
        val am = audioManager ?: return
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                val hasActiveMedia = configs?.any { cfg ->
                    val usage = cfg.audioAttributes?.usage ?: return@any false
                    usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
                } == true
                if (hasActiveMedia) {
                    lastMediaActiveAtMs = System.currentTimeMillis()
                }
                mainHandler.post {
                    if (shouldRun && !isPausedForExternalMic.get() && !oneShotActive) {
                        evaluateListenMode()
                    }
                }
            }
        }
        runCatching {
            am.registerAudioPlaybackCallback(cb, mainHandler)
            playbackCallback = cb
        }
    }

    private fun unregisterMediaPlaybackMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val cb = playbackCallback as? AudioManager.AudioPlaybackCallback ?: return
            playbackCallback = null
            runCatching { audioManager?.unregisterAudioPlaybackCallback(cb) }
        }
    }

    private fun scheduleModeMonitor() {
        modeMonitorRunnable?.let { mainHandler.removeCallbacks(it) }
        val task = object : Runnable {
            override fun run() {
                if (!shouldRun || isPausedForExternalMic.get()) return
                if (!oneShotActive) {
                    evaluateListenMode()
                }
                mainHandler.postDelayed(this, 360L)
            }
        }
        modeMonitorRunnable = task
        mainHandler.postDelayed(task, 360L)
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
                usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
            }
        }
        return false
    }

    private fun isMediaBusyWithHysteresis(): Boolean {
        val now = System.currentTimeMillis()
        if (isMediaPlayingExternallyOrLocally()) {
            lastMediaActiveAtMs = now
            return true
        }
        return (now - lastMediaActiveAtMs) < MEDIA_QUIET_HOLD_MS
    }

    private fun isUserActivelySpeakingOrAwaiting(): Boolean {
        return oneShotActive || System.currentTimeMillis() < awaitingCommandUntilMs || activeSpeechHeardInSession
    }

    private fun evaluateListenMode() {
        if (oneShotActive) return

        if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) {
            stopAllCaptureInternal()
            return
        }
        if (isAudioCallOrRecordingBusy()) {
            if (currentMode != ListenMode.STOPPED) {
                stopPassiveVadLoop()
                stopRecognizerInternal()
                recognitionInFlight = false
                currentMode = ListenMode.STOPPED
            }
            _state.value = _state.value.copy(
                isListeningWake = false,
                isMediaStandby = true,
                statusBadge = "Panggilan aktif · Mic Syrion jeda otomatis"
            )
            return
        }

        if (System.currentTimeMillis() < errorBackoffUntilMs) {
            return
        }

        val mediaBusy = isMediaBusyWithHysteresis()
        if (mediaBusy) {
            // Mode 1: Smart Media-Safe (default) -> Clean standby when video/music plays so video NEVER pauses or crashes
            if (currentVoiceMode == VoiceWakeMode.SMART_MEDIA_SAFE) {
                if (!isUserActivelySpeakingOrAwaiting()) {
                    pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
                    pendingRestartRunnable = null
                    stopPassiveVadLoop()
                    if (recognitionInFlight || recognizer != null) {
                        stopRecognizerInternal()
                        recognitionInFlight = false
                    }
                    currentMode = ListenMode.STOPPED
                    _state.value = _state.value.copy(
                        isListeningWake = false,
                        isAwaitingCommand = false,
                        isMediaStandby = true,
                        statusBadge = "Mode Video Aman · Tahan Bubble untuk bicara"
                    )
                }
                return
            }

            // Mode 3: ALWAYS_HANDS_FREE -> Safe serialized AudioRecord VAD (no pipe crash)
            if (currentMode == ListenMode.DIRECT_STT) {
                if (!isUserActivelySpeakingOrAwaiting()) {
                    pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
                    pendingRestartRunnable = null
                    stopRecognizerInternal()
                    recognitionInFlight = false
                    currentMode = ListenMode.PASSIVE_VAD
                    startPassiveVadLoop()
                }
            } else if (currentMode != ListenMode.PASSIVE_VAD && !recognitionInFlight) {
                currentMode = ListenMode.PASSIVE_VAD
                startPassiveVadLoop()
            } else if (currentMode == ListenMode.PASSIVE_VAD && !vadRunning.get() && !recognitionInFlight) {
                startPassiveVadLoop()
            }
        } else {
            // Quiet / idle environment: Direct active STT responds immediately
            if (currentMode == ListenMode.PASSIVE_VAD) {
                if (!recognitionInFlight && !isUserActivelySpeakingOrAwaiting()) {
                    stopPassiveVadLoop()
                    currentMode = ListenMode.DIRECT_STT
                    scheduleDirectRecognition(60L)
                }
            } else if (currentMode != ListenMode.DIRECT_STT) {
                currentMode = ListenMode.DIRECT_STT
                _state.value = _state.value.copy(
                    isMediaStandby = false,
                    statusBadge = defaultStatusBadge()
                )
                if (!recognitionInFlight) {
                    scheduleDirectRecognition(40L)
                }
            } else if (!recognitionInFlight && pendingRestartRunnable == null && recognizer == null) {
                scheduleDirectRecognition(100L)
            }
        }
    }

    private fun scheduleDirectRecognition(delayMs: Long) {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        val task = Runnable {
            pendingRestartRunnable = null
            if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) return@Runnable
            if (isAudioCallOrRecordingBusy()) return@Runnable
            if (voiceTts.isSpeakingNow) {
                scheduleDirectRecognition(400L)
                return@Runnable
            }
            if (isMediaBusyWithHysteresis() && !isUserActivelySpeakingOrAwaiting()) {
                evaluateListenMode()
                return@Runnable
            }
            if (currentMode == ListenMode.DIRECT_STT && !recognitionInFlight) {
                startRecognitionSession()
            }
        }
        pendingRestartRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    @SuppressLint("MissingPermission")
    private fun openBestAudioRecord(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            VAD_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val bufferSize = max(minBuf, VAD_FRAME_SAMPLES * 8)

        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (src in sources) {
            val candidate = runCatching {
                AudioRecord(
                    src,
                    VAD_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            } else {
                runCatching { candidate?.release() }
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun startPassiveVadLoop() {
        if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) return
        if (currentVoiceMode != VoiceWakeMode.ALWAYS_HANDS_FREE) return
        if (vadRunning.getAndSet(true)) return

        _state.value = _state.value.copy(
            isListeningWake = false,
            isMediaStandby = false,
            statusBadge = if (System.currentTimeMillis() < awaitingCommandUntilMs) {
                "Syrion aktif · Katakan perintahmu..."
            } else {
                "Hands-Free VAD siap saat video diputar"
            }
        )

        val thread = Thread {
            var localRecord: AudioRecord? = null
            try {
                synchronized(vadLock) {
                    localRecord = openBestAudioRecord()
                    activeAudioRecord = localRecord
                    runCatching { localRecord?.startRecording() }.onFailure {
                        runCatching { localRecord?.release() }
                        localRecord = null
                        activeAudioRecord = null
                    }
                }
                if (localRecord == null) return@Thread

                val pcm = ShortArray(VAD_FRAME_SAMPLES)
                var noiseFloorRms = 220.0
                var consecutiveVoiceFrames = 0

                while (vadRunning.get() && shouldRun && !isPausedForExternalMic.get() &&
                    currentMode == ListenMode.PASSIVE_VAD && currentVoiceMode == VoiceWakeMode.ALWAYS_HANDS_FREE
                ) {
                    val rec = synchronized(vadLock) { activeAudioRecord }
                    if (rec == null || recognitionInFlight || isAudioCallOrRecordingBusy()) {
                        consecutiveVoiceFrames = 0
                        Thread.sleep(90L)
                        continue
                    }

                    val read = runCatching { rec.read(pcm, 0, pcm.size) }.getOrDefault(-1)
                    if (read <= 0) {
                        if (!vadRunning.get()) break
                        Thread.sleep(45L)
                        continue
                    }

                    val now = System.currentTimeMillis()
                    if (now < vadCooldownUntilMs) {
                        consecutiveVoiceFrames = 0
                        continue
                    }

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

                    val requiredRms = if (isMediaBusy) {
                        max(520.0, noiseFloorRms * 2.45)
                    } else {
                        max(260.0, noiseFloorRms * 2.10)
                    }
                    val strongPeakRms = if (isMediaBusy) {
                        max(900.0, noiseFloorRms * 3.1)
                    } else {
                        max(480.0, noiseFloorRms * 2.8)
                    }
                    val requiredFrames = when {
                        rms >= strongPeakRms -> 2
                        isMediaBusy -> 3
                        else -> 2
                    }
                    val isSpeechBand = (zcr in 0.015..0.46) || (rms >= requiredRms * 1.45)

                    if (rms >= requiredRms && isSpeechBand) {
                        consecutiveVoiceFrames++
                        if (consecutiveVoiceFrames >= requiredFrames) {
                            consecutiveVoiceFrames = 0
                            triggerSerializedVadHandoff()
                            noiseFloorRms = 260.0
                        }
                    } else {
                        consecutiveVoiceFrames = 0
                        val alpha = if (rms < noiseFloorRms) 0.16 else 0.05
                        noiseFloorRms = ((1.0 - alpha) * noiseFloorRms + alpha * rms).coerceIn(100.0, 1600.0)
                    }
                }
            } catch (_: InterruptedException) {
                // Clean loop shutdown
            } catch (e: Throwable) {
                Log.w(VOICE_TAG, "VAD loop stopped", e)
            } finally {
                synchronized(vadLock) {
                    val toClose = activeAudioRecord
                    activeAudioRecord = null
                    runCatching { toClose?.stop() }
                    runCatching { toClose?.release() }
                }
                vadRunning.set(false)
            }
        }.apply {
            name = "SyrionWakeVadThread"
            isDaemon = true
        }
        vadThread = thread
        thread.start()
    }

    /**
     * Releases hardware AudioRecord completely BEFORE starting SpeechRecognizer so the mic
     * HAL and binder never collide or force close.
     */
    @SuppressLint("MissingPermission")
    private fun triggerSerializedVadHandoff() {
        synchronized(vadLock) {
            val rec = activeAudioRecord
            activeAudioRecord = null
            runCatching { rec?.stop() }
            runCatching { rec?.release() }
        }
        recognitionInFlight = true
        mainHandler.post {
            if (shouldRun && !isPausedForExternalMic.get() && currentMode == ListenMode.PASSIVE_VAD) {
                startRecognitionSession()
            } else {
                recognitionInFlight = false
            }
        }
        waitForRecognitionToSettle()
        vadCooldownUntilMs = max(vadCooldownUntilMs, System.currentTimeMillis() + 350L)

        if (vadRunning.get() && shouldRun && !isPausedForExternalMic.get() &&
            currentMode == ListenMode.PASSIVE_VAD && currentVoiceMode == VoiceWakeMode.ALWAYS_HANDS_FREE
        ) {
            synchronized(vadLock) {
                if (activeAudioRecord == null && vadRunning.get()) {
                    val fresh = openBestAudioRecord()
                    if (fresh != null) {
                        val started = runCatching {
                            fresh.startRecording()
                            true
                        }.getOrDefault(false)
                        if (started) {
                            activeAudioRecord = fresh
                        } else {
                            runCatching { fresh.release() }
                        }
                    }
                }
            }
        }
    }

    private fun waitForRecognitionToSettle() {
        val started = SystemClock.elapsedRealtime()
        while (recognitionInFlight && vadRunning.get() && shouldRun && !isPausedForExternalMic.get()) {
            if (SystemClock.elapsedRealtime() - started > 11_000L) {
                mainHandler.post {
                    if (recognitionInFlight) {
                        finishRecognitionShot(continueFollowUp = false, wasCommandDispatched = false, restartDelayMs = 260L)
                    }
                }
                break
            }
            Thread.sleep(60L)
        }
    }

    private fun stopPassiveVadLoop() {
        vadRunning.set(false)
        val rec = activeAudioRecord
        activeAudioRecord = null
        runCatching { rec?.stop() }
        val t = vadThread
        vadThread = null
        if (t != null && t !== Thread.currentThread()) {
            t.interrupt()
            runCatching { t.join(350L) }
        }
    }

    private fun startRecognitionSession() {
        val canStartForOneShot = oneShotActive && !isPausedForExternalMic.get() && hasRecordPermission()
        val canStartForContinuous = shouldRun && !isPausedForExternalMic.get() && hasRecordPermission()
        if (!canStartForOneShot && !canStartForContinuous) {
            recognitionInFlight = false
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            recognitionInFlight = false
            oneShotActive = false
            awaitingDictation = false
            _state.value = _state.value.copy(
                isListeningWake = false,
                isAwaitingCommand = false,
                isOneShotActive = false,
                isAwaitingDictation = false,
                statusBadge = "SpeechRecognizer tidak tersedia di perangkat"
            )
            return
        }

        stopRecognizerInternal()

        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        if (rec == null) {
            recognitionInFlight = false
            consecutiveHardErrors++
            val backoff = computeErrorBackoffDelay()
            _state.value = _state.value.copy(
                isListeningWake = false,
                isOneShotActive = false,
                statusBadge = "Layanan suara sedang sibuk, mencoba lagi..."
            )
            oneShotActive = false
            awaitingDictation = false
            if (currentMode == ListenMode.DIRECT_STT && consecutiveHardErrors < 6) {
                scheduleDirectRecognition(backoff)
            }
            return
        }

        recognitionInFlight = true
        activeSpeechHeardInSession = false
        val sessionId = ++activeSessionSeq
        var partialWakeMatched = false
        var partialTrailingCommand = ""
        var commandDispatchedInSession = false

        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionId != activeSessionSeq) return
                consecutiveHardErrors = 0
                errorBackoffUntilMs = 0L
                val awaiting = oneShotActive || System.currentTimeMillis() < awaitingCommandUntilMs
                _state.value = _state.value.copy(
                    isListeningWake = true,
                    isAwaitingCommand = awaiting,
                    isMediaStandby = false,
                    isOneShotActive = oneShotActive,
                    isAwaitingDictation = awaitingDictation,
                    statusBadge = when {
                        awaitingDictation -> "Katakan teks yang ingin diketik..."
                        awaiting -> "Syrion aktif · Katakan perintahmu..."
                        else -> "Mendengarkan \"Hello Syrion\"..."
                    }
                )
            }

            override fun onBeginningOfSpeech() {
                if (sessionId != activeSessionSeq) return
                activeSpeechHeardInSession = true
            }

            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (sessionId != activeSessionSeq) return

                // Recover partial wake detections even when final drops into NO_MATCH/TIMEOUT
                if (partialWakeMatched) {
                    if (partialTrailingCommand.isNotBlank()) {
                        if (!wakeChimePlayedForWindow) playWakeChimeAndHaptic(soundAllowed = true)
                        wakeChimePlayedForWindow = false
                        awaitingCommandUntilMs = 0L
                        dispatchCommand(partialTrailingCommand)
                        finishRecognitionShot(continueFollowUp = false, wasCommandDispatched = true, restartDelayMs = 260L)
                        return
                    } else {
                        if (!wakeChimePlayedForWindow) {
                            playWakeChimeAndHaptic(soundAllowed = !voiceReplyTtsEnabled)
                            wakeChimePlayedForWindow = true
                            wakeTtsPendingForFollowUp = voiceReplyTtsEnabled
                        }
                        awaitingCommandUntilMs = System.currentTimeMillis() + 10_000L
                        _state.value = _state.value.copy(
                            isAwaitingCommand = true,
                            statusBadge = if (voiceReplyTtsEnabled) {
                                "Ready! Katakan perintahmu..."
                            } else {
                                "Syrion aktif! Katakan perintahmu..."
                            }
                        )
                        finishRecognitionShot(continueFollowUp = true, wasCommandDispatched = false, restartDelayMs = 260L)
                        return
                    }
                }

                val isHardMicOrBinderError = error == SpeechRecognizer.ERROR_AUDIO ||
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_CLIENT ||
                    error == 12 || error == 13

                if (isHardMicOrBinderError) {
                    consecutiveHardErrors++
                } else if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    consecutiveHardErrors = 0
                }

                if (oneShotActive) {
                    // One-shot failed or timed out -> reset cleanly without crashing or looping
                    oneShotActive = false
                    awaitingDictation = false
                    awaitingCommandUntilMs = 0L
                    _state.value = _state.value.copy(
                        isAwaitingCommand = false,
                        isOneShotActive = false,
                        isAwaitingDictation = false,
                        statusBadge = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Suara belum terdengar. Ketuk lagi untuk bicara."
                            SpeechRecognizer.ERROR_AUDIO -> "Mikrofon sedang dipakai app lain."
                            else -> defaultStatusBadge()
                        }
                    )
                    finishRecognitionShot(continueFollowUp = false, wasCommandDispatched = false, restartDelayMs = 450L)
                    return
                }

                val restartDelay = when {
                    isHardMicOrBinderError -> computeErrorBackoffDelay()
                    error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 180L
                    error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 1_600L
                    else -> 450L
                }

                if (consecutiveHardErrors >= 6) {
                    errorBackoffUntilMs = System.currentTimeMillis() + 8_000L
                    _state.value = _state.value.copy(
                        isListeningWake = false,
                        isAwaitingCommand = false,
                        statusBadge = "Mikrofon sibuk · Jeda sebentar, atau ketuk Bubble"
                    )
                }

                finishRecognitionShot(
                    continueFollowUp = System.currentTimeMillis() < awaitingCommandUntilMs,
                    wasCommandDispatched = false,
                    restartDelayMs = restartDelay
                )
            }

            override fun onResults(results: Bundle?) {
                if (sessionId != activeSessionSeq) return
                consecutiveHardErrors = 0
                errorBackoffUntilMs = 0L
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                var needFollowUp = false
                if (matches.isNotEmpty()) {
                    val outcome = handleTranscriptCandidates(matches, isFinal = true)
                    needFollowUp = outcome.needFollowUp
                    commandDispatchedInSession = outcome.dispatched
                } else if (partialWakeMatched) {
                    if (partialTrailingCommand.isNotBlank()) {
                        playWakeChimeAndHaptic(soundAllowed = !voiceReplyTtsEnabled)
                        awaitingCommandUntilMs = 0L
                        dispatchCommand(partialTrailingCommand)
                        commandDispatchedInSession = true
                    } else {
                        if (!wakeChimePlayedForWindow) {
                            playWakeChimeAndHaptic(soundAllowed = !voiceReplyTtsEnabled)
                            wakeChimePlayedForWindow = true
                            wakeTtsPendingForFollowUp = voiceReplyTtsEnabled
                        }
                        awaitingCommandUntilMs = System.currentTimeMillis() + 10_000L
                        _state.value = _state.value.copy(
                            isAwaitingCommand = true,
                            statusBadge = if (voiceReplyTtsEnabled) {
                                "Ready! Katakan perintahmu..."
                            } else {
                                "Syrion aktif! Katakan perintahmu..."
                            }
                        )
                        needFollowUp = true
                    }
                }
                finishRecognitionShot(
                    continueFollowUp = needFollowUp,
                    wasCommandDispatched = commandDispatchedInSession,
                    restartDelayMs = if (commandDispatchedInSession && voiceReplyTtsEnabled) 1_100L else 160L
                )
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                if (matches.isEmpty()) return
                activeSpeechHeardInSession = true
                for (candidate in matches) {
                    val wake = VoiceCommandParser.parseWakeWordTrigger(candidate)
                    if (wake.triggered) {
                        partialWakeMatched = true
                        if (wake.trailingCommand.isNotBlank()) {
                            partialTrailingCommand = wake.trailingCommand
                        }
                        break
                    }
                }
                handleTranscriptCandidates(matches, isFinal = false)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val awaiting = oneShotActive || System.currentTimeMillis() < awaitingCommandUntilMs
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                if (awaiting) 2600L else 4200L
            )
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1450L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1150L)
        }

        scheduleSessionWatchdog(sessionId, timeoutMs = if (awaiting) 11_000L else 8_500L)

        runCatching {
            rec.startListening(intent)
        }.onFailure { e ->
            Log.w(VOICE_TAG, "startListening failed", e)
            consecutiveHardErrors++
            oneShotActive = false
            awaitingDictation = false
            finishRecognitionShot(continueFollowUp = false, wasCommandDispatched = false, restartDelayMs = computeErrorBackoffDelay())
        }
    }

    private fun computeErrorBackoffDelay(): Long {
        return when (consecutiveHardErrors) {
            0, 1 -> 550L
            2 -> 1_300L
            3 -> 2_600L
            4 -> 4_500L
            else -> 7_500L
        }
    }

    private fun scheduleSessionWatchdog(sessionId: Int, timeoutMs: Long) {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        val wd = Runnable {
            if (sessionId == activeSessionSeq && recognitionInFlight) {
                Log.w(VOICE_TAG, "SpeechRecognizer watchdog timeout reached; resetting session")
                oneShotActive = false
                awaitingDictation = false
                finishRecognitionShot(continueFollowUp = false, wasCommandDispatched = false, restartDelayMs = 260L)
            }
        }
        watchdogRunnable = wd
        mainHandler.postDelayed(wd, timeoutMs)
    }

    private fun finishRecognitionShot(
        continueFollowUp: Boolean,
        wasCommandDispatched: Boolean,
        restartDelayMs: Long
    ) {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
        stopRecognizerInternal()
        activeSpeechHeardInSession = false

        val awaiting = System.currentTimeMillis() < awaitingCommandUntilMs
        if (continueFollowUp && !isPausedForExternalMic.get() && awaiting && (shouldRun || oneShotActive)) {
            pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
            val startFollowUpSession = {
                val followUpTask = Runnable {
                    pendingRestartRunnable = null
                    if (!isPausedForExternalMic.get() && !isAudioCallOrRecordingBusy() && (shouldRun || oneShotActive)) {
                        awaitingCommandUntilMs = System.currentTimeMillis() + 10_000L
                        startRecognitionSession()
                    } else {
                        recognitionInFlight = false
                        oneShotActive = false
                        awaitingDictation = false
                    }
                }
                pendingRestartRunnable = followUpTask
                mainHandler.postDelayed(followUpTask, 140L)
                Unit
            }

            if (wakeTtsPendingForFollowUp && voiceReplyTtsEnabled && !isAudioCallOrRecordingBusy()) {
                wakeTtsPendingForFollowUp = false
                voiceTts.speakWakeReady {
                    startFollowUpSession()
                }
            } else {
                wakeTtsPendingForFollowUp = false
                val followUpTask = Runnable {
                    pendingRestartRunnable = null
                    if (!isPausedForExternalMic.get() && !isAudioCallOrRecordingBusy() && (shouldRun || oneShotActive)) {
                        startRecognitionSession()
                    } else {
                        recognitionInFlight = false
                        oneShotActive = false
                        awaitingDictation = false
                    }
                }
                pendingRestartRunnable = followUpTask
                mainHandler.postDelayed(followUpTask, 280L)
            }
            return
        }
        wakeTtsPendingForFollowUp = false

        oneShotActive = false
        awaitingDictation = false
        vadCooldownUntilMs = System.currentTimeMillis() + if (wasCommandDispatched) 950L else 220L
        recognitionInFlight = false

        if (!shouldRun || isPausedForExternalMic.get()) {
            currentMode = ListenMode.STOPPED
            _state.value = _state.value.copy(
                isListeningWake = false,
                isAwaitingCommand = false,
                isOneShotActive = false,
                isAwaitingDictation = false,
                isMediaStandby = false,
                statusBadge = ""
            )
            return
        }

        if (currentMode == ListenMode.ONE_SHOT_STT) {
            currentMode = ListenMode.STOPPED
        }

        val mediaBusy = isMediaBusyWithHysteresis()
        if (currentVoiceMode == VoiceWakeMode.SMART_MEDIA_SAFE && mediaBusy) {
            currentMode = ListenMode.STOPPED
            _state.value = _state.value.copy(
                isListeningWake = false,
                isAwaitingCommand = awaiting,
                isOneShotActive = false,
                isAwaitingDictation = false,
                isMediaStandby = true,
                statusBadge = "Mode Video Aman · Tahan Bubble untuk bicara"
            )
            return
        }

        _state.value = _state.value.copy(
            isListeningWake = false,
            isAwaitingCommand = awaiting,
            isOneShotActive = false,
            isAwaitingDictation = false,
            isMediaStandby = false,
            statusBadge = if (awaiting) "Syrion aktif · Katakan perintahmu..." else defaultStatusBadge()
        )

        if (currentMode == ListenMode.DIRECT_STT || currentMode == ListenMode.STOPPED) {
            if (mediaBusy && currentVoiceMode == VoiceWakeMode.ALWAYS_HANDS_FREE) {
                evaluateListenMode()
            } else if (!mediaBusy) {
                currentMode = ListenMode.DIRECT_STT
                scheduleDirectRecognition(restartDelayMs)
            }
        }
    }

    private data class CandidateOutcome(
        val needFollowUp: Boolean,
        val dispatched: Boolean
    )

    private fun handleTranscriptCandidates(candidates: List<String>, isFinal: Boolean): CandidateOutcome {
        val cleanedCandidates = candidates.map { it.trim() }.filter { it.isNotBlank() }
        if (cleanedCandidates.isEmpty()) return CandidateOutcome(needFollowUp = false, dispatched = false)

        if (!awaitingDictation) {
            for (candidate in cleanedCandidates) {
                val wake = VoiceCommandParser.parseWakeWordTrigger(candidate)
                if (wake.triggered) {
                    return handleTriggeredWake(candidate, wake, isFinal)
                }
            }
        }

        val primary = cleanedCandidates.first()
        val now = System.currentTimeMillis()
        if (oneShotActive || now < awaitingCommandUntilMs) {
            if (isFinal) {
                val wasDictating = awaitingDictation
                awaitingDictation = false
                oneShotActive = false
                awaitingCommandUntilMs = 0L
                val finalCommand = if (wasDictating) {
                    val alreadyHasVerb = Regex(
                        """^(?:ketik(?:k?an|in)?|tulis(?:kan)?|type)\s+""",
                        RegexOption.IGNORE_CASE
                    ).containsMatchIn(primary)
                    if (alreadyHasVerb) primary else "ketikkan $primary"
                } else {
                    primary
                }
                dispatchCommand(finalCommand)
                return CandidateOutcome(needFollowUp = false, dispatched = true)
            } else {
                awaitingCommandUntilMs = now + 8_500L
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = primary,
                    statusBadge = if (awaitingDictation) {
                        "Mengetik: \"$primary\""
                    } else {
                        "Mendengarkan: \"$primary\""
                    }
                )
            }
        }
        return CandidateOutcome(needFollowUp = false, dispatched = false)
    }

    private fun handleTriggeredWake(fullText: String, wake: WakeParseResult, isFinal: Boolean): CandidateOutcome {
        val now = System.currentTimeMillis()
        if (now >= awaitingCommandUntilMs) {
            wakeChimePlayedForWindow = false
        }

        return if (wake.trailingCommand.isBlank()) {
            if (isFinal) {
                if (!wakeChimePlayedForWindow) {
                    playWakeChimeAndHaptic(soundAllowed = !voiceReplyTtsEnabled)
                    wakeChimePlayedForWindow = true
                    wakeTtsPendingForFollowUp = voiceReplyTtsEnabled
                }
                awaitingCommandUntilMs = now + 10_000L
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = fullText,
                    statusBadge = if (voiceReplyTtsEnabled) {
                        "Ready! Katakan perintahmu..."
                    } else {
                        "Syrion aktif! Katakan perintahmu..."
                    }
                )
                CandidateOutcome(needFollowUp = true, dispatched = false)
            } else {
                awaitingCommandUntilMs = now + 10_000L
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = fullText,
                    statusBadge = "Terdeteksi \"Hello Syrion\"..."
                )
                CandidateOutcome(needFollowUp = false, dispatched = false)
            }
        } else if (isFinal) {
            if (!wakeChimePlayedForWindow) {
                playWakeChimeAndHaptic(soundAllowed = !voiceReplyTtsEnabled)
            }
            wakeChimePlayedForWindow = false
            awaitingCommandUntilMs = 0L
            oneShotActive = false
            dispatchCommand(wake.trailingCommand)
            CandidateOutcome(needFollowUp = false, dispatched = true)
        } else {
            awaitingCommandUntilMs = now + 10_000L
            _state.value = _state.value.copy(
                isAwaitingCommand = true,
                lastHeardText = wake.trailingCommand,
                statusBadge = "Mendengarkan: \"${wake.trailingCommand}\""
            )
            CandidateOutcome(needFollowUp = false, dispatched = false)
        }
    }

    private fun dispatchCommand(command: String) {
        val clean = command.trim()
        if (clean.length < 2) return
        val now = System.currentTimeMillis()
        if (clean.equals(lastCommandText, ignoreCase = true) && now - lastCommandAtMs < 2500L) {
            return
        }
        wakeChimePlayedForWindow = false
        lastCommandText = clean
        lastCommandAtMs = now
        _state.value = _state.value.copy(
            isAwaitingCommand = false,
            isOneShotActive = false,
            isAwaitingDictation = false,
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

    private fun playWakeChimeAndHaptic(soundAllowed: Boolean) {
        if (soundAllowed) {
            runCatching {
                val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
                tg.startTone(ToneGenerator.TONE_PROP_BEEP, 130)
                mainHandler.postDelayed({ runCatching { tg.release() } }, 220L)
            }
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
        oneShotActive = false
        awaitingDictation = false
        wakeTtsPendingForFollowUp = false
        voiceTts.shutdown()
        unregisterMediaPlaybackMonitor()
        stopPassiveVadLoop()
        runOnMainSyncOrPost {
            cancelScheduledRunnables()
            stopAllCaptureInternal()
        }
    }

    companion object {
        internal fun copyRingTailToPcmLeBytes(
            ring: ShortArray,
            writeIdx: Int,
            sampleCount: Int
        ): ByteArray {
            if (sampleCount <= 0 || ring.isEmpty()) return ByteArray(0)
            val count = sampleCount.coerceAtMost(ring.size)
            val start = (writeIdx - count + ring.size) % ring.size
            val bb = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) {
                bb.putShort(ring[(start + i) % ring.size])
            }
            return bb.array()
        }
    }
}

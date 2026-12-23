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
import android.os.ParcelFileDescriptor
import android.os.SystemClock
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.sqrt

private const val VOICE_TAG = "SyrionVoiceAssistant"
private const val MEDIA_QUIET_HOLD_MS = 2_200L
private const val VAD_SAMPLE_RATE = 16_000
private const val VAD_FRAME_SAMPLES = 640 // 40ms @ 16kHz
private const val RING_BUFFER_SAMPLES = 22_400 // 1.4 seconds pre-roll
private const val PIPE_PRE_ROLL_SAMPLES = 19_200 // 1.2 seconds pre-roll sent to STT

data class VoiceAssistantUiState(
    val wakeWordEnabled: Boolean = false,
    val isListeningWake: Boolean = false,
    val isAwaitingCommand: Boolean = false,
    val lastHeardText: String = "",
    val statusBadge: String = ""
)

/**
 * Dual-mode "Hai Syrion" / "Hello Syrion" wake-word & command listener:
 *
 * 1) Direct Active SpeechRecognizer mode whenever NO media/video is playing:
 *    - Instant, zero-clipping wake detection just like always-on STT.
 *    - Automatically yields the millisecond any media/video playback starts (`AudioPlaybackCallback` + hysteresis)
 *      so YouTube, Reels, TikTok, or Browser videos NEVER get paused-paused by AudioFocus grabs.
 *
 * 2) Zero-Focus Passive AudioRecord VAD mode whenever media/video IS playing:
 *    - Holds NO AudioFocus so active videos play smoothly without stuttering.
 *    - Keeps a 1.4s circular PCM ring buffer. When the user speaks near the mic, streams `[pre-roll + live PCM]`
 *      via `EXTRA_AUDIO_SOURCE` (API 33+, with automatic hardware-mic fallback if unsupported) so `"Hai Syrion"`
 *      is never clipped by STT startup latency.
 */
class SyrionVoiceAssistant(private val appContext: Context) {

    private enum class ListenMode {
        STOPPED,
        DIRECT_STT,
        PASSIVE_VAD
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var recognizer: SpeechRecognizer? = null
    private var awaitingCommandUntilMs: Long = 0L
    private var wakeChimePlayedForWindow: Boolean = false
    private var lastCommandText: String = ""
    private var lastCommandAtMs: Long = 0L
    private var vadCooldownUntilMs: Long = 0L
    private var lastMediaActiveAtMs: Long = 0L

    private val isPausedForExternalMic = AtomicBoolean(false)
    private val vadRunning = AtomicBoolean(false)
    private val pipeStreamActive = AtomicBoolean(false)

    @Volatile
    private var shouldRun = false
    @Volatile
    private var currentMode = ListenMode.STOPPED
    @Volatile
    private var activeSessionSeq = 0
    @Volatile
    private var recognitionInFlight = false
    @Volatile
    private var activeSpeechHeardInSession = false
    @Volatile
    private var activePipedFallbackNeeded = false
    @Volatile
    private var pipeAudioSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    private var vadThread: Thread? = null
    private var pipeWriteFd: ParcelFileDescriptor? = null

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
        return shouldRun &&
            !isPausedForExternalMic.get() &&
            (currentMode != ListenMode.STOPPED || vadRunning.get() || recognizer != null || _state.value.isListeningWake)
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        if (shouldRun == enabled) {
            if (!enabled) return
            if (isCurrentlyActive() || !hasRecordPermission() || isPausedForExternalMic.get()) {
                return
            }
        }

        shouldRun = enabled
        _state.value = _state.value.copy(
            wakeWordEnabled = enabled,
            isListeningWake = false,
            isAwaitingCommand = false,
            statusBadge = if (enabled) "Auto-detect \"Hello Syrion\" aktif" else ""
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
                stopAllCaptureInternal()
            }
        }
    }

    fun pauseForExternalMic() {
        isPausedForExternalMic.set(true)
        stopPassiveVadLoop()
        runOnMainSyncOrPost {
            cancelScheduledRunnables()
            stopRecognizerInternal()
            recognitionInFlight = false
            currentMode = ListenMode.STOPPED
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
        stopPassiveVadLoop()
        stopRecognizerInternal()
        recognitionInFlight = false
        awaitingCommandUntilMs = 0L
        wakeChimePlayedForWindow = false
        _state.value = _state.value.copy(
            isListeningWake = false,
            isAwaitingCommand = false,
            statusBadge = if (shouldRun) _state.value.statusBadge else ""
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
                    if (shouldRun && !isPausedForExternalMic.get()) {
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
                evaluateListenMode()
                mainHandler.postDelayed(this, 320L)
            }
        }
        modeMonitorRunnable = task
        mainHandler.postDelayed(task, 320L)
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
        return System.currentTimeMillis() < awaitingCommandUntilMs || activeSpeechHeardInSession
    }

    private fun evaluateListenMode() {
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
            return
        }

        val mediaBusy = isMediaBusyWithHysteresis()
        if (mediaBusy) {
            if (currentMode == ListenMode.DIRECT_STT) {
                if (!isUserActivelySpeakingOrAwaiting()) {
                    // Media/video just started: yield SpeechRecognizer immediately so video NEVER pauses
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
            if (currentMode == ListenMode.PASSIVE_VAD) {
                if (!recognitionInFlight && !isUserActivelySpeakingOrAwaiting()) {
                    stopPassiveVadLoop()
                    currentMode = ListenMode.DIRECT_STT
                    scheduleDirectRecognition(40L)
                }
            } else if (currentMode != ListenMode.DIRECT_STT) {
                currentMode = ListenMode.DIRECT_STT
                if (!recognitionInFlight) {
                    scheduleDirectRecognition(20L)
                }
            } else if (!recognitionInFlight && pendingRestartRunnable == null && recognizer == null) {
                scheduleDirectRecognition(80L)
            }
        }
    }

    private fun scheduleDirectRecognition(delayMs: Long) {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        val task = Runnable {
            pendingRestartRunnable = null
            if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) return@Runnable
            if (isAudioCallOrRecordingBusy()) return@Runnable
            if (isMediaBusyWithHysteresis() && !isUserActivelySpeakingOrAwaiting()) {
                evaluateListenMode()
                return@Runnable
            }
            if (currentMode == ListenMode.DIRECT_STT && !recognitionInFlight) {
                startRecognitionSession(audioPipeReadFd = null, allowPipeFallback = false)
            }
        }
        pendingRestartRunnable = task
        mainHandler.postDelayed(task, delayMs)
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
            val minBuf = AudioRecord.getMinBufferSize(
                VAD_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                vadRunning.set(false)
                return@Thread
            }
            val bufferSize = max(minBuf, VAD_FRAME_SAMPLES * 8)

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
                            VAD_SAMPLE_RATE,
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

                val pcm = ShortArray(VAD_FRAME_SAMPLES)
                val ring = ShortArray(RING_BUFFER_SAMPLES)
                var ringWriteIdx = 0
                var ringFilled = 0

                var noiseFloorRms = 180.0
                var consecutiveVoiceFrames = 0

                while (vadRunning.get() && shouldRun && !isPausedForExternalMic.get() && currentMode == ListenMode.PASSIVE_VAD) {
                    if (recognitionInFlight || isAudioCallOrRecordingBusy()) {
                        consecutiveVoiceFrames = 0
                        Thread.sleep(100L)
                        continue
                    }

                    val read = activeRecord.read(pcm, 0, pcm.size)
                    if (read <= 0) {
                        Thread.sleep(40L)
                        continue
                    }

                    // Always append frame into circular pre-roll ring buffer
                    for (i in 0 until read) {
                        ring[ringWriteIdx] = pcm[i]
                        ringWriteIdx = (ringWriteIdx + 1) % RING_BUFFER_SAMPLES
                    }
                    ringFilled = minOf(RING_BUFFER_SAMPLES, ringFilled + read)

                    val now = System.currentTimeMillis()
                    if (now < vadCooldownUntilMs) {
                        consecutiveVoiceFrames = 0
                        continue
                    }

                    // Compute RMS & ZCR in 40ms frame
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
                        max(440.0, noiseFloorRms * 2.25)
                    } else {
                        max(230.0, noiseFloorRms * 2.0)
                    }
                    val strongPeakRms = if (isMediaBusy) {
                        max(780.0, noiseFloorRms * 3.0)
                    } else {
                        max(420.0, noiseFloorRms * 2.7)
                    }
                    val requiredFrames = when {
                        rms >= strongPeakRms -> 2
                        isMediaBusy -> 3
                        else -> 2
                    }
                    val isSpeechBand = (zcr in 0.012..0.48) || (rms >= requiredRms * 1.45)

                    if (rms >= requiredRms && isSpeechBand) {
                        consecutiveVoiceFrames++
                        if (consecutiveVoiceFrames >= requiredFrames) {
                            consecutiveVoiceFrames = 0
                            triggerVadRecognition(
                                activeRecord = activeRecord,
                                pcmScratch = pcm,
                                ring = ring,
                                ringWriteIdx = ringWriteIdx,
                                ringFilled = ringFilled
                            )
                            ringFilled = 0
                            ringWriteIdx = 0
                            consecutiveVoiceFrames = 0
                        }
                    } else {
                        consecutiveVoiceFrames = 0
                        val alpha = if (rms < noiseFloorRms) 0.16 else 0.06
                        noiseFloorRms = ((1.0 - alpha) * noiseFloorRms + alpha * rms).coerceIn(90.0, 1400.0)
                    }
                }
            } catch (e: Throwable) {
                Log.w(VOICE_TAG, "VAD loop stopped", e)
            } finally {
                closePipeWriteQuietly()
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

    private fun triggerVadRecognition(
        activeRecord: AudioRecord,
        pcmScratch: ShortArray,
        ring: ShortArray,
        ringWriteIdx: Int,
        ringFilled: Int
    ) {
        val usePipe = pipeAudioSupported && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (usePipe) {
            val pipeFds = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull()
            if (pipeFds != null && pipeFds.size == 2) {
                val readFd = pipeFds[0]
                val writeFd = pipeFds[1]
                val preRollCount = minOf(ringFilled, PIPE_PRE_ROLL_SAMPLES)
                val preRollBytes = copyRingTailToPcmLeBytes(ring, ringWriteIdx, preRollCount)

                pipeWriteFd = writeFd
                pipeStreamActive.set(true)
                activePipedFallbackNeeded = false
                recognitionInFlight = true

                mainHandler.post {
                    startRecognitionSession(audioPipeReadFd = readFd, allowPipeFallback = true)
                }

                // Stream pre-roll + live AudioRecord frames until SpeechRecognizer completes
                runCatching {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeFd).use { out ->
                        if (preRollBytes.isNotEmpty()) {
                            out.write(preRollBytes)
                        }
                        val liveBuf = ByteArray(pcmScratch.size * 2)
                        val startMs = SystemClock.elapsedRealtime()
                        while (pipeStreamActive.get() && recognitionInFlight && vadRunning.get() && shouldRun && !isPausedForExternalMic.get()) {
                            if (SystemClock.elapsedRealtime() - startMs > 6_800L) break
                            val n = activeRecord.read(pcmScratch, 0, pcmScratch.size)
                            if (n > 0) {
                                encodeShortsLe(pcmScratch, n, liveBuf)
                                out.write(liveBuf, 0, n * 2)
                            }
                        }
                        out.flush()
                    }
                }
                closePipeWriteQuietly()

                // If device's speech service rejected EXTRA_AUDIO_SOURCE immediately, fall back cleanly to mic STT
                if (activePipedFallbackNeeded && shouldRun && !isPausedForExternalMic.get()) {
                    activePipedFallbackNeeded = false
                    runCatching { activeRecord.stop() }
                    mainHandler.post {
                        if (shouldRun && !isPausedForExternalMic.get()) {
                            startRecognitionSession(audioPipeReadFd = null, allowPipeFallback = false)
                        } else {
                            recognitionInFlight = false
                        }
                    }
                    waitForRecognitionToSettle()
                    vadCooldownUntilMs = System.currentTimeMillis() + 200L
                    if (vadRunning.get() && shouldRun && !isPausedForExternalMic.get() && currentMode == ListenMode.PASSIVE_VAD) {
                        runCatching { activeRecord.startRecording() }
                    }
                    return
                }

                waitForRecognitionToSettle()
                vadCooldownUntilMs = max(vadCooldownUntilMs, System.currentTimeMillis() + 180L)
                return
            }
        }

        // Standard mic-handoff fallback (API < 33 or pipe creation unavailable)
        runCatching { activeRecord.stop() }
        recognitionInFlight = true
        mainHandler.post {
            if (shouldRun && !isPausedForExternalMic.get()) {
                startRecognitionSession(audioPipeReadFd = null, allowPipeFallback = false)
            } else {
                recognitionInFlight = false
            }
        }
        waitForRecognitionToSettle()
        vadCooldownUntilMs = max(vadCooldownUntilMs, System.currentTimeMillis() + 180L)
        if (vadRunning.get() && shouldRun && !isPausedForExternalMic.get() && currentMode == ListenMode.PASSIVE_VAD) {
            runCatching { activeRecord.startRecording() }
        }
    }

    private fun waitForRecognitionToSettle() {
        val started = SystemClock.elapsedRealtime()
        while (recognitionInFlight && vadRunning.get() && shouldRun && !isPausedForExternalMic.get()) {
            if (SystemClock.elapsedRealtime() - started > 11_000L) {
                mainHandler.post {
                    if (recognitionInFlight) finishRecognitionShot(continueFollowUp = false, wasCommandDispatched = false, restartDelayMs = 200L)
                }
                break
            }
            Thread.sleep(60L)
        }
    }

    private fun closePipeWriteQuietly() {
        pipeStreamActive.set(false)
        val fd = pipeWriteFd
        pipeWriteFd = null
        if (fd != null) {
            runCatching { fd.close() }
        }
    }

    private fun stopPassiveVadLoop() {
        vadRunning.set(false)
        closePipeWriteQuietly()
        vadThread?.interrupt()
        vadThread = null
    }

    private fun startRecognitionSession(
        audioPipeReadFd: ParcelFileDescriptor?,
        allowPipeFallback: Boolean
    ) {
        if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) {
            runCatching { audioPipeReadFd?.close() }
            closePipeWriteQuietly()
            recognitionInFlight = false
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            runCatching { audioPipeReadFd?.close() }
            closePipeWriteQuietly()
            recognitionInFlight = false
            _state.value = _state.value.copy(statusBadge = "SpeechRecognizer tidak tersedia di perangkat")
            return
        }

        stopRecognizerInternal()

        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        if (rec == null) {
            runCatching { audioPipeReadFd?.close() }
            closePipeWriteQuietly()
            recognitionInFlight = false
            if (currentMode == ListenMode.DIRECT_STT) {
                scheduleDirectRecognition(650L)
            }
            return
        }

        recognitionInFlight = true
        activeSpeechHeardInSession = false
        val sessionId = ++activeSessionSeq
        val sessionStartedAtMs = SystemClock.elapsedRealtime()
        val isPiped = audioPipeReadFd != null

        var partialWakeMatched = false
        var partialTrailingCommand = ""
        var commandDispatchedInSession = false

        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val awaiting = System.currentTimeMillis() < awaitingCommandUntilMs
                _state.value = _state.value.copy(
                    isListeningWake = true,
                    isAwaitingCommand = awaiting,
                    statusBadge = if (awaiting) "Syrion aktif · Katakan perintahmu..." else "Mendengarkan \"Hello Syrion\"..."
                )
            }

            override fun onBeginningOfSpeech() {
                if (sessionId != activeSessionSeq) return
                activeSpeechHeardInSession = true
            }

            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                if (isPiped) pipeStreamActive.set(false)
            }

            override fun onError(error: Int) {
                if (sessionId != activeSessionSeq) return
                if (isPiped) pipeStreamActive.set(false)
                val elapsed = SystemClock.elapsedRealtime() - sessionStartedAtMs

                // If EXTRA_AUDIO_SOURCE failed immediately with client/audio error, disable pipe for this session & retry with mic
                val isPipeRejected = isPiped && allowPipeFallback && elapsed < 1_000L && !activeSpeechHeardInSession && (
                    error == SpeechRecognizer.ERROR_AUDIO ||
                        error == SpeechRecognizer.ERROR_CLIENT ||
                        error == 12 ||
                        error == 13
                    )
                if (isPipeRejected) {
                    watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
                    watchdogRunnable = null
                    pipeAudioSupported = false
                    activePipedFallbackNeeded = true
                    stopRecognizerInternal()
                    return
                }

                // Recover partial wake detections even when final result drops into NO_MATCH/TIMEOUT
                if (partialWakeMatched) {
                    if (partialTrailingCommand.isNotBlank()) {
                        if (!wakeChimePlayedForWindow) playWakeChimeAndHaptic()
                        wakeChimePlayedForWindow = false
                        awaitingCommandUntilMs = 0L
                        dispatchCommand(partialTrailingCommand)
                        finishRecognitionShot(continueFollowUp = false, wasCommandDispatched = true, restartDelayMs = 260L)
                        return
                    } else {
                        if (!wakeChimePlayedForWindow) {
                            playWakeChimeAndHaptic()
                            wakeChimePlayedForWindow = true
                        }
                        awaitingCommandUntilMs = System.currentTimeMillis() + 10_000L
                        _state.value = _state.value.copy(
                            isAwaitingCommand = true,
                            statusBadge = "Syrion aktif! Katakan perintahmu..."
                        )
                        finishRecognitionShot(continueFollowUp = true, wasCommandDispatched = false, restartDelayMs = 260L)
                        return
                    }
                }

                val restartDelay = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 140L
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_AUDIO -> 520L
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 1_400L
                    else -> 400L
                }
                finishRecognitionShot(
                    continueFollowUp = System.currentTimeMillis() < awaitingCommandUntilMs,
                    wasCommandDispatched = false,
                    restartDelayMs = restartDelay
                )
            }

            override fun onResults(results: Bundle?) {
                if (sessionId != activeSessionSeq) return
                if (isPiped) pipeStreamActive.set(false)
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                var needFollowUp = false
                if (matches.isNotEmpty()) {
                    val outcome = handleTranscriptCandidates(matches, isFinal = true)
                    needFollowUp = outcome.needFollowUp
                    commandDispatchedInSession = outcome.dispatched
                } else if (partialWakeMatched) {
                    if (partialTrailingCommand.isNotBlank()) {
                        playWakeChimeAndHaptic()
                        awaitingCommandUntilMs = 0L
                        dispatchCommand(partialTrailingCommand)
                        commandDispatchedInSession = true
                    } else {
                        awaitingCommandUntilMs = System.currentTimeMillis() + 10_000L
                        needFollowUp = true
                    }
                }
                finishRecognitionShot(
                    continueFollowUp = needFollowUp,
                    wasCommandDispatched = commandDispatchedInSession,
                    restartDelayMs = 150L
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

        val awaiting = System.currentTimeMillis() < awaitingCommandUntilMs
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                if (awaiting) 2600L else 4500L
            )
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1350L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            if (audioPipeReadFd != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audioPipeReadFd)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VAD_SAMPLE_RATE)
            }
        }

        scheduleSessionWatchdog(sessionId, timeoutMs = if (awaiting) 9_500L else 8_000L)

        runCatching {
            rec.startListening(intent)
        }.onFailure { e ->
            Log.w(VOICE_TAG, "startListening failed", e)
            runCatching { audioPipeReadFd?.close() }
            closePipeWriteQuietly()
            finishRecognitionShot(continueFollowUp = false, wasCommandDispatched = false, restartDelayMs = 450L)
            return
        }
        // Binder has duplicated the pipe read FD inside startListening(); close our local copy safely
        runCatching { audioPipeReadFd?.close() }
    }

    private fun scheduleSessionWatchdog(sessionId: Int, timeoutMs: Long) {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        val wd = Runnable {
            if (sessionId == activeSessionSeq && recognitionInFlight) {
                Log.w(VOICE_TAG, "SpeechRecognizer watchdog timeout reached; resetting session")
                finishRecognitionShot(continueFollowUp = false, wasCommandDispatched = false, restartDelayMs = 240L)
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
        closePipeWriteQuietly()
        stopRecognizerInternal()
        activeSpeechHeardInSession = false

        val awaiting = System.currentTimeMillis() < awaitingCommandUntilMs
        if (continueFollowUp && shouldRun && !isPausedForExternalMic.get() && awaiting) {
            // Brief gap so wake chime finishes before opening follow-up command STT
            pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
            val followUpTask = Runnable {
                pendingRestartRunnable = null
                if (shouldRun && !isPausedForExternalMic.get() && !isAudioCallOrRecordingBusy()) {
                    startRecognitionSession(audioPipeReadFd = null, allowPipeFallback = false)
                } else {
                    recognitionInFlight = false
                }
            }
            pendingRestartRunnable = followUpTask
            mainHandler.postDelayed(followUpTask, 300L)
            return
        }

        vadCooldownUntilMs = System.currentTimeMillis() + if (wasCommandDispatched) 950L else 180L
        recognitionInFlight = false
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

        if (!shouldRun || isPausedForExternalMic.get()) return
        if (currentMode == ListenMode.DIRECT_STT) {
            if (isMediaBusyWithHysteresis()) {
                evaluateListenMode()
            } else {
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
                return CandidateOutcome(needFollowUp = false, dispatched = true)
            } else {
                awaitingCommandUntilMs = now + 8_000L
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = primary,
                    statusBadge = "Mendengarkan: \"$primary\""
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
                    playWakeChimeAndHaptic()
                    wakeChimePlayedForWindow = true
                }
                awaitingCommandUntilMs = now + 10_000L
                _state.value = _state.value.copy(
                    isAwaitingCommand = true,
                    lastHeardText = fullText,
                    statusBadge = "Syrion aktif! Katakan perintahmu..."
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
                playWakeChimeAndHaptic()
            }
            wakeChimePlayedForWindow = false
            awaitingCommandUntilMs = 0L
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

        private fun encodeShortsLe(samples: ShortArray, count: Int, outBytes: ByteArray) {
            for (i in 0 until count) {
                val v = samples[i].toInt()
                outBytes[i * 2] = (v and 0xFF).toByte()
                outBytes[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
            }
        }
    }
}

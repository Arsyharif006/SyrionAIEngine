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
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.sqrt

private const val VOICE_TAG = "SyrionVoiceAssistant"
private const val MEDIA_QUIET_HOLD_MS = 750L
private const val VAD_SAMPLE_RATE = 16_000
private const val VAD_FRAME_SAMPLES = 640 // 40ms @ 16kHz

data class VoiceAssistantUiState(
    val wakeWordEnabled: Boolean = false,
    val voiceMode: VoiceWakeMode = VoiceWakeMode.SMART_MEDIA_SAFE,
    val voiceLockActive: Boolean = false,
    val isListeningWake: Boolean = false,
    val isAwaitingCommand: Boolean = false,
    val isVerifyingSpeaker: Boolean = false,
    val isMediaStandby: Boolean = false,
    val isOneShotActive: Boolean = false,
    val isAwaitingDictation: Boolean = false,
    val lastHeardText: String = "",
    val lastVerificationNote: String = "",
    val statusBadge: String = ""
)

/**
 * Multi-mode "Hello Syrion" / "Hello Siri" voice engine with crash-proof mic serialization,
 * media-safe behavior, and optional neural Voice Lock (3D-Speaker CAM++):
 *
 * - SMART_MEDIA_SAFE (default): Uses instant Direct STT when idle/quiet (or LOCKED_AUDIO_GUARD when
 *   Voice Lock is enforced). When YouTube/Reels/Spotify/music plays, releases mic cleanly.
 * - ALWAYS_HANDS_FREE: Uses Direct STT when quiet, and calibrated serialized `AudioRecord` VAD
 *   (or LOCKED_AUDIO_GUARD when Voice Lock is enforced) even while media plays.
 */
class SyrionVoiceAssistant(
    private val appContext: Context,
    private val speakerVerifier: SpeakerVerificationEngine? = null
) {

    private enum class ListenMode {
        STOPPED,
        DIRECT_STT,
        PASSIVE_VAD,
        LOCKED_AUDIO_GUARD,
        ONE_SHOT_STT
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
    private var voiceLockEnabled = false
    @Volatile
    private var lastLockEnforced = false
    @Volatile
    private var currentStrictness = VoiceLockStrictness.BALANCED
    @Volatile
    private var extraAudioSourceSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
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
    @Volatile
    private var ownerVerifiedUntilMs: Long = 0L
    @Volatile
    private var verifiedLiveCommandFallback = false

    private var vadThread: Thread? = null
    @Volatile
    private var activeAudioRecord: AudioRecord? = null
    @Volatile
    private var guardTranscribeCancel: (() -> Unit)? = null
    private val guardExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SyrionGuardVerifyWorker").apply { isDaemon = true }
    }
    private val guardWorkerRunning = AtomicBoolean(false)
    private val pendingGuardUtterance = AtomicReference<ShortArray?>(null)
    private val voiceChallengeActive = AtomicBoolean(false)
    private val voiceChallengeCancelFlag = AtomicBoolean(false)
    private var voiceChallengeThread: Thread? = null
    private val lockedOneShotCancelFlag = AtomicBoolean(false)
    private var lockedOneShotThread: Thread? = null
    private var lockedTranscribeCancel: (() -> Unit)? = null
    private val chatCaptureCancelFlag = AtomicBoolean(false)
    private var chatCaptureThread: Thread? = null
    private var chatTranscribeCancel: (() -> Unit)? = null

    private var pendingRestartRunnable: Runnable? = null
    private var watchdogRunnable: Runnable? = null
    private var modeMonitorRunnable: Runnable? = null
    private var badgeResetRunnable: Runnable? = null
    private var partialWakeCommitRunnable: Runnable? = null
    private var verifyPopupCloseRunnable: Runnable? = null
    private var mediaResumeRunnable: Runnable? = null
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

    fun isVoiceLockEnforced(): Boolean {
        return voiceLockEnabled && speakerVerifier?.isVerificationOperational() == true
    }

    fun setVoiceLockConfig(enabled: Boolean, strictness: VoiceLockStrictness) {
        val wasEnforced = lastLockEnforced
        val strictnessChanged = currentStrictness != strictness
        val enabledChanged = voiceLockEnabled != enabled
        voiceLockEnabled = enabled
        currentStrictness = strictness
        val enforced = isVoiceLockEnforced()
        lastLockEnforced = enforced
        val changed = enabledChanged || strictnessChanged || (wasEnforced != enforced)
        if (!enforced) {
            ownerVerifiedUntilMs = 0L
            verifiedLiveCommandFallback = false
        }
        _state.value = _state.value.copy(
            voiceLockActive = enforced,
            statusBadge = if (shouldRun && _state.value.statusBadge.isNotBlank()) defaultStatusBadge() else _state.value.statusBadge
        )
        if (!changed) return
        runOnMainSyncOrPost {
            if (shouldRun && hasRecordPermission() && !isPausedForExternalMic.get() && !oneShotActive) {
                cancelVoiceChallenge()
                stopPassiveVadLoop()
                stopRecognizerInternal()
                recognitionInFlight = false
                currentMode = ListenMode.STOPPED
                pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingRestartRunnable = null
                evaluateListenMode()
            }
        }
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
            voiceLockActive = isVoiceLockEnforced(),
            isListeningWake = false,
            isAwaitingCommand = false,
            isVerifyingSpeaker = false,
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
     * When Voice Lock is active, captures via AudioRecord first and verifies the speaker's
     * CAM++ voiceprint before transcribing or dispatching any command.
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
            cancelVoiceChallenge()
            cancelLockedOneShot()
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

            if (isVoiceLockEnforced()) {
                startLockedOneShotCapture(dictationMode = dictationMode)
            } else {
                _state.value = _state.value.copy(
                    isListeningWake = false,
                    isAwaitingCommand = true,
                    isVerifyingSpeaker = false,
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
    }

    /**
     * Verified one-shot capture used by Chat AI's mic button when Voice Lock is enforced.
     */
    fun triggerLockedChatVoiceCapture(
        onStatus: (String) -> Unit,
        onTranscript: (String) -> Unit,
        onRejected: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!hasRecordPermission()) {
            onError("Izin mikrofon diperlukan untuk perintah suara")
            return
        }
        val verifier = speakerVerifier
        if (!isVoiceLockEnforced() || verifier == null) {
            onError("Kunci Suara belum aktif")
            return
        }
        pauseForExternalMic()
        cancelLockedChatVoiceCapture()
        chatCaptureCancelFlag.set(false)

        val useDirectBufferStt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            extraAudioSourceSupported &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)

        onStatus(
            if (useDirectBufferStt) {
                "Mendengarkan & verifikasi suara..."
            } else {
                "Verifikasi suara (60%) · Ucapkan 'Halo' dulu..."
            }
        )
        val t = Thread {
            try {
                // Guarantee any prior wake AudioRecord / SpeechRecognizer HAL teardown finished
                waitForBackgroundThreadsToSettle(maxWaitMs = 950L)
                Thread.sleep(190L)
                if (chatCaptureCancelFlag.get()) return@Thread

                val cap = if (useDirectBufferStt) {
                    LockedVoiceGuard.captureSingleUtterance(
                        cancelFlag = chatCaptureCancelFlag,
                        noSpeechTimeoutMs = 5_200L,
                        maxUtteranceAfterSpeechMs = 8_000L,
                        minSpeechDurationMs = 700L,
                        trailingSilenceMs = 680L,
                        onSpeechStarted = {
                            mainHandler.post {
                                if (!chatCaptureCancelFlag.get()) {
                                    onStatus("Merekam suara...")
                                }
                            }
                        }
                    )
                } else {
                    LockedVoiceGuard.captureSingleUtterance(
                        cancelFlag = chatCaptureCancelFlag,
                        noSpeechTimeoutMs = 4_500L,
                        maxUtteranceAfterSpeechMs = 2_400L,
                        minSpeechDurationMs = 340L,
                        trailingSilenceMs = 380L,
                        onSpeechStarted = {
                            mainHandler.post {
                                if (!chatCaptureCancelFlag.get()) {
                                    onStatus("Mengenali ciri suaramu...")
                                }
                            }
                        }
                    )
                }

                if (chatCaptureCancelFlag.get()) return@Thread
                if (cap.errorMessage != null) {
                    mainHandler.post {
                        resumeAfterExternalMic()
                        onError(cap.errorMessage)
                    }
                    return@Thread
                }
                if (cap.timedOutSilent || cap.samples.isEmpty()) {
                    mainHandler.post {
                        resumeAfterExternalMic()
                        onError("Suara tidak terdengar. Coba bicara lebih dekat.")
                    }
                    return@Thread
                }

                mainHandler.post {
                    if (!chatCaptureCancelFlag.get()) onStatus("Memverifikasi suara pemilik...")
                }
                val agcSamples = LockedVoiceGuard.applySoftAgcForSpeech(cap.samples)
                val ver = runBlocking { verifier.verifySpeaker(agcSamples, currentStrictness) }
                if (chatCaptureCancelFlag.get()) return@Thread

                if (!ver.verified) {
                    playRejectedToneAndBuzz()
                    val pct = (ver.score * 100f).toInt().coerceIn(0, 100)
                    mainHandler.post {
                        resumeAfterExternalMic()
                        onRejected("Akses Chat Suara ditolak: ${ver.reason} ($pct%)")
                    }
                    return@Thread
                }

                if (useDirectBufferStt && extraAudioSourceSupported) {
                    mainHandler.post {
                        if (!chatCaptureCancelFlag.get()) onStatus("Suara cocok · Mengubah suara ke teks...")
                    }
                    var settled = false
                    var outcomeResult: ExtraAudioTranscribeOutcome? = null
                    val lockObj = Object()

                    chatTranscribeCancel = LockedVoiceGuard.transcribeVerifiedPcmOnMain(
                        context = appContext,
                        pcmSamples = cap.samples,
                        tempTag = "chat"
                    ) { outcome ->
                        synchronized(lockObj) {
                            outcomeResult = outcome
                            settled = true
                            lockObj.notifyAll()
                        }
                    }

                    val deadline = SystemClock.elapsedRealtime() + 6_000L
                    synchronized(lockObj) {
                        while (!settled && !chatCaptureCancelFlag.get() && SystemClock.elapsedRealtime() < deadline) {
                            lockObj.wait(120L)
                        }
                    }
                    if (chatCaptureCancelFlag.get()) return@Thread

                    when (val out = outcomeResult) {
                        is ExtraAudioTranscribeOutcome.Success -> {
                            val text = out.candidates.firstOrNull().orEmpty()
                            mainHandler.post {
                                resumeAfterExternalMic()
                                if (text.isNotBlank()) onTranscript(text)
                                else onError("Suara kurang jelas, coba ulangi.")
                            }
                            return@Thread
                        }
                        is ExtraAudioTranscribeOutcome.NoMatch -> {
                            mainHandler.post {
                                resumeAfterExternalMic()
                                onError("Ucapan tidak terbaca sebagai teks, coba lagi.")
                            }
                            return@Thread
                        }
                        is ExtraAudioTranscribeOutcome.UnsupportedOrAudioError -> {
                            extraAudioSourceSupported = false
                            // Fall through to serialized live SpeechRecognizer below after HAL settle
                        }
                        is ExtraAudioTranscribeOutcome.TransientBusy, null -> {
                            mainHandler.post {
                                resumeAfterExternalMic()
                                onError("Layanan suara sibuk atau timeout, coba ulangi.")
                            }
                            return@Thread
                        }
                    }
                }

                // Allow AudioRecord HAL & on-device SpeechRecognizer cleanup to settle cleanly before live STT
                Thread.sleep(200L)
                if (chatCaptureCancelFlag.get()) return@Thread

                // Fallback for devices without OnDeviceSpeechRecognizer EXTRA_AUDIO_SOURCE:
                // Speaker is verified >= 60%, now open 1 clean live SpeechRecognizer turn without collision.
                mainHandler.post {
                    if (!chatCaptureCancelFlag.get()) {
                        playWakeChimeAndHaptic(soundAllowed = true)
                        onStatus("Suara cocok! Ucapkan pesanmu sekarang...")
                        startSingleChatFallbackStt(
                            onPartial = onStatus,
                            onSuccess = { text ->
                                resumeAfterExternalMic()
                                onTranscript(text)
                            },
                            onError = { err ->
                                resumeAfterExternalMic()
                                onError(err)
                            }
                        )
                    }
                }
            } catch (t: Throwable) {
                Log.w(VOICE_TAG, "Locked chat capture failed", t)
                mainHandler.post {
                    resumeAfterExternalMic()
                    onError(t.localizedMessage ?: "Gagal memproses suara")
                }
            }
        }.apply {
            name = "SyrionLockedChatCapture"
            isDaemon = true
        }
        chatCaptureThread = t
        t.start()
    }

    fun cancelLockedChatVoiceCapture() {
        chatCaptureCancelFlag.set(true)
        chatTranscribeCancel?.invoke()
        chatTranscribeCancel = null
        val t = chatCaptureThread
        chatCaptureThread = null
        if (t != null && t !== Thread.currentThread()) {
            t.interrupt()
        }
        runOnMainSyncOrPost {
            stopRecognizerInternal()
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
        ownerVerifiedUntilMs = 0L
        verifiedLiveCommandFallback = false
        cancelVoiceChallenge()
        cancelLockedOneShot()
        stopPassiveVadLoop()
        runOnMainSyncOrPost {
            cancelScheduledRunnables()
            stopRecognizerInternal()
            recognitionInFlight = false
            currentMode = ListenMode.STOPPED
            _state.value = _state.value.copy(
                isListeningWake = false,
                isAwaitingCommand = false,
                isVerifyingSpeaker = false,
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
        isVoiceLockEnforced() ->
            "Kunci Suara Aktif · Hanya suara pemilik (${currentStrictness.title.substringBefore(" ")})"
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
        badgeResetRunnable?.let { mainHandler.removeCallbacks(it) }
        badgeResetRunnable = null
        partialWakeCommitRunnable?.let { mainHandler.removeCallbacks(it) }
        partialWakeCommitRunnable = null
        verifyPopupCloseRunnable?.let { mainHandler.removeCallbacks(it) }
        verifyPopupCloseRunnable = null
        mediaResumeRunnable?.let { mainHandler.removeCallbacks(it) }
        mediaResumeRunnable = null
    }

    private fun stopAllCaptureInternal() {
        currentMode = ListenMode.STOPPED
        oneShotActive = false
        awaitingDictation = false
        ownerVerifiedUntilMs = 0L
        verifiedLiveCommandFallback = false
        cancelVoiceChallenge()
        cancelLockedOneShot()
        stopPassiveVadLoop()
        stopRecognizerInternal()
        recognitionInFlight = false
        awaitingCommandUntilMs = 0L
        wakeChimePlayedForWindow = false
        _state.value = _state.value.copy(
            isListeningWake = false,
            isAwaitingCommand = false,
            isVerifyingSpeaker = false,
            isMediaStandby = false,
            isOneShotActive = false,
            isAwaitingDictation = false,
            voiceLockActive = isVoiceLockEnforced(),
            statusBadge = if (shouldRun) defaultStatusBadge() else ""
        )
    }

    private fun registerMediaPlaybackMonitor() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || playbackCallback != null) return
        val am = audioManager ?: return
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                val nowActive = isMediaPlayingExternallyOrLocally() || configs?.any { cfg ->
                    val usage = cfg.audioAttributes?.usage ?: return@any false
                    usage == AudioAttributes.USAGE_GAME
                } == true
                if (nowActive) {
                    lastMediaActiveAtMs = System.currentTimeMillis()
                }
                mainHandler.post {
                    if (!shouldRun || isPausedForExternalMic.get() || oneShotActive) return@post
                    evaluateListenMode()
                    mediaResumeRunnable?.let { mainHandler.removeCallbacks(it) }
                    if (!nowActive) {
                        val resumeTask = Runnable {
                            mediaResumeRunnable = null
                            if (shouldRun && !isPausedForExternalMic.get() && !oneShotActive && !voiceChallengeActive.get()) {
                                evaluateListenMode()
                            }
                        }
                        mediaResumeRunnable = resumeTask
                        mainHandler.postDelayed(resumeTask, MEDIA_QUIET_HOLD_MS + 60L)
                    } else {
                        mediaResumeRunnable = null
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
                usage == AudioAttributes.USAGE_GAME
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
        if (oneShotActive || voiceChallengeActive.get()) return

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

        if (!oneShotActive && _state.value.isAwaitingCommand && System.currentTimeMillis() >= awaitingCommandUntilMs) {
            wakeChimePlayedForWindow = false
            ownerVerifiedUntilMs = 0L
            verifiedLiveCommandFallback = false
            _state.value = _state.value.copy(
                isAwaitingCommand = false,
                isAwaitingDictation = false,
                statusBadge = defaultStatusBadge()
            )
        }

        val mediaBusy = isMediaBusyWithHysteresis()
        if (mediaBusy && currentVoiceMode == VoiceWakeMode.SMART_MEDIA_SAFE) {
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
                    isVerifyingSpeaker = false,
                    isMediaStandby = true,
                    statusBadge = "Mode Video Aman · Tahan Bubble untuk bicara"
                )
            }
            return
        }

        val nowMs = System.currentTimeMillis()
        val verifiedLiveWindowActive = verifiedLiveCommandFallback &&
            nowMs < ownerVerifiedUntilMs &&
            nowMs < awaitingCommandUntilMs
        val useAudioGuardLoop = !verifiedLiveWindowActive && canUseSingleUtteranceAudioGuard()

        if (useAudioGuardLoop) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                extraAudioSourceSupported &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
            ) {
                LockedVoiceGuard.warmUpOnDeviceLocaleSupport(appContext)
            }
            if (currentMode != ListenMode.LOCKED_AUDIO_GUARD) {
                pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingRestartRunnable = null
                stopPassiveVadLoop()
                stopRecognizerInternal()
                recognitionInFlight = false
                currentMode = ListenMode.LOCKED_AUDIO_GUARD
                startLockedAudioGuardLoop()
            } else if (!vadRunning.get() && !recognitionInFlight) {
                startLockedAudioGuardLoop()
            }
            return
        }

        if (mediaBusy) {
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
            if (currentMode == ListenMode.PASSIVE_VAD || currentMode == ListenMode.LOCKED_AUDIO_GUARD) {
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
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION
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
                        max(380.0, noiseFloorRms * 2.20)
                    } else {
                        max(130.0, noiseFloorRms * 1.85)
                    }
                    val strongPeakRms = if (isMediaBusy) {
                        max(680.0, noiseFloorRms * 2.80)
                    } else {
                        max(280.0, noiseFloorRms * 2.40)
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
        pendingGuardUtterance.set(null)
        guardTranscribeCancel?.invoke()
        guardTranscribeCancel = null
        val rec = synchronized(vadLock) {
            activeAudioRecord.also { activeAudioRecord = null }
        }
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        val t = vadThread
        vadThread = null
        if (t != null && t !== Thread.currentThread()) {
            t.interrupt()
            runCatching { t.join(550L) }
        }
    }

    private fun waitForBackgroundThreadsToSettle(maxWaitMs: Long = 900L) {
        val current = Thread.currentThread()
        val threads = listOfNotNull(vadThread, voiceChallengeThread)
        val deadline = SystemClock.elapsedRealtime() + maxWaitMs
        for (th in threads) {
            if (th !== current && th.isAlive) {
                val rem = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
                runCatching { th.join(rem) }
            }
        }
    }

    /**
     * Zero-loophole continuous AudioRecord listener used whenever Voice Lock is active.
     * Captures the utterance via AudioRecord BEFORE SpeechRecognizer is ever invoked,
     * verifies the speaker with 3D-Speaker CAM++, and only forwards verified owner audio
     * to SpeechRecognizer (`EXTRA_AUDIO_SOURCE` on Android 13+, or 1-shot verified STT fallback).
     */
    @SuppressLint("MissingPermission")
    private fun startLockedAudioGuardLoop() {
        if (!shouldRun || isPausedForExternalMic.get() || !hasRecordPermission()) return
        if (!isVoiceLockEnforced() || speakerVerifier == null) return
        if (vadRunning.getAndSet(true)) return

        _state.value = _state.value.copy(
            voiceLockActive = true,
            isListeningWake = false,
            isVerifyingSpeaker = false,
            isMediaStandby = false,
            statusBadge = if (System.currentTimeMillis() < awaitingCommandUntilMs) {
                "Suara cocok · Katakan perintahmu..."
            } else {
                defaultStatusBadge()
            }
        )

        val thread = Thread {
            var localRecord: AudioRecord? = null
            try {
                val openedRecord = LockedVoiceGuard.openBest16kAudioRecordWithRetry(
                    maxAttempts = 4,
                    retryDelayMs = 75L
                )
                synchronized(vadLock) {
                    localRecord = openedRecord
                    activeAudioRecord = localRecord
                    runCatching { localRecord?.startRecording() }.onFailure {
                        runCatching { localRecord?.release() }
                        localRecord = null
                        activeAudioRecord = null
                    }
                }
                if (localRecord == null) {
                    vadCooldownUntilMs = System.currentTimeMillis() + 900L
                    return@Thread
                }

                val pcm = ShortArray(VAD_FRAME_SAMPLES)
                val preRollSize = 6_400 // 400ms pre-roll @ 16kHz
                val preRollRing = ShortArray(preRollSize)
                var ringWriteIdx = 0
                var ringFilled = 0
                var noiseFloorRms = 60.0
                var consecutiveVoiceFrames = 0

                while (vadRunning.get() && shouldRun && !isPausedForExternalMic.get() &&
                    !oneShotActive && currentMode == ListenMode.LOCKED_AUDIO_GUARD && isVoiceLockEnforced()
                ) {
                    val rec = synchronized(vadLock) { activeAudioRecord }
                    if (rec == null || isAudioCallOrRecordingBusy()) {
                        consecutiveVoiceFrames = 0
                        Thread.sleep(70L)
                        continue
                    }

                    val read = runCatching { rec.read(pcm, 0, pcm.size) }.getOrDefault(-1)
                    if (read <= 0) {
                        if (!vadRunning.get()) break
                        Thread.sleep(30L)
                        continue
                    }

                    val now = System.currentTimeMillis()
                    if (now < vadCooldownUntilMs) {
                        consecutiveVoiceFrames = 0
                        for (i in 0 until read) {
                            preRollRing[ringWriteIdx] = pcm[i]
                            ringWriteIdx = (ringWriteIdx + 1) % preRollSize
                            if (ringFilled < preRollSize) ringFilled++
                        }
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
                    val mediaBusy = isMediaPlayingExternallyOrLocally()

                    for (i in 0 until read) {
                        preRollRing[ringWriteIdx] = pcm[i]
                        ringWriteIdx = (ringWriteIdx + 1) % preRollSize
                        if (ringFilled < preRollSize) ringFilled++
                    }

                    val requiredRms = if (mediaBusy) {
                        max(250.0, noiseFloorRms * 1.90)
                    } else {
                        max(48.0, noiseFloorRms * 1.45)
                    }
                    val strongPeakRms = if (mediaBusy) {
                        max(480.0, noiseFloorRms * 2.40)
                    } else {
                        max(125.0, noiseFloorRms * 1.95)
                    }
                    val requiredFrames = if (rms >= strongPeakRms) 2 else if (mediaBusy) 3 else 2
                    val isSpeechBand = (zcr in 0.010..0.52) || (rms >= requiredRms * 1.35)

                    if (rms >= requiredRms && isSpeechBand) {
                        consecutiveVoiceFrames++
                        if (consecutiveVoiceFrames >= requiredFrames) {
                            consecutiveVoiceFrames = 0
                            val preRoll = LockedVoiceGuard.copyRingTailShorts(preRollRing, ringWriteIdx, ringFilled)
                            ringFilled = 0
                            ringWriteIdx = 0

                            val utterance = finishCapturingGuardUtterance(
                                rec = rec,
                                preRoll = preRoll,
                                initialNoiseFloor = noiseFloorRms,
                                mediaBusy = mediaBusy
                            )
                            noiseFloorRms = 75.0

                            // Keep AudioRecord open and verify off-thread via guardExecutor so there is zero deaf-mic gap
                            if (utterance != null && vadRunning.get() && shouldRun &&
                                !isPausedForExternalMic.get() && !oneShotActive && isVoiceLockEnforced()
                            ) {
                                enqueueGuardUtteranceVerification(utterance)
                                vadCooldownUntilMs = max(vadCooldownUntilMs, System.currentTimeMillis() + 120L)
                            }
                        }
                    } else {
                        consecutiveVoiceFrames = 0
                        val alpha = if (rms < noiseFloorRms) 0.16 else 0.05
                        noiseFloorRms = ((1.0 - alpha) * noiseFloorRms + alpha * rms).coerceIn(28.0, 900.0)
                    }
                }
            } catch (_: InterruptedException) {
                // Clean loop shutdown
            } catch (t: Throwable) {
                Log.w(VOICE_TAG, "Locked Audio Guard loop stopped", t)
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
            name = "SyrionLockedAudioGuard"
            isDaemon = true
        }
        vadThread = thread
        thread.start()
    }

    private fun enqueueGuardUtteranceVerification(utterance: ShortArray) {
        pendingGuardUtterance.set(utterance)
        if (!guardWorkerRunning.compareAndSet(false, true)) return
        runCatching {
            guardExecutor.execute {
                try {
                    while (vadRunning.get() && shouldRun && !isPausedForExternalMic.get() &&
                        !oneShotActive && !verifiedLiveCommandFallback && isVoiceLockEnforced()
                    ) {
                        val next = pendingGuardUtterance.getAndSet(null) ?: break
                        processVerifiedGuardUtterance(next)
                    }
                } catch (t: Throwable) {
                    Log.w(VOICE_TAG, "Guard worker failed", t)
                } finally {
                    guardWorkerRunning.set(false)
                    if (pendingGuardUtterance.get() != null && vadRunning.get() && shouldRun &&
                        !isPausedForExternalMic.get() && !oneShotActive &&
                        !verifiedLiveCommandFallback && isVoiceLockEnforced() &&
                        guardWorkerRunning.compareAndSet(false, true)
                    ) {
                        runCatching {
                            guardExecutor.execute {
                                try {
                                    while (vadRunning.get() && shouldRun && !isPausedForExternalMic.get() &&
                                        !oneShotActive && !verifiedLiveCommandFallback && isVoiceLockEnforced()
                                    ) {
                                        val item = pendingGuardUtterance.getAndSet(null) ?: break
                                        processVerifiedGuardUtterance(item)
                                    }
                                } finally {
                                    guardWorkerRunning.set(false)
                                }
                            }
                        }.onFailure { guardWorkerRunning.set(false) }
                    }
                }
            }
        }.onFailure {
            guardWorkerRunning.set(false)
        }
    }

    private fun finishCapturingGuardUtterance(
        rec: AudioRecord,
        preRoll: ShortArray,
        initialNoiseFloor: Double,
        mediaBusy: Boolean
    ): ShortArray? {
        val pcm = ShortArray(VAD_FRAME_SAMPLES)
        val captured = ArrayList<Short>(preRoll.size + VAD_SAMPLE_RATE * 4)
        for (s in preRoll) captured.add(s)

        val speechStartMs = SystemClock.elapsedRealtime()
        var lastVoiceMs = speechStartMs
        val maxUtteranceMs = 3_800L
        val minSpeechMs = 380L
        val trailingSilenceMs = if (mediaBusy) 340L else 360L
        val sustainThresh = if (mediaBusy) max(240.0, initialNoiseFloor * 1.70) else max(42.0, initialNoiseFloor * 1.32)
        val minCapturedSamples = (VAD_SAMPLE_RATE * 0.36).toInt()

        while (vadRunning.get() && shouldRun && !isPausedForExternalMic.get() && !oneShotActive) {
            val now = SystemClock.elapsedRealtime()
            if (now - speechStartMs >= maxUtteranceMs) break

            val read = runCatching { rec.read(pcm, 0, pcm.size) }.getOrDefault(-1)
            if (read <= 0) {
                if (!vadRunning.get()) break
                Thread.sleep(20L)
                continue
            }
            var sumSq = 0.0
            for (i in 0 until read) {
                val s = pcm[i]
                captured.add(s)
                sumSq += s.toDouble() * s.toDouble()
            }
            val rms = sqrt(sumSq / read.toDouble())
            if (rms >= sustainThresh) {
                lastVoiceMs = now
            }
            if (now - speechStartMs >= minSpeechMs && now - lastVoiceMs >= trailingSilenceMs) {
                break
            }
        }

        if (!vadRunning.get() || captured.size < minCapturedSamples) return null
        val out = ShortArray(captured.size)
        for (i in captured.indices) out[i] = captured[i]
        return out
    }

    private fun openVerifiedCommandBubbleFromGuard(
        pct: Int,
        verificationNote: String,
        useLiveSttFallback: Boolean
    ) {
        val now = System.currentTimeMillis()
        ownerVerifiedUntilMs = now + 12_000L
        awaitingCommandUntilMs = now + 10_000L
        verifiedLiveCommandFallback = useLiveSttFallback
        if (useLiveSttFallback) {
            pendingGuardUtterance.set(null)
            vadRunning.set(false)
            currentMode = ListenMode.DIRECT_STT
            recognitionInFlight = true
            val recToClose = synchronized(vadLock) {
                activeAudioRecord.also { activeAudioRecord = null }
            }
            runCatching { recToClose?.stop() }
            runCatching { recToClose?.release() }
            val vt = vadThread
            vadThread = null
            if (vt != null && vt !== Thread.currentThread()) {
                vt.interrupt()
            }
        }
        mainHandler.post {
            if (!shouldRun || isPausedForExternalMic.get() || oneShotActive) {
                if (useLiveSttFallback) recognitionInFlight = false
                return@post
            }
            val curNow = System.currentTimeMillis()
            ownerVerifiedUntilMs = curNow + 12_000L
            awaitingCommandUntilMs = curNow + 10_000L
            if (!wakeChimePlayedForWindow) {
                playWakeChimeAndHaptic(soundAllowed = !isMediaPlayingExternallyOrLocally())
                wakeChimePlayedForWindow = true
            }
            _state.value = _state.value.copy(
                voiceLockActive = true,
                isVerifyingSpeaker = false,
                isAwaitingCommand = true,
                lastVerificationNote = verificationNote,
                statusBadge = "Suara cocok ($pct%)! Katakan perintahmu..."
            )
            if (useLiveSttFallback) {
                mainHandler.postDelayed({
                    if (shouldRun && !isPausedForExternalMic.get() && !oneShotActive &&
                        currentMode == ListenMode.DIRECT_STT
                    ) {
                        startRecognitionSession()
                    } else {
                        recognitionInFlight = false
                    }
                }, 85L)
            }
        }
    }

    private fun processVerifiedGuardUtterance(utterance: ShortArray) {
        val verifier = speakerVerifier ?: return
        val agcUtterance = LockedVoiceGuard.applySoftAgcForSpeech(utterance)
        val alreadyAwaitingBefore = System.currentTimeMillis() < awaitingCommandUntilMs

        // Keep both isVerifyingSpeaker and isAwaitingCommand silent during background capture
        // so casual talk or strangers never cause Dynamic Island pop-up glitches.
        val ver = runBlocking { verifier.verifySpeaker(agcUtterance, currentStrictness) }
        if (!vadRunning.get() || !shouldRun || isPausedForExternalMic.get() || oneShotActive) {
            return
        }

        val pct = (ver.score * 100f).toInt().coerceIn(0, 100)
        if (!ver.verified) {
            Log.d(VOICE_TAG, "Voice Lock rejected speaker: ${ver.reason}")
            _state.value = _state.value.copy(
                isVerifyingSpeaker = false,
                isAwaitingCommand = System.currentTimeMillis() < awaitingCommandUntilMs,
                lastVerificationNote = ver.reason,
                statusBadge = if (alreadyAwaitingBefore) {
                    _state.value.statusBadge
                } else {
                    "Suara asing ditolak ($pct%)"
                }
            )
            if (!alreadyAwaitingBefore) {
                scheduleBadgeReset(1_800L)
            }
            return
        }

        _state.value = _state.value.copy(
            lastVerificationNote = ver.reason
        )

        val profile = verifier.ownerProfile.value
        val wakeScore = if (!alreadyAwaitingBefore && profile != null && profile.wakeTemplates.isNotEmpty()) {
            SpeakerVerificationEngine.matchEnrolledWakePhrase(agcUtterance, profile)
        } else {
            0f
        }
        val wakeTemplateMatched = wakeScore >= SpeakerVerificationEngine.WAKE_DTW_THRESHOLD

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            extraAudioSourceSupported &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        ) {
            var settled = false
            var outcome: ExtraAudioTranscribeOutcome? = null
            val lockObj = Object()

            val hook = LockedVoiceGuard.transcribeVerifiedPcmOnMain(
                context = appContext,
                pcmSamples = agcUtterance,
                tempTag = "guard"
            ) { res ->
                synchronized(lockObj) {
                    outcome = res
                    settled = true
                    lockObj.notifyAll()
                }
            }
            guardTranscribeCancel = hook

            val localeBudget = (LockedVoiceGuard.selectOnDeviceLocales().size.coerceAtLeast(1) * 2_400L) + 1_200L
            val deadline = SystemClock.elapsedRealtime() + localeBudget
            synchronized(lockObj) {
                while (!settled && vadRunning.get() && shouldRun &&
                    !isPausedForExternalMic.get() && !oneShotActive &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    lockObj.wait(80L)
                }
            }
            guardTranscribeCancel = null
            if (!settled) {
                hook.invoke()
            }
            if (!vadRunning.get() || !shouldRun || isPausedForExternalMic.get() || oneShotActive) {
                return
            }

            when (val res = outcome) {
                is ExtraAudioTranscribeOutcome.Success -> {
                    val waitFinish = Object()
                    var handled = false
                    var openCommandWindow = false
                    var shouldHydrateTemplate = false
                    mainHandler.post {
                        try {
                            if (shouldRun && !isPausedForExternalMic.get()) {
                                ownerVerifiedUntilMs = System.currentTimeMillis() + 12_000L
                                val candOutcome = handleTranscriptCandidates(res.candidates, isFinal = true)
                                val awaiting = System.currentTimeMillis() < awaitingCommandUntilMs
                                if (!candOutcome.dispatched && awaiting) {
                                    shouldHydrateTemplate = true
                                    openCommandWindow = true
                                } else if (!candOutcome.dispatched && wakeScore >= 0.54f) {
                                    openCommandWindow = true
                                } else {
                                    if (!candOutcome.dispatched) {
                                        ownerVerifiedUntilMs = 0L
                                    }
                                    _state.value = _state.value.copy(
                                        isVerifyingSpeaker = false,
                                        isAwaitingCommand = false,
                                        statusBadge = if (candOutcome.dispatched) {
                                            _state.value.statusBadge
                                        } else {
                                            defaultStatusBadge()
                                        }
                                    )
                                    if (candOutcome.dispatched) {
                                        scheduleBadgeReset(1_800L)
                                    }
                                }
                            }
                        } finally {
                            synchronized(waitFinish) {
                                handled = true
                                waitFinish.notifyAll()
                            }
                        }
                    }
                    synchronized(waitFinish) {
                        val hd = SystemClock.elapsedRealtime() + 1_200L
                        while (!handled && SystemClock.elapsedRealtime() < hd) {
                            waitFinish.wait(60L)
                        }
                    }
                    if (shouldHydrateTemplate && profile != null && profile.wakeTemplates.size < 3) {
                        verifier.maybeAppendWakeTemplate(agcUtterance)
                    }
                    if (openCommandWindow) {
                        openVerifiedCommandBubbleFromGuard(
                            pct = pct,
                            verificationNote = ver.reason,
                            useLiveSttFallback = true
                        )
                    }
                    return
                }
                is ExtraAudioTranscribeOutcome.NoMatch,
                is ExtraAudioTranscribeOutcome.TransientBusy,
                null -> {
                    if (alreadyAwaitingBefore || wakeTemplateMatched) {
                        openVerifiedCommandBubbleFromGuard(
                            pct = pct,
                            verificationNote = ver.reason,
                            useLiveSttFallback = true
                        )
                    } else {
                        _state.value = _state.value.copy(
                            isVerifyingSpeaker = false,
                            isAwaitingCommand = false,
                            statusBadge = defaultStatusBadge()
                        )
                    }
                    return
                }
                is ExtraAudioTranscribeOutcome.UnsupportedOrAudioError -> {
                    extraAudioSourceSupported = false
                    // Continue below using offline acoustic wake template match
                }
            }
        }

        // Universal acoustic wake path (works on Android <= 12 or when OnDeviceSpeechRecognizer isn't installed):
        // Owner already verified >= 60%; check enrolled wake phrase DTW before opening command bubble.
        if (alreadyAwaitingBefore || wakeTemplateMatched) {
            openVerifiedCommandBubbleFromGuard(
                pct = pct,
                verificationNote = ver.reason,
                useLiveSttFallback = true
            )
            return
        }

        // Keep LOCKED_AUDIO_GUARD running silently on casual speech when acoustic wake templates exist
        if (profile != null && profile.wakeTemplates.isNotEmpty()) {
            _state.value = _state.value.copy(
                isVerifyingSpeaker = false,
                isAwaitingCommand = false,
                statusBadge = defaultStatusBadge()
            )
            return
        }

        // Legacy profile without wake templates & no OnDevice EXTRA_AUDIO_SOURCE -> fallback cleanly
        vadRunning.set(false)
        currentMode = ListenMode.STOPPED
        mainHandler.post {
            if (shouldRun && !isPausedForExternalMic.get() && !oneShotActive) {
                evaluateListenMode()
            }
        }
    }

    private fun canUseSingleUtteranceAudioGuard(): Boolean {
        if (!isVoiceLockEnforced()) return false
        val hasWakeTemplates = speakerVerifier?.ownerProfile?.value?.wakeTemplates?.isNotEmpty() == true
        val canTranscribeBuffer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            extraAudioSourceSupported &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        return canTranscribeBuffer || hasWakeTemplates
    }

    private fun startLockedOneShotCapture(dictationMode: Boolean) {
        val verifier = speakerVerifier ?: run {
            oneShotActive = false
            awaitingDictation = false
            awaitingCommandUntilMs = 0L
            return
        }
        cancelLockedOneShot()
        lockedOneShotCancelFlag.set(false)

        val useDirectBufferStt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            extraAudioSourceSupported &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)

        _state.value = _state.value.copy(
            voiceLockActive = true,
            isListeningWake = true,
            isAwaitingCommand = true,
            isVerifyingSpeaker = false,
            isOneShotActive = true,
            isMediaStandby = false,
            isAwaitingDictation = dictationMode,
            statusBadge = when {
                !useDirectBufferStt -> "Kunci Suara · Ucapkan 'Halo' untuk verifikasi (60%)..."
                dictationMode -> "Kunci Suara · Ucapkan teks yang ingin diketik..."
                else -> "Kunci Suara · Katakan perintahmu..."
            }
        )

        val thread = Thread {
            try {
                // Guarantee previous AudioRecord / SpeechRecognizer HAL release finishes cleanly
                waitForBackgroundThreadsToSettle(maxWaitMs = 900L)
                Thread.sleep(190L)
                if (lockedOneShotCancelFlag.get()) return@Thread

                val cap = if (useDirectBufferStt) {
                    LockedVoiceGuard.captureSingleUtterance(
                        cancelFlag = lockedOneShotCancelFlag,
                        noSpeechTimeoutMs = 5_400L,
                        maxUtteranceAfterSpeechMs = 7_500L,
                        minSpeechDurationMs = 620L,
                        trailingSilenceMs = 560L,
                        isMediaBusyProvider = { isMediaPlayingExternallyOrLocally() }
                    )
                } else {
                    LockedVoiceGuard.captureSingleUtterance(
                        cancelFlag = lockedOneShotCancelFlag,
                        noSpeechTimeoutMs = 4_400L,
                        maxUtteranceAfterSpeechMs = 2_400L,
                        minSpeechDurationMs = 340L,
                        trailingSilenceMs = 380L,
                        isMediaBusyProvider = { isMediaPlayingExternallyOrLocally() }
                    )
                }

                if (lockedOneShotCancelFlag.get()) return@Thread
                if (cap.errorMessage != null || cap.timedOutSilent || cap.samples.isEmpty()) {
                    mainHandler.post {
                        oneShotActive = false
                        awaitingDictation = false
                        awaitingCommandUntilMs = 0L
                        _state.value = _state.value.copy(
                            isListeningWake = false,
                            isAwaitingCommand = false,
                            isVerifyingSpeaker = false,
                            isOneShotActive = false,
                            isAwaitingDictation = false,
                            statusBadge = cap.errorMessage ?: "Suara belum terdengar. Tahan Bubble untuk coba lagi."
                        )
                        scheduleBadgeReset(2_200L)
                        evaluateListenMode()
                    }
                    return@Thread
                }

                _state.value = _state.value.copy(
                    isListeningWake = false,
                    isVerifyingSpeaker = true,
                    statusBadge = "Memverifikasi suara pemilik..."
                )
                val agcSamples = LockedVoiceGuard.applySoftAgcForSpeech(cap.samples)
                val ver = runBlocking { verifier.verifySpeaker(agcSamples, currentStrictness) }
                if (lockedOneShotCancelFlag.get()) return@Thread

                val pct = (ver.score * 100f).toInt().coerceIn(0, 100)
                if (!ver.verified) {
                    playRejectedToneAndBuzz()
                    mainHandler.post {
                        oneShotActive = false
                        awaitingDictation = false
                        awaitingCommandUntilMs = 0L
                        _state.value = _state.value.copy(
                            isListeningWake = false,
                            isAwaitingCommand = false,
                            isVerifyingSpeaker = false,
                            isOneShotActive = false,
                            isAwaitingDictation = false,
                            lastVerificationNote = ver.reason,
                            statusBadge = "Akses suara ditolak ($pct%) · Bukan suara pemilik"
                        )
                        scheduleBadgeReset(2_500L)
                        evaluateListenMode()
                    }
                    return@Thread
                }

                _state.value = _state.value.copy(
                    isVerifyingSpeaker = false,
                    lastVerificationNote = ver.reason
                )

                if (useDirectBufferStt && extraAudioSourceSupported) {
                    _state.value = _state.value.copy(
                        statusBadge = "Suara pemilik cocok ($pct%) · Memproses perintah..."
                    )
                    var settled = false
                    var outcome: ExtraAudioTranscribeOutcome? = null
                    val lockObj = Object()

                    lockedTranscribeCancel = LockedVoiceGuard.transcribeVerifiedPcmOnMain(
                        context = appContext,
                        pcmSamples = cap.samples,
                        tempTag = "oneshot"
                    ) { res ->
                        synchronized(lockObj) {
                            outcome = res
                            settled = true
                            lockObj.notifyAll()
                        }
                    }

                    val deadline = SystemClock.elapsedRealtime() + 5_800L
                    synchronized(lockObj) {
                        while (!settled && !lockedOneShotCancelFlag.get() && SystemClock.elapsedRealtime() < deadline) {
                            lockObj.wait(100L)
                        }
                    }
                    if (lockedOneShotCancelFlag.get()) return@Thread

                    when (val res = outcome) {
                        is ExtraAudioTranscribeOutcome.Success -> {
                            mainHandler.post {
                                val candOutcome = handleTranscriptCandidates(res.candidates, isFinal = true)
                                val keepAwaiting = candOutcome.needFollowUp && System.currentTimeMillis() < awaitingCommandUntilMs
                                oneShotActive = false
                                awaitingDictation = false
                                _state.value = _state.value.copy(
                                    isListeningWake = false,
                                    isAwaitingCommand = keepAwaiting,
                                    isVerifyingSpeaker = false,
                                    isOneShotActive = false,
                                    isAwaitingDictation = false
                                )
                                currentMode = ListenMode.STOPPED
                                if (!candOutcome.dispatched && !keepAwaiting) {
                                    scheduleBadgeReset(1_800L)
                                }
                                evaluateListenMode()
                            }
                            return@Thread
                        }
                        is ExtraAudioTranscribeOutcome.NoMatch,
                        is ExtraAudioTranscribeOutcome.TransientBusy,
                        null -> {
                            mainHandler.post {
                                oneShotActive = false
                                awaitingDictation = false
                                awaitingCommandUntilMs = 0L
                                _state.value = _state.value.copy(
                                    isListeningWake = false,
                                    isAwaitingCommand = false,
                                    isVerifyingSpeaker = false,
                                    isOneShotActive = false,
                                    isAwaitingDictation = false,
                                    statusBadge = "Ucapan kurang jelas, coba lagi."
                                )
                                currentMode = ListenMode.STOPPED
                                scheduleBadgeReset(2_000L)
                                evaluateListenMode()
                            }
                            return@Thread
                        }
                        is ExtraAudioTranscribeOutcome.UnsupportedOrAudioError -> {
                            extraAudioSourceSupported = false
                            // Fall through to verified live SpeechRecognizer after HAL settle
                        }
                    }
                }

                // Wait for AudioRecord HAL release before opening SpeechRecognizer
                Thread.sleep(200L)
                if (lockedOneShotCancelFlag.get()) return@Thread

                // Fallback on devices without OnDeviceSpeechRecognizer EXTRA_AUDIO_SOURCE: verified single live STT turn
                mainHandler.post {
                    if (!lockedOneShotCancelFlag.get()) {
                        val now = System.currentTimeMillis()
                        ownerVerifiedUntilMs = now + 12_000L
                        awaitingCommandUntilMs = now + 10_000L
                        playWakeChimeAndHaptic(soundAllowed = !isMediaPlayingExternallyOrLocally())
                        _state.value = _state.value.copy(
                            isAwaitingCommand = true,
                            isVerifyingSpeaker = false,
                            isOneShotActive = true,
                            isAwaitingDictation = dictationMode,
                            statusBadge = if (dictationMode) {
                                "Suara cocok ($pct%)! Ucapkan pesanmu..."
                            } else {
                                "Suara cocok ($pct%)! Katakan perintahmu..."
                            }
                        )
                        startRecognitionSession()
                    }
                }
            } catch (t: Throwable) {
                Log.w(VOICE_TAG, "Locked one-shot failed", t)
                mainHandler.post {
                    oneShotActive = false
                    awaitingDictation = false
                    awaitingCommandUntilMs = 0L
                    _state.value = _state.value.copy(
                        isListeningWake = false,
                        isAwaitingCommand = false,
                        isVerifyingSpeaker = false,
                        isOneShotActive = false,
                        isAwaitingDictation = false,
                        statusBadge = defaultStatusBadge()
                    )
                    currentMode = ListenMode.STOPPED
                    evaluateListenMode()
                }
            }
        }.apply {
            name = "SyrionLockedOneShot"
            isDaemon = true
        }
        lockedOneShotThread = thread
        thread.start()
    }

    private fun cancelLockedOneShot() {
        lockedOneShotCancelFlag.set(true)
        lockedTranscribeCancel?.invoke()
        lockedTranscribeCancel = null
        val t = lockedOneShotThread
        lockedOneShotThread = null
        if (t != null && t !== Thread.currentThread()) {
            t.interrupt()
        }
    }

    private fun startSingleChatFallbackStt(
        onPartial: (String) -> Unit,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            onError("SpeechRecognizer tidak tersedia di perangkat ini.")
            return
        }
        stopRecognizerInternal()
        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        if (rec == null) {
            onError("Layanan suara sedang sibuk, coba lagi.")
            return
        }
        val sessionId = ++activeSessionSeq
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionId == activeSessionSeq) onPartial("Mendengarkan...")
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (sessionId != activeSessionSeq) return
                stopRecognizerInternal()
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Koneksi internet diperlukan untuk Speech-to-Text"
                    SpeechRecognizer.ERROR_AUDIO -> "Mikrofon sedang digunakan app lain"
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Suara kurang jelas, coba lagi"
                    else -> "Gagal mengenali suara (kode $error)"
                }
                onError(msg)
            }

            override fun onResults(results: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                stopRecognizerInternal()
                if (text.isNotBlank()) onSuccess(text) else onError("Suara kurang jelas, coba lagi")
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (partial.isNotBlank()) onPartial(partial)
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
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 4500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1700L)
        }
        runCatching { rec.startListening(intent) }.onFailure {
            stopRecognizerInternal()
            onError("Gagal memulai pengenalan suara")
        }
    }

    private fun scheduleBadgeReset(delayMs: Long) {
        badgeResetRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            badgeResetRunnable = null
            if (!oneShotActive && !_state.value.isAwaitingCommand && !_state.value.isVerifyingSpeaker) {
                _state.value = _state.value.copy(
                    statusBadge = if (shouldRun) defaultStatusBadge() else ""
                )
            }
        }
        badgeResetRunnable = r
        mainHandler.postDelayed(r, delayMs)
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
        var lastConfirmedPartialWake: WakeParseResult? = null
        var lastConfirmedPartialWakeText = ""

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
                partialWakeCommitRunnable?.let { mainHandler.removeCallbacks(it) }
                partialWakeCommitRunnable = null

                // Recover a genuine partial wake ("Hello Shirian" / "Halo Siri") if final drops into NO_MATCH/TIMEOUT
                val recoveredWake = lastConfirmedPartialWake
                if (!oneShotActive && recoveredWake != null &&
                    (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                ) {
                    val outcome = handleTriggeredWake(lastConfirmedPartialWakeText, recoveredWake, isFinal = true)
                    finishRecognitionShot(
                        continueFollowUp = outcome.needFollowUp,
                        wasCommandDispatched = outcome.dispatched,
                        restartDelayMs = 140L
                    )
                    return
                }

                val mediaInterrupted = !oneShotActive && (isMediaBusyWithHysteresis() || isAudioCallOrRecordingBusy())
                val isHardMicOrBinderError = !mediaInterrupted && (
                    error == SpeechRecognizer.ERROR_AUDIO ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                        error == SpeechRecognizer.ERROR_CLIENT ||
                        error == 12 || error == 13
                    )

                if (isHardMicOrBinderError) {
                    consecutiveHardErrors++
                } else if (mediaInterrupted || error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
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
                    mediaInterrupted -> 200L
                    isHardMicOrBinderError -> computeErrorBackoffDelay()
                    error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 110L
                    error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 1_400L
                    else -> 360L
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
                partialWakeCommitRunnable?.let { mainHandler.removeCallbacks(it) }
                partialWakeCommitRunnable = null
                consecutiveHardErrors = 0
                errorBackoffUntilMs = 0L
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                var needFollowUp = false
                var commandDispatchedInSession = false
                if (matches.isNotEmpty()) {
                    val outcome = handleTranscriptCandidates(matches, isFinal = true)
                    needFollowUp = outcome.needFollowUp
                    commandDispatchedInSession = outcome.dispatched
                } else if (lastConfirmedPartialWake != null) {
                    val outcome = handleTriggeredWake(
                        lastConfirmedPartialWakeText,
                        lastConfirmedPartialWake!!,
                        isFinal = true
                    )
                    needFollowUp = outcome.needFollowUp
                    commandDispatchedInSession = outcome.dispatched
                }
                finishRecognitionShot(
                    continueFollowUp = needFollowUp,
                    wasCommandDispatched = commandDispatchedInSession,
                    restartDelayMs = 120L
                )
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (sessionId != activeSessionSeq) return
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                if (matches.isEmpty()) return
                activeSpeechHeardInSession = true
                if (!awaitingDictation) {
                    val matched = matches.asSequence().mapNotNull { cand ->
                        val w = VoiceCommandParser.parseWakeWordTrigger(cand)
                        if (w.triggered) cand to w else null
                    }.firstOrNull()
                    if (matched != null) {
                        lastConfirmedPartialWakeText = matched.first
                        lastConfirmedPartialWake = matched.second
                        if (!oneShotActive && System.currentTimeMillis() >= awaitingCommandUntilMs) {
                            partialWakeCommitRunnable?.let { mainHandler.removeCallbacks(it) }
                            val commitTask = Runnable {
                                partialWakeCommitRunnable = null
                                val wake = lastConfirmedPartialWake ?: return@Runnable
                                if (sessionId != activeSessionSeq || !shouldRun || isPausedForExternalMic.get() ||
                                    oneShotActive || voiceChallengeActive.get()
                                ) {
                                    return@Runnable
                                }
                                lastConfirmedPartialWake = null
                                val outcome = handleTriggeredWake(lastConfirmedPartialWakeText, wake, isFinal = true)
                                if (!voiceChallengeActive.get()) {
                                    finishRecognitionShot(
                                        continueFollowUp = outcome.needFollowUp,
                                        wasCommandDispatched = outcome.dispatched,
                                        restartDelayMs = 120L
                                    )
                                }
                            }
                            partialWakeCommitRunnable = commitTask
                            mainHandler.postDelayed(commitTask, 260L)
                        }
                    } else if (!oneShotActive && System.currentTimeMillis() >= awaitingCommandUntilMs) {
                        // Latest partial updated away from wake phrase (casual speech) -> clear immediately
                        partialWakeCommitRunnable?.let { mainHandler.removeCallbacks(it) }
                        partialWakeCommitRunnable = null
                        lastConfirmedPartialWake = null
                        lastConfirmedPartialWakeText = ""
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
                if (awaiting) 1800L else 450L
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                if (awaiting) 1150L else 480L
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                if (awaiting) 900L else 350L
            )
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
        if (voiceChallengeActive.get()) {
            oneShotActive = false
            awaitingDictation = false
            recognitionInFlight = false
            return
        }
        if (continueFollowUp && (!isVoiceLockEnforced() || System.currentTimeMillis() < ownerVerifiedUntilMs) &&
            !isPausedForExternalMic.get() && awaiting && (shouldRun || oneShotActive)
        ) {
            pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
            val followUpTask = Runnable {
                pendingRestartRunnable = null
                if (!isPausedForExternalMic.get() && !voiceChallengeActive.get() &&
                    !isAudioCallOrRecordingBusy() && (shouldRun || oneShotActive)
                ) {
                    startRecognitionSession()
                } else {
                    recognitionInFlight = false
                    oneShotActive = false
                    awaitingDictation = false
                }
            }
            pendingRestartRunnable = followUpTask
            mainHandler.postDelayed(followUpTask, 280L)
            return
        }

        oneShotActive = false
        awaitingDictation = false
        vadCooldownUntilMs = System.currentTimeMillis() + if (wasCommandDispatched) 950L else 220L
        recognitionInFlight = false
        if (!awaiting) {
            verifiedLiveCommandFallback = false
            ownerVerifiedUntilMs = 0L
        }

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
            voiceLockActive = isVoiceLockEnforced(),
            statusBadge = if (awaiting) "Syrion aktif · Katakan perintahmu..." else defaultStatusBadge()
        )

        val stillInVerifiedWindow = verifiedLiveCommandFallback &&
            awaiting &&
            System.currentTimeMillis() < ownerVerifiedUntilMs
        if (canUseSingleUtteranceAudioGuard() && !stillInVerifiedWindow) {
            currentMode = ListenMode.STOPPED
            evaluateListenMode()
            return
        }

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

    internal fun processTranscriptForTest(candidates: List<String>, isFinal: Boolean): Boolean {
        return handleTranscriptCandidates(candidates, isFinal).dispatched
    }

    private fun handleTriggeredWake(fullText: String, wake: WakeParseResult, isFinal: Boolean): CandidateOutcome {
        val now = System.currentTimeMillis()
        if (now >= awaitingCommandUntilMs) {
            wakeChimePlayedForWindow = false
        }

        // Wait for confirmed final wake recognition before opening awaiting window or Dynamic Island
        // so casual conversation or transient partial ASR mishears never glitch Dynamic Island.
        if (!isFinal) {
            if (now < awaitingCommandUntilMs && wake.trailingCommand.isNotBlank()) {
                _state.value = _state.value.copy(
                    lastHeardText = wake.trailingCommand,
                    statusBadge = "Mendengarkan: \"${wake.trailingCommand}\""
                )
            }
            return CandidateOutcome(needFollowUp = false, dispatched = false)
        }

        if (isVoiceLockEnforced() && !oneShotActive && now >= ownerVerifiedUntilMs) {
            // Single-mic serialized Voice Lock gate (when EXTRA_AUDIO_SOURCE isn't supported):
            // SpeechRecognizer stops cleanly first, then AudioRecord runs a fast 60% CAM++ challenge
            // before opening Dynamic Island or dispatching any trailing command.
            startSerializedVoiceChallenge(pendingCommand = wake.trailingCommand)
            return CandidateOutcome(needFollowUp = false, dispatched = false)
        }

        return if (wake.trailingCommand.isBlank()) {
            if (!wakeChimePlayedForWindow) {
                playWakeChimeAndHaptic(soundAllowed = true)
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
            if (!wakeChimePlayedForWindow) {
                playWakeChimeAndHaptic(soundAllowed = true)
            }
            wakeChimePlayedForWindow = false
            awaitingCommandUntilMs = 0L
            oneShotActive = false
            dispatchCommand(wake.trailingCommand)
            CandidateOutcome(needFollowUp = false, dispatched = true)
        }
    }

    private fun startSerializedVoiceChallenge(pendingCommand: String) {
        val verifier = speakerVerifier ?: return
        if (voiceChallengeActive.getAndSet(true)) return
        voiceChallengeCancelFlag.set(false)

        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
        verifyPopupCloseRunnable?.let { mainHandler.removeCallbacks(it) }
        verifyPopupCloseRunnable = null
        stopRecognizerInternal()
        recognitionInFlight = false
        currentMode = ListenMode.STOPPED
        awaitingCommandUntilMs = 0L

        // Pop up Dynamic Island / Voice Island immediately in verifying state so user sees
        // verification started as soon as "Hello Sirian" is recognized.
        _state.value = _state.value.copy(
            voiceLockActive = true,
            isListeningWake = false,
            isAwaitingCommand = false,
            isVerifyingSpeaker = true,
            lastHeardText = "Ucapkan \"Halo\" atau kata apapun untuk verifikasi...",
            statusBadge = "Memverifikasi suara pemilik..."
        )
        playWakeChimeAndHaptic(soundAllowed = false)

        val thread = Thread {
            try {
                // Brief pause for SpeechRecognizer binder release; captureSingleUtterance also retries HAL
                Thread.sleep(110L)
                if (voiceChallengeCancelFlag.get() || !shouldRun || isPausedForExternalMic.get()) return@Thread

                val cap = LockedVoiceGuard.captureSingleUtterance(
                    cancelFlag = voiceChallengeCancelFlag,
                    noSpeechTimeoutMs = 4_500L,
                    maxUtteranceAfterSpeechMs = 2_200L,
                    minSpeechDurationMs = 340L,
                    trailingSilenceMs = 380L,
                    isMediaBusyProvider = { isMediaPlayingExternallyOrLocally() },
                    onSpeechStarted = {
                        mainHandler.post {
                            if (!voiceChallengeCancelFlag.get() && voiceChallengeActive.get()) {
                                _state.value = _state.value.copy(
                                    lastHeardText = "Mengecek ciri suara (60%)...",
                                    statusBadge = "Menganalisis suara pemilik..."
                                )
                            }
                        }
                    }
                )

                if (voiceChallengeCancelFlag.get() || !shouldRun || isPausedForExternalMic.get()) return@Thread
                if (cap.errorMessage != null || cap.timedOutSilent || cap.samples.isEmpty()) {
                    mainHandler.post {
                        ownerVerifiedUntilMs = 0L
                        awaitingCommandUntilMs = 0L
                        _state.value = _state.value.copy(
                            isVerifyingSpeaker = true,
                            isAwaitingCommand = false,
                            lastHeardText = "Menutup verifikasi...",
                            statusBadge = cap.errorMessage ?: "Suara verifikasi tidak terdengar"
                        )
                        val closeTask = Runnable {
                            verifyPopupCloseRunnable = null
                            voiceChallengeActive.set(false)
                            _state.value = _state.value.copy(
                                isVerifyingSpeaker = false,
                                isAwaitingCommand = false,
                                lastHeardText = "",
                                statusBadge = defaultStatusBadge()
                            )
                            if (shouldRun && !isPausedForExternalMic.get() && !oneShotActive) {
                                evaluateListenMode()
                            }
                        }
                        verifyPopupCloseRunnable = closeTask
                        mainHandler.postDelayed(closeTask, 750L)
                    }
                    return@Thread
                }

                val boostedSamples = LockedVoiceGuard.applySoftAgcForSpeech(cap.samples)
                val ver = runBlocking { verifier.verifySpeaker(boostedSamples, currentStrictness) }
                if (voiceChallengeCancelFlag.get() || !shouldRun || isPausedForExternalMic.get()) return@Thread

                val pct = (ver.score * 100f).toInt().coerceIn(0, 100)
                if (!ver.verified) {
                    playRejectedToneAndBuzz()
                    mainHandler.post {
                        ownerVerifiedUntilMs = 0L
                        awaitingCommandUntilMs = 0L
                        _state.value = _state.value.copy(
                            isVerifyingSpeaker = true,
                            isAwaitingCommand = false,
                            lastVerificationNote = ver.reason,
                            lastHeardText = "Bukan suara pemilik · Menutup...",
                            statusBadge = "Suara asing ditolak ($pct%)"
                        )
                        val closeTask = Runnable {
                            verifyPopupCloseRunnable = null
                            voiceChallengeActive.set(false)
                            _state.value = _state.value.copy(
                                isVerifyingSpeaker = false,
                                isAwaitingCommand = false,
                                lastHeardText = "",
                                statusBadge = defaultStatusBadge()
                            )
                            if (shouldRun && !isPausedForExternalMic.get() && !oneShotActive) {
                                evaluateListenMode()
                            }
                        }
                        verifyPopupCloseRunnable = closeTask
                        mainHandler.postDelayed(closeTask, 950L)
                    }
                    return@Thread
                }

                // Wait briefly for AudioRecord HAL release before reopening SpeechRecognizer
                Thread.sleep(150L)
                if (voiceChallengeCancelFlag.get() || !shouldRun || isPausedForExternalMic.get()) return@Thread

                mainHandler.post {
                    voiceChallengeActive.set(false)
                    if (!shouldRun || isPausedForExternalMic.get()) return@post
                    val now = System.currentTimeMillis()
                    if (pendingCommand.isNotBlank()) {
                        _state.value = _state.value.copy(
                            isVerifyingSpeaker = false,
                            lastVerificationNote = ver.reason
                        )
                        dispatchCommand(pendingCommand)
                        vadCooldownUntilMs = now + 900L
                        mainHandler.postDelayed({
                            if (shouldRun && !isPausedForExternalMic.get() && !oneShotActive && !voiceChallengeActive.get()) {
                                evaluateListenMode()
                            }
                        }, 300L)
                    } else {
                        playWakeChimeAndHaptic(soundAllowed = !isMediaPlayingExternallyOrLocally())
                        wakeChimePlayedForWindow = true
                        ownerVerifiedUntilMs = now + 12_000L
                        awaitingCommandUntilMs = now + 10_000L
                        verifiedLiveCommandFallback = true
                        currentMode = ListenMode.DIRECT_STT
                        _state.value = _state.value.copy(
                            isVerifyingSpeaker = false,
                            isAwaitingCommand = true,
                            lastVerificationNote = ver.reason,
                            lastHeardText = "",
                            statusBadge = "Suara cocok ($pct%)! Katakan perintahmu..."
                        )
                        startRecognitionSession()
                    }
                }
            } catch (t: Throwable) {
                Log.w(VOICE_TAG, "Serialized voice challenge failed", t)
                mainHandler.post {
                    voiceChallengeActive.set(false)
                    _state.value = _state.value.copy(
                        isVerifyingSpeaker = false,
                        isAwaitingCommand = false,
                        lastHeardText = "",
                        statusBadge = defaultStatusBadge()
                    )
                    if (shouldRun && !isPausedForExternalMic.get() && !oneShotActive) {
                        evaluateListenMode()
                    }
                }
            }
        }.apply {
            name = "SyrionVoiceChallenge"
            isDaemon = true
        }
        voiceChallengeThread = thread
        thread.start()
    }

    private fun cancelVoiceChallenge() {
        voiceChallengeCancelFlag.set(true)
        voiceChallengeActive.set(false)
        verifyPopupCloseRunnable?.let { mainHandler.removeCallbacks(it) }
        verifyPopupCloseRunnable = null
        val t = voiceChallengeThread
        voiceChallengeThread = null
        if (t != null && t !== Thread.currentThread()) {
            t.interrupt()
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
        ownerVerifiedUntilMs = 0L
        verifiedLiveCommandFallback = false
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
        partialWakeCommitRunnable?.let { mainHandler.removeCallbacks(it) }
        partialWakeCommitRunnable = null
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

    private fun playRejectedToneAndBuzz() {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 65)
            tg.startTone(ToneGenerator.TONE_SUP_ERROR, 140)
            mainHandler.postDelayed({ runCatching { tg.release() } }, 240L)
        }
        runCatching {
            val pattern = longArrayOf(0L, 35L, 55L, 45L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                @Suppress("DEPRECATION")
                val v = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                val v = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.vibrate(pattern, -1)
            }
        }
    }

    fun release() {
        shouldRun = false
        oneShotActive = false
        awaitingDictation = false
        ownerVerifiedUntilMs = 0L
        cancelVoiceChallenge()
        cancelLockedOneShot()
        cancelLockedChatVoiceCapture()
        unregisterMediaPlaybackMonitor()
        stopPassiveVadLoop()
        runCatching { guardExecutor.shutdownNow() }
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

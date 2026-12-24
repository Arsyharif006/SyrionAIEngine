package com.example.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.sqrt

private const val GUARD_TAG = "LockedVoiceGuard"

data class UtteranceCaptureResult(
    val samples: ShortArray,
    val timedOutSilent: Boolean,
    val errorMessage: String? = null
)

sealed class ExtraAudioTranscribeOutcome {
    data class Success(val candidates: List<String>) : ExtraAudioTranscribeOutcome()
    data class NoMatch(val errorCode: Int) : ExtraAudioTranscribeOutcome()
    data class TransientBusy(val errorCode: Int) : ExtraAudioTranscribeOutcome()
    data class UnsupportedOrAudioError(val errorCode: Int, val detail: String) : ExtraAudioTranscribeOutcome()
}

/**
 * Helper for zero-loophole Voice Lock audio capture and Android 13+ (API 33+)
 * pre-recorded PCM transcription via `RecognizerIntent.EXTRA_AUDIO_SOURCE`.
 */
object LockedVoiceGuard {

    private val unsupportedOnDeviceLocales = ConcurrentHashMap.newKeySet<String>()
    private val probeExecutor by lazy { Executors.newSingleThreadExecutor() }
    @Volatile
    private var preferredOnDeviceLocale: String? = null
    @Volatile
    private var installedOnDeviceLocales: Set<String>? = null
    private val localeProbeStarted = AtomicBoolean(false)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun warmUpOnDeviceLocaleSupport(context: Context) {
        if (!localeProbeStarted.compareAndSet(false, true)) return
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return
        Handler(Looper.getMainLooper()).post {
            val rec = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
                ?: return@post
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            }
            runCatching {
                rec.checkRecognitionSupport(
                    intent,
                    probeExecutor,
                    object : RecognitionSupportCallback {
                        override fun onSupportResult(recognitionSupport: RecognitionSupport) {
                            val installed = recognitionSupport.installedOnDeviceLanguages
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .toSet()
                            if (installed.isNotEmpty()) {
                                installedOnDeviceLocales = installed
                                if (preferredOnDeviceLocale == null) {
                                    preferredOnDeviceLocale = when {
                                        installed.any { it.equals("id-ID", ignoreCase = true) } -> "id-ID"
                                        installed.any { it.equals("en-US", ignoreCase = true) } -> "en-US"
                                        else -> installed.firstOrNull()
                                    }
                                }
                            }
                            Handler(Looper.getMainLooper()).post { runCatching { rec.destroy() } }
                        }

                        override fun onError(error: Int) {
                            Handler(Looper.getMainLooper()).post { runCatching { rec.destroy() } }
                        }
                    }
                )
            }.onFailure {
                runCatching { rec.destroy() }
            }
        }
    }

    fun selectOnDeviceLocales(): List<String> {
        val installed = installedOnDeviceLocales
        val defaults = listOf("id-ID", "en-US")
        val base = buildList {
            preferredOnDeviceLocale?.let { add(it) }
            if (installed != null) {
                for (loc in defaults) {
                    if (installed.any { it.equals(loc, ignoreCase = true) } && none { it.equals(loc, ignoreCase = true) }) {
                        add(loc)
                    }
                }
            }
            for (loc in defaults) {
                if (none { it.equals(loc, ignoreCase = true) }) {
                    add(loc)
                }
            }
        }
        val filtered = base.filterNot { loc -> unsupportedOnDeviceLocales.contains(loc) }
        return if (filtered.isNotEmpty()) filtered else {
            unsupportedOnDeviceLocales.clear()
            base
        }
    }

    fun copyRingTailShorts(ring: ShortArray, writeIdx: Int, sampleCount: Int): ShortArray {
        if (sampleCount <= 0 || ring.isEmpty()) return ShortArray(0)
        val count = sampleCount.coerceAtMost(ring.size)
        val start = (writeIdx - count + ring.size) % ring.size
        val out = ShortArray(count)
        for (i in 0 until count) {
            out[i] = ring[(start + i) % ring.size]
        }
        return out
    }

    @SuppressLint("MissingPermission")
    fun openBest16kAudioRecord(): AudioRecord? {
        val sampleRate = KaldiFbankExtractor.SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val bufferSize = max(minBuf, 640 * 8)

        val sources = listOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION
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
                return candidate
            } else {
                runCatching { candidate?.release() }
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    fun openBest16kAudioRecordWithRetry(
        cancelFlag: AtomicBoolean? = null,
        maxAttempts: Int = 4,
        retryDelayMs: Long = 75L
    ): AudioRecord? {
        for (attempt in 0 until maxAttempts) {
            if (cancelFlag?.get() == true) return null
            val rec = openBest16kAudioRecord()
            if (rec != null) return rec
            if (attempt + 1 < maxAttempts) {
                try {
                    Thread.sleep(retryDelayMs)
                } catch (_: InterruptedException) {
                    return null
                }
            }
        }
        return null
    }

    /**
     * Normalizes quiet far-field speech (peak RMS in 38..1100) upward so CAM++
     * extractActiveSpeech and OnDeviceSpeechRecognizer hear distant "Hello Shirian" clearly
     * while leaving silent frames and already-loud speech untouched.
     */
    fun applySoftAgcForSpeech(samples: ShortArray): ShortArray {
        if (samples.isEmpty()) return samples
        val frameSamples = 320 // 20 ms @ 16 kHz
        val frameCount = samples.size / frameSamples
        if (frameCount <= 0) return samples

        var peakRms = 0.0
        var absPeak = 0
        for (f in 0 until frameCount) {
            val start = f * frameSamples
            var sumSq = 0.0
            for (i in start until start + frameSamples) {
                val s = samples[i].toInt()
                val a = kotlin.math.abs(s)
                if (a > absPeak) absPeak = a
                sumSq += s.toDouble() * s.toDouble()
            }
            val rms = sqrt(sumSq / frameSamples.toDouble())
            if (rms > peakRms) peakRms = rms
        }

        if (peakRms < 38.0 || peakRms >= 1100.0 || absPeak <= 0) {
            return samples
        }

        val targetGain = (1800.0 / peakRms).coerceIn(1.0, 5.5)
        val maxSafeGain = 30_000.0 / absPeak.toDouble()
        val gain = kotlin.math.min(targetGain, maxSafeGain)
        if (gain <= 1.15) return samples

        return ShortArray(samples.size) { i ->
            (samples[i] * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    /**
     * Appends trailing zero-padded silence so Android OnDeviceSpeechRecognizer reliably
     * detects end-of-speech instead of timing out at PFD EOF.
     */
    fun appendTrailingSilence(samples: ShortArray, silenceMs: Int = 650): ShortArray {
        val padCount = ((KaldiFbankExtractor.SAMPLE_RATE * silenceMs) / 1000).coerceAtLeast(0)
        if (padCount == 0) return samples
        val out = ShortArray(samples.size + padCount)
        samples.copyInto(out)
        return out
    }

    /**
     * Prepends brief leading silence + appends trailing silence around 16 kHz speech PCM
     * so on-device ASR estimators lock cleanly onto the utterance onset ("Hello...").
     */
    fun padPcmForAsr(
        samples: ShortArray,
        leadingSilenceMs: Int = 180,
        trailingSilenceMs: Int = 600
    ): ShortArray {
        val leadCount = ((KaldiFbankExtractor.SAMPLE_RATE * leadingSilenceMs) / 1000).coerceAtLeast(0)
        val trailCount = ((KaldiFbankExtractor.SAMPLE_RATE * trailingSilenceMs) / 1000).coerceAtLeast(0)
        if (leadCount == 0 && trailCount == 0) return samples
        val out = ShortArray(leadCount + samples.size + trailCount)
        samples.copyInto(out, destinationOffset = leadCount)
        return out
    }

    /**
     * Captures a single utterance via AudioRecord with a 480ms pre-roll buffer,
     * adaptive noise floor VAD, and clean silence endpointing.
     */
    @SuppressLint("MissingPermission")
    fun captureSingleUtterance(
        cancelFlag: AtomicBoolean,
        noSpeechTimeoutMs: Long = 4_800L,
        maxUtteranceAfterSpeechMs: Long = 6_200L,
        minSpeechDurationMs: Long = 680L,
        trailingSilenceMs: Long = 580L,
        isMediaBusyProvider: () -> Boolean = { false },
        onSpeechStarted: () -> Unit = {}
    ): UtteranceCaptureResult {
        val rec = openBest16kAudioRecordWithRetry(cancelFlag = cancelFlag)
            ?: return UtteranceCaptureResult(
                samples = ShortArray(0),
                timedOutSilent = false,
                errorMessage = "Mikrofon sedang sibuk atau tidak dapat dibuka."
            )

        val frameSamples = 640 // 40ms @ 16kHz
        val pcm = ShortArray(frameSamples)
        val preRollSize = 7_680 // 480ms pre-roll
        val preRollRing = ShortArray(preRollSize)
        var ringWriteIdx = 0
        var ringFilled = 0

        val captured = ArrayList<Short>(KaldiFbankExtractor.SAMPLE_RATE * 6)
        var noiseFloorRms = 65.0
        var consecutiveVoiceFrames = 0
        var speechDetected = false
        var speechStartedAtMs = 0L
        var lastVoiceAtMs = 0L
        val sessionStartedAtMs = SystemClock.elapsedRealtime()

        try {
            rec.startRecording()
            while (!cancelFlag.get()) {
                val now = SystemClock.elapsedRealtime()
                if (!speechDetected && now - sessionStartedAtMs >= noSpeechTimeoutMs) {
                    return UtteranceCaptureResult(ShortArray(0), timedOutSilent = true)
                }
                if (speechDetected && now - speechStartedAtMs >= maxUtteranceAfterSpeechMs) {
                    break
                }

                val read = runCatching { rec.read(pcm, 0, pcm.size) }.getOrDefault(-1)
                if (read <= 0) {
                    Thread.sleep(25L)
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
                val mediaBusy = isMediaBusyProvider()
                val requiredRms = if (mediaBusy) max(260.0, noiseFloorRms * 1.90) else max(52.0, noiseFloorRms * 1.50)
                val isSpeechBand = (zcr in 0.010..0.52) || (rms >= requiredRms * 1.35)

                if (!speechDetected) {
                    for (i in 0 until read) {
                        preRollRing[ringWriteIdx] = pcm[i]
                        ringWriteIdx = (ringWriteIdx + 1) % preRollSize
                        if (ringFilled < preRollSize) ringFilled++
                    }
                    if (rms >= requiredRms && isSpeechBand) {
                        consecutiveVoiceFrames++
                        if (consecutiveVoiceFrames >= 2) {
                            speechDetected = true
                            speechStartedAtMs = now
                            lastVoiceAtMs = now
                            val preRoll = copyRingTailShorts(preRollRing, ringWriteIdx, ringFilled)
                            for (s in preRoll) captured.add(s)
                            onSpeechStarted()
                        }
                    } else {
                        consecutiveVoiceFrames = 0
                        val alpha = if (rms < noiseFloorRms) 0.18 else 0.05
                        noiseFloorRms = ((1.0 - alpha) * noiseFloorRms + alpha * rms).coerceIn(32.0, 950.0)
                    }
                } else {
                    for (i in 0 until read) captured.add(pcm[i])
                    if (rms >= requiredRms * 0.78 && isSpeechBand) {
                        lastVoiceAtMs = now
                    }
                    if (now - speechStartedAtMs >= minSpeechDurationMs &&
                        now - lastVoiceAtMs >= trailingSilenceMs
                    ) {
                        break
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(GUARD_TAG, "captureSingleUtterance failed", t)
            return UtteranceCaptureResult(
                samples = ShortArray(0),
                timedOutSilent = false,
                errorMessage = t.localizedMessage ?: "Gagal merekam suara"
            )
        } finally {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }

        if (cancelFlag.get() || !speechDetected || captured.isEmpty()) {
            return UtteranceCaptureResult(ShortArray(0), timedOutSilent = !cancelFlag.get())
        }

        val out = ShortArray(captured.size)
        for (i in captured.indices) out[i] = captured[i]
        return UtteranceCaptureResult(samples = out, timedOutSilent = false)
    }

    /**
     * Transcribes an already speaker-verified 16 kHz PCM buffer using Android 13+
     * `RecognizerIntent.EXTRA_AUDIO_SOURCE` backed by a seekable temp PCM file so
     * no second speaker can inject audio between verification and transcription.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun transcribeVerifiedPcmOnMain(
        context: Context,
        pcmSamples: ShortArray,
        tempTag: String,
        timeoutMs: Long = 2_200L,
        onFinished: (ExtraAudioTranscribeOutcome) -> Unit
    ): () -> Unit {
        val mainHandler = Handler(Looper.getMainLooper())
        val settled = AtomicBoolean(false)
        var recognizer: SpeechRecognizer? = null
        var pfd: ParcelFileDescriptor? = null
        var tempFile: File? = null
        var timeoutRunnable: Runnable? = null

        fun cleanup() {
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            timeoutRunnable = null
            runCatching {
                recognizer?.stopListening()
                recognizer?.cancel()
                recognizer?.destroy()
            }
            recognizer = null
            runCatching { pfd?.close() }
            pfd = null
            runCatching { tempFile?.delete() }
            tempFile = null
        }

        fun finishOnce(outcome: ExtraAudioTranscribeOutcome) {
            if (!settled.compareAndSet(false, true)) return
            mainHandler.post {
                cleanup()
                onFinished(outcome)
            }
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context) ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            finishOnce(
                ExtraAudioTranscribeOutcome.UnsupportedOrAudioError(
                    -1,
                    "On-device SpeechRecognizer tidak tersedia untuk EXTRA_AUDIO_SOURCE"
                )
            )
            return { settled.set(true) }
        }

        warmUpOnDeviceLocaleSupport(context)

        val agcPcm = applySoftAgcForSpeech(pcmSamples)
        val paddedPcm = padPcmForAsr(agcPcm, leadingSilenceMs = 180, trailingSilenceMs = 600)
        val pcmBytes = KaldiFbankExtractor.pcmShortsToLittleEndianBytes(paddedPcm)
        val file = runCatching {
            File(context.cacheDir, "syrion_verified_${tempTag}_${System.currentTimeMillis()}.pcm").also { f ->
                FileOutputStream(f).use { fos -> fos.write(pcmBytes) }
            }
        }.getOrNull()
        if (file == null) {
            finishOnce(ExtraAudioTranscribeOutcome.TransientBusy(-2))
            return { settled.set(true) }
        }
        tempFile = file

        val locales = selectOnDeviceLocales()
        var hadAnyPartialAcrossLocales = false

        fun launchOnDeviceAttempt(localeIdx: Int) {
            if (settled.get()) {
                cleanup()
                return
            }
            val localeTag = locales.getOrElse(localeIdx) { "en-US" }
            runCatching { pfd?.close() }
            val fd = runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }.getOrNull()
            if (fd == null) {
                finishOnce(ExtraAudioTranscribeOutcome.TransientBusy(-3))
                return
            }
            pfd = fd

            // CRITICAL: Only createOnDeviceSpeechRecognizer reads EXTRA_AUDIO_SOURCE from PFD
            // without opening the hardware microphone. Network createSpeechRecognizer ignores
            // EXTRA_AUDIO_SOURCE on most Android phones and steals/collides with the live mic.
            val rec = runCatching {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            }.getOrNull()
            if (rec == null) {
                finishOnce(ExtraAudioTranscribeOutcome.UnsupportedOrAudioError(-4, "Gagal membuat OnDeviceSpeechRecognizer"))
                return
            }

            runCatching {
                recognizer?.cancel()
                recognizer?.destroy()
            }
            recognizer = rec
            var anyPartialOrBegin = false

            fun retryOrFinish(outcome: ExtraAudioTranscribeOutcome) {
                if (settled.get()) return
                val canTryNextLocale = localeIdx + 1 < locales.size && (
                    outcome is ExtraAudioTranscribeOutcome.NoMatch ||
                        outcome is ExtraAudioTranscribeOutcome.UnsupportedOrAudioError ||
                        outcome is ExtraAudioTranscribeOutcome.TransientBusy
                    )
                if (canTryNextLocale) {
                    launchOnDeviceAttempt(localeIdx + 1)
                } else {
                    finishOnce(outcome)
                }
            }

            rec.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {
                    anyPartialOrBegin = true
                    hadAnyPartialAcrossLocales = true
                }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    if (error == 12 || error == 13) { // ERROR_LANGUAGE_NOT_SUPPORTED / UNAVAILABLE
                        unsupportedOnDeviceLocales.add(localeTag)
                    }
                    if (error == 12 || error == 13 ||
                        (!anyPartialOrBegin && (
                            error == SpeechRecognizer.ERROR_AUDIO ||
                                error == SpeechRecognizer.ERROR_CLIENT ||
                                error == SpeechRecognizer.ERROR_SERVER
                            ))
                    ) {
                        retryOrFinish(
                            ExtraAudioTranscribeOutcome.UnsupportedOrAudioError(
                                error,
                                "OnDeviceSpeechRecognizer tidak mendukung EXTRA_AUDIO_SOURCE/$localeTag (kode $error)"
                            )
                        )
                    } else if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        if (!anyPartialOrBegin && !hadAnyPartialAcrossLocales) {
                            retryOrFinish(
                                ExtraAudioTranscribeOutcome.UnsupportedOrAudioError(
                                    error,
                                    "OnDeviceSpeechRecognizer tidak membaca buffer (kode $error)"
                                )
                            )
                        } else {
                            retryOrFinish(ExtraAudioTranscribeOutcome.NoMatch(error))
                        }
                    } else if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                        error == SpeechRecognizer.ERROR_NETWORK ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    ) {
                        retryOrFinish(ExtraAudioTranscribeOutcome.TransientBusy(error))
                    } else {
                        retryOrFinish(ExtraAudioTranscribeOutcome.NoMatch(error))
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.map { it.trim() }
                        ?.filter { it.isNotBlank() }
                        .orEmpty()
                    if (matches.isNotEmpty()) {
                        preferredOnDeviceLocale = localeTag
                        finishOnce(ExtraAudioTranscribeOutcome.Success(matches))
                    } else if (!anyPartialOrBegin && !hadAnyPartialAcrossLocales) {
                        retryOrFinish(
                            ExtraAudioTranscribeOutcome.UnsupportedOrAudioError(
                                SpeechRecognizer.ERROR_NO_MATCH,
                                "OnDeviceSpeechRecognizer mengembalikan hasil kosong"
                            )
                        )
                    } else {
                        retryOrFinish(ExtraAudioTranscribeOutcome.NoMatch(SpeechRecognizer.ERROR_NO_MATCH))
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        anyPartialOrBegin = true
                        hadAnyPartialAcrossLocales = true
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 500L)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, fd)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, KaldiFbankExtractor.SAMPLE_RATE)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            }

            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            val wd = Runnable {
                retryOrFinish(ExtraAudioTranscribeOutcome.TransientBusy(-5))
            }
            timeoutRunnable = wd
            mainHandler.postDelayed(wd, timeoutMs)

            runCatching { rec.startListening(intent) }.onFailure { err ->
                retryOrFinish(
                    ExtraAudioTranscribeOutcome.UnsupportedOrAudioError(
                        -6,
                        err.localizedMessage ?: "startListening EXTRA_AUDIO_SOURCE gagal"
                    )
                )
            }
        }

        mainHandler.post {
            launchOnDeviceAttempt(0)
        }

        return {
            if (settled.compareAndSet(false, true)) {
                mainHandler.post { cleanup() }
            }
        }
    }
}

package com.example.assistant

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class SpeechTrimResult(
    val activeSamples: ShortArray,
    val activeDurationMs: Int,
    val peakRms: Double,
    val meanRms: Double
)

/**
 * Pure-Kotlin Kaldi-compatible 80-dimensional Log-Mel Filterbank (Fbank) extractor
 * matching `kaldi-native-fbank` defaults used by 3D-Speaker CAM++ and WeSpeaker ONNX models:
 * - 16 kHz mono PCM
 * - 25 ms frame length (400 samples), 10 ms frame shift (160 samples), 512-point FFT
 * - DC offset removal, pre-emphasis (0.97), Povey window, HTK Mel scale (20 Hz .. 8000 Hz)
 * - Utterance-level Cepstral Mean Normalization (CMN) per Mel bin
 */
object KaldiFbankExtractor {

    const val SAMPLE_RATE = 16_000
    const val FRAME_LENGTH_SAMPLES = 400 // 25 ms @ 16 kHz
    const val FRAME_SHIFT_SAMPLES = 160  // 10 ms @ 16 kHz
    const val FFT_SIZE = 512
    const val NUM_MEL_BINS = 80
    private const val PREEMPH_COEFF = 0.97f
    private const val LOW_FREQ_HZ = 20.0
    private const val HIGH_FREQ_HZ = 8000.0
    private const val LOG_ENERGY_FLOOR = 1.1920929e-7f // FLT_EPSILON

    private val poveyWindow: FloatArray by lazy {
        FloatArray(FRAME_LENGTH_SAMPLES) { n ->
            val hann = 0.5 - 0.5 * cos((2.0 * PI * n) / (FRAME_LENGTH_SAMPLES - 1))
            hann.pow(0.85).toFloat()
        }
    }

    private val melFilterBank: Array<FloatArray> by lazy {
        buildHtkMelFilterBank(
            numBins = NUM_MEL_BINS,
            fftSize = FFT_SIZE,
            sampleRate = SAMPLE_RATE,
            lowFreq = LOW_FREQ_HZ,
            highFreq = HIGH_FREQ_HZ
        )
    }

    private val fftCosTable: FloatArray by lazy {
        FloatArray(FFT_SIZE / 2) { k -> cos(-2.0 * PI * k / FFT_SIZE).toFloat() }
    }

    private val fftSinTable: FloatArray by lazy {
        FloatArray(FFT_SIZE / 2) { k -> sin(-2.0 * PI * k / FFT_SIZE).toFloat() }
    }

    /**
     * Trims leading/trailing silence and drops non-speech pauses while retaining a 60ms
     * boundary margin so phoneme onsets and releases remain intact for speaker embedding.
     */
    fun extractActiveSpeech(
        pcm: ShortArray,
        minNoiseFloor: Double = 70.0
    ): SpeechTrimResult {
        if (pcm.isEmpty()) {
            return SpeechTrimResult(ShortArray(0), 0, 0.0, 0.0)
        }
        val frameSamples = 320 // 20 ms
        val frameCount = pcm.size / frameSamples
        if (frameCount <= 0) {
            return SpeechTrimResult(ShortArray(0), 0, 0.0, 0.0)
        }

        val frameRms = DoubleArray(frameCount)
        var peakRms = 0.0
        for (f in 0 until frameCount) {
            val start = f * frameSamples
            var sumSq = 0.0
            for (i in start until start + frameSamples) {
                val s = pcm[i].toDouble()
                sumSq += s * s
            }
            val rms = sqrt(sumSq / frameSamples.toDouble())
            frameRms[f] = rms
            if (rms > peakRms) peakRms = rms
        }

        val sortedRms = frameRms.sortedArray()
        val p10 = sortedRms[(frameCount * 0.10).toInt().coerceIn(0, frameCount - 1)]
        val speechThreshold = if (p10 >= peakRms * 0.35) {
            if (peakRms >= 180.0) {
                // Clip is predominantly active voiced speech (e.g. tight VAD buffer or close speech)
                max(minNoiseFloor * 1.5, peakRms * 0.22)
            } else {
                // Steady low-level background hum with no speech modulation
                max(minNoiseFloor * 1.9, p10 * 1.6)
            }
        } else {
            val noiseFloor = max(minNoiseFloor, p10)
            min(peakRms * 0.60, max(noiseFloor * 1.75, min(peakRms * 0.24, noiseFloor * 2.8)))
        }

        val keep = BooleanArray(frameCount)
        val padFrames = 3 // 60 ms margin on both sides
        for (f in 0 until frameCount) {
            if (frameRms[f] >= speechThreshold) {
                val from = (f - padFrames).coerceAtLeast(0)
                val to = (f + padFrames).coerceAtMost(frameCount - 1)
                for (k in from..to) {
                    keep[k] = true
                }
            }
        }

        // Fill tiny gaps <= 6 frames (120 ms) between voiced segments for natural rhythm
        var lastTrue = -1
        for (f in 0 until frameCount) {
            if (keep[f]) {
                if (lastTrue >= 0 && f - lastTrue in 2..7) {
                    for (gap in (lastTrue + 1) until f) {
                        keep[gap] = true
                    }
                }
                lastTrue = f
            }
        }

        val keptCount = keep.count { it }
        if (keptCount == 0) {
            return SpeechTrimResult(ShortArray(0), 0, peakRms, 0.0)
        }

        val out = ShortArray(keptCount * frameSamples)
        var writePos = 0
        var sumActiveRms = 0.0
        for (f in 0 until frameCount) {
            if (keep[f]) {
                val srcStart = f * frameSamples
                pcm.copyInto(out, destinationOffset = writePos, startIndex = srcStart, endIndex = srcStart + frameSamples)
                writePos += frameSamples
                sumActiveRms += frameRms[f]
            }
        }
        val activeMs = (out.size * 1000) / SAMPLE_RATE
        return SpeechTrimResult(
            activeSamples = out,
            activeDurationMs = activeMs,
            peakRms = peakRms,
            meanRms = sumActiveRms / keptCount.toDouble()
        )
    }

    /**
     * Computes Kaldi-style 80-bin Log-Mel Fbank matrix of shape [numFrames, 80]
     * flattened in row-major order for direct ONNX tensor [1, numFrames, 80] input.
     * Returns pair (numFrames, flattenedFeatures).
     */
    fun computeNormalizedFbank(
        pcm: ShortArray,
        subtractMean: Boolean = true
    ): Pair<Int, FloatArray> {
        if (pcm.size < FRAME_LENGTH_SAMPLES) {
            return 0 to FloatArray(0)
        }
        val numFrames = 1 + (pcm.size - FRAME_LENGTH_SAMPLES) / FRAME_SHIFT_SAMPLES
        if (numFrames <= 0) {
            return 0 to FloatArray(0)
        }

        val features = FloatArray(numFrames * NUM_MEL_BINS)
        val re = FloatArray(FFT_SIZE)
        val im = FloatArray(FFT_SIZE)
        val frameBuf = FloatArray(FRAME_LENGTH_SAMPLES)
        val halfSpec = FFT_SIZE / 2 + 1
        val powerSpec = FloatArray(halfSpec)
        val binMeans = FloatArray(NUM_MEL_BINS)

        for (t in 0 until numFrames) {
            val offset = t * FRAME_SHIFT_SAMPLES
            var sum = 0.0
            for (i in 0 until FRAME_LENGTH_SAMPLES) {
                val v = pcm[offset + i].toFloat()
                frameBuf[i] = v
                sum += v
            }
            val dc = (sum / FRAME_LENGTH_SAMPLES).toFloat()

            // Remove DC offset, apply pre-emphasis (0.97), and Povey window
            re.fill(0f)
            im.fill(0f)
            var prev = frameBuf[0] - dc
            re[0] = (prev - PREEMPH_COEFF * prev) * poveyWindow[0]
            for (i in 1 until FRAME_LENGTH_SAMPLES) {
                val cur = frameBuf[i] - dc
                val preEmph = cur - PREEMPH_COEFF * prev
                re[i] = preEmph * poveyWindow[i]
                prev = cur
            }

            fft512InPlace(re, im)

            for (k in 0 until halfSpec) {
                val r = re[k]
                val m = im[k]
                powerSpec[k] = r * r + m * m
            }

            val rowOffset = t * NUM_MEL_BINS
            for (melIdx in 0 until NUM_MEL_BINS) {
                val weights = melFilterBank[melIdx]
                var melEnergy = 0f
                for (k in 0 until halfSpec) {
                    val w = weights[k]
                    if (w > 0f) {
                        melEnergy += w * powerSpec[k]
                    }
                }
                val logVal = ln(max(melEnergy, LOG_ENERGY_FLOOR))
                features[rowOffset + melIdx] = logVal
                binMeans[melIdx] += logVal
            }
        }

        if (subtractMean && numFrames > 0) {
            for (melIdx in 0 until NUM_MEL_BINS) {
                binMeans[melIdx] /= numFrames.toFloat()
            }
            for (t in 0 until numFrames) {
                val rowOffset = t * NUM_MEL_BINS
                for (melIdx in 0 until NUM_MEL_BINS) {
                    features[rowOffset + melIdx] -= binMeans[melIdx]
                }
            }
        }

        return numFrames to features
    }

    fun pcmShortsToLittleEndianBytes(samples: ShortArray): ByteArray {
        val bb = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            bb.putShort(s)
        }
        return bb.array()
    }

    private fun htkMel(freqHz: Double): Double = 1127.0 * ln(1.0 + freqHz / 700.0)

    private fun buildHtkMelFilterBank(
        numBins: Int,
        fftSize: Int,
        sampleRate: Int,
        lowFreq: Double,
        highFreq: Double
    ): Array<FloatArray> {
        val halfSpec = fftSize / 2 + 1
        val melLow = htkMel(lowFreq)
        val melHigh = htkMel(highFreq)
        val melDelta = (melHigh - melLow) / (numBins + 1)
        val fftBinWidth = sampleRate.toDouble() / fftSize.toDouble()

        return Array(numBins) { bin ->
            val leftMel = melLow + bin * melDelta
            val centerMel = melLow + (bin + 1) * melDelta
            val rightMel = melLow + (bin + 2) * melDelta
            FloatArray(halfSpec) { k ->
                val freq = k * fftBinWidth
                val mel = htkMel(freq)
                val upSlope = (mel - leftMel) / (centerMel - leftMel)
                val downSlope = (rightMel - mel) / (rightMel - centerMel)
                max(0.0, min(upSlope, downSlope)).toFloat()
            }
        }
    }

    private fun fft512InPlace(re: FloatArray, im: FloatArray) {
        val n = FFT_SIZE
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tmpR = re[i]; re[i] = re[j]; re[j] = tmpR
                val tmpI = im[i]; im[i] = im[j]; im[j] = tmpI
            }
        }

        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val step = n / len
            var start = 0
            while (start < n) {
                var tableIdx = 0
                for (k in 0 until halfLen) {
                    val idx1 = start + k
                    val idx2 = idx1 + halfLen
                    val cosVal = fftCosTable[tableIdx]
                    val sinVal = fftSinTable[tableIdx]
                    val tRe = re[idx2] * cosVal - im[idx2] * sinVal
                    val tIm = re[idx2] * sinVal + im[idx2] * cosVal
                    re[idx2] = re[idx1] - tRe
                    im[idx2] = im[idx1] - tIm
                    re[idx1] += tRe
                    im[idx1] += tIm
                    tableIdx += step
                }
                start += len
            }
            len = len shl 1
        }
    }
}

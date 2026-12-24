package com.example.assistant

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.sqrt

private const val SV_TAG = "SpeakerVerifyEngine"

enum class VoiceLockStrictness(
    val storageKey: String,
    val title: String,
    val subtitle: String,
    val threshold: Float
) {
    BALANCED(
        storageKey = "balanced",
        title = "Seimbang (60%)",
        subtitle = "Akurasi optimal 60% untuk pemakaian harian yang responsif sambil menolak suara asing",
        threshold = 0.60f
    ),
    STRICT(
        storageKey = "strict",
        title = "Ketat (69%)",
        subtitle = "Perlindungan kuat dari peniru & suara mirip",
        threshold = 0.69f
    ),
    ULTRA_STRICT(
        storageKey = "ultra_strict",
        title = "Sangat Ketat (75%)",
        subtitle = "Keamanan maksimal · Membutuhkan suara jelas tanpa noise berat",
        threshold = 0.75f
    );

    companion object {
        fun fromKey(raw: String?): VoiceLockStrictness {
            return entries.firstOrNull { it.storageKey == raw } ?: BALANCED
        }
    }
}

enum class SpeakerModelStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    READY,
    ERROR
}

data class SpeakerModelState(
    val status: SpeakerModelStatus = SpeakerModelStatus.NOT_DOWNLOADED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = SpeakerVerificationEngine.EXPECTED_MODEL_BYTES,
    val errorMessage: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class OwnerVoiceProfile(
    val profileName: String = "Pemilik Utama",
    val enrolledAtMs: Long = 0L,
    val sampleCount: Int = 0,
    val centroid: FloatArray = FloatArray(0),
    val sampleEmbeddings: List<FloatArray> = emptyList(),
    val wakeTemplates: List<List<FloatArray>> = emptyList()
) {
    val isValid: Boolean
        get() = centroid.isNotEmpty() && sampleEmbeddings.isNotEmpty()
}

data class SpeakerVerificationResult(
    val verified: Boolean,
    val score: Float,
    val threshold: Float,
    val reason: String,
    val activeSpeechMs: Int = 0
)

/**
 * Neural On-Device Speaker Verification engine using Alibaba DAMO 3D-Speaker CAM++
 * (`3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx`, ~28.2 MB, 512-dim L2-normalized embedding)
 * executed via Microsoft ONNX Runtime (`onnxruntime-android`).
 */
class SpeakerVerificationEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val voiceDir = File(context.filesDir, "voice_lock").apply { mkdirs() }
    private val modelFile = File(voiceDir, MODEL_FILE_NAME)
    private val modelPartFile = File(voiceDir, "$MODEL_FILE_NAME.part")
    private val profileFile = File(voiceDir, "owner_voice_profile_v1.json")

    private val inferenceMutex = Mutex()
    private var downloadJob: Job? = null

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var ortSession: OrtSession? = null

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val _modelState = MutableStateFlow(SpeakerModelState())
    val modelState: StateFlow<SpeakerModelState> = _modelState.asStateFlow()

    private val _ownerProfile = MutableStateFlow<OwnerVoiceProfile?>(null)
    val ownerProfile: StateFlow<OwnerVoiceProfile?> = _ownerProfile.asStateFlow()

    private val _lastVerificationResult = MutableStateFlow<SpeakerVerificationResult?>(null)
    val lastVerificationResult: StateFlow<SpeakerVerificationResult?> = _lastVerificationResult.asStateFlow()

    init {
        refreshState()
        loadSavedProfile()
    }

    fun isModelReady(): Boolean = isValidOnnxFile(modelFile)

    fun isProfileEnrolled(): Boolean = _ownerProfile.value?.isValid == true

    fun isVerificationOperational(): Boolean = isModelReady() && isProfileEnrolled()

    fun refreshState() {
        val activeDownload = downloadJob?.isActive == true
        if (activeDownload) return
        if (isValidOnnxFile(modelFile)) {
            _modelState.value = SpeakerModelState(
                status = SpeakerModelStatus.READY,
                downloadedBytes = modelFile.length(),
                totalBytes = modelFile.length()
            )
        } else {
            val partLen = if (modelPartFile.exists()) modelPartFile.length() else 0L
            val curErr = if (_modelState.value.status == SpeakerModelStatus.ERROR) _modelState.value.errorMessage else null
            _modelState.value = SpeakerModelState(
                status = if (curErr != null) SpeakerModelStatus.ERROR else SpeakerModelStatus.NOT_DOWNLOADED,
                downloadedBytes = partLen,
                totalBytes = EXPECTED_MODEL_BYTES,
                errorMessage = curErr
            )
        }
    }

    fun startModelDownload(onFinished: ((Result<File>) -> Unit)? = null) {
        if (isValidOnnxFile(modelFile)) {
            refreshState()
            onFinished?.invoke(Result.success(modelFile))
            return
        }
        if (downloadJob?.isActive == true) return

        downloadJob = scope.launch {
            try {
                voiceDir.mkdirs()
                val urls = listOf(PRIMARY_MODEL_URL, FALLBACK_MODEL_URL)
                var lastErr: Exception? = null

                for (url in urls) {
                    val res = runCatching { downloadModelFromUrl(url) }
                    if (res.isSuccess) {
                        val file = res.getOrThrow()
                        _modelState.value = SpeakerModelState(
                            status = SpeakerModelStatus.READY,
                            downloadedBytes = file.length(),
                            totalBytes = file.length()
                        )
                        onFinished?.invoke(Result.success(file))
                        return@launch
                    } else {
                        val ex = res.exceptionOrNull()
                        if (ex is CancellationException) throw ex
                        lastErr = ex as? Exception ?: IllegalStateException(ex?.message ?: "Gagal unduh")
                        Log.w(SV_TAG, "Model download attempt failed from $url: ${lastErr.message}")
                    }
                }
                throw (lastErr ?: IllegalStateException("Gagal mengunduh model pengenal suara"))
            } catch (e: CancellationException) {
                refreshState()
            } catch (e: Exception) {
                _modelState.value = SpeakerModelState(
                    status = SpeakerModelStatus.ERROR,
                    downloadedBytes = if (modelPartFile.exists()) modelPartFile.length() else 0L,
                    totalBytes = EXPECTED_MODEL_BYTES,
                    errorMessage = e.localizedMessage ?: "Gagal mengunduh model Voice Match"
                )
                onFinished?.invoke(Result.failure(e))
            } finally {
                downloadJob = null
            }
        }
    }

    fun cancelModelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        refreshState()
    }

    private fun downloadModelFromUrl(url: String): File {
        var existingBytes = if (modelPartFile.exists()) modelPartFile.length() else 0L
        if (existingBytes > EXPECTED_MODEL_BYTES + 5_000_000L) {
            modelPartFile.delete()
            existingBytes = 0L
        }
        _modelState.value = SpeakerModelState(
            status = SpeakerModelStatus.DOWNLOADING,
            downloadedBytes = existingBytes,
            totalBytes = EXPECTED_MODEL_BYTES
        )

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "SyrionAndroid/1.0")
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 416) {
                modelPartFile.delete()
                existingBytes = 0L
                return downloadModelFromUrl(url)
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} saat mengunduh model Voice Match")
            }
            val body = resp.body ?: throw IllegalStateException("Respons model kosong")
            val appendMode = resp.code == 206 && existingBytes > 0L
            if (!appendMode && existingBytes > 0L) {
                modelPartFile.delete()
                existingBytes = 0L
            }
            val contentLen = body.contentLength()
            val totalBytes = when {
                contentLen > 0L -> existingBytes + contentLen
                else -> EXPECTED_MODEL_BYTES
            }

            var written = existingBytes
            var lastEmit = 0L
            body.byteStream().use { input ->
                FileOutputStream(modelPartFile, appendMode).use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 150L || written >= totalBytes) {
                            lastEmit = now
                            _modelState.value = SpeakerModelState(
                                status = SpeakerModelStatus.DOWNLOADING,
                                downloadedBytes = written,
                                totalBytes = totalBytes
                            )
                        }
                    }
                }
            }
        }

        if (!isValidOnnxFile(modelPartFile)) {
            modelPartFile.delete()
            throw IllegalStateException("File model pengenal suara rusak atau tidak valid.")
        }

        if (modelFile.exists()) modelFile.delete()
        if (!modelPartFile.renameTo(modelFile)) {
            modelPartFile.copyTo(modelFile, overwrite = true)
            modelPartFile.delete()
        }
        return modelFile
    }

    suspend fun extractEmbedding(pcm: ShortArray): Result<Pair<FloatArray, Int>> = inferenceMutex.withLock {
        withContext(Dispatchers.Default) {
            runCatching {
                val trimmed = KaldiFbankExtractor.extractActiveSpeech(pcm)
                if (trimmed.activeDurationMs < MIN_SPEECH_MS || trimmed.peakRms < MIN_PEAK_RMS) {
                    throw IllegalStateException("Suara terlalu pendek atau terlalu pelan untuk diverifikasi.")
                }

                val (numFrames, fbankFlat) = KaldiFbankExtractor.computeNormalizedFbank(
                    pcm = trimmed.activeSamples,
                    subtractMean = true
                )
                if (numFrames < MIN_FBANK_FRAMES) {
                    throw IllegalStateException("Durasi ucapan belum cukup untuk ekstraksi ciri suara.")
                }

                val session = ensureSessionLocked()
                val env = ortEnv ?: throw IllegalStateException("ONNX Runtime environment belum siap.")
                val inputName = session.inputNames.firstOrNull() ?: "x"
                val outputName = session.outputNames.firstOrNull() ?: "embs"

                val shape = longArrayOf(1L, numFrames.toLong(), KaldiFbankExtractor.NUM_MEL_BINS.toLong())
                val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(fbankFlat), shape)
                val rawVec = tensor.use { inTensor ->
                    session.run(mapOf(inputName to inTensor)).use { outputs ->
                        val outTensor = outputs.get(outputName).orElse(outputs[0])
                        extractFloatVectorFromOrtValue(outTensor.value)
                    }
                }

                val normalized = l2Normalize(rawVec)
                if (normalized.isEmpty()) {
                    throw IllegalStateException("Vektor ciri suara kosong.")
                }
                normalized to trimmed.activeDurationMs
            }
        }
    }

    suspend fun verifySpeaker(
        pcm: ShortArray,
        strictness: VoiceLockStrictness
    ): SpeakerVerificationResult {
        val profile = _ownerProfile.value
        if (profile == null || !profile.isValid) {
            return SpeakerVerificationResult(
                verified = false,
                score = 0f,
                threshold = strictness.threshold,
                reason = "Profil suara pemilik belum didaftarkan."
            )
        }
        if (!isModelReady()) {
            return SpeakerVerificationResult(
                verified = false,
                score = 0f,
                threshold = strictness.threshold,
                reason = "Model Voice Match belum siap."
            )
        }

        val embRes = extractEmbedding(pcm)
        if (embRes.isFailure) {
            val msg = embRes.exceptionOrNull()?.localizedMessage ?: "Suara tidak cukup jelas"
            val result = SpeakerVerificationResult(
                verified = false,
                score = 0f,
                threshold = strictness.threshold,
                reason = msg
            )
            _lastVerificationResult.value = result
            return result
        }

        val (probeEmb, speechMs) = embRes.getOrThrow()
        val score = scoreAgainstProfile(probeEmb, profile)
        val verified = score >= strictness.threshold
        val pct = (score * 100f).toInt().coerceIn(0, 100)
        val result = SpeakerVerificationResult(
            verified = verified,
            score = score,
            threshold = strictness.threshold,
            reason = if (verified) {
                "Suara pemilik terverifikasi ($pct%)"
            } else {
                "Suara tidak cocok dengan pemilik ($pct%)"
            },
            activeSpeechMs = speechMs
        )
        _lastVerificationResult.value = result
        return result
    }

    suspend fun validateEnrollmentSample(
        pcm: ShortArray,
        existingSamples: List<FloatArray>
    ): Result<FloatArray> {
        val trimmed = KaldiFbankExtractor.extractActiveSpeech(pcm)
        if (trimmed.activeDurationMs < MIN_ENROLL_SPEECH_MS || trimmed.peakRms < MIN_ENROLL_PEAK_RMS) {
            return Result.failure(
                IllegalStateException("Suara terlalu pelan atau singkat. Ucapkan kalimat dengan jelas dekat mikrofon.")
            )
        }
        val embRes = extractEmbedding(pcm)
        if (embRes.isFailure) {
            return Result.failure(embRes.exceptionOrNull() ?: IllegalStateException("Gagal membaca suara"))
        }
        val embedding = embRes.getOrThrow().first
        if (existingSamples.isNotEmpty()) {
            val consistency = existingSamples.maxOf { cosineSimilarity(embedding, it) }
            if (consistency < MIN_ENROLL_CONSISTENCY) {
                val pct = (consistency * 100f).toInt().coerceIn(0, 100)
                return Result.failure(
                    IllegalStateException(
                        "Sampel suara tidak konsisten dengan sampel pertama ($pct%). Pastikan hanya suara pemilik yang direkam."
                    )
                )
            }
        }
        return Result.success(embedding)
    }

    fun saveEnrolledProfile(
        sampleEmbeddings: List<FloatArray>,
        profileName: String = "Pemilik Utama",
        wakeTemplates: List<List<FloatArray>> = emptyList()
    ): Result<OwnerVoiceProfile> {
        if (sampleEmbeddings.isEmpty()) {
            return Result.failure(IllegalArgumentException("Minimal 1 sampel suara diperlukan."))
        }
        val profile = buildOwnerProfile(sampleEmbeddings, profileName, wakeTemplates)
        return runCatching {
            persistProfileToFile(profile)
            _ownerProfile.value = profile
            _lastVerificationResult.value = null
            profile
        }
    }

    fun deleteEnrolledProfile() {
        runCatching { profileFile.delete() }
        _ownerProfile.value = null
        _lastVerificationResult.value = null
    }

    fun maybeAppendWakeTemplate(pcm: ShortArray): Boolean {
        val current = _ownerProfile.value ?: return false
        if (!current.isValid || current.wakeTemplates.size >= 3) return false
        val tmpl = extractWakeFbankTemplate(pcm)
        if (tmpl.size < 8) return false
        val updated = current.copy(wakeTemplates = current.wakeTemplates + listOf(tmpl))
        return runCatching {
            persistProfileToFile(updated)
            _ownerProfile.value = updated
            true
        }.getOrDefault(false)
    }

    private fun ensureSessionLocked(): OrtSession {
        ortSession?.let { return it }
        if (!isValidOnnxFile(modelFile)) {
            throw IllegalStateException("File model CAM++ belum tersedia.")
        }
        val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val session = env.createSession(modelFile.absolutePath, opts)
        ortSession = session
        return session
    }

    private fun loadSavedProfile() {
        if (!profileFile.exists() || profileFile.length() == 0L) {
            _ownerProfile.value = null
            return
        }
        val loaded = runCatching {
            val obj = JSONObject(profileFile.readText(Charsets.UTF_8))
            val name = obj.optString("profileName", "Pemilik Utama")
            val enrolledAt = obj.optLong("enrolledAtMs", 0L)
            val centroid = jsonArrayToFloatArray(obj.getJSONArray("centroid"))
            val samplesJson = obj.getJSONArray("samples")
            val samples = buildList {
                for (i in 0 until samplesJson.length()) {
                    val vec = jsonArrayToFloatArray(samplesJson.getJSONArray(i))
                    if (vec.isNotEmpty()) add(vec)
                }
            }
            val wakeTemplatesJson = obj.optJSONArray("wakeTemplates")
            val wakeTemplates = buildList {
                if (wakeTemplatesJson != null) {
                    for (tIdx in 0 until wakeTemplatesJson.length()) {
                        val seqJson = wakeTemplatesJson.optJSONArray(tIdx) ?: continue
                        val seq = buildList {
                            for (fIdx in 0 until seqJson.length()) {
                                val vec = jsonArrayToFloatArray(seqJson.getJSONArray(fIdx))
                                if (vec.isNotEmpty()) add(vec)
                            }
                        }
                        if (seq.isNotEmpty()) add(seq)
                    }
                }
            }
            if (centroid.isEmpty() || samples.isEmpty()) null else {
                OwnerVoiceProfile(
                    profileName = name,
                    enrolledAtMs = enrolledAt,
                    sampleCount = samples.size,
                    centroid = centroid,
                    sampleEmbeddings = samples,
                    wakeTemplates = wakeTemplates
                )
            }
        }.getOrNull()
        _ownerProfile.value = loaded
    }

    private fun persistProfileToFile(profile: OwnerVoiceProfile) {
        voiceDir.mkdirs()
        val obj = JSONObject().apply {
            put("profileName", profile.profileName)
            put("enrolledAtMs", profile.enrolledAtMs)
            put("sampleCount", profile.sampleCount)
            put("centroid", floatArrayToJsonArray(profile.centroid))
            put("samples", JSONArray().apply {
                profile.sampleEmbeddings.forEach { put(floatArrayToJsonArray(it)) }
            })
            if (profile.wakeTemplates.isNotEmpty()) {
                put("wakeTemplates", JSONArray().apply {
                    profile.wakeTemplates.forEach { seq ->
                        put(JSONArray().apply {
                            seq.forEach { frame -> put(floatArrayToJsonArray(frame)) }
                        })
                    }
                })
            }
        }
        val tmp = File(voiceDir, "owner_voice_profile_v1.json.tmp")
        tmp.writeText(obj.toString(), Charsets.UTF_8)
        if (profileFile.exists()) profileFile.delete()
        if (!tmp.renameTo(profileFile)) {
            tmp.copyTo(profileFile, overwrite = true)
            tmp.delete()
        }
    }

    fun release() {
        downloadJob?.cancel()
        runCatching { ortSession?.close() }
        ortSession = null
    }

    /**
     * Captures a single 16 kHz mono utterance cleanly for enrollment or testing,
     * emitting live normalized microphone level [0f..1f] for UI animations.
     */
    @SuppressLint("MissingPermission")
    suspend fun recordVoiceClip(
        maxDurationMs: Long = 3_200L,
        minSpeechBeforeEndpointMs: Long = 850L,
        trailingSilenceMs: Long = 520L,
        onLevel: (Float) -> Unit = {}
    ): Result<ShortArray> = withContext(Dispatchers.IO) {
        runCatching {
            val sampleRate = KaldiFbankExtractor.SAMPLE_RATE
            val frameSamples = 320 // 20 ms
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                throw IllegalStateException("Perangkat audio tidak mendukung perekaman 16 kHz.")
            }
            val bufSize = max(minBuf, frameSamples * 10)
            val sources = listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_RECOGNITION)
            var record: AudioRecord? = null
            for (src in sources) {
                val cand = runCatching {
                    AudioRecord(src, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
                }.getOrNull()
                if (cand != null && cand.state == AudioRecord.STATE_INITIALIZED) {
                    record = cand
                    break
                } else {
                    runCatching { cand?.release() }
                }
            }
            val rec = record ?: throw IllegalStateException("Gagal mengakses mikrofon.")

            val captured = ArrayList<Short>(sampleRate * 4)
            val frame = ShortArray(frameSamples)
            var noiseFloor = 200.0
            var speechStartedAtMs = -1L
            var lastVoiceAtMs = -1L
            val startedAtMs = System.currentTimeMillis()

            try {
                rec.startRecording()
                while (isActive) {
                    val now = System.currentTimeMillis()
                    if (now - startedAtMs >= maxDurationMs) break

                    val read = rec.read(frame, 0, frame.size)
                    if (read <= 0) {
                        Thread.sleep(20L)
                        continue
                    }
                    for (i in 0 until read) {
                        captured.add(frame[i])
                    }

                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = frame[i].toDouble()
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read.toDouble())
                    onLevel(((rms - 120.0) / 2600.0).toFloat().coerceIn(0f, 1f))

                    val speechThresh = max(320.0, noiseFloor * 2.1)
                    if (rms >= speechThresh) {
                        if (speechStartedAtMs < 0L) {
                            speechStartedAtMs = now
                        }
                        lastVoiceAtMs = now
                    } else {
                        noiseFloor = (0.9 * noiseFloor + 0.1 * rms).coerceIn(120.0, 1400.0)
                    }

                    if (speechStartedAtMs > 0L &&
                        now - speechStartedAtMs >= minSpeechBeforeEndpointMs &&
                        lastVoiceAtMs > 0L &&
                        now - lastVoiceAtMs >= trailingSilenceMs
                    ) {
                        break
                    }
                }
            } finally {
                onLevel(0f)
                runCatching { rec.stop() }
                runCatching { rec.release() }
            }

            if (captured.isEmpty()) {
                throw IllegalStateException("Tidak ada audio yang terekam.")
            }
            val arr = ShortArray(captured.size)
            for (i in captured.indices) {
                arr[i] = captured[i]
            }
            arr
        }
    }

    companion object {
        const val MODEL_FILE_NAME = "3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx"
        const val EXPECTED_MODEL_BYTES = 29_596_978L
        const val REQUIRED_ENROLL_SAMPLES = 5
        private const val MIN_SPEECH_MS = 280
        private const val MIN_FBANK_FRAMES = 25
        private const val MIN_PEAK_RMS = 110.0
        private const val MIN_ENROLL_SPEECH_MS = 520
        private const val MIN_ENROLL_PEAK_RMS = 180.0
        private const val MIN_ENROLL_CONSISTENCY = 0.45f
        const val WAKE_DTW_THRESHOLD = 0.48f

        const val PRIMARY_MODEL_URL =
            "https://huggingface.co/csukuangfj/speaker-embedding-models/resolve/main/3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx"
        const val FALLBACK_MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx"

        fun isValidOnnxFile(file: File): Boolean {
            if (!file.exists() || !file.isFile || file.length() < 10_000_000L) return false
            // ONNX is protobuf; verify file isn't HTML error page
            return runCatching {
                FileInputStream(file).use { fis ->
                    val head = ByteArray(16)
                    val n = fis.read(head)
                    if (n < 8) return@runCatching false
                    val ascii = String(head, 0, n, Charsets.ISO_8859_1).trimStart()
                    !ascii.startsWith("<", ignoreCase = true) && !ascii.startsWith("{")
                }
            }.getOrDefault(false)
        }

        fun l2Normalize(vec: FloatArray): FloatArray {
            if (vec.isEmpty()) return vec
            var sumSq = 0.0
            for (v in vec) {
                sumSq += v.toDouble() * v.toDouble()
            }
            val norm = sqrt(sumSq).toFloat()
            if (norm <= 1e-8f) return FloatArray(0)
            return FloatArray(vec.size) { i -> vec[i] / norm }
        }

        fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
            if (a.isEmpty() || a.size != b.size) return 0f
            var dot = 0.0
            var normA = 0.0
            var normB = 0.0
            for (i in a.indices) {
                val x = a[i].toDouble()
                val y = b[i].toDouble()
                dot += x * y
                normA += x * x
                normB += y * y
            }
            val denom = sqrt(normA) * sqrt(normB)
            if (denom <= 1e-10) return 0f
            return (dot / denom).toFloat().coerceIn(-1f, 1f)
        }

        fun buildOwnerProfile(
            sampleEmbeddings: List<FloatArray>,
            profileName: String = "Pemilik Utama",
            wakeTemplates: List<List<FloatArray>> = emptyList()
        ): OwnerVoiceProfile {
            val normalizedSamples = sampleEmbeddings.map { l2Normalize(it) }.filter { it.isNotEmpty() }
            if (normalizedSamples.isEmpty()) return OwnerVoiceProfile(profileName = profileName)
            val dim = normalizedSamples.first().size
            val sum = FloatArray(dim)
            normalizedSamples.forEach { vec ->
                if (vec.size == dim) {
                    for (i in 0 until dim) sum[i] += vec[i]
                }
            }
            val centroid = l2Normalize(sum)
            return OwnerVoiceProfile(
                profileName = profileName,
                enrolledAtMs = System.currentTimeMillis(),
                sampleCount = normalizedSamples.size,
                centroid = centroid,
                sampleEmbeddings = normalizedSamples,
                wakeTemplates = wakeTemplates
            )
        }

        fun scoreAgainstProfile(probeEmbedding: FloatArray, profile: OwnerVoiceProfile): Float {
            if (!profile.isValid || probeEmbedding.isEmpty()) return 0f
            val normProbe = l2Normalize(probeEmbedding)
            if (normProbe.isEmpty()) return 0f
            val centroidScore = cosineSimilarity(normProbe, profile.centroid)
            val bestSampleScore = profile.sampleEmbeddings.maxOfOrNull { cosineSimilarity(normProbe, it) } ?: centroidScore
            return (0.55f * centroidScore + 0.45f * bestSampleScore).coerceIn(-1f, 1f)
        }

        /**
         * Extracts a compact 50Hz (every 2nd 10ms frame) L2-normalized 80-bin Fbank sequence
         * for acoustic wake-phrase fallback verification when Android EXTRA_AUDIO_SOURCE is unavailable.
         */
        fun extractWakeFbankTemplate(pcm: ShortArray): List<FloatArray> {
            val trimmed = KaldiFbankExtractor.extractActiveSpeech(pcm)
            if (trimmed.activeSamples.size < KaldiFbankExtractor.FRAME_LENGTH_SAMPLES) return emptyList()
            val (numFrames, fbankFlat) = KaldiFbankExtractor.computeNormalizedFbank(
                pcm = trimmed.activeSamples,
                subtractMean = true
            )
            if (numFrames < 10) return emptyList()
            val bins = KaldiFbankExtractor.NUM_MEL_BINS
            val out = ArrayList<FloatArray>((numFrames + 1) / 2)
            var t = 0
            while (t < numFrames) {
                val slice = FloatArray(bins)
                val base = t * bins
                for (m in 0 until bins) slice[m] = fbankFlat[base + m]
                val norm = l2Normalize(slice)
                if (norm.isNotEmpty()) out.add(norm)
                t += 2
            }
            return out
        }

        /**
         * Subsequence Cosine DTW similarity [0f..1f] between an incoming utterance and saved wake templates,
         * anchored to the leading portion of the utterance with temporal-span gating so short bursts
         * or mid-sentence casual speech cannot trigger falsely.
         */
        fun matchEnrolledWakePhrase(pcm: ShortArray, profile: OwnerVoiceProfile): Float {
            if (profile.wakeTemplates.isEmpty()) return 0f
            val probeSeq = extractWakeFbankTemplate(pcm)
            if (probeSeq.size < 8) return 0f
            val maxAllowedTemplateFrames = (probeSeq.size * 1.45f + 16f).toInt()
            var best = 0f
            for (tmpl in profile.wakeTemplates) {
                if (tmpl.size < 6 || tmpl.size > maxAllowedTemplateFrames) continue
                val leadingLimit = (tmpl.size * 2.0f + 22f).toInt().coerceAtLeast(probeSeq.size.coerceAtMost(tmpl.size + 18))
                val queryWindow = if (probeSeq.size > leadingLimit) probeSeq.subList(0, leadingLimit) else probeSeq
                val sim = subsequenceDtwCosineSimilarity(tmpl, queryWindow)
                if (sim > best) best = sim
            }
            return best
        }

        fun subsequenceDtwCosineSimilarity(template: List<FloatArray>, query: List<FloatArray>): Float {
            val n = template.size
            val m = query.size
            if (n < 4 || m < 4) return 0f

            // DP table: track cumulative distance, step count, and start column so matched span is bounded.
            val inf = Float.POSITIVE_INFINITY
            var prev = FloatArray(m) { j ->
                1f - cosineSimilarity(template[0], query[j])
            }
            var prevLen = IntArray(m) { 1 }
            var prevStart = IntArray(m) { j -> j }
            var cur = FloatArray(m)
            var curLen = IntArray(m)
            var curStart = IntArray(m)

            for (i in 1 until n) {
                val tVec = template[i]
                for (j in 0 until m) {
                    val cost = 1f - cosineSimilarity(tVec, query[j])
                    var bestCost = prev[j]
                    var bestSteps = prevLen[j]
                    var bestStart = prevStart[j]
                    if (j > 0 && prev[j - 1] < bestCost) {
                        bestCost = prev[j - 1]
                        bestSteps = prevLen[j - 1]
                        bestStart = prevStart[j - 1]
                    }
                    if (j > 0 && cur[j - 1] < bestCost) {
                        bestCost = cur[j - 1]
                        bestSteps = curLen[j - 1]
                        bestStart = curStart[j - 1]
                    }
                    cur[j] = if (bestCost.isFinite()) bestCost + cost else inf
                    curLen[j] = bestSteps + 1
                    curStart[j] = bestStart
                }
                val tmpC = prev; prev = cur; cur = tmpC
                val tmpL = prevLen; prevLen = curLen; curLen = tmpL
                val tmpS = prevStart; prevStart = curStart; curStart = tmpS
            }

            val minSpan = (n * 0.52f).toInt().coerceAtLeast(4)
            val maxSpan = (n * 2.20f).toInt().coerceAtLeast(minSpan)
            var bestAvgDist = inf
            for (j in 0 until m) {
                val span = j - prevStart[j] + 1
                if (span < minSpan || span > maxSpan) continue
                val steps = prevLen[j].coerceAtLeast(1)
                val avg = prev[j] / steps.toFloat()
                if (avg < bestAvgDist) bestAvgDist = avg
            }
            if (!bestAvgDist.isFinite()) return 0f
            return (1f - bestAvgDist).coerceIn(0f, 1f)
        }

        private fun extractFloatVectorFromOrtValue(value: Any?): FloatArray {
            return when (value) {
                is Array<*> -> {
                    val first = value.firstOrNull()
                    if (first is FloatArray) first else FloatArray(0)
                }
                is FloatArray -> value
                else -> FloatArray(0)
            }
        }

        private fun floatArrayToJsonArray(arr: FloatArray): JSONArray {
            return JSONArray().apply {
                for (v in arr) put(v.toDouble())
            }
        }

        private fun jsonArrayToFloatArray(arr: JSONArray): FloatArray {
            return FloatArray(arr.length()) { idx -> arr.optDouble(idx, 0.0).toFloat() }
        }
    }
}

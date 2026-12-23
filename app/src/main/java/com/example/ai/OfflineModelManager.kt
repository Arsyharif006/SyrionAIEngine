package com.example.ai

import android.content.Context
import com.example.model.AiModelFamily
import com.example.model.AiModelSpec
import com.example.model.AiPromptFormat
import com.example.model.OfflineModelState
import com.example.model.OfflineModelStatus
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

const val DEFAULT_OFFLINE_QWEN_MODEL_ID = "syrion-q-3.5-0.8b"

val SUPPORTED_AI_MODELS = listOf(
    AiModelSpec(
        modelId = "syrion-q-3.5-0.8b",
        label = "Syrion Q 3.5-0.8B",
        subtitle = "Ringan & cepat untuk chat harian",
        badge = "535 MB · RAM 2GB+",
        fileName = "Qwen3.5-0.8B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
        sizeBytes = 560_988_160L,
        isQwen3 = true,
        contextSize = 3072,
        family = AiModelFamily.QWEN,
        promptFormat = AiPromptFormat.QWEN3_THINKING
    ),
    AiModelSpec(
        modelId = "syrion-g-3-1b",
        label = "Syrion G 3-1B",
        subtitle = "Ringkas & responsif untuk HP",
        badge = "806 MB · RAM 2GB+",
        fileName = "gemma-3-1b-it-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/ggml-org/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
        sizeBytes = 806_058_240L,
        isQwen3 = false,
        contextSize = 3072,
        family = AiModelFamily.GEMMA,
        promptFormat = AiPromptFormat.GEMMA3
    ),
    AiModelSpec(
        modelId = "syrion-l-3.2-1b",
        label = "Syrion L 3.2-1B",
        subtitle = "Gesit & hemat memori",
        badge = "808 MB · RAM 2GB+",
        fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
        sizeBytes = 807_694_464L,
        isQwen3 = false,
        contextSize = 3072,
        family = AiModelFamily.LLAMA,
        promptFormat = AiPromptFormat.LLAMA3
    ),
    AiModelSpec(
        modelId = "syrion-l-3.2-3b",
        label = "Syrion L 3.2-3B",
        subtitle = "Penalaran seimbang untuk RAM 4GB+",
        badge = "2.02 GB · RAM 4GB+",
        fileName = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
        sizeBytes = 2_019_377_696L,
        isQwen3 = false,
        contextSize = 4096,
        family = AiModelFamily.LLAMA,
        promptFormat = AiPromptFormat.LLAMA3
    ),
    AiModelSpec(
        modelId = "syrion-q-3.5-4b",
        label = "Syrion Q 3.5-4B",
        subtitle = "Jawaban lebih tajam & akurat",
        badge = "2.78 GB · RAM 6GB+",
        fileName = "Qwen3.5-4B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/main/Qwen3.5-4B-Q4_K_M.gguf",
        sizeBytes = 2_985_000_000L,
        isQwen3 = true,
        contextSize = 4096,
        family = AiModelFamily.QWEN,
        promptFormat = AiPromptFormat.QWEN3_THINKING
    ),
    AiModelSpec(
        modelId = "syrion-g-4-e2b",
        label = "Syrion G 4-E2B",
        subtitle = "Analisis mendalam untuk RAM 8GB+",
        badge = "3.11 GB · RAM 8GB+",
        fileName = "gemma-4-E2B-it-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/gemma-4-E2B-it-GGUF/resolve/main/gemma-4-E2B-it-Q4_K_M.gguf",
        sizeBytes = 3_339_337_728L,
        isQwen3 = false,
        contextSize = 4096,
        family = AiModelFamily.GEMMA,
        promptFormat = AiPromptFormat.GEMMA4
    )
)

fun normalizeAiModelId(rawId: String?): String {
    val clean = rawId?.trim().orEmpty()
    if (clean.isBlank() || clean.startsWith("gemini", ignoreCase = true)) {
        return DEFAULT_OFFLINE_QWEN_MODEL_ID
    }
    return SUPPORTED_AI_MODELS.firstOrNull { it.modelId == clean }?.modelId
        ?: DEFAULT_OFFLINE_QWEN_MODEL_ID
}

fun findAiModelSpec(modelId: String?): AiModelSpec {
    val normalized = normalizeAiModelId(modelId)
    return SUPPORTED_AI_MODELS.first { it.modelId == normalized }
}

class OfflineModelManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val modelsDir = File(context.filesDir, "offline_models").apply { mkdirs() }
    private val downloadJobs = mutableMapOf<String, Job>()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val _modelStates = MutableStateFlow<Map<String, OfflineModelState>>(emptyMap())
    val modelStates: StateFlow<Map<String, OfflineModelState>> = _modelStates.asStateFlow()

    init {
        refreshStates()
    }

    fun modelFileFor(modelId: String): File {
        val spec = findAiModelSpec(modelId)
        val safeName = spec.fileName.ifBlank { "${spec.modelId}.gguf" }
        return File(modelsDir, safeName)
    }

    fun partialFileFor(modelId: String): File {
        val target = modelFileFor(modelId)
        return File(target.parentFile, "${target.name}.part")
    }

    fun resolvePromptFormat(spec: AiModelSpec): AiPromptFormat = spec.promptFormat

    fun resolveReadyModelFile(modelId: String): File? {
        val exact = modelFileFor(modelId)
        if (isValidGgufFile(exact)) return exact
        return null
    }

    fun findAnyReadyModelId(): String? {
        return SUPPORTED_AI_MODELS.firstOrNull { resolveReadyModelFile(it.modelId) != null }?.modelId
    }

    fun refreshStates() {
        val updated = SUPPORTED_AI_MODELS.associate { spec ->
            val current = _modelStates.value[spec.modelId]
            val isActivelyDownloading = downloadJobs[spec.modelId]?.isActive == true
            if (isActivelyDownloading && current != null) {
                spec.modelId to current
            } else {
                val readyFile = resolveReadyModelFile(spec.modelId)
                if (readyFile != null) {
                    spec.modelId to OfflineModelState(
                        modelId = spec.modelId,
                        status = OfflineModelStatus.READY,
                        downloadedBytes = readyFile.length(),
                        totalBytes = readyFile.length(),
                        errorMessage = null,
                        localFilePath = readyFile.absolutePath
                    )
                } else {
                    val part = partialFileFor(spec.modelId)
                    val partBytes = if (part.exists()) part.length() else 0L
                    spec.modelId to OfflineModelState(
                        modelId = spec.modelId,
                        status = if (current?.status == OfflineModelStatus.ERROR) OfflineModelStatus.ERROR else OfflineModelStatus.NOT_DOWNLOADED,
                        downloadedBytes = partBytes,
                        totalBytes = spec.sizeBytes,
                        errorMessage = if (current?.status == OfflineModelStatus.ERROR) current.errorMessage else null,
                        localFilePath = null
                    )
                }
            }
        }
        _modelStates.value = updated
    }

    fun startDownload(modelId: String, onFinished: ((Result<File>) -> Unit)? = null) {
        val spec = findAiModelSpec(modelId)
        if (spec.downloadUrl.isBlank()) {
            onFinished?.invoke(Result.failure(IllegalArgumentException("URL unduhan model tidak tersedia.")))
            return
        }
        if (downloadJobs[spec.modelId]?.isActive == true) return

        val ready = resolveReadyModelFile(spec.modelId)
        if (ready != null) {
            refreshStates()
            onFinished?.invoke(Result.success(ready))
            return
        }

        val job = scope.launch {
            val destFile = modelFileFor(spec.modelId)
            val partFile = partialFileFor(spec.modelId)
            try {
                destFile.parentFile?.mkdirs()
                var existingBytes = if (partFile.exists()) partFile.length() else 0L
                if (spec.sizeBytes > 0L && existingBytes > spec.sizeBytes + 50_000_000L) {
                    partFile.delete()
                    existingBytes = 0L
                }

                updateState(
                    OfflineModelState(
                        modelId = spec.modelId,
                        status = OfflineModelStatus.DOWNLOADING,
                        downloadedBytes = existingBytes,
                        totalBytes = spec.sizeBytes,
                        errorMessage = null
                    )
                )

                val reqBuilder = Request.Builder()
                    .url(spec.downloadUrl)
                    .header("User-Agent", "SyrionAndroid/1.0")
                if (existingBytes > 0L) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                }

                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 416) {
                        partFile.delete()
                        throw IllegalStateException("File parsial tidak sinkron. Ketuk Unduh lagi.")
                    }
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Gagal mengunduh model (HTTP ${resp.code})")
                    }

                    val body = resp.body ?: throw IllegalStateException("Respons unduhan kosong")
                    val appendMode = resp.code == 206 && existingBytes > 0L
                    if (!appendMode && existingBytes > 0L) {
                        partFile.delete()
                        existingBytes = 0L
                    }

                    val contentLen = body.contentLength()
                    val totalBytes = when {
                        contentLen > 0L -> existingBytes + contentLen
                        spec.sizeBytes > 0L -> spec.sizeBytes
                        else -> 0L
                    }

                    var writtenTotal = existingBytes
                    var lastEmitTime = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(partFile, appendMode).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                writtenTotal += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmitTime >= 180L || (totalBytes > 0L && writtenTotal >= totalBytes)) {
                                    lastEmitTime = now
                                    updateState(
                                        OfflineModelState(
                                            modelId = spec.modelId,
                                            status = OfflineModelStatus.DOWNLOADING,
                                            downloadedBytes = writtenTotal,
                                            totalBytes = totalBytes,
                                            errorMessage = null
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (!isActive) {
                        throw CancellationException("Unduhan dibatalkan")
                    }
                }

                if (!isValidGgufFile(partFile)) {
                    partFile.delete()
                    throw IllegalStateException("File model GGUF rusak atau tidak valid.")
                }

                if (destFile.exists()) destFile.delete()
                val renamed = partFile.renameTo(destFile)
                if (!renamed) {
                    partFile.copyTo(destFile, overwrite = true)
                    partFile.delete()
                }

                updateState(
                    OfflineModelState(
                        modelId = spec.modelId,
                        status = OfflineModelStatus.READY,
                        downloadedBytes = destFile.length(),
                        totalBytes = destFile.length(),
                        errorMessage = null,
                        localFilePath = destFile.absolutePath
                    )
                )
                onFinished?.invoke(Result.success(destFile))
            } catch (e: CancellationException) {
                refreshStates()
            } catch (e: Exception) {
                updateState(
                    OfflineModelState(
                        modelId = spec.modelId,
                        status = OfflineModelStatus.ERROR,
                        downloadedBytes = if (partFile.exists()) partFile.length() else 0L,
                        totalBytes = spec.sizeBytes,
                        errorMessage = e.localizedMessage ?: "Gagal mengunduh model"
                    )
                )
                onFinished?.invoke(Result.failure(e))
            } finally {
                downloadJobs.remove(spec.modelId)
            }
        }
        downloadJobs[spec.modelId] = job
    }

    fun cancelDownload(modelId: String) {
        downloadJobs.remove(modelId)?.cancel()
        refreshStates()
    }

    fun deleteModel(modelId: String): Boolean {
        cancelDownload(modelId)
        val deletedMain = modelFileFor(modelId).let { !it.exists() || it.delete() }
        partialFileFor(modelId).delete()
        updateState(
            OfflineModelState(
                modelId = modelId,
                status = OfflineModelStatus.NOT_DOWNLOADED,
                downloadedBytes = 0L,
                totalBytes = findAiModelSpec(modelId).sizeBytes,
                errorMessage = null,
                localFilePath = null
            )
        )
        return deletedMain
    }

    private fun updateState(state: OfflineModelState) {
        _modelStates.value = _modelStates.value.toMutableMap().apply {
            put(state.modelId, state)
        }
    }

    companion object {
        private val GGUF_MAGIC = byteArrayOf(0x47, 0x47, 0x55, 0x46) // "GGUF"

        fun isValidGgufFile(file: File): Boolean {
            if (!file.exists() || !file.isFile || file.length() < 64L) return false
            return runCatching {
                FileInputStream(file).use { fis ->
                    val header = ByteArray(4)
                    val read = fis.read(header)
                    read == 4 && header.contentEquals(GGUF_MAGIC)
                }
            }.getOrDefault(false)
        }

        fun writeMockGgufHeaderForTest(file: File, payloadSizeBytes: Int = 128) {
            file.parentFile?.mkdirs()
            RandomAccessFile(file, "rw").use { raf ->
                raf.setLength(0L)
                raf.write(GGUF_MAGIC)
                raf.write(ByteArray(payloadSizeBytes))
            }
        }

        fun formatBytesHuman(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            return if (gb >= 1.0) {
                String.format(java.util.Locale.US, "%.2f GB", gb)
            } else {
                val mb = bytes / (1024.0 * 1024.0)
                String.format(java.util.Locale.US, "%.0f MB", mb.coerceAtLeast(1.0))
            }
        }
    }
}

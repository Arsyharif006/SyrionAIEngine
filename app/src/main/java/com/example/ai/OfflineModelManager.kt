package com.example.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.AiModelSpec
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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

const val DEFAULT_OFFLINE_QWEN_MODEL_ID = "qwen2.5-0.5b-instruct-q4_k_m"
const val CUSTOM_LOCAL_GGUF_MODEL_ID = "custom-local-qwen-gguf"

val SUPPORTED_AI_MODELS = listOf(
    AiModelSpec(
        modelId = "qwen2.5-0.5b-instruct-q4_k_m",
        label = "Qwen 2.5 0.5B Instruct",
        subtitle = "Ringan & cepat untuk semua perangkat (Default)",
        badge = "469 MB · Offline",
        fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
        sizeBytes = 491_400_032L,
        isQwen3 = false,
        contextSize = 3072
    ),
    AiModelSpec(
        modelId = "qwen3-0.6b-q4_k_m",
        label = "Qwen 3 0.6B",
        subtitle = "Generasi Qwen3 paling hemat memori & instan",
        badge = "378 MB · Offline",
        fileName = "Qwen3-0.6B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf",
        sizeBytes = 396_705_472L,
        isQwen3 = true,
        contextSize = 3072
    ),
    AiModelSpec(
        modelId = "qwen2.5-1.5b-instruct-q4_k_m",
        label = "Qwen 2.5 1.5B Instruct",
        subtitle = "Bahasa Indonesia lebih alami & ringkasan lebih akurat",
        badge = "1.07 GB · RAM 3GB+",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
        sizeBytes = 1_117_320_736L,
        isQwen3 = false,
        contextSize = 3072
    ),
    AiModelSpec(
        modelId = "qwen3-1.7b-q4_k_m",
        label = "Qwen 3 1.7B",
        subtitle = "Penalaran Qwen3 seimbang untuk tugas harian",
        badge = "1.06 GB · RAM 3GB+",
        fileName = "Qwen3-1.7B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf",
        sizeBytes = 1_107_409_472L,
        isQwen3 = true,
        contextSize = 3072
    ),
    AiModelSpec(
        modelId = "qwen2.5-3b-instruct-q4_k_m",
        label = "Qwen 2.5 3B Instruct",
        subtitle = "Kualitas jawaban & dokumen terbaik (butuh RAM besar)",
        badge = "2.01 GB · RAM 6GB+",
        fileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
        downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf",
        sizeBytes = 2_104_932_768L,
        isQwen3 = false,
        contextSize = 3072
    ),
    AiModelSpec(
        modelId = CUSTOM_LOCAL_GGUF_MODEL_ID,
        label = "Impor File Qwen (.gguf)",
        subtitle = "Pakai file model .gguf lokal dari memori HP (tanpa internet)",
        badge = "Lokal .gguf",
        fileName = "custom_local_model.gguf",
        downloadUrl = "",
        sizeBytes = 0L,
        isQwen3 = false,
        contextSize = 3072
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
            onFinished?.invoke(Result.failure(IllegalArgumentException("Model ini memakai impor file .gguf lokal.")))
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
                // If partial file exceeded known size (stale/corrupt), reset it
                if (spec.sizeBytes > 0L && existingBytes > spec.sizeBytes) {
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
                        errorMessage = e.localizedMessage ?: "Gagal mengunduh model Qwen"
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

    suspend fun importLocalGguf(
        uri: Uri,
        targetModelId: String = CUSTOM_LOCAL_GGUF_MODEL_ID
    ): Result<AiModelSpec> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            var displayName = ""
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) displayName = c.getString(idx).orEmpty()
                }
            }
            val matchedSlot = if (targetModelId == CUSTOM_LOCAL_GGUF_MODEL_ID && displayName.isNotBlank()) {
                inferSpecFromFileName(displayName)?.modelId ?: CUSTOM_LOCAL_GGUF_MODEL_ID
            } else {
                normalizeAiModelId(targetModelId)
            }
            val spec = findAiModelSpec(matchedSlot)
            cancelDownload(spec.modelId)

            val destFile = modelFileFor(spec.modelId)
            val tempFile = File(modelsDir, "${spec.modelId}_import.tmp")
            destFile.parentFile?.mkdirs()

            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                }
            } ?: throw IllegalStateException("Tidak bisa membaca file .gguf terpilih")

            if (!isValidGgufFile(tempFile)) {
                tempFile.delete()
                throw IllegalArgumentException("File bukan format GGUF yang valid (header GGUF tidak cocok).")
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            refreshStates()
            spec
        }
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

        fun inferSpecFromFileName(fileName: String): AiModelSpec? {
            val lower = fileName.lowercase()
            return when {
                "0.5b" in lower -> SUPPORTED_AI_MODELS.firstOrNull { it.modelId == "qwen2.5-0.5b-instruct-q4_k_m" }
                "0.6b" in lower -> SUPPORTED_AI_MODELS.firstOrNull { it.modelId == "qwen3-0.6b-q4_k_m" }
                "1.5b" in lower -> SUPPORTED_AI_MODELS.firstOrNull { it.modelId == "qwen2.5-1.5b-instruct-q4_k_m" }
                "1.7b" in lower -> SUPPORTED_AI_MODELS.firstOrNull { it.modelId == "qwen3-1.7b-q4_k_m" }
                "3b" in lower -> SUPPORTED_AI_MODELS.firstOrNull { it.modelId == "qwen2.5-3b-instruct-q4_k_m" }
                else -> null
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

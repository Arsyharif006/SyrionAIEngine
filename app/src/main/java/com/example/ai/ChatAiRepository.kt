package com.example.ai

import android.util.Log
import com.example.assistant.VoiceCommandParser
import com.example.model.AiModelSpec
import com.example.model.AiPromptFormat
import com.example.model.AiRecommendedTrack
import com.example.model.BrowserPageContext
import com.example.model.ChatAttachment
import com.example.model.ChatAttachmentType
import com.example.model.ChatMessage
import com.example.model.MusicPlaylist
import com.example.model.MusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.codeshipping.llamakotlin.LlamaConfig
import org.codeshipping.llamakotlin.LlamaModel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream

private const val TAG = "ChatAiRepository"

private val SONG_TAG_REGEX = Regex("""\[\[SONG:\s*([^|\]]+?)\s*\|\s*([^\]]+?)\s*]]""", RegexOption.IGNORE_CASE)
private val THINK_COMPLETE_REGEX = Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE)
private val THINK_OPEN_TAIL_REGEX = Regex("""<think>[\s\S]*$""", RegexOption.IGNORE_CASE)
private val GEMMA4_THOUGHT_COMPLETE_REGEX = Regex("""<\|channel>thought[\s\S]*?<channel\|>""", RegexOption.IGNORE_CASE)
private val GEMMA4_THOUGHT_OPEN_TAIL_REGEX = Regex("""<\|channel>thought[\s\S]*$""", RegexOption.IGNORE_CASE)
private val LLM_SPECIAL_TOKEN_LEFTOVER_REGEX = Regex(
    """<\|(?:im_start|im_end|endoftext|start_header_id|end_header_id|eot_id|eom_id|begin_of_text|end_of_text|turn|channel)\|>|<\|turn>(?:user|model|system)?|<turn\|>|<channel\|>|<(?:start_of_turn|end_of_turn|bos|eos)>"""
)

data class ParsedSongCandidate(
    val title: String,
    val artist: String
)

class OfflineModelNotDownloadedException(
    val spec: AiModelSpec
) : IllegalStateException(
    "Model offline ${spec.label} belum diunduh. Ketuk 'Unduh Model' di Chat AI untuk menggunakannya tanpa internet."
)

class ChatAiRepository(
    private val modelManager: OfflineModelManager? = null
) {
    private val modelMutex = Mutex()

    @Volatile
    private var loadedModel: LlamaModel? = null

    @Volatile
    private var loadedModelId: String? = null

    @Volatile
    private var loadedModelPath: String? = null

    fun systemPromptForModel(modelId: String): String =
        buildSystemPromptForSpec(findAiModelSpec(modelId))

    private fun buildSystemPromptForSpec(spec: AiModelSpec): String =
        "Kamu adalah asisten AI dari aplikasi Syrion. Saat ini kamu berjalan memakai model ${spec.label}. " +
            "ATURAN IDENTITAS: " +
            "1) Jika ditanya model apa yang kamu gunakan atau siapa dirimu, jawab bahwa kamu adalah asisten AI Syrion dengan model ${spec.label}. " +
            "2) Jika ditanya siapa pengembang, pembuat, atau developer aplikasi Syrion, jawab dengan tepat: Muhammad Arya Ramadhan yang berkolaborasi dengan RuangSintaks Indonesia. " +
            "ATURAN UMUM: Selain identitas model dan pengembang tersebut, jawab pertanyaan apa pun secara bebas, akurat, ramah, dan rapi dalam bahasa Indonesia (atau ikuti bahasa pengguna). " +
            "Kamu boleh memakai daftar atau tabel Markdown seperlunya agar mudah dibaca. " +
            "MUSIK: Jika pengguna minta rekomendasi/pilihan lagu, carikan lagu, atau playlist, sertakan setiap lagu di baris baru dengan format persis: " +
            "[[SONG: Judul Lagu | Nama Artis]] (3-5 lagu). " +
            "AKSI HP: Jika pengguna minta membuka/menutup/mengunci aplikasi, navigasi kembali/beranda, mengunci layar, scroll halaman ke atas/bawah, membuka Kontrol Aplikasi/Analisis, pasang/cek/matikan alarm atau timer, navigasi Google Maps, klik tombol layar, ambil screenshot, cari channel YouTube, buka tab Reels, atau buka chat/grup tertentu, " +
            "tulis konfirmasi singkat lalu sertakan di baris baru: " +
            "[[ACTION: {\"action\":\"\",\"app\":\"nama_app\",\"search\":\"\",\"tab\":\"\",\"chat\":\"\",\"typeText\":\"\",\"direction\":\"down\",\"hour\":-1,\"minutes\":0,\"seconds\":0,\"label\":\"\",\"searchOnly\":false,\"target\":\"\"}]] " +
            "(action: launch, close_all_tabs, close_app, type_in_chat, open_reels, scroll, set_alarm, set_timer, show_alarms, dismiss_alarm, maps_navigate, click_element, take_screenshot, open_app_control, lock_app, unlock_app, navigate_back, navigate_home, atau lock_screen)."

    fun buildContextualPrompt(
        userPrompt: String,
        libraryTracks: List<MusicTrack>,
        playlists: List<MusicPlaylist>,
        currentTrack: MusicTrack?,
        pageContext: BrowserPageContext?,
        installedAppNames: List<String> = emptyList(),
        isAccessibilityReady: Boolean = false,
        attachments: List<ChatAttachment> = emptyList()
    ): String {
        val sb = StringBuilder()
        if (pageContext != null) {
            val isForeignScreen = pageContext.url.startsWith("app://")
            sb.appendLine(if (isForeignScreen) "[KONTEKS LAYAR APLIKASI AKTIF]" else "[KONTEKS HALAMAN BROWSER AKTIF]")
            sb.appendLine("Judul: ${pageContext.title}")
            sb.appendLine(if (isForeignScreen) "Sumber: ${pageContext.url}" else "URL: ${pageContext.url}")
            if (pageContext.textSnippet.isNotBlank()) {
                val label = if (isForeignScreen) "Teks terbaca di layar:" else "Cuplikan isi halaman:"
                sb.appendLine("$label\n${pageContext.textSnippet.take(1600)}")
            }
            sb.appendLine()
        }

        val musicMentioned = userPrompt.contains("lagu", true) ||
            userPrompt.contains("musik", true) ||
            userPrompt.contains("song", true) ||
            userPrompt.contains("track", true) ||
            userPrompt.contains("playlist", true) ||
            userPrompt.contains("library", true) ||
            userPrompt.contains("putar", true) ||
            userPrompt.contains("rekomendasi", true) ||
            userPrompt.contains("mirip", true) ||
            userPrompt.contains("chill", true) ||
            userPrompt.contains("vibe", true)

        if (musicMentioned || currentTrack != null) {
            sb.appendLine("[KONTEKS PEMUTAR & MUSIC LIBRARY SYRION]")
            if (currentTrack != null) {
                sb.appendLine("Sedang diputar: ${currentTrack.title} - ${currentTrack.artist} (${currentTrack.genre})")
            }
            if (libraryTracks.isNotEmpty()) {
                val sample = libraryTracks.take(15).joinToString("; ") { "${it.title} - ${it.artist}" }
                sb.appendLine("Koleksi Music Library (${libraryTracks.size} lagu, sebagian): $sample")
            } else {
                sb.appendLine("Koleksi Music Library saat ini masih kosong.")
            }
            if (playlists.isNotEmpty()) {
                val plSummary = playlists.take(6).joinToString(", ") { "${it.name} (${it.trackIds.size})" }
                sb.appendLine("Playlist pengguna: $plSummary")
            }
            sb.appendLine()
        }

        val appActionMentioned = userPrompt.contains("buka", true) ||
            userPrompt.contains("open", true) ||
            userPrompt.contains("tutup", true) ||
            userPrompt.contains("close", true) ||
            userPrompt.contains("tab", true) ||
            userPrompt.contains("ketik", true) ||
            userPrompt.contains("tulis", true) ||
            userPrompt.contains("scroll", true) ||
            userPrompt.contains("aplikasi", true) ||
            userPrompt.contains("whatsapp", true) ||
            userPrompt.contains("wa", true) ||
            userPrompt.contains("youtube", true) ||
            userPrompt.contains("shorts", true) ||
            userPrompt.contains("instagram", true) ||
            userPrompt.contains("tiktok", true) ||
            userPrompt.contains("reels", true) ||
            userPrompt.contains("chat", true) ||
            userPrompt.contains("grup", true)

        if (appActionMentioned && installedAppNames.isNotEmpty()) {
            sb.appendLine("[APLIKASI TERPASANG DI PERANGKAT]")
            sb.appendLine("Daftar aplikasi: ${installedAppNames.take(30).joinToString(", ")}")
            sb.appendLine("Status Kontrol Layar Otomatis (Aksesibilitas): ${if (isAccessibilityReady) "Aktif" else "Belum aktif"}")
            sb.appendLine()
        }

        sb.append("[PERMINTAAN PENGGUNA]\n")
        sb.append(userPrompt)
        return sb.toString()
    }

    fun extractSongCandidates(rawText: String): List<ParsedSongCandidate> {
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<ParsedSongCandidate>()
        SONG_TAG_REGEX.findAll(rawText).forEach { match ->
            val title = match.groupValues[1].trim()
            val artist = match.groupValues[2].trim()
            val key = "${title.lowercase()}|${artist.lowercase()}"
            if (title.isNotBlank() && artist.isNotBlank() && seen.add(key)) {
                results.add(ParsedSongCandidate(title = title, artist = artist))
            }
        }
        return results
    }

    fun stripSongTagsForDisplay(rawText: String, isStreaming: Boolean): String {
        val withoutThink = stripThinkingTags(rawText, isStreaming)
        val withoutAction = VoiceCommandParser.stripActionTags(withoutThink, isStreaming)
        val withoutCompleteTags = SONG_TAG_REGEX.replace(withoutAction, "").trim()
        val cleaned = if (isStreaming) {
            withoutCompleteTags
                .replace(Regex("""\[\[SONG:[^\]]*$"""), "")
                .let { LLM_SPECIAL_TOKEN_LEFTOVER_REGEX.replace(it, "") }
                .trimEnd()
        } else {
            LLM_SPECIAL_TOKEN_LEFTOVER_REGEX.replace(withoutCompleteTags, "")
        }
        return cleaned.replace(Regex("""\n{3,}"""), "\n\n").trim()
    }

    fun toPendingRecommendations(
        candidates: List<ParsedSongCandidate>,
        libraryTracks: List<MusicTrack>
    ): List<AiRecommendedTrack> {
        return candidates.mapIndexed { idx, c ->
            val libMatch = libraryTracks.firstOrNull {
                it.title.equals(c.title, ignoreCase = true) &&
                    (it.artist.contains(c.artist, ignoreCase = true) || c.artist.contains(it.artist, ignoreCase = true))
            }
            AiRecommendedTrack(
                id = "airec_${c.title.hashCode()}_${c.artist.hashCode()}_$idx",
                title = libMatch?.title ?: c.title,
                artist = libMatch?.artist ?: c.artist,
                artworkUrl = libMatch?.artworkUrl.orEmpty(),
                durationMs = libMatch?.durationMs ?: 0L,
                resolvedTrack = libMatch,
                isInLibrary = libMatch != null,
                isResolving = libMatch == null
            )
        }
    }

    fun cancelActiveGeneration() {
        runCatching { loadedModel?.cancelGeneration() }
    }

    fun unloadModel() {
        val current = loadedModel
        loadedModel = null
        loadedModelId = null
        loadedModelPath = null
        runCatching { current?.close() }
    }

    suspend fun streamReply(
        selectedModelId: String,
        history: List<ChatMessage>,
        contextualPrompt: String,
        attachments: List<ChatAttachment> = emptyList(),
        onDelta: (String) -> Unit
    ): String = modelMutex.withLock {
        val manager = modelManager
            ?: throw IllegalStateException("OfflineModelManager belum diinisialisasi.")

        val requestedSpec = findAiModelSpec(selectedModelId)
        val readyFile = manager.resolveReadyModelFile(requestedSpec.modelId)
            ?: throw OfflineModelNotDownloadedException(requestedSpec)

        val effectiveFormat = manager.resolvePromptFormat(requestedSpec)
        val systemPrompt = buildSystemPromptForSpec(requestedSpec)
        val formattedPrompt = buildPromptForSpec(
            spec = requestedSpec,
            systemPrompt = systemPrompt,
            history = history,
            currentUserTurn = contextualPrompt,
            overrideFormat = effectiveFormat
        )

        val config = createInferenceConfig(requestedSpec, effectiveFormat)

        withContext(Dispatchers.IO) {
            val model = ensureLoadedModelLocked(requestedSpec, readyFile, config)
            val buffer = StringBuilder()
            try {
                model.generateStream(formattedPrompt, config).collect { tokenDelta ->
                    if (tokenDelta.isNotEmpty()) {
                        buffer.append(tokenDelta)
                        onDelta(buffer.toString())
                    }
                }
            } catch (e: CancellationException) {
                runCatching { model.cancelGeneration() }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Offline inference failed for ${requestedSpec.modelId}", e)
                throw e
            }
            buffer.toString()
        }
    }

    private suspend fun ensureLoadedModelLocked(
        spec: AiModelSpec,
        modelFile: File,
        config: LlamaConfig
    ): LlamaModel {
        val existing = loadedModel
        if (existing != null &&
            existing.isLoaded &&
            loadedModelId == spec.modelId &&
            loadedModelPath == modelFile.absolutePath
        ) {
            return existing
        }

        loadedModel = null
        loadedModelId = null
        loadedModelPath = null
        runCatching { existing?.close() }

        Log.d(TAG, "Loading offline LLM GGUF model: ${spec.modelId} from ${modelFile.absolutePath}")
        val freshModel = LlamaModel.load(modelFile.absolutePath, config)
        loadedModel = freshModel
        loadedModelId = spec.modelId
        loadedModelPath = modelFile.absolutePath
        return freshModel
    }

    private fun createInferenceConfig(
        spec: AiModelSpec,
        promptFormat: AiPromptFormat = spec.promptFormat
    ): LlamaConfig {
        val cpuThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        val stopSequences = when (promptFormat) {
            AiPromptFormat.LLAMA3 -> listOf("<|eot_id|>", "<|end_of_text|>", "<|eom_id|>", "<|start_header_id|>")
            AiPromptFormat.GEMMA4 -> listOf("<turn|>", "<|turn>", "<eos>")
            AiPromptFormat.GEMMA2,
            AiPromptFormat.GEMMA3 -> listOf("<end_of_turn>", "<eos>", "<start_of_turn>")
            AiPromptFormat.CHATML,
            AiPromptFormat.QWEN3_THINKING -> listOf("<|im_end|>", "<|endoftext|>", "<|im_start|>")
        }
        val temperature = when (promptFormat) {
            AiPromptFormat.QWEN3_THINKING -> 0.6f
            AiPromptFormat.LLAMA3,
            AiPromptFormat.GEMMA2,
            AiPromptFormat.GEMMA3,
            AiPromptFormat.GEMMA4 -> 0.65f
            AiPromptFormat.CHATML -> 0.7f
        }
        return LlamaConfig(
            contextSize = spec.contextSize.coerceIn(2048, 4096),
            batchSize = 512,
            threads = cpuThreads,
            threadsBatch = cpuThreads,
            temperature = temperature,
            topP = 0.90f,
            topK = 40,
            repeatPenalty = 1.12f,
            frequencyPenalty = 0f,
            presencePenalty = 0f,
            maxTokens = 768,
            stopSequences = stopSequences,
            useMmap = true,
            useMlock = false,
            gpuLayers = 0
        )
    }

    private fun buildUserTurnWithAttachments(
        contextualPrompt: String,
        attachments: List<ChatAttachment>
    ): String {
        if (attachments.isEmpty()) return contextualPrompt
        val sb = StringBuilder()
        attachments.forEach { att ->
            val file = File(att.localPath)
            if (!file.exists() || file.length() !in 1L..18_000_000L) return@forEach
            when (att.type) {
                ChatAttachmentType.PDF -> {
                    val extractedPdf = extractPdfText(file)
                    if (extractedPdf.isNotBlank()) {
                        sb.appendLine("[ISI PDF: ${att.displayName}]")
                        sb.appendLine(extractedPdf.take(MAX_PROMPT_ATTACHMENT_CHARS))
                        sb.appendLine()
                    } else {
                        sb.appendLine("[Lampiran PDF '${att.displayName}' bertipe gambar/scan tanpa teks digital yang dapat diekstrak secara offline.]")
                        sb.appendLine()
                    }
                }
                ChatAttachmentType.DOCUMENT -> {
                    val extracted = extractDocumentText(
                        file = file,
                        mimeType = att.mimeType,
                        displayName = att.displayName
                    )
                    if (extracted.isNotBlank()) {
                        sb.appendLine("[ISI DOKUMEN: ${att.displayName}]")
                        sb.appendLine(extracted.take(MAX_PROMPT_ATTACHMENT_CHARS))
                        sb.appendLine()
                    } else {
                        sb.appendLine("[Dokumen ${att.displayName} terlampir, tetapi teks di dalamnya kosong atau tidak terbaca.]")
                        sb.appendLine()
                    }
                }
                ChatAttachmentType.IMAGE -> {
                    sb.appendLine("[Lampiran Foto '${att.displayName}' disertakan. Catatan: model AI offline saat ini berbasis teks sehingga belum membaca detail piksel gambar secara langsung.]")
                    sb.appendLine()
                }
            }
        }
        sb.append(contextualPrompt)
        return sb.toString()
    }

    companion object {
        private const val MAX_EXTRACTED_DOC_CHARS = 28_000
        private const val MAX_PROMPT_ATTACHMENT_CHARS = 5_200
        private val XML_PARAGRAPH_END_REGEX = Regex("""</(?:w:p|a:p|text:p|text:h|row|si)>""", RegexOption.IGNORE_CASE)
        private val XML_TAB_REGEX = Regex("""<(?:w:tab|a:tab|text:tab)[^>]*/>""", RegexOption.IGNORE_CASE)
        private val XML_TAG_REGEX = Regex("""<[^>]+>""")
        private val SLIDE_NUM_REGEX = Regex("""slide(\d+)\.xml$""", RegexOption.IGNORE_CASE)
        private val RTF_CTRL_REGEX = Regex("""\\[a-z]+\d* ?|\\[{}\\]|[{}]""")
        private val PDF_LITERAL_TEXT_REGEX = Regex("""\(((?:\\.|[^\\()])+)\)""")

        fun stripThinkingTags(rawText: String, isStreaming: Boolean): String {
            var cleaned = THINK_COMPLETE_REGEX.replace(rawText, "")
            cleaned = GEMMA4_THOUGHT_COMPLETE_REGEX.replace(cleaned, "")
            if (isStreaming) {
                cleaned = THINK_OPEN_TAIL_REGEX.replace(cleaned, "")
                cleaned = GEMMA4_THOUGHT_OPEN_TAIL_REGEX.replace(cleaned, "")
            } else {
                cleaned = cleaned.replace(Regex("""</?think>""", RegexOption.IGNORE_CASE), "")
            }
            return cleaned.trimStart()
        }

        fun buildQwenChatMlPrompt(
            spec: AiModelSpec,
            systemPrompt: String,
            history: List<ChatMessage>,
            currentUserTurn: String
        ): String = buildPromptForSpec(
            spec = spec,
            systemPrompt = systemPrompt,
            history = history,
            currentUserTurn = currentUserTurn,
            overrideFormat = null
        )

        fun buildPromptForSpec(
            spec: AiModelSpec,
            systemPrompt: String,
            history: List<ChatMessage>,
            currentUserTurn: String,
            overrideFormat: AiPromptFormat? = null
        ): String {
            val format = overrideFormat ?: spec.promptFormat
            val recentHistory = history
                .filter { it.text.isNotBlank() && !it.isStreaming && it.id != "welcome" }
                .takeLast(6)

            fun formatHistoryBody(msg: ChatMessage): String {
                return if (!msg.isUser && msg.recommendedTracks.isNotEmpty()) {
                    val tags = msg.recommendedTracks.joinToString("\n") { "[[SONG: ${it.title} | ${it.artist}]]" }
                    "${msg.text}\n$tags".trim()
                } else {
                    msg.text.trim()
                }.take(900)
            }

            val sb = StringBuilder()
            when (format) {
                AiPromptFormat.LLAMA3 -> {
                    sb.append("<|start_header_id|>system<|end_header_id|>\n\n")
                    sb.append(systemPrompt)
                    sb.append("<|eot_id|>")
                    recentHistory.forEach { msg ->
                        val role = if (msg.isUser) "user" else "assistant"
                        sb.append("<|start_header_id|>$role<|end_header_id|>\n\n")
                        sb.append(formatHistoryBody(msg))
                        sb.append("<|eot_id|>")
                    }
                    sb.append("<|start_header_id|>user<|end_header_id|>\n\n")
                    sb.append(currentUserTurn.trim())
                    sb.append("<|eot_id|>")
                    sb.append("<|start_header_id|>assistant<|end_header_id|>\n\n")
                }

                AiPromptFormat.GEMMA4 -> {
                    var systemInjected = false
                    recentHistory.forEach { msg ->
                        val role = if (msg.isUser) "user" else "model"
                        val body = formatHistoryBody(msg)
                        val content = if (msg.isUser && !systemInjected) {
                            systemInjected = true
                            "[Instruksi Sistem]\n$systemPrompt\n\n$body"
                        } else {
                            body
                        }
                        sb.append("<|turn>$role\n")
                        sb.append(content)
                        sb.append("<turn|>\n")
                    }
                    val finalUserTurn = if (!systemInjected) {
                        "[Instruksi Sistem]\n$systemPrompt\n\n${currentUserTurn.trim()}"
                    } else {
                        currentUserTurn.trim()
                    }
                    sb.append("<|turn>user\n")
                    sb.append(finalUserTurn)
                    sb.append("<turn|>\n")
                    sb.append("<|turn>model\n")
                }

                AiPromptFormat.GEMMA2,
                AiPromptFormat.GEMMA3 -> {
                    var systemInjected = false
                    recentHistory.forEach { msg ->
                        val role = if (msg.isUser) "user" else "model"
                        val body = formatHistoryBody(msg)
                        val content = if (msg.isUser && !systemInjected) {
                            systemInjected = true
                            "[Instruksi Sistem]\n$systemPrompt\n\n$body"
                        } else {
                            body
                        }
                        sb.append("<start_of_turn>$role\n")
                        sb.append(content)
                        sb.append("<end_of_turn>\n")
                    }
                    val finalUserTurn = if (!systemInjected) {
                        "[Instruksi Sistem]\n$systemPrompt\n\n${currentUserTurn.trim()}"
                    } else {
                        currentUserTurn.trim()
                    }
                    sb.append("<start_of_turn>user\n")
                    sb.append(finalUserTurn)
                    sb.append("<end_of_turn>\n")
                    sb.append("<start_of_turn>model\n")
                }

                AiPromptFormat.QWEN3_THINKING,
                AiPromptFormat.CHATML -> {
                    val useThinkingBypass = format == AiPromptFormat.QWEN3_THINKING
                    val sysText = if (useThinkingBypass) "$systemPrompt\n/no_think" else systemPrompt
                    sb.append("<|im_start|>system\n")
                    sb.append(sysText)
                    sb.append("\n<|im_end|>\n")

                    recentHistory.forEach { msg ->
                        val role = if (msg.isUser) "user" else "assistant"
                        sb.append("<|im_start|>$role\n")
                        sb.append(formatHistoryBody(msg))
                        sb.append("\n<|im_end|>\n")
                    }

                    sb.append("<|im_start|>user\n")
                    sb.append(currentUserTurn.trim())
                    if (useThinkingBypass && !currentUserTurn.contains("/no_think")) {
                        sb.append(" /no_think")
                    }
                    sb.append("\n<|im_end|>\n")
                    sb.append("<|im_start|>assistant\n")
                    if (useThinkingBypass) {
                        sb.append("<think>\n\n</think>\n\n")
                    }
                }
            }
            return sb.toString()
        }

        fun extractPdfText(file: File): String {
            if (!file.exists() || file.length() == 0L) return ""
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return ""
            val rawIso = String(bytes, Charsets.ISO_8859_1)
            val collected = StringBuilder()

            var searchPos = 0
            while (searchPos < rawIso.length && collected.length < MAX_EXTRACTED_DOC_CHARS) {
                val streamStart = rawIso.indexOf("stream", searchPos)
                if (streamStart < 0) break
                var dataStart = streamStart + 6
                if (dataStart < rawIso.length && rawIso[dataStart] == '\r') dataStart++
                if (dataStart < rawIso.length && rawIso[dataStart] == '\n') dataStart++
                val streamEnd = rawIso.indexOf("endstream", dataStart)
                if (streamEnd < 0) break

                val headerWindow = rawIso.substring((streamStart - 160).coerceAtLeast(0), streamStart)
                val slice = bytes.copyOfRange(dataStart, streamEnd)
                val decodedStream = if (headerWindow.contains("FlateDecode", ignoreCase = true)) {
                    inflateZlibBestEffort(slice) ?: String(slice, Charsets.ISO_8859_1)
                } else {
                    String(slice, Charsets.ISO_8859_1)
                }

                if ("BT" in decodedStream || "Tj" in decodedStream || "TJ" in decodedStream) {
                    val extractedFromObj = extractTextFromPdfOperatorStream(decodedStream)
                    if (extractedFromObj.isNotBlank()) {
                        if (collected.isNotEmpty()) collected.appendLine()
                        collected.append(extractedFromObj)
                    }
                }
                searchPos = streamEnd + 9
            }

            if (collected.isBlank()) {
                val fallbackObjText = extractTextFromPdfOperatorStream(rawIso)
                if (fallbackObjText.isNotBlank()) {
                    collected.append(fallbackObjText)
                }
            }
            return collected.toString().trim().take(MAX_EXTRACTED_DOC_CHARS)
        }

        private fun inflateZlibBestEffort(data: ByteArray): String? {
            if (data.isEmpty()) return null
            return runCatching {
                InflaterInputStream(ByteArrayInputStream(data)).use { iis ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    while (out.size() < 512_000) {
                        val read = iis.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                    String(out.toByteArray(), Charsets.ISO_8859_1)
                }
            }.getOrNull()
        }

        private fun extractTextFromPdfOperatorStream(streamText: String): String {
            val out = StringBuilder()
            PDF_LITERAL_TEXT_REGEX.findAll(streamText).forEach { match ->
                val endIdx = match.range.last + 1
                val tail = streamText.substring(endIdx, (endIdx + 12).coerceAtMost(streamText.length))
                if (tail.contains("Tj") || tail.contains("TJ") || tail.contains("]") || tail.contains("'")) {
                    val unescaped = unescapePdfLiteral(match.groupValues[1]).trim()
                    if (unescaped.any { it.isLetterOrDigit() }) {
                        if (out.isNotEmpty() && !out.endsWith('\n') && !out.endsWith(' ')) {
                            out.append(' ')
                        }
                        out.append(unescaped)
                        if (tail.contains("TD") || tail.contains("Td") || tail.contains("T*")) {
                            out.append('\n')
                        }
                    }
                }
            }
            return out.toString()
                .replace(Regex("""[ \t]{2,}"""), " ")
                .replace(Regex("""\n{3,}"""), "\n\n")
                .trim()
        }

        private fun unescapePdfLiteral(raw: String): String {
            val sb = StringBuilder(raw.length)
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if (c == '\\' && i + 1 < raw.length) {
                    when (val next = raw[i + 1]) {
                        'n' -> { sb.append('\n'); i += 2 }
                        'r' -> { sb.append(' '); i += 2 }
                        't' -> { sb.append('\t'); i += 2 }
                        '\\', '(', ')' -> { sb.append(next); i += 2 }
                        else -> { sb.append(next); i += 2 }
                    }
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }

        fun extractDocumentText(file: File, mimeType: String, displayName: String): String {
            if (!file.exists() || file.length() == 0L) return ""
            val ext = displayName.substringAfterLast('.', "").lowercase()
                .ifBlank { file.extension.lowercase() }
            val lowerMime = mimeType.lowercase()

            return when {
                ext == "pdf" || lowerMime.contains("pdf") -> extractPdfText(file)

                ext in setOf("docx", "pptx", "xlsx", "odt", "odp", "ods") ||
                    lowerMime.contains("officedocument") ||
                    lowerMime.contains("opendocument") -> extractOoxmlOrOdfText(file, ext)

                ext in setOf("txt", "csv", "md", "json", "xml", "log") ||
                    lowerMime.startsWith("text/plain") ||
                    lowerMime.startsWith("text/csv") ||
                    lowerMime.startsWith("text/markdown") -> {
                    runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("").take(MAX_EXTRACTED_DOC_CHARS)
                }

                ext == "rtf" || lowerMime.contains("rtf") -> {
                    val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
                    RTF_CTRL_REGEX.replace(raw, " ")
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                        .take(MAX_EXTRACTED_DOC_CHARS)
                }

                else -> extractLegacyBinaryDocText(file)
            }
        }

        private fun extractOoxmlOrOdfText(file: File, ext: String): String {
            val parts = mutableListOf<Pair<Int, String>>()
            runCatching {
                ZipInputStream(FileInputStream(file)).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (entry.isDirectory) {
                            zis.closeEntry()
                            continue
                        }
                        val name = entry.name.lowercase()
                        val priority = when {
                            name == "word/document.xml" -> 1
                            name.startsWith("word/header") || name.startsWith("word/footer") || name == "word/footnotes.xml" -> 2
                            name.startsWith("ppt/slides/slide") && name.endsWith(".xml") -> {
                                val num = SLIDE_NUM_REGEX.find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 999
                                10 + num
                            }
                            name.startsWith("ppt/notesslides/notesslide") && name.endsWith(".xml") -> 1000
                            name == "xl/sharedstrings.xml" -> 1
                            name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> 5
                            name == "content.xml" -> 1
                            else -> -1
                        }
                        if (priority >= 0) {
                            val xml = zis.bufferedReader(Charsets.UTF_8).readText()
                            val plain = stripXmlPreservingLines(xml)
                            if (plain.isNotBlank()) {
                                val prefix = if (name.startsWith("ppt/slides/slide")) {
                                    val num = SLIDE_NUM_REGEX.find(name)?.groupValues?.get(1)
                                    if (num != null) "[Slide $num]\n" else ""
                                } else ""
                                parts += priority to "$prefix$plain"
                            }
                        }
                        zis.closeEntry()
                    }
                }
            }
            if (parts.isEmpty() && (ext == "doc" || ext == "ppt")) {
                return extractLegacyBinaryDocText(file)
            }
            return parts.sortedBy { it.first }
                .joinToString("\n\n") { it.second }
                .trim()
                .take(MAX_EXTRACTED_DOC_CHARS)
        }

        private fun stripXmlPreservingLines(xml: String): String {
            if (xml.isBlank()) return ""
            val withNewlines = XML_TAB_REGEX.replace(xml, "\t")
                .let { XML_PARAGRAPH_END_REGEX.replace(it, "\n") }
            val stripped = XML_TAG_REGEX.replace(withNewlines, "")
            return stripped
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .lines()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .joinToString("\n")
        }

        private fun extractLegacyBinaryDocText(file: File): String {
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return ""
            val sb = StringBuilder()
            val run = StringBuilder()
            for (b in bytes) {
                val ch = b.toInt() and 0xFF
                if (ch in 0x20..0x7E || ch == 0x0A || ch == 0x0D || ch == 0x09) {
                    run.append(ch.toChar())
                } else {
                    if (run.length >= 16) {
                        val candidate = run.toString().trim()
                        if (candidate.count { it.isLetterOrDigit() || it == ' ' } >= candidate.length * 0.65) {
                            sb.appendLine(candidate)
                        }
                    }
                    run.clear()
                }
                if (sb.length >= MAX_EXTRACTED_DOC_CHARS) break
            }
            if (run.length >= 16 && sb.length < MAX_EXTRACTED_DOC_CHARS) {
                val candidate = run.toString().trim()
                if (candidate.count { it.isLetterOrDigit() || it == ' ' } >= candidate.length * 0.65) {
                    sb.appendLine(candidate)
                }
            }
            return sb.toString().trim().take(MAX_EXTRACTED_DOC_CHARS)
        }
    }
}

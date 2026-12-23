package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.assistant.VoiceCommandParser
import com.example.model.AiModelSpec
import com.example.model.AiRecommendedTrack
import com.example.model.BrowserPageContext
import com.example.model.ChatAttachment
import com.example.model.ChatAttachmentType
import com.example.model.ChatMessage
import com.example.model.MusicPlaylist
import com.example.model.MusicTrack
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream

private const val TAG = "ChatAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

private val SONG_TAG_REGEX = Regex("""\[\[SONG:\s*([^|\]]+?)\s*\|\s*([^\]]+?)\s*]]""", RegexOption.IGNORE_CASE)

val SUPPORTED_AI_MODELS = listOf(
    AiModelSpec(
        modelId = "gemini-4-hydrogen",
        label = "Gemini Hydrogen (Default)",
        subtitle = "Cepat & cerdas untuk obrolan umum, lagu, dan analisis halaman",
        badge = "LOW Thinking"
    ),
    AiModelSpec(
        modelId = "gemini-3.5-flash-lite",
        label = "Gemini Flash-Lite",
        subtitle = "Latensi ultra-rendah untuk respons instan",
        badge = "MINIMAL Thinking"
    ),
    AiModelSpec(
        modelId = "gemini-3.8-flash",
        label = "Gemini Flash 3.8",
        subtitle = "Alternatif seimbang untuk penulisan & ringkasan",
        badge = "LOW Thinking"
    )
)

data class ParsedSongCandidate(
    val title: String,
    val artist: String
)

class ChatAiRepository {
    private val systemPrompt = content {
        text(
            "Kamu adalah asisten Chat AI dan asisten suara Syrion (browser, pengunduh media, pemutar musik, sekaligus kontroler aplikasi HP). " +
                "Jawab dengan bahasa Indonesia yang ramah, ringkas, jelas, dan membantu (atau ikuti bahasa pengguna jika bertanya dalam bahasa lain). " +
                "PENTING UNTUK MUSIK: Jika pengguna meminta rekomendasi lagu, memilihkan lagu, membuat antrean/playlist, mencari lagu mirip, atau memilih lagu dari Library mereka, " +
                "tulis penjelasan singkat lalu sertakan setiap lagu pilihanmu di baris baru dengan format persis: " +
                "[[SONG: Judul Lagu | Nama Artis]] " +
                "(sertakan 3 sampai 6 lagu kecuali pengguna meminta jumlah spesifik). " +
                "Dengan tag [[SONG: ... | ...]], aplikasi Syrion otomatis menampilkan tombol Putar & Tambah ke Music Library langsung di bawah jawabanmu. " +
                "PENTING UNTUK KONTROL APLIKASI HP: Jika pengguna meminta membuka aplikasi yang terpasang di HP (seperti YouTube, Instagram, WhatsApp, TikTok, Telegram, dll), " +
                "mencari channel/video di dalamnya, membuka tab tertentu (misalnya tab Reels), membuka chat/grup tertentu (misalnya chat dari Ibu atau grup FBI), " +
                "menutup aplikasi/semua tab, mengetik di chat WhatsApp, atau menggeser/scroll Reels maupun YouTube Shorts, " +
                "tulis konfirmasi singkat lalu sertakan di baris baru dengan format persis: " +
                "[[ACTION: {\"action\":\"\",\"app\":\"nama_app\",\"search\":\"kata_cari\",\"tab\":\"nama_tab\",\"chat\":\"nama_chat_atau_grup\",\"typeText\":\"\",\"direction\":\"down\"}]] " +
                "(nilai \"action\" bisa \"launch\", \"close_all_tabs\", \"close_app\", \"type_in_chat\", \"open_reels\", atau \"scroll\"; isi field yang relevan saja dan kosongkan \"\" sisanya). " +
                "Jika pengguna menyertakan konteks halaman web dari Browser Syrion, foto, PDF, atau dokumen (Word/DOCX/DOC, PowerPoint/PPTX/PPT, Excel, TXT), baca dan analisis isinya secara langsung untuk menjawab atau meringkas dengan akurat."
        )
    }

    private fun thinkingLevelFor(modelId: String): ThinkingLevel = when (modelId) {
        "gemini-3.5-flash-lite" -> ThinkingLevel.MINIMAL
        else -> ThinkingLevel.LOW
    }

    private fun createModel(modelName: String): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = thinkingLevelFor(modelName)
                }
            },
            systemInstruction = systemPrompt
        )

    private val fallbackModel by lazy {
        createModel("gemini-3.5-flash-lite")
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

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
            sb.appendLine("[KONTEKS HALAMAN BROWSER AKTIF]")
            sb.appendLine("Judul: ${pageContext.title}")
            sb.appendLine("URL: ${pageContext.url}")
            if (pageContext.textSnippet.isNotBlank()) {
                sb.appendLine("Cuplikan isi halaman:\n${pageContext.textSnippet.take(2800)}")
            }
            sb.appendLine()
        }
        if (attachments.isNotEmpty()) {
            sb.appendLine("[LAMPIRAN PENGGUNA]")
            attachments.forEach { att ->
                val kind = when (att.type) {
                    ChatAttachmentType.PDF -> "PDF"
                    ChatAttachmentType.DOCUMENT -> "Dokumen"
                    ChatAttachmentType.IMAGE -> "Foto"
                }
                sb.appendLine("- $kind: ${att.displayName} (${att.mimeType})")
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
                val sample = libraryTracks.take(20).joinToString("; ") { "${it.title} - ${it.artist}" }
                sb.appendLine("Koleksi Music Library (${libraryTracks.size} lagu, sebagian): $sample")
            } else {
                sb.appendLine("Koleksi Music Library saat ini masih kosong.")
            }
            if (playlists.isNotEmpty()) {
                val plSummary = playlists.take(8).joinToString(", ") { "${it.name} (${it.trackIds.size})" }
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
            sb.appendLine("Daftar aplikasi: ${installedAppNames.take(45).joinToString(", ")}")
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
        val withoutAction = VoiceCommandParser.stripActionTags(rawText, isStreaming)
        val withoutCompleteTags = SONG_TAG_REGEX.replace(withoutAction, "").trim()
        val cleaned = if (isStreaming) {
            withoutCompleteTags.replace(Regex("""\[\[SONG:[^\]]*$"""), "").trimEnd()
        } else {
            withoutCompleteTags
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

    suspend fun streamReply(
        selectedModelId: String,
        history: List<ChatMessage>,
        contextualPrompt: String,
        attachments: List<ChatAttachment> = emptyList(),
        onDelta: (String) -> Unit
    ): String {
        val primary = createModel(selectedModelId)
        val sdkHistory: List<Content> = history
            .filter { (it.text.isNotBlank() || it.attachments.isNotEmpty()) && !it.isStreaming }
            .takeLast(14)
            .map { msg ->
                val attachmentNote = if (msg.isUser && msg.attachments.isNotEmpty()) {
                    val names = msg.attachments.joinToString(", ") { it.displayName }
                    "[Lampiran: $names]\n"
                } else ""
                val msgText = if (!msg.isUser && msg.recommendedTracks.isNotEmpty()) {
                    val tags = msg.recommendedTracks.joinToString("\n") { "[[SONG: ${it.title} | ${it.artist}]]" }
                    "${msg.text}\n$tags".trim()
                } else {
                    (attachmentNote + msg.text).trim()
                }
                content(if (msg.isUser) "user" else "model") {
                    text(msgText)
                }
            }

        val userTurnContent: Content = withContext(Dispatchers.IO) {
            content("user") {
                attachments.forEach { att ->
                    val file = File(att.localPath)
                    if (file.exists() && file.length() in 1L..18_000_000L) {
                        when (att.type) {
                            ChatAttachmentType.PDF -> {
                                val pdfBytes = runCatching { file.readBytes() }.getOrNull()
                                if (pdfBytes != null && pdfBytes.isNotEmpty()) {
                                    inlineData(pdfBytes, "application/pdf")
                                }
                            }
                            ChatAttachmentType.DOCUMENT -> {
                                val extracted = extractDocumentText(
                                    file = file,
                                    mimeType = att.mimeType,
                                    displayName = att.displayName
                                )
                                if (extracted.isNotBlank()) {
                                    text("[ISI DOKUMEN: ${att.displayName}]\n$extracted")
                                } else {
                                    text("[Dokumen ${att.displayName} terlampir, tetapi teks di dalamnya tidak terbaca atau kosong.]")
                                }
                            }
                            ChatAttachmentType.IMAGE -> {
                                val bmp = decodeScaledBitmap(file, maxDimension = 1600)
                                if (bmp != null) {
                                    val baos = ByteArrayOutputStream()
                                    bmp.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                                    bmp.recycle()
                                    val jpegBytes = baos.toByteArray()
                                    if (jpegBytes.isNotEmpty()) {
                                        inlineData(jpegBytes, "image/jpeg")
                                    }
                                }
                            }
                        }
                    }
                }
                text(contextualPrompt)
            }
        }

        suspend fun execute(model: GenerativeModel): String {
            val chat = model.startChat(history = sdkHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(userTurnContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onDelta(buffer.toString())
                }
            }
            return buffer.toString()
        }

        return try {
            withTimeout(PRIMARY_TIMEOUT_MS) { execute(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model $selectedModelId timed out; failing over to gemini-3.5-flash-lite", e)
            withTimeout(FALLBACK_TIMEOUT_MS) { execute(fallbackModel) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e) || selectedModelId == "gemini-3.5-flash-lite") {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over to gemini-3.5-flash-lite", e)
            withTimeout(FALLBACK_TIMEOUT_MS) { execute(fallbackModel) }
        }
    }

    private fun decodeScaledBitmap(file: File, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null
        var sampleSize = 1
        while (rawW / sampleSize > maxDimension * 2 || rawH / sampleSize > maxDimension * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
        val maxSide = maxOf(decoded.width, decoded.height)
        if (maxSide <= maxDimension) return decoded
        val scale = maxDimension.toFloat() / maxSide.toFloat()
        val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
        val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    companion object {
        private const val MAX_EXTRACTED_DOC_CHARS = 28_000
        private val XML_PARAGRAPH_END_REGEX = Regex("""</(?:w:p|a:p|text:p|text:h|row|si)>""", RegexOption.IGNORE_CASE)
        private val XML_TAB_REGEX = Regex("""<(?:w:tab|a:tab|text:tab)[^>]*/>""", RegexOption.IGNORE_CASE)
        private val XML_TAG_REGEX = Regex("""<[^>]+>""")
        private val SLIDE_NUM_REGEX = Regex("""slide(\d+)\.xml$""", RegexOption.IGNORE_CASE)
        private val RTF_CTRL_REGEX = Regex("""\\[a-z]+\d* ?|\\[{}\\]|[{}]""")

        fun extractDocumentText(file: File, mimeType: String, displayName: String): String {
            if (!file.exists() || file.length() == 0L) return ""
            val ext = displayName.substringAfterLast('.', "").lowercase()
                .ifBlank { file.extension.lowercase() }
            val lowerMime = mimeType.lowercase()

            return when {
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
            // Legacy .doc / .ppt files store readable ASCII/UTF-8 runs interleaved with OLE headers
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

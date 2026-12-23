package com.example.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.model.DocumentDraftState
import com.example.model.DocumentImagePage
import com.example.model.DocumentOutputFormat
import com.example.model.GeneratedDocumentItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class DocumentStudioRepository(private val context: Context) {

    private val docsDir: File
        get() = File(context.filesDir, "documents").apply { mkdirs() }
    private val pagesDir: File
        get() = File(context.filesDir, "doc_images").apply { mkdirs() }
    private val docsIndexFile: File
        get() = File(context.filesDir, "generated_documents_v1.json")

    private val _draft = MutableStateFlow(DocumentDraftState())
    val draft: StateFlow<DocumentDraftState> = _draft.asStateFlow()

    private val _documents = MutableStateFlow<List<GeneratedDocumentItem>>(emptyList())
    val documents: StateFlow<List<GeneratedDocumentItem>> = _documents.asStateFlow()

    init {
        loadDocumentsIndex()
    }

    fun updateDraftTitle(title: String) {
        _draft.value = _draft.value.copy(title = title)
    }

    fun updateDraftDescription(description: String) {
        _draft.value = _draft.value.copy(description = description)
    }

    fun setDraftFormat(format: DocumentOutputFormat) {
        _draft.value = _draft.value.copy(format = format)
    }

    fun rotateDraftPage(pageId: String, deltaDegrees: Int) {
        _draft.value = _draft.value.copy(
            pages = _draft.value.pages.map { page ->
                if (page.id == pageId) {
                    val next = ((page.rotationDegrees + deltaDegrees) % 360 + 360) % 360
                    page.copy(rotationDegrees = next)
                } else page
            }
        )
    }

    fun moveDraftPage(pageId: String, direction: Int) {
        val current = _draft.value.pages.toMutableList()
        val idx = current.indexOfFirst { it.id == pageId }
        if (idx < 0) return
        val target = (idx + direction).coerceIn(0, current.lastIndex)
        if (target == idx) return
        val moved = current.removeAt(idx)
        current.add(target, moved)
        _draft.value = _draft.value.copy(pages = current)
    }

    fun reorderDraftPage(fromIndex: Int, toIndex: Int) {
        val current = _draft.value.pages.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val moved = current.removeAt(fromIndex)
        current.add(toIndex, moved)
        _draft.value = _draft.value.copy(pages = current)
    }

    fun removeDraftPage(pageId: String) {
        _draft.value = _draft.value.copy(
            pages = _draft.value.pages.filterNot { it.id == pageId }
        )
    }

    fun replaceDraftPageImage(pageId: String, newImagePath: String) {
        _draft.value = _draft.value.copy(
            pages = _draft.value.pages.map { page ->
                if (page.id == pageId) page.copy(localImagePath = newImagePath) else page
            }
        )
    }

    fun clearDraft() {
        _draft.value = DocumentDraftState()
    }

    fun loadDocumentIntoDraft(doc: GeneratedDocumentItem) {
        val survivingPages = doc.pages.filter { File(it.localImagePath).exists() }
        _draft.value = DocumentDraftState(
            title = doc.title,
            description = doc.description,
            pages = survivingPages,
            format = doc.format
        )
    }

    suspend fun importMediaUris(
        uris: List<Uri>,
        replaceDraft: Boolean = false
    ): List<DocumentImagePage> = withContext(Dispatchers.IO) {
        val imported = uris.mapNotNull { uri ->
            copyAndNormalizeMediaUri(uri)
        }
        val current = if (replaceDraft) emptyList() else _draft.value.pages
        _draft.value = _draft.value.copy(pages = current + imported)
        imported
    }

    suspend fun appendLocalImageFile(
        imagePath: String,
        caption: String = ""
    ): DocumentImagePage? = withContext(Dispatchers.IO) {
        val src = File(imagePath)
        if (!src.exists()) return@withContext null
        val pageId = UUID.randomUUID().toString().take(10)
        val ext = if (src.extension.equals("png", ignoreCase = true)) "png" else "jpg"
        val dest = File(pagesDir, "page_$pageId.$ext")
        src.copyTo(dest, overwrite = true)
        val page = DocumentImagePage(
            id = pageId,
            localImagePath = dest.absolutePath,
            rotationDegrees = 0,
            caption = caption
        )
        _draft.value = _draft.value.copy(pages = _draft.value.pages + page)
        page
    }

    suspend fun generateDocument(
        title: String,
        description: String,
        pages: List<DocumentImagePage>,
        format: DocumentOutputFormat
    ): Result<GeneratedDocumentItem> = withContext(Dispatchers.IO) {
        runCatching {
            require(pages.isNotEmpty() || description.isNotBlank()) {
                "Tambahkan minimal 1 foto atau deskripsi sebelum membuat dokumen"
            }
            val cleanTitle = title.trim().ifBlank {
                "Tugas_${SimpleDateFormat("ddMMyy_HHmm", Locale.getDefault()).format(Date())}"
            }
            val cleanDesc = description.trim()
            val safeBase = cleanTitle
                .replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
                .trim()
                .replace(Regex("\\s+"), "_")
                .take(44)
                .ifBlank { "dokumen_syrion" }
            val docId = UUID.randomUUID().toString().take(10)
            val outFile = File(docsDir, "${safeBase}_$docId.${format.ext}")

            when (format) {
                DocumentOutputFormat.PDF -> buildPdfFile(outFile, cleanTitle, cleanDesc, pages)
                DocumentOutputFormat.DOCX -> buildDocxFile(outFile, cleanTitle, cleanDesc, pages)
            }

            val sizeBytes = outFile.length().coerceAtLeast(1L)
            val generated = GeneratedDocumentItem(
                id = docId,
                title = cleanTitle,
                description = cleanDesc,
                format = format,
                filePath = outFile.absolutePath,
                pageCount = max(1, pages.size),
                sizeText = formatFileSize(sizeBytes),
                pages = pages,
                createdAtMillis = System.currentTimeMillis()
            )
            val updated = listOf(generated) + _documents.value
            _documents.value = updated
            saveDocumentsIndex(updated)
            generated
        }
    }

    fun deleteDocument(docId: String) {
        val target = _documents.value.firstOrNull { it.id == docId } ?: return
        runCatching { File(target.filePath).delete() }
        val updated = _documents.value.filterNot { it.id == docId }
        _documents.value = updated
        saveDocumentsIndex(updated)
    }

    suspend fun exportDocumentToDownloads(item: GeneratedDocumentItem): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(item.filePath)
            require(src.exists()) { "File dokumen tidak ditemukan" }
            val displayName = src.name
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, item.format.mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Syrion")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Gagal mengakses folder Downloads")
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    src.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Gagal menyalin dokumen")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Syrion"
                ).apply { mkdirs() }
                src.copyTo(File(dir, displayName), overwrite = true)
            }
            "Tersimpan di Downloads/Syrion/$displayName"
        }
    }

    fun buildOpenIntent(item: GeneratedDocumentItem): Intent? {
        val file = File(item.filePath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.format.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareIntent(item: GeneratedDocumentItem): Intent? {
        val file = File(item.filePath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = item.format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun copyAndNormalizeMediaUri(uri: Uri): DocumentImagePage? {
        val mime = runCatching { context.contentResolver.getType(uri).orEmpty() }.getOrDefault("")
        val isVideo = mime.startsWith("video/", ignoreCase = true) ||
            uri.toString().lowercase().let { it.endsWith(".mp4") || it.endsWith(".mkv") || it.endsWith(".mov") }
        val pageId = UUID.randomUUID().toString().take(10)
        val outFile = File(pagesDir, "page_$pageId.jpg")

        val bitmap: Bitmap? = if (isVideo) {
            extractVideoFrame(uri)
        } else {
            decodeOrientedImage(uri, maxDim = 1800)
        }
        val valid = bitmap ?: return null
        FileOutputStream(outFile).use { fos ->
            valid.compress(Bitmap.CompressFormat.JPEG, 92, fos)
        }
        return DocumentImagePage(
            id = pageId,
            localImagePath = outFile.absolutePath,
            rotationDegrees = 0,
            sourceIsVideo = isVideo,
            caption = if (isVideo) "Frame Video" else ""
        )
    }

    private fun extractVideoFrame(uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val raw = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
            raw?.let { downscaleIfNeeded(it, 1800) }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeOrientedImage(uri: Uri, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = ImageBackgroundRemover.calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val exifDeg = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)

        val rotated = rotateBitmap(raw, exifDeg)
        return downscaleIfNeeded(rotated, maxDim)
    }

    private fun loadDocumentsIndex() {
        if (!docsIndexFile.exists()) return
        runCatching {
            val arr = JSONArray(docsIndexFile.readText())
            val list = mutableListOf<GeneratedDocumentItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val path = obj.getString("filePath")
                if (!File(path).exists()) continue
                val fmt = runCatching {
                    DocumentOutputFormat.valueOf(obj.getString("format"))
                }.getOrDefault(DocumentOutputFormat.PDF)
                val pagesArr = obj.optJSONArray("pages") ?: JSONArray()
                val pages = mutableListOf<DocumentImagePage>()
                for (j in 0 until pagesArr.length()) {
                    val p = pagesArr.getJSONObject(j)
                    pages.add(
                        DocumentImagePage(
                            id = p.getString("id"),
                            localImagePath = p.getString("localImagePath"),
                            rotationDegrees = p.optInt("rotationDegrees", 0),
                            sourceIsVideo = p.optBoolean("sourceIsVideo", false),
                            caption = p.optString("caption", "")
                        )
                    )
                }
                list.add(
                    GeneratedDocumentItem(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        description = obj.optString("description", ""),
                        format = fmt,
                        filePath = path,
                        pageCount = obj.optInt("pageCount", max(1, pages.size)),
                        sizeText = obj.optString("sizeText", formatFileSize(File(path).length())),
                        pages = pages,
                        createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis())
                    )
                )
            }
            _documents.value = list
        }
    }

    private fun saveDocumentsIndex(items: List<GeneratedDocumentItem>) {
        runCatching {
            val arr = JSONArray()
            items.forEach { doc ->
                val pagesArr = JSONArray()
                doc.pages.forEach { p ->
                    pagesArr.put(
                        JSONObject().apply {
                            put("id", p.id)
                            put("localImagePath", p.localImagePath)
                            put("rotationDegrees", p.rotationDegrees)
                            put("sourceIsVideo", p.sourceIsVideo)
                            put("caption", p.caption)
                        }
                    )
                }
                arr.put(
                    JSONObject().apply {
                        put("id", doc.id)
                        put("title", doc.title)
                        put("description", doc.description)
                        put("format", doc.format.name)
                        put("filePath", doc.filePath)
                        put("pageCount", doc.pageCount)
                        put("sizeText", doc.sizeText)
                        put("pages", pagesArr)
                        put("createdAtMillis", doc.createdAtMillis)
                    }
                )
            }
            docsIndexFile.writeText(arr.toString())
        }
    }

    companion object {
        fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
            val norm = ((degrees % 360) + 360) % 360
            if (norm == 0) return source
            val m = Matrix().apply { postRotate(norm.toFloat()) }
            return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        }

        private fun downscaleIfNeeded(bmp: Bitmap, maxDim: Int): Bitmap {
            val longest = max(bmp.width, bmp.height)
            if (longest <= maxDim) return bmp
            val scale = maxDim.toFloat() / longest.toFloat()
            val w = (bmp.width * scale).roundToInt().coerceAtLeast(1)
            val h = (bmp.height * scale).roundToInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(bmp, w, h, true)
        }

        fun formatFileSize(bytes: Long): String {
            return when {
                bytes < 1024L -> "$bytes B"
                bytes < 1024L * 1024L -> "${(bytes / 1024.0).roundToInt()} KB"
                else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            }
        }

        /**
         * Generates a crisp A4 multi-page PDF with description at the top of page 1
         * followed by rotated/oriented images on cleanly margined pages.
         */
        fun buildPdfFile(
            outFile: File,
            title: String,
            description: String,
            pages: List<DocumentImagePage>
        ) {
            val nativeOk = runCatching {
                buildPdfWithNativePdfDocument(outFile, title, description, pages)
            }.isSuccess
            if (!nativeOk || !outFile.exists() || outFile.length() < 64L) {
                buildPurePdfFallback(outFile, title, description, pages)
            }
        }

        private fun buildPdfWithNativePdfDocument(
            outFile: File,
            title: String,
            description: String,
            pages: List<DocumentImagePage>
        ) {
            val pageW = 1190
            val pageH = 1684
            val margin = 72f
            val contentW = pageW - margin * 2f

            val pdf = PdfDocument()
            try {
                var pageNumber = 1
                var currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNumber).create())
                var canvas = currentPage.canvas
                canvas.drawColor(Color.WHITE)

                val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(0, 36, 127)
                }
                val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(15, 23, 42)
                    textSize = 36f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(100, 116, 139)
                    textSize = 18f
                }
                val descPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(30, 41, 59)
                    textSize = 23f
                }
                val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(71, 85, 105)
                    textSize = 19f
                }
                val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(226, 232, 240)
                    strokeWidth = 2f
                }

                var y = margin
                // Top accent bar + Title
                canvas.drawRoundRect(RectF(margin, y, margin + 72f, y + 8f), 4f, 4f, accentPaint)
                y += 22f

                val titleLayout = StaticLayout.Builder
                    .obtain(title, 0, title.length, titlePaint, contentW.toInt())
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(4f, 1.05f)
                    .build()
                canvas.save()
                canvas.translate(margin, y)
                titleLayout.draw(canvas)
                canvas.restore()
                y += titleLayout.height + 10f

                val dateLabel = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()).format(Date())
                val metaText = "$dateLabel  •  ${pages.size} lampiran"
                canvas.drawText(metaText, margin, y + 18f, metaPaint)
                y += 34f

                if (description.isNotBlank()) {
                    canvas.drawLine(margin, y, pageW - margin, y, dividerPaint)
                    y += 18f

                    val descLayout = StaticLayout.Builder
                        .obtain(description, 0, description.length, descPaint, contentW.toInt())
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(6f, 1.15f)
                        .build()

                    // Handle very long multi-line descriptions cleanly
                    if (y + descLayout.height > pageH - margin - 40f) {
                        val lines = description.split('\n')
                        for (line in lines) {
                            val lineLayout = StaticLayout.Builder
                                .obtain(line.ifEmpty { " " }, 0, line.ifEmpty { " " }.length, descPaint, contentW.toInt())
                                .build()
                            if (y + lineLayout.height > pageH - margin - 40f) {
                                pdf.finishPage(currentPage)
                                pageNumber++
                                currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNumber).create())
                                canvas = currentPage.canvas
                                canvas.drawColor(Color.WHITE)
                                y = margin
                            }
                            canvas.save()
                            canvas.translate(margin, y)
                            lineLayout.draw(canvas)
                            canvas.restore()
                            y += lineLayout.height + 4f
                        }
                    } else {
                        canvas.save()
                        canvas.translate(margin, y)
                        descLayout.draw(canvas)
                        canvas.restore()
                        y += descLayout.height + 14f
                    }
                }

                canvas.drawLine(margin, y, pageW - margin, y, dividerPaint)
                y += 28f

                pages.forEachIndexed { idx, page ->
                    val rawBmp = decodePageBitmapForExport(page.localImagePath, maxDim = 1600)
                    if (rawBmp != null) {
                        val oriented = rotateBitmap(rawBmp, page.rotationDegrees)
                        val availableH = (pageH - margin - 46f) - y
                        if (availableH < 440f) {
                            pdf.finishPage(currentPage)
                            pageNumber++
                            currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNumber).create())
                            canvas = currentPage.canvas
                            canvas.drawColor(Color.WHITE)
                            y = margin
                        }

                        val maxDrawW = contentW
                        val maxDrawH = (pageH - margin - 46f) - y
                        val scale = min(maxDrawW / oriented.width.toFloat(), maxDrawH / oriented.height.toFloat())
                        val drawW = oriented.width * scale
                        val drawH = oriented.height * scale
                        val left = margin + (contentW - drawW) / 2f

                        val dstRect = RectF(left, y, left + drawW, y + drawH)
                        // Subtle light border behind transparent/white-background photos
                        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.rgb(226, 232, 240)
                            style = Paint.Style.STROKE
                            strokeWidth = 1.5f
                        }
                        canvas.drawBitmap(oriented, null, dstRect, Paint(Paint.FILTER_BITMAP_FLAG))
                        canvas.drawRect(dstRect, framePaint)

                        val capText = buildString {
                            append("Foto ${idx + 1}")
                            if (page.caption.isNotBlank()) append(" · ${page.caption}")
                        }
                        canvas.drawText(capText, margin, dstRect.bottom + 24f, captionPaint)
                        y = dstRect.bottom + 54f
                    }
                }

                pdf.finishPage(currentPage)
                FileOutputStream(outFile).use { fos ->
                    pdf.writeTo(fos)
                }
            } finally {
                runCatching { pdf.close() }
            }
        }

        /**
         * Standards-compliant pure Kotlin PDF 1.4 writer embedding Helvetica text + rotated JPEG /DCTDecode XObjects.
         */
        private fun buildPurePdfFallback(
            outFile: File,
            title: String,
            description: String,
            pages: List<DocumentImagePage>
        ) {
            val a4W = 595
            val a4H = 842
            val margin = 42f
            val contentW = a4W - margin * 2f

            val baos = ByteArrayOutputStream()
            val offsets = mutableListOf<Int>()

            fun writeAscii(s: String) {
                baos.write(s.toByteArray(Charsets.ISO_8859_1))
            }

            fun beginObj(id: Int) {
                offsets.add(baos.size())
                writeAscii("$id 0 obj\n")
            }

            fun pdfTextEscape(s: String): String {
                val safe = s.map { ch -> if (ch.code in 32..126) ch else ' ' }.joinToString("")
                return safe.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
            }

            writeAscii("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n")

            // Pre-encode rotated JPEGs
            data class JpegImg(val width: Int, val height: Int, val bytes: ByteArray, val caption: String)
            val jpegs = pages.mapIndexedNotNull { idx, page ->
                val bmp = decodePageBitmapForExport(page.localImagePath, maxDim = 1400) ?: return@mapIndexedNotNull null
                val oriented = rotateBitmap(bmp, page.rotationDegrees)
                val flat = if (oriented.hasAlpha()) {
                    Bitmap.createBitmap(oriented.width, oriented.height, Bitmap.Config.ARGB_8888).apply {
                        val c = Canvas(this)
                        c.drawColor(Color.WHITE)
                        c.drawBitmap(oriented, 0f, 0f, null)
                    }
                } else oriented
                val jOut = ByteArrayOutputStream()
                flat.compress(Bitmap.CompressFormat.JPEG, 90, jOut)
                JpegImg(flat.width, flat.height, jOut.toByteArray(), page.caption.ifBlank { "Foto ${idx + 1}" })
            }

            // Object IDs: 1 = Catalog, 2 = Pages, 3 = FontRegular, 4 = FontBold
            beginObj(1)
            writeAscii("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

            val pageObjIds = mutableListOf<Int>()
            val fontRegularId = 3
            val fontBoldId = 4
            var nextId = 5

            // Defer writing obj 2 (/Pages) by building page contents + image XObjects first in order?
            // Simpler: reserve obj 2 index cleanly using precomputed Page/Content/XObject IDs!
            data class PageEntry(
                val pageObjId: Int,
                val contentObjId: Int,
                val contentStream: ByteArray,
                val imgObjId: Int?,
                val imgName: String?,
                val jpeg: JpegImg?
            )

            val entries = mutableListOf<PageEntry>()
            if (jpegs.isEmpty()) {
                val pId = nextId++
                val cId = nextId++
                pageObjIds.add(pId)
                val cs = buildString {
                    appendLine("BT /F2 18 Tf $margin ${a4H - margin - 20f} Td (${pdfTextEscape(title)}) Tj ET")
                    var y = a4H - margin - 50f
                    description.split('\n').forEach { line ->
                        appendLine("BT /F1 11 Tf $margin $y Td (${pdfTextEscape(line)}) Tj ET")
                        y -= 16f
                    }
                }.toByteArray(Charsets.ISO_8859_1)
                entries.add(PageEntry(pId, cId, cs, null, null, null))
            } else {
                jpegs.forEachIndexed { idx, img ->
                    val pId = nextId++
                    val cId = nextId++
                    val imgId = nextId++
                    val imgName = "/Im${idx + 1}"
                    pageObjIds.add(pId)

                    val sb = StringBuilder()
                    var topY = a4H - margin
                    if (idx == 0) {
                        sb.appendLine("BT /F2 18 Tf $margin ${topY - 18f} Td (${pdfTextEscape(title)}) Tj ET")
                        topY -= 42f
                        if (description.isNotBlank()) {
                            description.split('\n').forEach { line ->
                                if (topY > 300f) {
                                    sb.appendLine("BT /F1 11 Tf $margin $topY Td (${pdfTextEscape(line)}) Tj ET")
                                    topY -= 16f
                                }
                            }
                            topY -= 14f
                        }
                    }
                    val availH = (topY - margin - 24f).coerceAtLeast(120f)
                    val scale = min(contentW / img.width.toFloat(), availH / img.height.toFloat())
                    val drawW = img.width * scale
                    val drawH = img.height * scale
                    val drawX = margin + (contentW - drawW) / 2f
                    val drawY = topY - drawH
                    sb.appendLine("q $drawW 0 0 $drawH $drawX $drawY cm $imgName Do Q")
                    sb.appendLine("BT /F1 10 Tf $margin ${drawY - 16f} Td (${pdfTextEscape(img.caption)}) Tj ET")

                    entries.add(PageEntry(pId, cId, sb.toString().toByteArray(Charsets.ISO_8859_1), imgId, imgName, img))
                }
            }

            beginObj(2)
            writeAscii("<< /Type /Pages /Kids [${pageObjIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageObjIds.size} >>\nendobj\n")

            beginObj(fontRegularId)
            writeAscii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")

            beginObj(fontBoldId)
            writeAscii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>\nendobj\n")

            entries.forEach { entry ->
                beginObj(entry.pageObjId)
                val xobjPart = if (entry.imgObjId != null && entry.imgName != null) {
                    " /XObject << ${entry.imgName} ${entry.imgObjId} 0 R >>"
                } else ""
                writeAscii(
                    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $a4W $a4H] " +
                        "/Resources << /Font << /F1 3 0 R /F2 4 0 R >>$xobjPart >> " +
                        "/Contents ${entry.contentObjId} 0 R >>\nendobj\n"
                )

                beginObj(entry.contentObjId)
                writeAscii("<< /Length ${entry.contentStream.size} >>\nstream\n")
                baos.write(entry.contentStream)
                writeAscii("\nendstream\nendobj\n")

                if (entry.imgObjId != null && entry.jpeg != null) {
                    beginObj(entry.imgObjId)
                    writeAscii(
                        "<< /Type /XObject /Subtype /Image /Width ${entry.jpeg.width} " +
                            "/Height ${entry.jpeg.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                            "/Filter /DCTDecode /Length ${entry.jpeg.bytes.size} >>\nstream\n"
                    )
                    baos.write(entry.jpeg.bytes)
                    writeAscii("\nendstream\nendobj\n")
                }
            }

            val xrefOffset = baos.size()
            writeAscii("xref\n0 ${offsets.size + 1}\n")
            writeAscii("0000000000 65535 f \n")
            offsets.forEach { off ->
                writeAscii(String.format(Locale.US, "%010d 00000 n \n", off))
            }
            writeAscii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")

            FileOutputStream(outFile).use { fos ->
                fos.write(baos.toByteArray())
            }
        }

        /**
         * Builds a standards-compliant OOXML (.docx) Word document containing title,
         * description header paragraphs, and pre-rotated embedded JPEG/PNG images.
         */
        fun buildDocxFile(
            outFile: File,
            title: String,
            description: String,
            pages: List<DocumentImagePage>
        ) {
            data class EmbeddedPic(
                val relId: String,
                val fileName: String,
                val bytes: ByteArray,
                val emuW: Long,
                val emuH: Long,
                val caption: String
            )

            // 6.27 inches printable A4 width in EMU (1 inch = 914400 EMU)
            val maxContentWidthEmu = 5_733_288L
            val maxContentHeightEmu = 7_800_000L

            val embeddedPics = pages.mapIndexedNotNull { idx, page ->
                val bmp = decodePageBitmapForExport(page.localImagePath, maxDim = 1600) ?: return@mapIndexedNotNull null
                val oriented = rotateBitmap(bmp, page.rotationDegrees)
                val baos = ByteArrayOutputStream()
                // Flatten transparent PNGs onto clean white background for Word compatibility
                val exportBmp = if (oriented.hasAlpha()) {
                    Bitmap.createBitmap(oriented.width, oriented.height, Bitmap.Config.ARGB_8888).apply {
                        val c = Canvas(this)
                        c.drawColor(Color.WHITE)
                        c.drawBitmap(oriented, 0f, 0f, null)
                    }
                } else oriented
                exportBmp.compress(Bitmap.CompressFormat.JPEG, 90, baos)

                val w = exportBmp.width.coerceAtLeast(1).toDouble()
                val h = exportBmp.height.coerceAtLeast(1).toDouble()
                val ratio = min(maxContentWidthEmu / w, maxContentHeightEmu / h)
                val emuW = (w * ratio).roundToInt().toLong().coerceAtLeast(100_000L)
                val emuH = (h * ratio).roundToInt().toLong().coerceAtLeast(100_000L)

                EmbeddedPic(
                    relId = "rId${idx + 1}",
                    fileName = "image${idx + 1}.jpg",
                    bytes = baos.toByteArray(),
                    emuW = emuW,
                    emuH = emuH,
                    caption = page.caption.ifBlank { "Foto ${idx + 1}" }
                )
            }

            val contentTypesXml = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Default Extension="jpg" ContentType="image/jpeg"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                </Types>
            """.trimIndent()

            val rootRelsXml = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>
            """.trimIndent()

            val docRelsXml = buildString {
                appendLine("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                appendLine("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                embeddedPics.forEach { pic ->
                    appendLine("""  <Relationship Id="${pic.relId}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/${pic.fileName}"/>""")
                }
                append("</Relationships>")
            }

            val bodyXml = buildString {
                // Title paragraph
                appendLine(
                    """
                    <w:p>
                      <w:pPr><w:spacing w:after="120"/></w:pPr>
                      <w:r>
                        <w:rPr><w:b/><w:color w:val="00247F"/><w:sz w:val="36"/><w:szCs w:val="36"/></w:rPr>
                        <w:t xml:space="preserve">${xmlEscape(title)}</w:t>
                      </w:r>
                    </w:p>
                    """.trimIndent()
                )
                // Description paragraphs (preserve every newline cleanly)
                if (description.isNotBlank()) {
                    description.split('\n').forEach { line ->
                        appendLine(
                            """
                            <w:p>
                              <w:pPr><w:spacing w:after="80"/></w:pPr>
                              <w:r>
                                <w:rPr><w:sz w:val="24"/><w:szCs w:val="24"/></w:rPr>
                                <w:t xml:space="preserve">${xmlEscape(line)}</w:t>
                              </w:r>
                            </w:p>
                            """.trimIndent()
                        )
                    }
                    // Subtle spacer after description
                    appendLine("""<w:p><w:pPr><w:pBdr><w:bottom w:val="single" w:sz="6" w:space="6" w:color="CBD5E1"/></w:pBdr><w:spacing w:after="200"/></w:pPr></w:p>""")
                }

                // Embedded oriented images
                embeddedPics.forEachIndexed { idx, pic ->
                    val docPrId = idx + 1
                    appendLine(
                        """
                        <w:p>
                          <w:pPr><w:jc w:val="center"/><w:spacing w:before="120" w:after="80"/></w:pPr>
                          <w:r>
                            <w:drawing>
                              <wp:inline distT="0" distB="0" distL="0" distR="0"
                                xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing">
                                <wp:extent cx="${pic.emuW}" cy="${pic.emuH}"/>
                                <wp:docPr id="$docPrId" name="${xmlEscape(pic.fileName)}"/>
                                <wp:cNvGraphicFramePr>
                                  <a:graphicFrameLocks xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" noChangeAspect="1"/>
                                </wp:cNvGraphicFramePr>
                                <a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                                  <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                                    <pic:pic xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">
                                      <pic:nvPicPr>
                                        <pic:cNvPr id="$docPrId" name="${xmlEscape(pic.fileName)}"/>
                                        <pic:cNvPicPr/>
                                      </pic:nvPicPr>
                                      <pic:blipFill>
                                        <a:blip r:embed="${pic.relId}" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"/>
                                        <a:stretch><a:fillRect/></a:stretch>
                                      </pic:blipFill>
                                      <pic:spPr>
                                        <a:xfrm>
                                          <a:off x="0" y="0"/>
                                          <a:ext cx="${pic.emuW}" cy="${pic.emuH}"/>
                                        </a:xfrm>
                                        <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
                                      </pic:spPr>
                                    </pic:pic>
                                  </a:graphicData>
                                </a:graphic>
                              </wp:inline>
                            </w:drawing>
                          </w:r>
                        </w:p>
                        <w:p>
                          <w:pPr><w:jc w:val="center"/><w:spacing w:after="220"/></w:pPr>
                          <w:r>
                            <w:rPr><w:i/><w:color w:val="64748B"/><w:sz w:val="18"/><w:szCs w:val="18"/></w:rPr>
                            <w:t xml:space="preserve">${xmlEscape(pic.caption)}</w:t>
                          </w:r>
                        </w:p>
                        """.trimIndent()
                    )
                }
            }

            val documentXml = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <w:body>
                    $bodyXml
                    <w:sectPr>
                      <w:pgSz w:w="11906" w:h="16838"/>
                      <w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="708" w:footer="708" w:gutter="0"/>
                    </w:sectPr>
                  </w:body>
                </w:document>
            """.trimIndent()

            ZipOutputStream(FileOutputStream(outFile)).use { zip ->
                fun writeTextEntry(path: String, text: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                writeTextEntry("[Content_Types].xml", contentTypesXml)
                writeTextEntry("_rels/.rels", rootRelsXml)
                writeTextEntry("word/_rels/document.xml.rels", docRelsXml)
                writeTextEntry("word/document.xml", documentXml)
                embeddedPics.forEach { pic ->
                    zip.putNextEntry(ZipEntry("word/media/${pic.fileName}"))
                    zip.write(pic.bytes)
                    zip.closeEntry()
                }
            }
        }

        private fun decodePageBitmapForExport(path: String, maxDim: Int): Bitmap? {
            val file = File(path)
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = ImageBackgroundRemover.calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return BitmapFactory.decodeFile(file.absolutePath, opts)
        }

        private fun xmlEscape(text: String): String {
            return text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")
        }
    }
}

package com.example.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.model.BgRemovalMode
import com.example.model.BgRemovedImageItem
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class ImageBackgroundRemover(private val context: Context) {

    private val bgDir: File
        get() = File(context.filesDir, "bg_removed").apply { mkdirs() }
    private val historyFile: File
        get() = File(context.filesDir, "bg_removed_history_v1.json")

    private val _history = MutableStateFlow<List<BgRemovedImageItem>>(emptyList())
    val history: StateFlow<List<BgRemovedImageItem>> = _history.asStateFlow()

    init {
        loadHistory()
    }

    suspend fun removeBackgroundFromUri(
        uri: Uri,
        mode: BgRemovalMode = BgRemovalMode.AUTO_SUBJECT,
        sensitivity: Float = 0.55f
    ): Result<BgRemovedImageItem> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceName = resolveDisplayName(uri).ifBlank { "gambar_${System.currentTimeMillis() % 10000}" }
            val decoded = decodeOrientedBitmapFromUri(uri, maxDimension = 1600)
                ?: error("Gambar tidak dapat dibaca")
            processBitmap(
                sourceBitmap = decoded,
                sourceName = sourceName,
                mode = mode,
                sensitivity = sensitivity
            )
        }
    }

    suspend fun removeBackgroundFromFile(
        filePath: String,
        displayName: String = "gambar",
        mode: BgRemovalMode = BgRemovalMode.AUTO_SUBJECT,
        sensitivity: Float = 0.55f
    ): Result<BgRemovedImageItem> = withContext(Dispatchers.IO) {
        runCatching {
            val decoded = decodeSampledFile(File(filePath), maxDimension = 1600)
                ?: error("File gambar tidak ditemukan")
            processBitmap(
                sourceBitmap = decoded,
                sourceName = displayName,
                mode = mode,
                sensitivity = sensitivity
            )
        }
    }

    private suspend fun processBitmap(
        sourceBitmap: Bitmap,
        sourceName: String,
        mode: BgRemovalMode,
        sensitivity: Float
    ): BgRemovedImageItem {
        val id = UUID.randomUUID().toString().take(10)
        val originalFile = File(bgDir, "orig_$id.png")
        FileOutputStream(originalFile).use { fos ->
            sourceBitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }

        var usedLabel = mode.label
        val cutout = when (mode) {
            BgRemovalMode.AUTO_SUBJECT -> {
                val mlResult = runCatching {
                    runMlKitSubjectSegmentation(sourceBitmap, sensitivity)
                }.getOrNull()
                if (mlResult != null) {
                    usedLabel = "Auto AI"
                    mlResult
                } else {
                    usedLabel = "Smart Edge"
                    applyBorderColorBackdropRemoval(sourceBitmap, sensitivity)
                }
            }
            BgRemovalMode.COLOR_BACKDROP -> {
                usedLabel = "Latar Polos"
                applyBorderColorBackdropRemoval(sourceBitmap, sensitivity)
            }
        }

        val outFile = File(bgDir, "nobg_$id.png")
        FileOutputStream(outFile).use { fos ->
            cutout.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }

        val item = BgRemovedImageItem(
            id = id,
            sourceName = sourceName.substringBeforeLast('.').ifBlank { "Hasil Cutout" },
            originalPath = originalFile.absolutePath,
            resultPath = outFile.absolutePath,
            modeLabel = usedLabel,
            createdAtMillis = System.currentTimeMillis()
        )
        val updated = (listOf(item) + _history.value).take(24)
        _history.value = updated
        saveHistory(updated)
        return item
    }

    fun deleteHistoryItem(id: String) {
        val target = _history.value.firstOrNull { it.id == id } ?: return
        runCatching { File(target.originalPath).delete() }
        runCatching { File(target.resultPath).delete() }
        val updated = _history.value.filterNot { it.id == id }
        _history.value = updated
        saveHistory(updated)
    }

    suspend fun saveResultToGallery(item: BgRemovedImageItem): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(item.resultPath)
            require(file.exists()) { "File hasil tidak ditemukan" }
            val safeName = item.sourceName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(36)
            val displayName = "${safeName}_nobg_${System.currentTimeMillis() % 10000}.png"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Syrion")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Gagal membuat entri Galeri")
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Gagal menulis gambar PNG")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Syrion"
                ).apply { mkdirs() }
                val dest = File(dir, displayName)
                file.copyTo(dest, overwrite = true)
            }
            "Disimpan ke Pictures/Syrion/$displayName"
        }
    }

    fun buildShareIntent(item: BgRemovedImageItem): Intent? {
        val file = File(item.resultPath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private suspend fun runMlKitSubjectSegmentation(
        source: Bitmap,
        sensitivity: Float
    ): Bitmap? = suspendCancellableCoroutine { cont ->
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundConfidenceMask()
            .enableForegroundBitmap()
            .build()
        val segmenter = SubjectSegmentation.getClient(options)
        val inputImage = InputImage.fromBitmap(source, 0)

        segmenter.process(inputImage)
            .addOnSuccessListener { result ->
                try {
                    val mask = result.foregroundConfidenceMask
                    val output = if (mask != null) {
                        mask.rewind()
                        val width = source.width
                        val height = source.height
                        val pixels = IntArray(width * height)
                        source.getPixels(pixels, 0, width, 0, 0, width, height)

                        // Higher sensitivity -> retain softer foreground edges; lower -> tighter cutout
                        val lowCutoff = (0.55f - sensitivity * 0.35f).coerceIn(0.12f, 0.50f)
                        val highCutoff = (lowCutoff + 0.28f).coerceAtMost(0.92f)
                        val span = max(0.05f, highCutoff - lowCutoff)

                        var foregroundCount = 0
                        for (i in pixels.indices) {
                            val conf = if (mask.hasRemaining()) mask.get() else 0f
                            val normAlpha = when {
                                conf <= lowCutoff -> 0f
                                conf >= highCutoff -> 1f
                                else -> (conf - lowCutoff) / span
                            }
                            if (normAlpha > 0.25f) foregroundCount++
                            val px = pixels[i]
                            val origA = Color.alpha(px)
                            val newA = (origA * normAlpha).toInt().coerceIn(0, 255)
                            pixels[i] = (newA shl 24) or (px and 0x00FFFFFF)
                        }
                        if (foregroundCount < (pixels.size * 0.004f).toInt()) {
                            null
                        } else {
                            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                                setPixels(pixels, 0, width, 0, 0, width, height)
                            }
                        }
                    } else {
                        result.foregroundBitmap
                    }
                    segmenter.close()
                    if (cont.isActive) cont.resume(output)
                } catch (e: Exception) {
                    runCatching { segmenter.close() }
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
            .addOnFailureListener { err ->
                runCatching { segmenter.close() }
                if (cont.isActive) cont.resumeWithException(err)
            }
    }

    private fun resolveDisplayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        return cursor.getString(0).orEmpty()
                    }
                }
        }
        return uri.lastPathSegment.orEmpty()
    }

    private fun decodeOrientedBitmapFromUri(uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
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

        return normalizeBitmap(raw, exifDeg, maxDimension)
    }

    private fun decodeSampledFile(file: File, maxDimension: Int): Bitmap? {
        if (!file.exists()) return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
        return normalizeBitmap(raw, 0, maxDimension)
    }

    private fun normalizeBitmap(bitmap: Bitmap, exifDegrees: Int, maxDimension: Int): Bitmap {
        val rotMatrix = Matrix()
        val maxSide = max(bitmap.width, bitmap.height)
        val scale = if (maxSide > maxDimension) maxDimension.toFloat() / maxSide.toFloat() else 1f
        if (exifDegrees != 0) rotMatrix.postRotate(exifDegrees.toFloat())
        if (scale < 0.999f) rotMatrix.postScale(scale, scale)
        return if (exifDegrees != 0 || scale < 0.999f) {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, rotMatrix, true)
        } else {
            bitmap
        }
    }

    private fun loadHistory() {
        if (!historyFile.exists()) return
        runCatching {
            val arr = JSONArray(historyFile.readText())
            val list = mutableListOf<BgRemovedImageItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val resPath = obj.getString("resultPath")
                if (!File(resPath).exists()) continue
                list.add(
                    BgRemovedImageItem(
                        id = obj.getString("id"),
                        sourceName = obj.getString("sourceName"),
                        originalPath = obj.optString("originalPath", ""),
                        resultPath = resPath,
                        modeLabel = obj.optString("modeLabel", "Auto AI"),
                        createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis())
                    )
                )
            }
            _history.value = list
        }
    }

    private fun saveHistory(items: List<BgRemovedImageItem>) {
        runCatching {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("sourceName", item.sourceName)
                        put("originalPath", item.originalPath)
                        put("resultPath", item.resultPath)
                        put("modeLabel", item.modeLabel)
                        put("createdAtMillis", item.createdAtMillis)
                    }
                )
            }
            historyFile.writeText(arr.toString())
        }
    }

    companion object {
        fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
            var sample = 1
            while ((width / sample) > maxDim * 2 || (height / sample) > maxDim * 2) {
                sample *= 2
            }
            return sample.coerceAtLeast(1)
        }

        /**
         * Border-seeded background flood-fill with adaptive edge feathering.
         * Works reliably offline/on solid/paper/gradient backdrops and serves as a zero-failure
         * fallback when ML Kit dynamic Play Services module is unavailable.
         */
        fun applyBorderColorBackdropRemoval(source: Bitmap, sensitivity: Float): Bitmap {
            val w = source.width
            val h = source.height
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, 0, 0, w, h)

            // Sample perimeter pixels to estimate dominant background color
            var sumR = 0L
            var sumG = 0L
            var sumB = 0L
            var count = 0L
            for (x in 0 until w) {
                val top = pixels[x]
                val bot = pixels[(h - 1) * w + x]
                sumR += Color.red(top) + Color.red(bot)
                sumG += Color.green(top) + Color.green(bot)
                sumB += Color.blue(top) + Color.blue(bot)
                count += 2
            }
            for (y in 1 until (h - 1)) {
                val left = pixels[y * w]
                val right = pixels[y * w + (w - 1)]
                sumR += Color.red(left) + Color.red(right)
                sumG += Color.green(left) + Color.green(right)
                sumB += Color.blue(left) + Color.blue(right)
                count += 2
            }
            val bgR = (sumR / count.coerceAtLeast(1)).toInt()
            val bgG = (sumG / count.coerceAtLeast(1)).toInt()
            val bgB = (sumB / count.coerceAtLeast(1)).toInt()

            // Distance tolerance (scaled by sensitivity 0.1..0.95)
            val hardDist = 26f + sensitivity.coerceIn(0.05f, 0.98f) * 95f
            val softDist = hardDist + 24f

            val visited = BooleanArray(w * h)
            val isBackground = BooleanArray(w * h)
            val queue = ArrayDeque<Int>(min(w * h, 16384))

            fun colorDist(px: Int, refR: Int, refG: Int, refB: Int): Float {
                val dr = Color.red(px) - refR
                val dg = Color.green(px) - refG
                val db = Color.blue(px) - refB
                return sqrt((dr * dr + dg * dg + db * db).toFloat())
            }

            fun enqueueIfBg(idx: Int) {
                if (visited[idx]) return
                visited[idx] = true
                if (colorDist(pixels[idx], bgR, bgG, bgB) <= hardDist) {
                    isBackground[idx] = true
                    queue.add(idx)
                }
            }

            for (x in 0 until w) {
                enqueueIfBg(x)
                enqueueIfBg((h - 1) * w + x)
            }
            for (y in 0 until h) {
                enqueueIfBg(y * w)
                enqueueIfBg(y * w + (w - 1))
            }

            val dx = intArrayOf(1, -1, 0, 0)
            val dy = intArrayOf(0, 0, 1, -1)
            while (queue.isNotEmpty()) {
                val curr = queue.removeFirst()
                val cx = curr % w
                val cy = curr / w
                val currPx = pixels[curr]
                val cR = Color.red(currPx)
                val cG = Color.green(currPx)
                val cB = Color.blue(currPx)

                for (k in 0..3) {
                    val nx = cx + dx[k]
                    val ny = cy + dy[k]
                    if (nx in 0 until w && ny in 0 until h) {
                        val nIdx = ny * w + nx
                        if (!visited[nIdx]) {
                            visited[nIdx] = true
                            val npx = pixels[nIdx]
                            val dSeed = colorDist(npx, bgR, bgG, bgB)
                            val dLocal = colorDist(npx, cR, cG, cB)
                            if (dSeed <= hardDist || (dSeed <= softDist && dLocal <= 24f)) {
                                isBackground[nIdx] = true
                                queue.add(nIdx)
                            }
                        }
                    }
                }
            }

            // Feather boundary pixels next to background for cleaner anti-aliased cutout
            val outPixels = pixels.copyOf()
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val idx = y * w + x
                    if (isBackground[idx]) {
                        outPixels[idx] = pixels[idx] and 0x00FFFFFF
                    } else {
                        var bgNeighbors = 0
                        for (k in 0..3) {
                            val nx = x + dx[k]
                            val ny = y + dy[k]
                            if (nx in 0 until w && ny in 0 until h && isBackground[ny * w + nx]) {
                                bgNeighbors++
                            }
                        }
                        if (bgNeighbors > 0) {
                            val d = colorDist(pixels[idx], bgR, bgG, bgB)
                            val ratio = ((d - hardDist) / (softDist - hardDist + 1f)).coerceIn(0.25f, 1f)
                            val origA = Color.alpha(pixels[idx])
                            val newA = (origA * ratio * (1f - bgNeighbors * 0.14f)).toInt().coerceIn(0, 255)
                            outPixels[idx] = (newA shl 24) or (pixels[idx] and 0x00FFFFFF)
                        }
                    }
                }
            }

            return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(outPixels, 0, w, 0, 0, w, h)
            }
        }
    }
}

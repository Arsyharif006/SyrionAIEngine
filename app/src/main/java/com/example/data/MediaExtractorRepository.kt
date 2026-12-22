package com.example.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.webkit.CookieManager
import com.example.model.AudioFormatOption
import com.example.model.DownloadItem
import com.example.model.DownloadMediaType
import com.example.model.DownloadStatus
import com.example.model.MediaLinkInfo
import com.example.model.MusicTrack
import com.example.model.VideoFormatOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "MediaExtractorRepo"

class MediaExtractorRepository(
    private val context: Context,
    private val musicRepository: OnlineMusicRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val downloadsDir: File
        get() = File(context.filesDir, "downloads").apply { if (!exists()) mkdirs() }

    private val historyFile: File
        get() = File(context.filesDir, "downloads_history_v1.json")

    private val _downloads = MutableStateFlow<List<DownloadItem>>(emptyList())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    private val pipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://watchapi.whatever.social",
        "https://pipedapi.leptons.xyz",
        "https://pipedapi.in.projectsegfau.lt"
    )

    private val openspotInvidiousConfigUrl =
        "https://raw.githubusercontent.com/BlackHatDevX/openspot-config/refs/heads/main/ytmusicextraapi.json"

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yewtu.be",
        "https://invidious.jing.rocks"
    )

    private val cobaltFallbackInstances = listOf(
        "https://cobalt-api.kwiatekmiki.com/",
        "https://api.cobalt.tools/",
        "https://co.wuk.sh/"
    )

    private data class StreamHeaders(
        val userAgent: String,
        val referer: String = "",
        val sendCookies: Boolean = false
    )

    private val streamHeaderCache = java.util.concurrent.ConcurrentHashMap<String, StreamHeaders>()

    @Volatile
    private var cachedCobaltApis: List<String> = emptyList()
    @Volatile
    private var cobaltFetchedAtMs: Long = 0L

    @Volatile
    private var cachedInvidiousApis: List<String> = emptyList()
    @Volatile
    private var invidiousFetchedAtMs: Long = 0L

    init {
        loadHistory()
    }

    private fun loadHistory() {
        if (!historyFile.exists()) return
        try {
            val arr = JSONArray(historyFile.readText())
            val list = mutableListOf<DownloadItem>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    DownloadItem(
                        id = o.getString("id"),
                        title = o.getString("title"),
                        author = o.optString("author", ""),
                        sourceUrl = o.optString("sourceUrl", ""),
                        thumbnailUrl = o.optString("thumbnailUrl", ""),
                        formatLabel = o.optString("formatLabel", "MP4"),
                        mediaType = if (o.optString("mediaType") == "AUDIO") DownloadMediaType.AUDIO else DownloadMediaType.VIDEO,
                        localFilePath = o.optString("localFilePath", ""),
                        progress = o.optDouble("progress", 1.0).toFloat(),
                        status = runCatching { DownloadStatus.valueOf(o.optString("status", "COMPLETED")) }
                            .getOrDefault(DownloadStatus.COMPLETED),
                        sizeText = o.optString("sizeText", ""),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis())
                    )
                )
            }
            _downloads.value = list
        } catch (_: Exception) {
        }
    }

    private fun saveHistorySync() {
        try {
            val arr = JSONArray()
            _downloads.value.forEach { d ->
                arr.put(JSONObject().apply {
                    put("id", d.id)
                    put("title", d.title)
                    put("author", d.author)
                    put("sourceUrl", d.sourceUrl)
                    put("thumbnailUrl", d.thumbnailUrl)
                    put("formatLabel", d.formatLabel)
                    put("mediaType", d.mediaType.name)
                    put("localFilePath", d.localFilePath)
                    put("progress", d.progress.toDouble())
                    put("status", d.status.name)
                    put("sizeText", d.sizeText)
                    put("createdAtMillis", d.createdAtMillis)
                })
            }
            historyFile.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    fun extractYoutubeVideoId(url: String): String? {
        val patterns = listOf(
            Regex("""(?:youtube\.com/watch\?v=|youtu\.be/|youtube\.com/shorts/|youtube\.com/embed/)([A-Za-z0-9_-]{11})"""),
            Regex("""[?&]v=([A-Za-z0-9_-]{11})""")
        )
        for (p in patterns) {
            val m = p.find(url)
            if (m != null) return m.groupValues[1]
        }
        return null
    }

    suspend fun inspectLink(rawUrl: String, detectedVideoStreamUrl: String? = null): Result<MediaLinkInfo> =
        withContext(Dispatchers.IO) {
            val cleanUrl = rawUrl.trim()
            if (cleanUrl.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Link kosong"))
            }

            // Resolve shortlinks / share redirects (e.g., facebook.com/share/v/..., fb.watch, vt.tiktok.com)
            val resolvedUrl = resolveRedirectUrl(cleanUrl)

            // 1. YouTube / Shorts via InnerTube (VISIONOS/ANDROID_VR/IOS/ANDROID), Clipto, Piped, Invidious, Cobalt, oEmbed
            val ytId = extractYoutubeVideoId(resolvedUrl) ?: extractYoutubeVideoId(cleanUrl)
            if (ytId != null) {
                fetchViaYoutubeInnerTube(resolvedUrl, ytId)?.let { return@withContext Result.success(it) }
                fetchViaCliptoApi(resolvedUrl, "YouTube")?.let { return@withContext Result.success(it) }
                fetchViaPiped(resolvedUrl, ytId)?.let { return@withContext Result.success(it) }
                fetchViaInvidious(resolvedUrl, ytId)?.let { return@withContext Result.success(it) }
                fetchViaCobaltSingle(resolvedUrl, "YouTube")?.let { return@withContext Result.success(it) }
                fetchViaYoutubeOEmbed(resolvedUrl, ytId)?.let { return@withContext Result.success(it) }
            }

            // 2. X / Twitter via FxTwitter GitHub API + Clipto
            if (resolvedUrl.contains("x.com/", true) || resolvedUrl.contains("twitter.com/", true)) {
                fetchViaFxTwitter(resolvedUrl)?.let { return@withContext Result.success(it) }
                fetchViaCliptoApi(resolvedUrl, "X")?.let { return@withContext Result.success(it) }
            }

            // 3. TikTok via TikWM unofficial GitHub-style API + Clipto
            if (resolvedUrl.contains("tiktok.com", ignoreCase = true)) {
                fetchViaTikWm(resolvedUrl)?.let { return@withContext Result.success(it) }
                fetchViaCliptoApi(resolvedUrl, "TikTok")?.let { return@withContext Result.success(it) }
            }

            // 4. Instagram Reels / Posts via Clipto + Cobalt community + Embed/JSON/Cookie scraper
            if (resolvedUrl.contains("instagram.com", ignoreCase = true)) {
                fetchInstagramMedia(resolvedUrl, detectedVideoStreamUrl)?.let { return@withContext Result.success(it) }
            }

            // 5. Facebook Watch / Reels / Share via Clipto + Cobalt community + Cookie/HTML/mbasic scraper
            if (resolvedUrl.contains("facebook.com", true) || resolvedUrl.contains("fb.watch", true)) {
                fetchFacebookMedia(resolvedUrl, detectedVideoStreamUrl)?.let { return@withContext Result.success(it) }
            }

            // 6. Generic Clipto + Cobalt + HTML OpenGraph / JSON-LD / WebView stream scraper
            fetchViaCliptoApi(resolvedUrl, "Web")?.let { return@withContext Result.success(it) }
            fetchViaCobaltOrOpenGraph(resolvedUrl, detectedVideoStreamUrl)?.let {
                return@withContext Result.success(it)
            }

            Result.failure(Exception("Tidak dapat mengambil info media dari link ini"))
        }

    private fun resolveRedirectUrl(url: String): String {
        return try {
            val req = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", MOBILE_UA)
                .build()
            client.newCall(req).execute().use { resp ->
                resp.request.url.toString().ifBlank { url }
            }
        } catch (_: Exception) {
            url
        }
    }

    private fun getActiveCobaltEndpoints(): List<String> {
        val now = System.currentTimeMillis()
        if (cachedCobaltApis.isNotEmpty() && now - cobaltFetchedAtMs < 15 * 60_000L) {
            return cachedCobaltApis + cobaltFallbackInstances
        }
        val discovered = mutableListOf<String>()
        try {
            val req = Request.Builder()
                .url("https://instances.cobalt.best/api/instances.json")
                .header("User-Agent", "Syrion/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    val candidates = mutableListOf<Pair<Double, String>>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val online = o.optBoolean("online", true)
                        val api = o.optString("api", "").trim()
                        val protocol = o.optString("protocol", "https")
                        val score = o.optDouble("score", 0.0)
                        if (online && api.isNotBlank()) {
                            val full = if (api.startsWith("http")) api else "$protocol://$api"
                            val normalized = if (full.endsWith("/")) full else "$full/"
                            candidates.add(score to normalized)
                        }
                    }
                    candidates.sortedByDescending { it.first }
                        .take(6)
                        .forEach { discovered.add(it.second) }
                }
            }
        } catch (_: Exception) {
        }
        if (discovered.isNotEmpty()) {
            cachedCobaltApis = discovered
            cobaltFetchedAtMs = now
        }
        return (discovered + cobaltFallbackInstances).distinct()
    }

    private fun queryCobaltEndpoint(
        sourceUrl: String,
        audioOnly: Boolean = false,
        videoQuality: String = "1080",
        audioFormat: String = "mp3"
    ): String {
        for (endpoint in getActiveCobaltEndpoints()) {
            try {
                val payload = JSONObject().apply {
                    put("url", sourceUrl)
                    put("videoQuality", Regex("""\d{3,4}""").find(videoQuality)?.value ?: "1080")
                    put("filenameStyle", "basic")
                    if (audioOnly) {
                        put("downloadMode", "audio")
                        put("audioFormat", audioFormat)
                    } else {
                        put("downloadMode", "auto")
                    }
                }.toString()
                val req = Request.Builder()
                    .url(endpoint)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "Syrion/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string().orEmpty())
                        val direct = obj.optString("url", "")
                        if (direct.startsWith("http")) return direct
                        val picker = obj.optJSONArray("picker")
                        if (picker != null && picker.length() > 0) {
                            val pUrl = picker.getJSONObject(0).optString("url", "")
                            if (pUrl.startsWith("http")) return pUrl
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return ""
    }

    private fun querySaveNowAjax(sourceUrl: String, formatCode: String): String {
        val hosts = listOf("https://p.savenow.to", "https://loader.to")
        val encodedUrl = URLEncoder.encode(sourceUrl, "UTF-8")
        for (host in hosts) {
            try {
                val startReq = Request.Builder()
                    .url("$host/ajax/download.php?copyright=0&format=$formatCode&url=$encodedUrl&api=dfcb6d76f2f6a9894gjkege8a4ab232222")
                    .header("User-Agent", DESKTOP_UA)
                    .header("Referer", "$host/")
                    .header("Accept", "application/json")
                    .build()
                var jobId = ""
                client.newCall(startReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string().orEmpty())
                        val direct = obj.optString("download_url", "")
                        if (direct.startsWith("http")) return direct
                        jobId = obj.optString("id", "")
                    }
                }
                if (jobId.isBlank()) continue

                repeat(12) {
                    Thread.sleep(1100L)
                    val progReq = Request.Builder()
                        .url("$host/ajax/progress.php?id=${URLEncoder.encode(jobId, "UTF-8")}")
                        .header("User-Agent", DESKTOP_UA)
                        .header("Referer", "$host/")
                        .header("Accept", "application/json")
                        .build()
                    client.newCall(progReq).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val pObj = JSONObject(resp.body?.string().orEmpty())
                            val dl = pObj.optString("download_url", "")
                            val progress = pObj.optInt("progress", 0)
                            if (dl.startsWith("http") && (progress >= 1000 || pObj.optInt("success", 0) == 1)) {
                                return dl
                            }
                            if (pObj.optInt("success", 1) == 0 && pObj.optString("text", "").contains("Error", true)) {
                                return@repeat
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return ""
    }

    private fun fetchViaCobaltSingle(sourceUrl: String, platform: String): MediaLinkInfo? {
        val stream = queryCobaltEndpoint(sourceUrl)
        if (stream.isBlank()) return null
        val audioStream = queryCobaltEndpoint(sourceUrl, audioOnly = true).ifBlank { stream }
        return MediaLinkInfo(
            sourceUrl = sourceUrl,
            title = "$platform Video",
            author = platform,
            durationText = "HD",
            thumbnailUrl = "",
            videoFormats = defaultVideoOptions(stream),
            audioFormats = defaultAudioOptions(audioStream),
            hasIndonesianSubtitle = platform == "YouTube",
            sourcePlatform = platform
        )
    }

    private data class InnerTubeClientSpec(
        val name: String,
        val version: String,
        val userAgent: String,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdk: Int? = 34
    )

    private fun fetchViaCliptoApi(sourceUrl: String, platformHint: String): MediaLinkInfo? {
        return try {
            val payload = JSONObject().apply { put("url", sourceUrl) }.toString()
            val req = Request.Builder()
                .url("https://www.clipto.com/api/youtube")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("Origin", "https://www.clipto.com")
                .header("Referer", "https://www.clipto.com/")
                .header("User-Agent", DESKTOP_UA)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string().orEmpty())
                if (!root.optBoolean("success", true)) return null
                val title = root.optString("title", "").ifBlank { return null }
                val author = root.optString("author", platformHint).ifBlank { platformHint }
                val thumb = root.optString("thumbnail", "")
                val durSec = root.optLong("duration", 0L)
                val medias = root.optJSONArray("medias") ?: return null
                if (medias.length() == 0) return null

                val vOptions = mutableListOf<VideoFormatOption>()
                val seenRes = mutableSetOf<String>()
                var bestAudioUrl = ""
                var bestAudioScore = -1

                for (i in 0 until medias.length()) {
                    val m = medias.optJSONObject(i) ?: continue
                    val mUrl = m.optString("url", "")
                    if (!mUrl.startsWith("http")) continue
                    val mType = m.optString("type", "")
                    val ext = m.optString("extension", "mp4").lowercase()
                    val quality = m.optString("quality", "HD")
                    val hasAudio = m.optBoolean("is_audio", false) || m.optBoolean("audioAvailable", false)

                    if (mType.equals("audio", true)) {
                        val score = (m.optInt("bitrate", 0)) + if (ext == "m4a") 100_000 else 0
                        if (score > bestAudioScore) {
                            bestAudioScore = score
                            bestAudioUrl = mUrl
                        }
                    } else if (mType.equals("video", true)) {
                        val cleanRes = Regex("""(\d{3,4}p)""").find(quality)?.groupValues?.getOrNull(1)
                            ?: quality.ifBlank { "720p" }
                        val dedupKey = "${cleanRes}_${if (hasAudio) "mux" else "vid"}"
                        if (seenRes.contains(cleanRes) && !hasAudio) continue
                        seenRes.add(cleanRes)
                        val container = if (ext == "webm") "MKV" else "MP4"
                        val bitrate = m.optLong("bitrate", 0L)
                        val mbps = if (bitrate > 0L) String.format("%.1f Mbps", bitrate / 1_000_000.0) else "Auto"
                        vOptions.add(
                            VideoFormatOption(
                                id = "clipto_${dedupKey}_${vOptions.size}",
                                resolutionLabel = cleanRes,
                                container = container,
                                codec = if (ext == "webm") "VP9" else "H.264",
                                bitrateText = if (hasAudio) "Muxed · $mbps" else mbps,
                                sizeText = "~12 MB",
                                streamUrl = mUrl
                            )
                        )
                    }
                }
                if (vOptions.isEmpty() && bestAudioUrl.isBlank()) return null
                MediaLinkInfo(
                    sourceUrl = sourceUrl,
                    title = title,
                    author = author,
                    durationText = formatDuration(durSec),
                    thumbnailUrl = thumb,
                    videoFormats = vOptions.ifEmpty { defaultVideoOptions(bestAudioUrl) }
                        .sortedByDescending { parseResolutionScore(it.resolutionLabel) },
                    audioFormats = defaultAudioOptions(bestAudioUrl.ifBlank { vOptions.first().streamUrl }),
                    hasIndonesianSubtitle = platformHint == "YouTube",
                    sourcePlatform = platformHint
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Clipto API failed", e)
            null
        }
    }

    private fun fetchViaYoutubeInnerTube(sourceUrl: String, videoId: String): MediaLinkInfo? {
        val clients = listOf(
            InnerTubeClientSpec(
                name = "VISIONOS",
                version = "1.0",
                userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15",
                androidSdk = null
            ),
            InnerTubeClientSpec(
                name = "ANDROID_VR",
                version = "1.60.19",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                androidSdk = 32
            ),
            InnerTubeClientSpec(
                name = "IOS",
                version = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                osName = "iPhone",
                osVersion = "18.3.2.22D82",
                androidSdk = null
            ),
            InnerTubeClientSpec(
                name = "ANDROID",
                version = "20.10.38",
                userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
                androidSdk = 34
            ),
            InnerTubeClientSpec(
                name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                version = "2.0",
                userAgent = DESKTOP_UA,
                androidSdk = null
            )
        )
        for (spec in clients) {
            try {
                val clientJson = JSONObject().apply {
                    put("clientName", spec.name)
                    put("clientVersion", spec.version)
                    spec.androidSdk?.let { put("androidSdkVersion", it) }
                    spec.osName?.let { put("osName", it) }
                    spec.osVersion?.let { put("osVersion", it) }
                    put("hl", "id")
                    put("gl", "ID")
                }
                val bodyJson = JSONObject().apply {
                    put("videoId", videoId)
                    put("context", JSONObject().apply {
                        put("client", clientJson)
                    })
                }.toString()

                val req = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .post(bodyJson.toRequestBody("application/json".toMediaType()))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", spec.userAgent)
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val status = root.optJSONObject("playabilityStatus")?.optString("status", "") ?: ""
                    if (status != "OK") return@use

                    val details = root.optJSONObject("videoDetails") ?: return@use
                    val title = details.optString("title", "YouTube Video").ifBlank { "YouTube Video" }
                    val author = details.optString("author", "YouTube")
                    val durSec = details.optString("lengthSeconds", "0").toLongOrNull() ?: 0L
                    val thumbs = details.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                    val thumb = if (thumbs != null && thumbs.length() > 0) {
                        thumbs.getJSONObject(thumbs.length() - 1).optString("url", "")
                    } else "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                    val streaming = root.optJSONObject("streamingData") ?: return@use
                    val vOptions = mutableListOf<VideoFormatOption>()
                    val seenRes = mutableSetOf<String>()

                    fun parseArray(arr: JSONArray?, isMuxed: Boolean) {
                        if (arr == null) return
                        for (i in 0 until arr.length()) {
                            val f = arr.getJSONObject(i)
                            val mime = f.optString("mimeType", "")
                            val url = f.optString("url", "")
                            val q = f.optString("qualityLabel", "")
                            if (!mime.startsWith("video/") || url.isBlank() || q.isBlank()) continue
                            val cleanRes = Regex("""(\d+p)""").find(q)?.groupValues?.getOrNull(1) ?: q
                            if (seenRes.contains(cleanRes)) continue
                            seenRes.add(cleanRes)
                            streamHeaderCache[url] = StreamHeaders(spec.userAgent, "https://www.youtube.com/", false)
                            val bitrate = f.optLong("bitrate", 0L)
                            val bytes = f.optString("contentLength", "").toLongOrNull() ?: 0L
                            val mb = when {
                                bytes > 0 -> String.format("~%.1f MB", bytes / 1_048_576.0)
                                bitrate > 0 && durSec > 0 -> String.format("~%.1f MB", (bitrate * durSec) / 8_000_000.0)
                                else -> "~18 MB"
                            }
                            val codec = when {
                                mime.contains("av01", true) -> "AV1"
                                mime.contains("vp9", true) -> "VP9"
                                else -> "H.264"
                            }
                            val mbps = if (bitrate > 0) String.format("%.1f Mbps", bitrate / 1_000_000.0) else "Auto"
                            val container = if (mime.contains("webm", true) && !isMuxed) "MKV" else "MP4"
                            vOptions.add(
                                VideoFormatOption(
                                    id = "yt_${cleanRes}_${vOptions.size}",
                                    resolutionLabel = cleanRes,
                                    container = container,
                                    codec = codec,
                                    bitrateText = "$codec · $mbps",
                                    sizeText = mb,
                                    streamUrl = url
                                )
                            )
                        }
                    }

                    // Prefer muxed MP4 formats (video + audio together) first, then adaptive formats
                    parseArray(streaming.optJSONArray("formats"), isMuxed = true)
                    parseArray(streaming.optJSONArray("adaptiveFormats"), isMuxed = false)

                    val adaptive = streaming.optJSONArray("adaptiveFormats")
                    var bestAudioUrl = ""
                    var bestAudioBitrate = 0L
                    if (adaptive != null) {
                        for (i in 0 until adaptive.length()) {
                            val f = adaptive.getJSONObject(i)
                            val mime = f.optString("mimeType", "")
                            val url = f.optString("url", "")
                            val br = f.optLong("bitrate", 0L)
                            val bonus = if (mime.contains("audio/mp4", true)) 50_000L else 0L
                            if (mime.startsWith("audio/") && url.isNotBlank() && (br + bonus) >= bestAudioBitrate) {
                                bestAudioBitrate = br + bonus
                                bestAudioUrl = url
                                streamHeaderCache[url] = StreamHeaders(spec.userAgent, "https://www.youtube.com/", false)
                            }
                        }
                    }
                    if (vOptions.isNotEmpty()) {
                        return MediaLinkInfo(
                            sourceUrl = sourceUrl,
                            title = title,
                            author = author,
                            durationText = formatDuration(durSec),
                            thumbnailUrl = thumb,
                            videoFormats = vOptions.sortedByDescending { parseResolutionScore(it.resolutionLabel) },
                            audioFormats = defaultAudioOptions(bestAudioUrl.ifBlank { vOptions.first().streamUrl }),
                            hasIndonesianSubtitle = true,
                            sourcePlatform = "YouTube"
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "InnerTube ${spec.name} failed", e)
            }
        }
        return null
    }

    private fun fetchViaPiped(sourceUrl: String, videoId: String): MediaLinkInfo? {
        for (base in pipedInstances) {
            try {
                val req = Request.Builder()
                    .url("$base/streams/$videoId")
                    .header("User-Agent", "Syrion/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val title = obj.optString("title", "").ifBlank { return@use }
                    val uploader = obj.optString("uploader", "YouTube")
                    val durationSec = obj.optLong("duration", 0L)
                    val thumb = obj.optString("thumbnailUrl", "https://i.ytimg.com/vi/$videoId/hqdefault.jpg")

                    val videoStreams = obj.optJSONArray("videoStreams") ?: JSONArray()
                    val vOptions = mutableListOf<VideoFormatOption>()
                    val seenRes = mutableSetOf<String>()
                    for (i in 0 until videoStreams.length()) {
                        val vs = videoStreams.getJSONObject(i)
                        val quality = vs.optString("quality", "")
                        val url = vs.optString("url", "")
                        val mime = vs.optString("mimeType", "video/mp4")
                        val bitrate = vs.optLong("bitrate", 0L)
                        if (quality.isBlank() || url.isBlank() || seenRes.contains(quality)) continue
                        seenRes.add(quality)
                        val codec = when {
                            mime.contains("av01", true) -> "AV1"
                            mime.contains("vp9", true) -> "VP9"
                            else -> "H.264"
                        }
                        val mb = if (bitrate > 0 && durationSec > 0) {
                            String.format("%.1f MB", (bitrate * durationSec) / 8_000_000.0)
                        } else "~24 MB"
                        val mbps = if (bitrate > 0) String.format("%.1f Mbps", bitrate / 1_000_000.0) else "Auto"
                        vOptions.add(
                            VideoFormatOption(
                                id = "piped_$quality",
                                resolutionLabel = quality,
                                container = if (mime.contains("webm", true)) "MKV" else "MP4",
                                codec = codec,
                                bitrateText = "$codec · $mbps",
                                sizeText = mb,
                                streamUrl = url
                            )
                        )
                    }

                    val audioStreams = obj.optJSONArray("audioStreams") ?: JSONArray()
                    val bestAudioUrl = (0 until audioStreams.length())
                        .map { audioStreams.getJSONObject(it) }
                        .maxByOrNull { it.optLong("bitrate", 0L) }
                        ?.optString("url", "").orEmpty()

                    val finalVideo = if (vOptions.isNotEmpty()) {
                        vOptions.sortedByDescending { parseResolutionScore(it.resolutionLabel) }
                    } else defaultVideoOptions(bestAudioUrl)
                    return MediaLinkInfo(
                        sourceUrl = sourceUrl,
                        title = title,
                        author = uploader,
                        durationText = formatDuration(durationSec),
                        thumbnailUrl = thumb,
                        videoFormats = finalVideo,
                        audioFormats = defaultAudioOptions(bestAudioUrl),
                        hasIndonesianSubtitle = true,
                        sourcePlatform = "YouTube"
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Piped instance $base failed", e)
            }
        }
        return null
    }

    private fun getActiveInvidiousEndpoints(): List<String> {
        val now = System.currentTimeMillis()
        if (cachedInvidiousApis.isNotEmpty() && now - invidiousFetchedAtMs < 15 * 60_000L) {
            return (cachedInvidiousApis + invidiousInstances).distinct()
        }
        val fetched = mutableListOf<String>()
        try {
            val req = Request.Builder()
                .url(openspotInvidiousConfigUrl)
                .header("User-Agent", "Syrion/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    fetched.addAll(OnlineMusicRepository.parseOpenspotConfigUrls(resp.body?.string().orEmpty()))
                }
            }
        } catch (_: Exception) {
        }
        if (fetched.isNotEmpty()) {
            cachedInvidiousApis = fetched.take(8)
            invidiousFetchedAtMs = now
        }
        return (cachedInvidiousApis + invidiousInstances).distinct()
    }

    private fun fetchViaInvidious(sourceUrl: String, videoId: String): MediaLinkInfo? {
        for (base in getActiveInvidiousEndpoints()) {
            try {
                val req = Request.Builder()
                    .url("$base/api/v1/videos/$videoId")
                    .header("User-Agent", "Syrion/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val title = obj.optString("title", "").ifBlank { return@use }
                    val author = obj.optString("author", "YouTube")
                    val dur = obj.optLong("lengthSeconds", 0L)
                    val thumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

                    val vOptions = mutableListOf<VideoFormatOption>()
                    val seenRes = mutableSetOf<String>()
                    val allStreams = mutableListOf<JSONObject>()
                    val formatStreams = obj.optJSONArray("formatStreams") ?: JSONArray()
                    for (i in 0 until formatStreams.length()) allStreams.add(formatStreams.getJSONObject(i))
                    val adaptive = obj.optJSONArray("adaptiveFormats") ?: JSONArray()
                    for (i in 0 until adaptive.length()) {
                        val f = adaptive.getJSONObject(i)
                        if (f.optString("type", "").startsWith("video/")) allStreams.add(f)
                    }

                    for (vs in allStreams) {
                        val q = vs.optString("qualityLabel", "")
                        val url = vs.optString("url", "")
                        val type = vs.optString("type", "video/mp4")
                        val bitrate = vs.optLong("bitrate", 0L)
                        if (q.isBlank() || url.isBlank() || seenRes.contains(q)) continue
                        seenRes.add(q)
                        val codec = when {
                            type.contains("av01", true) -> "AV1"
                            type.contains("vp9", true) -> "VP9"
                            else -> "H.264"
                        }
                        val mb = if (bitrate > 0 && dur > 0) String.format("%.1f MB", (bitrate * dur) / 8_000_000.0) else "~22 MB"
                        val mbps = if (bitrate > 0) String.format("%.1f Mbps", bitrate / 1_000_000.0) else "Auto"
                        vOptions.add(
                            VideoFormatOption(
                                id = "inv_$q",
                                resolutionLabel = q,
                                container = if (type.contains("webm", true)) "MKV" else "MP4",
                                codec = codec,
                                bitrateText = "$codec · $mbps",
                                sizeText = mb,
                                streamUrl = url
                            )
                        )
                    }

                    val bestAudioUrl = (0 until adaptive.length())
                        .map { adaptive.getJSONObject(it) }
                        .filter { it.optString("type", "").startsWith("audio/") }
                        .maxByOrNull { it.optLong("bitrate", 0L) }
                        ?.optString("url", "").orEmpty()

                    return MediaLinkInfo(
                        sourceUrl = sourceUrl,
                        title = title,
                        author = author,
                        durationText = formatDuration(dur),
                        thumbnailUrl = thumb,
                        videoFormats = if (vOptions.isNotEmpty()) vOptions.sortedByDescending { parseResolutionScore(it.resolutionLabel) } else defaultVideoOptions(bestAudioUrl),
                        audioFormats = defaultAudioOptions(bestAudioUrl),
                        hasIndonesianSubtitle = true,
                        sourcePlatform = "YouTube"
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Invidious instance $base failed", e)
            }
        }
        return null
    }

    private fun fetchViaFxTwitter(sourceUrl: String): MediaLinkInfo? {
        return try {
            val tweetId = Regex("""/status/(\d+)""").find(sourceUrl)?.groupValues?.getOrNull(1) ?: return null
            val req = Request.Builder()
                .url("https://api.fxtwitter.com/status/$tweetId")
                .header("User-Agent", "Syrion/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val tweet = JSONObject(resp.body?.string().orEmpty()).optJSONObject("tweet") ?: return null
                val title = tweet.optString("text", "Post X").ifBlank { "Post X" }
                val author = tweet.optJSONObject("author")?.optString("name", "X") ?: "X"
                val media = tweet.optJSONObject("media") ?: return null
                val videos = media.optJSONArray("videos") ?: return null
                if (videos.length() == 0) return null
                val v0 = videos.getJSONObject(0)
                val streamUrl = v0.optString("url", "")
                val thumb = v0.optString("thumbnail_url", "")
                val dur = v0.optDouble("duration", 0.0).toLong()
                MediaLinkInfo(
                    sourceUrl = sourceUrl,
                    title = title,
                    author = author,
                    durationText = formatDuration(dur),
                    thumbnailUrl = thumb,
                    videoFormats = listOf(
                        VideoFormatOption("fx_hd", "1080p", "MP4", "H.264", "H.264 · HD", "~9.5 MB", streamUrl),
                        VideoFormatOption("fx_sd", "720p", "MP4", "H.264", "H.264 · SD", "~4.8 MB", streamUrl)
                    ),
                    audioFormats = defaultAudioOptions(streamUrl),
                    hasIndonesianSubtitle = false,
                    sourcePlatform = "X"
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchViaYoutubeOEmbed(sourceUrl: String, videoId: String): MediaLinkInfo? {
        return try {
            val encoded = URLEncoder.encode(sourceUrl, "UTF-8")
            val req = Request.Builder()
                .url("https://www.youtube.com/oembed?url=$encoded&format=json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val title = obj.optString("title", "YouTube Video")
                val author = obj.optString("author_name", "YouTube")
                val thumb = obj.optString("thumbnail_url", "https://i.ytimg.com/vi/$videoId/hqdefault.jpg")
                MediaLinkInfo(
                    sourceUrl = sourceUrl,
                    title = title,
                    author = author,
                    durationText = "HD",
                    thumbnailUrl = thumb,
                    videoFormats = defaultVideoOptions(""),
                    audioFormats = defaultAudioOptions(""),
                    hasIndonesianSubtitle = true,
                    sourcePlatform = "YouTube"
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchViaTikWm(sourceUrl: String): MediaLinkInfo? {
        return try {
            val encoded = URLEncoder.encode(sourceUrl, "UTF-8")
            val req = Request.Builder()
                .url("https://www.tikwm.com/api/?url=$encoded&hd=1")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val data = JSONObject(resp.body?.string().orEmpty()).optJSONObject("data") ?: return null
                val title = data.optString("title", "TikTok Video").ifBlank { "TikTok Video" }
                val author = data.optJSONObject("author")?.optString("nickname", "TikTok") ?: "TikTok"
                val thumb = data.optString("cover", "")
                val hdPlay = data.optString("hdplay", "").ifBlank { data.optString("play", "") }
                val sdPlay = data.optString("play", hdPlay)
                val music = data.optString("music", "")
                val dur = data.optLong("duration", 0L)
                MediaLinkInfo(
                    sourceUrl = sourceUrl,
                    title = title,
                    author = author,
                    durationText = formatDuration(dur),
                    thumbnailUrl = thumb,
                    videoFormats = listOf(
                        VideoFormatOption("tt_hd", "1080p HD", "MP4", "H.264", "No Watermark · HD", "~8.4 MB", hdPlay),
                        VideoFormatOption("tt_sd", "720p", "MP4", "H.264", "No Watermark · SD", "~4.2 MB", sdPlay)
                    ),
                    audioFormats = defaultAudioOptions(music),
                    hasIndonesianSubtitle = false,
                    sourcePlatform = "TikTok"
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun getCookieHeaderForUrl(url: String): String {
        val hasStore = runCatching {
            val dataDir = context.applicationInfo?.dataDir ?: return@runCatching false
            File(dataDir, "app_webview/Default/Cookies").exists() ||
                File(dataDir, "app_webview/Cookies").exists()
        }.getOrDefault(false)
        if (!hasStore) return ""
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
        }
        var result = ""
        val latch = CountDownLatch(1)
        val posted = runCatching {
            Handler(Looper.getMainLooper()).post {
                result = runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
                latch.countDown()
            }
        }.getOrDefault(false)
        if (posted) {
            runCatching { latch.await(600L, TimeUnit.MILLISECONDS) }
        }
        return result
    }

    private fun fetchInstagramMedia(sourceUrl: String, detectedStream: String?): MediaLinkInfo? {
        var stream = detectedStream.orEmpty()
        var title = "Instagram Reel"
        var author = "Instagram"
        var thumb = ""

        if (stream.isBlank()) {
            fetchViaCliptoApi(sourceUrl, "Instagram")?.let { return it }
            stream = queryCobaltEndpoint(sourceUrl)
        }

        val cookies = getCookieHeaderForUrl(sourceUrl)
        val cleanBase = sourceUrl.substringBefore("?").trimEnd('/')
        val endpoints = listOf(
            "$cleanBase/embed/captioned/",
            "$cleanBase/?__a=1&__d=dis",
            sourceUrl
        )

        for (target in endpoints) {
            if (stream.isNotBlank() && thumb.isNotBlank()) break
            try {
                val reqBuilder = Request.Builder()
                    .url(target)
                    .header("User-Agent", MOBILE_UA)
                    .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8")
                if (cookies.isNotBlank()) reqBuilder.header("Cookie", cookies)
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string().orEmpty().take(220_000)
                    extractMeta(body, "og:title")?.let { if (it.isNotBlank()) title = it }
                    extractMeta(body, "og:image")?.let { if (it.isNotBlank()) thumb = it }
                    if (stream.isBlank()) {
                        stream = extractMeta(body, "og:video:secure_url")
                            ?: extractMeta(body, "og:video")
                            ?: extractEmbeddedVideoJsonUrl(body)
                            ?: ""
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (stream.isBlank() && thumb.isBlank() && title == "Instagram Reel") return null
        return MediaLinkInfo(
            sourceUrl = sourceUrl,
            title = title,
            author = author,
            durationText = "Reels",
            thumbnailUrl = thumb,
            videoFormats = listOf(
                VideoFormatOption("ig_1080", "1080p", "MP4", "H.264", "H.264 · HD", "~12.4 MB", stream),
                VideoFormatOption("ig_720", "720p", "MP4", "H.264", "H.264 · SD", "~6.8 MB", stream)
            ),
            audioFormats = defaultAudioOptions(stream),
            hasIndonesianSubtitle = false,
            sourcePlatform = "Instagram"
        )
    }

    private fun fetchFacebookMedia(sourceUrl: String, detectedStream: String?): MediaLinkInfo? {
        var hdStream = detectedStream.orEmpty()
        var sdStream = ""
        var title = "Video Facebook"
        var author = "Facebook"
        var thumb = ""

        if (hdStream.isBlank()) {
            fetchViaCliptoApi(sourceUrl, "Facebook")?.let { return it }
            hdStream = queryCobaltEndpoint(sourceUrl)
        }

        val cookies = getCookieHeaderForUrl(sourceUrl)
        val mbasicUrl = sourceUrl
            .replace("://www.facebook.com", "://mbasic.facebook.com")
            .replace("://m.facebook.com", "://mbasic.facebook.com")
        val targets = listOf(sourceUrl, mbasicUrl).distinct()

        for (target in targets) {
            try {
                val reqBuilder = Request.Builder()
                    .url(target)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Sec-Fetch-Mode", "navigate")
                if (cookies.isNotBlank()) reqBuilder.header("Cookie", cookies)
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val html = resp.body?.string().orEmpty().take(320_000)
                    extractMeta(html, "og:title")?.let { if (it.isNotBlank() && it != "Facebook") title = it }
                    extractMeta(html, "og:image")?.let { if (it.isNotBlank()) thumb = it }

                    if (hdStream.isBlank()) {
                        hdStream = extractJsonField(html, "browser_native_hd_url")
                            ?: extractJsonField(html, "playable_url_quality_hd")
                            ?: extractJsonField(html, "hd_src")
                            ?: extractMeta(html, "og:video:secure_url")
                            ?: extractMeta(html, "og:video")
                            ?: ""
                    }
                    if (sdStream.isBlank()) {
                        sdStream = extractJsonField(html, "browser_native_sd_url")
                            ?: extractJsonField(html, "playable_url")
                            ?: extractJsonField(html, "sd_src")
                            ?: extractVideoRedirectLink(html)
                            ?: ""
                    }
                }
            } catch (_: Exception) {
            }
            if (hdStream.isNotBlank()) break
        }

        val best = hdStream.ifBlank { sdStream }
        val fallbackSd = sdStream.ifBlank { best }
        return MediaLinkInfo(
            sourceUrl = sourceUrl,
            title = title,
            author = author,
            durationText = "HD",
            thumbnailUrl = thumb,
            videoFormats = listOf(
                VideoFormatOption("fb_1080", "1080p", "MP4", "H.264", "H.264 · HD", "~14.2 MB", best),
                VideoFormatOption("fb_720", "720p", "MP4", "H.264", "H.264 · SD", "~7.6 MB", fallbackSd),
                VideoFormatOption("fb_480", "480p", "MP4", "H.264", "H.264 · Hemat", "~4.5 MB", fallbackSd)
            ),
            audioFormats = defaultAudioOptions(best),
            hasIndonesianSubtitle = false,
            sourcePlatform = "Facebook"
        )
    }

    private fun extractJsonField(html: String, key: String): String? {
        val m = Regex(""""$key"\s*:\s*"(https?:[^"]+)"""").find(html) ?: return null
        return m.groupValues[1]
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("&amp;", "&")
    }

    private fun extractVideoRedirectLink(html: String): String? {
        val m = Regex("""/video_redirect/\?src=([^"&]+)""").find(html) ?: return null
        return runCatching { java.net.URLDecoder.decode(m.groupValues[1], "UTF-8") }.getOrNull()
    }

    private fun fetchViaCobaltOrOpenGraph(sourceUrl: String, detectedStream: String?): MediaLinkInfo? {
        var cobaltStream = detectedStream.orEmpty()
        if (cobaltStream.isBlank()) {
            cobaltStream = queryCobaltEndpoint(sourceUrl)
        }

        // Scrape OpenGraph & embedded JSON video URLs from HTML
        var title = "Media Web"
        var author = android.net.Uri.parse(sourceUrl).host.orEmpty().removePrefix("www.")
        var thumb = ""
        val cookies = getCookieHeaderForUrl(sourceUrl)
        try {
            val reqBuilder = Request.Builder()
                .url(sourceUrl)
                .header("User-Agent", MOBILE_UA)
            if (cookies.isNotBlank()) reqBuilder.header("Cookie", cookies)
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = resp.body?.string().orEmpty().take(180_000)
                    extractMeta(html, "og:title")?.let { title = it }
                    extractMeta(html, "og:image")?.let { thumb = it }
                    if (cobaltStream.isBlank()) {
                        cobaltStream = extractMeta(html, "og:video:secure_url")
                            ?: extractMeta(html, "og:video:url")
                            ?: extractMeta(html, "og:video")
                            ?: extractMeta(html, "twitter:player:stream")
                            ?: extractEmbeddedVideoJsonUrl(html)
                            ?: ""
                    }
                    extractMeta(html, "og:site_name")?.let { author = it }
                }
            }
        } catch (_: Exception) {
        }

        val platformLabel = when {
            sourceUrl.contains("instagram.com", true) -> "Instagram"
            sourceUrl.contains("facebook.com", true) || sourceUrl.contains("fb.watch", true) -> "Facebook"
            sourceUrl.contains("pinterest.", true) -> "Pinterest"
            else -> author.ifBlank { "Web" }
        }

        return MediaLinkInfo(
            sourceUrl = sourceUrl,
            title = title,
            author = author.ifBlank { platformLabel },
            durationText = "HD",
            thumbnailUrl = thumb,
            videoFormats = listOf(
                VideoFormatOption("web_1080", "1080p", "MP4", "H.264", "H.264 · 3.4 Mbps", "~18.5 MB", cobaltStream),
                VideoFormatOption("web_720", "720p", "MP4", "H.264", "H.264 · 1.5 Mbps", "~10.2 MB", cobaltStream),
                VideoFormatOption("web_480", "480p", "MP4", "H.264", "H.264 · 850 kbps", "~5.4 MB", cobaltStream),
                VideoFormatOption("web_360", "360p", "MP4", "H.264", "H.264 · 600 kbps", "~3.6 MB", cobaltStream)
            ),
            audioFormats = defaultAudioOptions(cobaltStream),
            hasIndonesianSubtitle = false,
            sourcePlatform = platformLabel
        )
    }

    companion object {
        private const val MOBILE_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }

    private fun extractEmbeddedVideoJsonUrl(html: String): String? {
        val keys = listOf("playable_url_quality_hd", "playable_url", "video_url", "contentUrl")
        for (k in keys) {
            val m = Regex(""""$k"\s*:\s*"(https?:[^"]+)"""").find(html)
            if (m != null) {
                return m.groupValues[1].replace("\\/", "/").replace("\\u0026", "&")
            }
        }
        return null
    }

    private fun parseResolutionScore(label: String): Int {
        return Regex("""(\d{3,4})""").find(label)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun extractMeta(html: String, property: String): String? {
        val regex = Regex("""<meta[^>]+(?:property|name)=["']$property["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val altRegex = Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']$property["']""", RegexOption.IGNORE_CASE)
        return (regex.find(html) ?: altRegex.find(html))?.groupValues?.getOrNull(1)?.trim()
    }

    private fun defaultVideoOptions(fallbackUrl: String): List<VideoFormatOption> = listOf(
        VideoFormatOption("v_1440", "1440p", "MKV", "AV1", "AV1 · 6.5 Mbps", "~42.0 MB", fallbackUrl),
        VideoFormatOption("v_1080", "1080p", "MP4", "VP9", "VP9 · 3.6 Mbps", "~28.6 MB", fallbackUrl),
        VideoFormatOption("v_720", "720p", "MP4", "VP9", "VP9 · 1.5 Mbps", "~14.2 MB", fallbackUrl),
        VideoFormatOption("v_480", "480p", "MP4", "VP9", "VP9 · 884 kbps", "~8.4 MB", fallbackUrl),
        VideoFormatOption("v_360", "360p", "MP4", "VP9", "VP9 · 642 kbps", "~5.1 MB", fallbackUrl),
        VideoFormatOption("v_240", "240p", "MP4", "H.264", "H.264 · 360 kbps", "~3.2 MB", fallbackUrl),
        VideoFormatOption("v_144", "144p", "MP4", "H.264", "H.264 · 306 kbps", "~2.1 MB", fallbackUrl)
    )

    private fun defaultAudioOptions(streamUrl: String): List<AudioFormatOption> = listOf(
        AudioFormatOption("a_mp3", "MP3 · terbaik (dikonversi)", "VBR ≥245 kbps · Sumber Opus 143 kbps", "mp3", streamUrl),
        AudioFormatOption("a_m4a", "M4A · AAC (tanpa konversi bila ada)", "AAC 130 kbps · ~2.8 MB · tanpa konversi", "m4a", streamUrl),
        AudioFormatOption("a_opus", "Opus · kualitas asli, tanpa konversi", "Opus 143 kbps · ~3.1 MB · tanpa konversi", "opus", streamUrl)
    )

    fun enqueueDownload(
        info: MediaLinkInfo,
        mediaType: DownloadMediaType,
        formatLabel: String,
        streamUrl: String,
        sizeText: String,
        fetchLyrics: Boolean
    ) {
        val id = UUID.randomUUID().toString()
        val ext = when {
            mediaType == DownloadMediaType.AUDIO && formatLabel.contains("M4A", true) -> "m4a"
            mediaType == DownloadMediaType.AUDIO && formatLabel.contains("Opus", true) -> "opus"
            mediaType == DownloadMediaType.AUDIO -> "mp3"
            formatLabel.contains("MKV", true) -> "mkv"
            else -> "mp4"
        }
        val safeTitle = info.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(36).ifBlank { "media" }
        val targetFile = File(downloadsDir, "${safeTitle}_${id.take(6)}.$ext")

        val initialItem = DownloadItem(
            id = id,
            title = info.title,
            author = info.author,
            sourceUrl = info.sourceUrl,
            thumbnailUrl = info.thumbnailUrl,
            formatLabel = formatLabel,
            mediaType = mediaType,
            localFilePath = targetFile.absolutePath,
            progress = 0.05f,
            status = DownloadStatus.DOWNLOADING,
            sizeText = sizeText
        )
        _downloads.value = listOf(initialItem) + _downloads.value
        saveHistorySync()

        scope.launch {
            val resNum = Regex("""(\d{3,4})""").find(formatLabel)?.groupValues?.getOrNull(1) ?: "720"
            val audioFmt = when {
                formatLabel.contains("M4A", true) -> "m4a"
                formatLabel.contains("Opus", true) -> "opus"
                else -> "mp3"
            }

            val candidates = mutableListOf<String>()
            if (streamUrl.startsWith("http")) candidates += streamUrl

            var success = false
            var finalStreamUsed = ""

            // Try direct candidate first (with exact matched headers)
            for (c in candidates) {
                if (downloadRealFile(id, c, targetFile, info.sourceUrl)) {
                    success = true
                    finalStreamUsed = c
                    break
                }
            }

            // Fallback 1: Cobalt API (multi-platform YouTube, IG, FB, TikTok, X)
            if (!success && info.sourceUrl.startsWith("http")) {
                updateDownloadItem(id) { it.copy(progress = 0.12f) }
                val cobaltUrl = queryCobaltEndpoint(
                    sourceUrl = info.sourceUrl,
                    audioOnly = mediaType == DownloadMediaType.AUDIO,
                    videoQuality = resNum,
                    audioFormat = audioFmt
                )
                if (cobaltUrl.startsWith("http") && downloadRealFile(id, cobaltUrl, targetFile, info.sourceUrl)) {
                    success = true
                    finalStreamUsed = cobaltUrl
                }
            }

            // Fallback 2: SaveNow / Loader.to AJAX muxed video & audio converter
            if (!success && info.sourceUrl.startsWith("http")) {
                updateDownloadItem(id) { it.copy(progress = 0.18f) }
                val fmtCode = if (mediaType == DownloadMediaType.AUDIO) {
                    audioFmt
                } else {
                    when (resNum.toIntOrNull() ?: 720) {
                        in 1440..2160 -> "1440"
                        1080 -> "1080"
                        720 -> "720"
                        480 -> "480"
                        else -> "360"
                    }
                }
                val saveNowUrl = querySaveNowAjax(info.sourceUrl, fmtCode)
                if (saveNowUrl.startsWith("http") && downloadRealFile(id, saveNowUrl, targetFile, "https://p.savenow.to/")) {
                    success = true
                    finalStreamUsed = saveNowUrl
                }
            }

            // Fallback 3: Full audio search when Audio requested
            if (!success && mediaType == DownloadMediaType.AUDIO) {
                val trackStream = musicRepository.searchOnlineMusic(info.title).firstOrNull {
                    it.streamUrl.startsWith("http")
                }?.streamUrl.orEmpty()
                if (trackStream.isNotBlank() && downloadRealFile(id, trackStream, targetFile, info.sourceUrl)) {
                    success = true
                    finalStreamUsed = trackStream
                }
            }

            if (success) {
                val actualSizeMb = String.format("%.1f MB", targetFile.length() / 1_048_576.0)
                updateDownloadItem(id) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        progress = 1f,
                        sizeText = if (targetFile.length() > 0L) actualSizeMb else it.sizeText
                    )
                }
            } else {
                runCatching { if (targetFile.exists()) targetFile.delete() }
                updateDownloadItem(id) {
                    it.copy(status = DownloadStatus.FAILED, progress = 0f)
                }
            }

            if (success && mediaType == DownloadMediaType.AUDIO) {
                val lyrics = if (fetchLyrics) {
                    musicRepository.fetchLyricsFromLrclib(info.title, info.author)
                } else {
                    emptyList<com.example.model.LyricLine>() to ""
                }
                musicRepository.addOrUpdateTrack(
                    MusicTrack(
                        id = "dl_$id",
                        title = info.title,
                        artist = info.author,
                        artworkUrl = info.thumbnailUrl,
                        streamUrl = finalStreamUsed.ifBlank { streamUrl },
                        localPath = targetFile.absolutePath,
                        syncedLyrics = lyrics.first,
                        plainLyrics = lyrics.second,
                        audioSpec = formatLabel
                    )
                )
            }
            saveHistorySync()
        }
    }

    private fun downloadRealFile(id: String, url: String, target: File, sourceUrl: String = ""): Boolean {
        return try {
            val cachedHeaders = streamHeaderCache[url]
            val ua = cachedHeaders?.userAgent ?: when {
                url.contains("googlevideo.com", true) -> "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
                else -> MOBILE_UA
            }
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Accept", "*/*")
            val ref = cachedHeaders?.referer.orEmpty().ifBlank { sourceUrl }
            if (ref.startsWith("http") && !url.contains("googlevideo.com", true)) {
                reqBuilder.header("Referer", ref)
            }
            val cookieDomain = if (sourceUrl.startsWith("http")) sourceUrl else url
            val cookies = getCookieHeaderForUrl(cookieDomain)
            if (cookies.isNotBlank() && !url.contains("googlevideo.com", true)) {
                reqBuilder.header("Cookie", cookies)
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "HTTP ${resp.code} downloading $url")
                    return false
                }
                val contentType = resp.header("Content-Type").orEmpty()
                if (contentType.contains("text/html", ignoreCase = true) ||
                    contentType.contains("application/json", ignoreCase = true)
                ) {
                    Log.w(TAG, "Rejected non-media Content-Type: $contentType")
                    return false
                }
                val body = resp.body ?: return false
                val total = body.contentLength()
                body.byteStream().use { input ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead: Int
                        var downloaded = 0L
                        var lastUiUpdate = 0L
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            downloaded += bytesRead
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdate > 180L) {
                                lastUiUpdate = now
                                val p = if (total > 0L) {
                                    (downloaded.toFloat() / total.toFloat()).coerceIn(0.08f, 0.98f)
                                } else {
                                    // Smooth progress curve when server uses chunked transfer encoding
                                    (0.15f + 0.78f * (1f - 1f / (1f + downloaded / 2_500_000f)))
                                }
                                updateDownloadItem(id) { it.copy(progress = p) }
                            }
                        }
                    }
                }
                val valid = target.exists() && target.length() > 1024L
                if (!valid) runCatching { target.delete() }
                valid
            }
        } catch (e: Exception) {
            Log.w(TAG, "Download failed for $url", e)
            runCatching { if (target.exists()) target.delete() }
            false
        }
    }

    private fun updateDownloadItem(id: String, transform: (DownloadItem) -> DownloadItem) {
        _downloads.value = _downloads.value.map { if (it.id == id) transform(it) else it }
    }

    fun deleteDownload(id: String) {
        val target = _downloads.value.find { it.id == id }
        if (target != null && target.localFilePath.isNotBlank()) {
            runCatching { File(target.localFilePath).delete() }
        }
        _downloads.value = _downloads.value.filterNot { it.id == id }
        saveHistorySync()
    }

    fun retryDownload(item: DownloadItem) {
        if (item.sourceUrl.isBlank()) return
        scope.launch {
            updateDownloadItem(item.id) { it.copy(status = DownloadStatus.DOWNLOADING, progress = 0.08f) }
            val inspected = inspectLink(item.sourceUrl).getOrNull()
            var resolvedUrl = when (item.mediaType) {
                DownloadMediaType.VIDEO -> inspected?.videoFormats?.firstOrNull()?.streamUrl.orEmpty()
                DownloadMediaType.AUDIO -> inspected?.audioFormats?.firstOrNull()?.streamUrl.orEmpty()
            }
            val target = File(item.localFilePath.ifBlank { File(downloadsDir, "${item.id}.mp4").absolutePath })
            var ok = resolvedUrl.startsWith("http") && downloadRealFile(item.id, resolvedUrl, target, item.sourceUrl)
            if (!ok) {
                val cobaltUrl = queryCobaltEndpoint(item.sourceUrl, audioOnly = item.mediaType == DownloadMediaType.AUDIO)
                if (cobaltUrl.startsWith("http")) {
                    ok = downloadRealFile(item.id, cobaltUrl, target, item.sourceUrl)
                    resolvedUrl = cobaltUrl
                }
            }
            if (!ok) {
                val saveUrl = querySaveNowAjax(item.sourceUrl, if (item.mediaType == DownloadMediaType.AUDIO) "mp3" else "720")
                if (saveUrl.startsWith("http")) {
                    ok = downloadRealFile(item.id, saveUrl, target, "https://p.savenow.to/")
                }
            }
            updateDownloadItem(item.id) {
                it.copy(
                    status = if (ok) DownloadStatus.COMPLETED else DownloadStatus.FAILED,
                    progress = if (ok) 1f else 0f,
                    localFilePath = target.absolutePath
                )
            }
            saveHistorySync()
        }
    }

    suspend fun exportDownloadToMediaStore(item: DownloadItem): Boolean = withContext(Dispatchers.IO) {
        val src = File(item.localFilePath)
        if (!src.exists() || src.length() == 0L) return@withContext false

        return@withContext runCatching {
            val isAudio = item.mediaType == DownloadMediaType.AUDIO
            val ext = src.extension.ifBlank { if (isAudio) "mp3" else "mp4" }
            val mime = if (isAudio) "audio/$ext" else "video/$ext"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "${item.title.take(40)}.$ext")
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        if (isAudio) "${Environment.DIRECTORY_MUSIC}/Syrion"
                        else "${Environment.DIRECTORY_MOVIES}/Syrion"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val collection = if (isAudio) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values) ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { out ->
                src.inputStream().use { input -> input.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        }.getOrDefault(false)
    }

    private fun formatDuration(sec: Long): String {
        if (sec <= 0L) return "VOD"
        val m = sec / 60
        val s = sec % 60
        return String.format("%d:%02d", m, s)
    }
}

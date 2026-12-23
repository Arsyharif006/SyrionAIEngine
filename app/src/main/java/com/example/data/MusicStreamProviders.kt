package com.example.data

import android.util.Base64
import android.util.Log
import com.example.model.MusicTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

private const val PROVIDERS_TAG = "MusicStreamProviders"
private const val JIOSAAVN_DES_KEY = "38346591"
private const val JIOSAAVN_WEB_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

/**
 * Direct fast streaming providers (zero middleman cold starts):
 * 1) JioSaavn Direct Official Web API (`www.jiosaavn.com/api.php`) + local DES-ECB decryption -> 320kbps AAC
 * 2) Tidal Hi-Fi Public Cluster (`binimum/hifi-api` / `monochrome.tf` / `squid.wtf`) -> AAC / FLAC
 * 3) Audius Open Discovery API (`api.audius.co`) -> direct MP3
 */
object MusicStreamProviders {

    private val defaultTidalHosts = listOf(
        "https://eu-central.monochrome.tf",
        "https://us-west.monochrome.tf",
        "https://arran.monochrome.tf",
        "https://api.monochrome.tf",
        "https://triton.squid.wtf",
        "https://wolf.qqdl.site",
        "https://maus.qqdl.site",
        "https://vogel.qqdl.site",
        "https://hund.qqdl.site",
        "https://tidal.kinoplus.online"
    )

    private const val MONOCHROME_INSTANCES_URL =
        "https://raw.githubusercontent.com/monochrome-music/monochrome/main/public/instances.json"

    @Volatile
    private var dynamicTidalHosts: List<String> = emptyList()

    @Volatile
    private var tidalHostsFetchedAtMs: Long = 0L

    @Volatile
    private var preferredTidalHost: String = defaultTidalHosts.first()

    @Volatile
    private var preferredTidalCheckedAtMs: Long = 0L

    fun ensureDynamicTidalHosts(http: OkHttpClient, forceRefresh: Boolean = false): List<String> {
        val now = System.currentTimeMillis()
        if (!forceRefresh && dynamicTidalHosts.isNotEmpty() && (now - tidalHostsFetchedAtMs) < 20 * 60_000L) {
            return dynamicTidalHosts
        }
        runCatching {
            val req = Request.Builder()
                .url(MONOCHROME_INSTANCES_URL)
                .header("User-Agent", JIOSAAVN_WEB_UA)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val parsed = parseTidalInstancesJson(resp.body?.string().orEmpty())
                    if (parsed.isNotEmpty()) {
                        dynamicTidalHosts = parsed
                        tidalHostsFetchedAtMs = now
                    }
                }
            }
        }
        return dynamicTidalHosts
    }

    fun parseTidalInstancesJson(jsonBody: String): List<String> {
        if (jsonBody.isBlank()) return emptyList()
        val hosts = linkedSetOf<String>()
        runCatching {
            val root = JSONObject(jsonBody)
            for (key in listOf("api", "streaming")) {
                val arr = root.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val h = arr.optString(i, "").trim().trimEnd('/')
                    if (h.startsWith("https://", ignoreCase = true)) {
                        hosts += h
                    }
                }
            }
        }
        return hosts.toList()
    }

    fun decryptJioSaavnMediaUrl(encryptedUrl: String?): String? =
        decryptJioSaavnMediaUrl(encryptedUrl, prefer320 = true)

    fun decryptJioSaavnMediaUrl(encryptedUrl: String?, prefer320: Boolean): String? {
        if (encryptedUrl.isNullOrBlank()) return null
        return runCatching {
            val decoded = Base64.decode(encryptedUrl.trim(), Base64.DEFAULT)
            val keySpec = SecretKeySpec(JIOSAAVN_DES_KEY.toByteArray(Charsets.UTF_8), "DES")
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            val plain = String(cipher.doFinal(decoded), Charsets.UTF_8).trim()
            if (!plain.startsWith("http", ignoreCase = true)) return null
            val upgraded = if (prefer320) {
                plain.replace("_96.mp4", "_320.mp4").replace("_160.mp4", "_320.mp4")
            } else {
                plain.replace("_96.mp4", "_160.mp4")
            }
            upgraded.replace("http://", "https://")
        }.getOrNull()
    }

    fun jioSaavnFallbackUrls(primaryUrl: String): List<String> {
        if (primaryUrl.isBlank()) return emptyList()
        val variants = linkedSetOf(primaryUrl)
        if (primaryUrl.contains("_320.mp4")) {
            variants += primaryUrl.replace("_320.mp4", "_160.mp4")
            variants += primaryUrl.replace("_320.mp4", "_96.mp4")
        } else if (primaryUrl.contains("_160.mp4")) {
            variants += primaryUrl.replace("_160.mp4", "_96.mp4")
        }
        return variants.toList()
    }

    fun verifyPlayableStreamUrl(
        http: OkHttpClient,
        url: String,
        userAgent: String = JIOSAAVN_WEB_UA,
        referer: String? = null,
        cookie: String? = null,
        minTotalBytes: Long = 520_000L
    ): Boolean {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return false
        }
        return runCatching {
            val isManifest = url.contains(".m3u8", ignoreCase = true) ||
                url.contains("manifest.googlevideo.com", ignoreCase = true) ||
                url.contains("soundcloud.cloud", ignoreCase = true) ||
                url.contains("sndcdn.com/playlist", ignoreCase = true)
            val isBilibiliCdn = url.contains("bilivideo.", ignoreCase = true) ||
                url.contains("akamaized.net", ignoreCase = true) ||
                url.contains("acgvideo.", ignoreCase = true) ||
                url.contains("hdslb.com", ignoreCase = true) ||
                url.contains("szbdyd.com", ignoreCase = true) ||
                referer?.contains("bilibili.com", ignoreCase = true) == true
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "*/*")
            if (!isManifest) {
                // Bilibili Akamai mirrors return 206 for bytes=0-1023 but 403 for bytes=0-;
                // probing bytes=0- matches ExoPlayer OkHttpDataSource and rejects broken mirrors.
                reqBuilder.header("Range", if (isBilibiliCdn) "bytes=0-" else "bytes=0-1023")
            }
            val effectiveReferer = referer ?: if (isBilibiliCdn) "https://www.bilibili.com/" else null
            if (!effectiveReferer.isNullOrBlank()) reqBuilder.header("Referer", effectiveReferer)
            if (isBilibiliCdn) reqBuilder.header("Origin", "https://www.bilibili.com")
            if (!cookie.isNullOrBlank()) reqBuilder.header("Cookie", cookie)

            http.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val cType = resp.header("Content-Type").orEmpty().lowercase()
                if (cType.contains("text/html") || cType.contains("application/json")) {
                    return@use false
                }
                if (isManifest) {
                    val snippet = resp.body?.string()?.take(256).orEmpty().trimStart()
                    return@use snippet.startsWith("#EXTM3U") || cType.contains("mpegurl")
                }
                if (minTotalBytes > 0L) {
                    val contentRange = resp.header("Content-Range").orEmpty()
                    val totalFromRange = Regex("""/(\d+)$""").find(contentRange)?.groupValues?.getOrNull(1)?.toLongOrNull()
                    val totalBytes = totalFromRange ?: if (resp.code == 200) {
                        resp.header("Content-Length")?.toLongOrNull()
                    } else null
                    if (totalBytes != null && totalBytes > 0L && totalBytes < minTotalBytes) {
                        return@use false
                    }
                }
                val bytesRead = resp.body?.byteStream()?.use { input ->
                    val buf = ByteArray(64)
                    input.read(buf)
                } ?: 0
                bytesRead > 0
            }
        }.getOrDefault(false)
    }

    fun searchJioSaavnDirect(
        http: OkHttpClient,
        query: String,
        limit: Int,
        allowVariants: Boolean
    ): List<MusicTrack> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url =
            "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=$limit&p=1&q=$encoded"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", JIOSAAVN_WEB_UA)
                .header("Accept", "application/json")
                .header("Referer", "https://www.jiosaavn.com/")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                parseJioSaavnDirectResults(resp.body?.string().orEmpty(), allowVariants).take(limit)
            }
        }.onFailure { e ->
            Log.w(PROVIDERS_TAG, "JioSaavn direct search failed for $query", e)
        }.getOrDefault(emptyList())
    }

    fun parseJioSaavnDirectResults(jsonBody: String, allowVariants: Boolean = false): List<MusicTrack> {
        if (jsonBody.isBlank()) return emptyList()
        val out = mutableListOf<MusicTrack>()
        runCatching {
            val root = JSONObject(jsonBody)
            val results = root.optJSONArray("results") ?: return emptyList()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val id = item.optString("id", "").trim()
                val title = decodeHtmlEntities(item.optString("title", "").ifBlank { item.optString("song", "") })
                if (id.isBlank() || title.isBlank()) continue

                val more = item.optJSONObject("more_info")
                val durSec = (more?.optString("duration") ?: item.optString("duration"))
                    .toLongOrNull() ?: 0L
                if (durSec < 60L) continue

                val primaryArr = more?.optJSONObject("artistMap")?.optJSONArray("primary_artists")
                val artistFromMap = if (primaryArr != null && primaryArr.length() > 0) {
                    (0 until primaryArr.length())
                        .mapNotNull { primaryArr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                        .distinct()
                        .joinToString(", ")
                } else ""
                val artist = decodeHtmlEntities(
                    artistFromMap
                        .ifBlank { more?.optString("music", "").orEmpty() }
                        .ifBlank { item.optString("subtitle", "").substringBefore(" - ") }
                ).ifBlank { "Artis" }

                if (!allowVariants && OnlineMusicRepository.isLikelyNonOriginalVariant("$title $artist")) {
                    continue
                }

                val encryptedUrl = more?.optString("encrypted_media_url", "").orEmpty()
                    .ifBlank { item.optString("encrypted_media_url", "") }
                val has320Flag = more?.optString("320kbps", "")
                val prefer320 = has320Flag != "false"
                val streamUrl = decryptJioSaavnMediaUrl(encryptedUrl, prefer320 = prefer320).orEmpty()
                if (streamUrl.isBlank()) continue

                val album = decodeHtmlEntities(
                    more?.optString("album", "").orEmpty().ifBlank { item.optString("album", "") }
                )
                val artworkUrl = item.optString("image", "")
                    .replace("150x150", "500x500")
                    .replace("50x50", "500x500")
                    .replace("http://", "https://")
                val is320 = has320Flag == "true" || streamUrl.contains("_320.")

                out.add(
                    MusicTrack(
                        id = "sv_$id",
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = durSec * 1000L,
                        artworkUrl = artworkUrl,
                        streamUrl = streamUrl,
                        genre = "Official",
                        audioSpec = if (is320) "JioSaavn 320kbps · AAC" else "JioSaavn 160kbps · AAC",
                        isHiRes = is320
                    )
                )
            }
        }
        return out
    }

    suspend fun searchTidalHiFi(
        http: OkHttpClient,
        query: String,
        limit: Int,
        allowVariants: Boolean
    ): List<MusicTrack> {
        ensureDynamicTidalHosts(http)
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val orderedHosts = buildOrderedTidalHosts().take(4)
        val winner = withTimeoutOrNull(2_800L) {
            val channel = Channel<List<MusicTrack>>(orderedHosts.size)
            val raceJob = SupervisorJob(coroutineContext[Job])
            val raceScope = CoroutineScope(coroutineContext + raceJob)
            try {
                orderedHosts.forEach { host ->
                    raceScope.launch {
                        val hits = runCatching {
                            val req = Request.Builder()
                                .url("$host/search/?s=$encoded&limit=$limit")
                                .header("User-Agent", JIOSAAVN_WEB_UA)
                                .header("Accept", "application/json")
                                .build()
                            http.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) emptyList()
                                else {
                                    val body = resp.body?.string().orEmpty()
                                    if (!body.trimStart().startsWith("{")) emptyList()
                                    else parseTidalSearchResults(body, allowVariants).take(limit)
                                }
                            }
                        }.getOrDefault(emptyList())
                        if (hits.isNotEmpty()) {
                            preferredTidalHost = host
                            preferredTidalCheckedAtMs = System.currentTimeMillis()
                        }
                        channel.trySend(hits)
                    }
                }
                var found = emptyList<MusicTrack>()
                repeat(orderedHosts.size) {
                    val res = channel.receive()
                    if (res.isNotEmpty()) {
                        found = res
                        return@withTimeoutOrNull found
                    }
                }
                found
            } finally {
                raceJob.cancel()
                channel.close()
            }
        }
        return winner.orEmpty()
    }

    suspend fun findTidalHiFiMatch(
        http: OkHttpClient,
        title: String,
        artist: String,
        expectedDurationMs: Long
    ): MusicTrack? {
        val firstArtist = stripToAscii(artist.split(",", "&", "feat.", "ft.").firstOrNull()?.trim().orEmpty())
        val cleanTitle = stripToAscii(stripParenMeta(title).ifBlank { title })
        val allowVariants = OnlineMusicRepository.isLikelyNonOriginalVariant("$title $firstArtist")
        val candidates = searchTidalHiFi(http, "$cleanTitle $firstArtist".trim(), limit = 8, allowVariants = allowVariants)
            .ifEmpty {
                if (firstArtist.isNotBlank()) searchTidalHiFi(http, cleanTitle, limit = 8, allowVariants = allowVariants)
                else emptyList()
            }
        if (candidates.isEmpty()) return null

        val normTitle = normalizeLoose(title)
        val artistTokens = splitArtistTokens(artist)
        val ranked = candidates.mapNotNull { cand ->
            val ct = normalizeLoose(cand.title)
            val ca = normalizeLoose(cand.artist)
            val titleExact = normTitle.isNotBlank() && ct == normTitle
            val titleOk = normTitle.isBlank() || titleExact || ct.contains(normTitle) || normTitle.contains(ct)
            val artistOk = artistTokens.isEmpty() || artistTokens.any { tok -> ca.contains(tok) || tok.contains(ca) || ct.contains(tok) }
            val durOk = expectedDurationMs <= 30_000L || abs(cand.durationMs - expectedDurationMs) <= 25_000L
            if (!titleOk || !artistOk || !durOk) return@mapNotNull null
            var score = if (titleExact) 30 else 15
            if (artistTokens.any { tok -> ca.contains(tok) || tok.contains(ca) }) score += 20
            if (expectedDurationMs > 30_000L) {
                val diffSec = abs(cand.durationMs - expectedDurationMs) / 1000L
                score += if (diffSec <= 6L) 20 else 8
            }
            score to cand
        }.sortedByDescending { it.first }

        for ((_, cand) in ranked.take(3)) {
            val tidalId = cand.id.removePrefix("td_")
            val streamUrl = resolveTidalStreamUrl(http, tidalId) ?: continue
            if (verifyPlayableStreamUrl(http, streamUrl)) {
                return cand.copy(streamUrl = streamUrl)
            }
        }
        return null
    }

    suspend fun resolveTidalStreamUrl(http: OkHttpClient, tidalTrackId: String): String? {
        if (tidalTrackId.isBlank()) return null
        ensureDynamicTidalHosts(http)
        val orderedHosts = buildOrderedTidalHosts()
        return raceNonNullString(3_200L, orderedHosts.take(5).map { host ->
            suspend {
                val url = fetchTidalTrackFromHost(http, host, tidalTrackId, "HIGH")
                    ?: fetchTidalTrackFromHost(http, host, tidalTrackId, "LOSSLESS")
                url?.takeIf { verifyPlayableStreamUrl(http, it) }
            }
        })
    }

    private fun fetchTidalTrackFromHost(
        http: OkHttpClient,
        host: String,
        tidalTrackId: String,
        quality: String
    ): String? {
        return runCatching {
            val req = Request.Builder()
                .url("$host/track/?id=$tidalTrackId&quality=$quality")
                .header("User-Agent", JIOSAAVN_WEB_UA)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (!body.trimStart().startsWith("{")) return@use null
                parseTidalTrackManifest(body)?.also {
                    preferredTidalHost = host
                    preferredTidalCheckedAtMs = System.currentTimeMillis()
                }
            }
        }.getOrNull()
    }

    fun parseTidalSearchResults(jsonBody: String, allowVariants: Boolean = false): List<MusicTrack> {
        if (jsonBody.isBlank()) return emptyList()
        val out = mutableListOf<MusicTrack>()
        runCatching {
            val root = JSONObject(jsonBody)
            val items = root.optJSONArray("items")
                ?: root.optJSONObject("data")?.optJSONArray("items")
                ?: root.optJSONObject("tracks")?.optJSONArray("items")
                ?: return emptyList()

            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val id = item.optLong("id", 0L)
                val title = item.optString("title", "").trim()
                if (id <= 0L || title.isBlank()) continue
                if (!item.optBoolean("allowStreaming", true)) continue
                val durSec = item.optLong("duration", 0L)
                if (durSec < 60L) continue

                val artistsArr = item.optJSONArray("artists")
                val artist = if (artistsArr != null && artistsArr.length() > 0) {
                    (0 until artistsArr.length())
                        .mapNotNull { artistsArr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                        .distinct()
                        .joinToString(", ")
                } else {
                    item.optJSONObject("artist")?.optString("name", "").orEmpty()
                }.ifBlank { "Artis" }

                if (!allowVariants && OnlineMusicRepository.isLikelyNonOriginalVariant("$title $artist")) {
                    continue
                }

                val albumObj = item.optJSONObject("album")
                val albumTitle = albumObj?.optString("title", "").orEmpty()
                val coverUuid = albumObj?.optString("cover", "").orEmpty()
                val artworkUrl = if (coverUuid.isNotBlank()) {
                    "https://resources.tidal.com/images/${coverUuid.replace("-", "/")}/640x640.jpg"
                } else ""
                val qualityLabel = item.optString("audioQuality", "LOSSLESS")

                out.add(
                    MusicTrack(
                        id = "td_$id",
                        title = title,
                        artist = artist,
                        album = albumTitle,
                        durationMs = durSec * 1000L,
                        artworkUrl = artworkUrl,
                        streamUrl = "",
                        genre = "Hi-Fi",
                        audioSpec = if (qualityLabel.contains("LOSSLESS", true)) "Tidal Hi-Fi · AAC/FLAC" else "Tidal · AAC",
                        isHiRes = true
                    )
                )
            }
        }
        return out
    }

    fun parseTidalTrackManifest(jsonBody: String): String? {
        if (jsonBody.isBlank()) return null
        return runCatching {
            val root = JSONObject(jsonBody)
            val data = root.optJSONObject("data") ?: root
            val manifestB64 = data.optString("manifest", "").trim()
            if (manifestB64.isBlank()) {
                val direct = data.optString("OriginalTrackUrl", "").ifBlank { data.optString("url", "") }
                return@runCatching direct.takeIf { it.startsWith("http", ignoreCase = true) }
            }
            val decodedJson = String(Base64.decode(manifestB64, Base64.DEFAULT), Charsets.UTF_8)
            val manifestObj = JSONObject(decodedJson)
            val urls = manifestObj.optJSONArray("urls") ?: return@runCatching null
            for (i in 0 until urls.length()) {
                val u = urls.optString(i, "").trim()
                if (u.startsWith("http", ignoreCase = true)) return@runCatching u
            }
            null
        }.getOrNull()
    }

    fun searchAudiusTracks(
        http: OkHttpClient,
        query: String,
        limit: Int,
        allowVariants: Boolean
    ): List<MusicTrack> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return runCatching {
            val req = Request.Builder()
                .url("https://api.audius.co/v1/tracks/search?query=$encoded&limit=$limit&app_name=Syrion")
                .header("User-Agent", JIOSAAVN_WEB_UA)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList()
                else parseAudiusTracks(resp.body?.string().orEmpty(), allowVariants).take(limit)
            }
        }.getOrDefault(emptyList())
    }

    fun findAudiusBestMatch(
        http: OkHttpClient,
        title: String,
        artist: String,
        expectedDurationMs: Long
    ): MusicTrack? {
        val firstArtist = artist.split(",", "&", "feat.", "ft.").firstOrNull()?.trim().orEmpty()
        val cleanTitle = stripParenMeta(title).ifBlank { title }
        val allowVariants = OnlineMusicRepository.isLikelyNonOriginalVariant("$title $firstArtist")
        val hits = searchAudiusTracks(http, "$cleanTitle $firstArtist".trim(), limit = 10, allowVariants = allowVariants)
            .ifEmpty {
                if (firstArtist.isNotBlank()) searchAudiusTracks(http, cleanTitle, limit = 8, allowVariants = allowVariants)
                else emptyList()
            }
        val normTitle = normalizeLoose(title)
        val artistTokens = splitArtistTokens(artist)
        val ranked = hits.mapNotNull { cand ->
            val ct = normalizeLoose(cand.title)
            val ca = normalizeLoose(cand.artist)
            val titleExact = normTitle.isNotBlank() && ct == normTitle
            val titleOk = normTitle.isBlank() || titleExact || ct.contains(normTitle) || normTitle.contains(ct)
            // Community uploads on Audius often include artist name in track title while user.name is the uploader
            val artistInProfile = artistTokens.any { tok -> ca.contains(tok) || tok.contains(ca) }
            val artistInTitle = artistTokens.any { tok -> ct.contains(tok) }
            val artistOk = artistTokens.isEmpty() || artistInProfile || artistInTitle
            val durOk = expectedDurationMs <= 30_000L || abs(cand.durationMs - expectedDurationMs) <= 28_000L
            if (!titleOk || !artistOk || !durOk) return@mapNotNull null

            var score = if (titleExact) 30 else 16
            if (artistInProfile) score += 24 else if (artistInTitle) score += 16
            if (expectedDurationMs > 30_000L) {
                val diffSec = abs(cand.durationMs - expectedDurationMs) / 1000L
                score += if (diffSec <= 6L) 20 else 8
            }
            score to cand
        }.sortedByDescending { it.first }

        return ranked.firstOrNull { (_, cand) ->
            verifyPlayableStreamUrl(http, cand.streamUrl, minTotalBytes = 520_000L)
        }?.second
    }

    fun parseAudiusTracks(jsonBody: String, allowVariants: Boolean = false): List<MusicTrack> {
        if (jsonBody.isBlank()) return emptyList()
        val out = mutableListOf<MusicTrack>()
        runCatching {
            val data = JSONObject(jsonBody).optJSONArray("data") ?: return emptyList()
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val id = item.optString("id", "").trim()
                val title = item.optString("title", "").trim()
                if (id.isBlank() || title.isBlank()) continue
                if (!item.optBoolean("is_streamable", true)) continue
                val durSec = item.optLong("duration", 0L)
                if (durSec < 60L) continue
                val artist = item.optJSONObject("user")?.optString("name", "").orEmpty().ifBlank { "Audius Artist" }
                if (!allowVariants && OnlineMusicRepository.isLikelyNonOriginalVariant("$title $artist")) {
                    continue
                }
                val artObj = item.optJSONObject("artwork")
                val artwork = artObj?.optString("480x480", "").orEmpty()
                    .ifBlank { artObj?.optString("1000x1000", "").orEmpty() }
                    .ifBlank { artObj?.optString("150x150", "").orEmpty() }

                out.add(
                    MusicTrack(
                        id = "aud_$id",
                        title = title,
                        artist = artist,
                        album = "Audius",
                        durationMs = durSec * 1000L,
                        artworkUrl = artwork,
                        streamUrl = "https://api.audius.co/v1/tracks/$id/stream?app_name=Syrion",
                        genre = "Official",
                        audioSpec = "Audius · MP3 Stream",
                        isHiRes = false
                    )
                )
            }
        }
        return out
    }

    private fun buildOrderedTidalHosts(): List<String> {
        val now = System.currentTimeMillis()
        val pool = (dynamicTidalHosts + defaultTidalHosts).distinct()
        return if (now - preferredTidalCheckedAtMs < 15 * 60_000L && preferredTidalHost.isNotBlank()) {
            listOf(preferredTidalHost) + pool.filter { it != preferredTidalHost }
        } else {
            pool
        }
    }

    suspend fun raceNonNullString(
        timeoutMs: Long,
        producers: List<suspend () -> String?>
    ): String? {
        if (producers.isEmpty()) return null
        return withTimeoutOrNull(timeoutMs) {
            val channel = Channel<String?>(producers.size)
            val raceJob = SupervisorJob(coroutineContext[Job])
            val raceScope = CoroutineScope(coroutineContext + raceJob)
            try {
                producers.forEach { producer ->
                    raceScope.launch {
                        val value = runCatching { producer() }.getOrNull()?.takeIf { it.isNotBlank() }
                        channel.trySend(value)
                    }
                }
                repeat(producers.size) {
                    val value = channel.receive()
                    if (!value.isNullOrBlank()) return@withTimeoutOrNull value
                }
                null
            } finally {
                raceJob.cancel()
                channel.close()
            }
        }
    }

    fun findKuwoBestMatch(
        http: OkHttpClient,
        title: String,
        artist: String,
        expectedDurationMs: Long
    ): MusicTrack? {
        val candidates = findKuwoCandidates(http, title, artist, expectedDurationMs, limit = 5)
        for (cand in candidates) {
            val rid = cand.id.removePrefix("kw_")
            val urls = resolveKuwoStreamUrls(http, rid)
            for (mp3Url in urls) {
                if (verifyPlayableStreamUrl(http, mp3Url, userAgent = JIOSAAVN_WEB_UA, minTotalBytes = 550_000L)) {
                    return cand.copy(streamUrl = mp3Url)
                }
            }
        }
        return null
    }

    fun findKuwoCandidates(
        http: OkHttpClient,
        title: String,
        artist: String,
        expectedDurationMs: Long,
        limit: Int = 3
    ): List<MusicTrack> {
        val cleanBaseTitle = stripParenMeta(title).trim().ifBlank { title.trim() }
        val firstArtistRaw = artist.split(",", "&", "feat.", "ft.", " x ").firstOrNull()?.trim().orEmpty()
        val firstArtist = stripToAscii(firstArtistRaw).trim()
        val asciiBaseTitle = stripToAscii(cleanBaseTitle).trim()
        val shortTitlePrefix = asciiBaseTitle.split(Regex("""[\s,]+""")).filter { it.isNotBlank() }
        val allowVariants = OnlineMusicRepository.isLikelyNonOriginalVariant("$title $artist")
        val queries = buildList {
            if (asciiBaseTitle.isNotBlank() && firstArtist.isNotBlank()) add("$asciiBaseTitle $firstArtist")
            if (shortTitlePrefix.size > 4 && firstArtist.isNotBlank()) {
                add("$firstArtist ${shortTitlePrefix.take(2).joinToString(" ")}")
            }
            if (asciiBaseTitle.isNotBlank()) add(asciiBaseTitle)
        }.map { it.trim() }.filter { it.isNotBlank() }.distinct()

        val normTitle = normalizeLoose(title)
        val artistTokens = splitArtistTokens(artist)
        val scored = mutableListOf<Pair<Int, MusicTrack>>()

        for (q in queries) {
            if (scored.isNotEmpty()) break
            val hits = searchKuwoTracks(http, q, limit = 10, allowVariants = allowVariants)
            for (cand in hits) {
                val ct = normalizeLoose(cand.title)
                val ca = normalizeLoose(cand.artist)
                val titleExact = normTitle.isNotBlank() && ct == normTitle
                val titleOk = normTitle.isBlank() || titleExact || ct.contains(normTitle) || normTitle.contains(ct)
                if (!titleOk) continue
                val artistOk = artistTokens.isEmpty() || artistTokens.any { tok -> ca.contains(tok) || ct.contains(tok) }
                if (!artistOk) continue

                var score = if (titleExact) 30 else 16
                if (expectedDurationMs > 30_000L && cand.durationMs > 30_000L) {
                    val diffSec = abs(cand.durationMs - expectedDurationMs) / 1000L
                    if (diffSec > 25L) continue
                    score += when {
                        diffSec <= 5L -> 35
                        diffSec <= 12L -> 20
                        else -> 8
                    }
                }
                scored.add(score to cand)
            }
        }
        return scored.sortedByDescending { it.first }.map { it.second }.distinctBy { it.id }.take(limit)
    }

    fun searchKuwoTracks(
        http: OkHttpClient,
        query: String,
        limit: Int = 8,
        allowVariants: Boolean = false
    ): List<MusicTrack> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url =
            "https://search.kuwo.cn/r.s?all=$encoded&ft=music&rformat=json&encoding=utf8&rn=$limit&vipver=1"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", JIOSAAVN_WEB_UA)
                .header("Accept", "application/json, text/plain, */*")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                parseKuwoSearchResults(resp.body?.string().orEmpty(), allowVariants).take(limit)
            }
        }.onFailure { e ->
            Log.w(PROVIDERS_TAG, "Kuwo search failed for $query", e)
        }.getOrDefault(emptyList())
    }

    fun parseKuwoSearchResults(rawBody: String, allowVariants: Boolean = false): List<MusicTrack> {
        if (rawBody.isBlank()) return emptyList()
        val out = mutableListOf<MusicTrack>()
        runCatching {
            val normalizedJson = normalizeKuwoJson(rawBody)
            val root = JSONObject(normalizedJson)
            val absList = root.optJSONArray("abslist") ?: return emptyList()
            for (i in 0 until absList.length()) {
                val item = absList.optJSONObject(i) ?: continue
                val rid = item.optString("MUSICRID", "").removePrefix("MUSIC_").trim()
                val title = decodeKuwoText(item.optString("SONGNAME", "").ifBlank { item.optString("NAME", "") })
                if (rid.isBlank() || title.isBlank()) continue
                val durSec = item.optString("DURATION", "0").toLongOrNull() ?: 0L
                if (durSec < 60L) continue
                val artist = decodeKuwoText(item.optString("ARTIST", "").ifBlank { "Artis" })
                if (!allowVariants && OnlineMusicRepository.isLikelyNonOriginalVariant("$title $artist")) {
                    continue
                }
                val album = decodeKuwoText(item.optString("ALBUM", ""))
                val picRaw = item.optString("hts_MVPIC", "")
                    .ifBlank { item.optString("web_albumpic_short", "") }
                val artworkUrl = when {
                    picRaw.startsWith("http", ignoreCase = true) -> picRaw
                    picRaw.isNotBlank() && !picRaw.contains("/") -> ""
                    else -> ""
                }
                out.add(
                    MusicTrack(
                        id = "kw_$rid",
                        title = title,
                        artist = artist,
                        album = album.ifBlank { "Studio Audio" },
                        durationMs = durSec * 1000L,
                        artworkUrl = artworkUrl,
                        streamUrl = "",
                        genre = "Official",
                        audioSpec = "Studio MP3 · Full",
                        isHiRes = true
                    )
                )
            }
        }
        return out
    }

    private fun normalizeKuwoJson(rawBody: String): String {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return "{}"
        if (runCatching { JSONObject(trimmed) }.isSuccess) return trimmed

        // Convert JS-style single-quoted object literals safely without breaking apostrophes inside strings.
        val sb = StringBuilder(trimmed.length + 16)
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < trimmed.length) {
            val c = trimmed[i]
            if (c == '\\' && i + 1 < trimmed.length) {
                val next = trimmed[i + 1]
                when {
                    inSingle && next == '\'' -> {
                        sb.append('\'')
                        i += 2
                        continue
                    }
                    inSingle && next == '"' -> {
                        sb.append("\\\"")
                        i += 2
                        continue
                    }
                    else -> {
                        sb.append(c).append(next)
                        i += 2
                        continue
                    }
                }
            }
            when {
                inSingle -> {
                    when (c) {
                        '\'' -> {
                            sb.append('"')
                            inSingle = false
                        }
                        '"' -> sb.append("\\\"")
                        else -> sb.append(c)
                    }
                }
                inDouble -> {
                    sb.append(c)
                    if (c == '"') inDouble = false
                }
                else -> {
                    when (c) {
                        '\'' -> {
                            sb.append('"')
                            inSingle = true
                        }
                        '"' -> {
                            sb.append('"')
                            inDouble = true
                        }
                        else -> sb.append(c)
                    }
                }
            }
            i++
        }
        return sb.toString()
    }

    fun resolveKuwoStreamUrl(http: OkHttpClient, kuwoRid: String): String? =
        resolveKuwoStreamUrls(http, kuwoRid).firstOrNull()

    fun resolveKuwoStreamUrls(http: OkHttpClient, kuwoRid: String): List<String> {
        if (kuwoRid.isBlank()) return emptyList()
        val rid = kuwoRid.removePrefix("kw_").removePrefix("MUSIC_")
        val urls = linkedSetOf<String>()
        runCatching {
            val req = Request.Builder()
                .url("https://antiserver.kuwo.cn/anti.s?type=convert_url&rid=MUSIC_$rid&format=mp3&response=url")
                .header("User-Agent", JIOSAAVN_WEB_UA)
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val rawUrl = resp.body?.string().orEmpty().trim()
                if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) {
                    urls += rawUrl.replaceFirst("http://", "https://", ignoreCase = true)
                    urls += rawUrl
                }
            }
        }
        if (urls.isEmpty()) {
            runCatching {
                val mobiReq = Request.Builder()
                    .url("https://mobi.kuwo.cn/mobi.s?f=web&source=kwplayercar_ar_6.0.0.9_B_jiakong_vh.apk&type=convert_url_with_sign&rid=$rid&br=320kmp3")
                    .header("User-Agent", JIOSAAVN_WEB_UA)
                    .build()
                http.newCall(mobiReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    parseKuwoMobiPlayUrl(resp.body?.string().orEmpty())?.let { mobiUrl ->
                        urls += mobiUrl.replaceFirst("http://", "https://", ignoreCase = true)
                        urls += mobiUrl
                    }
                }
            }
        }
        return urls.toList()
    }

    fun parseKuwoMobiPlayUrl(jsonBody: String): String? {
        if (jsonBody.isBlank()) return null
        return runCatching {
            val root = JSONObject(jsonBody)
            if (root.optInt("code", 0) != 200) return@runCatching null
            val data = root.optJSONObject("data") ?: return@runCatching null
            val durSec = data.optLong("duration", 0L)
            if (durSec in 1L..44L) return@runCatching null // reject 11s/30s VIP preview clips
            data.optString("url", "").trim().takeIf { it.startsWith("http", ignoreCase = true) }
        }.getOrNull()
    }

    // --- 4. Internet Archive Open Audio Platform (Full MP3 / M4A / OGG / FLAC) ---

    fun searchArchiveOrgAudio(
        http: OkHttpClient,
        query: String,
        limit: Int = 8,
        allowVariants: Boolean = false
    ): List<MusicTrack> {
        val clean = stripToAscii(query).replace("\"", " ").trim()
        if (clean.isBlank()) return emptyList()
        val lucene = "mediatype:audio AND ($clean)"
        val encoded = URLEncoder.encode(lucene, "UTF-8")
        val url = "https://archive.org/advancedsearch.php?q=$encoded&fl[]=identifier,title,creator&output=json&rows=$limit"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", JIOSAAVN_WEB_UA)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList()
                else parseArchiveOrgSearchResponse(resp.body?.string().orEmpty(), allowVariants).take(limit)
            }
        }.onFailure { e ->
            Log.w(PROVIDERS_TAG, "Archive.org search failed for $query", e)
        }.getOrDefault(emptyList())
    }

    fun parseArchiveOrgSearchResponse(jsonBody: String, allowVariants: Boolean = false): List<MusicTrack> {
        if (jsonBody.isBlank()) return emptyList()
        val out = mutableListOf<MusicTrack>()
        runCatching {
            val docs = JSONObject(jsonBody)
                .optJSONObject("response")
                ?.optJSONArray("docs")
                ?: return emptyList()
            for (i in 0 until docs.length()) {
                val item = docs.optJSONObject(i) ?: continue
                val identifier = item.optString("identifier", "").trim()
                val title = item.optString("title", "").trim()
                if (identifier.isBlank() || title.isBlank()) continue
                val rawCreator = item.opt("creator")
                val creator = when (rawCreator) {
                    is JSONArray -> (0 until rawCreator.length()).mapNotNull { rawCreator.optString(it).takeIf(String::isNotBlank) }.joinToString(", ")
                    else -> item.optString("creator", "")
                }.trim().ifBlank { "Internet Archive" }

                if (!allowVariants && OnlineMusicRepository.isLikelyNonOriginalVariant("$title $creator")) {
                    continue
                }
                out.add(
                    MusicTrack(
                        id = "ia_$identifier",
                        title = title,
                        artist = creator,
                        album = "Internet Archive",
                        durationMs = 0L,
                        artworkUrl = "https://archive.org/services/img/$identifier",
                        streamUrl = "",
                        genre = "Archive",
                        audioSpec = "Archive · Full Audio",
                        isHiRes = false
                    )
                )
            }
        }
        return out
    }

    fun resolveArchiveOrgStreamInfo(
        http: OkHttpClient,
        identifier: String,
        targetTitle: String = "",
        expectedDurationMs: Long = 0L
    ): Pair<String, Long>? {
        val cleanId = identifier.removePrefix("ia_").trim()
        if (cleanId.isBlank()) return null
        return runCatching {
            val req = Request.Builder()
                .url("https://archive.org/metadata/$cleanId/files")
                .header("User-Agent", JIOSAAVN_WEB_UA)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseArchiveOrgFilesResponse(
                    jsonBody = resp.body?.string().orEmpty(),
                    identifier = cleanId,
                    targetTitle = targetTitle,
                    expectedDurationMs = expectedDurationMs
                )
            }
        }.getOrNull()
    }

    fun parseArchiveOrgFilesResponse(
        jsonBody: String,
        identifier: String,
        targetTitle: String = "",
        expectedDurationMs: Long = 0L
    ): Pair<String, Long>? {
        if (jsonBody.isBlank() || identifier.isBlank()) return null
        val normTarget = normalizeLoose(targetTitle)
        var bestScore = Int.MIN_VALUE
        var bestPair: Pair<String, Long>? = null
        runCatching {
            val files = JSONObject(jsonBody).optJSONArray("result") ?: return null
            for (i in 0 until files.length()) {
                val f = files.optJSONObject(i) ?: continue
                val name = f.optString("name", "").trim()
                val lower = name.lowercase()
                val extScore = when {
                    lower.endsWith(".m4a") -> 20
                    lower.endsWith(".mp3") -> 18
                    lower.endsWith(".ogg") -> 12
                    lower.endsWith(".flac") -> 14
                    else -> continue
                }
                if (lower.contains("_sample") || lower.contains("preview") || lower.endsWith("_64kb.mp3")) continue
                val sizeBytes = f.optString("size", "0").toLongOrNull() ?: f.optLong("size", 0L)
                if (sizeBytes in 1L..519_999L) continue
                val lengthSec = f.optString("length", "0").toDoubleOrNull() ?: f.optDouble("length", 0.0)
                if (lengthSec > 0.0 && lengthSec < 60.0) continue
                if (lengthSec > 720.0) continue // avoid 1-hour mixes / podcasts

                val durMs = if (lengthSec > 0.0) (lengthSec * 1000.0).toLong() else 0L
                if (expectedDurationMs > 30_000L && durMs > 0L && abs(durMs - expectedDurationMs) > 45_000L) {
                    continue
                }
                var score = extScore
                val normFile = normalizeLoose(name.substringBeforeLast('.'))
                if (normTarget.isNotBlank() && normFile.contains(normTarget)) score += 30
                if (expectedDurationMs > 30_000L && durMs > 0L) {
                    val diffSec = abs(durMs - expectedDurationMs) / 1000L
                    score += (20 - diffSec.toInt()).coerceAtLeast(0)
                }
                if (score > bestScore) {
                    val encodedPath = name.split("/").joinToString("/") { seg ->
                        URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
                    }
                    bestScore = score
                    bestPair = "https://archive.org/download/$identifier/$encodedPath" to durMs
                }
            }
        }
        return bestPair
    }

    fun findArchiveOrgBestMatch(
        http: OkHttpClient,
        title: String,
        artist: String,
        expectedDurationMs: Long
    ): MusicTrack? {
        val cleanTitle = stripToAscii(stripParenMeta(title).ifBlank { title })
        val firstArtist = stripToAscii(artist.split(",", "&", "feat.", "ft.").firstOrNull()?.trim().orEmpty())
        val allowVariants = OnlineMusicRepository.isLikelyNonOriginalVariant("$title $firstArtist")
        val hits = searchArchiveOrgAudio(http, "$cleanTitle $firstArtist".trim(), limit = 8, allowVariants = allowVariants)
            .ifEmpty {
                if (firstArtist.isNotBlank()) searchArchiveOrgAudio(http, cleanTitle, limit = 8, allowVariants = allowVariants)
                else emptyList()
            }
        val normTitle = normalizeLoose(title)
        val artistTokens = splitArtistTokens(artist)
        val matched = hits.filter { cand ->
            val ct = normalizeLoose(cand.title)
            val ca = normalizeLoose(cand.artist)
            val titleOk = normTitle.isBlank() || ct.contains(normTitle) || normTitle.contains(ct)
            val artistOk = artistTokens.isEmpty() || artistTokens.any { tok -> ca.contains(tok) || ct.contains(tok) }
            titleOk && artistOk
        }.take(3)

        for (cand in matched) {
            val resolved = resolveArchiveOrgStreamInfo(
                http = http,
                identifier = cand.id,
                targetTitle = title,
                expectedDurationMs = expectedDurationMs
            ) ?: continue
            val (streamUrl, durMs) = resolved
            if (verifyPlayableStreamUrl(http, streamUrl, minTotalBytes = 520_000L)) {
                return cand.copy(
                    streamUrl = streamUrl,
                    durationMs = if (durMs > 0L) durMs else cand.durationMs
                )
            }
        }
        return null
    }

    private fun decodeKuwoText(raw: String): String = decodeHtmlEntities(
        raw.replace("&nbsp;", " ")
            .replace("\\u0026", ", ")
            .replace("\\\\u0026", ", ")
            .replace("###", ", ")
    )

    private fun splitArtistTokens(artist: String): List<String> =
        artist.split(",", "&", "feat.", "ft.", " x ", "×")
            .map { normalizeLoose(it) }
            .filter { it.length >= 2 }

    private fun stripParenMeta(raw: String): String = raw
        .replace(Regex("""\s*[\(\[][^)\]]*?(remaster|deluxe|explicit|version|edit|feat\.?|ft\.?|featuring\s|with\s|from\s|audio|official|lyric)[^)\]]*?[\)\]]""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun stripToAscii(raw: String): String {
        val compat = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return Normalizer.normalize(compat, Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
    }

    private fun normalizeLoose(raw: String): String {
        val stripped = stripToAscii(raw)
        return stripped.lowercase()
            .replace(Regex("""\s*[\(\[][^)\]]*[\)\]]"""), " ")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun decodeHtmlEntities(raw: String): String = raw
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .trim()
}

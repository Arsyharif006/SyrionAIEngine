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

    private val tidalHosts = listOf(
        "https://singapore-1.monochrome.tf",
        "https://api.monochrome.tf",
        "https://frankfurt-1.monochrome.tf",
        "https://ohio-1.monochrome.tf",
        "https://triton.squid.wtf",
        "https://tidal.qqdl.site"
    )

    @Volatile
    private var preferredTidalHost: String = tidalHosts.first()

    @Volatile
    private var preferredTidalCheckedAtMs: Long = 0L

    fun decryptJioSaavnMediaUrl(encryptedUrl: String?): String? {
        if (encryptedUrl.isNullOrBlank()) return null
        return runCatching {
            val decoded = Base64.decode(encryptedUrl.trim(), Base64.DEFAULT)
            val keySpec = SecretKeySpec(JIOSAAVN_DES_KEY.toByteArray(Charsets.UTF_8), "DES")
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            val plain = String(cipher.doFinal(decoded), Charsets.UTF_8).trim()
            if (!plain.startsWith("http", ignoreCase = true)) return null
            plain
                .replace("_96.mp4", "_320.mp4")
                .replace("_160.mp4", "_320.mp4")
                .replace("http://", "https://")
        }.getOrNull()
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
                val streamUrl = decryptJioSaavnMediaUrl(encryptedUrl).orEmpty()
                if (streamUrl.isBlank()) continue

                val album = decodeHtmlEntities(
                    more?.optString("album", "").orEmpty().ifBlank { item.optString("album", "") }
                )
                val artworkUrl = item.optString("image", "")
                    .replace("150x150", "500x500")
                    .replace("50x50", "500x500")
                    .replace("http://", "https://")
                val is320 = more?.optString("320kbps", "") == "true" || streamUrl.contains("_320.")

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
                        isHiRes = true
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
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val orderedHosts = buildOrderedTidalHosts()
        for (host in orderedHosts.take(2)) {
            val hits = runCatching {
                val req = Request.Builder()
                    .url("$host/search/?s=$encoded&limit=$limit")
                    .header("User-Agent", JIOSAAVN_WEB_UA)
                    .header("Accept", "application/json")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) emptyList()
                    else parseTidalSearchResults(resp.body?.string().orEmpty(), allowVariants).take(limit)
                }
            }.getOrDefault(emptyList())
            if (hits.isNotEmpty()) {
                preferredTidalHost = host
                preferredTidalCheckedAtMs = System.currentTimeMillis()
                return hits
            }
        }
        return emptyList()
    }

    suspend fun findTidalHiFiMatch(
        http: OkHttpClient,
        title: String,
        artist: String,
        expectedDurationMs: Long
    ): MusicTrack? {
        val firstArtist = artist.split(",").firstOrNull()?.trim().orEmpty()
        val allowVariants = OnlineMusicRepository.isLikelyNonOriginalVariant("$title $firstArtist")
        val candidates = searchTidalHiFi(http, "$title $firstArtist".trim(), limit = 6, allowVariants = allowVariants)
        if (candidates.isEmpty()) return null

        val normTitle = title.lowercase().replace(Regex("""\(.*?\)"""), "").trim()
        val normArtist = firstArtist.lowercase()
        val best = candidates
            .filter { cand ->
                val ct = cand.title.lowercase()
                val ca = cand.artist.lowercase()
                val titleOk = normTitle.isBlank() || ct.contains(normTitle) || normTitle.contains(ct)
                val artistOk = normArtist.isBlank() || ca.contains(normArtist) || normArtist.contains(ca)
                val durOk = expectedDurationMs <= 30_000L || abs(cand.durationMs - expectedDurationMs) <= 22_000L
                titleOk && artistOk && durOk
            }
            .firstOrNull() ?: return null

        val tidalId = best.id.removePrefix("td_")
        val streamUrl = resolveTidalStreamUrl(http, tidalId) ?: return null
        return best.copy(streamUrl = streamUrl)
    }

    suspend fun resolveTidalStreamUrl(http: OkHttpClient, tidalTrackId: String): String? {
        if (tidalTrackId.isBlank()) return null
        val orderedHosts = buildOrderedTidalHosts()
        return raceNonNullString(4_500L, orderedHosts.take(3).map { host ->
            suspend {
                fetchTidalTrackFromHost(http, host, tidalTrackId, "HIGH")
                    ?: fetchTidalTrackFromHost(http, host, tidalTrackId, "LOSSLESS")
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
                parseTidalTrackManifest(resp.body?.string().orEmpty())?.also {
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
        val firstArtist = artist.split(",").firstOrNull()?.trim().orEmpty()
        val allowVariants = OnlineMusicRepository.isLikelyNonOriginalVariant("$title $firstArtist")
        val hits = searchAudiusTracks(http, "$title $firstArtist".trim(), limit = 6, allowVariants = allowVariants)
        val normTitle = title.lowercase().replace(Regex("""\(.*?\)"""), "").trim()
        val normArtist = firstArtist.lowercase()
        return hits.firstOrNull { cand ->
            val ct = cand.title.lowercase()
            val ca = cand.artist.lowercase()
            val titleOk = normTitle.isBlank() || ct.contains(normTitle) || normTitle.contains(ct)
            val artistOk = normArtist.isBlank() || ca.contains(normArtist) || normArtist.contains(ca)
            val durOk = expectedDurationMs <= 30_000L || abs(cand.durationMs - expectedDurationMs) <= 22_000L
            titleOk && artistOk && durOk
        }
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
        return if (now - preferredTidalCheckedAtMs < 15 * 60_000L) {
            listOf(preferredTidalHost) + tidalHosts.filter { it != preferredTidalHost }
        } else {
            tidalHosts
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

    private fun decodeHtmlEntities(raw: String): String = raw
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .trim()
}

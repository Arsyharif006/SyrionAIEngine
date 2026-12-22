package com.example.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.example.model.LyricLine
import com.example.model.MusicPlaylist
import com.example.model.MusicTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "OnlineMusicRepo"
private const val SPOTIFY_EMBED_BOOTSTRAP_URL =
    "https://open.spotify.com/embed/track/4cOdK2wGLETKBW3PvgPWqT"
private const val SPOTIFY_PATHFINDER_URL =
    "https://api-partner.spotify.com/pathfinder/v2/query"
private const val SPOTIFY_SEARCH_DESKTOP_SHA256 =
    "fcad5a3e0d5af727fb76966f06971c19cfa2275e6ff7671196753e008611873c"
private const val SPOTIFY_CHARTS_URL =
    "https://charts-spotify-com-service.spotify.com/public/v0/charts"
private const val YTM_SEARCH_URL =
    "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
private const val YTM_SONGS_FILTER_PARAMS = "EgWKAQIIAWoMEAMQBBAJEAoQBRAV"
private const val OPENSPOT_CONFIG_URL =
    "https://raw.githubusercontent.com/BlackHatDevX/openspot-config/refs/heads/main/ytmusicextraapi.json"
private const val BILIBILI_ORIGIN = "https://www.bilibili.com/"
private const val BILIBILI_SPI_URL = "https://api.bilibili.com/x/frontend/finger/spi"
private const val BILIBILI_SEARCH_URL = "https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword="
private const val SOUNDCLOUD_HOME_URL = "https://soundcloud.com"
private const val DESKTOP_WEB_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

class OnlineMusicRepository(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedSpotifyToken: String = ""
    @Volatile
    private var spotifyTokenFetchedAtMs: Long = 0L

    @Volatile
    private var cachedOpenspotApis: List<String> = emptyList()
    @Volatile
    private var openspotFetchedAtMs: Long = 0L

    @Volatile
    private var cachedBilibiliCookie: String = ""
    @Volatile
    private var bilibiliCookieFetchedAtMs: Long = 0L

    @Volatile
    private var cachedSoundCloudClientId: String = ""
    @Volatile
    private var soundCloudClientIdFetchedAtMs: Long = 0L

    private val legacyLibraryFile: File get() = File(context.filesDir, "music_library_v1.json")
    private val libraryFile: File get() = File(context.filesDir, "music_library_v2.json")

    private val _libraryTracks = MutableStateFlow<List<MusicTrack>>(emptyList())
    val libraryTracks: StateFlow<List<MusicTrack>> = _libraryTracks.asStateFlow()

    private val _playlists = MutableStateFlow<List<MusicPlaylist>>(emptyList())
    val playlists: StateFlow<List<MusicPlaylist>> = _playlists.asStateFlow()

    init {
        loadOrSeedLibrary()
    }

    private fun seedTracks(): List<MusicTrack> = emptyList()

    private fun loadOrSeedLibrary() {
        if (!libraryFile.exists()) {
            // Migrate only user-added, liked, or local tracks from v1 (drop default unadded seed_ items)
            if (legacyLibraryFile.exists()) {
                val migrated = parsePersistedLibrary(legacyLibraryFile, dropUnaddedSeedTracks = true)
                _libraryTracks.value = migrated.first
                _playlists.value = migrated.second.filter { pl -> pl.trackIds.any { id -> migrated.first.any { it.id == id } } }
            } else {
                _libraryTracks.value = emptyList()
                _playlists.value = emptyList()
            }
            saveLibrarySync()
            return
        }
        val (tracks, pls) = parsePersistedLibrary(libraryFile, dropUnaddedSeedTracks = false)
        _libraryTracks.value = tracks
        _playlists.value = pls
    }

    private fun parsePersistedLibrary(
        file: File,
        dropUnaddedSeedTracks: Boolean
    ): Pair<List<MusicTrack>, List<MusicPlaylist>> {
        return try {
            val root = JSONObject(file.readText())
            val tracksArr = root.optJSONArray("tracks") ?: JSONArray()
            val loaded = mutableListOf<MusicTrack>()
            for (i in 0 until tracksArr.length()) {
                val obj = tracksArr.getJSONObject(i)
                val trackId = obj.getString("id")
                val isLiked = obj.optBoolean("isLiked", false)
                if ((trackId.startsWith("saavn_") || trackId.startsWith("audius_")) && !isLiked) {
                    continue
                }
                val rawLocal = obj.optString("localPath").takeIf { it.isNotBlank() }
                if (dropUnaddedSeedTracks && trackId.startsWith("seed_") && !isLiked && rawLocal == null) {
                    continue
                }
                val lyricsArr = obj.optJSONArray("syncedLyrics") ?: JSONArray()
                val lyrics = mutableListOf<LyricLine>()
                for (j in 0 until lyricsArr.length()) {
                    val l = lyricsArr.getJSONObject(j)
                    lyrics.add(LyricLine(l.getLong("timeMs"), l.getString("text")))
                }
                val rawStream = obj.optString("streamUrl", "")
                val expectedDurationMs = obj.optLong("durationMs", 200_000L)
                val isLegacyNonOriginalStream =
                    rawStream.contains("saavncdn", true) || rawStream.contains("audius.co", true)
                val cleanLocal = rawLocal?.takeIf { path ->
                    if (isLegacyNonOriginalStream) return@takeIf false
                    if (path.startsWith("content://")) return@takeIf true
                    val f = File(path)
                    f.exists() && isCachedAudioValid(f, expectedDurationMs, rawStream)
                }
                val cleanStream = if (isExpiredStreamUrl(rawStream) || isLegacyNonOriginalStream || (cleanLocal == null && isShortPreviewUrl(rawStream))) {
                    ""
                } else {
                    rawStream
                }
                loaded.add(
                    MusicTrack(
                        id = trackId,
                        title = obj.getString("title"),
                        artist = obj.getString("artist"),
                        album = obj.optString("album", ""),
                        durationMs = expectedDurationMs,
                        artworkUrl = obj.optString("artworkUrl", ""),
                        streamUrl = cleanStream,
                        localPath = cleanLocal,
                        isLiked = isLiked,
                        genre = obj.optString("genre", "Pop"),
                        audioSpec = obj.optString("audioSpec", "Spotify Studio · HQ"),
                        isHiRes = obj.optBoolean("isHiRes", true),
                        syncedLyrics = lyrics,
                        plainLyrics = obj.optString("plainLyrics", "")
                    )
                )
            }
            val plArr = root.optJSONArray("playlists") ?: JSONArray()
            val pls = mutableListOf<MusicPlaylist>()
            for (i in 0 until plArr.length()) {
                val p = plArr.getJSONObject(i)
                val ids = p.optJSONArray("trackIds") ?: JSONArray()
                val idList = (0 until ids.length()).map { ids.getString(it) }
                pls.add(MusicPlaylist(p.getString("id"), p.getString("name"), idList))
            }
            loaded to pls
        } catch (_: Exception) {
            emptyList<MusicTrack>() to emptyList()
        }
    }

    private fun saveLibrarySync() {
        try {
            val root = JSONObject()
            val tracksArr = JSONArray()
            _libraryTracks.value.forEach { t ->
                val lArr = JSONArray()
                t.syncedLyrics.forEach { line ->
                    lArr.put(JSONObject().apply {
                        put("timeMs", line.timeMs)
                        put("text", line.text)
                    })
                }
                tracksArr.put(JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("artist", t.artist)
                    put("album", t.album)
                    put("durationMs", t.durationMs)
                    put("artworkUrl", t.artworkUrl)
                    put("streamUrl", t.streamUrl)
                    put("localPath", t.localPath ?: "")
                    put("isLiked", t.isLiked)
                    put("genre", t.genre)
                    put("audioSpec", t.audioSpec)
                    put("isHiRes", t.isHiRes)
                    put("syncedLyrics", lArr)
                    put("plainLyrics", t.plainLyrics)
                })
            }
            val plArr = JSONArray()
            _playlists.value.forEach { p ->
                plArr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("trackIds", JSONArray(p.trackIds))
                })
            }
            root.put("tracks", tracksArr)
            root.put("playlists", plArr)
            libraryFile.writeText(root.toString())
        } catch (_: Exception) {
        }
    }

    private val streamCacheDir: File
        get() = File(context.cacheDir, "stream_cache_v2").apply { if (!exists()) mkdirs() }

    private fun isExpiredStreamUrl(url: String): Boolean {
        if (url.isBlank()) return false
        if (url.contains("googlevideo.com", ignoreCase = true)) {
            val exp = Regex("""[?&]expire=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (exp != null && exp < (System.currentTimeMillis() / 1000L) + 120L) {
                return true
            }
        }
        return false
    }

    private fun isShortPreviewUrl(url: String): Boolean {
        return url.isBlank() ||
            isExpiredStreamUrl(url) ||
            url.contains("itunes.apple.com", ignoreCase = true) ||
            url.contains("dzcdn.net", ignoreCase = true) ||
            url.contains("p.scdn.co/mp3-preview", ignoreCase = true) ||
            url.contains("cdns-preview", ignoreCase = true)
    }

    private fun readLocalAudioDurationMs(file: File): Long {
        if (!file.exists() || file.length() < 8_192L) return 0L
        return runCatching {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(file.absolutePath)
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                mmr.release()
            }
        }.getOrDefault(0L)
    }

    private fun isCachedAudioValid(file: File, expectedDurationMs: Long, sourceUrl: String = ""): Boolean {
        if (!file.exists() || file.length() < 32_768L) return false
        val actualDur = readLocalAudioDurationMs(file)
        if (actualDur <= 0L) return false
        // Reject old 30s preview caches whenever the track is expected to be full-length (> 85s)
        if (expectedDurationMs >= 85_000L && actualDur < 55_000L && !isShortPreviewUrl(sourceUrl)) {
            return false
        }
        return true
    }

    suspend fun hydrateUnresolvedLibraryTracks() = withContext(Dispatchers.IO) {
        val current = _libraryTracks.value
        val toHydrate = current.filter {
            it.localPath == null && it.artworkUrl.isBlank()
        }.take(12)
        if (toHydrate.isEmpty()) return@withContext

        coroutineScope {
            val updatedMap = toHydrate.map { track ->
                async {
                    val query = "${track.title} ${track.artist}".trim()
                    val found = searchSpotifyPathfinder(query, limit = 3).firstOrNull()
                        ?: searchYoutubeMusicOfficialSongs(query, limit = 2).firstOrNull()
                        ?: searchItunes(query, limit = 1).firstOrNull()
                    if (found != null) {
                        track.id to track.copy(
                            artworkUrl = track.artworkUrl.ifBlank { found.artworkUrl },
                            durationMs = if (track.durationMs <= 0L) found.durationMs else track.durationMs,
                            audioSpec = if (found.audioSpec.isNotBlank()) found.audioSpec else track.audioSpec
                        )
                    } else null
                }
            }.awaitAll().filterNotNull().toMap()

            if (updatedMap.isNotEmpty()) {
                _libraryTracks.value = _libraryTracks.value.map { updatedMap[it.id] ?: it }
                saveLibrarySync()
            }
        }
    }

    suspend fun resolvePlayableTrack(track: MusicTrack): MusicTrack = withContext(Dispatchers.IO) {
        var resolved = track
        val needsResolve = resolved.localPath == null &&
            (resolved.streamUrl.isBlank() || isShortPreviewUrl(resolved.streamUrl) || isExpiredStreamUrl(resolved.streamUrl))
        if (needsResolve) {
            // Tier 1: YouTube InnerTube / Piped / Invidious (works directly on residential Android IPs)
            val ytFullMatch = if (resolved.id.startsWith("ytm_")) {
                val vid = resolved.id.removePrefix("ytm_")
                resolveYoutubeAudioStream(vid)?.let { stream ->
                    resolved.copy(streamUrl = stream, audioSpec = "YouTube Music · Full Audio")
                }
            } else {
                findBestFullTrackMatch(resolved.title, resolved.artist, resolved.durationMs)
            }

            // Tier 2: Bilibili Studio Audio (works cleanly even from cloud/emulator IPs, matched by duration & title)
            val biliFullMatch = ytFullMatch ?: findBilibiliFullMatch(resolved.title, resolved.artist, resolved.durationMs)

            // Tier 3: SoundCloud Full-Length HLS stream (non-remix, duration-matched ALLOW policy)
            val scFullMatch = biliFullMatch ?: findSoundCloudFullMatch(resolved.title, resolved.artist, resolved.durationMs)

            // Tier 4: Last-resort 30s preview ONLY if all full-length sources are unavailable
            val fallback = scFullMatch
                ?: if (resolved.id.startsWith("sp_")) {
                    fetchSpotifyEmbedPreview(resolved.id.removePrefix("sp_"))?.let { prev ->
                        resolved.copy(streamUrl = prev, audioSpec = "Spotify · Preview 30s")
                    }
                } else {
                    null
                }
                ?: searchItunes("${resolved.title} ${resolved.artist}", limit = 1).firstOrNull()
                    ?.copy(audioSpec = "iTunes · Preview 30s")
                ?: searchDeezer("${resolved.title} ${resolved.artist}", limit = 1).firstOrNull()
                    ?.copy(audioSpec = "Deezer · Preview 30s")

            if (fallback != null && fallback.streamUrl.isNotBlank()) {
                resolved = resolved.copy(
                    artworkUrl = resolved.artworkUrl.ifBlank { fallback.artworkUrl },
                    streamUrl = fallback.streamUrl,
                    durationMs = if (resolved.durationMs <= 0L) fallback.durationMs else resolved.durationMs,
                    audioSpec = fallback.audioSpec.ifBlank { resolved.audioSpec }
                )
            }
        }
        if (resolved.syncedLyrics.isEmpty()) {
            val lyrics = fetchLyricsFromLrclib(resolved.title, resolved.artist)
            if (lyrics.first.isNotEmpty() || lyrics.second.isNotBlank()) {
                resolved = resolved.copy(
                    syncedLyrics = lyrics.first,
                    plainLyrics = lyrics.second
                )
            }
        }
        if (_libraryTracks.value.any { it.id == resolved.id }) {
            _libraryTracks.value = _libraryTracks.value.map { if (it.id == resolved.id) resolved else it }
            saveLibrarySync()
        }
        resolved
    }

    /**
     * Downloads and validates full-length audio through OkHttp (handling custom Referer/Cookies,
     * TLS, redirects, and SoundCloud HLS concatenation) into local cache so MediaPlayer never
     * fails with error (1, -2147483648) and never serves stale 30-second previews.
     */
    suspend fun cacheStreamLocallyOrFallback(
        track: MusicTrack,
        forceRefresh: Boolean = false
    ): MusicTrack? = withContext(Dispatchers.IO) {
        val existingLocal = track.localPath
        if (!forceRefresh && !existingLocal.isNullOrBlank()) {
            if (existingLocal.startsWith("content://")) return@withContext track
            val f = File(existingLocal)
            if (isCachedAudioValid(f, track.durationMs, track.streamUrl)) return@withContext track
        }

        val cacheKey = track.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val cachedFile = File(streamCacheDir, "$cacheKey.m4a")
        if (!forceRefresh && isCachedAudioValid(cachedFile, track.durationMs, track.streamUrl)) {
            return@withContext track.copy(localPath = cachedFile.absolutePath)
        } else if (cachedFile.exists()) {
            cachedFile.delete()
        }

        val candidates = mutableListOf<MusicTrack>()
        if (!forceRefresh &&
            track.streamUrl.isNotBlank() &&
            !isShortPreviewUrl(track.streamUrl) &&
            !isExpiredStreamUrl(track.streamUrl)
        ) {
            candidates += track
        }

        val q = "${track.title} ${track.artist}".trim()
        // Tier 1: YouTube InnerTube / Mirrors
        if (track.id.startsWith("ytm_")) {
            resolveYoutubeAudioStream(track.id.removePrefix("ytm_"))?.let { u ->
                candidates += track.copy(streamUrl = u, audioSpec = "YouTube Music · Full Audio")
            }
        }
        candidates += searchYoutubeMusicFull(track.title, track.artist, track.durationMs, limit = 2)

        // Tier 2: Bilibili Studio Audio (verified full-length progressive MP4 & DASH audio)
        candidates += findBilibiliCandidates(track.title, track.artist, track.durationMs, limit = 3)

        // Tier 3: SoundCloud Full-Length HLS
        candidates += findSoundCloudCandidates(track.title, track.artist, track.durationMs, limit = 2)

        // Tier 4: 30s Preview ONLY as last resort if all full-length providers failed
        if (candidates.none { !isShortPreviewUrl(it.streamUrl) }) {
            if (track.id.startsWith("sp_")) {
                fetchSpotifyEmbedPreview(track.id.removePrefix("sp_"))?.let { prev ->
                    candidates += track.copy(streamUrl = prev, audioSpec = "Spotify · Preview 30s")
                }
            }
            candidates += searchItunes(q, limit = 1).map { it.copy(audioSpec = "iTunes · Preview 30s") }
            candidates += searchDeezer(q, limit = 1).map { it.copy(audioSpec = "Deezer · Preview 30s") }
        }

        for (candidate in candidates.distinctBy { it.streamUrl }) {
            val url = candidate.streamUrl
            if (url.isBlank() || isExpiredStreamUrl(url)) continue
            val isFullExpected = !isShortPreviewUrl(url) && track.durationMs >= 85_000L
            val ok = downloadAudioToCache(
                url = url,
                target = cachedFile,
                requireFullLength = isFullExpected
            )
            if (ok) {
                trimStreamCache()
                val localDur = readLocalAudioDurationMs(cachedFile)
                val finalSpec = if (localDur in 1L..55_000L && track.durationMs >= 85_000L) {
                    "Preview · 30s"
                } else {
                    candidate.audioSpec.ifBlank { track.audioSpec }
                }
                val updated = track.copy(
                    artworkUrl = track.artworkUrl.ifBlank { candidate.artworkUrl },
                    streamUrl = url,
                    localPath = cachedFile.absolutePath,
                    durationMs = if (localDur > 0L) localDur else if (track.durationMs <= 0L) candidate.durationMs else track.durationMs,
                    audioSpec = finalSpec
                )
                if (_libraryTracks.value.any { it.id == updated.id }) {
                    _libraryTracks.value = _libraryTracks.value.map { if (it.id == updated.id) updated else it }
                    saveLibrarySync()
                }
                return@withContext updated
            }
        }
        null
    }

    private fun downloadAudioToCache(
        url: String,
        target: File,
        requireFullLength: Boolean = false
    ): Boolean {
        return try {
            if (url.startsWith("sc_hls://")) {
                return downloadSoundCloudHlsToCache(url, target, requireFullLength)
            }
            if (url.startsWith("bili_full://")) {
                val bvid = url.removePrefix("bili_full://").substringBefore("?")
                val streamUrls = resolveBilibiliPlayableUrls(bvid)
                for (directUrl in streamUrls) {
                    if (downloadSingleHttpToCache(directUrl, target, requireFullLength, referer = BILIBILI_ORIGIN, cookie = cachedBilibiliCookie)) {
                        return true
                    }
                }
                return false
            }
            val referer = if (url.contains("bilivideo.", true) || url.contains("akamaized.net", true)) {
                BILIBILI_ORIGIN
            } else {
                null
            }
            downloadSingleHttpToCache(url, target, requireFullLength, referer = referer)
        } catch (e: Exception) {
            Log.w(TAG, "Stream cache download failed for $url", e)
            false
        }
    }

    private fun downloadSingleHttpToCache(
        url: String,
        target: File,
        requireFullLength: Boolean,
        referer: String? = null,
        cookie: String? = null
    ): Boolean {
        return try {
            val ua = if (url.contains("googlevideo.com", ignoreCase = true)) {
                "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            } else {
                DESKTOP_WEB_UA
            }
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Accept", "*/*")
            if (!referer.isNullOrBlank()) reqBuilder.header("Referer", referer)
            if (!cookie.isNullOrBlank()) reqBuilder.header("Cookie", cookie)

            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val cType = resp.header("Content-Type").orEmpty()
                if (cType.contains("text/html", true) || cType.contains("application/json", true)) {
                    return false
                }
                val body = resp.body ?: return false
                val temp = File(target.parentFile, "${target.name}.tmp")
                body.byteStream().use { input ->
                    temp.outputStream().use { out ->
                        input.copyTo(out)
                    }
                }
                if (temp.exists() && temp.length() > 32_768L) {
                    val durMs = readLocalAudioDurationMs(temp)
                    if (durMs <= 0L) {
                        temp.delete()
                        return false
                    }
                    if (requireFullLength && durMs < 55_000L) {
                        temp.delete()
                        return false
                    }
                    if (target.exists()) target.delete()
                    temp.renameTo(target)
                    true
                } else {
                    temp.delete()
                    false
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "HTTP audio download failed for $url", e)
            false
        }
    }

    private fun downloadSoundCloudHlsToCache(
        scSchemeUrl: String,
        target: File,
        requireFullLength: Boolean
    ): Boolean {
        return try {
            val encodedTranscodingUrl = scSchemeUrl.substringAfter("u=", "")
            val transcodingUrl = java.net.URLDecoder.decode(encodedTranscodingUrl, "UTF-8")
            if (!transcodingUrl.startsWith("http")) return false
            val cid = ensureSoundCloudClientId()
            if (cid.isBlank()) return false

            val sep = if ('?' in transcodingUrl) '&' else '?'
            val trReq = Request.Builder()
                .url("$transcodingUrl${sep}client_id=$cid")
                .header("User-Agent", DESKTOP_WEB_UA)
                .build()
            val m3u8Url = client.newCall(trReq).execute().use { resp ->
                if (!resp.isSuccessful) return false
                JSONObject(resp.body?.string().orEmpty()).optString("url", "")
            }
            if (!m3u8Url.startsWith("http")) return false

            val m3u8Text = client.newCall(
                Request.Builder().url(m3u8Url).header("User-Agent", DESKTOP_WEB_UA).build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return false
                resp.body?.string().orEmpty()
            }
            val segments = m3u8Text.lines()
                .map { it.trim() }
                .filter { it.startsWith("http") }
            if (segments.isEmpty()) return false

            val temp = File(target.parentFile, "${target.name}.tmp")
            temp.outputStream().use { out ->
                for (segUrl in segments) {
                    val segReq = Request.Builder().url(segUrl).header("User-Agent", DESKTOP_WEB_UA).build()
                    client.newCall(segReq).execute().use { segResp ->
                        if (!segResp.isSuccessful) {
                            temp.delete()
                            return false
                        }
                        segResp.body?.byteStream()?.use { it.copyTo(out) }
                    }
                }
            }
            if (temp.exists() && temp.length() > 32_768L) {
                val durMs = readLocalAudioDurationMs(temp)
                if (durMs <= 0L || (requireFullLength && durMs < 55_000L)) {
                    temp.delete()
                    return false
                }
                if (target.exists()) target.delete()
                temp.renameTo(target)
                true
            } else {
                temp.delete()
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "SoundCloud HLS download failed", e)
            false
        }
    }

    private fun trimStreamCache() {
        runCatching {
            val files = streamCacheDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
            if (files.size > 14) {
                files.drop(14).forEach { it.delete() }
            }
        }
    }

    private fun findBestFullTrackMatch(title: String, artist: String, expectedDurationMs: Long): MusicTrack? {
        return searchYoutubeMusicFull(title, artist, expectedDurationMs, limit = 4)
            .firstOrNull { it.streamUrl.isNotBlank() }
    }

    fun toggleLike(trackId: String) {
        _libraryTracks.value = _libraryTracks.value.map {
            if (it.id == trackId) it.copy(isLiked = !it.isLiked) else it
        }
        saveLibrarySync()
    }

    fun toggleLikeOrAddTrack(track: MusicTrack): MusicTrack {
        val existing = _libraryTracks.value.find { it.id == track.id }
        val updated = if (existing != null) {
            existing.copy(isLiked = !existing.isLiked)
        } else {
            track.copy(isLiked = true)
        }
        _libraryTracks.value = if (existing != null) {
            _libraryTracks.value.map { if (it.id == updated.id) updated else it }
        } else {
            listOf(updated) + _libraryTracks.value
        }
        saveLibrarySync()
        return updated
    }

    fun addOrUpdateTrack(track: MusicTrack) {
        val exists = _libraryTracks.value.any { it.id == track.id }
        _libraryTracks.value = if (exists) {
            _libraryTracks.value.map { if (it.id == track.id) track else it }
        } else {
            listOf(track) + _libraryTracks.value
        }
        saveLibrarySync()
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        val newPl = MusicPlaylist(
            id = "pl_${System.currentTimeMillis()}",
            name = name.trim(),
            trackIds = emptyList()
        )
        _playlists.value = _playlists.value + newPl
        saveLibrarySync()
    }

    fun toggleTrackInPlaylist(playlistId: String, trackId: String) {
        _playlists.value = _playlists.value.map { pl ->
            if (pl.id != playlistId) pl
            else {
                val updatedIds = if (trackId in pl.trackIds) {
                    pl.trackIds - trackId
                } else {
                    pl.trackIds + trackId
                }
                pl.copy(trackIds = updatedIds)
            }
        }
        saveLibrarySync()
    }

    suspend fun importLocalAudioUris(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        var addedCount = 0
        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            var title = ""
            var artist = "Lagu Lokal"
            var album = ""
            var durationMs = 180_000L

            runCatching {
                val mmr = MediaMetadataRetriever()
                mmr.setDataSource(context, uri)
                title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().trim()
                artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty().trim()
                    .ifBlank { "Lagu Lokal" }
                album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty().trim()
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.takeIf { it > 0L } ?: 180_000L
                mmr.release()
            }

            if (title.isBlank()) {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                title = cursor.getString(idx).orEmpty().substringBeforeLast(".")
                            }
                        }
                    }
            }
            if (title.isBlank()) title = "Audio ${System.currentTimeMillis() % 10000}"

            val uriStr = uri.toString()
            val id = "local_${uriStr.hashCode()}"
            val lyrics = fetchLyricsFromLrclib(title, artist)
            val art = searchSpotifyPathfinder("$title $artist", 1).firstOrNull()?.artworkUrl
                ?: searchItunes("$title $artist", 1).firstOrNull()?.artworkUrl.orEmpty()

            val track = MusicTrack(
                id = id,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                artworkUrl = art,
                streamUrl = uriStr,
                localPath = uriStr,
                genre = "Lokal",
                audioSpec = "Local Hi-Fi",
                isHiRes = true,
                syncedLyrics = lyrics.first,
                plainLyrics = lyrics.second
            )
            addOrUpdateTrack(track)
            addedCount++
        }
        addedCount
    }

    suspend fun searchOnlineMusic(query: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val allowVariants = isLikelyNonOriginalVariant(query)
        coroutineScope {
            val spotifyDeferred = async { searchSpotifyPathfinder(query, limit = 14) }
            val ytmDeferred = async { searchYoutubeMusicOfficialSongs(query, limit = 12) }

            val spotifyTracks = spotifyDeferred.await()
            val ytmTracks = ytmDeferred.await()

            val combined = (spotifyTracks + ytmTracks)
                .filter { allowVariants || !isLikelyNonOriginalVariant("${it.title} ${it.artist}") }
                .distinctBy { "${it.title.lowercase().trim()}_${it.artist.lowercase().trim()}" }

            if (combined.isNotEmpty()) return@coroutineScope combined
        }
        val deezer = searchDeezer(query, limit = 12)
        if (deezer.isNotEmpty()) return@withContext deezer
        searchItunes(query, limit = 12)
    }

    suspend fun fetchChartByGenre(genre: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        val searchQuery = when (genre) {
            "Pop" -> "The Weeknd Billie Eilish Sabrina Carpenter"
            "Hip-Hop" -> "Kendrick Lamar Travis Scott Central Cee"
            "Rock" -> "Motionless In White Bring Me The Horizon Neck Deep"
            "EDM" -> "Calvin Harris Martin Garrix Owl City"
            "R&B" -> "SZA Frank Ocean Daniel Caesar"
            "K-Pop" -> "NewJeans aespa RIIZE"
            else -> "Today Top Hits"
        }
        coroutineScope {
            val spDeferred = async { searchSpotifyPathfinder(searchQuery, limit = 12) }
            val ytmDeferred = async { searchYoutubeMusicOfficialSongs(searchQuery, limit = 8) }
            val merged = (spDeferred.await() + ytmDeferred.await())
                .filter { !isLikelyNonOriginalVariant("${it.title} ${it.artist}") }
                .distinctBy { "${it.title.lowercase().trim()}_${it.artist.lowercase().trim()}" }
            if (merged.isNotEmpty()) return@coroutineScope merged
        }
        val tracks = searchItunes(searchQuery, limit = 12)
        if (tracks.isNotEmpty()) tracks else searchDeezer(searchQuery, limit = 12)
    }

    suspend fun fetchDeezerChart(): List<MusicTrack> = withContext(Dispatchers.IO) {
        // Primary: Official Spotify Charts (Weekly Top Songs Global) + Spotify Pathfinder hits
        val charts = fetchSpotifyGlobalCharts()
        if (charts.size >= 8) return@withContext charts

        val spotifyFallback = searchSpotifyPathfinder("Global Top Songs", limit = 15)
        if (spotifyFallback.isNotEmpty()) {
            return@withContext (charts + spotifyFallback).distinctBy { it.id }
        }

        val ytmFallback = searchYoutubeMusicOfficialSongs("Top Global Official Songs", limit = 12)
        if (ytmFallback.isNotEmpty()) return@withContext ytmFallback

        try {
            val req = Request.Builder()
                .url("https://api.deezer.com/chart/0/tracks?limit=16")
                .header("User-Agent", "Syrion/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string().orEmpty()
                parseDeezerTracks(JSONObject(body).optJSONArray("data"))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Chart fetch failed", e)
            emptyList()
        }
    }

    // --- 1. Spotify Web Pathfinder & Official Charts (inspired by Aran404/SpotAPI) ---

    private fun fetchSpotifyAnonymousToken(forceRefresh: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedSpotifyToken.isNotBlank() && (now - spotifyTokenFetchedAtMs) < 25 * 60_000L) {
            return cachedSpotifyToken
        }
        try {
            val req = Request.Builder()
                .url(SPOTIFY_EMBED_BOOTSTRAP_URL)
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return cachedSpotifyToken
                val html = resp.body?.string().orEmpty()
                val token = Regex(""""accessToken"\s*:\s*"([^"]+)"""")
                    .find(html)?.groupValues?.getOrNull(1).orEmpty()
                if (token.isNotBlank()) {
                    cachedSpotifyToken = token
                    spotifyTokenFetchedAtMs = now
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Spotify anonymous token bootstrap failed", e)
        }
        return cachedSpotifyToken
    }

    private fun searchSpotifyPathfinder(query: String, limit: Int): List<MusicTrack> {
        var token = fetchSpotifyAnonymousToken(forceRefresh = false)
        if (token.isBlank()) return emptyList()

        repeat(2) { attempt ->
            try {
                val payload = JSONObject().apply {
                    put("variables", JSONObject().apply {
                        put("searchTerm", query)
                        put("offset", 0)
                        put("limit", limit)
                        put("numberOfTopResults", limit)
                        put("includeAudiobooks", false)
                        put("includePreReleases", false)
                    })
                    put("operationName", "searchDesktop")
                    put("extensions", JSONObject().apply {
                        put("persistedQuery", JSONObject().apply {
                            put("version", 1)
                            put("sha256Hash", SPOTIFY_SEARCH_DESKTOP_SHA256)
                        })
                    })
                }.toString()

                val req = Request.Builder()
                    .url(SPOTIFY_PATHFINDER_URL)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .header("Authorization", "Bearer $token")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", DESKTOP_WEB_UA)
                    .header("Origin", "https://open.spotify.com")
                    .header("Referer", "https://open.spotify.com/")
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 && attempt == 0) {
                        token = fetchSpotifyAnonymousToken(forceRefresh = true)
                        return@use
                    }
                    if (!resp.isSuccessful) return emptyList()
                    val parsed = parseSpotifyPathfinderTracks(resp.body?.string().orEmpty())
                    if (parsed.isNotEmpty()) return parsed
                }
            } catch (e: Exception) {
                Log.w(TAG, "Spotify Pathfinder search failed for $query", e)
            }
        }
        return emptyList()
    }

    private fun fetchSpotifyGlobalCharts(): List<MusicTrack> {
        return try {
            val req = Request.Builder()
                .url(SPOTIFY_CHARTS_URL)
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                parseSpotifyChartsResponse(resp.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Spotify Charts fetch failed", e)
            emptyList()
        }
    }

    private fun fetchSpotifyEmbedPreview(trackId: String): String? {
        if (trackId.isBlank()) return null
        return try {
            val req = Request.Builder()
                .url("https://open.spotify.com/embed/track/$trackId")
                .header("User-Agent", DESKTOP_WEB_UA)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val html = resp.body?.string().orEmpty()
                Regex(""""audioPreview"\s*:\s*\{\s*"url"\s*:\s*"([^"]+)"""")
                    .find(html)?.groupValues?.getOrNull(1)
                    ?.takeIf { it.startsWith("http") }
            }
        } catch (_: Exception) {
            null
        }
    }

    // --- 2. YouTube Music Official InnerTube WEB_REMIX (Songs-only Official Catalog & Full Audio) ---

    private fun searchYoutubeMusicOfficialSongs(query: String, limit: Int): List<MusicTrack> {
        try {
            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20241127.01.00")
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
                put("query", query)
                put("params", YTM_SONGS_FILTER_PARAMS)
            }.toString()

            val req = Request.Builder()
                .url(YTM_SEARCH_URL)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .build()

            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val items = parseYoutubeMusicSongsSearch(resp.body?.string().orEmpty(), limit)
                    if (items.isNotEmpty()) return items
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "YouTube Music InnerTube search failed for $query", e)
        }

        // Secondary fallback via dynamic openspot-config Invidious / Piped music_songs
        return searchYoutubeMusicFallbackMirrors(query, limit)
    }

    private fun getOpenspotInvidiousHosts(): List<String> {
        val now = System.currentTimeMillis()
        if (cachedOpenspotApis.isNotEmpty() && now - openspotFetchedAtMs < 15 * 60_000L) {
            return cachedOpenspotApis
        }
        val fetched = mutableListOf<String>()
        try {
            val req = Request.Builder()
                .url(OPENSPOT_CONFIG_URL)
                .header("User-Agent", "Syrion/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    fetched.addAll(parseOpenspotConfigUrls(resp.body?.string().orEmpty()))
                }
            }
        } catch (_: Exception) {
        }
        if (fetched.isNotEmpty()) {
            cachedOpenspotApis = fetched.distinct()
            openspotFetchedAtMs = now
        }
        return cachedOpenspotApis.ifEmpty {
            listOf("https://inv.nadeko.net", "https://invidious.nerdvpn.de", "https://yewtu.be")
        }
    }

    private fun searchYoutubeMusicFallbackMirrors(query: String, limit: Int): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val pipedHosts = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de"
        )
        for (host in pipedHosts) {
            try {
                val req = Request.Builder()
                    .url("$host/search?q=$encoded&filter=music_songs")
                    .header("User-Agent", "Syrion/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val items = JSONObject(resp.body?.string().orEmpty()).optJSONArray("items") ?: return@use
                    val list = mutableListOf<MusicTrack>()
                    for (i in 0 until minOf(items.length(), limit)) {
                        val o = items.optJSONObject(i) ?: continue
                        val urlPath = o.optString("url", "")
                        val videoId = Regex("""v=([A-Za-z0-9_-]{11})""").find(urlPath)?.groupValues?.getOrNull(1)
                            ?: continue
                        val title = o.optString("title", "Unknown")
                        val artist = o.optString("uploaderName", "YouTube Music")
                            .removeSuffix(" - Topic").trim()
                        val durSec = o.optLong("duration", 200L)
                        val thumb = o.optString("thumbnail", "https://i.ytimg.com/vi/$videoId/hqdefault.jpg")
                        list.add(
                            MusicTrack(
                                id = "ytm_$videoId",
                                title = title,
                                artist = artist,
                                album = "YouTube Music",
                                durationMs = durSec * 1000L,
                                artworkUrl = thumb,
                                streamUrl = "",
                                genre = "Music",
                                audioSpec = "YouTube Music · Full Audio",
                                isHiRes = true
                            )
                        )
                    }
                    if (list.isNotEmpty()) return list
                }
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    private fun searchYoutubeMusicFull(
        title: String,
        artist: String,
        expectedDurationMs: Long = 0L,
        limit: Int = 3
    ): List<MusicTrack> {
        val query = "$title $artist".trim()
        val allowVariants = isLikelyNonOriginalVariant(query)
        val catalog = searchYoutubeMusicOfficialSongs(query, limit + 3)
            .filter { allowVariants || !isLikelyNonOriginalVariant("${it.title} ${it.artist}") }
            .sortedByDescending { candidate ->
                scoreTrackMatch(candidate, title, artist, expectedDurationMs)
            }
        for (item in catalog.take(limit)) {
            val vid = item.id.removePrefix("ytm_")
            val stream = resolveYoutubeAudioStream(vid)
            if (!stream.isNullOrBlank()) {
                return listOf(item.copy(streamUrl = stream))
            }
        }
        return emptyList()
    }

    private fun scoreTrackMatch(
        candidate: MusicTrack,
        targetTitle: String,
        targetArtist: String,
        expectedDurationMs: Long = 0L
    ): Int {
        var score = 0
        val ct = candidate.title.lowercase()
        val ca = candidate.artist.lowercase()
        val tt = targetTitle.lowercase().trim()
        val ta = targetArtist.lowercase().trim()
        if (tt.isNotBlank() && ct == tt) score += 10
        else if (tt.isNotBlank() && (ct.contains(tt) || tt.contains(ct))) score += 5
        if (ta.isNotBlank()) {
            val firstArtist = ta.split(",").firstOrNull()?.trim().orEmpty()
            if (firstArtist.isNotBlank() && (ca.contains(firstArtist) || firstArtist.contains(ca))) {
                score += 10
            }
        }
        if (expectedDurationMs > 30_000L && candidate.durationMs > 30_000L) {
            val diffSec = kotlin.math.abs(candidate.durationMs - expectedDurationMs) / 1000L
            when {
                diffSec <= 10L -> score += 10
                diffSec <= 25L -> score += 4
                diffSec > 60L -> score -= 8
            }
        }
        return score
    }

    private fun resolveYoutubeAudioStream(videoId: String): String? {
        val clients = listOf(
            Triple("VISIONOS", "1.0", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"),
            Triple("ANDROID_VR", "1.60.19", "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"),
            Triple("ANDROID", "20.10.38", "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip")
        )
        for ((cName, cVer, ua) in clients) {
            try {
                val payload = JSONObject().apply {
                    put("videoId", videoId)
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", cName)
                            put("clientVersion", cVer)
                            if (cName.startsWith("ANDROID")) put("androidSdkVersion", 34)
                            put("hl", "id")
                            put("gl", "ID")
                        })
                    })
                }.toString()
                val req = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", ua)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val adaptive = root.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return@use
                    var bestUrl = ""
                    var bestBitrate = 0L
                    for (i in 0 until adaptive.length()) {
                        val f = adaptive.optJSONObject(i) ?: continue
                        val mime = f.optString("mimeType", "")
                        val url = f.optString("url", "")
                        val br = f.optLong("bitrate", 0L)
                        val bonus = if (mime.contains("audio/mp4", true)) 100_000L else 0L
                        if (mime.startsWith("audio/") && url.isNotBlank() && (br + bonus) > bestBitrate) {
                            bestBitrate = br + bonus
                            bestUrl = url
                        }
                    }
                    if (bestUrl.isNotBlank()) return bestUrl
                }
            } catch (_: Exception) {
            }
        }
        for (host in getOpenspotInvidiousHosts().take(3)) {
            try {
                val req = Request.Builder()
                    .url("$host/api/v1/videos/$videoId")
                    .header("User-Agent", "Syrion/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val adaptive = JSONObject(resp.body?.string().orEmpty()).optJSONArray("adaptiveFormats") ?: return@use
                    val best = (0 until adaptive.length())
                        .mapNotNull { adaptive.optJSONObject(it) }
                        .filter { it.optString("type", "").startsWith("audio/") && it.optString("url", "").startsWith("http") }
                        .maxByOrNull {
                            val br = it.optLong("bitrate", 0L)
                            val mime = it.optString("type", "")
                            br + if (mime.contains("mp4", true)) 100_000L else 0L
                        }
                    val u = best?.optString("url", "")
                    if (!u.isNullOrBlank()) return u
                }
            } catch (_: Exception) {
            }
        }
        for (host in listOf("https://pipedapi.kavin.rocks", "https://pipedapi.adminforge.de")) {
            try {
                val req = Request.Builder()
                    .url("$host/streams/$videoId")
                    .header("User-Agent", "Syrion/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val audioStreams = JSONObject(resp.body?.string().orEmpty()).optJSONArray("audioStreams") ?: return@use
                    val best = (0 until audioStreams.length())
                        .mapNotNull { audioStreams.optJSONObject(it) }
                        .filter { it.optString("url", "").startsWith("http") }
                        .maxByOrNull {
                            val br = it.optLong("bitrate", 0L)
                            val mime = it.optString("mimeType", "")
                            br + if (mime.contains("mp4", true) || mime.contains("m4a", true)) 100_000L else 0L
                        }
                    val u = best?.optString("url", "")
                    if (!u.isNullOrBlank()) return u
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    // --- 2b. Full-Length Bilibili Audio / Studio Progressive MP4 Resolver ---

    private fun ensureBilibiliCookie(): String {
        val now = System.currentTimeMillis()
        if (cachedBilibiliCookie.isNotBlank() && now - bilibiliCookieFetchedAtMs < 30 * 60_000L) {
            return cachedBilibiliCookie
        }
        return try {
            val req = Request.Builder()
                .url(BILIBILI_SPI_URL)
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Referer", BILIBILI_ORIGIN)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return cachedBilibiliCookie
                val data = JSONObject(resp.body?.string().orEmpty()).optJSONObject("data")
                val b3 = data?.optString("b_3", "").orEmpty()
                val b4 = data?.optString("b_4", "").orEmpty()
                if (b3.isNotBlank()) {
                    cachedBilibiliCookie = if (b4.isNotBlank()) "buvid3=$b3; buvid4=$b4" else "buvid3=$b3"
                    bilibiliCookieFetchedAtMs = now
                }
            }
            cachedBilibiliCookie
        } catch (_: Exception) {
            cachedBilibiliCookie
        }
    }

    private fun findBilibiliFullMatch(
        title: String,
        artist: String,
        expectedDurationMs: Long
    ): MusicTrack? = findBilibiliCandidates(title, artist, expectedDurationMs, limit = 1).firstOrNull()

    private fun findBilibiliCandidates(
        title: String,
        artist: String,
        expectedDurationMs: Long,
        limit: Int
    ): List<MusicTrack> {
        val cookie = ensureBilibiliCookie()
        val firstArtist = artist.split(",").firstOrNull()?.trim().orEmpty()
        val queries = listOf("$title $firstArtist", "$title $firstArtist Audio").distinct()
        val scored = mutableListOf<MusicTrack>()
        for (q in queries) {
            if (scored.size >= limit) break
            try {
                val encoded = URLEncoder.encode(q.trim(), "UTF-8")
                val req = Request.Builder()
                    .url("$BILIBILI_SEARCH_URL$encoded")
                    .header("User-Agent", DESKTOP_WEB_UA)
                    .header("Referer", BILIBILI_ORIGIN)
                    .header("Cookie", cookie)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val parsed = parseAndScoreBilibiliSearch(
                        jsonBody = resp.body?.string().orEmpty(),
                        targetTitle = title,
                        targetArtist = firstArtist,
                        expectedDurationMs = expectedDurationMs,
                        limit = limit
                    )
                    scored.addAll(parsed)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Bilibili full search failed for $q", e)
            }
        }
        return scored.distinctBy { it.streamUrl }.take(limit)
    }

    private fun resolveBilibiliPlayableUrls(bvid: String): List<String> {
        if (bvid.isBlank()) return emptyList()
        val cookie = ensureBilibiliCookie()
        val cid = try {
            val pagelistReq = Request.Builder()
                .url("https://api.bilibili.com/x/player/pagelist?bvid=$bvid")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Referer", BILIBILI_ORIGIN)
                .header("Cookie", cookie)
                .build()
            client.newCall(pagelistReq).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data")
                arr?.optJSONObject(0)?.optLong("cid", 0L) ?: 0L
            }
        } catch (_: Exception) {
            0L
        }
        if (cid <= 0L) return emptyList()

        val out = mutableListOf<String>()
        // 1) Progressive HTML5 MP4 (ftyp + moov + mdat): guaranteed playback in Android MediaPlayer
        runCatching {
            val mp4Req = Request.Builder()
                .url("https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=16&fnval=1&platform=html5&high_quality=1")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Referer", BILIBILI_ORIGIN)
                .header("Cookie", cookie)
                .build()
            client.newCall(mp4Req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val durl = JSONObject(resp.body?.string().orEmpty())
                        .optJSONObject("data")?.optJSONArray("durl")
                    val u = durl?.optJSONObject(0)?.optString("url", "").orEmpty()
                    if (u.startsWith("http")) out.add(u)
                }
            }
        }
        // 2) DASH Audio-only AAC fallback (up to 320 kbps m4s)
        runCatching {
            val dashReq = Request.Builder()
                .url("https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=64&fnval=16")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Referer", BILIBILI_ORIGIN)
                .header("Cookie", cookie)
                .build()
            client.newCall(dashReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val audios = JSONObject(resp.body?.string().orEmpty())
                        .optJSONObject("data")?.optJSONObject("dash")?.optJSONArray("audio")
                    if (audios != null) {
                        val best = (0 until audios.length())
                            .mapNotNull { audios.optJSONObject(it) }
                            .maxByOrNull { it.optLong("bandwidth", 0L) }
                        val bu = best?.optString("baseUrl", "").orEmpty()
                            .ifBlank { best?.optString("base_url", "").orEmpty() }
                        if (bu.startsWith("http")) out.add(bu)
                    }
                }
            }
        }
        return out.distinct()
    }

    // --- 2c. Full-Length SoundCloud HLS Resolver (Non-Remix Exact Duration Match) ---

    private fun ensureSoundCloudClientId(): String {
        val now = System.currentTimeMillis()
        if (cachedSoundCloudClientId.isNotBlank() && now - soundCloudClientIdFetchedAtMs < 30 * 60_000L) {
            return cachedSoundCloudClientId
        }
        return try {
            val html = client.newCall(
                Request.Builder().url(SOUNDCLOUD_HOME_URL).header("User-Agent", DESKTOP_WEB_UA).build()
            ).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            val scripts = Regex("""https://a-v2\.sndcdn\.com/assets/[^" ]+\.js""")
                .findAll(html)
                .map { it.value }
                .toList()
                .reversed()
            for (scriptUrl in scripts.take(5)) {
                val js = client.newCall(
                    Request.Builder().url(scriptUrl).header("User-Agent", DESKTOP_WEB_UA).build()
                ).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
                val match = Regex("""client_id\s*:\s*"([a-zA-Z0-9]{20,40})"""").find(js)
                if (match != null) {
                    cachedSoundCloudClientId = match.groupValues[1]
                    soundCloudClientIdFetchedAtMs = now
                    break
                }
            }
            cachedSoundCloudClientId
        } catch (_: Exception) {
            cachedSoundCloudClientId
        }
    }

    private fun findSoundCloudFullMatch(
        title: String,
        artist: String,
        expectedDurationMs: Long
    ): MusicTrack? = findSoundCloudCandidates(title, artist, expectedDurationMs, limit = 1).firstOrNull()

    private fun findSoundCloudCandidates(
        title: String,
        artist: String,
        expectedDurationMs: Long,
        limit: Int
    ): List<MusicTrack> {
        val cid = ensureSoundCloudClientId()
        if (cid.isBlank()) return emptyList()
        return try {
            val firstArtist = artist.split(",").firstOrNull()?.trim().orEmpty()
            val encoded = URLEncoder.encode("$title $firstArtist".trim(), "UTF-8")
            val req = Request.Builder()
                .url("https://api-v2.soundcloud.com/search/tracks?q=$encoded&client_id=$cid&limit=15")
                .header("User-Agent", DESKTOP_WEB_UA)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                parseAndScoreSoundCloudSearch(
                    jsonBody = resp.body?.string().orEmpty(),
                    targetTitle = title,
                    targetArtist = firstArtist,
                    expectedDurationMs = expectedDurationMs,
                    limit = limit
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "SoundCloud search failed", e)
            emptyList()
        }
    }

    // --- 3. Fallback Official Metadata / Previews (iTunes & Deezer) ---

    private fun searchItunes(query: String, limit: Int): List<MusicTrack> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://itunes.apple.com/search?term=$encoded&media=music&entity=song&limit=$limit")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONArray("results") ?: return emptyList()
                val list = mutableListOf<MusicTrack>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val art = obj.optString("artworkUrl100", "").replace("100x100bb", "600x600bb")
                    val preview = obj.optString("previewUrl", "")
                    if (preview.isBlank()) continue
                    list.add(
                        MusicTrack(
                            id = "itunes_${obj.optLong("trackId")}",
                            title = obj.optString("trackName", "Unknown"),
                            artist = obj.optString("artistName", "Unknown"),
                            album = obj.optString("collectionName", ""),
                            durationMs = obj.optLong("trackTimeMillis", 180_000L),
                            artworkUrl = art,
                            streamUrl = preview,
                            genre = obj.optString("primaryGenreName", "Pop"),
                            audioSpec = "256 kbps · AAC"
                        )
                    )
                }
                list
            }
        } catch (e: Exception) {
            Log.w(TAG, "iTunes search failed", e)
            emptyList()
        }
    }

    private fun searchDeezer(query: String, limit: Int): List<MusicTrack> {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://api.deezer.com/search?q=$encoded&limit=$limit")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                parseDeezerTracks(root.optJSONArray("data"))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Deezer search failed", e)
            emptyList()
        }
    }

    private fun parseDeezerTracks(arr: JSONArray?): List<MusicTrack> {
        if (arr == null) return emptyList()
        val list = mutableListOf<MusicTrack>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val preview = obj.optString("preview", "")
            val artistObj = obj.optJSONObject("artist")
            val albumObj = obj.optJSONObject("album")
            val art = albumObj?.optString("cover_xl").orEmpty()
                .ifBlank { albumObj?.optString("cover_big").orEmpty() }
            list.add(
                MusicTrack(
                    id = "dz_${obj.optLong("id")}",
                    title = obj.optString("title", "Unknown"),
                    artist = artistObj?.optString("name", "Unknown") ?: "Unknown",
                    album = albumObj?.optString("title", "") ?: "",
                    durationMs = obj.optLong("duration", 180L) * 1000L,
                    artworkUrl = art,
                    streamUrl = preview,
                    audioSpec = "16 bit · 44.1 kHz"
                )
            )
        }
        return list
    }

    suspend fun fetchLyricsFromLrclib(title: String, artist: String): Pair<List<LyricLine>, String> =
        withContext(Dispatchers.IO) {
            try {
                val qTitle = URLEncoder.encode(title, "UTF-8")
                val qArtist = URLEncoder.encode(artist, "UTF-8")
                val req = Request.Builder()
                    .url("https://lrclib.net/api/get?track_name=$qTitle&artist_name=$qArtist")
                    .header("User-Agent", "Syrion/1.0 (https://github.com/SyrionApp)")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string().orEmpty())
                        val syncedRaw = obj.optString("syncedLyrics", "")
                        val plain = obj.optString("plainLyrics", "")
                        val parsed = parseLrc(syncedRaw)
                        if (parsed.isNotEmpty() || plain.isNotBlank()) {
                            return@withContext parsed to plain
                        }
                    }
                }
                val searchReq = Request.Builder()
                    .url("https://lrclib.net/api/search?q=${URLEncoder.encode("$title $artist", "UTF-8")}")
                    .header("User-Agent", "Syrion/1.0")
                    .build()
                client.newCall(searchReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONArray(resp.body?.string().orEmpty())
                        if (arr.length() > 0) {
                            val obj = arr.getJSONObject(0)
                            val syncedRaw = obj.optString("syncedLyrics", "")
                            val plain = obj.optString("plainLyrics", "")
                            return@withContext parseLrc(syncedRaw) to plain
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "LRCLIB fetch failed", e)
            }
            emptyList<LyricLine>() to ""
        }

    private fun parseLrc(lrc: String): List<LyricLine> {
        if (lrc.isBlank()) return emptyList()
        val regex = Regex("""\[(\d{2}):(\d{2})(?:\.(\d{2,3}))?]\s*(.*)""")
        val lines = mutableListOf<LyricLine>()
        lrc.lines().forEach { line ->
            val match = regex.find(line) ?: return@forEach
            val min = match.groupValues[1].toLongOrNull() ?: 0L
            val sec = match.groupValues[2].toLongOrNull() ?: 0L
            val fracStr = match.groupValues[3]
            val millis = when (fracStr.length) {
                2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                3 -> fracStr.toLongOrNull() ?: 0L
                else -> 0L
            }
            val text = match.groupValues[4].trim()
            if (text.isNotEmpty()) {
                lines.add(LyricLine(timeMs = (min * 60 + sec) * 1000L + millis, text = text))
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    companion object {
        fun isLikelyNonOriginalVariant(text: String): Boolean {
            val lower = text.lowercase()
            return listOf(
                "karaoke",
                "8d audio",
                "ringtone",
                "tribute",
                "lullaby",
                "sped up",
                "nightcore",
                "instrumental cover",
                "piano cover",
                "ai cover"
            ).any { lower.contains(it) }
        }

        fun parseSpotifyPathfinderTracks(jsonBody: String): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val list = mutableListOf<MusicTrack>()
            runCatching {
                val root = JSONObject(jsonBody)
                val items = root.optJSONObject("data")
                    ?.optJSONObject("searchV2")
                    ?.optJSONObject("tracksV2")
                    ?.optJSONArray("items")
                    ?: return emptyList()

                for (i in 0 until items.length()) {
                    val data = items.optJSONObject(i)
                        ?.optJSONObject("item")
                        ?.optJSONObject("data")
                        ?: continue
                    val id = data.optString("id", "").trim()
                    val title = data.optString("name", "").trim()
                    if (id.isBlank() || title.isBlank()) continue

                    val artistItems = data.optJSONObject("artists")?.optJSONArray("items")
                    val artists = if (artistItems != null) {
                        (0 until artistItems.length())
                            .mapNotNull {
                                artistItems.optJSONObject(it)
                                    ?.optJSONObject("profile")
                                    ?.optString("name")
                                    ?.takeIf { n -> n.isNotBlank() }
                            }
                            .distinct()
                            .joinToString(", ")
                    } else ""
                    val finalArtist = artists.ifBlank { "Artis" }

                    val albumObj = data.optJSONObject("albumOfTrack")
                    val albumName = albumObj?.optString("name", "").orEmpty()
                    val coverSources = albumObj?.optJSONObject("coverArt")?.optJSONArray("sources")
                    val artworkUrl = if (coverSources != null && coverSources.length() > 0) {
                        coverSources.optJSONObject(coverSources.length() - 1)?.optString("url", "").orEmpty()
                    } else ""
                    val durationMs = data.optJSONObject("duration")?.optLong("totalMilliseconds", 0L) ?: 0L

                    list.add(
                        MusicTrack(
                            id = "sp_$id",
                            title = title,
                            artist = finalArtist,
                            album = albumName,
                            durationMs = if (durationMs > 0L) durationMs else 200_000L,
                            artworkUrl = artworkUrl,
                            streamUrl = "",
                            genre = "Global",
                            audioSpec = "Spotify Studio · HQ",
                            isHiRes = true
                        )
                    )
                }
            }
            return list
        }

        fun parseSpotifyChartsResponse(jsonBody: String): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val list = mutableListOf<MusicTrack>()
            runCatching {
                val root = JSONObject(jsonBody)
                val responses = root.optJSONArray("chartEntryViewResponses") ?: return emptyList()
                for (r in 0 until responses.length()) {
                    val view = responses.optJSONObject(r) ?: continue
                    val entityType = view.optJSONObject("displayChart")
                        ?.optJSONObject("chartMetadata")
                        ?.optString("entityType", "")
                        .orEmpty()
                    if (entityType != "TRACK" && r > 0) continue
                    val entries = view.optJSONArray("entries") ?: continue
                    for (i in 0 until entries.length()) {
                        val meta = entries.optJSONObject(i)?.optJSONObject("trackMetadata") ?: continue
                        val uri = meta.optString("trackUri", "")
                        val trackId = uri.removePrefix("spotify:track:").trim()
                        val title = meta.optString("trackName", "").trim()
                        if (trackId.isBlank() || title.isBlank()) continue
                        val artistsArr = meta.optJSONArray("artists")
                        val artist = if (artistsArr != null) {
                            (0 until artistsArr.length())
                                .mapNotNull { artistsArr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                                .joinToString(", ")
                        } else ""
                        val artworkUrl = meta.optString("displayImageUri", "")
                        list.add(
                            MusicTrack(
                                id = "sp_$trackId",
                                title = title,
                                artist = artist.ifBlank { "Artis" },
                                album = "Spotify Top Charts",
                                durationMs = 205_000L,
                                artworkUrl = artworkUrl,
                                streamUrl = "",
                                genre = "Pop",
                                audioSpec = "Spotify Chart · HQ",
                                isHiRes = true
                            )
                        )
                    }
                    if (list.isNotEmpty()) break
                }
            }
            return list
        }

        fun parseYoutubeMusicSongsSearch(jsonBody: String, limit: Int): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val list = mutableListOf<MusicTrack>()
            runCatching {
                val root = JSONObject(jsonBody)
                val renderers = mutableListOf<JSONObject>()
                collectMusicResponsiveRenderers(root, renderers)

                for (item in renderers) {
                    if (list.size >= limit) break
                    val videoId = item.optJSONObject("playlistItemData")?.optString("videoId", "")
                        .orEmpty().trim()
                    if (videoId.length != 11) continue

                    val flexCols = item.optJSONArray("flexColumns") ?: continue
                    val title = extractRunsText(flexCols.optJSONObject(0)).trim()
                    if (title.isBlank()) continue

                    val subLine = extractRunsText(flexCols.optJSONObject(1))
                    val parts = subLine.split("•").map { it.trim() }.filter { it.isNotBlank() }
                    val artist = parts.firstOrNull()?.takeIf { !isDurationToken(it) } ?: "YouTube Music"
                    val durationPart = parts.lastOrNull { isDurationToken(it) }
                    val album = parts.drop(1).firstOrNull { !isDurationToken(it) } ?: "YouTube Music"
                    val durationMs = durationPart?.let { parseDurationMs(it) } ?: 200_000L

                    val thumbs = item.optJSONObject("thumbnail")
                        ?.optJSONObject("musicThumbnailRenderer")
                        ?.optJSONObject("thumbnail")
                        ?.optJSONArray("thumbnails")
                    val artworkUrl = if (thumbs != null && thumbs.length() > 0) {
                        thumbs.optJSONObject(thumbs.length() - 1)?.optString("url", "").orEmpty()
                    } else {
                        "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                    }

                    list.add(
                        MusicTrack(
                            id = "ytm_$videoId",
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = durationMs,
                            artworkUrl = artworkUrl,
                            streamUrl = "",
                            genre = "Music",
                            audioSpec = "YouTube Music · Full Audio",
                            isHiRes = true
                        )
                    )
                }
            }
            return list
        }

        private fun collectMusicResponsiveRenderers(node: Any?, out: MutableList<JSONObject>) {
            when (node) {
                is JSONObject -> {
                    val renderer = node.optJSONObject("musicResponsiveListItemRenderer")
                    if (renderer != null) out.add(renderer)
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k != "musicResponsiveListItemRenderer") {
                            collectMusicResponsiveRenderers(node.opt(k), out)
                        }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        collectMusicResponsiveRenderers(node.opt(i), out)
                    }
                }
            }
        }

        private fun extractRunsText(flexCol: JSONObject?): String {
            val runs = flexCol
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")
                ?: return ""
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                sb.append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
            }
            return sb.toString()
        }

        private fun isDurationToken(token: String): Boolean {
            return Regex("""^\d{1,2}:\d{2}(:\d{2})?$""").matches(token.trim())
        }

        private fun parseDurationMs(token: String): Long {
            val segments = token.trim().split(":").mapNotNull { it.toLongOrNull() }
            return when (segments.size) {
                2 -> (segments[0] * 60L + segments[1]) * 1000L
                3 -> (segments[0] * 3600L + segments[1] * 60L + segments[2]) * 1000L
                else -> 200_000L
            }
        }

        fun parseOpenspotConfigUrls(jsonBody: String): List<String> {
            if (jsonBody.isBlank()) return emptyList()
            val out = mutableListOf<String>()
            runCatching {
                val arr = JSONObject(jsonBody).optJSONArray("ytmusic_extra_apis") ?: return emptyList()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i)
                    val host = (obj?.optString("url") ?: arr.optString(i, "")).trim().trimEnd('/')
                    if (host.startsWith("https://")) out.add(host)
                }
            }
            return out.distinct()
        }

        fun parseAndScoreBilibiliSearch(
            jsonBody: String,
            targetTitle: String,
            targetArtist: String,
            expectedDurationMs: Long,
            limit: Int = 3
        ): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val allowVariants = isLikelyNonOriginalVariant("$targetTitle $targetArtist")
            val excludedTerms = listOf(
                "教学", "教程", "贝斯谱", "吉他谱", "附谱", "如何制作", "伴奏", "翻唱",
                "karaoke", "slowed", "nightcore", "sped up", "spead up", "lofi",
                "8d", "remix", "cover", "tab", "live", "现场", "piano", "acoustic", "reaction"
            )
            val normTitle = targetTitle.lowercase().replace(Regex("""\(.*?\)"""), "").trim()
            val normArtist = targetArtist.lowercase().split(",").firstOrNull()?.trim().orEmpty()
            val candidates = mutableListOf<Pair<Int, MusicTrack>>()

            runCatching {
                val results = JSONObject(jsonBody)
                    .optJSONObject("data")
                    ?.optJSONArray("result")
                    ?: return emptyList()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val bvid = item.optString("bvid", "").trim()
                    if (!bvid.startsWith("BV")) continue
                    val cleanTitle = item.optString("title", "")
                        .replace(Regex("<[^>]+>"), "")
                        .replace("&amp;", "&")
                        .replace("&quot;", "\"")
                        .trim()
                    if (cleanTitle.isBlank()) continue
                    val lower = cleanTitle.lowercase()
                    if (!allowVariants && (isLikelyNonOriginalVariant(lower) || excludedTerms.any { lower.contains(it) })) {
                        continue
                    }

                    val durMs = parseDurationMs(item.optString("duration", "0:00"))
                    if (durMs < 75_000L || durMs > 600_000L) continue

                    var score = 0
                    if (normTitle.isNotBlank() && lower.contains(normTitle)) score += 20
                    if (normArtist.isNotBlank() && lower.contains(normArtist)) score += 15
                    if (lower.contains("hi-res") || lower.contains("无损") || lower.contains("audio") || lower.contains("official")) {
                        score += 8
                    }
                    if (expectedDurationMs >= 60_000L) {
                        val diffSec = kotlin.math.abs(durMs - expectedDurationMs) / 1000L
                        score += when {
                            diffSec <= 6L -> 35
                            diffSec <= 15L -> 24
                            diffSec <= 30L -> 8
                            else -> -25
                        }
                    }
                    if (normTitle.isNotBlank() && !lower.contains(normTitle)) continue
                    if (score <= 10) continue

                    var pic = item.optString("pic", "")
                    if (pic.startsWith("//")) pic = "https:$pic"
                    candidates.add(
                        score to MusicTrack(
                            id = "bili_$bvid",
                            title = targetTitle,
                            artist = targetArtist.ifBlank { item.optString("author", "Bilibili") },
                            album = "Studio Audio",
                            durationMs = durMs,
                            artworkUrl = pic,
                            streamUrl = "bili_full://$bvid?dur=$durMs",
                            genre = "Music",
                            audioSpec = "Full Studio · AAC",
                            isHiRes = true
                        )
                    )
                }
            }
            return candidates.sortedByDescending { it.first }.map { it.second }.take(limit)
        }

        fun parseAndScoreSoundCloudSearch(
            jsonBody: String,
            targetTitle: String,
            targetArtist: String,
            expectedDurationMs: Long,
            limit: Int = 2
        ): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val allowVariants = isLikelyNonOriginalVariant("$targetTitle $targetArtist")
            val excludedTerms = listOf(
                "remix", "slowed", "reverb", "nightcore", "sped up", "spead up",
                "lofi", "cover", "bootleg", "mashup", "karaoke", "instrumental", "8d", "vip"
            )
            val normTitle = targetTitle.lowercase().replace(Regex("""\(.*?\)"""), "").trim()
            val normArtist = targetArtist.lowercase().split(",").firstOrNull()?.trim().orEmpty()
            val candidates = mutableListOf<Pair<Int, MusicTrack>>()

            runCatching {
                val coll = JSONObject(jsonBody).optJSONArray("collection") ?: return emptyList()
                for (i in 0 until coll.length()) {
                    val item = coll.optJSONObject(i) ?: continue
                    if (item.optString("policy", "") != "ALLOW") continue
                    val durMs = item.optLong("duration", 0L)
                    if (durMs < 75_000L || durMs > 540_000L) continue
                    val title = item.optString("title", "").trim()
                    val user = item.optJSONObject("user")?.optString("username", "").orEmpty()
                    val lower = "$title $user".lowercase()
                    if (!allowVariants && (isLikelyNonOriginalVariant(lower) || excludedTerms.any { lower.contains(it) })) {
                        continue
                    }
                    if (normTitle.isNotBlank() && !title.lowercase().contains(normTitle)) continue

                    var score = 15
                    if (normArtist.isNotBlank() && lower.contains(normArtist)) score += 15
                    if (expectedDurationMs >= 60_000L) {
                        val diffSec = kotlin.math.abs(durMs - expectedDurationMs) / 1000L
                        if (diffSec > 20L) continue
                        score += if (diffSec <= 6L) 30 else 15
                    }

                    val trs = item.optJSONObject("media")?.optJSONArray("transcodings") ?: continue
                    var selectedTrUrl = ""
                    for (t in 0 until trs.length()) {
                        val tr = trs.optJSONObject(t) ?: continue
                        val fmt = tr.optJSONObject("format") ?: continue
                        if (fmt.optString("protocol") == "hls") {
                            val mime = fmt.optString("mime_type", "")
                            val trUrl = tr.optString("url", "")
                            if (trUrl.startsWith("http") && (mime.contains("audio/mp4") || mime.contains("audio/mpeg"))) {
                                selectedTrUrl = trUrl
                                if (mime.contains("audio/mp4")) break
                            }
                        }
                    }
                    if (selectedTrUrl.isBlank()) continue

                    val scId = item.optLong("id", 0L)
                    val encodedTr = URLEncoder.encode(selectedTrUrl, "UTF-8")
                    val artwork = item.optString("artwork_url", "").replace("-large", "-t500x500")
                    candidates.add(
                        score to MusicTrack(
                            id = "sc_$scId",
                            title = targetTitle,
                            artist = targetArtist.ifBlank { user },
                            album = "SoundCloud",
                            durationMs = durMs,
                            artworkUrl = artwork,
                            streamUrl = "sc_hls://$scId?u=$encodedTr",
                            genre = "Music",
                            audioSpec = "SoundCloud · Full AAC",
                            isHiRes = true
                        )
                    )
                }
            }
            return candidates.sortedByDescending { it.first }.map { it.second }.take(limit)
        }
    }
}

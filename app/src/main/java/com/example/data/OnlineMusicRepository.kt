package com.example.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.CookieManager
import com.example.model.LrcSearchCandidate
import com.example.model.LyricLine
import com.example.model.MusicPlaylist
import com.example.model.MusicTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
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
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private const val TAG = "OnlineMusicRepo"

private const val SPOTIFY_EMBED_BOOTSTRAP_URL =
    "https://open.spotify.com/embed/track/4cOdK2wGLETKBW3PvgPWqT"
private const val SPOTIFY_TRACK_EMBED_BASE_URL =
    "https://open.spotify.com/embed/track/"
private const val SPOTIFY_PATHFINDER_URL =
    "https://api-partner.spotify.com/pathfinder/v2/query"
private const val SPOTIFY_SEARCH_DESKTOP_SHA256 =
    "fcad5a3e0d5af727fb76966f06971c19cfa2275e6ff7671196753e008611873c"
private const val SPOTIFY_CHARTS_URL =
    "https://charts-spotify-com-service.spotify.com/public/v0/charts"
private const val APPLE_RSS_ID_CHARTS_URL =
    "https://rss.marketingtools.apple.com/api/v2/id/music/most-played/25/songs.json"
private const val APPLE_RSS_US_CHARTS_URL =
    "https://rss.marketingtools.apple.com/api/v2/us/music/most-played/25/songs.json"
private const val DEEZER_SEARCH_URL = "https://api.deezer.com/search/track?limit=25&q="
private const val DEEZER_CHART_URL = "https://api.deezer.com/chart/0/tracks?limit=35"
private const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search?entity=song&limit=25&term="

private const val YTM_HOME_URL = "https://music.youtube.com/"
private const val YTM_WATCH_URL = "https://music.youtube.com/watch?v="
private const val YTM_SEARCH_WEB_URL = "https://music.youtube.com/search?q="
private const val YTM_SEARCH_URL =
    "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
private const val YTM_PLAYER_URL =
    "https://music.youtube.com/youtubei/v1/player?prettyPrint=false"
private const val YTM_SONGS_FILTER_PARAMS = "EgWKAQIIAWoMEAMQBBAJEAoQBRAV"
private const val YT_SEARCH_URL =
    "https://www.youtube.com/youtubei/v1/search?prettyPrint=false"
private const val YT_PLAYER_URL =
    "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
private const val CLIPTO_YT_API_URL = "https://www.clipto.com/api/youtube"

private const val LRCLIB_BASE_URL = "https://lrclib.net/api"
private const val LRCLIB_UA = "Syrion/2.0 (https://github.com/Arsyharif006/SyrionAIEngine)"

private const val PIPED_INSTANCES_URL = "https://piped-instances.kavin.rocks/"
private const val INVIDIOUS_INSTANCES_URL = "https://api.invidious.io/instances.json?sort_by=health"
private const val OPENSPOT_CONFIG_URL =
    "https://raw.githubusercontent.com/BlackHatDevX/openspot-config/refs/heads/main/ytmusicextraapi.json"

private const val BILIBILI_ORIGIN = "https://www.bilibili.com/"
private const val BILIBILI_SPI_URL = "https://api.bilibili.com/x/frontend/finger/spi"
private const val BILIBILI_SEARCH_URL = "https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword="
private const val SOUNDCLOUD_HOME_URL = "https://soundcloud.com"

private const val DESKTOP_WEB_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
private const val MWEB_YT_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36"
private const val VISIONOS_YT_UA =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"
private const val IOS_YT_UA =
    "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
private const val ANDROID_VR_YT_UA =
    "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
private const val ANDROID_YT_UA =
    "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip"
private const val ANDROID_MUSIC_YT_UA =
    "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14) gzip"
private const val YT_VISITOR_ID_URL =
    "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false"

private fun resolveYoutubeUserAgentForUrl(url: String): String {
    if (url.contains("manifest.googlevideo.com", ignoreCase = true)) return IOS_YT_UA
    if (url.contains("googlevideo.com", ignoreCase = true)) {
        return when {
            url.contains("c=IOS", ignoreCase = true) -> IOS_YT_UA
            url.contains("c=ANDROID_MUSIC", ignoreCase = true) -> ANDROID_MUSIC_YT_UA
            url.contains("c=ANDROID_VR", ignoreCase = true) -> ANDROID_VR_YT_UA
            url.contains("c=ANDROID", ignoreCase = true) -> ANDROID_YT_UA
            url.contains("c=VISIONOS", ignoreCase = true) -> VISIONOS_YT_UA
            url.contains("c=MWEB", ignoreCase = true) -> MWEB_YT_UA
            url.contains("c=WEB_REMIX", ignoreCase = true) ||
                url.contains("c=WEB", ignoreCase = true) ||
                url.contains("c=TVHTML5", ignoreCase = true) -> DESKTOP_WEB_UA
            else -> ANDROID_VR_YT_UA
        }
    }
    return DESKTOP_WEB_UA
}

private fun resolveYoutubeRefererForUrl(url: String): String? {
    if (!url.contains("googlevideo.com", ignoreCase = true)) return null
    if (url.contains("manifest.googlevideo.com", ignoreCase = true)) return null
    return when {
        url.contains("c=WEB_REMIX", ignoreCase = true) || url.contains("c=MWEB", ignoreCase = true) ->
            "https://music.youtube.com/"
        url.contains("c=WEB", ignoreCase = true) ||
            url.contains("c=TVHTML5", ignoreCase = true) ||
            url.contains("c=VISIONOS", ignoreCase = true) ->
            "https://www.youtube.com/"
        else -> null
    }
}

class OnlineMusicRepository(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .build()

    private val fastClient = client.newBuilder()
        .connectTimeout(3_500, TimeUnit.MILLISECONDS)
        .readTimeout(5_500, TimeUnit.MILLISECONDS)
        .build()

    private val ultraFastClient = client.newBuilder()
        .connectTimeout(2_800, TimeUnit.MILLISECONDS)
        .readTimeout(4_500, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    private var cachedSpotifyToken: String = ""
    @Volatile
    private var spotifyTokenFetchedAtMs: Long = 0L

    @Volatile
    private var cachedYoutubeVisitorData: String = ""
    @Volatile
    private var youtubeVisitorFetchedAtMs: Long = 0L
    @Volatile
    private var cachedYtmApiKey: String = ""
    @Volatile
    private var cachedYtmClientVersion: String = "1.20250505.01.00"
    @Volatile
    private var cachedYtmSts: Int = 0
    @Volatile
    private var ytmConfigFetchedAtMs: Long = 0L

    @Volatile
    private var cachedInvidiousHosts: List<String> = emptyList()
    @Volatile
    private var invidiousFetchedAtMs: Long = 0L

    @Volatile
    private var cachedPipedHosts: List<String> = emptyList()
    @Volatile
    private var pipedFetchedAtMs: Long = 0L

    @Volatile
    private var cachedBilibiliCookie: String = ""
    @Volatile
    private var bilibiliCookieFetchedAtMs: Long = 0L

    @Volatile
    private var cachedSoundCloudClientId: String = ""
    @Volatile
    private var soundCloudClientIdFetchedAtMs: Long = 0L

    private val legacyLibraryFile: File get() = File(context.filesDir, "music_library_v1.json")
    private val legacyV2LibraryFile: File get() = File(context.filesDir, "music_library_v2.json")
    private val libraryFile: File get() = File(context.filesDir, "music_library_v3.json")

    private val _libraryTracks = MutableStateFlow<List<MusicTrack>>(emptyList())
    val libraryTracks: StateFlow<List<MusicTrack>> = _libraryTracks.asStateFlow()

    private val _playlists = MutableStateFlow<List<MusicPlaylist>>(emptyList())
    val playlists: StateFlow<List<MusicPlaylist>> = _playlists.asStateFlow()

    init {
        loadOrSeedLibrary()
    }

    private fun loadOrSeedLibrary() {
        if (!libraryFile.exists()) {
            val sourceLegacy = when {
                legacyV2LibraryFile.exists() -> legacyV2LibraryFile
                legacyLibraryFile.exists() -> legacyLibraryFile
                else -> null
            }
            if (sourceLegacy != null) {
                val migrated = parsePersistedLibrary(sourceLegacy, dropUnaddedSeedTracks = true)
                _libraryTracks.value = migrated.first
                _playlists.value = migrated.second.filter { pl ->
                    pl.trackIds.any { id -> _libraryTracks.value.any { it.id == id } }
                }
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
        val curatedStarterIds = if (dropUnaddedSeedTracks) {
            curatedPopularStarterTracks().mapTo(hashSetOf()) { it.id }
        } else {
            emptySet()
        }
        return try {
            val root = JSONObject(file.readText())
            val tracksArr = root.optJSONArray("tracks") ?: JSONArray()
            val loaded = mutableListOf<MusicTrack>()
            for (i in 0 until tracksArr.length()) {
                val obj = tracksArr.getJSONObject(i)
                val trackId = obj.getString("id")
                val isLiked = obj.optBoolean("isLiked", false)
                val rawLocal = obj.optString("localPath").takeIf { it.isNotBlank() }
                val rawStream = obj.optString("streamUrl", "")
                if (dropUnaddedSeedTracks && !isLiked && rawLocal == null &&
                    (trackId.startsWith("seed_") || (trackId in curatedStarterIds && rawStream.isBlank()))
                ) {
                    continue
                }
                val lyricsArr = obj.optJSONArray("syncedLyrics") ?: JSONArray()
                val lyrics = mutableListOf<LyricLine>()
                for (j in 0 until lyricsArr.length()) {
                    val l = lyricsArr.getJSONObject(j)
                    lyrics.add(LyricLine(l.getLong("timeMs"), l.getString("text")))
                }
                val expectedDurationMs = obj.optLong("durationMs", 200_000L)
                // Clean out legacy 30s preview files/URLs so only genuine full-length tracks remain cached
                val cleanLocal = rawLocal?.takeIf { path ->
                    if (path.startsWith("content://")) return@takeIf true
                    val f = File(path)
                    f.exists() && isCachedAudioValid(f, expectedDurationMs, rawStream)
                }
                val cleanStream = if (isExpiredStreamUrl(rawStream) || isShortPreviewUrl(rawStream)) {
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
                        audioSpec = obj.optString("audioSpec", "Official Master · AAC"),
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
            loaded.distinctBy { it.id } to pls.distinctBy { it.id }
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
        get() = File(context.cacheDir, "stream_cache_v3").apply { if (!exists()) mkdirs() }

    private fun isExpiredStreamUrl(url: String): Boolean {
        if (url.isBlank()) return false
        if (url.contains("googlevideo.com", ignoreCase = true)) {
            val exp = Regex("""[?&]expire=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (exp != null && exp < (System.currentTimeMillis() / 1000L) + 120L) {
                return true
            }
        }
        if (isBilibiliCdnUrl(url)) {
            if (url.contains("mirrorakam.akamaized.net", ignoreCase = true)) {
                return true
            }
            val deadline = Regex("""[?&]deadline=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (deadline != null && deadline < (System.currentTimeMillis() / 1000L) + 120L) {
                return true
            }
        }
        return false
    }

    private fun isShortPreviewUrl(url: String): Boolean {
        return url.isBlank() ||
            isExpiredStreamUrl(url) ||
            url.contains("itunes.apple.com", ignoreCase = true) ||
            url.contains("audio-ssl.itunes.apple.com", ignoreCase = true) ||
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
        if (!file.exists() || file.length() < 48_000L) return false
        if (isShortPreviewUrl(sourceUrl) && sourceUrl.isNotBlank()) return false
        val actualDur = readLocalAudioDurationMs(file)
        if (actualDur <= 0L) return false
        // Reject any 30-second or partial clip whenever track is expected to be a full song (>= 70s)
        val minRequired = if (expectedDurationMs >= 70_000L) 60_000L else (expectedDurationMs * 0.75).toLong()
        if (actualDur < minRequired) return false
        return true
    }

    suspend fun hydrateUnresolvedLibraryTracks() = withContext(Dispatchers.IO) {
        val current = _libraryTracks.value
        val toHydrate = current.filter {
            it.localPath == null && (it.artworkUrl.isBlank() || it.durationMs <= 0L)
        }.take(16)
        if (toHydrate.isEmpty()) return@withContext

        coroutineScope {
            val updatedMap = toHydrate.map { track ->
                async {
                    val query = "${track.title} ${track.artist}".trim()
                    val found = kotlinx.coroutines.withTimeoutOrNull(2_400L) {
                        searchDeezerTracks(query, limit = 2, allowVariants = true).firstOrNull()
                            ?: searchItunesTracks(query, limit = 2, allowVariants = true).firstOrNull()
                            ?: MusicStreamProviders.searchJioSaavnDirect(ultraFastClient, query, limit = 2, allowVariants = true).firstOrNull()
                    }
                    if (found != null) {
                        track.id to track.copy(
                            artworkUrl = track.artworkUrl.ifBlank { found.artworkUrl },
                            durationMs = if (track.durationMs <= 0L && found.durationMs > 0L) found.durationMs else track.durationMs,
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

    fun hasValidDirectStream(track: MusicTrack): Boolean {
        if (!track.localPath.isNullOrBlank()) {
            if (track.localPath.startsWith("content://")) return true
            val f = File(track.localPath)
            if (f.exists() && f.length() > 8_192L) return true
        }
        return track.streamUrl.startsWith("http", ignoreCase = true) && !isShortPreviewUrl(track.streamUrl)
    }

    private suspend fun raceNonNullTracks(
        timeoutMs: Long,
        vararg producers: suspend () -> MusicTrack?
    ): MusicTrack? = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
        val channel = Channel<MusicTrack?>(producers.size)
        val raceJob = SupervisorJob(coroutineContext[Job])
        val raceScope = CoroutineScope(coroutineContext + raceJob)
        try {
            producers.forEach { producer ->
                raceScope.launch {
                    val item = runCatching { producer() }.getOrNull()
                        ?.takeIf { it.streamUrl.isNotBlank() && !isShortPreviewUrl(it.streamUrl) }
                    channel.trySend(item)
                }
            }
            repeat(producers.size) {
                val item = channel.receive()
                if (item != null) return@withTimeoutOrNull item
            }
            null
        } finally {
            raceJob.cancel()
            channel.close()
        }
    }

    suspend fun resolvePlayableTrack(
        track: MusicTrack,
        forceRefresh: Boolean = false,
        excludeUrls: Set<String> = emptySet()
    ): MusicTrack = withContext(Dispatchers.IO) {
        var resolved = if (forceRefresh) track.copy(streamUrl = "") else track
        val needsResolve = resolved.localPath == null &&
            (forceRefresh || resolved.streamUrl.isBlank() || isShortPreviewUrl(resolved.streamUrl) ||
                isExpiredStreamUrl(resolved.streamUrl) || resolved.streamUrl in excludeUrls)

        if (needsResolve) {
            val matchExpectedDur = if (resolved.album.contains("Charts", true) && resolved.durationMs == 205_000L) {
                0L
            } else {
                resolved.durationMs
            }

            val matchedTrack = raceNonNullTracks(
                12_000L,
                {
                    if (resolved.id.startsWith("td_")) {
                        val tidalId = resolved.id.removePrefix("td_")
                        MusicStreamProviders.resolveTidalStreamUrl(ultraFastClient, tidalId)
                            ?.takeIf { it !in excludeUrls }
                            ?.let { resolved.copy(streamUrl = it, audioSpec = "Tidal Hi-Fi · AAC/FLAC") }
                    } else {
                        MusicStreamProviders.findTidalHiFiMatch(
                            ultraFastClient,
                            resolved.title,
                            resolved.artist,
                            matchExpectedDur
                        )?.takeIf { it.streamUrl !in excludeUrls }
                    }
                },
                {
                    if (resolved.id.startsWith("kw_")) {
                        val rid = resolved.id.removePrefix("kw_")
                        MusicStreamProviders.resolveKuwoStreamUrls(ultraFastClient, rid)
                            .firstOrNull { url ->
                                url !in excludeUrls && MusicStreamProviders.verifyPlayableStreamUrl(
                                    ultraFastClient,
                                    url,
                                    minTotalBytes = 550_000L
                                )
                            }?.let { resolved.copy(streamUrl = it, audioSpec = "Studio MP3 · Full") }
                    } else {
                        MusicStreamProviders.findKuwoBestMatch(
                            ultraFastClient,
                            resolved.title,
                            resolved.artist,
                            matchExpectedDur
                        )?.takeIf { it.streamUrl !in excludeUrls }
                    }
                },
                {
                    if (resolved.id.startsWith("bili_")) {
                        val bvid = resolved.id.removePrefix("bili_")
                        resolveBilibiliPlayableUrls(bvid).firstOrNull { url ->
                            url !in excludeUrls && MusicStreamProviders.verifyPlayableStreamUrl(
                                http = ultraFastClient,
                                url = url,
                                userAgent = DESKTOP_WEB_UA,
                                referer = BILIBILI_ORIGIN,
                                cookie = cachedBilibiliCookie
                            )
                        }?.let { resolved.copy(streamUrl = it, audioSpec = "Full Studio · AAC") }
                    } else {
                        findBilibiliFullMatch(
                            resolved.title,
                            resolved.artist,
                            matchExpectedDur
                        )?.takeIf { it.streamUrl !in excludeUrls }
                    }
                },
                {
                    findJioSaavnCandidates(resolved.title, resolved.artist, matchExpectedDur, limit = 3)
                        .firstNotNullOfOrNull { cand ->
                            val working = MusicStreamProviders.jioSaavnFallbackUrls(cand.streamUrl)
                                .firstOrNull { url ->
                                    url !in excludeUrls && MusicStreamProviders.verifyPlayableStreamUrl(
                                        ultraFastClient,
                                        url,
                                        minTotalBytes = 520_000L
                                    )
                                }
                            working?.let { cand.copy(streamUrl = it) }
                        }
                },
                {
                    if (resolved.id.startsWith("sc_")) {
                        val rawSc = track.streamUrl.takeIf { it.startsWith("sc_hls://") }
                        val unwrapped = rawSc?.let { unwrapDirectPlayableUrl(it) }
                        if (!unwrapped.isNullOrBlank() && unwrapped !in excludeUrls &&
                            MusicStreamProviders.verifyPlayableStreamUrl(ultraFastClient, unwrapped, userAgent = DESKTOP_WEB_UA)
                        ) {
                            resolved.copy(streamUrl = unwrapped, audioSpec = "SoundCloud · Full AAC")
                        } else {
                            findSoundCloudFullMatch(resolved.title, resolved.artist, matchExpectedDur)
                                ?.takeIf { it.streamUrl !in excludeUrls }
                        }
                    } else {
                        findSoundCloudFullMatch(resolved.title, resolved.artist, matchExpectedDur)
                            ?.takeIf { it.streamUrl !in excludeUrls }
                    }
                },
                {
                    if (resolved.id.startsWith("aud_")) {
                        val audId = resolved.id.removePrefix("aud_")
                        val directUrl = "https://api.audius.co/v1/tracks/$audId/stream?app_name=Syrion"
                        if (directUrl !in excludeUrls &&
                            MusicStreamProviders.verifyPlayableStreamUrl(ultraFastClient, directUrl, minTotalBytes = 520_000L)
                        ) {
                            resolved.copy(streamUrl = directUrl, audioSpec = "Audius · MP3 Stream")
                        } else {
                            MusicStreamProviders.findAudiusBestMatch(
                                ultraFastClient,
                                resolved.title,
                                resolved.artist,
                                matchExpectedDur
                            )?.takeIf { it.streamUrl !in excludeUrls }
                        }
                    } else {
                        MusicStreamProviders.findAudiusBestMatch(
                            ultraFastClient,
                            resolved.title,
                            resolved.artist,
                            matchExpectedDur
                        )?.takeIf { it.streamUrl !in excludeUrls }
                    }
                },
                {
                    if (resolved.id.startsWith("ia_")) {
                        MusicStreamProviders.resolveArchiveOrgStreamInfo(
                            http = ultraFastClient,
                            identifier = resolved.id,
                            targetTitle = resolved.title,
                            expectedDurationMs = matchExpectedDur
                        )?.let { (url, durMs) ->
                            if (url !in excludeUrls &&
                                MusicStreamProviders.verifyPlayableStreamUrl(ultraFastClient, url, minTotalBytes = 520_000L)
                            ) {
                                resolved.copy(
                                    streamUrl = url,
                                    durationMs = if (resolved.durationMs <= 0L && durMs > 0L) durMs else resolved.durationMs,
                                    audioSpec = "Archive · Full Audio"
                                )
                            } else null
                        }
                    } else {
                        MusicStreamProviders.findArchiveOrgBestMatch(
                            ultraFastClient,
                            resolved.title,
                            resolved.artist,
                            matchExpectedDur
                        )?.takeIf { it.streamUrl !in excludeUrls }
                    }
                }
            )

            if (matchedTrack != null && matchedTrack.streamUrl.isNotBlank() && !isShortPreviewUrl(matchedTrack.streamUrl)) {
                val unwrapped = unwrapDirectPlayableUrl(matchedTrack.streamUrl) ?: matchedTrack.streamUrl
                if (unwrapped !in excludeUrls) {
                    resolved = resolved.copy(
                        artworkUrl = resolved.artworkUrl.ifBlank { matchedTrack.artworkUrl },
                        streamUrl = unwrapped,
                        durationMs = if (resolved.durationMs <= 0L) matchedTrack.durationMs else resolved.durationMs,
                        audioSpec = matchedTrack.audioSpec.ifBlank { resolved.audioSpec }
                    )
                }
            }
        } else if (resolved.streamUrl.isNotBlank() && !resolved.streamUrl.startsWith("http", ignoreCase = true)) {
            unwrapDirectPlayableUrl(resolved.streamUrl)?.let { direct ->
                resolved = resolved.copy(streamUrl = direct)
            }
        }

        if (_libraryTracks.value.any { it.id == resolved.id }) {
            _libraryTracks.value = _libraryTracks.value.map { if (it.id == resolved.id) resolved else it }
            saveLibrarySync()
        }
        resolved
    }

    suspend fun fetchAndAttachLyricsIfMissing(track: MusicTrack): MusicTrack? = withContext(Dispatchers.IO) {
        if (track.syncedLyrics.isNotEmpty() || track.plainLyrics.isNotBlank()) return@withContext null
        val lyrics = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
            fetchLyricsFromLrclib(track.title, track.artist)
        } ?: return@withContext null
        if (lyrics.first.isEmpty() && lyrics.second.isBlank()) return@withContext null
        val updated = track.copy(syncedLyrics = lyrics.first, plainLyrics = lyrics.second)
        if (_libraryTracks.value.any { it.id == updated.id }) {
            _libraryTracks.value = _libraryTracks.value.map { if (it.id == updated.id) updated else it }
            saveLibrarySync()
        }
        updated
    }

    private fun unwrapDirectPlayableUrl(rawUrl: String): String? {
        if (rawUrl.startsWith("http://", ignoreCase = true) || rawUrl.startsWith("https://", ignoreCase = true)) {
            return rawUrl.takeIf { !isShortPreviewUrl(it) && !isExpiredStreamUrl(it) }
        }
        if (rawUrl.startsWith("yt_hls://")) {
            return rawUrl.removePrefix("yt_hls://").takeIf { it.startsWith("http") }
        }
        if (rawUrl.startsWith("sc_hls://")) {
            val encodedTranscodingUrl = rawUrl.substringAfter("u=", "")
            val transcodingUrl = runCatching { URLDecoder.decode(encodedTranscodingUrl, "UTF-8") }.getOrDefault("")
            if (!transcodingUrl.startsWith("http")) return null
            val cid = ensureSoundCloudClientId()
            if (cid.isBlank()) return null
            val sep = if ('?' in transcodingUrl) '&' else '?'
            return runCatching {
                val trReq = Request.Builder()
                    .url("$transcodingUrl${sep}client_id=$cid")
                    .header("User-Agent", DESKTOP_WEB_UA)
                    .build()
                fastClient.newCall(trReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    JSONObject(resp.body?.string().orEmpty()).optString("url", "").takeIf { it.startsWith("http") }
                }
            }.getOrNull()
        }
        if (rawUrl.startsWith("bili_full://")) {
            val bvid = rawUrl.removePrefix("bili_full://").substringBefore("?")
            val candidates = resolveBilibiliPlayableUrls(bvid)
            return candidates.firstOrNull { url ->
                MusicStreamProviders.verifyPlayableStreamUrl(
                    http = ultraFastClient,
                    url = url,
                    userAgent = DESKTOP_WEB_UA,
                    referer = BILIBILI_ORIGIN,
                    cookie = cachedBilibiliCookie
                )
            } ?: candidates.firstOrNull()
        }
        return null
    }

    /**
     * Resolves and caches ONLY genuine full-length official audio locally (never falls back to 30s previews).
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

        val matchDur = if (track.album.contains("Charts", true) && track.durationMs == 205_000L) 0L else track.durationMs
        coroutineScope {
            val tidalDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(3_600L) {
                    listOfNotNull(MusicStreamProviders.findTidalHiFiMatch(ultraFastClient, track.title, track.artist, matchDur))
                }.orEmpty()
            }
            val kuwoDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(3_600L) {
                    listOfNotNull(MusicStreamProviders.findKuwoBestMatch(ultraFastClient, track.title, track.artist, matchDur))
                }.orEmpty()
            }
            val biliDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(4_200L) {
                    listOfNotNull(findBilibiliFullMatch(track.title, track.artist, matchDur))
                }.orEmpty()
            }
            val saavnDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(3_200L) {
                    findJioSaavnCandidates(track.title, track.artist, matchDur, limit = 3)
                }.orEmpty()
            }
            val soundCloudDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(3_600L) {
                    listOfNotNull(findSoundCloudFullMatch(track.title, track.artist, matchDur))
                }.orEmpty()
            }
            val audiusDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(3_200L) {
                    listOfNotNull(MusicStreamProviders.findAudiusBestMatch(ultraFastClient, track.title, track.artist, matchDur))
                }.orEmpty()
            }
            val archiveDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(3_800L) {
                    listOfNotNull(MusicStreamProviders.findArchiveOrgBestMatch(ultraFastClient, track.title, track.artist, matchDur))
                }.orEmpty()
            }

            candidates += tidalDeferred.await()
            candidates += kuwoDeferred.await()
            candidates += biliDeferred.await()
            candidates += saavnDeferred.await()
            candidates += soundCloudDeferred.await()
            candidates += audiusDeferred.await()
            candidates += archiveDeferred.await()
        }

        val requireFull = track.durationMs >= 70_000L || track.durationMs <= 0L
        for (candidate in candidates.distinctBy { it.streamUrl }) {
            val url = candidate.streamUrl
            if (url.isBlank() || isShortPreviewUrl(url) || isExpiredStreamUrl(url)) continue
            val ok = downloadAudioToCache(
                url = url,
                target = cachedFile,
                requireFullLength = requireFull
            )
            if (ok) {
                trimStreamCache()
                val localDur = readLocalAudioDurationMs(cachedFile)
                val updated = track.copy(
                    artworkUrl = track.artworkUrl.ifBlank { candidate.artworkUrl },
                    streamUrl = url,
                    localPath = cachedFile.absolutePath,
                    durationMs = if (localDur > 0L) localDur else if (track.durationMs <= 0L) candidate.durationMs else track.durationMs,
                    audioSpec = candidate.audioSpec.ifBlank { track.audioSpec }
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
        requireFullLength: Boolean = true
    ): Boolean {
        return try {
            if (url.startsWith("yt_hls://")) {
                return downloadHlsPlaylistToCache(
                    playlistUrl = url.removePrefix("yt_hls://"),
                    target = target,
                    requireFullLength = requireFullLength,
                    userAgent = IOS_YT_UA
                )
            }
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
            if (url.contains(".m3u8", ignoreCase = true)) {
                return downloadHlsPlaylistToCache(
                    playlistUrl = url,
                    target = target,
                    requireFullLength = requireFullLength,
                    userAgent = IOS_YT_UA
                )
            }
            val referer = if (isBilibiliCdnUrl(url)) BILIBILI_ORIGIN else null
            val urlsToTry = if (url.contains("saavncdn.com", ignoreCase = true)) {
                MusicStreamProviders.jioSaavnFallbackUrls(url)
            } else {
                listOf(url)
            }
            urlsToTry.any { candidateUrl ->
                downloadSingleHttpToCache(candidateUrl, target, requireFullLength, referer = referer)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Stream cache download failed for $url", e)
            false
        }
    }

    private fun isBilibiliCdnUrl(url: String): Boolean =
        url.contains("bilivideo.", ignoreCase = true) ||
            url.contains("akamaized.net", ignoreCase = true) ||
            url.contains("acgvideo.", ignoreCase = true) ||
            url.contains("hdslb.com", ignoreCase = true) ||
            url.contains("szbdyd.com", ignoreCase = true)

    private fun downloadSingleHttpToCache(
        url: String,
        target: File,
        requireFullLength: Boolean,
        referer: String? = null,
        cookie: String? = null
    ): Boolean {
        return try {
            val ua = resolveYoutubeUserAgentForUrl(url)
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Accept", "*/*")
            val effectiveReferer = referer ?: resolveYoutubeRefererForUrl(url)
            if (!effectiveReferer.isNullOrBlank()) {
                reqBuilder.header("Referer", effectiveReferer)
            }
            if (isBilibiliCdnUrl(url)) {
                if (effectiveReferer.isNullOrBlank()) reqBuilder.header("Referer", BILIBILI_ORIGIN)
                reqBuilder.header("Origin", "https://www.bilibili.com")
                reqBuilder.header("Range", "bytes=0-")
            }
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
                if (temp.exists() && temp.length() > 48_000L) {
                    val durMs = readLocalAudioDurationMs(temp)
                    if (durMs <= 0L || (requireFullLength && durMs < 60_000L)) {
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

    private fun downloadHlsPlaylistToCache(
        playlistUrl: String,
        target: File,
        requireFullLength: Boolean,
        userAgent: String
    ): Boolean {
        return try {
            val masterText = client.newCall(
                Request.Builder().url(playlistUrl).header("User-Agent", userAgent).build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return false
                resp.body?.string().orEmpty()
            }
            if (masterText.isBlank()) return false

            // Resolve best audio media playlist if master manifest
            var mediaPlaylistText = masterText
            val audioUriMatch = Regex("""#EXT-X-MEDIA:[^\n]*TYPE=AUDIO[^\n]*URI="([^"]+)"""").find(masterText)
                ?: Regex("""https?://[^\s\n]+""").find(
                    masterText.lines().dropWhile { !it.startsWith("#EXT-X-STREAM-INF") }.drop(1).firstOrNull().orEmpty()
                )
            val subPlaylistUrl = audioUriMatch?.groupValues?.getOrNull(1)
                ?: audioUriMatch?.value
            if (!subPlaylistUrl.isNullOrBlank() && subPlaylistUrl.startsWith("http") && !masterText.contains("#EXTINF:")) {
                mediaPlaylistText = client.newCall(
                    Request.Builder().url(subPlaylistUrl).header("User-Agent", userAgent).build()
                ).execute().use { resp ->
                    if (!resp.isSuccessful) return false
                    resp.body?.string().orEmpty()
                }
            }

            val initMapUrl = Regex("""#EXT-X-MAP:[^\n]*URI="([^"]+)"""")
                .find(mediaPlaylistText)?.groupValues?.getOrNull(1)
                ?.takeIf { it.startsWith("http") }

            val segments = mediaPlaylistText.lines()
                .map { it.trim() }
                .filter { it.startsWith("http") }
            if (segments.isEmpty()) return false

            val temp = File(target.parentFile, "${target.name}.tmp")
            temp.outputStream().use { out ->
                if (!initMapUrl.isNullOrBlank()) {
                    fastClient.newCall(
                        Request.Builder().url(initMapUrl).header("User-Agent", userAgent).build()
                    ).execute().use { initResp ->
                        if (initResp.isSuccessful) {
                            initResp.body?.byteStream()?.use { it.copyTo(out) }
                        }
                    }
                }
                for (segUrl in segments) {
                    fastClient.newCall(
                        Request.Builder().url(segUrl).header("User-Agent", userAgent).build()
                    ).execute().use { segResp ->
                        if (!segResp.isSuccessful) {
                            temp.delete()
                            return false
                        }
                        segResp.body?.byteStream()?.use { it.copyTo(out) }
                    }
                }
            }
            if (temp.exists() && temp.length() > 48_000L) {
                val durMs = readLocalAudioDurationMs(temp)
                if (durMs <= 0L || (requireFullLength && durMs < 60_000L)) {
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
            Log.w(TAG, "HLS audio download failed", e)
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
            val transcodingUrl = URLDecoder.decode(encodedTranscodingUrl, "UTF-8")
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
            downloadHlsPlaylistToCache(m3u8Url, target, requireFullLength, DESKTOP_WEB_UA)
        } catch (e: Exception) {
            Log.w(TAG, "SoundCloud HLS download failed", e)
            false
        }
    }

    private fun trimStreamCache() {
        runCatching {
            val files = streamCacheDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
            if (files.size > 16) {
                files.drop(16).forEach { it.delete() }
            }
        }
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

    fun updateTrackLyrics(
        track: MusicTrack,
        syncedLyrics: List<LyricLine>,
        plainLyrics: String
    ): MusicTrack {
        val cleanPlain = plainLyrics.ifBlank {
            syncedLyrics.joinToString("\n") { it.text }
        }
        val updated = track.copy(
            syncedLyrics = syncedLyrics.sortedBy { it.timeMs },
            plainLyrics = cleanPlain
        )
        addOrUpdateTrack(updated)
        return updated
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

    fun removeTracksFromLibrary(trackIds: Set<String>): Int {
        if (trackIds.isEmpty()) return 0
        val current = _libraryTracks.value
        val toRemove = current.filter { it.id in trackIds }
        if (toRemove.isEmpty()) return 0

        toRemove.forEach { track ->
            val path = track.localPath
            if (!path.isNullOrBlank() && !path.startsWith("content://")) {
                runCatching {
                    val file = File(path)
                    if (file.exists() && file.parentFile?.absolutePath == streamCacheDir.absolutePath) {
                        file.delete()
                    }
                }
            }
        }

        _libraryTracks.value = current.filterNot { it.id in trackIds }
        _playlists.value = _playlists.value.map { pl ->
            pl.copy(trackIds = pl.trackIds.filterNot { it in trackIds })
        }
        saveLibrarySync()
        return toRemove.size
    }

    fun deletePlaylist(playlistId: String) {
        _playlists.value = _playlists.value.filterNot { it.id == playlistId }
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
                ?: searchJioSaavnOfficial("$title $artist", 1).firstOrNull()?.artworkUrl.orEmpty()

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

    /**
     * Fast official-catalog + lyric search (Deezer API, iTunes API, Spotify Pathfinder, JioSaavn Direct, SoundCloud, Audius, LRCLIB):
     * - Zero 30-second previews are ever stored or returned.
     */
    suspend fun searchOnlineMusic(query: String, lyricsOnly: Boolean = false): List<MusicTrack> =
        withContext(Dispatchers.IO) {
            val cleanQuery = query.trim()
            if (cleanQuery.isBlank()) return@withContext emptyList()
            val allowVariants = isLikelyNonOriginalVariant(cleanQuery)
            val wordCount = cleanQuery.split(Regex("""\s+""")).count { it.isNotBlank() }

            coroutineScope {
                val deezerDeferred = async {
                    if (!lyricsOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(2_600L) {
                            searchDeezerTracks(cleanQuery, limit = 25, allowVariants = allowVariants)
                        }.orEmpty()
                    } else emptyList()
                }
                val itunesDeferred = async {
                    if (!lyricsOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(2_600L) {
                            searchItunesTracks(cleanQuery, limit = 25, allowVariants = allowVariants)
                        }.orEmpty()
                    } else emptyList()
                }
                val spotifyDeferred = async<List<MusicTrack>> {
                    if (!lyricsOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(2_600L) {
                            searchSpotifyPathfinder(cleanQuery, limit = 15)
                        }.orEmpty()
                    } else emptyList()
                }
                val tidalDeferred = async {
                    if (!lyricsOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(2_800L) {
                            MusicStreamProviders.searchTidalHiFi(ultraFastClient, cleanQuery, limit = 14, allowVariants = allowVariants)
                        }.orEmpty()
                    } else emptyList()
                }
                val kuwoDeferred = async {
                    if (!lyricsOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(2_500L) {
                            MusicStreamProviders.searchKuwoTracks(ultraFastClient, cleanQuery, limit = 12, allowVariants = allowVariants)
                        }.orEmpty()
                    } else emptyList()
                }
                val saavnDeferred = async {
                    if (!lyricsOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(2_500L) {
                            searchJioSaavnOfficial(cleanQuery, limit = 15)
                        }.orEmpty()
                    } else emptyList()
                }
                val soundCloudDeferred = async {
                    if (!lyricsOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(2_500L) {
                            searchSoundCloudCatalog(cleanQuery, limit = 12, allowVariants = allowVariants)
                        }.orEmpty()
                    } else emptyList()
                }
                val audiusDeferred = async {
                    if (!lyricsOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(2_500L) {
                            MusicStreamProviders.searchAudiusTracks(ultraFastClient, cleanQuery, limit = 12, allowVariants = allowVariants)
                        }.orEmpty()
                    } else emptyList()
                }
                val archiveDeferred = async {
                    if (!lyricsOnly) {
                        kotlinx.coroutines.withTimeoutOrNull(2_800L) {
                            MusicStreamProviders.searchArchiveOrgAudio(ultraFastClient, cleanQuery, limit = 8, allowVariants = allowVariants)
                        }.orEmpty()
                    } else emptyList()
                }
                val lyricDeferred = async {
                    if (lyricsOnly || wordCount >= 5) {
                        kotlinx.coroutines.withTimeoutOrNull(3_200L) {
                            searchByLyrics(cleanQuery, limit = 12)
                        }.orEmpty()
                    } else emptyList()
                }

                val ranked = rankOnlineSearchResults(
                    query = cleanQuery,
                    lyricsOnly = lyricsOnly,
                    allowVariants = allowVariants,
                    deezerTracks = deezerDeferred.await(),
                    itunesTracks = itunesDeferred.await(),
                    spotifyTracks = spotifyDeferred.await(),
                    tidalTracks = tidalDeferred.await(),
                    kuwoTracks = kuwoDeferred.await(),
                    saavnTracks = saavnDeferred.await(),
                    soundCloudTracks = soundCloudDeferred.await(),
                    audiusTracks = audiusDeferred.await(),
                    archiveTracks = archiveDeferred.await(),
                    lyricTracks = lyricDeferred.await()
                )
                if (ranked.isNotEmpty()) return@coroutineScope ranked
            }

            searchByLyrics(cleanQuery, limit = 15)
        }

    suspend fun searchByLyrics(query: String, limit: Int = 12): List<MusicTrack> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        val allowVariants = isLikelyNonOriginalVariant(cleanQuery)
        val candidates = searchLyricsCandidates(cleanQuery)
            .filter { it.plainLyrics.isNotBlank() || it.syncedLyricsRaw.isNotBlank() }
            .filter { allowVariants || !isLikelyNonOriginalVariant("${it.title} ${it.artist} ${it.album}") }
            .sortedByDescending { scoreLrcCandidate(it, cleanQuery) }
            .distinctBy { "${normalizeKeyText(it.title)}_${normalizeArtistKey(it.artist)}" }
            .take(limit)

        if (candidates.isEmpty()) return@withContext emptyList()

        coroutineScope {
            candidates.mapIndexed { idx, cand ->
                async {
                    val q = "${cand.title} ${cand.artist}".trim()
                    val expectedDurMs = cand.durationSec * 1000L
                    val officialMeta = if (idx < 4) {
                        kotlinx.coroutines.withTimeoutOrNull(2_200L) {
                            val pool = searchDeezerTracks(q, limit = 2, allowVariants = allowVariants) +
                                searchItunesTracks(q, limit = 2, allowVariants = allowVariants)
                            pool.filter { meta ->
                                val s = scoreTrackMatch(meta, cand.title, cand.artist, expectedDurMs)
                                s >= 18 && (allowVariants || !isLikelyNonOriginalVariant("${meta.title} ${meta.artist} ${meta.album}"))
                            }.maxByOrNull { scoreTrackMatch(it, cand.title, cand.artist, expectedDurMs) }
                        }
                    } else null

                    val snippet = extractMatchingLyricSnippet(
                        plainLyrics = cand.plainLyrics,
                        syncedRaw = cand.syncedLyricsRaw,
                        query = cleanQuery
                    )
                    val parsedSynced = parseLrc(cand.syncedLyricsRaw)
                    MusicTrack(
                        id = officialMeta?.id ?: "lrc_${cand.id}",
                        title = officialMeta?.title?.ifBlank { cand.title } ?: cand.title,
                        artist = officialMeta?.artist?.ifBlank { cand.artist } ?: cand.artist,
                        album = officialMeta?.album?.ifBlank { cand.album } ?: cand.album,
                        durationMs = if (cand.durationSec > 0L) cand.durationSec * 1000L else officialMeta?.durationMs ?: 205_000L,
                        artworkUrl = officialMeta?.artworkUrl.orEmpty(),
                        streamUrl = officialMeta?.streamUrl.orEmpty(),
                        genre = officialMeta?.genre ?: "Lirik",
                        audioSpec = officialMeta?.audioSpec ?: "Official Master · Full",
                        isHiRes = true,
                        syncedLyrics = parsedSynced,
                        plainLyrics = cand.plainLyrics,
                        matchedLyricSnippet = snippet
                    )
                }
            }.awaitAll()
                .distinctBy { it.id }
        }
    }

    suspend fun fetchChartByGenre(genre: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        val searchQuery = when (genre) {
            "Pop" -> "The Weeknd Billie Eilish Sabrina Carpenter"
            "Hip-Hop" -> "Kendrick Lamar Travis Scott Drake"
            "Rock" -> "Linkin Park Bring Me The Horizon Green Day"
            "EDM" -> "Calvin Harris Martin Garrix Zedd"
            "R&B" -> "SZA Frank Ocean Daniel Caesar"
            "K-Pop" -> "NewJeans aespa BTS"
            else -> "Lady Gaga Bruno Mars The Weeknd"
        }
        coroutineScope {
            val deezerDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(2_600L) {
                    searchDeezerTracks(searchQuery, limit = 14, allowVariants = false)
                }.orEmpty()
            }
            val itunesDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(2_600L) {
                    searchItunesTracks(searchQuery, limit = 14, allowVariants = false)
                }.orEmpty()
            }
            val saavnDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(2_400L) {
                    MusicStreamProviders.searchJioSaavnDirect(ultraFastClient, searchQuery, limit = 10, allowVariants = false)
                }.orEmpty()
            }
            val scDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(2_400L) {
                    searchSoundCloudCatalog(searchQuery, limit = 8, allowVariants = false)
                }.orEmpty()
            }

            (deezerDeferred.await() + itunesDeferred.await() + saavnDeferred.await() + scDeferred.await())
                .filter { !isLikelyNonOriginalVariant("${it.title} ${it.artist}") }
                .distinctBy { it.id }
                .distinctBy { "${normalizeKeyText(it.title)}_${normalizeArtistKey(it.artist)}" }
        }
    }

    suspend fun fetchDeezerChart(): List<MusicTrack> = withContext(Dispatchers.IO) {
        coroutineScope {
            val deezerChartDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                    fetchDeezerGlobalCharts()
                }.orEmpty()
            }
            val appleIdChartsDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                    fetchAppleMusicTopCharts(APPLE_RSS_ID_CHARTS_URL, genreLabel = "Indonesia Top", limit = 20)
                }.orEmpty()
            }
            val appleUsChartsDeferred = async {
                kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                    fetchAppleMusicTopCharts(APPLE_RSS_US_CHARTS_URL, genreLabel = "Global Top", limit = 20)
                }.orEmpty()
            }

            val starterHits = curatedPopularStarterTracks()
            val dzCharts = deezerChartDeferred.await()
            val appleId = appleIdChartsDeferred.await()
            val appleUs = appleUsChartsDeferred.await()

            val chartBuckets = listOf(
                starterHits.take(6),
                dzCharts,
                appleId,
                appleUs,
                starterHits.drop(6)
            )
            val interleavedCharts = buildList {
                val maxBucket = chartBuckets.maxOfOrNull { it.size } ?: 0
                for (i in 0 until maxBucket) {
                    chartBuckets.forEach { bucket ->
                        bucket.getOrNull(i)?.let { add(it) }
                    }
                }
            }
            val combined = interleavedCharts
                .filter { !isLikelyNonOriginalVariant("${it.title} ${it.artist}") }
                .distinctBy { it.id }
                .distinctBy { "${normalizeKeyText(it.title)}_${normalizeArtistKey(it.artist)}" }
                .take(45)
            if (combined.isNotEmpty()) {
                return@coroutineScope combined
            }
        }
        curatedPopularStarterTracks()
    }

    // --- 1. JioSaavn Direct Official Web API (320kbps AAC via DES-ECB) ---

    private fun searchJioSaavnOfficial(query: String, limit: Int): List<MusicTrack> {
        val allowVariants = isLikelyNonOriginalVariant(query)
        val direct = MusicStreamProviders.searchJioSaavnDirect(ultraFastClient, query, limit, allowVariants)
        if (direct.isNotEmpty()) return direct

        val encoded = URLEncoder.encode(query, "UTF-8")
        try {
            val req = Request.Builder()
                .url("https://saavn.sumit.co/api/search/songs?query=$encoded&limit=$limit")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "application/json")
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val parsed = parseJioSaavnSongs(resp.body?.string().orEmpty(), allowVariants)
                    if (parsed.isNotEmpty()) return parsed.take(limit)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "JioSaavn fallback query failed", e)
        }
        return emptyList()
    }

    private fun findJioSaavnBestMatch(title: String, artist: String, expectedDurationMs: Long): MusicTrack? =
        findJioSaavnCandidates(title, artist, expectedDurationMs, limit = 1).firstOrNull()

    private fun findJioSaavnCandidates(
        title: String,
        artist: String,
        expectedDurationMs: Long,
        limit: Int
    ): List<MusicTrack> {
        val firstArtist = artist.split(",", "&", "feat.", "ft.").firstOrNull()?.trim().orEmpty()
        val normTitle = normalizeKeyText(title)
        val normArtist = normalizeArtistKey(firstArtist)
        val raw = searchJioSaavnOfficial("$title $firstArtist".trim(), limit = 10)
            .ifEmpty {
                if (firstArtist.isNotBlank()) searchJioSaavnOfficial(title.trim(), limit = 10)
                else emptyList()
            }

        return raw
            .filter { cand ->
                if (cand.streamUrl.isBlank()) return@filter false
                if (cand.durationMs < 70_000L) return@filter false
                val ct = normalizeKeyText(cand.title)
                val ca = normalizeArtistKey(cand.artist)
                val titleMatches = normTitle.isBlank() || ct.contains(normTitle) || normTitle.contains(ct)
                val artistMatches = normArtist.isBlank() || (ca.isNotBlank() && (ca.contains(normArtist) || normArtist.contains(ca)))
                titleMatches && artistMatches
            }
            .sortedByDescending { scoreTrackMatch(it, title, artist, expectedDurationMs) }
            .take(limit)
    }

    // --- 2. Spotify Web Pathfinder & Official Charts (Official Catalog Metadata) ---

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

                fastClient.newCall(req).execute().use { resp ->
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
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                parseSpotifyChartsResponse(resp.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Spotify Charts fetch failed", e)
            emptyList()
        }
    }

    private fun fetchSpotifyTrackMetadata(spotifyTrackId: String): MusicTrack? {
        val cleanId = spotifyTrackId.removePrefix("sp_").removePrefix("spotify:track:").trim()
        if (cleanId.isBlank()) return null
        return runCatching {
            val req = Request.Builder()
                .url("$SPOTIFY_TRACK_EMBED_BASE_URL$cleanId")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseSpotifyEmbedTrackHtml(resp.body?.string().orEmpty(), cleanId)
            }
        }.getOrNull()
    }

    private fun fetchAppleMusicTopCharts(
        feedUrl: String,
        genreLabel: String,
        limit: Int = 20
    ): List<MusicTrack> {
        return runCatching {
            val req = Request.Builder()
                .url(feedUrl)
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "application/json")
                .build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                parseAppleRssChartResponse(resp.body?.string().orEmpty(), genreLabel, limit)
            }
        }.onFailure { e ->
            Log.w(TAG, "Apple Music RSS charts fetch failed", e)
        }.getOrDefault(emptyList())
    }

    // --- 2B. Deezer & iTunes Official Fast Catalog Search & Charts ---

    private fun searchDeezerTracks(query: String, limit: Int, allowVariants: Boolean): List<MusicTrack> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return runCatching {
            val req = Request.Builder()
                .url("$DEEZER_SEARCH_URL$encoded")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "application/json")
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                parseDeezerTracksResponse(resp.body?.string().orEmpty(), genreLabel = "Official", allowVariants = allowVariants, limit = limit)
            }
        }.onFailure { e ->
            Log.w(TAG, "Deezer search failed for $query", e)
        }.getOrDefault(emptyList())
    }

    private fun fetchDeezerGlobalCharts(): List<MusicTrack> {
        return runCatching {
            val req = Request.Builder()
                .url(DEEZER_CHART_URL)
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "application/json")
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                parseDeezerTracksResponse(resp.body?.string().orEmpty(), genreLabel = "Global Top", allowVariants = false, limit = 30)
            }
        }.onFailure { e ->
            Log.w(TAG, "Deezer chart fetch failed", e)
        }.getOrDefault(emptyList())
    }

    private fun searchItunesTracks(query: String, limit: Int, allowVariants: Boolean): List<MusicTrack> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return runCatching {
            val req = Request.Builder()
                .url("$ITUNES_SEARCH_URL$encoded&country=ID")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "application/json")
                .build()
            val idHits = ultraFastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList()
                else parseItunesSearchResponse(resp.body?.string().orEmpty(), allowVariants = allowVariants, limit = limit)
            }
            if (idHits.isNotEmpty()) return@runCatching idHits

            val usReq = Request.Builder()
                .url("$ITUNES_SEARCH_URL$encoded&country=US")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "application/json")
                .build()
            ultraFastClient.newCall(usReq).execute().use { resp ->
                if (!resp.isSuccessful) emptyList()
                else parseItunesSearchResponse(resp.body?.string().orEmpty(), allowVariants = allowVariants, limit = limit)
            }
        }.onFailure { e ->
            Log.w(TAG, "iTunes search failed for $query", e)
        }.getOrDefault(emptyList())
    }

    // --- 3. YouTube Music Official InnerTube + Federated Piped/Invidious Registries ---

    private fun searchYoutubeMusicOfficialSongs(query: String, limit: Int): List<MusicTrack> {
        val cfg = ensureYtmWebConfig()
        val apiKey = cfg.apiKey
        val visitorData = cfg.visitorData
        val clientVersion = cfg.clientVersion.ifBlank { "1.20250505.01.00" }
        try {
            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", clientVersion)
                        if (visitorData.isNotBlank()) put("visitorData", visitorData)
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
                put("query", query)
                put("params", YTM_SONGS_FILTER_PARAMS)
            }.toString()

            val searchEndpoint = if (apiKey.isNotBlank()) "$YTM_SEARCH_URL&key=$apiKey" else YTM_SEARCH_URL
            val reqBuilder = Request.Builder()
                .url(searchEndpoint)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", clientVersion)
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
            if (visitorData.isNotBlank()) {
                reqBuilder.header("X-Goog-Visitor-Id", visitorData)
            }

            ultraFastClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    val items = parseYoutubeMusicSongsSearch(resp.body?.string().orEmpty(), limit)
                    if (items.isNotEmpty()) return items
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "YouTube Music InnerTube search failed for $query", e)
        }

        val scraped = scrapeYoutubeMusicSearchHtml(query, limit)
        if (scraped.isNotEmpty()) return scraped

        val piped = searchYoutubeMusicViaPipedPool(query, limit)
        if (piped.isNotEmpty()) return piped

        return searchYoutubeOfficialTopicFallback(query, limit)
    }

    private fun scrapeYoutubeMusicSearchHtml(query: String, limit: Int): List<MusicTrack> {
        return runCatching {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val req = Request.Builder()
                .url("$YTM_SEARCH_WEB_URL$encoded")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", YTM_HOME_URL)
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val html = resp.body?.string().orEmpty()
                parseYoutubeMusicSearchHtml(html, limit)
            }
        }.getOrDefault(emptyList())
    }

    private fun getHealthyPipedHosts(): List<String> {
        val now = System.currentTimeMillis()
        if (cachedPipedHosts.isNotEmpty() && now - pipedFetchedAtMs < 20 * 60_000L) {
            return cachedPipedHosts
        }
        val fetched = mutableListOf<String>()
        runCatching {
            val req = Request.Builder()
                .url(PIPED_INSTANCES_URL)
                .header("User-Agent", LRCLIB_UA)
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val apiUrl = obj.optString("api_url", "").trim().trimEnd('/')
                        val up = obj.optBoolean("up_to_date", true)
                        if (apiUrl.startsWith("https://") && up) {
                            fetched.add(apiUrl)
                        }
                    }
                }
            }
        }
        if (fetched.isNotEmpty()) {
            cachedPipedHosts = fetched.distinct()
            pipedFetchedAtMs = now
        }
        return cachedPipedHosts.ifEmpty {
            listOf(
                "https://pipedapi.kavin.rocks",
                "https://pipedapi.adminforge.de",
                "https://pipedapi.darkness.services"
            )
        }
    }

    private fun getHealthyInvidiousHosts(): List<String> {
        val now = System.currentTimeMillis()
        if (cachedInvidiousHosts.isNotEmpty() && now - invidiousFetchedAtMs < 20 * 60_000L) {
            return cachedInvidiousHosts
        }
        val fetched = mutableListOf<String>()
        runCatching {
            val req = Request.Builder()
                .url(INVIDIOUS_INSTANCES_URL)
                .header("User-Agent", LRCLIB_UA)
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    for (i in 0 until arr.length()) {
                        val pair = arr.optJSONArray(i) ?: continue
                        val domain = pair.optString(0, "").trim()
                        val meta = pair.optJSONObject(1) ?: continue
                        if (meta.optString("type") == "https" && meta.optBoolean("api", false) && domain.isNotBlank()) {
                            fetched.add("https://$domain")
                        }
                    }
                }
            }
        }
        runCatching {
            val req = Request.Builder()
                .url(OPENSPOT_CONFIG_URL)
                .header("User-Agent", LRCLIB_UA)
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    fetched.addAll(parseOpenspotConfigUrls(resp.body?.string().orEmpty()))
                }
            }
        }
        if (fetched.isNotEmpty()) {
            cachedInvidiousHosts = fetched.distinct()
            invidiousFetchedAtMs = now
        }
        return cachedInvidiousHosts.ifEmpty {
            listOf("https://inv.nadeko.net", "https://invidious.nerdvpn.de", "https://yewtu.be")
        }
    }

    private fun searchYoutubeMusicViaPipedPool(query: String, limit: Int): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        for (host in listOf("https://pipedapi.kavin.rocks", "https://pipedapi.adminforge.de")) {
            try {
                val req = Request.Builder()
                    .url("$host/search?q=$encoded&filter=music_songs")
                    .header("User-Agent", LRCLIB_UA)
                    .build()
                ultraFastClient.newCall(req).execute().use { resp ->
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
                        if (durSec < 60L) continue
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

    private fun searchYoutubeOfficialTopicFallback(query: String, limit: Int): List<MusicTrack> {
        return try {
            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20250505.01.00")
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
                put("query", "$query Topic Official Audio")
                put("params", "EgIQAQ%3D%3D")
            }.toString()
            val req = Request.Builder()
                .url(YT_SEARCH_URL)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("User-Agent", DESKTOP_WEB_UA)
                .build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val raw = resp.body?.string().orEmpty()
                val videoBlockRegex = Regex(""""videoRenderer"\s*:\s*\{.{0,1200}?"videoId"\s*:\s*"([A-Za-z0-9_-]{11})".{0,2200}?(?="videoRenderer"|$)""")
                val titleRegex = Regex(""""title"\s*:\s*\{\s*"runs"\s*:\s*\[\s*\{\s*"text"\s*:\s*"([^"]+)"""")
                val ownerRegex = Regex(""""(?:longBylineText|shortBylineText|ownerText)"\s*:\s*\{\s*"runs"\s*:\s*\[\s*\{\s*"text"\s*:\s*"([^"]+)"""")
                val list = mutableListOf<MusicTrack>()
                val seen = mutableSetOf<String>()
                for (m in videoBlockRegex.findAll(raw)) {
                    val vid = m.groupValues[1]
                    if (!seen.add(vid)) continue
                    val block = m.value
                    val vTitle = titleRegex.find(block)?.groupValues?.getOrNull(1).orEmpty().ifBlank { continue }
                    if (isLikelyNonOriginalVariant(vTitle)) continue
                    val rawOwner = ownerRegex.find(block)?.groupValues?.getOrNull(1)
                        ?.removeSuffix(" - Topic")
                        ?.trim()
                        .orEmpty()
                    list.add(
                        MusicTrack(
                            id = "ytm_$vid",
                            title = vTitle,
                            artist = rawOwner.ifBlank { "YouTube Music" },
                            album = "YouTube Music",
                            durationMs = 200_000L,
                            artworkUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                            streamUrl = "",
                            genre = "Music",
                            audioSpec = "YouTube Music · Full Audio",
                            isHiRes = true
                        )
                    )
                    if (list.size >= limit) break
                }
                list
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun searchYoutubeMusicFull(
        title: String,
        artist: String,
        expectedDurationMs: Long = 0L,
        limit: Int = 3
    ): List<MusicTrack> {
        val firstArtist = splitArtistTokens(artist).firstOrNull().orEmpty()
        val query = "$title $firstArtist".trim()
        val allowVariants = isLikelyNonOriginalVariant(query)
        val catalog = searchYoutubeMusicOfficialSongs(query, limit + 4)
            .filter { allowVariants || !isLikelyNonOriginalVariant("${it.title} ${it.artist}") }
            .filter { scoreTrackMatch(it, title, artist.ifBlank { firstArtist }, expectedDurationMs) >= 12 }
            .sortedByDescending { candidate ->
                scoreTrackMatch(candidate, title, artist.ifBlank { firstArtist }, expectedDurationMs)
            }
        val topCandidates = catalog.take(limit.coerceAtMost(2))
        if (topCandidates.isEmpty()) return emptyList()
        return coroutineScope {
            topCandidates.map { item ->
                async {
                    val stream = resolveYoutubeAudioStream(item.id.removePrefix("ytm_"))
                    if (!stream.isNullOrBlank()) item.copy(streamUrl = stream) else null
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun scoreTrackMatch(
        candidate: MusicTrack,
        targetTitle: String,
        targetArtist: String,
        expectedDurationMs: Long = 0L
    ): Int {
        var score = 0
        val ct = normalizeKeyText(candidate.title)
        val ca = normalizeKeyText(candidate.artist)
        val tt = normalizeKeyText(targetTitle)
        val targetArtists = splitArtistTokens(targetArtist)
        if (tt.isNotBlank() && ct == tt) score += 16
        else if (tt.isNotBlank() && (ct.contains(tt) || tt.contains(ct))) score += 8
        else return -20

        if (targetArtists.isNotEmpty()) {
            val matchedArtist = targetArtists.any { ta ->
                ca == ta || ca.contains(ta) || ta.contains(ca) || ct.contains(ta)
            }
            if (matchedArtist) {
                score += 14
            } else if (ca == "youtube music" || ca == "official audio") {
                score += 2
            } else {
                score -= 10
            }
        }
        if (expectedDurationMs > 30_000L && candidate.durationMs > 30_000L) {
            val diffSec = abs(candidate.durationMs - expectedDurationMs) / 1000L
            when {
                diffSec <= 8L -> score += 12
                diffSec <= 20L -> score += 5
                diffSec > 45L -> score -= 14
            }
        }
        return score
    }

    private data class InnerTubeClientSpec(
        val name: String,
        val version: String,
        val numericId: String,
        val userAgent: String,
        val androidSdk: Int? = null,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val isEmbedded: Boolean = false,
        val playerEndpoint: String = YT_PLAYER_URL
    )

    private fun ensureYtmWebConfig(forceRefresh: Boolean = false): YtmWebConfig {
        val now = System.currentTimeMillis()
        if (!forceRefresh &&
            cachedYoutubeVisitorData.isNotBlank() &&
            cachedYtmApiKey.isNotBlank() &&
            (now - ytmConfigFetchedAtMs) < 30 * 60_000L
        ) {
            return YtmWebConfig(
                visitorData = cachedYoutubeVisitorData,
                apiKey = cachedYtmApiKey,
                clientVersion = cachedYtmClientVersion,
                sts = cachedYtmSts
            )
        }

        // Direct no-login scrape of https://music.youtube.com/ to obtain visitorData, apiKey, clientVersion & STS
        runCatching {
            val req = Request.Builder()
                .url(YTM_HOME_URL)
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val parsed = parseYtmConfigFromHtml(resp.body?.string().orEmpty())
                    if (parsed.visitorData.isNotBlank()) {
                        cachedYoutubeVisitorData = parsed.visitorData
                        youtubeVisitorFetchedAtMs = now
                    }
                    if (parsed.apiKey.isNotBlank()) cachedYtmApiKey = parsed.apiKey
                    if (parsed.clientVersion.isNotBlank()) cachedYtmClientVersion = parsed.clientVersion
                    if (parsed.sts > 0) cachedYtmSts = parsed.sts
                    if (parsed.visitorData.isNotBlank() || parsed.apiKey.isNotBlank()) {
                        ytmConfigFetchedAtMs = now
                    }
                }
            }
        }

        if (cachedYoutubeVisitorData.isBlank()) {
            ensureYoutubeVisitorData()
        }
        return YtmWebConfig(
            visitorData = cachedYoutubeVisitorData,
            apiKey = cachedYtmApiKey,
            clientVersion = cachedYtmClientVersion,
            sts = cachedYtmSts
        )
    }

    private fun ensureYoutubeVisitorData(): String {
        val now = System.currentTimeMillis()
        if (cachedYoutubeVisitorData.isNotBlank() && (now - youtubeVisitorFetchedAtMs) < 30 * 60_000L) {
            return cachedYoutubeVisitorData
        }
        runCatching {
            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20250505.01.00")
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
            }.toString()
            val req = Request.Builder()
                .url(YT_VISITOR_ID_URL)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("User-Agent", DESKTOP_WEB_UA)
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val vd = JSONObject(resp.body?.string().orEmpty())
                        .optJSONObject("responseContext")
                        ?.optString("visitorData", "")
                        .orEmpty()
                    if (vd.isNotBlank()) {
                        cachedYoutubeVisitorData = vd
                        youtubeVisitorFetchedAtMs = now
                    }
                }
            }
        }
        return cachedYoutubeVisitorData
    }

    private fun pickBestAudioFromStreamingData(streaming: JSONObject?): String? {
        if (streaming == null) return null
        val adaptive = streaming.optJSONArray("adaptiveFormats")
        if (adaptive != null) {
            var bestUrl = ""
            var bestScore = -1L
            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val mime = f.optString("mimeType", "")
                val url = f.optString("url", "")
                val br = f.optLong("bitrate", 0L)
                val codecBonus = when {
                    mime.contains("audio/mp4", true) -> 120_000L
                    mime.contains("audio/webm", true) && mime.contains("opus", true) -> 90_000L
                    else -> 0L
                }
                if (mime.startsWith("audio/") && url.startsWith("http") && (br + codecBonus) > bestScore) {
                    bestScore = br + codecBonus
                    bestUrl = url
                }
            }
            if (bestUrl.isNotBlank()) return bestUrl
        }
        val hlsManifest = streaming.optString("hlsManifestUrl", "")
        if (hlsManifest.startsWith("http")) return hlsManifest

        val muxed = streaming.optJSONArray("formats")
        if (muxed != null) {
            var bestMuxedUrl = ""
            var bestBitrate = -1L
            for (i in 0 until muxed.length()) {
                val f = muxed.optJSONObject(i) ?: continue
                val url = f.optString("url", "")
                if (!url.startsWith("http")) continue
                val hasAudio = f.optInt("audioChannels", 0) > 0 ||
                    f.optString("audioQuality", "").isNotBlank() ||
                    f.optInt("itag", 0) in setOf(18, 22, 37, 43)
                val br = f.optLong("bitrate", 0L)
                if (hasAudio && br >= bestBitrate) {
                    bestBitrate = br
                    bestMuxedUrl = url
                }
            }
            if (bestMuxedUrl.isNotBlank()) return bestMuxedUrl
        }
        return null
    }

    private fun hasWebViewCookieStore(): Boolean {
        return runCatching {
            val dataDir = context.applicationInfo?.dataDir ?: return@runCatching false
            File(dataDir, "app_webview/Default/Cookies").exists() ||
                File(dataDir, "app_webview/Cookies").exists()
        }.getOrDefault(false)
    }

    private fun readCookieSyncOnMain(block: (CookieManager) -> String): String {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching { block(CookieManager.getInstance()) }.getOrDefault("")
        }
        var result = ""
        val latch = CountDownLatch(1)
        val posted = runCatching {
            Handler(Looper.getMainLooper()).post {
                result = runCatching { block(CookieManager.getInstance()) }.getOrDefault("")
                latch.countDown()
            }
        }.getOrDefault(false)
        if (posted) {
            runCatching { latch.await(600L, TimeUnit.MILLISECONDS) }
        }
        return result
    }

    private fun getYoutubeCookieAndAuth(): Pair<String, String> {
        if (!hasWebViewCookieStore()) return "" to ""
        val cookie = readCookieSyncOnMain { cm ->
            val ytCookie = cm.getCookie("https://www.youtube.com").orEmpty()
            val ytmCookie = cm.getCookie("https://music.youtube.com").orEmpty()
            ytmCookie.ifBlank { ytCookie }
        }
        if (cookie.isBlank()) return "" to ""

        val sapisid = Regex("""(?:^|;\s*)(?:SAPISID|__Secure-3PAPISID)=([^;]+)""")
            .find(cookie)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (sapisid.isBlank()) return cookie to ""

        val ts = System.currentTimeMillis() / 1000L
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("$ts $sapisid https://music.youtube.com".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return cookie to "SAPISIDHASH ${ts}_${digest}"
    }

    private fun fetchYoutubeInnerTubeAudio(
        videoId: String,
        spec: InnerTubeClientSpec,
        visitorData: String,
        apiKey: String = "",
        sts: Int = 0
    ): String? {
        return runCatching {
            val clientObj = JSONObject().apply {
                put("clientName", spec.name)
                put("clientVersion", spec.version)
                spec.androidSdk?.let { put("androidSdkVersion", it) }
                spec.deviceMake?.let { put("deviceMake", it) }
                spec.deviceModel?.let { put("deviceModel", it) }
                spec.osName?.let { put("osName", it) }
                spec.osVersion?.let { put("osVersion", it) }
                if (visitorData.isNotBlank()) put("visitorData", visitorData)
                put("hl", "en")
                put("gl", "US")
            }
            val contextObj = JSONObject().apply {
                put("client", clientObj)
                if (spec.isEmbedded) {
                    put("thirdParty", JSONObject().apply {
                        put("embedUrl", "https://www.youtube.com/embed/$videoId")
                    })
                }
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                put("context", contextObj)
                if (sts > 0) {
                    put("playbackContext", JSONObject().apply {
                        put("contentPlaybackContext", JSONObject().apply {
                            put("signatureTimestamp", sts)
                        })
                    })
                }
            }.toString()

            val endpointOrigin = if (spec.playerEndpoint == YTM_PLAYER_URL) {
                "https://music.youtube.com"
            } else {
                "https://www.youtube.com"
            }
            val targetUrl = if (apiKey.isNotBlank() && !spec.playerEndpoint.contains("key=")) {
                "${spec.playerEndpoint}&key=$apiKey"
            } else {
                spec.playerEndpoint
            }
            val useWebCookies = spec.name.startsWith("WEB") || spec.name.startsWith("TVHTML5")
            val (ytCookie, authHeader) = if (useWebCookies) getYoutubeCookieAndAuth() else ("" to "")
            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("User-Agent", spec.userAgent)
                .header("X-YouTube-Client-Name", spec.numericId)
                .header("X-YouTube-Client-Version", spec.version)
                .header("Origin", endpointOrigin)
                .header("Referer", "$endpointOrigin/")
            if (visitorData.isNotBlank()) {
                reqBuilder.header("X-Goog-Visitor-Id", visitorData)
            }
            if (ytCookie.isNotBlank()) {
                reqBuilder.header("Cookie", ytCookie)
            }
            if (authHeader.isNotBlank()) {
                reqBuilder.header("Authorization", authHeader)
                reqBuilder.header("X-Origin", endpointOrigin)
            }
            ultraFastClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string().orEmpty())
                val status = root.optJSONObject("playabilityStatus")?.optString("status", "").orEmpty()
                if (status != "OK" && status.isNotBlank()) return@use null
                val candidateUrl = pickBestAudioFromStreamingData(root.optJSONObject("streamingData"))
                    ?: return@use null
                val playerUa = resolveYoutubeUserAgentForUrl(candidateUrl)
                val playerReferer = resolveYoutubeRefererForUrl(candidateUrl)
                candidateUrl.takeIf {
                    MusicStreamProviders.verifyPlayableStreamUrl(
                        http = ultraFastClient,
                        url = it,
                        userAgent = playerUa,
                        referer = playerReferer,
                        minTotalBytes = 150_000L
                    )
                }
            }
        }.getOrNull()
    }

    private fun scrapeYoutubeMusicWatchPageAudio(videoId: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url("$YTM_WATCH_URL$videoId")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", YTM_HOME_URL)
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val html = resp.body?.string().orEmpty()
                val cfg = parseYtmConfigFromHtml(html)
                val now = System.currentTimeMillis()
                if (cfg.visitorData.isNotBlank()) {
                    cachedYoutubeVisitorData = cfg.visitorData
                    youtubeVisitorFetchedAtMs = now
                }
                if (cfg.apiKey.isNotBlank()) cachedYtmApiKey = cfg.apiKey
                if (cfg.sts > 0) cachedYtmSts = cfg.sts

                val playerJson = parseYoutubePlayerResponseFromHtml(html) ?: return@use null
                val status = playerJson.optJSONObject("playabilityStatus")?.optString("status", "").orEmpty()
                if (status != "OK" && status.isNotBlank()) return@use null
                val url = pickBestAudioFromStreamingData(playerJson.optJSONObject("streamingData"))
                    ?: return@use null
                val playerUa = resolveYoutubeUserAgentForUrl(url)
                val playerReferer = resolveYoutubeRefererForUrl(url)
                url.takeIf {
                    MusicStreamProviders.verifyPlayableStreamUrl(
                        http = ultraFastClient,
                        url = it,
                        userAgent = playerUa,
                        referer = playerReferer,
                        minTotalBytes = 150_000L
                    )
                }
            }
        }.getOrNull()
    }

    private fun scrapeYoutubeWatchPageAudio(videoId: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url("https://m.youtube.com/watch?v=$videoId")
                .header("User-Agent", MWEB_YT_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val html = resp.body?.string().orEmpty()
                val playerJson = parseYoutubePlayerResponseFromHtml(html) ?: return@use null
                val url = pickBestAudioFromStreamingData(playerJson.optJSONObject("streamingData"))
                    ?: return@use null
                val playerUa = resolveYoutubeUserAgentForUrl(url)
                val playerReferer = resolveYoutubeRefererForUrl(url)
                url.takeIf {
                    MusicStreamProviders.verifyPlayableStreamUrl(
                        http = ultraFastClient,
                        url = it,
                        userAgent = playerUa,
                        referer = playerReferer,
                        minTotalBytes = 150_000L
                    )
                }
            }
        }.getOrNull()
    }

    private fun fetchYoutubeAudioViaClipto(videoId: String): String? {
        return runCatching {
            val payload = JSONObject().put("url", "$YTM_WATCH_URL$videoId").toString()
            val req = Request.Builder()
                .url(CLIPTO_YT_API_URL)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Accept", "application/json")
                .header("Origin", "https://www.clipto.com")
                .header("Referer", "https://www.clipto.com/")
                .build()
            ultraFastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string().orEmpty())
                val medias = root.optJSONArray("medias") ?: return@use null
                val candidates = (0 until medias.length()).mapNotNull { i ->
                    val m = medias.optJSONObject(i) ?: return@mapNotNull null
                    val url = m.optString("url", "")
                    if (!url.startsWith("http")) return@mapNotNull null
                    val type = m.optString("type", "").lowercase()
                    val ext = m.optString("extension", "").lowercase()
                    val bitrate = m.optLong("bitrate", 0L)
                    val score = when {
                        type == "audio" && (ext == "m4a" || ext == "mp4") -> 1_000_000L + bitrate
                        type == "audio" -> 800_000L + bitrate
                        ext == "mp4" -> 100_000L + bitrate
                        else -> 0L
                    }
                    if (score <= 0L) null else (score to url)
                }.sortedByDescending { it.first }
                candidates.firstOrNull { (_, candidateUrl) ->
                    MusicStreamProviders.verifyPlayableStreamUrl(
                        http = ultraFastClient,
                        url = candidateUrl,
                        userAgent = DESKTOP_WEB_UA,
                        referer = null,
                        minTotalBytes = 150_000L
                    )
                }?.second
            }
        }.getOrNull()
    }

    private suspend fun resolveYoutubeAudioStream(videoId: String): String? {
        val ytmCfg = ensureYtmWebConfig()
        val visitorData = ytmCfg.visitorData
        val apiKey = ytmCfg.apiKey
        val sts = ytmCfg.sts

        val vrSpec = InnerTubeClientSpec(
            name = "ANDROID_VR",
            version = "1.65.10",
            numericId = "28",
            userAgent = ANDROID_VR_YT_UA,
            androidSdk = 32,
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            osName = "Android",
            osVersion = "12L"
        )
        val androidSpec = InnerTubeClientSpec(
            name = "ANDROID",
            version = "20.10.38",
            numericId = "3",
            userAgent = ANDROID_YT_UA,
            androidSdk = 34,
            deviceMake = "Google",
            deviceModel = "Pixel 8",
            osName = "Android",
            osVersion = "14"
        )
        val iosSpec = InnerTubeClientSpec(
            name = "IOS",
            version = "20.10.4",
            numericId = "5",
            userAgent = IOS_YT_UA,
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            osName = "iPhone",
            osVersion = "18.3.2.22D82"
        )
        val visionOsSpec = InnerTubeClientSpec(
            name = "VISIONOS",
            version = "1.0",
            numericId = "101",
            userAgent = VISIONOS_YT_UA
        )
        val ytmSpec = InnerTubeClientSpec(
            name = "ANDROID_MUSIC",
            version = "7.29.52",
            numericId = "21",
            userAgent = ANDROID_MUSIC_YT_UA,
            androidSdk = 34,
            deviceMake = "Google",
            deviceModel = "Pixel 8",
            osName = "Android",
            osVersion = "14",
            playerEndpoint = YTM_PLAYER_URL
        )
        val tvEmbedSpec = InnerTubeClientSpec(
            name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            version = "2.0",
            numericId = "85",
            userAgent = DESKTOP_WEB_UA,
            isEmbedded = true
        )

        val (ytCookie, _) = getYoutubeCookieAndAuth()
        val authenticatedSpecs = if (ytCookie.isNotBlank()) {
            listOf(
                InnerTubeClientSpec(
                    name = "WEB_REMIX",
                    version = ytmCfg.clientVersion.ifBlank { "1.20250505.01.00" },
                    numericId = "67",
                    userAgent = DESKTOP_WEB_UA,
                    playerEndpoint = YTM_PLAYER_URL
                ),
                InnerTubeClientSpec(
                    name = "WEB",
                    version = "2.20250505.01.00",
                    numericId = "1",
                    userAgent = DESKTOP_WEB_UA,
                    playerEndpoint = YT_PLAYER_URL
                )
            )
        } else {
            emptyList()
        }

        val producers = authenticatedSpecs.map { spec ->
            suspend { fetchYoutubeInnerTubeAudio(videoId, spec, visitorData, apiKey, sts) }
        } + listOf<suspend () -> String?>(
            { scrapeYoutubeMusicWatchPageAudio(videoId) },
            { fetchYoutubeInnerTubeAudio(videoId, vrSpec, visitorData, apiKey, sts) },
            { fetchYoutubeInnerTubeAudio(videoId, iosSpec, visitorData, apiKey, sts) },
            { fetchYoutubeInnerTubeAudio(videoId, visionOsSpec, visitorData, apiKey, sts) },
            { fetchYoutubeInnerTubeAudio(videoId, ytmSpec, visitorData, apiKey, sts) },
            { fetchYoutubeInnerTubeAudio(videoId, tvEmbedSpec, visitorData, apiKey, sts) },
            { fetchYoutubeInnerTubeAudio(videoId, androidSpec, visitorData, apiKey, sts) },
            { scrapeYoutubeWatchPageAudio(videoId) }
        )

        return MusicStreamProviders.raceNonNullString(3_600L, producers)
    }

    // --- 4. Strict Official Bilibili & SoundCloud Full-Length Fallbacks ---

    private fun ensureBilibiliCookie(forceRefresh: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedBilibiliCookie.isNotBlank() && now - bilibiliCookieFetchedAtMs < 30 * 60_000L) {
            return cachedBilibiliCookie
        }
        return try {
            val cookieMap = linkedMapOf<String, String>()
            runCatching {
                val homeReq = Request.Builder()
                    .url(BILIBILI_ORIGIN)
                    .header("User-Agent", DESKTOP_WEB_UA)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .build()
                ultraFastClient.newCall(homeReq).execute().use { resp ->
                    resp.headers("Set-Cookie").forEach { rawCookie ->
                        val pair = rawCookie.substringBefore(";").trim()
                        val eqIdx = pair.indexOf('=')
                        if (eqIdx > 0) {
                            val k = pair.substring(0, eqIdx).trim()
                            val v = pair.substring(eqIdx + 1).trim()
                            if (k.isNotBlank() && v.isNotBlank()) cookieMap[k] = v
                        }
                    }
                }
            }
            val spiReq = Request.Builder()
                .url(BILIBILI_SPI_URL)
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Referer", BILIBILI_ORIGIN)
                .build()
            ultraFastClient.newCall(spiReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val data = JSONObject(resp.body?.string().orEmpty()).optJSONObject("data")
                    val b3 = data?.optString("b_3", "").orEmpty()
                    val b4 = data?.optString("b_4", "").orEmpty()
                    if (b3.isNotBlank() && cookieMap["buvid3"].isNullOrBlank()) cookieMap["buvid3"] = b3
                    if (b4.isNotBlank() && cookieMap["buvid4"].isNullOrBlank()) cookieMap["buvid4"] = b4
                }
            }
            if (cookieMap.isNotEmpty()) {
                cachedBilibiliCookie = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
                bilibiliCookieFetchedAtMs = now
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
    ): MusicTrack? {
        val candidates = findBilibiliCandidates(title, artist, expectedDurationMs, limit = 3)
        for (cand in candidates) {
            val bvid = cand.streamUrl.removePrefix("bili_full://").substringBefore("?")
            val directUrls = resolveBilibiliPlayableUrls(bvid)
            for (u in directUrls) {
                if (MusicStreamProviders.verifyPlayableStreamUrl(
                        http = ultraFastClient,
                        url = u,
                        userAgent = DESKTOP_WEB_UA,
                        referer = BILIBILI_ORIGIN,
                        cookie = cachedBilibiliCookie
                    )
                ) {
                    return cand.copy(streamUrl = u)
                }
            }
        }
        return null
    }

    private fun findBilibiliCandidates(
        title: String,
        artist: String,
        expectedDurationMs: Long,
        limit: Int
    ): List<MusicTrack> {
        var cookie = ensureBilibiliCookie()
        val firstArtist = splitArtistTokens(artist).firstOrNull().orEmpty()
        val asciiBaseTitle = stripDiacritics(
            title.replace(
                Regex("""\s*[\(\[][^)\]]*?(remaster|deluxe|explicit|version|edit|feat\.?|ft\.?|featuring\s|with\s|from\s|audio|official|lyric)[^)\]]*?[\)\]]""", RegexOption.IGNORE_CASE),
                " "
            )
        ).replace(Regex("""\s+"""), " ").trim().ifBlank { stripDiacritics(title).trim() }
        val titleWords = asciiBaseTitle.split(Regex("""[\s,]+""")).filter { it.isNotBlank() }
        val queries = buildList {
            if (asciiBaseTitle.isNotBlank() && firstArtist.isNotBlank()) add("$asciiBaseTitle $firstArtist")
            if (titleWords.size > 3 && firstArtist.isNotBlank()) {
                add("$firstArtist ${titleWords.take(2).joinToString(" ")}")
            }
            if (asciiBaseTitle.isNotBlank() && firstArtist.isNotBlank()) add(asciiBaseTitle)
            if (asciiBaseTitle.isNotBlank() && firstArtist.isBlank()) add(asciiBaseTitle)
        }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val scored = mutableListOf<MusicTrack>()
        for (q in queries) {
            if (scored.isNotEmpty()) break
            try {
                val encoded = URLEncoder.encode(q, "UTF-8")
                repeat(2) { attempt ->
                    val req = Request.Builder()
                        .url("$BILIBILI_SEARCH_URL$encoded")
                        .header("User-Agent", DESKTOP_WEB_UA)
                        .header("Referer", BILIBILI_ORIGIN)
                        .header("Cookie", cookie)
                        .build()
                    fastClient.newCall(req).execute().use { resp ->
                        if (resp.code == 412 && attempt == 0) {
                            cookie = ensureBilibiliCookie(forceRefresh = true)
                            return@use
                        }
                        if (!resp.isSuccessful) return@repeat
                        val parsed = parseAndScoreBilibiliSearch(
                            jsonBody = resp.body?.string().orEmpty(),
                            targetTitle = title,
                            targetArtist = artist.ifBlank { firstArtist },
                            expectedDurationMs = expectedDurationMs,
                            limit = limit
                        )
                        scored.addAll(parsed)
                        return@repeat
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Bilibili full search failed for $q", e)
            }
        }
        return scored.distinctBy { it.id }.take(limit)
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
            ultraFastClient.newCall(pagelistReq).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data")
                arr?.optJSONObject(0)?.optLong("cid", 0L) ?: 0L
            }
        } catch (_: Exception) {
            0L
        }
        if (cid <= 0L) return emptyList()

        val out = mutableListOf<String>()
        // Prioritize standard AAC DASH audio-only streams first for instant ExoPlayer playback
        runCatching {
            val dashReq = Request.Builder()
                .url("https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=64&fnval=16")
                .header("User-Agent", DESKTOP_WEB_UA)
                .header("Referer", BILIBILI_ORIGIN)
                .header("Cookie", cookie)
                .build()
            ultraFastClient.newCall(dashReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val audios = JSONObject(resp.body?.string().orEmpty())
                        .optJSONObject("data")?.optJSONObject("dash")?.optJSONArray("audio")
                    if (audios != null) {
                        val sorted = (0 until audios.length())
                            .mapNotNull { audios.optJSONObject(it) }
                            .sortedByDescending { aud ->
                                val codecs = aud.optString("codecs", "").lowercase()
                                val aacBoost = if (codecs.startsWith("mp4a")) 10_000_000L else 0L
                                aacBoost + aud.optLong("bandwidth", 0L)
                            }
                        sorted.forEach { aud ->
                            val bu = aud.optString("baseUrl", "").ifBlank { aud.optString("base_url", "") }
                            if (bu.startsWith("http")) out.add(bu)
                            val backups = aud.optJSONArray("backupUrl") ?: aud.optJSONArray("backup_url")
                            if (backups != null) {
                                for (k in 0 until backups.length()) {
                                    val bUrl = backups.optString(k, "")
                                    if (bUrl.startsWith("http")) out.add(bUrl)
                                }
                            }
                        }
                    }
                }
            }
        }
        // Fallback to muxed HTML5 MP4 if DASH audio is unavailable
        if (out.isEmpty()) {
            runCatching {
                val mp4Req = Request.Builder()
                    .url("https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=16&fnval=1&platform=html5&high_quality=1")
                    .header("User-Agent", DESKTOP_WEB_UA)
                    .header("Referer", BILIBILI_ORIGIN)
                    .header("Cookie", cookie)
                    .build()
                ultraFastClient.newCall(mp4Req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val durl = JSONObject(resp.body?.string().orEmpty())
                            .optJSONObject("data")?.optJSONArray("durl")
                        val u = durl?.optJSONObject(0)?.optString("url", "").orEmpty()
                        if (u.startsWith("http")) out.add(u)
                    }
                }
            }
        }
        return prioritizeBilibiliMirrorUrls(out)
    }

    private fun ensureSoundCloudClientId(): String {
        val now = System.currentTimeMillis()
        if (cachedSoundCloudClientId.isNotBlank() && now - soundCloudClientIdFetchedAtMs < 30 * 60_000L) {
            return cachedSoundCloudClientId
        }
        return try {
            val html = ultraFastClient.newCall(
                Request.Builder().url(SOUNDCLOUD_HOME_URL).header("User-Agent", DESKTOP_WEB_UA).build()
            ).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            val scripts = Regex("""https://a-v2\.sndcdn\.com/assets/[^" ]+\.js""")
                .findAll(html)
                .map { it.value }
                .toList()
                .reversed()
            for (scriptUrl in scripts.take(3)) {
                val js = ultraFastClient.newCall(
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
    ): MusicTrack? {
        val candidates = findSoundCloudCandidates(title, artist, expectedDurationMs, limit = 3)
        for (cand in candidates) {
            val resolved = unwrapDirectPlayableUrl(cand.streamUrl) ?: continue
            if (MusicStreamProviders.verifyPlayableStreamUrl(ultraFastClient, resolved, userAgent = DESKTOP_WEB_UA)) {
                return cand.copy(streamUrl = resolved)
            }
        }
        return null
    }

    private fun findSoundCloudCandidates(
        title: String,
        artist: String,
        expectedDurationMs: Long,
        limit: Int
    ): List<MusicTrack> {
        val cid = ensureSoundCloudClientId()
        if (cid.isBlank()) return emptyList()
        val firstArtist = splitArtistTokens(artist).firstOrNull().orEmpty()
        val queries = listOfNotNull(
            "$title $firstArtist".trim().takeIf { it.isNotBlank() },
            title.trim().takeIf { it.isNotBlank() && firstArtist.isNotBlank() }
        ).distinct()
        val collected = mutableListOf<MusicTrack>()
        for (q in queries) {
            if (collected.size >= limit) break
            try {
                val encoded = URLEncoder.encode(q, "UTF-8")
                val req = Request.Builder()
                    .url("https://api-v2.soundcloud.com/search/tracks?q=$encoded&client_id=$cid&limit=15")
                    .header("User-Agent", DESKTOP_WEB_UA)
                    .build()
                ultraFastClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    collected.addAll(
                        parseAndScoreSoundCloudSearch(
                            jsonBody = resp.body?.string().orEmpty(),
                            targetTitle = title,
                            targetArtist = artist.ifBlank { firstArtist },
                            expectedDurationMs = expectedDurationMs,
                            limit = limit
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "SoundCloud search failed", e)
            }
        }
        return collected.distinctBy { it.id }.take(limit)
    }

    private fun searchSoundCloudCatalog(
        query: String,
        limit: Int,
        allowVariants: Boolean
    ): List<MusicTrack> {
        val cid = ensureSoundCloudClientId()
        if (cid.isBlank()) return emptyList()
        return try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val req = Request.Builder()
                .url("https://api-v2.soundcloud.com/search/tracks?q=$encoded&client_id=$cid&limit=$limit")
                .header("User-Agent", DESKTOP_WEB_UA)
                .build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                parseSoundCloudCatalogTracks(resp.body?.string().orEmpty(), allowVariants, limit)
            }
        } catch (e: Exception) {
            Log.w(TAG, "SoundCloud catalog search failed", e)
            emptyList()
        }
    }

    // --- 5. LRCLIB Auto Lyrics Lookup & Lyric-Based Song Search ---

    suspend fun searchLyricsCandidates(query: String): List<LrcSearchCandidate> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.isBlank()) return@withContext emptyList()
            try {
                val req = Request.Builder()
                    .url("$LRCLIB_BASE_URL/search?q=${URLEncoder.encode(clean, "UTF-8")}")
                    .header("User-Agent", LRCLIB_UA)
                    .build()
                fastClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext emptyList()
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    val out = mutableListOf<LrcSearchCandidate>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val synced = obj.optString("syncedLyrics", "").takeUnless { it == "null" }.orEmpty()
                        val plain = obj.optString("plainLyrics", "").takeUnless { it == "null" }.orEmpty()
                        if (synced.isBlank() && plain.isBlank()) continue
                        out.add(
                            LrcSearchCandidate(
                                id = obj.optLong("id", i.toLong()),
                                title = obj.optString("trackName", "").ifBlank { obj.optString("name", "Unknown") },
                                artist = obj.optString("artistName", "Artis"),
                                album = obj.optString("albumName", ""),
                                durationSec = obj.optLong("duration", 0L),
                                syncedLyricsRaw = synced,
                                plainLyrics = plain
                            )
                        )
                    }
                    out.distinctBy { it.id }.sortedByDescending { scoreLrcCandidate(it, clean) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "LRCLIB search failed for $clean", e)
                emptyList()
            }
        }

    suspend fun fetchLyricsFromLrclib(title: String, artist: String): Pair<List<LyricLine>, String> =
        withContext(Dispatchers.IO) {
            try {
                val qTitle = URLEncoder.encode(title, "UTF-8")
                val qArtist = URLEncoder.encode(artist, "UTF-8")
                val req = Request.Builder()
                    .url("$LRCLIB_BASE_URL/get?track_name=$qTitle&artist_name=$qArtist")
                    .header("User-Agent", LRCLIB_UA)
                    .build()
                fastClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string().orEmpty())
                        val syncedRaw = obj.optString("syncedLyrics", "").takeUnless { it == "null" }.orEmpty()
                        val plain = obj.optString("plainLyrics", "").takeUnless { it == "null" }.orEmpty()
                        val parsed = parseLrc(syncedRaw)
                        if (parsed.isNotEmpty() || plain.isNotBlank()) {
                            return@withContext parsed to plain
                        }
                    }
                }
                val candidates = searchLyricsCandidates("$title $artist".trim())
                val first = candidates.firstOrNull()
                if (first != null) {
                    return@withContext parseLrc(first.syncedLyricsRaw) to first.plainLyrics
                }
            } catch (e: Exception) {
                Log.w(TAG, "LRCLIB fetch failed", e)
            }
            emptyList<LyricLine>() to ""
        }

    companion object {
        fun prioritizeBilibiliMirrorUrls(urls: List<String>): List<String> =
            urls.distinct().sortedBy { u ->
                when {
                    u.contains("akamaized.net", ignoreCase = true) -> 2
                    u.contains("bilivideo.", ignoreCase = true) -> 0
                    else -> 1
                }
            }

        fun parseLrc(lrc: String): List<LyricLine> {
            if (lrc.isBlank()) return emptyList()
            val regex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]\s*(.*)""")
            val lines = mutableListOf<LyricLine>()
            lrc.lines().forEach { line ->
                val match = regex.find(line.trim()) ?: return@forEach
                val min = match.groupValues[1].toLongOrNull() ?: 0L
                val sec = match.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = match.groupValues[3]
                val millis = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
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

        fun formatLrcTimestamp(timeMs: Long): String {
            val safe = timeMs.coerceAtLeast(0L)
            val totalSec = safe / 1000L
            val min = totalSec / 60L
            val sec = totalSec % 60L
            val centis = (safe % 1000L) / 10L
            return String.format("[%02d:%02d.%02d]", min, sec, centis)
        }

        fun serializeLrc(lines: List<LyricLine>): String {
            return lines
                .sortedBy { it.timeMs }
                .filter { it.text.isNotBlank() }
                .joinToString("\n") { "${formatLrcTimestamp(it.timeMs)} ${it.text.trim()}" }
        }

        private fun extractMatchingLyricSnippet(
            plainLyrics: String,
            syncedRaw: String,
            query: String
        ): String {
            val sourceText = plainLyrics.ifBlank {
                parseLrc(syncedRaw).joinToString("\n") { it.text }
            }
            if (sourceText.isBlank()) return ""
            val tokens = query.lowercase()
                .split(Regex("""\s+"""))
                .map { it.trim(',', '.', '!', '?', '"', '\'') }
                .filter { it.length >= 2 }
            val lines = sourceText.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return ""
            val best = if (tokens.isEmpty()) {
                lines.first()
            } else {
                lines.maxByOrNull { line ->
                    val low = line.lowercase()
                    val exactBoost = if (low.contains(query.lowercase().trim())) 10 else 0
                    exactBoost + tokens.count { low.contains(it) }
                } ?: lines.first()
            }
            return best.take(72)
        }

        private fun stripDiacritics(raw: String): String {
            val compat = Normalizer.normalize(raw, Normalizer.Form.NFKC)
            return Normalizer.normalize(compat, Normalizer.Form.NFD)
                .replace(Regex("""\p{Mn}+"""), "")
        }

        private fun normalizeKeyText(raw: String): String =
            stripDiacritics(raw)
                .lowercase()
                .replace(Regex("""\s*[\(\[][^)\]]*?(remaster|deluxe|explicit|version|edit|feat\.?|ft\.?|featuring\s|with\s|from\s|audio|official|lyric)[^)\]]*?[\)\]]"""), " ")
                .replace(Regex("""[^a-z0-9\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()

        private fun normalizeArtistKey(raw: String): String =
            stripDiacritics(raw)
                .lowercase()
                .split(",", "&", "feat.", "ft.", " x ")
                .firstOrNull()
                ?.replace(Regex("""[^a-z0-9\s]"""), " ")
                ?.replace(Regex("""\s+"""), " ")
                ?.trim()
                .orEmpty()

        private fun splitArtistTokens(raw: String): List<String> =
            stripDiacritics(raw)
                .lowercase()
                .split(",", "&", "feat.", "ft.", " x ", "/")
                .map {
                    it.replace(Regex("""[^a-z0-9\s]"""), " ")
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                }
                .filter { it.length >= 2 }
                .distinct()

        private fun scoreLrcCandidate(cand: LrcSearchCandidate, query: String): Int {
            val qNorm = normalizeKeyText(query)
            val tNorm = normalizeKeyText(cand.title)
            val aNorm = normalizeArtistKey(cand.artist)
            val qTokens = qNorm.split(" ").filter { it.length >= 2 }
            val allowVariants = isLikelyNonOriginalVariant(query)

            var score = 0
            if (qNorm.isNotBlank() && tNorm == qNorm) score += 160
            else if (qNorm.isNotBlank() && tNorm.startsWith(qNorm)) score += 90
            else if (qTokens.isNotEmpty() && qTokens.all { tNorm.contains(it) }) score += 65

            if (qNorm.isNotBlank() && aNorm.isNotBlank() && qNorm.contains(aNorm)) score += 65

            val lyricBody = cand.plainLyrics.ifBlank { cand.syncedLyricsRaw }.lowercase()
            if (qNorm.isNotBlank() && lyricBody.contains(query.lowercase().trim())) {
                score += 110
            } else if (qTokens.isNotEmpty()) {
                val matched = qTokens.count { lyricBody.contains(it) }
                score += (matched * 60) / qTokens.size
            }

            if (!allowVariants && isLikelyNonOriginalVariant("${cand.title} ${cand.artist} ${cand.album}")) {
                score -= 220
            }
            if (cand.title.length <= 42 && !cand.title.contains("(")) score += 12
            if (cand.hasSynced) score += 10
            if (cand.durationSec in 90L..420L) score += 8
            return score
        }

        fun rankOnlineSearchResults(
            query: String,
            lyricsOnly: Boolean = false,
            allowVariants: Boolean = isLikelyNonOriginalVariant(query),
            deezerTracks: List<MusicTrack> = emptyList(),
            itunesTracks: List<MusicTrack> = emptyList(),
            ytmTracks: List<MusicTrack> = emptyList(),
            spotifyTracks: List<MusicTrack> = emptyList(),
            tidalTracks: List<MusicTrack> = emptyList(),
            kuwoTracks: List<MusicTrack> = emptyList(),
            saavnTracks: List<MusicTrack> = emptyList(),
            lyricTracks: List<MusicTrack> = emptyList(),
            ytLyricTracks: List<MusicTrack> = emptyList(),
            audiusTracks: List<MusicTrack> = emptyList(),
            soundCloudTracks: List<MusicTrack> = emptyList(),
            archiveTracks: List<MusicTrack> = emptyList()
        ): List<MusicTrack> {
            val qNorm = normalizeKeyText(query)
            val qRawLower = query.lowercase().trim()
            val qTokens = qNorm.split(" ").filter { it.length >= 2 }

            data class ScoredEntry(
                val track: MusicTrack,
                val canonicalKey: String,
                val sourceTag: String,
                val baseScore: Int
            )

            val entries = mutableListOf<ScoredEntry>()

            fun collectSource(list: List<MusicTrack>, tag: String, authorityBonus: Int, rankDecay: Int) {
                list.forEachIndexed { idx, track ->
                    if (!allowVariants && isLikelyNonOriginalVariant("${track.title} ${track.artist} ${track.album}")) {
                        return@forEachIndexed
                    }
                    val tNorm = normalizeKeyText(track.title)
                    val aNorm = normalizeArtistKey(track.artist)
                    val cKey = "${tNorm}_${aNorm}".ifBlank { track.id }

                    var score = authorityBonus + (rankDecay - idx * 3).coerceAtLeast(0)
                    if (qNorm.isNotBlank()) {
                        when {
                            tNorm == qNorm -> score += 180
                            tNorm.startsWith(qNorm) -> score += 115
                            qTokens.isNotEmpty() && qTokens.all { tNorm.contains(it) } -> score += 85
                            qTokens.isNotEmpty() -> {
                                val titleHits = qTokens.count { tNorm.contains(it) }
                                score += (titleHits * 42) / qTokens.size
                            }
                        }
                        if (aNorm.isNotBlank() && (qNorm.contains(aNorm) || qTokens.any { aNorm.contains(it) && it.length >= 3 })) {
                            score += 90
                        }
                    }

                    val lyricHaystack = buildString {
                        if (track.matchedLyricSnippet.isNotBlank()) append(track.matchedLyricSnippet).append('\n')
                        if (track.plainLyrics.isNotBlank()) append(track.plainLyrics)
                    }.lowercase()
                    if (lyricHaystack.isNotBlank()) {
                        if (qRawLower.length >= 4 && lyricHaystack.contains(qRawLower)) {
                            score += if (lyricsOnly) 170 else 120
                        } else if (qTokens.isNotEmpty()) {
                            val hits = qTokens.count { lyricHaystack.contains(it) }
                            score += (hits * (if (lyricsOnly) 90 else 55)) / qTokens.size
                        }
                    }

                    if (!track.title.contains("(") && !track.title.contains(" - ")) score += 14
                    if (track.artworkUrl.isNotBlank()) score += 6
                    if (track.syncedLyrics.isNotEmpty()) score += 8

                    entries += ScoredEntry(track, cKey, tag, score)
                }
            }

            collectSource(deezerTracks, "dz", authorityBonus = 56, rankDecay = 32)
            collectSource(itunesTracks, "am", authorityBonus = 54, rankDecay = 30)
            collectSource(ytmTracks, "ytm", authorityBonus = 52, rankDecay = 32)
            collectSource(spotifyTracks, "sp", authorityBonus = 50, rankDecay = 28)
            collectSource(tidalTracks, "td", authorityBonus = 46, rankDecay = 26)
            collectSource(lyricTracks, "lrc", authorityBonus = if (lyricsOnly) 60 else 40, rankDecay = 24)
            collectSource(ytLyricTracks, "ytlrc", authorityBonus = if (lyricsOnly) 48 else 26, rankDecay = 18)
            collectSource(kuwoTracks, "kw", authorityBonus = 32, rankDecay = 18)
            collectSource(saavnTracks, "sv", authorityBonus = 28, rankDecay = 16)
            collectSource(audiusTracks, "aud", authorityBonus = 10, rankDecay = 10)
            collectSource(soundCloudTracks, "sc", authorityBonus = 8, rankDecay = 10)
            collectSource(archiveTracks, "ia", authorityBonus = 8, rankDecay = 8)

            if (entries.isEmpty()) return emptyList()

            val grouped = entries.groupBy { it.canonicalKey }
            return grouped.values.map { group ->
                val officialSources = group.map { it.sourceTag }.distinct().count {
                    it in setOf("dz", "am", "ytm", "sp", "td", "lrc")
                }
                val consensusBoost = if (officialSources >= 2) (officialSources - 1) * 95 else 0
                val best = group.maxBy { it.baseScore }
                val mergedLyricsTrack = group.firstOrNull { it.track.syncedLyrics.isNotEmpty() || it.track.matchedLyricSnippet.isNotBlank() }?.track
                val mergedArtwork = group.firstOrNull { it.track.artworkUrl.isNotBlank() }?.track?.artworkUrl.orEmpty()
                val mergedStream = group.firstOrNull { it.track.streamUrl.startsWith("http") }?.track?.streamUrl.orEmpty()
                val preferredIdTrack = group.firstOrNull { it.sourceTag == "sv" && it.track.streamUrl.startsWith("http") }?.track
                    ?: group.firstOrNull { it.sourceTag == "td" }?.track
                    ?: group.firstOrNull { it.sourceTag == "dz" }?.track
                    ?: group.firstOrNull { it.sourceTag == "am" }?.track
                    ?: group.firstOrNull { it.sourceTag == "kw" }?.track
                    ?: best.track
                val mergedTrack = best.track.copy(
                    id = preferredIdTrack.id,
                    artworkUrl = best.track.artworkUrl.ifBlank { mergedArtwork },
                    streamUrl = best.track.streamUrl.ifBlank { mergedStream },
                    syncedLyrics = if (best.track.syncedLyrics.isNotEmpty()) best.track.syncedLyrics else mergedLyricsTrack?.syncedLyrics.orEmpty(),
                    plainLyrics = best.track.plainLyrics.ifBlank { mergedLyricsTrack?.plainLyrics.orEmpty() },
                    matchedLyricSnippet = best.track.matchedLyricSnippet.ifBlank { mergedLyricsTrack?.matchedLyricSnippet.orEmpty() }
                )
                (best.baseScore + consensusBoost) to mergedTrack
            }
                .sortedByDescending { it.first }
                .map { it.second }
                .distinctBy { it.id }
                .take(80)
        }

        fun isLikelyNonOriginalVariant(text: String): Boolean {
            val lower = text.lowercase()
            return listOf(
                "karaoke",
                "8d audio",
                "8d ",
                "ringtone",
                "tribute",
                "lullaby",
                "sped up",
                "slowed",
                "reverb",
                "nightcore",
                "remix",
                "bootleg",
                "mashup",
                "instrumental",
                "piano cover",
                "piano version",
                "acoustic cover",
                "acoustic version",
                "guitar cover",
                "violin cover",
                "ai cover",
                "cover by",
                "cover version",
                "cover)",
                "(cover",
                "originally performed",
                "made famous by",
                "in the style of",
                "kidz bop",
                "glee cast",
                "the hit crew",
                "music box",
                "synthesia",
                "tutorial",
                "reaction",
                "unplugged",
                "parody",
                "ambient version",
                "super slowed",
                "lofi",
                "lo-fi"
            ).any { lower.contains(it) }
        }

        fun parseJioSaavnSongs(jsonBody: String, allowVariants: Boolean = false): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val out = mutableListOf<MusicTrack>()
            runCatching {
                val root = JSONObject(jsonBody)
                val results = root.optJSONObject("data")?.optJSONArray("results") ?: return emptyList()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.optString("id", "").trim()
                    val title = item.optString("name", "")
                        .replace("&quot;", "\"")
                        .replace("&amp;", "&")
                        .trim()
                    if (id.isBlank() || title.isBlank()) continue

                    val durSec = item.optLong("duration", 0L)
                    if (durSec < 60L) continue

                    val primaryArtists = item.optJSONObject("artists")?.optJSONArray("primary")
                    val artist = if (primaryArtists != null && primaryArtists.length() > 0) {
                        (0 until primaryArtists.length())
                            .mapNotNull { primaryArtists.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                            .joinToString(", ")
                    } else {
                        item.optString("primaryArtists", "Artis")
                    }.ifBlank { "Artis" }

                    if (!allowVariants && isLikelyNonOriginalVariant("$title $artist")) continue

                    val album = item.optJSONObject("album")?.optString("name", "").orEmpty()
                        .replace("&quot;", "\"")
                        .replace("&amp;", "&")
                    val imgs = item.optJSONArray("image")
                    val art = if (imgs != null && imgs.length() > 0) {
                        imgs.optJSONObject(imgs.length() - 1)?.optString("url", "")
                            ?.ifBlank { imgs.optJSONObject(imgs.length() - 1)?.optString("link", "") }
                            .orEmpty()
                    } else ""

                    val dlArr = item.optJSONArray("downloadUrl") ?: continue
                    var bestUrl = ""
                    var bestScore = -1
                    for (j in 0 until dlArr.length()) {
                        val d = dlArr.optJSONObject(j) ?: continue
                        val q = d.optString("quality", "")
                        val u = d.optString("url", "").ifBlank { d.optString("link", "") }
                        if (!u.startsWith("http")) continue
                        val qScore = q.removeSuffix("kbps").toIntOrNull() ?: 0
                        if (qScore > bestScore) {
                            bestScore = qScore
                            bestUrl = u
                        }
                    }
                    if (bestUrl.isBlank()) continue

                    out.add(
                        MusicTrack(
                            id = "sv_$id",
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = durSec * 1000L,
                            artworkUrl = art,
                            streamUrl = bestUrl,
                            genre = "Official",
                            audioSpec = "JioSaavn ${bestScore}kbps · AAC",
                            isHiRes = bestScore >= 160
                        )
                    )
                }
            }
            return out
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
                            audioSpec = "Official Master · Full Audio",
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
                                album = "Global Top Charts",
                                durationMs = 205_000L,
                                artworkUrl = artworkUrl,
                                streamUrl = "",
                                genre = "Pop",
                                audioSpec = "Official Chart · Full Audio",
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

        data class YtmWebConfig(
            val visitorData: String = "",
            val apiKey: String = "",
            val clientVersion: String = "",
            val sts: Int = 0
        )

        fun parseYtmConfigFromHtml(html: String): YtmWebConfig {
            if (html.isBlank()) return YtmWebConfig()
            val normalized = html
                .replace("\\x22", "\"")
                .replace("\\x27", "'")
                .replace("\\x7b", "{")
                .replace("\\x7d", "}")
            val visitorData = Regex("""["'](?:VISITOR_DATA|visitorData)["']\s*:\s*["']([^"']{8,})["']""")
                .find(normalized)?.groupValues?.getOrNull(1).orEmpty()
            val apiKey = Regex("""["']INNERTUBE_API_KEY["']\s*:\s*["']([^"']{16,})["']""")
                .find(normalized)?.groupValues?.getOrNull(1).orEmpty()
            val clientVersion = Regex("""["']INNERTUBE_CLIENT_VERSION["']\s*:\s*["']([^"']+)["']""")
                .find(normalized)?.groupValues?.getOrNull(1).orEmpty()
            val sts = Regex("""["']STS["']\s*:\s*(\d{4,6})""")
                .find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            return YtmWebConfig(
                visitorData = visitorData,
                apiKey = apiKey,
                clientVersion = clientVersion,
                sts = sts
            )
        }

        fun parseYoutubePlayerResponseFromHtml(html: String): JSONObject? {
            if (html.isBlank()) return null

            // 1. Standard ytInitialPlayerResponse JSON object
            val markerRegex = Regex("""(?:var\s+|window\[["'])?ytInitialPlayerResponse(?:["']\])?\s*=\s*\{""")
            val markerMatch = markerRegex.find(html)
            if (markerMatch != null) {
                val braceIdx = html.indexOf('{', markerMatch.range.first)
                if (braceIdx >= 0) {
                    val jsonStr = extractBalancedJsonObject(html, braceIdx)
                    if (!jsonStr.isNullOrBlank()) {
                        val parsed = runCatching { JSONObject(jsonStr) }.getOrNull()
                        if (parsed != null && (parsed.has("streamingData") || parsed.has("playabilityStatus"))) {
                            return parsed
                        }
                    }
                }
            }

            // 2. YouTube Music initialData.push({path: '/player', ..., data: '...'})
            val pushRegex = Regex(
                """initialData\.push\(\s*\{.*?path\s*:\s*['"]/player['"].*?data\s*:\s*(?:JSON\.parse\(\s*)?(['"])((?:\\.|(?!\1).)*)\1""",
                setOf(RegexOption.DOT_MATCHES_ALL)
            )
            for (m in pushRegex.findAll(html)) {
                val escapedPayload = m.groupValues.getOrNull(2).orEmpty()
                if (escapedPayload.isBlank()) continue
                val unescaped = unescapeYtmJsString(escapedPayload)
                val parsed = runCatching { JSONObject(unescaped) }.getOrNull()
                if (parsed != null && (parsed.has("streamingData") || parsed.has("playabilityStatus"))) {
                    return parsed
                }
            }
            return null
        }

        fun parseYoutubeMusicSearchHtml(html: String, limit: Int): List<MusicTrack> {
            if (html.isBlank()) return emptyList()

            // 1. YouTube Music initialData.push({path: '/search', ..., data: '...'})
            val pushRegex = Regex(
                """initialData\.push\(\s*\{.*?path\s*:\s*['"]/(?:search|browse)['"].*?data\s*:\s*(?:JSON\.parse\(\s*)?(['"])((?:\\.|(?!\1).)*)\1""",
                setOf(RegexOption.DOT_MATCHES_ALL)
            )
            for (m in pushRegex.findAll(html)) {
                val escapedPayload = m.groupValues.getOrNull(2).orEmpty()
                if (escapedPayload.isBlank()) continue
                val unescaped = unescapeYtmJsString(escapedPayload)
                val tracks = parseYoutubeMusicSongsSearch(unescaped, limit)
                if (tracks.isNotEmpty()) return tracks
            }

            // 2. Fallback: var ytInitialData = {...}
            val dataMarker = Regex("""(?:var\s+|window\[["'])?ytInitialData(?:["']\])?\s*=\s*\{""")
            val dataMatch = dataMarker.find(html)
            if (dataMatch != null) {
                val braceIdx = html.indexOf('{', dataMatch.range.first)
                if (braceIdx >= 0) {
                    val jsonStr = extractBalancedJsonObject(html, braceIdx)
                    if (!jsonStr.isNullOrBlank()) {
                        val tracks = parseYoutubeMusicSongsSearch(jsonStr, limit)
                        if (tracks.isNotEmpty()) return tracks
                    }
                }
            }
            return emptyList()
        }

        private fun extractBalancedJsonObject(source: String, openBraceIndex: Int): String? {
            if (openBraceIndex !in source.indices || source[openBraceIndex] != '{') return null
            var depth = 0
            var inString = false
            var escaped = false
            for (i in openBraceIndex until source.length) {
                val c = source[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                return source.substring(openBraceIndex, i + 1)
                            }
                        }
                    }
                }
            }
            return null
        }

        private fun unescapeYtmJsString(raw: String): String {
            if (!raw.contains('\\')) return raw
            val sb = StringBuilder(raw.length)
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if (c == '\\' && i + 1 < raw.length) {
                    val next = raw[i + 1]
                    when (next) {
                        'x' -> {
                            if (i + 3 < raw.length) {
                                val hex = raw.substring(i + 2, i + 4).toIntOrNull(16)
                                if (hex != null) {
                                    sb.append(hex.toChar())
                                    i += 4
                                    continue
                                }
                            }
                            sb.append(c)
                            i++
                        }
                        'u' -> {
                            if (i + 5 < raw.length) {
                                val hex = raw.substring(i + 2, i + 6).toIntOrNull(16)
                                if (hex != null) {
                                    sb.append(hex.toChar())
                                    i += 6
                                    continue
                                }
                            }
                            sb.append(c)
                            i++
                        }
                        '\\' -> {
                            sb.append('\\')
                            i += 2
                        }
                        '\'' -> {
                            sb.append('\'')
                            i += 2
                        }
                        '"' -> {
                            sb.append('"')
                            i += 2
                        }
                        '/' -> {
                            sb.append('/')
                            i += 2
                        }
                        'n' -> {
                            sb.append('\n')
                            i += 2
                        }
                        'r' -> {
                            sb.append('\r')
                            i += 2
                        }
                        't' -> {
                            sb.append('\t')
                            i += 2
                        }
                        else -> {
                            sb.append(next)
                            i += 2
                        }
                    }
                } else {
                    sb.append(c)
                    i++
                }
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
            limit: Int = 2
        ): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val allowVariants = isLikelyNonOriginalVariant("$targetTitle $targetArtist")
            val excludedTerms = listOf(
                "教学", "教程", "贝斯谱", "吉他谱", "附谱", "如何制作", "伴奏", "和声伴奏",
                "翻唱", "摇滚", "纯音", "钢琴", "吉他弹唱", "翻自", "合集", "无音乐", "bgm",
                "karaoke", "slowed", "nightcore", "sped up", "spead up", "lofi",
                "8d", "remix", "cover", "tab", "live", "现场", "piano", "acoustic", "reaction"
            )
            val normTitle = normalizeKeyText(targetTitle)
            val compactNormTitle = normTitle.replace(" ", "")
            val artistTokens = splitArtistTokens(targetArtist)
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
                        .replace("&#39;", "'")
                        .replace("&apos;", "'")
                        .replace("&ldquo;", "\"")
                        .replace("&rdquo;", "\"")
                        .trim()
                    if (cleanTitle.isBlank()) continue
                    val lower = stripDiacritics(cleanTitle).lowercase()
                    if (!allowVariants && (isLikelyNonOriginalVariant(lower) || excludedTerms.any { lower.contains(it) })) {
                        continue
                    }

                    val durMs = parseDurationMs(item.optString("duration", "0:00"))
                    if (durMs < 70_000L || durMs > 600_000L) continue

                    val cleanNormTitle = normalizeKeyText(cleanTitle)
                    val compactCleanTitle = cleanNormTitle.replace(" ", "")
                    val authorNorm = normalizeKeyText(item.optString("author", ""))

                    val titleOk = normTitle.isBlank() ||
                        cleanNormTitle.contains(normTitle) ||
                        (compactNormTitle.length >= 3 && compactCleanTitle.contains(compactNormTitle))
                    if (!titleOk) continue

                    val artistMatches = artistTokens.isEmpty() || artistTokens.any { token ->
                        cleanNormTitle.contains(token) || authorNorm.contains(token)
                    }
                    val titleWordCount = normTitle.split(" ").count { it.isNotBlank() }
                    val tightDuration = expectedDurationMs >= 60_000L && abs(durMs - expectedDurationMs) <= 10_000L
                    if (!artistMatches && !(titleWordCount >= 3 && tightDuration)) continue

                    var score = if (artistMatches) 40 else 18
                    if (lower.contains("hi-res") || lower.contains("hires") || lower.contains("无损") ||
                        lower.contains("flac") || lower.contains("原版") || lower.contains("官方") ||
                        lower.contains("official") || lower.contains("audio")
                    ) {
                        score += 14
                    }
                    if (expectedDurationMs >= 60_000L) {
                        val diffSec = abs(durMs - expectedDurationMs) / 1000L
                        if (diffSec > 38L) continue
                        score += when {
                            diffSec <= 4L -> 40
                            diffSec <= 10L -> 24
                            diffSec <= 25L -> 10
                            else -> 2
                        }
                    }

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
            val normTitle = normalizeKeyText(targetTitle)
            val artistTokens = splitArtistTokens(targetArtist)
            val candidates = mutableListOf<Pair<Int, MusicTrack>>()

            runCatching {
                val coll = JSONObject(jsonBody).optJSONArray("collection") ?: return emptyList()
                for (i in 0 until coll.length()) {
                    val item = coll.optJSONObject(i) ?: continue
                    if (item.optString("policy", "") != "ALLOW") continue
                    val durMs = item.optLong("duration", 0L)
                    if (durMs < 70_000L || durMs > 540_000L) continue
                    val title = item.optString("title", "").trim()
                    val user = item.optJSONObject("user")?.optString("username", "").orEmpty()
                    val lower = stripDiacritics("$title $user").lowercase()
                    if (!allowVariants && (isLikelyNonOriginalVariant(lower) || excludedTerms.any { lower.contains(it) })) {
                        continue
                    }
                    val normCandTitle = normalizeKeyText(title)
                    val normCandCombined = normalizeKeyText("$title $user")
                    if (normTitle.isNotBlank() && !normCandTitle.contains(normTitle)) continue
                    val artistMatches = artistTokens.isEmpty() || artistTokens.any { token ->
                        normCandCombined.contains(token)
                    }
                    val tightDuration = expectedDurationMs >= 60_000L && abs(durMs - expectedDurationMs) <= 8_000L
                    if (!artistMatches && !(normTitle.split(" ").size >= 3 && tightDuration)) continue

                    var score = if (artistMatches) 28 else 12
                    if (expectedDurationMs >= 60_000L) {
                        val diffSec = abs(durMs - expectedDurationMs) / 1000L
                        if (diffSec > 35L) continue
                        score += when {
                            diffSec <= 6L -> 30
                            diffSec <= 20L -> 15
                            else -> 5
                        }
                    }

                    val trs = item.optJSONObject("media")?.optJSONArray("transcodings") ?: continue
                    var selectedTrUrl = ""
                    var selectedScore = -1
                    for (t in 0 until trs.length()) {
                        val tr = trs.optJSONObject(t) ?: continue
                        val fmt = tr.optJSONObject("format") ?: continue
                        val proto = fmt.optString("protocol")
                        val mime = fmt.optString("mime_type", "")
                        val trUrl = tr.optString("url", "")
                        if (!trUrl.startsWith("http")) continue
                        val s = when {
                            proto == "progressive" && mime.contains("audio/mpeg") -> 3
                            proto == "hls" && mime.contains("audio/mp4") -> 2
                            proto == "hls" && mime.contains("audio/mpeg") -> 1
                            else -> 0
                        }
                        if (s > selectedScore) {
                            selectedScore = s
                            selectedTrUrl = trUrl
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

        fun parseSoundCloudCatalogTracks(
            jsonBody: String,
            allowVariants: Boolean = false,
            limit: Int = 25
        ): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val excludedTerms = listOf(
                "karaoke", "tutorial", "reaction", "ai cover", "ringtone", "8d audio"
            )
            val list = mutableListOf<MusicTrack>()
            runCatching {
                val coll = JSONObject(jsonBody).optJSONArray("collection") ?: return emptyList()
                for (i in 0 until coll.length()) {
                    val item = coll.optJSONObject(i) ?: continue
                    if (item.optString("policy", "") != "ALLOW") continue
                    val durMs = item.optLong("duration", 0L)
                    if (durMs < 60_000L || durMs > 600_000L) continue
                    val title = item.optString("title", "").trim()
                    val user = item.optJSONObject("user")?.optString("username", "").orEmpty().ifBlank { "SoundCloud" }
                    if (title.isBlank()) continue
                    val lower = "$title $user".lowercase()
                    if (!allowVariants && (isLikelyNonOriginalVariant(lower) || excludedTerms.any { lower.contains(it) })) {
                        continue
                    }
                    val trs = item.optJSONObject("media")?.optJSONArray("transcodings") ?: continue
                    var selectedTrUrl = ""
                    var selectedScore = -1
                    for (t in 0 until trs.length()) {
                        val tr = trs.optJSONObject(t) ?: continue
                        val fmt = tr.optJSONObject("format") ?: continue
                        val proto = fmt.optString("protocol")
                        val mime = fmt.optString("mime_type", "")
                        val trUrl = tr.optString("url", "")
                        if (!trUrl.startsWith("http")) continue
                        val s = when {
                            proto == "progressive" && mime.contains("audio/mpeg") -> 3
                            proto == "hls" && mime.contains("audio/mp4") -> 2
                            proto == "hls" && mime.contains("audio/mpeg") -> 1
                            else -> 0
                        }
                        if (s > selectedScore) {
                            selectedScore = s
                            selectedTrUrl = trUrl
                        }
                    }
                    if (selectedTrUrl.isBlank()) continue
                    val scId = item.optLong("id", 0L)
                    val encodedTr = URLEncoder.encode(selectedTrUrl, "UTF-8")
                    val artwork = item.optString("artwork_url", "").replace("-large", "-t500x500")
                    list.add(
                        MusicTrack(
                            id = "sc_$scId",
                            title = title,
                            artist = user,
                            album = "SoundCloud",
                            durationMs = durMs,
                            artworkUrl = artwork,
                            streamUrl = "sc_hls://$scId?u=$encodedTr",
                            genre = "Music",
                            audioSpec = "SoundCloud · Full Audio",
                            isHiRes = false
                        )
                    )
                    if (list.size >= limit) break
                }
            }
            return list
        }

        fun parseSpotifyEmbedTrackHtml(html: String, trackId: String): MusicTrack? {
            if (html.isBlank()) return null
            return runCatching {
                val jsonRaw = Regex("""<script\s+id="__NEXT_DATA__"\s+type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
                    .find(html)?.groupValues?.getOrNull(1)
                    ?: return null
                val entity = JSONObject(jsonRaw)
                    .optJSONObject("props")
                    ?.optJSONObject("pageProps")
                    ?.optJSONObject("state")
                    ?.optJSONObject("data")
                    ?.optJSONObject("entity")
                    ?: return null
                val title = entity.optString("name", "").ifBlank { entity.optString("title", "") }.trim()
                if (title.isBlank()) return null
                val artistsArr = entity.optJSONArray("artists")
                val artist = if (artistsArr != null) {
                    (0 until artistsArr.length())
                        .mapNotNull { artistsArr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                        .joinToString(", ")
                } else ""
                val durationMs = entity.optLong("duration", 0L)
                val images = entity.optJSONObject("visualIdentity")?.optJSONArray("image")
                    ?: entity.optJSONObject("coverArt")?.optJSONArray("sources")
                var bestArtwork = ""
                var bestWidth = -1
                if (images != null) {
                    for (i in 0 until images.length()) {
                        val imgObj = images.optJSONObject(i) ?: continue
                        val url = imgObj.optString("url", "")
                        if (!url.startsWith("http")) continue
                        val w = imgObj.optInt("maxWidth", imgObj.optInt("width", 0))
                        if (w >= bestWidth) {
                            bestWidth = w
                            bestArtwork = url
                        }
                    }
                }
                MusicTrack(
                    id = "sp_${trackId.removePrefix("sp_")}",
                    title = title,
                    artist = artist.ifBlank { "Artis" },
                    album = "Spotify",
                    durationMs = if (durationMs > 0L) durationMs else 200_000L,
                    artworkUrl = bestArtwork,
                    streamUrl = "",
                    genre = "Pop",
                    audioSpec = "Official Master · Full Audio",
                    isHiRes = true
                )
            }.getOrNull()
        }

        fun parseAppleRssChartResponse(
            jsonBody: String,
            genreLabel: String = "Top Charts",
            limit: Int = 25
        ): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val out = mutableListOf<MusicTrack>()
            runCatching {
                val results = JSONObject(jsonBody)
                    .optJSONObject("feed")
                    ?.optJSONArray("results")
                    ?: return emptyList()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.optString("id", "").trim()
                    val title = item.optString("name", "").trim()
                    val artist = item.optString("artistName", "").trim()
                    if (id.isBlank() || title.isBlank()) continue
                    if (isLikelyNonOriginalVariant("$title $artist")) continue
                    val rawArt = item.optString("artworkUrl100", "")
                    val artwork = rawArt.replace(Regex("""/\d+x\d+bb\.jpg$"""), "/600x600bb.jpg")
                    out.add(
                        MusicTrack(
                            id = "am_$id",
                            title = title,
                            artist = artist.ifBlank { "Artis" },
                            album = genreLabel,
                            durationMs = 0L,
                            artworkUrl = artwork,
                            streamUrl = "",
                            genre = genreLabel,
                            audioSpec = "Chart · Full Audio",
                            isHiRes = true
                        )
                    )
                    if (out.size >= limit) break
                }
            }
            return out
        }

        fun parseDeezerTracksResponse(
            jsonBody: String,
            genreLabel: String = "Official",
            allowVariants: Boolean = false,
            limit: Int = 25
        ): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val out = mutableListOf<MusicTrack>()
            runCatching {
                val root = JSONObject(jsonBody)
                val data = root.optJSONArray("data")
                    ?: root.optJSONObject("tracks")?.optJSONArray("data")
                    ?: return emptyList()
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optLong("id", 0L)
                    val title = item.optString("title", "").ifBlank { item.optString("title_short", "") }.trim()
                    if (id <= 0L || title.isBlank()) continue
                    val durSec = item.optLong("duration", 0L)
                    if (durSec < 60L) continue
                    val artist = item.optJSONObject("artist")?.optString("name", "").orEmpty().trim().ifBlank { "Artis" }
                    val albumObj = item.optJSONObject("album")
                    val album = albumObj?.optString("title", "").orEmpty().trim()
                    if (!allowVariants && isLikelyNonOriginalVariant("$title $artist $album")) continue
                    val artworkUrl = albumObj?.optString("cover_xl", "").orEmpty()
                        .ifBlank { albumObj?.optString("cover_big", "").orEmpty() }
                        .ifBlank { albumObj?.optString("cover_medium", "").orEmpty() }
                        .replace("http://", "https://")
                    // Never store Deezer's 30s preview MP3 URL; streamUrl stays empty until full stream resolves.
                    out.add(
                        MusicTrack(
                            id = "dz_$id",
                            title = title,
                            artist = artist,
                            album = album.ifBlank { genreLabel },
                            durationMs = durSec * 1000L,
                            artworkUrl = artworkUrl,
                            streamUrl = "",
                            genre = genreLabel,
                            audioSpec = "Deezer · Official Master",
                            isHiRes = true
                        )
                    )
                    if (out.size >= limit) break
                }
            }
            return out
        }

        fun parseItunesSearchResponse(
            jsonBody: String,
            allowVariants: Boolean = false,
            limit: Int = 25
        ): List<MusicTrack> {
            if (jsonBody.isBlank()) return emptyList()
            val out = mutableListOf<MusicTrack>()
            runCatching {
                val results = JSONObject(jsonBody).optJSONArray("results") ?: return emptyList()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val wrapper = item.optString("wrapperType", "track")
                    if (wrapper != "track" && wrapper.isNotBlank()) continue
                    val id = item.optLong("trackId", 0L)
                    val title = item.optString("trackName", "").trim()
                    val artist = item.optString("artistName", "").trim()
                    if (id <= 0L || title.isBlank()) continue
                    val durMs = item.optLong("trackTimeMillis", 0L)
                    if (durMs < 60_000L) continue
                    val album = item.optString("collectionName", "").trim()
                    if (!allowVariants && isLikelyNonOriginalVariant("$title $artist $album")) continue
                    val rawArt = item.optString("artworkUrl100", "").ifBlank { item.optString("artworkUrl60", "") }
                    val artworkUrl = rawArt.replace(Regex("""/\d+x\d+bb\.jpg$"""), "/600x600bb.jpg")
                        .replace("http://", "https://")
                    // Never store iTunes's 30s previewUrl; streamUrl stays empty until full stream resolves.
                    out.add(
                        MusicTrack(
                            id = "am_$id",
                            title = title,
                            artist = artist.ifBlank { "Artis" },
                            album = album.ifBlank { "Apple Music" },
                            durationMs = durMs,
                            artworkUrl = artworkUrl,
                            streamUrl = "",
                            genre = item.optString("primaryGenreName", "Official").ifBlank { "Official" },
                            audioSpec = "Apple Catalog · Full Audio",
                            isHiRes = true
                        )
                    )
                    if (out.size >= limit) break
                }
            }
            return out
        }

        fun curatedPopularStarterTracks(): List<MusicTrack> = listOf(
            MusicTrack(
                id = "sp_7so0lgd0zP2Sbgs2d7a1SZ",
                title = "Die With A Smile",
                artist = "Lady Gaga, Bruno Mars",
                album = "Global Hits",
                durationMs = 251_667L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e02b0860cf0a98e09663c82290c",
                streamUrl = "",
                genre = "Pop",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_5vNRhkKd0yEAg8suGBpjeY",
                title = "APT.",
                artist = "ROSÉ, Bruno Mars",
                album = "Global Hits",
                durationMs = 169_917L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e0246085aa1855bd888abc51a5a",
                streamUrl = "",
                genre = "Pop",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_6dOtVTDdiauQNBQEDOtlAB",
                title = "BIRDS OF A FEATHER",
                artist = "Billie Eilish",
                album = "HIT ME HARD AND SOFT",
                durationMs = 210_373L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e0271d62ea7ea8a5be92d3c1f62",
                streamUrl = "",
                genre = "Pop",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_0VjIjW4GlUZAMYd2vXMi3b",
                title = "Blinding Lights",
                artist = "The Weeknd",
                album = "After Hours",
                durationMs = 200_040L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e028863bc11d2aa12b54f5aeb36",
                streamUrl = "",
                genre = "Pop",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_2qSkIjg1o9h3YT9RAgYN75",
                title = "Espresso",
                artist = "Sabrina Carpenter",
                album = "Short n' Sweet",
                durationMs = 175_459L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e02659cd4673230913b3918e0d5",
                streamUrl = "",
                genre = "Pop",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_7zOVh5fGpEwSbZd0g9z80B",
                title = "Satu Bulan",
                artist = "Bernadya",
                album = "Sialnya, Hidup Harus Tetap Berjalan",
                durationMs = 200_476L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e02cb1e5f7d0942bf9196c1e711",
                streamUrl = "",
                genre = "Indonesia",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_6O0WEM0QNEhqpU50BKui7o",
                title = "Sial",
                artist = "Mahalini",
                album = "Fábula",
                durationMs = 243_724L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e026f713eb92ebf7ca05a562542",
                streamUrl = "",
                genre = "Indonesia",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_3blvSatB9XD5i705K4j2yP",
                title = "Komang",
                artist = "Raim Laode",
                album = "Komang",
                durationMs = 222_706L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e02a9d1f9b5d3275b0625e13e79",
                streamUrl = "",
                genre = "Indonesia",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_1BxfuPKGuaTgP7aM0Bbdwr",
                title = "Cruel Summer",
                artist = "Taylor Swift",
                album = "Lover",
                durationMs = 178_426L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e02e787cffec20aa2a396a61647",
                streamUrl = "",
                genre = "Pop",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_2CGNAOSuO1MEFCbBRgUzjd",
                title = "luther (with sza)",
                artist = "Kendrick Lamar, SZA",
                album = "GNX",
                durationMs = 177_598L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e027e5e269471fe4a43a42e2f15",
                streamUrl = "",
                genre = "Hip-Hop",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_4Dvkj6JhhA12EX05fT7y2e",
                title = "As It Was",
                artist = "Harry Styles",
                album = "Harry's House",
                durationMs = 167_303L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e0282ce362511fb3d9dda6578ee",
                streamUrl = "",
                genre = "Pop",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            ),
            MusicTrack(
                id = "sp_2gcMYiZzzmzoF8PPAfL3IO",
                title = "Untungnya, Hidup Harus Tetap Berjalan",
                artist = "Bernadya",
                album = "Sialnya, Hidup Harus Tetap Berjalan",
                durationMs = 182_903L,
                artworkUrl = "https://i.scdn.co/image/ab67616d00001e0227693aaf059002bba3a7655a",
                streamUrl = "",
                genre = "Indonesia",
                audioSpec = "Full Studio · Audio",
                isHiRes = true
            )
        )
    }
}

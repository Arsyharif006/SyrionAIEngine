package com.example.audio

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.model.DspSettings
import com.example.model.LyricLine
import com.example.model.MusicTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sin

private const val TAG = "BunnyAudioPlayer"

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

private fun userAgentForStreamUrl(url: String): String {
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

internal fun isBilibiliStreamHost(url: String): Boolean =
    url.contains("bilivideo.", ignoreCase = true) ||
        url.contains("akamaized.net", ignoreCase = true) ||
        url.contains("acgvideo.", ignoreCase = true) ||
        url.contains("hdslb.com", ignoreCase = true) ||
        url.contains("szbdyd.com", ignoreCase = true)

internal fun enhanceStreamRequest(orig: okhttp3.Request): okhttp3.Request {
    val url = orig.url.toString()
    val ua = userAgentForStreamUrl(url)
    val builder = orig.newBuilder().header("User-Agent", ua)
    if (isBilibiliStreamHost(url)) {
        builder.header("Referer", "https://www.bilibili.com/")
        builder.header("Origin", "https://www.bilibili.com")
        // Bilibili UPOS CDN returns HTTP 567 when Media3 OkHttpDataSource omits Range on offset 0
        if (orig.header("Range").isNullOrBlank()) {
            builder.header("Range", "bytes=0-")
        }
    } else if (url.contains("googlevideo.com", true) && !url.contains("manifest.googlevideo.com", true)) {
        when {
            url.contains("c=WEB_REMIX", true) || url.contains("c=MWEB", true) ->
                builder.header("Referer", "https://music.youtube.com/")
            url.contains("c=WEB", true) ||
                url.contains("c=TVHTML5", true) ||
                url.contains("c=VISIONOS", true) ->
                builder.header("Referer", "https://www.youtube.com/")
        }
    }
    return builder.build()
}

data class AudioPlaybackState(
    val currentTrack: MusicTrack? = null,
    val queue: List<MusicTrack> = emptyList(),
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentLyric: String = "",
    val nextLyric: String = "",
    val currentLyricIndex: Int = 0,
    val currentLyricProgress: Float = 0.5f,
    val shuffleEnabled: Boolean = false,
    val repeatOneEnabled: Boolean = false,
    val dsp: DspSettings = DspSettings(),
    val spectrumBars: List<Float> = List(36) { 0.12f },
    val errorMessage: String? = null
)

@OptIn(UnstableApi::class)
class BunnyAudioPlayer(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var exoPlayer: ExoPlayer? = null
    private var bassBoost: BassBoost? = null
    private var equalizer: Equalizer? = null
    @Suppress("DEPRECATION")
    private var virtualizer: Virtualizer? = null
    private var tickerJob: Job? = null
    private var prepareTimeoutJob: Job? = null

    private val recoveryAttemptCounts = mutableMapOf<String, Int>()

    private fun canAttemptRecovery(trackId: String): Boolean {
        val used = recoveryAttemptCounts[trackId] ?: 0
        if (used >= 2) return false
        recoveryAttemptCounts[trackId] = used + 1
        return true
    }

    var onSourcePlaybackFailed: ((MusicTrack) -> Unit)? = null
    var onRequestPlayTrack: ((MusicTrack, List<MusicTrack>) -> Unit)? = null

    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    private val streamHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                chain.proceed(enhanceStreamRequest(chain.request()))
            }
            .build()
    }

    private fun getOrCreateExoPlayer(): ExoPlayer {
        exoPlayer?.let { return it }

        val okHttpFactory = OkHttpDataSource.Factory(streamHttpClient)
        val dataSourceFactory = DefaultDataSource.Factory(context, okHttpFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                10_000, // minBufferMs
                35_000, // maxBufferMs
                400,    // bufferForPlaybackMs — starts streaming in ~400ms
                900     // bufferForPlaybackAfterRebufferMs
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val track = _state.value.currentTrack ?: return
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        _state.value = _state.value.copy(
                            isBuffering = true,
                            errorMessage = null
                        )
                        scheduleBufferingTimeout(track)
                    }
                    Player.STATE_READY -> {
                        prepareTimeoutJob?.cancel()
                        val rawDur = player.duration
                        val dur = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else track.durationMs
                        if (isAnyDspActive(_state.value.dsp) && player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
                            attachAudioEffects(player.audioSessionId)
                        }
                        _state.value = _state.value.copy(
                            isBuffering = false,
                            isPlaying = player.isPlaying,
                            durationMs = dur,
                            errorMessage = null
                        )
                        updateLyricsAt(player.currentPosition.coerceAtLeast(0L), track.syncedLyrics, track.plainLyrics)
                        if (player.isPlaying) startTicker()
                    }
                    Player.STATE_ENDED -> {
                        prepareTimeoutJob?.cancel()
                        if (_state.value.repeatOneEnabled) {
                            player.seekTo(0L)
                            player.play()
                            _state.value = _state.value.copy(isPlaying = true, positionMs = 0L)
                        } else {
                            playNext()
                        }
                    }
                    Player.STATE_IDLE -> {
                        prepareTimeoutJob?.cancel()
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(isPlaying = isPlaying)
                if (isPlaying) {
                    startTicker()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                prepareTimeoutJob?.cancel()
                val track = _state.value.currentTrack ?: return
                Log.w(TAG, "ExoPlayer error (${error.errorCodeName}) for ${track.title}: ${error.message}")
                val callback = onSourcePlaybackFailed
                if (callback != null && canAttemptRecovery(track.id)) {
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        isBuffering = true,
                        errorMessage = null
                    )
                    callback(track)
                } else {
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = "Audio tidak dapat diputar (${error.errorCode})"
                    )
                }
            }
        })

        exoPlayer = player
        return player
    }

    fun setQueueAndPlay(
        track: MusicTrack,
        queue: List<MusicTrack>,
        awaitExternalResolve: Boolean = false
    ) {
        recoveryAttemptCounts.remove(track.id)
        _state.value = _state.value.copy(
            currentTrack = track,
            queue = queue,
            isBuffering = true,
            isPlaying = false,
            positionMs = 0L,
            durationMs = track.durationMs,
            currentLyricProgress = 0.35f,
            errorMessage = null
        )
        if (!awaitExternalResolve) {
            startSource(track)
        } else {
            pauseAndClearCurrentMedia()
        }
    }

    fun playRecoveredTrack(track: MusicTrack) {
        val updatedQueue = _state.value.queue.map { if (it.id == track.id) track else it }
        _state.value = _state.value.copy(
            currentTrack = track,
            queue = updatedQueue,
            isBuffering = true,
            isPlaying = false,
            durationMs = track.durationMs,
            errorMessage = null
        )
        startSource(track)
    }

    fun markPlaybackError(message: String) {
        prepareTimeoutJob?.cancel()
        _state.value = _state.value.copy(
            isPlaying = false,
            isBuffering = false,
            errorMessage = message
        )
    }

    private fun pauseAndClearCurrentMedia() {
        prepareTimeoutJob?.cancel()
        tickerJob?.cancel()
        runCatching {
            exoPlayer?.stop()
            exoPlayer?.clearMediaItems()
        }
    }

    private fun scheduleBufferingTimeout(track: MusicTrack) {
        prepareTimeoutJob?.cancel()
        prepareTimeoutJob = scope.launch {
            delay(14_000L)
            if (_state.value.currentTrack?.id == track.id &&
                _state.value.isBuffering &&
                !_state.value.isPlaying
            ) {
                Log.w(TAG, "ExoPlayer buffering timed out for ${track.title}, triggering recovery")
                val callback = onSourcePlaybackFailed
                if (callback != null && canAttemptRecovery(track.id)) {
                    pauseAndClearCurrentMedia()
                    callback(track)
                } else {
                    pauseAndClearCurrentMedia()
                    markPlaybackError("Koneksi stream lambat, ketuk untuk coba lagi")
                }
            }
        }
    }

    private fun startSource(track: MusicTrack) {
        prepareTimeoutJob?.cancel()
        val local = track.localPath
        val source = when {
            !local.isNullOrBlank() && local.startsWith("content://") -> local
            !local.isNullOrBlank() && File(local).let { it.exists() && it.length() > 1024L } -> local
            track.streamUrl.startsWith("http://", true) || track.streamUrl.startsWith("https://", true) -> track.streamUrl
            else -> ""
        }
        if (source.isBlank()) {
            val callback = onSourcePlaybackFailed
            if (callback != null && canAttemptRecovery(track.id)) {
                _state.value = _state.value.copy(
                    isBuffering = true,
                    isPlaying = false,
                    errorMessage = null
                )
                callback(track)
            } else {
                _state.value = _state.value.copy(
                    isBuffering = false,
                    isPlaying = false,
                    errorMessage = "Audio tidak tersedia untuk lagu ini"
                )
            }
            return
        }

        try {
            val player = getOrCreateExoPlayer()
            val uri = when {
                source.startsWith("http://", true) ||
                    source.startsWith("https://", true) ||
                    source.startsWith("content://", true) ||
                    source.startsWith("file://", true) -> Uri.parse(source)
                else -> Uri.fromFile(File(source))
            }
            val itemBuilder = MediaItem.Builder()
                .setUri(uri)
                .setMediaId(track.id)

            if (source.contains(".m3u8", ignoreCase = true) ||
                source.contains("manifest.googlevideo.com", ignoreCase = true) ||
                source.contains("soundcloud.cloud", ignoreCase = true) ||
                source.contains("sndcdn.com/playlist", ignoreCase = true)
            ) {
                itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }

            player.setMediaItem(itemBuilder.build())
            player.prepare()
            player.playWhenReady = true
            updateLyricsAt(0L, track.syncedLyrics, track.plainLyrics)
            scheduleBufferingTimeout(track)
        } catch (e: Exception) {
            prepareTimeoutJob?.cancel()
            Log.e(TAG, "Failed to start ExoPlayer", e)
            val callback = onSourcePlaybackFailed
            if (callback != null && canAttemptRecovery(track.id)) {
                callback(track)
            } else {
                _state.value = _state.value.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = e.localizedMessage
                )
            }
        }
    }

    private fun isAnyDspActive(dsp: DspSettings): Boolean {
        return dsp.bassBoostDb > 0.2f ||
            dsp.vocalGainDb != 0f ||
            dsp.spatialEnabled ||
            dsp.surroundPercent > 0 ||
            dsp.eqBandsActive > 0
    }

    @Suppress("DEPRECATION")
    private fun attachAudioEffects(sessionId: Int) {
        if (sessionId <= 0) return
        runCatching {
            bassBoost?.release()
            bassBoost = BassBoost(0, sessionId)
        }
        runCatching {
            equalizer?.release()
            equalizer = Equalizer(0, sessionId)
        }
        runCatching {
            virtualizer?.release()
            virtualizer = Virtualizer(0, sessionId)
        }
        applyDsp(_state.value.dsp)
    }

    @Suppress("DEPRECATION")
    private fun applyDsp(dsp: DspSettings) {
        runCatching {
            bassBoost?.let { bb ->
                bb.enabled = dsp.bassBoostDb > 0.2f
                val strength = ((dsp.bassBoostDb / 10f) * 1000f).toInt().coerceIn(0, 1000)
                bb.setStrength(strength.toShort())
            }
        }
        runCatching {
            virtualizer?.let { virt ->
                val enabled = dsp.spatialEnabled || dsp.surroundPercent > 0
                virt.enabled = enabled
                val strength = if (dsp.spatialEnabled) {
                    (dsp.surroundPercent * 10).coerceIn(250, 1000)
                } else {
                    (dsp.surroundPercent * 8).coerceIn(0, 1000)
                }
                virt.setStrength(strength.toShort())
            }
        }
        runCatching {
            equalizer?.let { eq ->
                eq.enabled = dsp.eqBandsActive > 0
                val bands = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                val minLvl = range[0].toInt()
                val maxLvl = range[1].toInt()
                for (b in 0 until bands) {
                    val centerHz = eq.getCenterFreq(b.toShort()) / 1000
                    val targetMb = when {
                        centerHz < 200 -> (dsp.bassBoostDb * 90f).toInt()
                        centerHz in 800..4200 -> (dsp.vocalGainDb * 160f).toInt()
                        else -> when (dsp.eqPresetName) {
                            "Bass Boost" -> if (centerHz < 400) 450 else -80
                            "Vocal Clarity" -> if (centerHz in 600..4500) 420 else -120
                            "Bright Pop" -> if (centerHz > 5000) 360 else 120
                            else -> 120
                        }
                    }.coerceIn(minLvl, maxLvl)
                    eq.setBandLevel(b.toShort(), targetMb.toShort())
                }
            }
        }
    }

    fun togglePlayPause() {
        val snap = _state.value
        val player = exoPlayer
        if (player == null || player.mediaItemCount == 0 || player.playbackState == Player.STATE_IDLE) {
            if (snap.isBuffering && player == null) {
                return
            }
            val cur = snap.currentTrack ?: return
            val cb = onRequestPlayTrack
            if (cb != null) {
                cb(cur, snap.queue.ifEmpty { listOf(cur) })
            } else {
                startSource(cur)
            }
            return
        }
        runCatching {
            if (player.isPlaying) {
                player.pause()
                _state.value = _state.value.copy(isPlaying = false)
            } else {
                player.play()
                _state.value = _state.value.copy(isPlaying = true)
                startTicker()
            }
        }
    }

    fun stopPlayback() {
        pauseAndClearCurrentMedia()
        recoveryAttemptCounts.clear()
        val prev = _state.value
        _state.value = AudioPlaybackState(
            shuffleEnabled = prev.shuffleEnabled,
            repeatOneEnabled = prev.repeatOneEnabled,
            dsp = prev.dsp
        )
    }

    fun seekTo(positionMs: Long) {
        runCatching {
            exoPlayer?.seekTo(positionMs.coerceAtLeast(0L))
            val track = _state.value.currentTrack
            _state.value = _state.value.copy(positionMs = positionMs)
            if (track != null) {
                updateLyricsAt(positionMs, track.syncedLyrics, track.plainLyrics)
            }
        }
    }

    fun toggleShuffle() {
        _state.value = _state.value.copy(shuffleEnabled = !_state.value.shuffleEnabled)
    }

    fun toggleRepeatOne() {
        _state.value = _state.value.copy(repeatOneEnabled = !_state.value.repeatOneEnabled)
    }

    fun playNext() {
        val q = _state.value.queue
        val cur = _state.value.currentTrack ?: return
        if (q.isEmpty()) return
        val next = if (_state.value.shuffleEnabled && q.size > 1) {
            q.filter { it.id != cur.id }.randomOrNull() ?: q.first()
        } else {
            val idx = q.indexOfFirst { it.id == cur.id }
            q[(idx + 1).mod(q.size)]
        }
        val cb = onRequestPlayTrack
        if (cb != null) {
            cb(next, q)
        } else {
            setQueueAndPlay(next, q)
        }
    }

    fun playPrevious() {
        val q = _state.value.queue
        val cur = _state.value.currentTrack ?: return
        if (q.isEmpty()) return
        val idx = q.indexOfFirst { it.id == cur.id }
        val prev = q[(idx - 1).mod(q.size)]
        val cb = onRequestPlayTrack
        if (cb != null) {
            cb(prev, q)
        } else {
            setQueueAndPlay(prev, q)
        }
    }

    fun updateCurrentTrackMetadata(track: MusicTrack) {
        val updatedQueue = _state.value.queue.map { if (it.id == track.id) track else it }
        if (_state.value.currentTrack?.id == track.id) {
            _state.value = _state.value.copy(
                currentTrack = track,
                queue = updatedQueue
            )
            updateLyricsAt(_state.value.positionMs, track.syncedLyrics, track.plainLyrics)
        } else {
            _state.value = _state.value.copy(queue = updatedQueue)
        }
    }

    fun updateDsp(transform: (DspSettings) -> DspSettings) {
        val next = transform(_state.value.dsp)
        _state.value = _state.value.copy(dsp = next)
        val sessionId = runCatching { exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET }
            .getOrDefault(C.AUDIO_SESSION_ID_UNSET)
        if (sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId > 0 &&
            bassBoost == null && equalizer == null && virtualizer == null && isAnyDspActive(next)
        ) {
            attachAudioEffects(sessionId)
        } else {
            applyDsp(next)
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var tick = 0
            while (isActive) {
                val player = exoPlayer
                val playing = runCatching { player?.isPlaying == true }.getOrDefault(false)
                if (playing && player != null) {
                    val pos = runCatching { player.currentPosition.coerceAtLeast(0L) }
                        .getOrDefault(_state.value.positionMs)
                    val track = _state.value.currentTrack
                    if (track != null) {
                        updateLyricsAt(pos, track.syncedLyrics, track.plainLyrics)
                    }
                    val bars = List(36) { idx ->
                        val wave = sin((tick * 0.35 + idx * 0.55)).toFloat()
                        val bassWeight = if (idx < 10) 0.25f * (_state.value.dsp.bassBoostDb / 5f).coerceIn(0.4f, 1.4f) else 0f
                        (0.28f + 0.52f * abs(wave) + bassWeight).coerceIn(0.10f, 1.0f)
                    }
                    _state.value = _state.value.copy(
                        positionMs = pos,
                        isPlaying = true,
                        spectrumBars = bars
                    )
                } else {
                    _state.value = _state.value.copy(
                        spectrumBars = List(36) { 0.12f }
                    )
                }
                tick++
                delay(120L)
            }
        }
    }

    private fun updateLyricsAt(posMs: Long, synced: List<LyricLine>, plain: String) {
        if (synced.isNotEmpty()) {
            val idx = synced.indexOfLast { it.timeMs <= posMs }.coerceAtLeast(0)
            val currentLine = synced[idx].text
            val nextObj = synced.getOrNull(idx + 1)
            val nextLine = nextObj?.text ?: ""
            val start = synced[idx].timeMs
            val end = nextObj?.timeMs ?: (start + 4500L)
            val lineSpan = (end - start).coerceAtLeast(800L)
            val progress = ((posMs - start).toFloat() / lineSpan.toFloat()).coerceIn(0.15f, 1f)
            _state.value = _state.value.copy(
                currentLyric = currentLine,
                nextLyric = nextLine,
                currentLyricIndex = idx,
                currentLyricProgress = progress
            )
        } else if (plain.isNotBlank()) {
            val lines = plain.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val current = _state.value.currentTrack
            val approxIdx = if (lines.isNotEmpty() && (current?.durationMs ?: 0L) > 0L) {
                ((posMs.toFloat() / current!!.durationMs.toFloat()) * lines.size).toInt().coerceIn(0, lines.lastIndex)
            } else 0
            _state.value = _state.value.copy(
                currentLyric = lines.getOrElse(approxIdx) { current?.title.orEmpty() },
                nextLyric = lines.getOrNull(approxIdx + 1) ?: "",
                currentLyricIndex = approxIdx,
                currentLyricProgress = 0.55f
            )
        } else {
            val track = _state.value.currentTrack
            _state.value = _state.value.copy(
                currentLyric = track?.title.orEmpty(),
                nextLyric = track?.artist.orEmpty(),
                currentLyricIndex = 0,
                currentLyricProgress = 0.5f
            )
        }
    }

    fun releasePlayer() {
        prepareTimeoutJob?.cancel()
        tickerJob?.cancel()
        runCatching { bassBoost?.release() }
        runCatching { equalizer?.release() }
        runCatching { virtualizer?.release() }
        runCatching { exoPlayer?.release() }
        bassBoost = null
        equalizer = null
        virtualizer = null
        exoPlayer = null
    }
}

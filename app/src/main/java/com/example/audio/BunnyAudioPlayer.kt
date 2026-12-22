package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.net.Uri
import android.util.Log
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
import kotlin.math.abs
import kotlin.math.sin

private const val TAG = "BunnyAudioPlayer"

data class AudioPlaybackState(
    val currentTrack: MusicTrack? = null,
    val queue: List<MusicTrack> = emptyList(),
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val currentLyric: String = "",
    val nextLyric: String = "",
    val currentLyricProgress: Float = 0.5f,
    val dsp: DspSettings = DspSettings(),
    val spectrumBars: List<Float> = List(36) { 0.12f },
    val errorMessage: String? = null
)

class BunnyAudioPlayer(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var mediaPlayer: MediaPlayer? = null
    private var bassBoost: BassBoost? = null
    private var equalizer: Equalizer? = null
    private var virtualizer: Virtualizer? = null
    private var tickerJob: Job? = null

    private val recoveryAttemptedIds = mutableSetOf<String>()

    var onSourcePlaybackFailed: ((MusicTrack) -> Unit)? = null

    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    fun setQueueAndPlay(
        track: MusicTrack,
        queue: List<MusicTrack>,
        awaitExternalResolve: Boolean = false
    ) {
        recoveryAttemptedIds.remove(track.id)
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
            releasePlayer()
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
        _state.value = _state.value.copy(
            isPlaying = false,
            isBuffering = false,
            errorMessage = message
        )
    }

    private fun startSource(track: MusicTrack) {
        releasePlayer()
        val local = track.localPath
        val source = when {
            !local.isNullOrBlank() && local.startsWith("content://") -> local
            !local.isNullOrBlank() && java.io.File(local).let { it.exists() && it.length() > 1024L } -> local
            track.streamUrl.startsWith("http://", true) || track.streamUrl.startsWith("https://", true) -> track.streamUrl
            else -> ""
        }
        if (source.isBlank()) {
            val callback = onSourcePlaybackFailed
            if (callback != null && recoveryAttemptedIds.add(track.id)) {
                callback(track)
            } else {
                _state.value = _state.value.copy(
                    isBuffering = false,
                    isPlaying = false,
                    errorMessage = "Stream lagu sedang dimuat, ketuk lagi sebentar"
                )
            }
            return
        }

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                if (source.startsWith("http://", ignoreCase = true) ||
                    source.startsWith("https://", ignoreCase = true)
                ) {
                    val ua = if (source.contains("googlevideo.com", ignoreCase = true)) {
                        "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
                    } else {
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36"
                    }
                    val headers = mutableMapOf("User-Agent" to ua)
                    if (source.contains("bilivideo.", true) || source.contains("akamaized.net", true)) {
                        headers["Referer"] = "https://www.bilibili.com/"
                    }
                    setDataSource(context, Uri.parse(source), headers)
                } else if (source.startsWith("content://")) {
                    setDataSource(context, Uri.parse(source))
                } else {
                    setDataSource(source)
                }
                setOnPreparedListener { player ->
                    if (isAnyDspActive(_state.value.dsp)) {
                        attachAudioEffects(player.audioSessionId)
                    }
                    player.start()
                    val dur = player.duration.toLong().takeIf { it > 0 } ?: track.durationMs
                    _state.value = _state.value.copy(
                        isPlaying = true,
                        isBuffering = false,
                        durationMs = dur,
                        errorMessage = null
                    )
                    updateLyricsAt(0L, track.syncedLyrics, track.plainLyrics)
                    startTicker()
                }
                setOnCompletionListener {
                    playNext()
                }
                setOnErrorListener { _, what, extra ->
                    Log.w(TAG, "MediaPlayer error what=$what extra=$extra for ${track.title}")
                    val callback = onSourcePlaybackFailed
                    if (callback != null && recoveryAttemptedIds.add(track.id)) {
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
                            errorMessage = "Audio tidak dapat diputar ($what)"
                        )
                    }
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize MediaPlayer", e)
            val callback = onSourcePlaybackFailed
            if (callback != null && recoveryAttemptedIds.add(track.id)) {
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

    private fun attachAudioEffects(sessionId: Int) {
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
        val mp = mediaPlayer
        if (mp == null) {
            _state.value.currentTrack?.let { startSource(it) }
            return
        }
        runCatching {
            if (mp.isPlaying) {
                mp.pause()
                _state.value = _state.value.copy(isPlaying = false)
            } else {
                mp.start()
                _state.value = _state.value.copy(isPlaying = true)
                startTicker()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        runCatching {
            mediaPlayer?.seekTo(positionMs.toInt())
            val track = _state.value.currentTrack
            _state.value = _state.value.copy(positionMs = positionMs)
            if (track != null) {
                updateLyricsAt(positionMs, track.syncedLyrics, track.plainLyrics)
            }
        }
    }

    fun playNext() {
        val q = _state.value.queue
        val cur = _state.value.currentTrack ?: return
        if (q.isEmpty()) return
        val idx = q.indexOfFirst { it.id == cur.id }
        val next = q[(idx + 1).mod(q.size)]
        setQueueAndPlay(next, q)
    }

    fun playPrevious() {
        val q = _state.value.queue
        val cur = _state.value.currentTrack ?: return
        if (q.isEmpty()) return
        val idx = q.indexOfFirst { it.id == cur.id }
        val prev = q[(idx - 1).mod(q.size)]
        setQueueAndPlay(prev, q)
    }

    fun updateCurrentTrackMetadata(track: MusicTrack) {
        if (_state.value.currentTrack?.id == track.id) {
            _state.value = _state.value.copy(currentTrack = track)
            updateLyricsAt(_state.value.positionMs, track.syncedLyrics, track.plainLyrics)
        }
    }

    fun updateDsp(transform: (DspSettings) -> DspSettings) {
        val next = transform(_state.value.dsp)
        _state.value = _state.value.copy(dsp = next)
        val sessionId = runCatching { mediaPlayer?.audioSessionId ?: 0 }.getOrDefault(0)
        if (sessionId > 0 && bassBoost == null && equalizer == null && virtualizer == null && isAnyDspActive(next)) {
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
                val mp = mediaPlayer
                val playing = runCatching { mp?.isPlaying == true }.getOrDefault(false)
                if (playing && mp != null) {
                    val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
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
                currentLyricProgress = 0.55f
            )
        } else {
            val track = _state.value.currentTrack
            _state.value = _state.value.copy(
                currentLyric = track?.title.orEmpty(),
                nextLyric = track?.artist.orEmpty(),
                currentLyricProgress = 0.5f
            )
        }
    }

    fun releasePlayer() {
        tickerJob?.cancel()
        runCatching { bassBoost?.release() }
        runCatching { equalizer?.release() }
        runCatching { virtualizer?.release() }
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        bassBoost = null
        equalizer = null
        virtualizer = null
        mediaPlayer = null
    }
}

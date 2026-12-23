package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.ai.CUSTOM_LOCAL_GGUF_MODEL_ID
import com.example.ai.OfflineModelManager
import com.example.ai.findAiModelSpec
import com.example.audio.AudioPlaybackState
import com.example.model.AiRecommendedTrack
import com.example.model.BrowserPageContext
import com.example.model.ChatAttachment
import com.example.model.ChatAttachmentType
import com.example.model.ChatMessage
import com.example.model.OfflineModelState
import com.example.model.OfflineModelStatus
import com.example.ui.components.MiniPlayerBar
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyDanger
import com.example.ui.theme.SyrionBlueGlow
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextPrimary
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent
import java.io.File

private val SUPPORTED_CHAT_DOCUMENT_MIME_TYPES = arrayOf(
    "application/pdf",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.ms-powerpoint",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/vnd.ms-excel",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.oasis.opendocument.text",
    "application/vnd.oasis.opendocument.presentation",
    "application/vnd.oasis.opendocument.spreadsheet",
    "application/rtf",
    "text/rtf",
    "text/plain",
    "text/csv",
    "text/markdown"
)

@Composable
fun ChatAiScreen(
    messages: List<ChatMessage>,
    pendingAttachments: List<ChatAttachment> = emptyList(),
    activeModelId: String,
    activeModelState: OfflineModelState? = null,
    isGenerating: Boolean,
    errorMessage: String?,
    activePageContext: BrowserPageContext?,
    playback: AudioPlaybackState,
    libraryCount: Int,
    wakeWordEnabled: Boolean,
    onBack: () -> Unit,
    onSendMessage: (String) -> Unit,
    onCancelGeneration: () -> Unit = {},
    onAttachPhoto: (Uri) -> Unit = {},
    onAttachPdf: (Uri) -> Unit = {},
    onRemoveAttachment: (String) -> Unit = {},
    onClearChat: () -> Unit,
    onClearPageContext: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onDownloadActiveModel: () -> Unit = {},
    onCancelModelDownload: () -> Unit = {},
    onImportLocalGguf: (Uri) -> Unit = {},
    onPauseWakeWordForStt: (Boolean) -> Unit,
    onPlayAiTrack: (AiRecommendedTrack, List<AiRecommendedTrack>) -> Unit,
    onPlayAllAiTracks: (List<AiRecommendedTrack>) -> Unit,
    onAddAiTrackToLibrary: (AiRecommendedTrack) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    onStopTrack: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var input by remember { mutableStateOf("") }
    var isSttListening by remember { mutableStateOf(false) }
    var sttPartialText by remember { mutableStateOf("") }
    var sttErrorText by remember { mutableStateOf<String?>(null) }
    var activeRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var sttSessionId by remember { mutableIntStateOf(0) }
    var sttStartJob by remember { mutableStateOf<Job?>(null) }
    var didPauseWakeForStt by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    fun releaseRecognizerOnly() {
        sttSessionId++
        sttStartJob?.cancel()
        sttStartJob = null
        val old = activeRecognizer
        activeRecognizer = null
        if (old != null) {
            runCatching {
                old.stopListening()
                old.cancel()
            }
            mainHandler.post {
                runCatching { old.destroy() }
            }
        }
    }

    fun setWakePaused(paused: Boolean) {
        if (paused) {
            if (!didPauseWakeForStt) {
                didPauseWakeForStt = true
                onPauseWakeWordForStt(true)
            }
        } else if (didPauseWakeForStt) {
            didPauseWakeForStt = false
            onPauseWakeWordForStt(false)
        }
    }

    fun stopManualStt() {
        releaseRecognizerOnly()
        isSttListening = false
        sttPartialText = ""
        setWakePaused(false)
    }

    val systemVoiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isSttListening = false
        sttPartialText = ""
        setWakePaused(false)
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotBlank()) {
                input = ""
                onSendMessage(spoken)
            }
        }
    }

    fun launchSystemVoiceDialog() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bicara perintah atau pertanyaan untuk Syrion...")
        }
        setWakePaused(true)
        runCatching {
            systemVoiceLauncher.launch(intent)
        }.onFailure {
            isSttListening = false
            sttPartialText = ""
            setWakePaused(false)
            sttErrorText = "Layanan Speech-to-Text tidak ditemukan di perangkat ini"
        }
    }

    fun startManualStt() {
        releaseRecognizerOnly()
        sttErrorText = null
        setWakePaused(true)

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            launchSystemVoiceDialog()
            return
        }

        isSttListening = true
        sttPartialText = "Menyiapkan mikrofon..."
        val sessionId = sttSessionId

        sttStartJob = coroutineScope.launch {
            // Give wake-word engine enough time to settle AudioRecord / SpeechRecognizer teardown cleanly
            if (wakeWordEnabled) {
                delay(280L)
            }
            if (sessionId != sttSessionId) return@launch

            val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
            if (rec == null) {
                isSttListening = false
                sttPartialText = ""
                launchSystemVoiceDialog()
                return@launch
            }

            activeRecognizer = rec
            val startedAtMs = SystemClock.elapsedRealtime()
            var hasSpeechStarted = false

            rec.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (sessionId != sttSessionId) return
                    sttPartialText = "Mendengarkan..."
                }

                override fun onBeginningOfSpeech() {
                    if (sessionId != sttSessionId) return
                    hasSpeechStarted = true
                }

                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    if (sessionId != sttSessionId) return
                    val elapsedMs = SystemClock.elapsedRealtime() - startedAtMs
                    if (activeRecognizer === rec) {
                        activeRecognizer = null
                    }
                    mainHandler.post { runCatching { rec.destroy() } }
                    isSttListening = false
                    sttPartialText = ""

                    val isEarlyStartupFailure = !hasSpeechStarted && elapsedMs < 1400L && (
                        error == SpeechRecognizer.ERROR_CLIENT ||
                            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                            error == SpeechRecognizer.ERROR_AUDIO ||
                            error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == 12 || error == 13
                        )
                    if (isEarlyStartupFailure) {
                        launchSystemVoiceDialog()
                        return
                    }

                    setWakePaused(false)
                    sttErrorText = when (error) {
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Koneksi internet diperlukan untuk Speech-to-Text"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Izin mikrofon diperlukan untuk perintah suara"
                        SpeechRecognizer.ERROR_AUDIO -> "Mikrofon sedang digunakan aplikasi lain"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Layanan suara sedang sibuk, silakan coba lagi"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_NO_MATCH -> "Suara kurang jelas, silakan coba lagi"
                        else -> "Gagal mengenali suara (kode $error)"
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (sessionId != sttSessionId) return
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (activeRecognizer === rec) {
                        activeRecognizer = null
                    }
                    mainHandler.post { runCatching { rec.destroy() } }
                    isSttListening = false
                    sttPartialText = ""
                    setWakePaused(false)
                    if (spoken.isNotBlank()) {
                        input = ""
                        onSendMessage(spoken)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (sessionId != sttSessionId) return
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        hasSpeechStarted = true
                        sttPartialText = partial
                        input = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 5000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            }
            runCatching { rec.startListening(intent) }.onFailure {
                if (activeRecognizer === rec) {
                    activeRecognizer = null
                }
                mainHandler.post { runCatching { rec.destroy() } }
                isSttListening = false
                sttPartialText = ""
                launchSystemVoiceDialog()
            }
        }
    }

    var showAttachMenu by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onAttachPhoto(uri)
        }
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onAttachPdf(uri)
        }
    }

    val ggufPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportLocalGguf(uri)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startManualStt()
        } else {
            sttErrorText = "Izin mikrofon diperlukan untuk perintah suara"
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopManualStt()
        }
    }

    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length, messages.lastOrNull()?.recommendedTracks?.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    LaunchedEffect(isImeVisible) {
        if (isImeVisible && messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            )
            .windowInsetsPadding(
                WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)
            )
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("chat_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Kembali",
                        tint = BunnyWhite
                    )
                }
                val activeSpec = remember(activeModelId) { findAiModelSpec(activeModelId) }
                val modelStatusLabel = when (activeModelState?.status) {
                    OfflineModelStatus.READY -> "Offline ✓"
                    OfflineModelStatus.DOWNLOADING -> "${(activeModelState.progressFraction * 100f).toInt().coerceIn(0, 100)}%"
                    else -> "Belum diunduh"
                }
                Column {
                    Text(
                        text = "Chat AI",
                        style = MaterialTheme.typography.titleLarge,
                        color = BunnyWhite
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = onOpenModelPicker,
                            shape = RoundedCornerShape(10.dp),
                            color = BunnySurfaceElevated,
                            modifier = Modifier
                                .heightIn(min = 32.dp)
                                .testTag("chat_model_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = SyrionElectricBlue,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "${activeSpec.label} · $modelStatusLabel",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BunnyTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 210.dp)
                                )
                            }
                        }
                        if (libraryCount > 0) {
                            Text(
                                text = "· $libraryCount lagu",
                                style = MaterialTheme.typography.labelSmall,
                                color = BunnyTextSecondary
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onClearChat,
                modifier = Modifier.testTag("chat_clear_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteSweep,
                    contentDescription = "Bersihkan obrolan",
                    tint = BunnyTextSecondary
                )
            }
        }

        val activeSpec = remember(activeModelId) { findAiModelSpec(activeModelId) }
        val isModelReady = activeModelState?.status == OfflineModelStatus.READY
        if (!isModelReady) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("chat_offline_model_banner")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeModelState?.status == OfflineModelStatus.DOWNLOADING) {
                        val pct = (activeModelState.progressFraction * 100f).toInt().coerceIn(0, 100)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Mengunduh ${activeSpec.label} ($pct%)",
                                style = MaterialTheme.typography.labelLarge,
                                color = BunnyWhite
                            )
                            TextButton(onClick = onCancelModelDownload) {
                                Text("Batal", color = BunnyDanger)
                            }
                        }
                        LinearProgressIndicator(
                            progress = { activeModelState.progressFraction },
                            modifier = Modifier.fillMaxWidth(),
                            color = SyrionElectricBlue,
                            trackColor = BunnySurfaceElevated
                        )
                        Text(
                            text = "${OfflineModelManager.formatBytesHuman(activeModelState.downloadedBytes)} / ${OfflineModelManager.formatBytesHuman(activeModelState.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = BunnyTextSecondary
                        )
                    } else {
                        Text(
                            text = "${activeSpec.label} (Offline Tanpa API Key)",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyWhite
                        )
                        Text(
                            text = activeModelState?.errorMessage?.takeIf { activeModelState.status == OfflineModelStatus.ERROR }
                                ?: "Unduh sekali di perangkat untuk ngobrol & ringkas dokumen 100% offline. Perintah putar lagu & buka aplikasi tetap langsung aktif.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeSpec.modelId != CUSTOM_LOCAL_GGUF_MODEL_ID) {
                                Button(
                                    onClick = onDownloadActiveModel,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BunnyWhite,
                                        contentColor = BunnyBlack
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("chat_download_model_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Unduh (${OfflineModelManager.formatBytesHuman(activeSpec.sizeBytes)})")
                                }
                            }
                            OutlinedButton(
                                onClick = { ggufPickerLauncher.launch(arrayOf("*/*")) },
                                border = BorderStroke(1.dp, BunnyBorderBright),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = BunnyWhite),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FileOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Impor .gguf")
                            }
                        }
                    }
                }
            }
        }

        val bannerError = sttErrorText ?: errorMessage
        if (!bannerError.isNullOrBlank()) {
            Surface(
                color = BunnyDanger.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, BunnyDanger.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = bannerError,
                    style = MaterialTheme.typography.bodySmall,
                    color = BunnyWhite,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (msg.isUser && !msg.contextTitle.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = BunnySurfaceElevated,
                            border = BorderStroke(1.dp, BunnyBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Language,
                                    contentDescription = null,
                                    tint = SyrionElectricBlue,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = msg.contextTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BunnyTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 240.dp)
                                )
                            }
                        }
                    }

                    if (msg.isUser && msg.attachments.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.widthIn(max = 316.dp)
                        ) {
                            items(msg.attachments, key = { it.id }) { att ->
                                ChatSentAttachmentChip(attachment = att)
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(
                            topStart = 18.dp,
                            topEnd = 18.dp,
                            bottomStart = if (msg.isUser) 18.dp else 4.dp,
                            bottomEnd = if (msg.isUser) 4.dp else 18.dp
                        ),
                        color = if (msg.isUser) BunnyWhite else BunnySurface,
                        border = if (msg.isUser) null else BorderStroke(1.dp, BunnyBorder),
                        modifier = Modifier.widthIn(max = 316.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            if (msg.isStreaming && msg.text.isBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = BunnyWhite
                                    )
                                    Text(
                                        text = "Mikir...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BunnyTextSecondary
                                    )
                                }
                            } else {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (msg.isUser) BunnyBlack else BunnyTextPrimary
                                )
                            }
                        }
                    }

                    if (!msg.isUser && msg.recommendedTracks.isNotEmpty()) {
                        AiMusicRecommendationDeck(
                            recommendations = msg.recommendedTracks,
                            playback = playback,
                            onPlayTrack = { rec -> onPlayAiTrack(rec, msg.recommendedTracks) },
                            onPlayAll = { onPlayAllAiTracks(msg.recommendedTracks) },
                            onAddToLibrary = onAddAiTrackToLibrary
                        )
                    }
                }
            }
        }

        // Quick Prompts (visible when conversation is fresh or user wants instant music/library/app actions)
        val prompts = remember(libraryCount, playback.currentTrack) {
            buildList {
                add("Buka WhatsApp dan buka chat dari Ibu")
                add("Ketikkan Halo Bro, apa kabar?")
                add("Buka Instagram dan buka tab Reels")
                add("Scroll Reels")
                add("Tutup semua tab")
                add("Setelkan lagu In Another Life")
                add("Buka YouTube lalu search channel droomp")
                if (libraryCount > 0) {
                    add("Buat antrean dari Music Library saya")
                }
                if (playback.currentTrack != null) {
                    add("Pilihkan lagu mirip yang sedang diputar")
                }
            }
        }
        if (messages.size <= 2 && !isGenerating) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(prompts) { suggestion ->
                    Surface(
                        onClick = { onSendMessage(suggestion) },
                        shape = RoundedCornerShape(16.dp),
                        color = BunnySurface,
                        border = BorderStroke(1.dp, BunnyBorder)
                    ) {
                        Text(
                            text = suggestion,
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        if (playback.currentTrack != null) {
            MiniPlayerBar(
                playback = playback,
                onOpenNowPlaying = onOpenNowPlaying,
                onTogglePlayPause = onTogglePlayPause,
                onPrevious = onPreviousTrack,
                onNext = onNextTrack,
                onStop = onStopTrack
            )
        }

        if (activePageContext != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SyrionMidnightAccent.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .testTag("chat_attached_page_pill")
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Language,
                        contentDescription = null,
                        tint = SyrionElectricBlue,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Halaman terpasang",
                            style = MaterialTheme.typography.labelSmall,
                            color = SyrionElectricBlue
                        )
                        Text(
                            text = activePageContext.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onClearPageContext) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Lepas konteks halaman",
                            tint = BunnyTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = isSttListening) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SyrionMidnightAccent.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, SyrionElectricBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = null,
                        tint = SyrionBlueGlow,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = sttPartialText.ifBlank { "Mendengarkan suara..." },
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Unified Single-Container Input Composer (Attach + Chat Input + Mic + Send)
        val canSend = (input.isNotBlank() || pendingAttachments.isNotEmpty()) && !isGenerating
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = BunnySurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = when {
                        isSttListening -> SyrionElectricBlue
                        pendingAttachments.isNotEmpty() -> BunnyBorderBright
                        else -> BunnyBorder
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .testTag("chat_unified_composer")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (pendingAttachments.isNotEmpty()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(pendingAttachments, key = { it.id }) { att ->
                                PendingAttachmentChip(
                                    attachment = att,
                                    onRemove = { onRemoveAttachment(att.id) }
                                )
                            }
                        }
                        HorizontalDivider(color = BunnyBorder.copy(alpha = 0.65f))
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            IconButton(
                                onClick = { showAttachMenu = true },
                                modifier = Modifier.testTag("chat_attach_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AttachFile,
                                    contentDescription = "Lampirkan foto atau dokumen",
                                    tint = if (pendingAttachments.isNotEmpty()) SyrionElectricBlue else BunnyTextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showAttachMenu,
                                onDismissRequest = { showAttachMenu = false },
                                containerColor = BunnySurfaceElevated
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Pilih Foto", color = BunnyWhite) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Image, contentDescription = null, tint = SyrionElectricBlue)
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text("Pilih Dokumen", color = BunnyWhite)
                                            Text(
                                                "PDF, Word, PPTX, Excel, TXT",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BunnyTextSecondary
                                            )
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Description, contentDescription = null, tint = BunnyWhite)
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        pdfPickerLauncher.launch(SUPPORTED_CHAT_DOCUMENT_MIME_TYPES)
                                    }
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp, max = 104.dp)
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (input.isEmpty()) {
                                Text(
                                    text = if (activePageContext != null) {
                                        "Tanya halaman ini..."
                                    } else if (pendingAttachments.isNotEmpty()) {
                                        "Tanya soal lampiran ini..."
                                    } else {
                                        "Ketik atau bicara..."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BunnyTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = input,
                                onValueChange = { input = it },
                                maxLines = 4,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = BunnyWhite),
                                cursorBrush = SolidColor(BunnyWhite),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("chat_input_field")
                            )
                        }

                        IconButton(
                            onClick = {
                                if (isSttListening) {
                                    stopManualStt()
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        startManualStt()
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            modifier = Modifier.testTag("chat_mic_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(if (isSttListening) BunnyDanger else BunnySurfaceElevated),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isSttListening) Icons.Filled.Stop else Icons.Outlined.Mic,
                                    contentDescription = if (isSttListening) "Hentikan suara" else "Bicara ke Chat AI",
                                    tint = BunnyWhite,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (isGenerating) {
                            IconButton(
                                onClick = onCancelGeneration,
                                modifier = Modifier.testTag("chat_stop_button")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(BunnyDanger),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Stop,
                                        contentDescription = "Hentikan jawaban AI",
                                        tint = BunnyWhite,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    if (canSend) {
                                        onSendMessage(input)
                                        input = ""
                                    }
                                },
                                enabled = canSend,
                                modifier = Modifier.testTag("chat_send_button")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(if (canSend) BunnyWhite else BunnySurfaceElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Send,
                                        contentDescription = "Kirim",
                                        tint = if (canSend) BunnyBlack else BunnyTextSecondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingAttachmentChip(
    attachment: ChatAttachment,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = BunnySurfaceElevated,
        border = BorderStroke(1.dp, BunnyBorderBright)
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (attachment.type == ChatAttachmentType.IMAGE) {
                AsyncImage(
                    model = File(attachment.localPath),
                    contentDescription = attachment.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else {
                Icon(
                    imageVector = if (attachment.type == ChatAttachmentType.PDF) {
                        Icons.Outlined.PictureAsPdf
                    } else {
                        Icons.Outlined.Description
                    },
                    contentDescription = null,
                    tint = SyrionElectricBlue,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = attachment.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = BunnyWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp)
            )
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Hapus lampiran ${attachment.displayName}",
                    tint = BunnyTextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun ChatSentAttachmentChip(attachment: ChatAttachment) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = BunnySurfaceElevated,
        border = BorderStroke(1.dp, BunnyBorderBright)
    ) {
        if (attachment.type == ChatAttachmentType.IMAGE) {
            Row(
                modifier = Modifier.padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AsyncImage(
                    model = File(attachment.localPath),
                    contentDescription = attachment.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Text(
                    text = attachment.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = BunnyTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 120.dp)
                )
            }
        } else {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (attachment.type == ChatAttachmentType.PDF) {
                        Icons.Outlined.PictureAsPdf
                    } else {
                        Icons.Outlined.Description
                    },
                    contentDescription = null,
                    tint = SyrionElectricBlue,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = attachment.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = BunnyWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 150.dp)
                )
            }
        }
    }
}

@Composable
private fun AiMusicRecommendationDeck(
    recommendations: List<AiRecommendedTrack>,
    playback: AudioPlaybackState,
    onPlayTrack: (AiRecommendedTrack) -> Unit,
    onPlayAll: () -> Unit,
    onAddToLibrary: (AiRecommendedTrack) -> Unit
) {
    val resolvedCount = recommendations.count { it.resolvedTrack != null }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorderBright),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 328.dp)
            .testTag("ai_music_deck")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                        contentDescription = null,
                        tint = SyrionElectricBlue,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Pilihan Lagu AI (${recommendations.size})",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = BunnyWhite
                    )
                }

                if (recommendations.size >= 2 && resolvedCount > 0) {
                    Surface(
                        onClick = onPlayAll,
                        shape = RoundedCornerShape(12.dp),
                        color = SyrionMidnightAccent,
                        border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.5f)),
                        modifier = Modifier.testTag("ai_play_all_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PlayArrow,
                                contentDescription = null,
                                tint = BunnyWhite,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Putar Semua",
                                style = MaterialTheme.typography.labelSmall,
                                color = BunnyWhite
                            )
                        }
                    }
                }
            }

            recommendations.forEach { rec ->
                val isPlayingThis = playback.currentTrack != null && (
                    (rec.resolvedTrack != null && playback.currentTrack.id == rec.resolvedTrack.id) ||
                        playback.currentTrack.title.equals(rec.title, ignoreCase = true)
                    )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = BunnySurfaceElevated,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isPlayingThis) SyrionElectricBlue else BunnyBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTrack(rec) }
                        .testTag("ai_song_card_${rec.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(BunnyBlack),
                            contentAlignment = Alignment.Center
                        ) {
                            if (rec.artworkUrl.isNotBlank()) {
                                AsyncImage(
                                    model = rec.artworkUrl,
                                    contentDescription = rec.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.MusicNote,
                                    contentDescription = null,
                                    tint = BunnyTextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rec.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = BunnyWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = rec.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (rec.isResolving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(10.dp),
                                        strokeWidth = 1.5.dp,
                                        color = BunnyTextSecondary
                                    )
                                    Text(
                                        text = "Mencari lagu...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BunnyTextSecondary
                                    )
                                } else {
                                    Text(
                                        text = if (rec.isInLibrary) "Di Library" else if (rec.resolvedTrack != null) "Siap diputar" else "Cari saat putar",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (rec.isInLibrary) SyrionBlueGlow else SyrionElectricBlue
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { onPlayTrack(rec) },
                            modifier = Modifier.testTag("ai_song_play_${rec.id}")
                        ) {
                            Icon(
                                imageVector = if (isPlayingThis && playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "Putar ${rec.title}",
                                tint = BunnyWhite
                            )
                        }

                        IconButton(
                            onClick = { if (!rec.isInLibrary) onAddToLibrary(rec) },
                            modifier = Modifier.testTag("ai_song_add_${rec.id}")
                        ) {
                            Icon(
                                imageVector = if (rec.isInLibrary) Icons.Outlined.Check else Icons.Outlined.Add,
                                contentDescription = if (rec.isInLibrary) "Sudah di Library" else "Tambah ${rec.title} ke Library",
                                tint = if (rec.isInLibrary) SyrionBlueGlow else BunnyWhite
                            )
                        }
                    }
                }
            }
        }
    }
}

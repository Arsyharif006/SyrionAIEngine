package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.ai.OfflineModelManager
import com.example.assistant.OwnerVoiceProfile
import com.example.assistant.SpeakerModelState
import com.example.assistant.SpeakerModelStatus
import com.example.assistant.SpeakerVerificationEngine
import com.example.assistant.SpeakerVerificationResult
import com.example.assistant.VoiceLockStrictness
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyDanger
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionBlueGlow
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ENROLLMENT_PROMPTS = listOf(
    "\"Hello Syrion\"",
    "\"Hello Syrion, buka YouTube\"",
    "\"Hello Syrion, putar musik\"",
    "\"Syrion, cek jadwal dan alarm saya\""
)

@Composable
fun VoiceLockEnrollmentDialog(
    speakerVerifier: SpeakerVerificationEngine,
    modelState: SpeakerModelState,
    ownerProfile: OwnerVoiceProfile?,
    strictness: VoiceLockStrictness,
    voiceLockEnabled: Boolean,
    onDismiss: () -> Unit,
    onDownloadModel: () -> Unit,
    onCancelDownload: () -> Unit,
    onEnableVoiceLock: (Boolean) -> Unit,
    onDeleteProfile: () -> Unit,
    onPauseWakeWord: (Boolean) -> Unit,
    onShowToast: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var isRecording by remember { mutableStateOf(false) }
    var isProcessingSample by remember { mutableStateOf(false) }
    var micLevel by remember { mutableFloatStateOf(0f) }
    var enrollError by remember { mutableStateOf<String?>(null) }
    var forceReenroll by remember(ownerProfile?.enrolledAtMs) { mutableStateOf(false) }
    val enrolledSamples = remember { mutableStateListOf<FloatArray>() }
    var enrollStep by remember { mutableIntStateOf(0) }

    var isTestingVoice by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<SpeakerVerificationResult?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onPauseWakeWord(true)
        onDispose {
            activeJob?.cancel()
            onPauseWakeWord(false)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (!granted) {
            enrollError = "Izin mikrofon wajib diberikan untuk merekam profil suara."
        }
    }

    fun startEnrollRecording() {
        if (!hasMicPermission) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (isRecording || isProcessingSample) return
        enrollError = null
        isRecording = true
        micLevel = 0f

        activeJob?.cancel()
        activeJob = scope.launch {
            val clipRes = speakerVerifier.recordVoiceClip(
                maxDurationMs = 3_400L,
                minSpeechBeforeEndpointMs = 900L,
                trailingSilenceMs = 520L,
                onLevel = { lvl -> micLevel = lvl }
            )
            isRecording = false
            micLevel = 0f

            val pcm = clipRes.getOrElse { err ->
                enrollError = err.localizedMessage ?: "Gagal merekam suara"
                return@launch
            }
            isProcessingSample = true
            val valRes = speakerVerifier.validateEnrollmentSample(pcm, enrolledSamples.toList())
            isProcessingSample = false

            valRes.onSuccess { emb ->
                enrolledSamples.add(emb)
                if (enrolledSamples.size >= SpeakerVerificationEngine.REQUIRED_ENROLL_SAMPLES) {
                    val savedRes = speakerVerifier.saveEnrolledProfile(enrolledSamples.toList())
                    savedRes.onSuccess {
                        forceReenroll = false
                        enrolledSamples.clear()
                        enrollStep = 0
                        if (!voiceLockEnabled) {
                            onEnableVoiceLock(true)
                        }
                        onShowToast("Suara pemilik berhasil didaftarkan!")
                    }.onFailure { err ->
                        enrollError = err.localizedMessage ?: "Gagal menyimpan profil suara"
                    }
                } else {
                    enrollStep = enrolledSamples.size
                }
            }.onFailure { err ->
                enrollError = err.localizedMessage ?: "Sampel suara tidak valid, silakan ulangi"
            }
        }
    }

    fun startLiveVoiceTest() {
        if (!hasMicPermission) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (isTestingVoice) return
        enrollError = null
        testResult = null
        isTestingVoice = true
        micLevel = 0f

        activeJob?.cancel()
        activeJob = scope.launch {
            val clipRes = speakerVerifier.recordVoiceClip(
                maxDurationMs = 2_800L,
                minSpeechBeforeEndpointMs = 750L,
                trailingSilenceMs = 480L,
                onLevel = { lvl -> micLevel = lvl }
            )
            micLevel = 0f
            val pcm = clipRes.getOrElse { err ->
                isTestingVoice = false
                enrollError = err.localizedMessage ?: "Gagal merekam audio uji"
                return@launch
            }
            val result = speakerVerifier.verifySpeaker(pcm, strictness)
            isTestingVoice = false
            testResult = result
        }
    }

    val animatedLevel by animateFloatAsState(
        targetValue = micLevel,
        animationSpec = tween(90),
        label = "voice_lock_mic_level"
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = BunnySurface,
            border = BorderStroke(1.dp, BunnyBorderBright),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_lock_dialog")
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(SyrionMidnightAccent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = null,
                                tint = SyrionBlueGlow,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Kunci Suara Pemilik",
                                style = MaterialTheme.typography.titleMedium,
                                color = BunnyWhite
                            )
                            Text(
                                text = "Neural Speaker ID (3D-Speaker CAM++)",
                                style = MaterialTheme.typography.labelSmall,
                                color = BunnyTextSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("voice_lock_dialog_close")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Tutup dialog Kunci Suara",
                            tint = BunnyTextSecondary
                        )
                    }
                }

                // Step 1: Model readiness check (~28.2 MB CAM++ ONNX)
                if (modelState.status != SpeakerModelStatus.READY) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = BunnySurfaceElevated,
                        border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Unduh Mesin Pengenal Suara Offline",
                                style = MaterialTheme.typography.titleSmall,
                                color = BunnyWhite
                            )
                            Text(
                                text = "Model biometrik suara CAM++ (${OfflineModelManager.formatBytesHuman(SpeakerVerificationEngine.EXPECTED_MODEL_BYTES)}) bekerja 100% di perangkat sebelum Speech-to-Text dibuka agar tidak ada celah bagi suara orang lain.",
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary
                            )
                            when (modelState.status) {
                                SpeakerModelStatus.DOWNLOADING -> {
                                    val pct = (modelState.progressFraction * 100f).toInt().coerceIn(0, 100)
                                    LinearProgressIndicator(
                                        progress = { modelState.progressFraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp),
                                        color = SyrionElectricBlue,
                                        trackColor = BunnySurface
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "$pct% · ${OfflineModelManager.formatBytesHuman(modelState.downloadedBytes)} / ${OfflineModelManager.formatBytesHuman(modelState.totalBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BunnyTextSecondary
                                        )
                                        TextButton(
                                            onClick = onCancelDownload,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text("Batal", color = BunnyDanger)
                                        }
                                    }
                                }
                                SpeakerModelStatus.ERROR -> {
                                    Text(
                                        text = modelState.errorMessage ?: "Gagal mengunduh model",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BunnyDanger
                                    )
                                    Button(
                                        onClick = onDownloadModel,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BunnyWhite,
                                            contentColor = BunnyBlack
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("voice_lock_retry_download_button")
                                    ) {
                                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Coba Unduh Lagi")
                                    }
                                }
                                else -> {
                                    Button(
                                        onClick = onDownloadModel,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BunnyWhite,
                                            contentColor = BunnyBlack
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("voice_lock_download_model_button")
                                    ) {
                                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Unduh Model (${OfflineModelManager.formatBytesHuman(SpeakerVerificationEngine.EXPECTED_MODEL_BYTES)})")
                                    }
                                }
                            }
                        }
                    }
                } else if (ownerProfile == null || !ownerProfile.isValid || forceReenroll) {
                    // Step 2: 4-Sample Guided Enrollment
                    val stepIndex = enrollStep.coerceIn(0, SpeakerVerificationEngine.REQUIRED_ENROLL_SAMPLES - 1)
                    val promptText = ENROLLMENT_PROMPTS[stepIndex]

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = BunnySurfaceElevated,
                        border = BorderStroke(1.dp, BunnyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Sampel ${stepIndex + 1} dari ${SpeakerVerificationEngine.REQUIRED_ENROLL_SAMPLES}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SyrionElectricBlue
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    repeat(SpeakerVerificationEngine.REQUIRED_ENROLL_SAMPLES) { idx ->
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        idx < enrolledSamples.size -> SyrionElectricBlue
                                                        idx == stepIndex -> SyrionBlueGlow
                                                        else -> BunnyBorder
                                                    }
                                                )
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "Ucapkan kalimat ini dengan suara naturalmu:",
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = BunnyBlack,
                                border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = promptText,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = BunnyWhite,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)
                                )
                            }

                            if (isRecording) {
                                LinearProgressIndicator(
                                    progress = { (0.12f + animatedLevel * 0.88f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp),
                                    color = SyrionBlueGlow,
                                    trackColor = BunnySurface
                                )
                                Text(
                                    text = "Mendengarkan suaramu...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SyrionElectricBlue
                                )
                            } else if (isProcessingSample) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = SyrionElectricBlue
                                    )
                                    Text(
                                        text = "Mengekstrak sidik suara CAM++...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BunnyTextSecondary
                                    )
                                }
                            }

                            if (!enrollError.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = BunnyDanger.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, BunnyDanger.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = enrollError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BunnyWhite,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            Button(
                                onClick = { startEnrollRecording() },
                                enabled = !isRecording && !isProcessingSample,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isRecording) SyrionElectricBlue else BunnyWhite,
                                    contentColor = BunnyBlack
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("voice_lock_record_sample_button")
                            ) {
                                Icon(
                                    imageVector = if (isRecording) Icons.Filled.GraphicEq else Icons.Filled.Mic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    when {
                                        isRecording -> "Sedang Merekam..."
                                        isProcessingSample -> "Memproses..."
                                        else -> "Rekam Sampel ${stepIndex + 1}"
                                    }
                                )
                            }

                            if (forceReenroll) {
                                TextButton(
                                    onClick = {
                                        forceReenroll = false
                                        enrolledSamples.clear()
                                        enrollStep = 0
                                        enrollError = null
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Batal Rekam Ulang", color = BunnyTextSecondary)
                                }
                            }
                        }
                    }
                } else {
                    // Step 3: Enrolled Profile Summary + Live Speaker Test
                    val dateStr = remember(ownerProfile.enrolledAtMs) {
                        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
                            .format(Date(ownerProfile.enrolledAtMs))
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = SyrionMidnightAccent.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = "Profil suara pemilik aktif",
                                tint = SyrionElectricBlue,
                                modifier = Modifier.size(26.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${ownerProfile.profileName} Terdaftar",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = BunnyWhite
                                )
                                Text(
                                    text = "${ownerProfile.sampleCount} sampel suara · $dateStr",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BunnyTextSecondary
                                )
                            }
                        }
                    }

                    // Live Verification Tester
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = BunnySurfaceElevated,
                        border = BorderStroke(1.dp, BunnyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Uji Akurasi Kunci Suara",
                                style = MaterialTheme.typography.titleSmall,
                                color = BunnyWhite
                            )
                            Text(
                                text = "Coba ucapkan \"Hello Syrion\" dengan suaramu atau suara orang lain untuk melihat skor kecocokan terhadap ambang ${strictness.title}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary
                            )

                            if (isTestingVoice) {
                                LinearProgressIndicator(
                                    progress = { (0.12f + animatedLevel * 0.88f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp),
                                    color = SyrionBlueGlow,
                                    trackColor = BunnySurface
                                )
                            }

                            testResult?.let { res ->
                                val pct = (res.score * 100f).toInt().coerceIn(0, 100)
                                val borderColor = if (res.verified) SyrionElectricBlue else BunnyDanger
                                val bgColor = if (res.verified) {
                                    SyrionMidnightAccent.copy(alpha = 0.65f)
                                } else {
                                    BunnyDanger.copy(alpha = 0.16f)
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = bgColor,
                                    border = BorderStroke(1.dp, borderColor),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("voice_lock_test_result")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (res.verified) Icons.Outlined.CheckCircle else Icons.Outlined.Close,
                                            contentDescription = null,
                                            tint = if (res.verified) SyrionElectricBlue else BunnyDanger,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (res.verified) "Cocok $pct% · Diizinkan" else "Ditolak $pct% · Bukan Pemilik",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = BunnyWhite
                                            )
                                            Text(
                                                text = res.reason,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = BunnyTextSecondary
                                            )
                                        }
                                    }
                                }
                            }

                            if (!enrollError.isNullOrBlank()) {
                                Text(
                                    text = enrollError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BunnyDanger
                                )
                            }

                            Button(
                                onClick = { startLiveVoiceTest() },
                                enabled = !isTestingVoice,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BunnyWhite,
                                    contentColor = BunnyBlack
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("voice_lock_live_test_button")
                            ) {
                                Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (isTestingVoice) "Mengukur Suara..." else "Uji Suara Sekarang")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                enrolledSamples.clear()
                                enrollStep = 0
                                enrollError = null
                                testResult = null
                                forceReenroll = true
                            },
                            border = BorderStroke(1.dp, BunnyBorderBright),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("voice_lock_reenroll_button")
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Rekam Ulang", color = BunnyWhite)
                        }
                        OutlinedButton(
                            onClick = {
                                onDeleteProfile()
                                enrolledSamples.clear()
                                enrollStep = 0
                                testResult = null
                            },
                            border = BorderStroke(1.dp, BunnyDanger.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("voice_lock_delete_profile_button")
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = BunnyDanger, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Hapus Profil", color = BunnyDanger)
                        }
                    }
                }
            }
        }
    }
}

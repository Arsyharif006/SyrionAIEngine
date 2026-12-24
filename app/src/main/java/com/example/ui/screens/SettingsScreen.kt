package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.assistant.OwnerVoiceProfile
import com.example.assistant.SpeakerModelState
import com.example.assistant.SpeakerModelStatus
import com.example.assistant.VoiceLockStrictness
import com.example.audio.AudioPlaybackState
import com.example.data.BunnyPreferences
import com.example.data.VoiceWakeMode
import com.example.model.MusicTrack
import com.example.ui.components.LyricPillBox
import com.example.ui.components.VinylDiscBubble
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionBlueGlow
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    prefs: BunnyPreferences,
    isAccessibilityEnabled: Boolean,
    speakerModelState: SpeakerModelState = SpeakerModelState(),
    ownerVoiceProfile: OwnerVoiceProfile? = null,
    onBack: () -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onToggleSystemOverlay: (Boolean) -> Unit,
    onToggleLyricBubble: (Boolean) -> Unit,
    onChangeLyricScale: (Float) -> Unit,
    onChangeBubbleScale: (Float) -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onSelectVoiceWakeMode: (VoiceWakeMode) -> Unit = {},
    onToggleVoiceLock: (Boolean) -> Unit = {},
    onSelectVoiceLockStrictness: (VoiceLockStrictness) -> Unit = {},
    onToggleVoiceLockChatMic: (Boolean) -> Unit = {},
    onOpenVoiceEnrollment: () -> Unit = {},
    onOpenAccessibilitySettings: () -> Unit,
    onToggleAiEngine: (Boolean) -> Unit,
    onToggleDesktopUa: () -> Unit,
    onToggleAdBlock: () -> Unit,
    onOpenAiPicker: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var canDrawOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasRecordAudio by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { }
    )
    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasRecordAudio = granted
        if (granted) {
            onToggleWakeWord(true)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlay = Settings.canDrawOverlays(context)
                hasRecordAudio = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val handleWakeWordToggle: (Boolean) -> Unit = { enable ->
        if (enable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val notifGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!notifGranted) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                onToggleWakeWord(true)
            } else {
                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        } else {
            onToggleWakeWord(false)
        }
    }

    val handleSystemOverlayToggle: (Boolean) -> Unit = { enable ->
        if (enable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (!Settings.canDrawOverlays(context)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                context.startActivity(intent)
            }
            onToggleSystemOverlay(true)
        } else {
            onToggleSystemOverlay(false)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 84.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali", tint = BunnyWhite)
            }
            Text("Opsi", style = MaterialTheme.typography.headlineMedium, color = BunnyWhite)
        }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SettingsToggleCard(
                title = "Suara \"Hello Syrion\"",
                subtitle = if (hasRecordAudio && prefs.wakeWordEnabled) {
                    "Aktif (${prefs.voiceWakeMode.title})"
                } else {
                    "Panggil asisten Syrion lewat suara"
                },
                checked = prefs.wakeWordEnabled && hasRecordAudio,
                onCheckedChange = handleWakeWordToggle
            )
            VoiceWakeModeSelectorCard(
                selectedMode = prefs.voiceWakeMode,
                onSelectMode = onSelectVoiceWakeMode
            )
            VoiceLockSettingsCard(
                prefs = prefs,
                speakerModelState = speakerModelState,
                ownerVoiceProfile = ownerVoiceProfile,
                onToggleVoiceLock = onToggleVoiceLock,
                onSelectStrictness = onSelectVoiceLockStrictness,
                onToggleChatMicLock = onToggleVoiceLockChatMic,
                onOpenVoiceEnrollment = onOpenVoiceEnrollment
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, if (isAccessibilityEnabled) SyrionElectricBlue else BunnyBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenAccessibilitySettings() }
                    .testTag("settings_accessibility_card")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = if (isAccessibilityEnabled) {
                            "Kontrol Layar: Aktif"
                        } else {
                            "Kontrol Layar (Aksesibilitas)"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isAccessibilityEnabled) {
                            "AI bisa buka Reels, YouTube, dan chat WhatsApp."
                        } else {
                            "Ketuk untuk izinkan kontrol otomatis antar aplikasi."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isAccessibilityEnabled) SyrionElectricBlue else BunnyTextSecondary
                    )
                }
            }
            SettingsToggleCard(
                title = "Overlay Bubble",
                subtitle = "Tombol mengambang untuk menu, musik, & suara",
                checked = prefs.overlayEnabled,
                onCheckedChange = onToggleOverlay
            )
            SettingsToggleCard(
                title = "Overlay di Semua App",
                subtitle = if (canDrawOverlay) {
                    "Tampil di atas YouTube, Chrome, dan app lain"
                } else {
                    "Ketuk untuk beri izin tampil di atas app lain"
                },
                checked = prefs.systemOverlayEnabled && canDrawOverlay,
                onCheckedChange = handleSystemOverlayToggle
            )
            BubbleSizeSettingCard(
                bubbleScale = prefs.bubbleScale,
                onChangeScale = onChangeBubbleScale
            )
            SettingsToggleCard(
                title = "Bubble Lirik",
                subtitle = "Tampilkan lirik sinkron di sebelah disc musik",
                checked = prefs.lyricBubbleEnabled,
                onCheckedChange = onToggleLyricBubble
            )
            LyricSizeSettingCard(
                lyricScale = prefs.lyricScale,
                onChangeScale = onChangeLyricScale
            )
            SettingsToggleCard(
                title = "Mode Desktop Browser",
                subtitle = "Buka situs dengan tampilan desktop",
                checked = prefs.desktopUserAgent,
                onCheckedChange = { onToggleDesktopUa() }
            )
            SettingsToggleCard(
                title = "Blokir Iklan",
                subtitle = "Saring domain iklan saat browsing",
                checked = prefs.adBlockEnabled,
                onCheckedChange = { onToggleAdBlock() }
            )
            SettingsToggleCard(
                title = "Mesin AI Offline",
                subtitle = "Aktifkan atau matikan mesin AI offline Syrion",
                checked = prefs.aiEngineEnabled,
                onCheckedChange = onToggleAiEngine
            )

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenAiPicker() }
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Model AI Offline", style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = com.example.ai.findAiModelSpec(prefs.selectedAiModelId).label,
                        style = MaterialTheme.typography.labelMedium,
                        color = BunnyTextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceWakeModeSelectorCard(
    selectedMode: VoiceWakeMode,
    onSelectMode: (VoiceWakeMode) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_voice_mode_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Mode Panggil Suara",
                style = MaterialTheme.typography.titleSmall,
                color = BunnyWhite
            )
            Text(
                text = "Atur sensitivitas mic saat video atau musik main.",
                style = MaterialTheme.typography.bodySmall,
                color = BunnyTextSecondary
            )
            Spacer(modifier = Modifier.height(2.dp))
            VoiceWakeMode.entries.forEach { mode ->
                val isSelected = mode == selectedMode
                Surface(
                    onClick = { onSelectMode(mode) },
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) SyrionMidnightAccent else BunnySurfaceElevated,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) SyrionElectricBlue else BunnyBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("voice_mode_${mode.storageKey}")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = mode.title,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = BunnyWhite
                        )
                        Text(
                            text = mode.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSelected) BunnyWhite.copy(alpha = 0.85f) else BunnyTextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceLockSettingsCard(
    prefs: BunnyPreferences,
    speakerModelState: SpeakerModelState,
    ownerVoiceProfile: OwnerVoiceProfile?,
    onToggleVoiceLock: (Boolean) -> Unit,
    onSelectStrictness: (VoiceLockStrictness) -> Unit,
    onToggleChatMicLock: (Boolean) -> Unit,
    onOpenVoiceEnrollment: () -> Unit
) {
    val hasProfile = ownerVoiceProfile?.isValid == true
    val modelReady = speakerModelState.status == SpeakerModelStatus.READY
    val isOperational = hasProfile && modelReady
    val activeLocked = prefs.voiceLockEnabled && isOperational

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(
            1.dp,
            if (activeLocked) SyrionElectricBlue else BunnyBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_voice_lock_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (activeLocked) Icons.Outlined.VerifiedUser else Icons.Filled.Shield,
                        contentDescription = null,
                        tint = if (activeLocked) SyrionBlueGlow else BunnyTextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Kunci Suara Pemilik",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyWhite
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = when {
                                activeLocked -> "Aktif · Hanya suaramu yang bisa memanggil & memberi perintah Syrion"
                                isOperational -> "Profil pemilik siap (${ownerVoiceProfile?.sampleCount ?: 0} sampel) · Ketuk sakelar untuk mengunci"
                                modelReady -> "Model CAM++ siap · Daftarkan 4 sampel suaramu terlebih dahulu"
                                speakerModelState.status == SpeakerModelStatus.DOWNLOADING ->
                                    "Mengunduh model ${(speakerModelState.progressFraction * 100f).toInt().coerceIn(0, 100)}%..."
                                else -> "Verifikasi neural 3D-Speaker CAM++ agar suara orang lain ditolak"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (activeLocked) SyrionElectricBlue else BunnyTextSecondary
                        )
                    }
                }
                Switch(
                    checked = activeLocked,
                    onCheckedChange = { onToggleVoiceLock(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = BunnyWhite,
                        checkedTrackColor = SyrionMidnightAccent,
                        uncheckedThumbColor = BunnyTextSecondary,
                        uncheckedTrackColor = BunnySurfaceElevated
                    ),
                    modifier = Modifier.testTag("voice_lock_master_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isOperational) {
                    OutlinedButton(
                        onClick = onOpenVoiceEnrollment,
                        border = BorderStroke(1.dp, SyrionElectricBlue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voice_lock_manage_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Mic,
                            contentDescription = null,
                            tint = SyrionElectricBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Uji Suara & Kelola Profil", color = BunnyWhite)
                    }
                } else {
                    Button(
                        onClick = onOpenVoiceEnrollment,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BunnyWhite,
                            contentColor = BunnyBlack
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voice_lock_setup_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Daftarkan Suara Pemilik")
                    }
                }
            }

            if (isOperational) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Tingkat Akurasi Verifikasi",
                    style = MaterialTheme.typography.labelLarge,
                    color = BunnyWhite
                )
                VoiceLockStrictness.entries.forEach { level ->
                    val selected = level == prefs.voiceLockStrictness
                    Surface(
                        onClick = { onSelectStrictness(level) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) SyrionMidnightAccent else BunnySurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (selected) SyrionElectricBlue else BunnyBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voice_lock_strictness_${level.storageKey}")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = level.title,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = BunnyWhite
                            )
                            Text(
                                text = level.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) BunnyWhite.copy(alpha = 0.85f) else BunnyTextSecondary
                            )
                        }
                    }
                }

                Surface(
                    onClick = { onToggleChatMicLock(!prefs.voiceLockApplyToChatMic) },
                    shape = RoundedCornerShape(14.dp),
                    color = BunnySurfaceElevated,
                    border = BorderStroke(1.dp, BunnyBorderBright.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("voice_lock_chat_mic_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "Kunci Tombol Mic di Chat AI",
                                style = MaterialTheme.typography.labelLarge,
                                color = BunnyWhite
                            )
                            Text(
                                text = "Verifikasi suara pemilik sebelum input suara Chat AI diproses",
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary
                            )
                        }
                        Switch(
                            checked = prefs.voiceLockApplyToChatMic,
                            onCheckedChange = onToggleChatMicLock,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BunnyWhite,
                                checkedTrackColor = SyrionMidnightAccent,
                                uncheckedThumbColor = BunnyTextSecondary,
                                uncheckedTrackColor = BunnySurface
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorder),
        modifier = Modifier
            .fillMaxWidth()
            .let { mod -> if (testTag != null) mod.testTag(testTag) else mod }
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                Spacer(modifier = Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = BunnyTextSecondary)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = BunnyWhite,
                    checkedTrackColor = SyrionMidnightAccent,
                    uncheckedThumbColor = BunnyTextSecondary,
                    uncheckedTrackColor = BunnySurfaceElevated
                )
            )
        }
    }
}

@Composable
private fun LyricSizeSettingCard(
    lyricScale: Float,
    onChangeScale: (Float) -> Unit
) {
    val pct = (lyricScale * 100f).roundToInt()
    val presets = listOf(
        "Kecil" to 0.72f,
        "Ringkas" to 0.85f,
        "Sedang" to 1.00f,
        "Besar" to 1.25f
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lyric_size_setting_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ukuran Lirik Bubble", style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Atur ukuran kotak & teks lirik",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = BunnySurfaceElevated,
                    border = BorderStroke(1.dp, BunnyBorder)
                ) {
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = BunnyWhite,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Live preview of the lyric bubble
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BunnyBlack, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                LyricPillBox(
                    currentLine = "And I'll see you again",
                    lyricProgress = 0.55f,
                    nextLine = "Motionless In White",
                    isBubbleOnLeft = false,
                    lyricScale = lyricScale
                )
            }

            Slider(
                value = lyricScale.coerceIn(
                    BunnyPreferences.MIN_LYRIC_SCALE,
                    BunnyPreferences.MAX_LYRIC_SCALE
                ),
                onValueChange = onChangeScale,
                valueRange = BunnyPreferences.MIN_LYRIC_SCALE..BunnyPreferences.MAX_LYRIC_SCALE,
                colors = SliderDefaults.colors(
                    thumbColor = BunnyWhite,
                    activeTrackColor = SyrionElectricBlue,
                    inactiveTrackColor = BunnySurfaceElevated
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lyric_scale_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { (label, presetValue) ->
                    val selected = abs(lyricScale - presetValue) < 0.04f
                    Surface(
                        onClick = { onChangeScale(presetValue) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) SyrionMidnightAccent else BunnySurfaceElevated,
                        border = BorderStroke(1.dp, if (selected) SyrionElectricBlue else BunnyBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("lyric_preset_${label.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = BunnyWhite,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BubbleSizeSettingCard(
    bubbleScale: Float,
    onChangeScale: (Float) -> Unit
) {
    val pct = (bubbleScale * 100f).roundToInt()
    val presets = listOf(
        "Kecil" to 0.72f,
        "Ringkas" to 0.85f,
        "Normal" to 1.00f,
        "Besar" to 1.25f
    )
    val previewDiscSize = (50f * bubbleScale.coerceIn(
        BunnyPreferences.MIN_BUBBLE_SCALE,
        BunnyPreferences.MAX_BUBBLE_SCALE
    )).dp
    val previewLogoSize = (52f * bubbleScale.coerceIn(
        BunnyPreferences.MIN_BUBBLE_SCALE,
        BunnyPreferences.MAX_BUBBLE_SCALE
    )).dp
    val samplePlayback = remember {
        AudioPlaybackState(
            currentTrack = MusicTrack(
                id = "preview_disc",
                title = "Syrion",
                artist = "Now Playing",
                durationMs = 210_000L
            ),
            isPlaying = false
        )
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bubble_size_setting_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ukuran Bubble", style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Atur ukuran ikon Syrion & disc musik",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = BunnySurfaceElevated,
                    border = BorderStroke(1.dp, BunnyBorder)
                ) {
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = BunnyWhite,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BunnyBlack, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.syrion_logo),
                        contentDescription = "Preview bubble Syrion",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(previewLogoSize)
                    )
                    Text("Idle (Logo)", style = MaterialTheme.typography.labelSmall, color = BunnyTextSecondary)
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VinylDiscBubble(
                        playback = samplePlayback,
                        discSize = previewDiscSize,
                        showDottedHandle = false,
                        isBubbleOnLeft = false
                    )
                    Text("Musik (Disc)", style = MaterialTheme.typography.labelSmall, color = BunnyTextSecondary)
                }
            }

            Slider(
                value = bubbleScale.coerceIn(
                    BunnyPreferences.MIN_BUBBLE_SCALE,
                    BunnyPreferences.MAX_BUBBLE_SCALE
                ),
                onValueChange = onChangeScale,
                valueRange = BunnyPreferences.MIN_BUBBLE_SCALE..BunnyPreferences.MAX_BUBBLE_SCALE,
                colors = SliderDefaults.colors(
                    thumbColor = BunnyWhite,
                    activeTrackColor = SyrionElectricBlue,
                    inactiveTrackColor = BunnySurfaceElevated
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bubble_scale_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { (label, presetValue) ->
                    val selected = abs(bubbleScale - presetValue) < 0.04f
                    Surface(
                        onClick = { onChangeScale(presetValue) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) SyrionMidnightAccent else BunnySurfaceElevated,
                        border = BorderStroke(1.dp, if (selected) SyrionElectricBlue else BunnyBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("bubble_preset_${label.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = BunnyWhite,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

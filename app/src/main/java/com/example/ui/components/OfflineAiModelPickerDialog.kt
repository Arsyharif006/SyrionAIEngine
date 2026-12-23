package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.ai.CUSTOM_LOCAL_GGUF_MODEL_ID
import com.example.ai.OfflineModelManager
import com.example.ai.SUPPORTED_AI_MODELS
import com.example.model.OfflineModelState
import com.example.model.OfflineModelStatus
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyDanger
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent

@Composable
fun OfflineAiModelPickerDialog(
    selectedModelId: String,
    modelStates: Map<String, OfflineModelState>,
    onDismiss: () -> Unit,
    onSelectModel: (String) -> Unit,
    onDownloadModel: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onImportLocalGguf: (Uri) -> Unit
) {
    val ggufPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportLocalGguf(uri)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = BunnySurface,
            border = BorderStroke(1.dp, BunnyBorderBright),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("offline_ai_model_dialog")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Model AI Offline (Qwen)",
                            style = MaterialTheme.typography.titleLarge,
                            color = BunnyWhite
                        )
                        Text(
                            text = "Unduh sekali atau impor .gguf, lalu pakai tanpa internet & API key",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Tutup dialog model AI",
                            tint = BunnyTextSecondary
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(SUPPORTED_AI_MODELS, key = { it.modelId }) { spec ->
                        val selected = selectedModelId == spec.modelId
                        val state = modelStates[spec.modelId] ?: OfflineModelState(
                            modelId = spec.modelId,
                            totalBytes = spec.sizeBytes
                        )
                        val isCustom = spec.modelId == CUSTOM_LOCAL_GGUF_MODEL_ID

                        Surface(
                            onClick = { onSelectModel(spec.modelId) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) BunnySurfaceElevated else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                when {
                                    selected -> SyrionElectricBlue
                                    state.status == OfflineModelStatus.READY -> BunnyBorderBright
                                    else -> BunnyBorder
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("offline_model_card_${spec.modelId}")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { onSelectModel(spec.modelId) },
                                        colors = RadioButtonDefaults.colors(selectedColor = SyrionElectricBlue)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = spec.label,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = BunnyWhite,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (state.status == OfflineModelStatus.READY) {
                                                Icon(
                                                    imageVector = Icons.Outlined.CheckCircle,
                                                    contentDescription = "Siap offline",
                                                    tint = SyrionElectricBlue,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "${spec.subtitle} · ${spec.badge}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BunnyTextSecondary
                                        )
                                    }
                                }

                                if (state.status == OfflineModelStatus.DOWNLOADING) {
                                    val percent = (state.progressFraction * 100f).toInt().coerceIn(0, 100)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        LinearProgressIndicator(
                                            progress = { state.progressFraction },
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
                                                text = "Mengunduh $percent% (${OfflineModelManager.formatBytesHuman(state.downloadedBytes)} / ${OfflineModelManager.formatBytesHuman(state.totalBytes)})",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BunnyTextSecondary
                                            )
                                            TextButton(
                                                onClick = { onCancelDownload(spec.modelId) }
                                            ) {
                                                Text("Batal", color = BunnyDanger)
                                            }
                                        }
                                    }
                                } else {
                                    if (state.status == OfflineModelStatus.ERROR && !state.errorMessage.isNullOrBlank()) {
                                        Text(
                                            text = state.errorMessage,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BunnyDanger
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        when {
                                            state.status == OfflineModelStatus.READY -> {
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = SyrionMidnightAccent.copy(alpha = 0.7f)
                                                ) {
                                                    Text(
                                                        text = "Siap Offline (${OfflineModelManager.formatBytesHuman(state.downloadedBytes)})",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = BunnyWhite,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.weight(1f))
                                                IconButton(
                                                    onClick = { onDeleteModel(spec.modelId) },
                                                    modifier = Modifier.testTag("delete_model_${spec.modelId}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.DeleteOutline,
                                                        contentDescription = "Hapus file model ${spec.label}",
                                                        tint = BunnyDanger
                                                    )
                                                }
                                            }
                                            isCustom -> {
                                                OutlinedButton(
                                                    onClick = { ggufPickerLauncher.launch(arrayOf("*/*")) },
                                                    border = BorderStroke(1.dp, BunnyBorderBright),
                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = BunnyWhite),
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp)
                                                        .testTag("import_gguf_button")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.FileOpen,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.size(6.dp))
                                                    Text("Pilih File .gguf")
                                                }
                                            }
                                            else -> {
                                                Button(
                                                    onClick = { onDownloadModel(spec.modelId) },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = BunnyWhite,
                                                        contentColor = BunnyBlack
                                                    ),
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp)
                                                        .testTag("download_model_${spec.modelId}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Download,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.size(6.dp))
                                                    Text("Unduh (${OfflineModelManager.formatBytesHuman(spec.sizeBytes)})")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

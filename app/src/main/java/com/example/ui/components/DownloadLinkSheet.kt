package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.DownloadMediaType
import com.example.model.MediaLinkInfo
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadLinkSheet(
    isLoading: Boolean,
    info: MediaLinkInfo?,
    onDismiss: () -> Unit,
    onStartDownload: (
        info: MediaLinkInfo,
        mediaType: DownloadMediaType,
        formatLabel: String,
        streamUrl: String,
        sizeText: String,
        fetchLyrics: Boolean
    ) -> Unit
) {
    if (!isLoading && info == null) return

    if (isLoading) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorderBright),
                shadowElevation = 18.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("download_loading_card")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(color = BunnyWhite, modifier = Modifier.size(28.dp))
                    Text(
                        text = "Mengambil info link...",
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite
                    )
                }
            }
        }
        return
    }

    val media = info ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Video, 1 = Musik
    var containerFilter by remember { mutableStateOf("MKV") }
    val filteredVideoFormats = remember(media, containerFilter) {
        val exact = media.videoFormats.filter { it.container.equals(containerFilter, ignoreCase = true) }
        if (exact.isNotEmpty()) exact else media.videoFormats
    }
    var selectedVideoId by remember(media, containerFilter) {
        mutableStateOf(filteredVideoFormats.firstOrNull()?.id ?: "")
    }
    var selectedAudioId by remember(media) { mutableStateOf(media.audioFormats.firstOrNull()?.id ?: "") }
    var includeSubtitle by remember { mutableStateOf(media.hasIndonesianSubtitle) }
    var fetchLyrics by remember { mutableStateOf(true) }
    var squareCover by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BunnySurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp)
                .testTag("download_bottom_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header: Thumbnail + Title + Author/Duration
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AsyncImage(
                    model = media.thumbnailUrl,
                    contentDescription = media.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(96.dp)
                        .height(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(BunnySurfaceElevated)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = media.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = BunnyWhite,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "${media.author} · ${media.durationText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary,
                        maxLines = 1
                    )
                }
            }

            // Segmented Tabs: Video / Musik
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SegmentedPillButton(
                    label = "Video",
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    modifier = Modifier.weight(1f)
                )
                SegmentedPillButton(
                    label = "Musik",
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    modifier = Modifier.weight(1f)
                )
            }

            if (activeTab == 0) {
                // MP4 / MKV Selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SegmentedPillButton(
                        label = "MP4 · kompatibel",
                        selected = containerFilter == "MP4",
                        onClick = { containerFilter = "MP4" },
                        modifier = Modifier.weight(1f)
                    )
                    SegmentedPillButton(
                        label = "MKV · kualitas tinggi",
                        selected = containerFilter == "MKV",
                        onClick = { containerFilter = "MKV" },
                        modifier = Modifier.weight(1f)
                    )
                }

                LazyColumn(
                    modifier = Modifier.heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(filteredVideoFormats, key = { it.id }) { opt ->
                        val isSelected = selectedVideoId == opt.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedVideoId = opt.id }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedVideoId = opt.id },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = BunnyWhite,
                                    unselectedColor = BunnyTextSecondary
                                )
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = opt.resolutionLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = BunnyWhite
                                )
                                Text(
                                    text = "${opt.bitrateText} · ${opt.sizeText}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BunnyTextSecondary
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Sertakan subtitle (id)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BunnyWhite
                    )
                    Switch(
                        checked = includeSubtitle,
                        onCheckedChange = { includeSubtitle = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = BunnyWhite,
                            checkedTrackColor = SyrionMidnightAccent,
                            uncheckedThumbColor = BunnyTextSecondary,
                            uncheckedTrackColor = BunnySurfaceElevated
                        )
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 210.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(media.audioFormats, key = { it.id }) { opt ->
                        val isSelected = selectedAudioId == opt.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedAudioId = opt.id }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedAudioId = opt.id },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = BunnyWhite,
                                    unselectedColor = BunnyTextSecondary
                                )
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(opt.title, style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                                Text(opt.subtitle, style = MaterialTheme.typography.labelSmall, color = BunnyTextSecondary)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Ambil lirik otomatis (LRCLIB)", style = MaterialTheme.typography.bodyMedium, color = BunnyWhite)
                    Switch(
                        checked = fetchLyrics,
                        onCheckedChange = { fetchLyrics = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = BunnyWhite,
                            checkedTrackColor = SyrionMidnightAccent,
                            uncheckedThumbColor = BunnyTextSecondary,
                            uncheckedTrackColor = BunnySurfaceElevated
                        )
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Cover persegi", style = MaterialTheme.typography.bodyMedium, color = BunnyWhite)
                    Switch(
                        checked = squareCover,
                        onCheckedChange = { squareCover = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = BunnyWhite,
                            checkedTrackColor = SyrionMidnightAccent,
                            uncheckedThumbColor = BunnyTextSecondary,
                            uncheckedTrackColor = BunnySurfaceElevated
                        )
                    )
                }
            }

            Button(
                onClick = {
                    if (activeTab == 0) {
                        val chosen = media.videoFormats.find { it.id == selectedVideoId } ?: media.videoFormats.firstOrNull()
                        if (chosen != null) {
                            onStartDownload(
                                media,
                                DownloadMediaType.VIDEO,
                                "$containerFilter · ${chosen.resolutionLabel}",
                                chosen.streamUrl,
                                chosen.sizeText,
                                false
                            )
                        }
                    } else {
                        val chosen = media.audioFormats.find { it.id == selectedAudioId } ?: media.audioFormats.firstOrNull()
                        if (chosen != null) {
                            onStartDownload(
                                media,
                                DownloadMediaType.AUDIO,
                                chosen.formatExt.uppercase(),
                                chosen.streamUrl,
                                "~3.2 MB",
                                fetchLyrics
                            )
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SyrionMidnightAccent, contentColor = BunnyWhite),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("download_confirm_button")
            ) {
                Text(
                    text = "Unduh",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun SegmentedPillButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = if (selected) SyrionMidnightAccent else BunnySurfaceElevated,
        border = if (selected) BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.7f)) else null,
        modifier = modifier.height(42.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) BunnyWhite else BunnyTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

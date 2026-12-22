package com.example.ui.screens

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.model.DownloadItem
import com.example.model.DownloadMediaType
import com.example.model.DownloadStatus
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyDanger
import com.example.ui.theme.BunnyGreenReady
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import java.io.File

@Composable
fun DownloadsScreen(
    downloads: List<DownloadItem>,
    onBack: () -> Unit,
    onInspectLink: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onRetryDownload: (DownloadItem) -> Unit,
    onExportDownload: (DownloadItem) -> Unit,
    onPlayVideoItem: (DownloadItem) -> Unit
) {
    var linkInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("downloads_back_button")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali", tint = BunnyWhite)
            }
            Text("Unduh", style = MaterialTheme.typography.headlineMedium, color = BunnyWhite)
        }

        // URL Input Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = BunnySurface,
            border = BorderStroke(1.dp, BunnyBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Unduh dari YouTube, TikTok, Instagram, atau Web",
                    style = MaterialTheme.typography.titleSmall,
                    color = BunnyWhite
                )
                OutlinedTextField(
                    value = linkInput,
                    onValueChange = { linkInput = it },
                    placeholder = { Text("Tempel link video atau musik...", color = BunnyTextSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = BunnySurfaceElevated,
                        unfocusedContainerColor = BunnySurfaceElevated,
                        focusedBorderColor = BunnyBorderBright,
                        unfocusedBorderColor = BunnyBorder,
                        focusedTextColor = BunnyWhite,
                        unfocusedTextColor = BunnyWhite
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("downloads_url_input")
                )
                Button(
                    onClick = {
                        if (linkInput.isNotBlank()) {
                            onInspectLink(linkInput.trim())
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = com.example.ui.theme.SyrionMidnightAccent,
                        contentColor = BunnyWhite
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("downloads_fetch_button")
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Ambil Info Link", fontWeight = FontWeight.Bold)
                }
            }
        }

        Text(
            text = "Riwayat & Antrean Unduhan",
            style = MaterialTheme.typography.titleMedium,
            color = BunnyWhite,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )

        if (downloads.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Belum ada unduhan. Share link dari YouTube atau pakai Overlay 2!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BunnyTextSecondary,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(downloads, key = { it.id }) { item ->
                    DownloadRowCard(
                        item = item,
                        onClick = { if (item.mediaType == DownloadMediaType.VIDEO) onPlayVideoItem(item) },
                        onRetry = { onRetryDownload(item) },
                        onExport = { onExportDownload(item) },
                        onDelete = { onDeleteDownload(item.id) }
                    )
                }
            }
        }
    }
}

@Composable
fun VideosScreen(
    downloads: List<DownloadItem>,
    onBack: () -> Unit,
    onExportDownload: (DownloadItem) -> Unit,
    onDeleteDownload: (String) -> Unit
) {
    val videos = remember(downloads) {
        downloads.filter { it.mediaType == DownloadMediaType.VIDEO }
    }
    var activeVideo by remember { mutableStateOf<DownloadItem?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("videos_back_button")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali", tint = BunnyWhite)
            }
            Text("Video", style = MaterialTheme.typography.headlineMedium, color = BunnyWhite)
        }

        val playing = activeVideo
        if (playing != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = BunnySurface,
                border = BorderStroke(1.dp, BunnyBorderBright),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = playing.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { activeVideo = null }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup pemutar", tint = BunnyWhite)
                        }
                    }
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setOnErrorListener { _, _, _ ->
                                    activeVideo = null
                                    true
                                }
                                val file = File(playing.localFilePath)
                                if (file.exists() && file.length() > 1024L) {
                                    setVideoURI(Uri.fromFile(file))
                                    start()
                                } else {
                                    activeVideo = null
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    )
                }
            }
        }

        if (videos.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.VideoLibrary, contentDescription = null, tint = BunnyTextSecondary, modifier = Modifier.size(40.dp))
                    Text("Belum ada video tersimpan", color = BunnyTextSecondary)
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(videos, key = { it.id }) { item ->
                    DownloadRowCard(
                        item = item,
                        onClick = { activeVideo = item },
                        onRetry = {},
                        onExport = { onExportDownload(item) },
                        onDelete = { onDeleteDownload(item.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadRowCard(
    item: DownloadItem,
    onClick: () -> Unit,
    onRetry: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(76.dp)
                    .height(50.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BunnySurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (item.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = BunnyWhite)
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = BunnyWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusLabel = when (item.status) {
                    DownloadStatus.QUEUED -> "Menunggu"
                    DownloadStatus.DOWNLOADING -> "Mengunduh ${(item.progress * 100).toInt()}%"
                    DownloadStatus.COMPLETED -> "Selesai · ${item.formatLabel}"
                    DownloadStatus.FAILED -> "Gagal · Sumber dilindungi"
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = when (item.status) {
                        DownloadStatus.COMPLETED -> BunnyGreenReady
                        DownloadStatus.FAILED -> BunnyDanger
                        else -> BunnyTextSecondary
                    }
                )
                if (item.status == DownloadStatus.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { item.progress },
                        color = BunnyWhite,
                        trackColor = BunnySurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                    )
                }
            }

            if (item.status == DownloadStatus.FAILED) {
                IconButton(onClick = onRetry) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Ulangi unduhan", tint = BunnyWhite)
                }
            } else if (item.status == DownloadStatus.COMPLETED) {
                IconButton(onClick = onExport) {
                    Icon(Icons.Outlined.SaveAlt, contentDescription = "Simpan ke Galeri/Musik", tint = BunnyWhite)
                }
            }

            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus", tint = BunnyTextSecondary)
            }
        }
    }
}

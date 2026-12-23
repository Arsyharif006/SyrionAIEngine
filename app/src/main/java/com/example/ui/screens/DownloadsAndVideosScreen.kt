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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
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
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.model.BgRemovedImageItem
import com.example.model.DocumentOutputFormat
import com.example.model.DownloadItem
import com.example.model.DownloadMediaType
import com.example.model.DownloadStatus
import com.example.model.GeneratedDocumentItem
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
import java.io.File

@Composable
fun DownloadsScreen(
    downloads: List<DownloadItem>,
    onBack: () -> Unit,
    onInspectLink: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onRetryDownload: (DownloadItem) -> Unit,
    onExportDownload: (DownloadItem) -> Unit
) {
    var linkInput by remember { mutableStateOf("") }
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("downloads_back_button")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali", tint = BunnyWhite)
            }
            Text("Unduh", style = MaterialTheme.typography.headlineMedium, color = BunnyWhite)
        }

        val playing = activeVideo
        if (playing != null) {
            InlineDownloadVideoPlayer(
                video = playing,
                onClose = { activeVideo = null }
            )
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
                    text = "Unduh video atau musik dari link",
                    style = MaterialTheme.typography.titleSmall,
                    color = BunnyWhite
                )
                OutlinedTextField(
                    value = linkInput,
                    onValueChange = { linkInput = it },
                    placeholder = { Text("Tempel link YouTube, TikTok, IG...", color = BunnyTextSecondary) },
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
                        containerColor = SyrionMidnightAccent,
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
            text = "Riwayat Unduhan",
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
                    text = "Belum ada unduhan.",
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
                        onClick = {
                            if (item.mediaType == DownloadMediaType.VIDEO && item.status == DownloadStatus.COMPLETED) {
                                activeVideo = item
                            }
                        },
                        onRetry = { onRetryDownload(item) },
                        onExport = { onExportDownload(item) },
                        onDelete = {
                            if (activeVideo?.id == item.id) activeVideo = null
                            onDeleteDownload(item.id)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun FileHubScreen(
    documents: List<GeneratedDocumentItem>,
    bgHistory: List<BgRemovedImageItem>,
    downloads: List<DownloadItem>,
    onBack: () -> Unit,
    onOpenDocumentStudio: (Int) -> Unit,
    onOpenDocument: (GeneratedDocumentItem) -> Unit,
    onShareDocument: (GeneratedDocumentItem) -> Unit,
    onSaveDocumentToDownloads: (GeneratedDocumentItem) -> Unit,
    onDeleteDocument: (String) -> Unit,
    onSaveBgToGallery: (BgRemovedImageItem) -> Unit,
    onShareBgResult: (BgRemovedImageItem) -> Unit,
    onDeleteBgHistoryItem: (String) -> Unit,
    onRetryDownload: (DownloadItem) -> Unit,
    onExportDownload: (DownloadItem) -> Unit,
    onDeleteDownload: (String) -> Unit
) {
    var selectedFilter by remember { mutableIntStateOf(0) }
    var activeVideo by remember { mutableStateOf<DownloadItem?>(null) }
    val filters = listOf(
        "Semua",
        "Dokumen (${documents.size})",
        "Remove BG (${bgHistory.size})",
        "Unduhan (${downloads.size})"
    )

    val showDocs = selectedFilter == 0 || selectedFilter == 1
    val showBg = selectedFilter == 0 || selectedFilter == 2
    val showDownloads = selectedFilter == 0 || selectedFilter == 3
    val hasAnyItem = (showDocs && documents.isNotEmpty()) ||
        (showBg && bgHistory.isNotEmpty()) ||
        (showDownloads && downloads.isNotEmpty())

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
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("files_back_button")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali", tint = BunnyWhite)
                }
                Text("File", style = MaterialTheme.typography.headlineMedium, color = BunnyWhite)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = { onOpenDocumentStudio(0) },
                    modifier = Modifier.testTag("files_create_doc_btn")
                ) {
                    Icon(Icons.Outlined.Description, contentDescription = "Buat Dokumen", tint = BunnyWhite)
                }
                IconButton(
                    onClick = { onOpenDocumentStudio(1) },
                    modifier = Modifier.testTag("files_create_removebg_btn")
                ) {
                    Icon(Icons.Outlined.AutoFixHigh, contentDescription = "Buka Remove BG", tint = SyrionElectricBlue)
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filters.indices.toList()) { index ->
                val selected = selectedFilter == index
                Surface(
                    onClick = { selectedFilter = index },
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) SyrionMidnightAccent else BunnySurface,
                    border = BorderStroke(1.dp, if (selected) SyrionElectricBlue else BunnyBorder),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("files_filter_$index")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = filters[index],
                            style = MaterialTheme.typography.labelLarge,
                            color = BunnyWhite
                        )
                    }
                }
            }
        }

        val playing = activeVideo
        if (playing != null) {
            InlineDownloadVideoPlayer(
                video = playing,
                onClose = { activeVideo = null }
            )
        }

        if (!hasAnyItem) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = BunnyTextSecondary,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "Belum ada file tersimpan",
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite
                    )
                    Text(
                        text = "Dokumen PDF/DOC, hasil Remove BG, dan bekas unduhan muncul di sini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (showDocs && documents.isNotEmpty()) {
                    item {
                        Text(
                            text = "Dokumen (${documents.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyTextSecondary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(documents, key = { "doc_${it.id}" }) { doc ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = BunnySurface,
                            border = BorderStroke(1.dp, BunnyBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenDocument(doc) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (doc.format == DocumentOutputFormat.PDF) Color(0x33EF4444) else SyrionMidnightAccent,
                                    border = BorderStroke(
                                        1.dp,
                                        if (doc.format == DocumentOutputFormat.PDF) BunnyDanger else SyrionElectricBlue
                                    )
                                ) {
                                    Text(
                                        text = doc.format.ext.uppercase(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = BunnyWhite,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = doc.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = BunnyWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${doc.pageCount} halaman · ${doc.sizeText}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BunnyTextSecondary
                                    )
                                }
                                IconButton(onClick = { onOpenDocument(doc) }) {
                                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Buka dokumen", tint = BunnyWhite)
                                }
                                IconButton(onClick = { onShareDocument(doc) }) {
                                    Icon(Icons.Outlined.Share, contentDescription = "Bagikan dokumen", tint = BunnyWhite)
                                }
                                IconButton(onClick = { onSaveDocumentToDownloads(doc) }) {
                                    Icon(Icons.Outlined.SaveAlt, contentDescription = "Simpan ke Downloads", tint = BunnyWhite)
                                }
                                IconButton(onClick = { onDeleteDocument(doc.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus dokumen", tint = BunnyTextSecondary)
                                }
                            }
                        }
                    }
                }

                if (showBg && bgHistory.isNotEmpty()) {
                    item {
                        Text(
                            text = "Remove BG (${bgHistory.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyTextSecondary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(bgHistory, key = { "bg_${it.id}" }) { bg ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = BunnySurface,
                            border = BorderStroke(1.dp, BunnyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AsyncImage(
                                    model = File(bg.resultPath),
                                    contentDescription = bg.sourceName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(BunnySurfaceElevated)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bg.sourceName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = BunnyWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "PNG Transparan · ${bg.modeLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SyrionBlueGlow
                                    )
                                }
                                IconButton(onClick = { onSaveBgToGallery(bg) }) {
                                    Icon(Icons.Outlined.SaveAlt, contentDescription = "Simpan ke Galeri", tint = BunnyWhite)
                                }
                                IconButton(onClick = { onShareBgResult(bg) }) {
                                    Icon(Icons.Outlined.Share, contentDescription = "Bagikan PNG", tint = BunnyWhite)
                                }
                                IconButton(onClick = { onDeleteBgHistoryItem(bg.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus gambar", tint = BunnyTextSecondary)
                                }
                            }
                        }
                    }
                }

                if (showDownloads && downloads.isNotEmpty()) {
                    item {
                        Text(
                            text = "Bekas Unduhan (${downloads.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyTextSecondary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(downloads, key = { "dl_${it.id}" }) { item ->
                        DownloadRowCard(
                            item = item,
                            onClick = {
                                if (item.mediaType == DownloadMediaType.VIDEO && item.status == DownloadStatus.COMPLETED) {
                                    activeVideo = item
                                }
                            },
                            onRetry = { onRetryDownload(item) },
                            onExport = { onExportDownload(item) },
                            onDelete = {
                                if (activeVideo?.id == item.id) activeVideo = null
                                onDeleteDownload(item.id)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineDownloadVideoPlayer(
    video: DownloadItem,
    onClose: () -> Unit
) {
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
                    text = video.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = BunnyWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onClose) {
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
                            onClose()
                            true
                        }
                        val file = File(video.localFilePath)
                        if (file.exists() && file.length() > 1024L) {
                            setVideoURI(Uri.fromFile(file))
                            start()
                        } else {
                            onClose()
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
                        DownloadStatus.COMPLETED -> SyrionBlueGlow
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

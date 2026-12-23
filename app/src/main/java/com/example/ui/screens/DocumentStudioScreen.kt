package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.BgRemovalMode
import com.example.model.BgRemovedImageItem
import com.example.model.DocumentDraftState
import com.example.model.DocumentOutputFormat
import com.example.model.GeneratedDocumentItem
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyDanger
import com.example.ui.theme.BunnyGreenReady
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent
import java.io.File
import kotlin.math.roundToInt

@Composable
fun DocumentStudioScreen(
    selectedTabIndex: Int,
    draft: DocumentDraftState,
    documents: List<GeneratedDocumentItem>,
    bgHistory: List<BgRemovedImageItem>,
    activeBgItem: BgRemovedImageItem?,
    isGeneratingDocument: Boolean,
    isRemovingBg: Boolean,
    onBack: () -> Unit,
    onSelectSubTab: (Int) -> Unit,
    onPickMediaForDocument: (List<android.net.Uri>) -> Unit,
    onDraftTitleChange: (String) -> Unit,
    onDraftDescriptionChange: (String) -> Unit,
    onSelectFormat: (DocumentOutputFormat) -> Unit,
    onRotatePage: (String, Int) -> Unit,
    onMovePage: (String, Int) -> Unit,
    onRemovePage: (String) -> Unit,
    onRemoveBgForPage: (String, BgRemovalMode, Float) -> Unit,
    onClearDraft: () -> Unit,
    onGenerateDocument: () -> Unit,
    onOpenDocument: (GeneratedDocumentItem) -> Unit,
    onShareDocument: (GeneratedDocumentItem) -> Unit,
    onSaveDocumentToDownloads: (GeneratedDocumentItem) -> Unit,
    onLoadDocumentToDraft: (GeneratedDocumentItem) -> Unit,
    onDeleteDocument: (String) -> Unit,
    onUploadImageForBgRemoval: (android.net.Uri, BgRemovalMode, Float) -> Unit,
    onReprocessBgItem: (BgRemovedImageItem, BgRemovalMode, Float) -> Unit,
    onSelectBgItem: (BgRemovedImageItem) -> Unit,
    onSaveBgToGallery: (BgRemovedImageItem) -> Unit,
    onShareBgResult: (BgRemovedImageItem) -> Unit,
    onSendBgToDocument: (BgRemovedImageItem) -> Unit,
    onDeleteBgHistoryItem: (String) -> Unit
) {
    BackHandler { onBack() }

    val multiMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onPickMediaForDocument(uris)
        }
    }

    var bgMode by remember { mutableStateOf(BgRemovalMode.AUTO_SUBJECT) }
    var bgSensitivity by remember { mutableFloatStateOf(0.55f) }
    var showOriginalBeforeAfter by remember { mutableStateOf(false) }

    val singleImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            showOriginalBeforeAfter = false
            onUploadImageForBgRemoval(uri, bgMode, bgSensitivity)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("doc_studio_back_btn")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali", tint = BunnyWhite)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Dokumen & Remove BG",
                    style = MaterialTheme.typography.headlineMedium,
                    color = BunnyWhite
                )
                Text(
                    text = "Gabung foto ke PDF/DOC, atur rotasi & hapus background",
                    style = MaterialTheme.typography.bodySmall,
                    color = BunnyTextSecondary
                )
            }
        }

        // Top Segmented Switch: PDF / DOC vs Remove BG
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StudioModePill(
                label = "Buat PDF / DOC",
                icon = Icons.Outlined.PictureAsPdf,
                selected = selectedTabIndex == 0,
                testTag = "doc_tab_maker",
                modifier = Modifier.weight(1f),
                onClick = { onSelectSubTab(0) }
            )
            StudioModePill(
                label = "Remove BG",
                icon = Icons.Outlined.AutoFixHigh,
                selected = selectedTabIndex == 1,
                testTag = "doc_tab_removebg",
                modifier = Modifier.weight(1f),
                onClick = { onSelectSubTab(1) }
            )
        }

        if (selectedTabIndex == 0) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Upload & Draft Header Card
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = BunnySurface,
                        border = BorderStroke(1.dp, BunnyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        multiMediaPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                        )
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SyrionElectricBlue,
                                        contentColor = BunnyWhite
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("doc_pick_media_btn")
                                ) {
                                    Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Pilih Foto / Video")
                                }
                                if (draft.pages.isNotEmpty() || draft.title.isNotBlank() || draft.description.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = onClearDraft,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, BunnyBorderBright),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("doc_clear_draft_btn")
                                    ) {
                                        Text("Reset", color = BunnyWhite)
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = draft.title,
                                onValueChange = onDraftTitleChange,
                                label = { Text("Nama Dokumen") },
                                placeholder = { Text("Contoh: Laporan Praktikum") },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = SyrionElectricBlue,
                                    unfocusedBorderColor = BunnyBorderBright,
                                    focusedTextColor = BunnyWhite,
                                    unfocusedTextColor = BunnyWhite,
                                    focusedLabelColor = BunnyWhite,
                                    unfocusedLabelColor = BunnyTextSecondary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("doc_title_input")
                            )

                            OutlinedTextField(
                                value = draft.description,
                                onValueChange = onDraftDescriptionChange,
                                label = { Text("Deskripsi Awal (Nama, NPM, Keterangan)") },
                                placeholder = { Text("Nama: ...\nNPM: ...\nTugas: ...") },
                                minLines = 3,
                                maxLines = 6,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = SyrionElectricBlue,
                                    unfocusedBorderColor = BunnyBorderBright,
                                    focusedTextColor = BunnyWhite,
                                    unfocusedTextColor = BunnyWhite,
                                    focusedLabelColor = BunnyWhite,
                                    unfocusedLabelColor = BunnyTextSecondary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("doc_description_input")
                            )
                        }
                    }
                }

                // Draft Photo Pages with Rotation, Ordering, & Inline Remove BG
                if (draft.pages.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = BunnySurfaceElevated,
                            border = BorderStroke(1.dp, BunnyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Image,
                                    contentDescription = null,
                                    tint = BunnyTextSecondary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = "Belum ada foto di draft",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = BunnyWhite
                                )
                                Text(
                                    text = "Pilih foto dari tombol di atas atau Bagikan langsung dari Galeri Android ke Syrion.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BunnyTextSecondary
                                )
                            }
                        }
                    }
                } else {
                    item {
                        Text(
                            text = "Daftar Foto (${draft.pages.size}) · Atur Rotasi & Urutan",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyWhite
                        )
                    }

                    itemsIndexed(draft.pages, key = { _, page -> page.id }) { idx, page ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = BunnySurface,
                            border = BorderStroke(1.dp, BunnyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 92.dp, height = 112.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(BunnyBlack)
                                        .border(1.dp, BunnyBorder, RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AsyncImage(
                                        model = File(page.localImagePath),
                                        contentDescription = "Foto halaman ${idx + 1}",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer { rotationZ = page.rotationDegrees.toFloat() }
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xBB000000),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(4.dp)
                                    ) {
                                        Text(
                                            text = "#${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BunnyWhite,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (page.rotationDegrees != 0) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = SyrionMidnightAccent,
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(4.dp)
                                        ) {
                                            Text(
                                                text = "${page.rotationDegrees}°",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BunnyWhite,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (page.sourceIsVideo) "Lampiran ${idx + 1} · Video Frame" else "Foto ${idx + 1}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = BunnyWhite
                                    )
                                    Text(
                                        text = "Rotasi saat ini: ${page.rotationDegrees}°",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BunnyTextSecondary
                                    )

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = { onRotatePage(page.id, -90) },
                                            modifier = Modifier.testTag("doc_page_rotate_left_$idx")
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.RotateLeft,
                                                contentDescription = "Putar kiri 90 derajat",
                                                tint = BunnyWhite
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRotatePage(page.id, 90) },
                                            modifier = Modifier.testTag("doc_page_rotate_right_$idx")
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Outlined.RotateRight,
                                                contentDescription = "Putar kanan 90 derajat",
                                                tint = BunnyWhite
                                            )
                                        }
                                        IconButton(
                                            onClick = { onMovePage(page.id, -1) },
                                            enabled = idx > 0,
                                            modifier = Modifier.testTag("doc_page_up_$idx")
                                        ) {
                                            Icon(
                                                Icons.Outlined.ArrowUpward,
                                                contentDescription = "Geser naik",
                                                tint = if (idx > 0) BunnyWhite else BunnyTextSecondary.copy(alpha = 0.35f)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onMovePage(page.id, 1) },
                                            enabled = idx < draft.pages.lastIndex,
                                            modifier = Modifier.testTag("doc_page_down_$idx")
                                        ) {
                                            Icon(
                                                Icons.Outlined.ArrowDownward,
                                                contentDescription = "Geser turun",
                                                tint = if (idx < draft.pages.lastIndex) BunnyWhite else BunnyTextSecondary.copy(alpha = 0.35f)
                                            )
                                        }
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = BunnySurfaceElevated,
                                            border = BorderStroke(1.dp, BunnyBorderBright),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .clickable(enabled = !isRemovingBg) {
                                                    onRemoveBgForPage(page.id, bgMode, bgSensitivity)
                                                }
                                                .testTag("doc_page_removebg_$idx")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    Icons.Outlined.AutoFixHigh,
                                                    contentDescription = null,
                                                    tint = BunnyWhite,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = if (isRemovingBg) "Proses..." else "Remove BG",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = BunnyWhite
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onRemovePage(page.id) },
                                            modifier = Modifier.testTag("doc_page_delete_$idx")
                                        ) {
                                            Icon(
                                                Icons.Outlined.DeleteOutline,
                                                contentDescription = "Hapus foto",
                                                tint = BunnyDanger
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Output Format + Create Button
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = BunnySurface,
                        border = BorderStroke(1.dp, BunnyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Format Output",
                                style = MaterialTheme.typography.titleSmall,
                                color = BunnyWhite
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DocumentOutputFormat.entries.forEach { fmt ->
                                    val selected = draft.format == fmt
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (selected) SyrionMidnightAccent else BunnySurfaceElevated,
                                        border = BorderStroke(1.dp, if (selected) SyrionElectricBlue else BunnyBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clickable { onSelectFormat(fmt) }
                                            .testTag("doc_format_${fmt.name}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = if (fmt == DocumentOutputFormat.PDF) Icons.Outlined.PictureAsPdf else Icons.Outlined.Description,
                                                contentDescription = null,
                                                tint = BunnyWhite,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(fmt.label, style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = onGenerateDocument,
                                enabled = !isGeneratingDocument && (draft.pages.isNotEmpty() || draft.description.isNotBlank()),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BunnyWhite,
                                    contentColor = BunnyBlack
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("doc_generate_btn")
                            ) {
                                if (isGeneratingDocument) {
                                    CircularProgressIndicator(color = BunnyBlack, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Membuat ${draft.format.label}...", fontWeight = FontWeight.Bold)
                                } else {
                                    Text("Buat Dokumen ${draft.format.label}", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Saved Documents History
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Dokumen Tersimpan (${documents.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = BunnyWhite
                    )
                }

                if (documents.isEmpty()) {
                    item {
                        Text(
                            text = "Dokumen PDF atau DOC yang kamu buat akan tersimpan di sini untuk dibuka, dibagikan, atau diedit rotasinya lagi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary,
                            modifier = Modifier.padding(bottom = 24.dp)
                        )
                    }
                } else {
                    items(documents, key = { it.id }) { doc ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = BunnySurface,
                            border = BorderStroke(1.dp, BunnyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (doc.format == DocumentOutputFormat.PDF) Color(0x33EF4444) else SyrionMidnightAccent,
                                        border = BorderStroke(
                                            1.dp,
                                            if (doc.format == DocumentOutputFormat.PDF) Color(0xFFEF4444) else SyrionElectricBlue
                                        )
                                    ) {
                                        Text(
                                            text = doc.format.ext.uppercase(),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = BunnyWhite,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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
                                            text = "${doc.pageCount} lampiran · ${doc.sizeText}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BunnyTextSecondary
                                        )
                                    }
                                }

                                if (doc.description.isNotBlank()) {
                                    Text(
                                        text = doc.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BunnyTextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { onOpenDocument(doc) }) {
                                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Buka dokumen", tint = BunnyWhite)
                                    }
                                    IconButton(onClick = { onShareDocument(doc) }) {
                                        Icon(Icons.Outlined.Share, contentDescription = "Bagikan dokumen", tint = BunnyWhite)
                                    }
                                    IconButton(onClick = { onSaveDocumentToDownloads(doc) }) {
                                        Icon(Icons.Outlined.SaveAlt, contentDescription = "Simpan ke Downloads", tint = BunnyWhite)
                                    }
                                    IconButton(onClick = { onLoadDocumentToDraft(doc) }) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Edit atau putar foto ulang", tint = BunnyWhite)
                                    }
                                    IconButton(onClick = { onDeleteDocument(doc.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus dokumen", tint = BunnyDanger)
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(24.dp)) }
                }
            }
        } else {
            // TAB 1: REMOVE BG STUDIO
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = BunnySurface,
                        border = BorderStroke(1.dp, BunnyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = {
                                    singleImagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !isRemovingBg,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SyrionElectricBlue,
                                    contentColor = BunnyWhite
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("removebg_upload_btn")
                            ) {
                                if (isRemovingBg) {
                                    CircularProgressIndicator(color = BunnyWhite, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text("Menghapus Background...", fontWeight = FontWeight.SemiBold)
                                } else {
                                    Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Upload Gambar untuk Remove BG", fontWeight = FontWeight.SemiBold)
                                }
                            }

                            Text(
                                text = "Metode Pemotongan",
                                style = MaterialTheme.typography.titleSmall,
                                color = BunnyWhite
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                BgRemovalMode.entries.forEach { mode ->
                                    val selected = bgMode == mode
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (selected) SyrionMidnightAccent else BunnySurfaceElevated,
                                        border = BorderStroke(1.dp, if (selected) SyrionElectricBlue else BunnyBorder),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clickable {
                                                bgMode = mode
                                                activeBgItem?.let { onReprocessBgItem(it, mode, bgSensitivity) }
                                            }
                                            .testTag("removebg_mode_${mode.name}")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(mode.label, style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                                            Text(
                                                text = mode.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BunnyTextSecondary,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Sensitivitas", style = MaterialTheme.typography.bodySmall, color = BunnyWhite)
                                    Text(
                                        text = "${(bgSensitivity * 100).roundToInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = BunnyTextSecondary
                                    )
                                }
                                Slider(
                                    value = bgSensitivity,
                                    onValueChange = { bgSensitivity = it },
                                    onValueChangeFinished = {
                                        activeBgItem?.let { onReprocessBgItem(it, bgMode, bgSensitivity) }
                                    },
                                    valueRange = 0.15f..0.90f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = BunnyWhite,
                                        activeTrackColor = SyrionElectricBlue
                                    )
                                )
                            }
                        }
                    }
                }

                // Result Preview Card
                if (activeBgItem != null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = BunnySurface,
                            border = BorderStroke(1.dp, BunnyBorderBright),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activeBgItem.sourceName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = BunnyWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Mode: ${activeBgItem.modeLabel} · PNG Transparan",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BunnyGreenReady
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = BunnySurfaceElevated,
                                        border = BorderStroke(1.dp, BunnyBorderBright),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clickable { showOriginalBeforeAfter = !showOriginalBeforeAfter }
                                            .testTag("removebg_before_after_btn")
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                        ) {
                                            Text(
                                                text = if (showOriginalBeforeAfter) "Lihat Hasil" else "Lihat Asli",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = BunnyWhite
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(280.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .border(1.dp, BunnyBorder, RoundedCornerShape(16.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CheckerboardCanvas(modifier = Modifier.fillMaxSize())
                                    val pathToShow = if (showOriginalBeforeAfter && activeBgItem.originalPath.isNotBlank()) {
                                        activeBgItem.originalPath
                                    } else {
                                        activeBgItem.resultPath
                                    }
                                    AsyncImage(
                                        model = File(pathToShow),
                                        contentDescription = "Preview Remove BG",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(10.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onSaveBgToGallery(activeBgItem) },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, BunnyBorderBright),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("removebg_save_btn")
                                    ) {
                                        Icon(Icons.Outlined.SaveAlt, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Galeri", color = BunnyWhite)
                                    }
                                    OutlinedButton(
                                        onClick = { onShareBgResult(activeBgItem) },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, BunnyBorderBright),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("removebg_share_btn")
                                    ) {
                                        Icon(Icons.Outlined.Share, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Bagikan", color = BunnyWhite)
                                    }
                                }

                                Button(
                                    onClick = { onSendBgToDocument(activeBgItem) },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BunnyWhite,
                                        contentColor = BunnyBlack
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("removebg_to_doc_btn")
                                ) {
                                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Masukkan ke Dokumen PDF / DOC", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Background Removal History
                if (bgHistory.isNotEmpty()) {
                    item {
                        Text(
                            text = "Riwayat Remove BG (${bgHistory.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyWhite
                        )
                    }
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            items(bgHistory, key = { it.id }) { hist ->
                                val isCurrent = activeBgItem?.id == hist.id
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = BunnySurface,
                                    border = BorderStroke(1.dp, if (isCurrent) SyrionElectricBlue else BunnyBorder),
                                    modifier = Modifier
                                        .width(120.dp)
                                        .clickable { onSelectBgItem(hist) }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(90.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                        ) {
                                            CheckerboardCanvas(modifier = Modifier.fillMaxSize())
                                            AsyncImage(
                                                model = File(hist.resultPath),
                                                contentDescription = hist.sourceName,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            IconButton(
                                                onClick = { onDeleteBgHistoryItem(hist.id) },
                                                modifier = Modifier.align(Alignment.TopEnd)
                                            ) {
                                                Icon(
                                                    Icons.Outlined.DeleteOutline,
                                                    contentDescription = "Hapus",
                                                    tint = BunnyDanger,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = hist.sourceName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BunnyWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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
}

@Composable
private fun StudioModePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) SyrionMidnightAccent else BunnySurface,
        border = BorderStroke(1.dp, if (selected) SyrionElectricBlue else BunnyBorder),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
        }
    }
}

@Composable
private fun CheckerboardCanvas(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cell = 14.dp.toPx()
        val cols = (size.width / cell).toInt() + 1
        val rows = (size.height / cell).toInt() + 1
        val c1 = Color(0xFF141824)
        val c2 = Color(0xFF202738)
        for (r in 0..rows) {
            for (c in 0..cols) {
                drawRect(
                    color = if ((r + c) % 2 == 0) c1 else c2,
                    topLeft = Offset(c * cell, r * cell),
                    size = Size(cell, cell)
                )
            }
        }
    }
}

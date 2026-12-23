package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.model.DocumentImagePage
import com.example.model.DocumentOutputFormat
import com.example.model.GeneratedDocumentItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyDanger
import com.example.ui.theme.SyrionBlueGlow
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareDocumentSheet(
    isImporting: Boolean,
    isGenerating: Boolean,
    title: String,
    description: String,
    pages: List<DocumentImagePage>,
    selectedFormat: DocumentOutputFormat,
    createdDocument: GeneratedDocumentItem?,
    onTitleChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onSelectFormat: (DocumentOutputFormat) -> Unit,
    onRotatePage: (String, Int) -> Unit,
    onReorderPage: (Int, Int) -> Unit = { _, _ -> },
    onRemovePage: (String) -> Unit,
    onCreateDocument: () -> Unit,
    onOpenInDocumentMenu: () -> Unit,
    onSaveToDownloads: (GeneratedDocumentItem) -> Unit,
    onShareDocument: (GeneratedDocumentItem) -> Unit,
    onDismiss: () -> Unit
) {
    if (isImporting) {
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
                    .testTag("share_doc_loading_card")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(color = BunnyWhite, modifier = Modifier.size(28.dp))
                    Text(
                        text = "Menyiapkan foto & media...",
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite
                    )
                }
            }
        }
        return
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
                .heightIn(max = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp)
                .testTag("share_document_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (createdDocument != null) "Dokumen Selesai" else "Ubah ke Dokumen Syrion",
                        style = MaterialTheme.typography.titleLarge,
                        color = BunnyWhite
                    )
                    Text(
                        text = "${pages.size} lampiran · Atur deskripsi, rotasi & format",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("share_doc_close_btn")) {
                    Icon(Icons.Outlined.Close, contentDescription = "Tutup", tint = BunnyWhite)
                }
            }

            if (createdDocument != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = BunnySurfaceElevated,
                    border = BorderStroke(1.dp, SyrionBlueGlow.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = SyrionBlueGlow,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${createdDocument.title}.${createdDocument.format.ext}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = BunnyWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${createdDocument.format.label} · ${createdDocument.pageCount} lampiran · ${createdDocument.sizeText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BunnyTextSecondary
                                )
                            }
                        }
                        if (createdDocument.description.isNotBlank()) {
                            Text(
                                text = createdDocument.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = BunnyTextSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSaveToDownloads(createdDocument) },
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, BunnyBorderBright),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_doc_save_downloads_btn")
                    ) {
                        Icon(Icons.Outlined.SaveAlt, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Downloads", color = BunnyWhite)
                    }
                    OutlinedButton(
                        onClick = { onShareDocument(createdDocument) },
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, BunnyBorderBright),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_doc_reshare_btn")
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, tint = BunnyWhite, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Bagikan", color = BunnyWhite)
                    }
                }

                Button(
                    onClick = onOpenInDocumentMenu,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SyrionElectricBlue, contentColor = BunnyWhite),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("share_doc_open_menu_btn")
                ) {
                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Buka Menu Dokumen", fontWeight = FontWeight.SemiBold)
                }
            } else {
                // Input Nama & Deskripsi Awal
                OutlinedTextField(
                    value = title,
                    onValueChange = onTitleChange,
                    label = { Text("Nama Dokumen") },
                    placeholder = { Text("Contoh: Tugas Praktikum Pertemuan 5") },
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
                        .testTag("share_doc_title_input")
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = onDescriptionChange,
                    label = { Text("Deskripsi Awal (Nama, NPM, Keterangan)") },
                    placeholder = { Text("Nama: ...\nNPM: ...\nMata Kuliah: ...") },
                    minLines = 2,
                    maxLines = 4,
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
                        .testTag("share_doc_desc_input")
                )

                // Draggable & rotatable photo strip
                if (pages.isNotEmpty()) {
                    val lazyListState = rememberLazyListState()
                    val haptic = LocalHapticFeedback.current
                    val latestReorder by rememberUpdatedState(onReorderPage)
                    var draggingPageId by remember { mutableStateOf<String?>(null) }
                    var dragOffsetX by remember { mutableFloatStateOf(0f) }

                    LaunchedEffect(draggingPageId) {
                        val activeId = draggingPageId ?: return@LaunchedEffect
                        while (isActive && draggingPageId == activeId) {
                            val visible = lazyListState.layoutInfo.visibleItemsInfo
                            val info = visible.firstOrNull { it.key == activeId }
                            if (info != null) {
                                val left = info.offset + dragOffsetX
                                val right = left + info.size
                                val vpStart = lazyListState.layoutInfo.viewportStartOffset
                                val vpEnd = lazyListState.layoutInfo.viewportEndOffset
                                val step = when {
                                    right > vpEnd - 44 -> 16f
                                    left < vpStart + 44 -> -16f
                                    else -> 0f
                                }
                                if (step != 0f) {
                                    val consumed = lazyListState.scrollBy(step)
                                    if (consumed != 0f) {
                                        dragOffsetX += consumed
                                        val refreshedVisible = lazyListState.layoutInfo.visibleItemsInfo
                                        val refreshed = refreshedVisible.firstOrNull { it.key == activeId }
                                        if (refreshed != null) {
                                            val curIdx = refreshed.index
                                            val center = refreshed.offset + dragOffsetX + refreshed.size / 2f
                                            if (consumed > 0f) {
                                                val next = refreshedVisible.firstOrNull { it.index == curIdx + 1 }
                                                if (next != null && center > next.offset + next.size / 2f) {
                                                    latestReorder(curIdx, curIdx + 1)
                                                    dragOffsetX -= (next.offset - refreshed.offset)
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            } else {
                                                val prev = refreshedVisible.firstOrNull { it.index == curIdx - 1 }
                                                if (prev != null && center < prev.offset + prev.size / 2f) {
                                                    latestReorder(curIdx, curIdx - 1)
                                                    dragOffsetX += (refreshed.offset - prev.offset)
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            delay(16L)
                        }
                    }

                    Text(
                        text = if (pages.size > 1) {
                            "Foto Terpilih (${pages.size}) · Tahan & geser untuk urutkan"
                        } else {
                            "Foto Terpilih (${pages.size}) · Putar jika miring"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite
                    )
                    LazyRow(
                        state = lazyListState,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                        modifier = Modifier.testTag("share_doc_photo_strip")
                    ) {
                        itemsIndexed(pages, key = { _, p -> p.id }) { index, page ->
                            val isDragged = draggingPageId == page.id
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = BunnySurfaceElevated,
                                border = BorderStroke(
                                    width = if (isDragged) 2.dp else 1.dp,
                                    color = if (isDragged) SyrionBlueGlow else BunnyBorder
                                ),
                                shadowElevation = if (isDragged) 14.dp else 0.dp,
                                modifier = Modifier
                                    .width(156.dp)
                                    .zIndex(if (isDragged) 10f else 0f)
                                    .then(if (!isDragged) Modifier.animateItem() else Modifier)
                                    .graphicsLayer {
                                        if (isDragged) {
                                            translationX = dragOffsetX
                                            scaleX = 1.04f
                                            scaleY = 1.04f
                                        }
                                    }
                                    .pointerInput(page.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                draggingPageId = page.id
                                                dragOffsetX = 0f
                                            },
                                            onDragEnd = {
                                                if (draggingPageId == page.id) {
                                                    draggingPageId = null
                                                    dragOffsetX = 0f
                                                }
                                            },
                                            onDragCancel = {
                                                if (draggingPageId == page.id) {
                                                    draggingPageId = null
                                                    dragOffsetX = 0f
                                                }
                                            },
                                            onDrag = { change, dragAmount ->
                                                if (draggingPageId != page.id) return@detectDragGesturesAfterLongPress
                                                change.consume()
                                                dragOffsetX += dragAmount.x
                                                val visible = lazyListState.layoutInfo.visibleItemsInfo
                                                val info = visible.firstOrNull { it.key == page.id }
                                                    ?: return@detectDragGesturesAfterLongPress
                                                val curIdx = info.index
                                                val center = info.offset + dragOffsetX + info.size / 2f
                                                if (dragAmount.x > 0f || dragOffsetX > 0f) {
                                                    val next = visible.firstOrNull { it.index == curIdx + 1 }
                                                    if (next != null && center > next.offset + next.size / 2f) {
                                                        latestReorder(curIdx, curIdx + 1)
                                                        dragOffsetX -= (next.offset - info.offset)
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        return@detectDragGesturesAfterLongPress
                                                    }
                                                }
                                                if (dragAmount.x < 0f || dragOffsetX < 0f) {
                                                    val prev = visible.firstOrNull { it.index == curIdx - 1 }
                                                    if (prev != null && center < prev.offset + prev.size / 2f) {
                                                        latestReorder(curIdx, curIdx - 1)
                                                        dragOffsetX += (info.offset - prev.offset)
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    .testTag("share_doc_photo_card_$index")
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(116.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(BunnyBlack),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AsyncImage(
                                            model = File(page.localImagePath),
                                            contentDescription = "Foto ${index + 1}",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer { rotationZ = page.rotationDegrees.toFloat() }
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isDragged) SyrionElectricBlue else Color(0xAA000000),
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(6.dp)
                                        ) {
                                            Text(
                                                text = if (page.rotationDegrees == 0) "#${index + 1}" else "#${index + 1} · ${page.rotationDegrees}°",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BunnyWhite,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        if (pages.size > 1) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = Color(0xAA000000),
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.DragIndicator,
                                                    contentDescription = "Tahan dan geser posisi foto",
                                                    tint = if (isDragged) SyrionBlueGlow else BunnyWhite,
                                                    modifier = Modifier
                                                        .padding(3.dp)
                                                        .size(14.dp)
                                                )
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = { onRotatePage(page.id, -90) },
                                            modifier = Modifier.testTag("share_doc_rotate_left_${index}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.RotateLeft,
                                                contentDescription = "Putar kiri 90 derajat",
                                                tint = BunnyWhite,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRotatePage(page.id, 90) },
                                            modifier = Modifier.testTag("share_doc_rotate_right_${index}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.RotateRight,
                                                contentDescription = "Putar kanan 90 derajat",
                                                tint = BunnyWhite,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRemovePage(page.id) },
                                            modifier = Modifier.testTag("share_doc_remove_${index}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = "Hapus foto",
                                                tint = BunnyDanger,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Output format chooser (PDF vs DOC)
                Text(
                    text = "Pilih Format Output",
                    style = MaterialTheme.typography.titleSmall,
                    color = BunnyWhite
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DocumentOutputFormat.entries.forEach { fmt ->
                        val selected = selectedFormat == fmt
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) SyrionMidnightAccent else BunnySurfaceElevated,
                            border = BorderStroke(1.dp, if (selected) SyrionElectricBlue else BunnyBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clickable { onSelectFormat(fmt) }
                                .testTag("share_doc_format_${fmt.name}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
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
                                Text(
                                    text = fmt.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = BunnyWhite
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onCreateDocument,
                    enabled = !isGenerating && (pages.isNotEmpty() || description.isNotBlank()),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BunnyWhite,
                        contentColor = BunnyBlack
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("share_doc_create_button")
                ) {
                    if (isGenerating) {
                        CircularProgressIndicator(color = BunnyBlack, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Membuat ${selectedFormat.label}...", fontWeight = FontWeight.Bold)
                    } else {
                        Text("Buat ${selectedFormat.label}", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.data.BunnyServiceGraph
import com.example.model.AppTab
import com.example.model.GeneratedDocumentItem
import com.example.model.MediaLinkInfo
import com.example.ui.components.DownloadLinkSheet
import com.example.ui.components.ShareDocumentSheet
import com.example.ui.theme.BunnyTLTheme
import kotlinx.coroutines.launch

/**
 * Transparent overlay Activity launched from Android Share sheet:
 * 1) Shared text/URL -> DownloadLinkSheet ("Unduh Video/Musik")
 * 2) Shared images/videos -> ShareDocumentSheet ("Buat Dokumen PDF / DOC + Rotate")
 */
class ShareDownloadActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sharedMediaUris = extractMediaUrisFromIntent(intent)
        val sharedUrl = if (sharedMediaUris.isEmpty()) extractUrlFromIntent(intent) else null

        if (sharedMediaUris.isEmpty() && sharedUrl.isNullOrBlank()) {
            Toast.makeText(this, "Media atau link tidak ditemukan", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val graph = BunnyServiceGraph.get(this)

        if (sharedMediaUris.isNotEmpty()) {
            setContent {
                BunnyTLTheme {
                    val scope = rememberCoroutineScope()
                    val draft by graph.docRepo.draft.collectAsState()
                    var isImporting by remember { mutableStateOf(true) }
                    var isGenerating by remember { mutableStateOf(false) }
                    var createdDoc by remember { mutableStateOf<GeneratedDocumentItem?>(null) }

                    LaunchedEffect(sharedMediaUris) {
                        isImporting = true
                        createdDoc = null
                        val imported = graph.docRepo.importMediaUris(sharedMediaUris, replaceDraft = true)
                        isImporting = false
                        if (imported.isEmpty()) {
                            Toast.makeText(
                                this@ShareDownloadActivity,
                                "Gagal membaca foto atau video yang dibagikan",
                                Toast.LENGTH_SHORT
                            ).show()
                            finish()
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { if (isImporting) finish() }
                            ),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        ShareDocumentSheet(
                            isImporting = isImporting,
                            isGenerating = isGenerating,
                            title = draft.title,
                            description = draft.description,
                            pages = draft.pages,
                            selectedFormat = draft.format,
                            createdDocument = createdDoc,
                            onTitleChange = { graph.docRepo.updateDraftTitle(it) },
                            onDescriptionChange = { graph.docRepo.updateDraftDescription(it) },
                            onSelectFormat = { graph.docRepo.setDraftFormat(it) },
                            onRotatePage = { id, delta -> graph.docRepo.rotateDraftPage(id, delta) },
                            onReorderPage = { from, to -> graph.docRepo.reorderDraftPage(from, to) },
                            onRemovePage = { id -> graph.docRepo.removeDraftPage(id) },
                            onCreateDocument = {
                                scope.launch {
                                    isGenerating = true
                                    val res = graph.docRepo.generateDocument(
                                        title = draft.title,
                                        description = draft.description,
                                        pages = draft.pages,
                                        format = draft.format
                                    )
                                    isGenerating = false
                                    res.onSuccess { doc ->
                                        createdDoc = doc
                                        Toast.makeText(
                                            this@ShareDownloadActivity,
                                            "${doc.format.label} siap (${doc.sizeText})",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }.onFailure { err ->
                                        Toast.makeText(
                                            this@ShareDownloadActivity,
                                            err.localizedMessage ?: "Gagal membuat dokumen",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            onOpenInDocumentMenu = {
                                graph.pendingDocumentTabIndex.value = 0
                                graph.pendingExternalTab.value = AppTab.DOKUMEN
                                startActivity(
                                    Intent(this@ShareDownloadActivity, MainActivity::class.java).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                    }
                                )
                                finish()
                            },
                            onSaveToDownloads = { doc ->
                                scope.launch {
                                    val res = graph.docRepo.exportDocumentToDownloads(doc)
                                    Toast.makeText(
                                        this@ShareDownloadActivity,
                                        res.getOrElse { it.localizedMessage ?: "Gagal menyimpan ke Downloads" },
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onShareDocument = { doc ->
                                val shareIntent = graph.docRepo.buildShareIntent(doc)
                                if (shareIntent != null) {
                                    startActivity(Intent.createChooser(shareIntent, "Bagikan ${doc.title}"))
                                }
                            },
                            onDismiss = { finish() }
                        )
                    }
                }
            }
            return
        }

        // Standard URL download flow
        val targetUrl = sharedUrl.orEmpty()
        setContent {
            BunnyTLTheme {
                var isLoading by remember { mutableStateOf(true) }
                var linkInfo by remember { mutableStateOf<MediaLinkInfo?>(null) }

                LaunchedEffect(targetUrl) {
                    isLoading = true
                    val res = graph.extractorRepo.inspectLink(targetUrl)
                    isLoading = false
                    res.onSuccess { info ->
                        linkInfo = info
                    }.onFailure { err ->
                        Toast.makeText(
                            this@ShareDownloadActivity,
                            err.localizedMessage ?: "Gagal mengambil info link",
                            Toast.LENGTH_SHORT
                        ).show()
                        finish()
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { if (isLoading) finish() }
                        ),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    DownloadLinkSheet(
                        isLoading = isLoading,
                        info = linkInfo,
                        onDismiss = { finish() },
                        onStartDownload = { info, type, label, stream, size, lyrics ->
                            graph.extractorRepo.enqueueDownload(
                                info = info,
                                mediaType = type,
                                formatLabel = label,
                                streamUrl = stream,
                                sizeText = size,
                                fetchLyrics = lyrics
                            )
                            Toast.makeText(
                                this@ShareDownloadActivity,
                                "Mengunduh ${info.title.take(28)}...",
                                Toast.LENGTH_SHORT
                            ).show()
                            finish()
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    private fun extractUrlFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        val direct = intent.getStringExtra(EXTRA_SHARE_URL)
        if (!direct.isNullOrBlank() && direct.startsWith("http")) return direct
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val raw = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val match = Regex("""https?://\S+""").find(raw)?.value ?: raw.trim()
            if (match.startsWith("http")) return match
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun extractMediaUrisFromIntent(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val collected = linkedSetOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
                }
                if (single != null) collected.add(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                }
                list?.forEach { if (it != null) collected.add(it) }
            }
        }
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { collected.add(it) }
            }
        }
        return collected.toList()
    }

    companion object {
        const val EXTRA_SHARE_URL = "extra_share_url"
    }
}

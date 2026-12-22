package com.example

import android.content.Intent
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.data.BunnyServiceGraph
import com.example.model.MediaLinkInfo
import com.example.ui.components.DownloadLinkSheet
import com.example.ui.theme.BunnyTLTheme

/**
 * Transparent overlay Activity launched from Android Share sheet ("Unduh dengan BunnyTL")
 * or from the system floating bubble. Keeps the user inside their current app (YouTube/IG/FB)
 * while showing only the compact 1/4-screen download link popup.
 */
class ShareDownloadActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sharedUrl = extractUrlFromIntent(intent)
        if (sharedUrl.isNullOrBlank()) {
            Toast.makeText(this, "Link media tidak ditemukan", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val graph = BunnyServiceGraph.get(this)

        setContent {
            BunnyTLTheme {
                var isLoading by remember { mutableStateOf(true) }
                var linkInfo by remember { mutableStateOf<MediaLinkInfo?>(null) }

                LaunchedEffect(sharedUrl) {
                    isLoading = true
                    val res = graph.extractorRepo.inspectLink(sharedUrl)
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

    companion object {
        const val EXTRA_SHARE_URL = "extra_share_url"
    }
}

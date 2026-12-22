package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.model.SiteShortcut
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import java.io.ByteArrayInputStream

private val MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
private val DESKTOP_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private val AD_DOMAINS = listOf(
    "doubleclick.net",
    "googlesyndication.com",
    "googleadservices.com",
    "adservice.google",
    "ads.yahoo.com"
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    url: String,
    title: String,
    activeSite: SiteShortcut?,
    desktopMode: Boolean,
    adBlockEnabled: Boolean,
    detectedVideoUrl: String?,
    commandSeq: Int,
    lastCommand: String,
    showUrlBar: Boolean,
    onToggleUrlBar: (Boolean) -> Unit,
    onPageUpdated: (String, String) -> Unit,
    onVideoDetected: (String) -> Unit,
    onNavigateUrl: (String) -> Unit,
    onOpenCookiePopover: () -> Unit,
    onInspectDownload: () -> Unit,
    onBackHome: () -> Unit
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var urlInput by remember(url) { mutableStateOf(url) }
    var renderResetKey by remember { mutableIntStateOf(0) }
    var useSoftwareLayer by remember { mutableStateOf(false) }

    DisposableEffect(renderResetKey) {
        onDispose {
            webViewRef?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.onPause()
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    wv.removeAllViews()
                    wv.destroy()
                }
            }
            webViewRef = null
        }
    }

    LaunchedEffect(commandSeq) {
        if (commandSeq > 0) {
            when (lastCommand) {
                "RELOAD" -> webViewRef?.reload()
                "BACK" -> if (webViewRef?.canGoBack() == true) webViewRef?.goBack()
            }
        }
    }

    LaunchedEffect(url) {
        val current = webViewRef?.url
        if (webViewRef != null && current != url) {
            webViewRef?.loadUrl(url)
        }
    }

    LaunchedEffect(desktopMode) {
        webViewRef?.settings?.apply {
            userAgentString = if (desktopMode) DESKTOP_UA else MOBILE_UA
            useWideViewPort = true
            loadWithOverviewMode = desktopMode
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Sleek Compact Browser Top Bar (always accessible for URL, Cookie Switch, or Back)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BunnyBlack)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = {
                        if (webViewRef?.canGoBack() == true) webViewRef?.goBack()
                        else onBackHome()
                    },
                    modifier = Modifier.testTag("browser_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali", tint = BunnyWhite)
                }

                Surface(
                    onClick = { onToggleUrlBar(!showUrlBar) },
                    shape = RoundedCornerShape(18.dp),
                    color = BunnySurface,
                    border = BorderStroke(1.dp, BunnyBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title.ifBlank { url },
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (activeSite != null) {
                    IconButton(
                        onClick = onOpenCookiePopover,
                        modifier = Modifier.testTag("browser_cookie_button")
                    ) {
                        Icon(Icons.Outlined.Cookie, contentDescription = "Ganti Sesi Cookie", tint = BunnyWhite)
                    }
                }
            }

            AnimatedVisibility(visible = showUrlBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BunnyBlack)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = { Text("Masukkan URL atau cari di Google...") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            onNavigateUrl(urlInput)
                            onToggleUrlBar(false)
                        }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = BunnySurface,
                            unfocusedContainerColor = BunnySurface,
                            focusedBorderColor = BunnyBorderBright,
                            unfocusedBorderColor = BunnyBorder,
                            focusedTextColor = BunnyWhite,
                            unfocusedTextColor = BunnyWhite
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onToggleUrlBar(false) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Tutup bar URL", tint = BunnyTextSecondary)
                    }
                }
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    color = BunnyWhite,
                    trackColor = BunnySurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                )
            }

            // Embedded Chromium WebView (guarded against renderer crashes & missing rendernode)
            key(renderResetKey) {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            if (useSoftwareLayer) {
                                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                            }
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = true
                                setSupportMultipleWindows(false)
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                userAgentString = if (desktopMode) DESKTOP_UA else MOBILE_UA
                                useWideViewPort = true
                                loadWithOverviewMode = desktopMode
                            }

                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onVideoElementFound(src: String) {
                                        post { onVideoDetected(src) }
                                    }
                                },
                                "BunnyBridge"
                            )

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, newUrl: String?, favicon: Bitmap?) {
                                    if (!newUrl.isNullOrBlank()) {
                                        onPageUpdated(newUrl, view?.title.orEmpty())
                                    }
                                }

                                override fun onPageFinished(view: WebView?, newUrl: String?) {
                                    if (!newUrl.isNullOrBlank()) {
                                        onPageUpdated(newUrl, view?.title.orEmpty())
                                    }
                                    CookieManager.getInstance().flush()
                                    // Inject lightweight JS detector for HTML5 <video> streams
                                    view?.evaluateJavascript(
                                        """
                                        (function(){
                                          try {
                                            var vids = document.querySelectorAll('video');
                                            for (var i = 0; i < vids.length; i++) {
                                              var s = vids[i].currentSrc || vids[i].src;
                                              if (s && s.indexOf('http') === 0) {
                                                BunnyBridge.onVideoElementFound(s);
                                                break;
                                              }
                                            }
                                          } catch(e) {}
                                        })();
                                        """.trimIndent(),
                                        null
                                    )
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    if (adBlockEnabled && AD_DOMAINS.any { reqUrl.contains(it, ignoreCase = true) }) {
                                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                    }
                                    if (reqUrl.contains(".mp4", true) || reqUrl.contains(".m3u8", true)) {
                                        post { onVideoDetected(reqUrl) }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    Log.w("BunnyBrowser", "WebView renderer gone didCrash=${detail?.didCrash()}")
                                    view?.post {
                                        runCatching {
                                            (view.parent as? ViewGroup)?.removeView(view)
                                            view.destroy()
                                        }
                                        webViewRef = null
                                        useSoftwareLayer = true
                                        renderResetKey++
                                    }
                                    return true
                                }
                            }

                            loadUrl(url)
                            webViewRef = this
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Top Floating Pill: "Video terdeteksi. Tekan Unduh" (00:39 in Video 2!)
        AnimatedVisibility(
            visible = !detectedVideoUrl.isNullOrBlank(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 56.dp)
        ) {
            Surface(
                onClick = onInspectDownload,
                shape = RoundedCornerShape(24.dp),
                color = Color(0xF204060B),
                border = BorderStroke(1.dp, BunnyBorderBright),
                shadowElevation = 10.dp,
                modifier = Modifier.testTag("browser_video_detected_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.syrion_logo),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Video terdeteksi. Tekan Unduh",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyWhite
                    )
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        tint = BunnyWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

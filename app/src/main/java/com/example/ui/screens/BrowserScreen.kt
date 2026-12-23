package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Message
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.model.BrowserTab
import com.example.model.SiteShortcut
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyGreenReady
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent
import org.json.JSONTokener
import java.io.ByteArrayInputStream

private const val FALLBACK_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
private const val FALLBACK_CHROME_VERSION = "134.0.0.0"

private fun resolveUserAgent(context: android.content.Context, desktopMode: Boolean): String {
    val defaultUa = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull().orEmpty()
    val chromeVer = Regex("""Chrome/([0-9.]+)""").find(defaultUa)?.groupValues?.getOrNull(1)
        ?: FALLBACK_CHROME_VERSION
    if (desktopMode) {
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVer Safari/537.36"
    }
    if (defaultUa.isBlank()) return FALLBACK_MOBILE_UA
    // Keep exact Chromium build for Cloudflare Turnstile/Sec-CH-UA parity while removing WebView "; wv" token for Google OAuth
    return defaultUa
        .replace("; wv)", ")")
        .replace(Regex("""Version/[0-9.]+\s*"""), "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()
}

private val AD_DOMAINS = listOf(
    "doubleclick.net",
    "googlesyndication.com",
    "googleadservices.com",
    "adservice.google",
    "ads.yahoo.com"
)

private val AUTH_ALLOWLIST_HOSTS = listOf(
    "accounts.google.com",
    "apis.google.com",
    "ssl.gstatic.com",
    "www.gstatic.com",
    "gstatic.com",
    "googleusercontent.com",
    "challenges.cloudflare.com",
    "cloudflare.com",
    "auth0.com",
    "openai.com",
    "chatgpt.com",
    "claude.ai",
    "anthropic.com",
    "hcaptcha.com",
    "recaptcha.net",
    "arkoselabs.com",
    "funcaptcha.com",
    "stripe.com",
    "appleid.apple.com",
    "login.microsoftonline.com",
    "pinterest.com"
)

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    tabs: List<BrowserTab>,
    activeTabId: String,
    url: String,
    title: String,
    activeSite: SiteShortcut?,
    desktopMode: Boolean,
    adBlockEnabled: Boolean,
    detectedVideoUrl: String?,
    navigationSeq: Int = 0,
    commandSeq: Int,
    lastCommand: String,
    showUrlBar: Boolean,
    onToggleUrlBar: (Boolean) -> Unit,
    onPageUpdated: (String, String) -> Unit,
    onPopupPageUpdated: (String) -> Unit = {},
    onVideoDetected: (String) -> Unit,
    onNavigateUrl: (String) -> Unit,
    onSelectTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onCloseTab: (String) -> Unit,
    onOpenCookiePopover: () -> Unit,
    onInspectDownload: () -> Unit,
    onAskAiAboutPage: (title: String, url: String, snippet: String, autoPrompt: String?) -> Unit,
    onBackHome: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var urlInput by remember(url, activeTabId) { mutableStateOf(url) }
    var renderResetKey by remember { mutableIntStateOf(0) }
    var useSoftwareLayer by remember { mutableStateOf(false) }
    var lastLoadedNavSeq by remember(activeTabId, renderResetKey) { mutableIntStateOf(navigationSeq) }
    var popupWebView by remember { mutableStateOf<WebView?>(null) }

    var showAiPageSheet by remember { mutableStateOf(false) }
    var extractedPageSnippet by remember { mutableStateOf("") }

    val closePopupWebView: () -> Unit = {
        CookieManager.getInstance().flush()
        popupWebView?.let { p ->
            runCatching {
                p.stopLoading()
                (p.parent as? ViewGroup)?.removeView(p)
                p.destroy()
            }
        }
        popupWebView = null
    }

    DisposableEffect(activeTabId, renderResetKey) {
        onDispose {
            closePopupWebView()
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
                "RELOAD" -> {
                    CookieManager.getInstance().flush()
                    webViewRef?.reload()
                }
                "RESET_SESSION" -> {
                    CookieManager.getInstance().flush()
                    webViewRef?.let { wv ->
                        wv.clearCache(true)
                        lastLoadedNavSeq = navigationSeq
                        wv.loadUrl(url)
                    }
                }
                "BACK" -> if (webViewRef?.canGoBack() == true) webViewRef?.goBack()
                "OPEN_AI_SHEET" -> {
                    val wv = webViewRef
                    if (wv != null) {
                        wv.evaluateJavascript(
                            "(function(){return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 3500) : '';})();"
                        ) { raw ->
                            extractedPageSnippet = decodeJsString(raw)
                            showAiPageSheet = true
                        }
                    } else {
                        extractedPageSnippet = ""
                        showAiPageSheet = true
                    }
                }
            }
        }
    }

    LaunchedEffect(navigationSeq, activeTabId) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (navigationSeq != lastLoadedNavSeq) {
            lastLoadedNavSeq = navigationSeq
            if (lastCommand == "RESET_SESSION") {
                wv.clearCache(true)
            }
            wv.loadUrl(url)
        }
    }

    LaunchedEffect(desktopMode) {
        webViewRef?.settings?.apply {
            userAgentString = resolveUserAgent(context, desktopMode)
            useWideViewPort = true
            loadWithOverviewMode = desktopMode
        }
    }

    val openAiPageSheet: () -> Unit = {
        val wv = webViewRef
        if (wv != null) {
            wv.evaluateJavascript(
                "(function(){return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 3500) : '';})();"
            ) { raw ->
                extractedPageSnippet = decodeJsString(raw)
                showAiPageSheet = true
            }
        } else {
            extractedPageSnippet = ""
            showAiPageSheet = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact Browser Top Bar (Back, URL pill, AI Page Action, Cookie Switch)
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
                        .height(48.dp)
                        .testTag("browser_url_pill")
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

                IconButton(
                    onClick = openAiPageSheet,
                    modifier = Modifier.testTag("browser_ai_page_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = "Aksi AI Halaman",
                        tint = SyrionElectricBlue
                    )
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

            // Multi-Tab Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BunnyBlack)
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 10.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        val isActive = tab.id == activeTabId
                        Surface(
                            onClick = { onSelectTab(tab.id) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActive) BunnySurfaceElevated else BunnySurface,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isActive) BunnyBorderBright else BunnyBorder
                            ),
                            modifier = Modifier
                                .height(36.dp)
                                .widthIn(min = 90.dp, max = 164.dp)
                                .testTag("browser_tab_${tab.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (isActive) BunnyGreenReady else BunnyTextSecondary.copy(alpha = 0.5f))
                                )
                                Text(
                                    text = tab.title.ifBlank { "Tab" },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isActive) BunnyWhite else BunnyTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable { onCloseTab(tab.id) }
                                        .testTag("browser_close_tab_${tab.id}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Tutup tab ${tab.title}",
                                        tint = BunnyTextSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onNewTab,
                    modifier = Modifier.testTag("browser_new_tab_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "Tab Baru",
                        tint = BunnyWhite
                    )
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

            // Embedded Chromium WebView keyed per activeTabId so multi-tab isolation stays clean
            key(activeTabId, renderResetKey) {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            setBackgroundColor(android.graphics.Color.WHITE)
                            if (useSoftwareLayer) {
                                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                            }
                            configureAuthWebView(
                                webView = this,
                                desktopMode = desktopMode
                            )

                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onVideoElementFound(src: String) {
                                        post { onVideoDetected(src) }
                                    }
                                },
                                "BunnyBridge"
                            )

                            lateinit var attachPopupHandlers: (WebView) -> Unit
                            attachPopupHandlers = { targetPopup ->
                                targetPopup.webChromeClient = object : WebChromeClient() {
                                    override fun onCloseWindow(window: WebView?) {
                                        post {
                                            CookieManager.getInstance().flush()
                                            val parentUrlBeforeClose = webViewRef?.url.orEmpty()
                                            closePopupWebView()
                                            val wv = webViewRef ?: return@post
                                            wv.postDelayed({
                                                val current = wv.url.orEmpty().lowercase()
                                                if (current == parentUrlBeforeClose.lowercase() &&
                                                    (current.contains("/login") ||
                                                        current.contains("/signin") ||
                                                        current.contains("/auth") ||
                                                        current.contains("/oauth"))
                                                ) {
                                                    CookieManager.getInstance().flush()
                                                    val resetTarget = activeSite?.url ?: wv.url
                                                    if (!resetTarget.isNullOrBlank()) {
                                                        wv.loadUrl(resetTarget)
                                                    } else {
                                                        wv.reload()
                                                    }
                                                }
                                            }, 450L)
                                        }
                                    }

                                    override fun onCreateWindow(
                                        view: WebView?,
                                        isDialog: Boolean,
                                        isUserGesture: Boolean,
                                        resultMsg: Message?
                                    ): Boolean {
                                        val child = WebView(context).apply {
                                            setBackgroundColor(android.graphics.Color.WHITE)
                                            configureAuthWebView(this, desktopMode)
                                        }
                                        closePopupWebView()
                                        attachPopupHandlers(child)
                                        popupWebView = child
                                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                        transport.webView = child
                                        resultMsg.sendToTarget()
                                        return true
                                    }
                                }
                                targetPopup.webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        CookieManager.getInstance().flush()
                                        return handleSpecialAuthUrl(context, view, request?.url?.toString().orEmpty())
                                    }

                                    override fun onPageStarted(view: WebView?, newUrl: String?, favicon: Bitmap?) {
                                        CookieManager.getInstance().flush()
                                        if (!newUrl.isNullOrBlank()) {
                                            onPopupPageUpdated(newUrl)
                                        }
                                    }

                                    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                        CookieManager.getInstance().flush()
                                        if (!url.isNullOrBlank()) {
                                            onPopupPageUpdated(url)
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, newUrl: String?) {
                                        CookieManager.getInstance().flush()
                                        if (!newUrl.isNullOrBlank()) {
                                            onPopupPageUpdated(newUrl)
                                            // If an OAuth popup lands directly on the main site home without calling window.close()
                                            val siteDomain = activeSite?.domain
                                            val lower = newUrl.lowercase()
                                            if (siteDomain != null &&
                                                lower.contains(siteDomain, ignoreCase = true) &&
                                                !lower.contains("/api/auth") &&
                                                !lower.contains("/oauth") &&
                                                !lower.contains("/login") &&
                                                !lower.contains("/signin") &&
                                                !lower.contains("/callback") &&
                                                !lower.contains("accounts.google.com")
                                            ) {
                                                view?.postDelayed({
                                                    if (popupWebView == targetPopup) {
                                                        CookieManager.getInstance().flush()
                                                        closePopupWebView()
                                                        webViewRef?.loadUrl(newUrl)
                                                    }
                                                }, 400L)
                                            }
                                        }
                                    }

                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): WebResourceResponse? {
                                        val reqUrl = request?.url?.toString().orEmpty()
                                        val isAuthPath = AUTH_ALLOWLIST_HOSTS.any { reqUrl.contains(it, ignoreCase = true) }
                                        if (adBlockEnabled && !isAuthPath && AD_DOMAINS.any { reqUrl.contains(it, ignoreCase = true) }) {
                                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                        }
                                        return super.shouldInterceptRequest(view, request)
                                    }
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?
                                ): Boolean {
                                    val popup = WebView(context).apply {
                                        setBackgroundColor(android.graphics.Color.WHITE)
                                        configureAuthWebView(this, desktopMode)
                                    }
                                    closePopupWebView()
                                    attachPopupHandlers(popup)
                                    popupWebView = popup
                                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                    transport.webView = popup
                                    resultMsg.sendToTarget()
                                    return true
                                }

                                override fun onCloseWindow(window: WebView?) {
                                    closePopupWebView()
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    CookieManager.getInstance().flush()
                                    return handleSpecialAuthUrl(context, view, request?.url?.toString().orEmpty())
                                }

                                override fun onPageStarted(view: WebView?, newUrl: String?, favicon: Bitmap?) {
                                    CookieManager.getInstance().flush()
                                    if (!newUrl.isNullOrBlank()) {
                                        onPageUpdated(newUrl, view?.title.orEmpty())
                                    }
                                }

                                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                    CookieManager.getInstance().flush()
                                    if (!url.isNullOrBlank()) {
                                        onPageUpdated(url, view?.title.orEmpty())
                                    }
                                }

                                override fun onPageFinished(view: WebView?, newUrl: String?) {
                                    CookieManager.getInstance().flush()
                                    if (!newUrl.isNullOrBlank()) {
                                        onPageUpdated(newUrl, view?.title.orEmpty())
                                    }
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
                                    val isAuthPath = AUTH_ALLOWLIST_HOSTS.any { reqUrl.contains(it, ignoreCase = true) }
                                    if (adBlockEnabled && !isAuthPath && AD_DOMAINS.any { reqUrl.contains(it, ignoreCase = true) }) {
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
                                    val crashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        detail?.didCrash()
                                    } else {
                                        null
                                    }
                                    Log.w("BunnyBrowser", "WebView renderer gone didCrash=$crashed")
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

                            lastLoadedNavSeq = navigationSeq
                            loadUrl(url)
                            webViewRef = this
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Top Floating Pill: "Video terdeteksi. Tekan Unduh"
        AnimatedVisibility(
            visible = !detectedVideoUrl.isNullOrBlank(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 100.dp)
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

    if (showAiPageSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAiPageSheet = false },
            sheetState = sheetState,
            containerColor = BunnySurface,
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            dragHandle = null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 20.dp)
                    .testTag("browser_ai_page_sheet"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(SyrionMidnightAccent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = SyrionElectricBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Asisten AI Halaman",
                            style = MaterialTheme.typography.titleMedium,
                            color = BunnyWhite
                        )
                        Text(
                            text = title.ifBlank { url },
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                AiPageActionRow(
                    icon = Icons.Outlined.Summarize,
                    title = "Ringkas Halaman Ini",
                    subtitle = "Buat ringkasan singkat dan poin penting dari halaman aktif",
                    testTag = "ai_action_summarize",
                    onClick = {
                        showAiPageSheet = false
                        onAskAiAboutPage(
                            title,
                            url,
                            extractedPageSnippet,
                            "Tolong ringkas isi halaman web ini secara jelas dalam poin-poin utama."
                        )
                    }
                )

                AiPageActionRow(
                    icon = Icons.Outlined.MusicNote,
                    title = "Pilihkan Lagu Sesuai Halaman",
                    subtitle = "Minta AI pilih lagu yang cocok & langsung putar ke Music Library",
                    testTag = "ai_action_pick_songs",
                    onClick = {
                        showAiPageSheet = false
                        onAskAiAboutPage(
                            title,
                            url,
                            extractedPageSnippet,
                            "Berdasarkan halaman ini, pilihkan 4 lagu yang paling cocok atau relevan supaya bisa langsung aku putar dan simpan ke Music Library."
                        )
                    }
                )

                AiPageActionRow(
                    icon = Icons.Outlined.ChatBubbleOutline,
                    title = "Tanya AI tentang Halaman",
                    subtitle = "Sematkan konteks halaman ini ke Chat AI untuk tanya bebas",
                    testTag = "ai_action_ask_custom",
                    onClick = {
                        showAiPageSheet = false
                        onAskAiAboutPage(title, url, extractedPageSnippet, null)
                    }
                )

                AiPageActionRow(
                    icon = Icons.Outlined.Download,
                    title = "Periksa Link Media / Unduh",
                    subtitle = "Deteksi video atau audio dari halaman ini untuk diunduh",
                    testTag = "ai_action_inspect_download",
                    onClick = {
                        showAiPageSheet = false
                        onInspectDownload()
                    }
                )

                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }

    popupWebView?.let { activePopup ->
        Dialog(
            onDismissRequest = closePopupWebView,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BunnyBlack,
                border = BorderStroke(1.dp, BunnyBorderBright),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 22.dp)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BunnySurface)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Masuk / Verifikasi Akun",
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyWhite
                        )
                        IconButton(onClick = closePopupWebView) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup jendela login", tint = BunnyWhite)
                        }
                    }
                    key(activePopup) {
                        AndroidView(
                            factory = { activePopup },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiPageActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = BunnySurfaceElevated,
        border = BorderStroke(1.dp, BunnyBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = BunnyWhite,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = BunnyWhite
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = BunnyTextSecondary
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureAuthWebView(webView: WebView, desktopMode: Boolean) {
    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(true)
    cm.setAcceptThirdPartyCookies(webView, true)
    webView.isFocusable = true
    webView.isFocusableInTouchMode = true
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        allowContentAccess = true
        allowFileAccess = true
        loadsImagesAutomatically = true
        mediaPlaybackRequiresUserGesture = true
        javaScriptCanOpenWindowsAutomatically = true
        setSupportMultipleWindows(true)
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        userAgentString = resolveUserAgent(webView.context, desktopMode)
        useWideViewPort = true
        loadWithOverviewMode = desktopMode
    }
}

private fun handleSpecialAuthUrl(
    context: android.content.Context,
    view: WebView?,
    rawUrl: String
): Boolean {
    if (rawUrl.isBlank()) return false
    val lower = rawUrl.lowercase()
    if (lower.startsWith("http://") ||
        lower.startsWith("https://") ||
        lower.startsWith("about:") ||
        lower.startsWith("javascript:") ||
        lower.startsWith("data:") ||
        lower.startsWith("blob:")
    ) {
        return false
    }
    if (lower.startsWith("intent://")) {
        runCatching {
            val intent = Intent.parseUri(rawUrl, Intent.URI_INTENT_SCHEME)
            val fallback = intent.getStringExtra("browser_fallback_url")
            if (!fallback.isNullOrBlank()) {
                view?.loadUrl(fallback)
                return true
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        }
        return true
    }
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) != null) {
            context.startActivity(intent)
        }
    }
    return true
}

private fun decodeJsString(raw: String?): String {
    if (raw.isNullOrBlank() || raw == "null") return ""
    return runCatching {
        val parsed = JSONTokener(raw).nextValue()
        (parsed as? String).orEmpty().trim()
    }.getOrDefault("")
}

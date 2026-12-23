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
import android.webkit.ServiceWorkerController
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.browser.WebViewRuntimeGuard
import com.example.model.BrowserTab
import com.example.model.SiteShortcut
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.SyrionBlueGlow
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
    onAccountIdentityDetected: (pageUrl: String, identifier: String, fullName: String, fromTypedHint: Boolean) -> Unit = { _, _, _, _ -> },
    onVideoDetected: (String) -> Unit,
    onNavigateUrl: (String) -> Unit,
    onSelectTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onCloseTab: (String) -> Unit,
    onOpenCookiePopover: () -> Unit,
    onInspectDownload: () -> Unit,
    onAskAiAboutPage: (title: String, url: String, snippet: String, autoPrompt: String?) -> Unit,
    onOpenInChromeTab: (String) -> Unit = {},
    onBackHome: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var hostFrameRef by remember { mutableStateOf<android.widget.FrameLayout?>(null) }
    val tabWebViews = remember { mutableMapOf<String, WebView>() }
    var loadProgress by remember { mutableIntStateOf(0) }
    var urlInput by remember(url, activeTabId) { mutableStateOf(url) }
    var renderResetKey by remember { mutableIntStateOf(0) }
    var useSoftwareLayer by remember { mutableStateOf(WebViewRuntimeGuard.shouldUseSoftwareLayer()) }
    val tabCrashTimestamps = remember { mutableMapOf<String, MutableList<Long>>() }
    var crashedTabIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var lastLoadedNavSeq by remember { mutableIntStateOf(navigationSeq) }
    var popupWebView by remember { mutableStateOf<WebView?>(null) }

    val latestActiveTabId by androidx.compose.runtime.rememberUpdatedState(activeTabId)
    val latestActiveSite by androidx.compose.runtime.rememberUpdatedState(activeSite)
    val latestDesktopMode by androidx.compose.runtime.rememberUpdatedState(desktopMode)
    val latestAdBlockEnabled by androidx.compose.runtime.rememberUpdatedState(adBlockEnabled)
    val latestOnPageUpdated by androidx.compose.runtime.rememberUpdatedState(onPageUpdated)
    val latestOnPopupPageUpdated by androidx.compose.runtime.rememberUpdatedState(onPopupPageUpdated)
    val latestOnAccountIdentityDetected by androidx.compose.runtime.rememberUpdatedState(onAccountIdentityDetected)
    val latestOnVideoDetected by androidx.compose.runtime.rememberUpdatedState(onVideoDetected)

    var showAiPageSheet by remember { mutableStateOf(false) }
    var extractedPageSnippet by remember { mutableStateOf("") }

    val closePopupWebView: () -> Unit = {
        runCatching { CookieManager.getInstance().flush() }
        val activePopup = popupWebView
        popupWebView = null
        WebViewRuntimeGuard.destroyWebViewSafely(activePopup)
    }

    DisposableEffect(Unit) {
        onDispose {
            closePopupWebView()
            tabWebViews.values.forEach { wv ->
                WebViewRuntimeGuard.destroyWebViewSafely(wv)
            }
            tabWebViews.clear()
            webViewRef = null
            hostFrameRef = null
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
        if (navigationSeq != lastLoadedNavSeq && activeTabId in crashedTabIds) {
            crashedTabIds = crashedTabIds - activeTabId
            tabCrashTimestamps.remove(activeTabId)
            renderResetKey++
        }
        val wv = tabWebViews[activeTabId] ?: return@LaunchedEffect
        if (navigationSeq != lastLoadedNavSeq) {
            lastLoadedNavSeq = navigationSeq
            if (lastCommand == "RESET_SESSION") {
                wv.clearCache(true)
            }
            wv.loadUrl(url)
        }
    }

    LaunchedEffect(desktopMode) {
        val ua = resolveUserAgent(context, desktopMode)
        tabWebViews.values.forEach { wv ->
            wv.settings.apply {
                userAgentString = ua
                useWideViewPort = true
                loadWithOverviewMode = desktopMode
            }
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

                IconButton(
                    onClick = { onOpenInChromeTab(webViewRef?.url?.takeIf { it.startsWith("http") } ?: url) },
                    modifier = Modifier.testTag("browser_open_chrome_tab_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInBrowser,
                        contentDescription = "Buka di Chrome atau Brave",
                        tint = BunnyWhite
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
                                        .background(if (isActive) SyrionBlueGlow else BunnyTextSecondary.copy(alpha = 0.5f))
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

            fun createWebViewForTab(tabId: String, initialUrl: String): WebView {
                val forceSoftware = useSoftwareLayer || WebViewRuntimeGuard.shouldUseSoftwareLayer()
                return WebView(context).apply {
                    layoutParams = android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.WHITE)
                    WebViewRuntimeGuard.configureSafeRendering(this, forceSoftware = forceSoftware)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                    }
                    configureAuthWebView(
                        webView = this,
                        desktopMode = latestDesktopMode
                    )

                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun onVideoElementFound(src: String) {
                                post {
                                    if (tabId == latestActiveTabId) {
                                        latestOnVideoDetected(src)
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onAccountIdentityDetected(identifier: String, displayName: String, pageUrl: String) {
                                post {
                                    latestOnAccountIdentityDetected(pageUrl, identifier, displayName, false)
                                }
                            }

                            @JavascriptInterface
                            fun onAccountHintTyped(identifier: String, pageUrl: String) {
                                post {
                                    latestOnAccountIdentityDetected(pageUrl, identifier, "", true)
                                }
                            }
                        },
                        "BunnyBridge"
                    )

                    lateinit var attachPopupHandlers: (WebView) -> Unit
                    attachPopupHandlers = { targetPopup ->
                        targetPopup.addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onAccountIdentityDetected(identifier: String, displayName: String, pageUrl: String) {
                                    targetPopup.post {
                                        latestOnAccountIdentityDetected(pageUrl, identifier, displayName, false)
                                    }
                                }

                                @JavascriptInterface
                                fun onAccountHintTyped(identifier: String, pageUrl: String) {
                                    targetPopup.post {
                                        latestOnAccountIdentityDetected(pageUrl, identifier, "", true)
                                    }
                                }
                            },
                            "BunnyBridge"
                        )
                        targetPopup.webChromeClient = object : WebChromeClient() {
                            override fun onCloseWindow(window: WebView?) {
                                post {
                                    CookieManager.getInstance().flush()
                                    val parentUrlBeforeClose = webViewRef?.url.orEmpty()
                                    closePopupWebView()
                                    val wv = webViewRef ?: return@post
                                    wv.onResume()
                                    wv.requestLayout()
                                    wv.invalidate()
                                    wv.postDelayed({
                                        val current = wv.url.orEmpty().lowercase()
                                        if (current == parentUrlBeforeClose.lowercase() &&
                                            (current.contains("/login") ||
                                                current.contains("/signin") ||
                                                current.contains("/auth") ||
                                                current.contains("/oauth"))
                                        ) {
                                            CookieManager.getInstance().flush()
                                            val resetTarget = latestActiveSite?.url ?: wv.url
                                            if (!resetTarget.isNullOrBlank()) {
                                                wv.loadUrl(resetTarget)
                                            } else {
                                                wv.reload()
                                            }
                                        }
                                    }, 350L)
                                }
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                val child = WebView(context).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    setBackgroundColor(android.graphics.Color.WHITE)
                                    WebViewRuntimeGuard.configureSafeRendering(
                                        this,
                                        forceSoftware = useSoftwareLayer || WebViewRuntimeGuard.shouldUseSoftwareLayer()
                                    )
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                                    }
                                    configureAuthWebView(this, latestDesktopMode)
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
                                    latestOnPopupPageUpdated(newUrl)
                                }
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                CookieManager.getInstance().flush()
                                if (!url.isNullOrBlank()) {
                                    latestOnPopupPageUpdated(url)
                                }
                            }

                            override fun onPageFinished(view: WebView?, newUrl: String?) {
                                CookieManager.getInstance().flush()
                                if (!newUrl.isNullOrBlank()) {
                                    latestOnPopupPageUpdated(newUrl)
                                    view?.evaluateJavascript(ACCOUNT_IDENTITY_PROBE_JS, null)
                                    val siteDomain = latestActiveSite?.domain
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
                                                val wv = webViewRef
                                                if (wv != null) {
                                                    wv.onResume()
                                                    wv.requestLayout()
                                                    wv.invalidate()
                                                    if (wv.url != newUrl) {
                                                        wv.loadUrl(newUrl)
                                                    }
                                                }
                                            }
                                        }, 250L)
                                    }
                                }
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                val isAuthPath = AUTH_ALLOWLIST_HOSTS.any { reqUrl.contains(it, ignoreCase = true) }
                                if (latestAdBlockEnabled && !isAuthPath && AD_DOMAINS.any { reqUrl.contains(it, ignoreCase = true) }) {
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                WebViewRuntimeGuard.markRendererCrashed()
                                useSoftwareLayer = true
                                closePopupWebView()
                                return true
                            }
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            if (tabId == latestActiveTabId) {
                                loadProgress = newProgress
                            }
                        }

                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: Message?
                        ): Boolean {
                            val popup = WebView(context).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setBackgroundColor(android.graphics.Color.WHITE)
                                WebViewRuntimeGuard.configureSafeRendering(
                                    this,
                                    forceSoftware = useSoftwareLayer || WebViewRuntimeGuard.shouldUseSoftwareLayer()
                                )
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                                }
                                configureAuthWebView(this, latestDesktopMode)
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
                            if (tabId == latestActiveTabId && !newUrl.isNullOrBlank()) {
                                latestOnPageUpdated(newUrl, view?.title.orEmpty())
                            }
                        }

                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                            CookieManager.getInstance().flush()
                            if (tabId == latestActiveTabId && !url.isNullOrBlank()) {
                                latestOnPageUpdated(url, view?.title.orEmpty())
                            }
                        }

                        override fun onPageFinished(view: WebView?, newUrl: String?) {
                            CookieManager.getInstance().flush()
                            if (tabId == latestActiveTabId && !newUrl.isNullOrBlank()) {
                                latestOnPageUpdated(newUrl, view?.title.orEmpty())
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
                            view?.evaluateJavascript(ACCOUNT_IDENTITY_PROBE_JS, null)
                            view?.postDelayed({
                                if (webViewRef == view) {
                                    view.evaluateJavascript(ACCOUNT_IDENTITY_PROBE_JS, null)
                                }
                            }, 1600L)
                            if (newUrl?.contains("claude.ai", ignoreCase = true) == true &&
                                !newUrl.contains("/login", ignoreCase = true)
                            ) {
                                view?.postDelayed({
                                    if (webViewRef == view && view.url?.contains("claude.ai", ignoreCase = true) == true) {
                                        view.evaluateJavascript(
                                            """
                                            (function(){
                                              try {
                                                var b = document.body;
                                                var txt = (b && b.innerText) ? b.innerText.trim().length : 0;
                                                var interactive = document.querySelectorAll('button,textarea,input,[contenteditable],main,form').length;
                                                if (txt === 0 && interactive === 0 && !sessionStorage.getItem('__syrion_claude_recover')) {
                                                  sessionStorage.setItem('__syrion_claude_recover', '1');
                                                  return 'BLANK';
                                                }
                                                return 'OK';
                                              } catch(e) { return 'ERR'; }
                                            })();
                                            """.trimIndent()
                                        ) { res ->
                                            if (decodeJsString(res) == "BLANK") {
                                                CookieManager.getInstance().flush()
                                                view.requestLayout()
                                                view.invalidate()
                                                view.loadUrl(newUrl)
                                            }
                                        }
                                    }
                                }, 2400L)
                            }
                        }

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val reqUrl = request?.url?.toString().orEmpty()
                            val isAuthPath = AUTH_ALLOWLIST_HOSTS.any { reqUrl.contains(it, ignoreCase = true) }
                            if (latestAdBlockEnabled && !isAuthPath && AD_DOMAINS.any { reqUrl.contains(it, ignoreCase = true) }) {
                                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                            }
                            if (tabId == latestActiveTabId && (reqUrl.contains(".mp4", true) || reqUrl.contains(".m3u8", true))) {
                                post { latestOnVideoDetected(reqUrl) }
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
                            Log.w("BunnyBrowser", "WebView renderer gone tab=$tabId didCrash=$crashed")
                            WebViewRuntimeGuard.markRendererCrashed()
                            useSoftwareLayer = true

                            if (tabWebViews[tabId] === view) {
                                tabWebViews.remove(tabId)
                            }
                            if (webViewRef === view) {
                                webViewRef = null
                            }
                            WebViewRuntimeGuard.destroyWebViewSafely(view)

                            val now = System.currentTimeMillis()
                            val history = tabCrashTimestamps.getOrPut(tabId) { mutableListOf() }
                            history.removeAll { now - it > 15_000L }
                            history.add(now)
                            if (history.size >= 2) {
                                crashedTabIds = crashedTabIds + tabId
                            } else {
                                renderResetKey++
                            }
                            return true
                        }
                    }

                    runCatching { CookieManager.getInstance().flush() }
                    loadUrl(initialUrl)
                }
            }

            // Persistent multi-tab WebView container: keeps each tab's Chromium surface alive so tab switches never go black
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                AndroidView(
                    factory = { ctx ->
                        android.widget.FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(android.graphics.Color.BLACK)
                            hostFrameRef = this
                        }
                    },
                    update = { container ->
                        hostFrameRef = container
                        @Suppress("UNUSED_VARIABLE")
                        val resetSeq = renderResetKey
                        val activeCrashed = activeTabId in crashedTabIds

                        val validIds = tabs.map { it.id }.toSet()
                        val removedIds = tabWebViews.keys.filterNot { it in validIds }
                        removedIds.forEach { oldId ->
                            tabCrashTimestamps.remove(oldId)
                            tabWebViews.remove(oldId)?.let { oldWv ->
                                WebViewRuntimeGuard.destroyWebViewSafely(oldWv)
                            }
                        }

                        if (activeCrashed) {
                            tabWebViews.values.forEach { wv ->
                                if (wv.visibility != View.INVISIBLE) {
                                    wv.visibility = View.INVISIBLE
                                }
                                runCatching { wv.onPause() }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    runCatching { wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true) }
                                }
                            }
                            webViewRef = null
                            loadProgress = 100
                            return@AndroidView
                        }

                        val activeTab = tabs.firstOrNull { it.id == activeTabId }
                        val targetUrl = activeTab?.url ?: url
                        var activeWv = tabWebViews[activeTabId]
                        if (activeWv == null) {
                            lastLoadedNavSeq = navigationSeq
                            activeWv = createWebViewForTab(activeTabId, targetUrl)
                            tabWebViews[activeTabId] = activeWv
                            container.addView(activeWv)
                        } else if (activeWv.parent !== container) {
                            (activeWv.parent as? ViewGroup)?.removeView(activeWv)
                            container.addView(activeWv)
                        }

                        tabWebViews.forEach { (id, wv) ->
                            if (id == activeTabId) {
                                if (wv.visibility != View.VISIBLE) {
                                    wv.visibility = View.VISIBLE
                                }
                            } else {
                                if (wv.visibility != View.INVISIBLE) {
                                    wv.visibility = View.INVISIBLE
                                }
                                runCatching { wv.onPause() }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    runCatching { wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true) }
                                }
                            }
                        }

                        activeWv.bringToFront()
                        activeWv.onResume()
                        activeWv.resumeTimers()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            runCatching { activeWv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true) }
                        }
                        activeWv.requestLayout()
                        activeWv.invalidate()
                        webViewRef = activeWv
                        loadProgress = activeWv.progress.takeIf { it in 1..99 } ?: 100
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (activeTabId in crashedTabIds) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(BunnyBlack)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = BunnySurface,
                            border = BorderStroke(1.dp, BunnyBorderBright),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = SyrionElectricBlue,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = "Renderer WebView berhenti",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = BunnyWhite,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Halaman ini mengalami gangguan grafis di perangkat/emulator. Muat ulang dalam mode kompatibilitas atau buka di Chrome.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BunnyTextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            useSoftwareLayer = true
                                            WebViewRuntimeGuard.markRendererCrashed()
                                            tabCrashTimestamps.remove(activeTabId)
                                            crashedTabIds = crashedTabIds - activeTabId
                                            renderResetKey++
                                        },
                                        border = BorderStroke(1.dp, BunnyBorderBright),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("browser_renderer_reload_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = null,
                                            tint = BunnyWhite,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Muat Ulang", color = BunnyWhite)
                                    }
                                    Button(
                                        onClick = { onOpenInChromeTab(url) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SyrionElectricBlue,
                                            contentColor = BunnyWhite
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("browser_renderer_chrome_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.OpenInBrowser,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Buka Chrome")
                                    }
                                }
                            }
                        }
                    }
                }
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
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        runCatching {
            ServiceWorkerController.getInstance().serviceWorkerWebSettings.apply {
                allowContentAccess = true
                allowFileAccess = true
                blockNetworkLoads = false
                cacheMode = WebSettings.LOAD_DEFAULT
            }
        }
    }
    webView.isFocusable = true
    webView.isFocusableInTouchMode = true
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        @Suppress("DEPRECATION")
        databaseEnabled = true
        allowContentAccess = true
        allowFileAccess = true
        loadsImagesAutomatically = true
        cacheMode = WebSettings.LOAD_DEFAULT
        mediaPlaybackRequiresUserGesture = true
        javaScriptCanOpenWindowsAutomatically = true
        setSupportMultipleWindows(true)
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        userAgentString = resolveUserAgent(webView.context, desktopMode)
        useWideViewPort = true
        loadWithOverviewMode = desktopMode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            forceDark = WebSettings.FORCE_DARK_OFF
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isAlgorithmicDarkeningAllowed = false
        }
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

private val ACCOUNT_IDENTITY_PROBE_JS = """
    (function(){
      try {
        if (typeof BunnyBridge === 'undefined') return;
        var emailRe = /[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,24}/;
        var reported = false;
        function isUsefulEmail(val) {
          if (!val || typeof val !== 'string') return false;
          var m = val.match(emailRe);
          if (!m) return false;
          var e = m[0].toLowerCase();
          if (/^(noreply|no-reply|donotreply|support|help|privacy|legal|security|abuse|admin)@/.test(e)) return false;
          if (/@(example\.com|example\.org|test\.com|sentry\.io|ingest\.sentry\.io|localhost)$/.test(e)) return false;
          return true;
        }
        function report(idVal, fullName) {
          if (!idVal || reported) return;
          var clean = String(idVal).trim();
          if (!clean) return;
          if (clean.indexOf('@') > 0 && !isUsefulEmail(clean)) return;
          reported = true;
          BunnyBridge.onAccountIdentityDetected(clean, String(fullName || '').trim(), location.href || '');
        }
        if (!window.__syrionInputWatch) {
          window.__syrionInputWatch = true;
          var checkInput = function(el) {
            if (!el || el.tagName !== 'INPUT') return;
            var t = (el.type || '').toLowerCase();
            var n = (el.name || '').toLowerCase();
            var a = (el.getAttribute('autocomplete') || '').toLowerCase();
            if (t === 'email' || a === 'username' || a === 'email' || n.indexOf('email') >= 0 || n.indexOf('user') >= 0 || n.indexOf('identifier') >= 0) {
              var v = (el.value || '').trim();
              if (isUsefulEmail(v)) {
                BunnyBridge.onAccountHintTyped(v.match(emailRe)[0].toLowerCase(), location.href || '');
              }
            }
          };
          document.addEventListener('change', function(e){ checkInput(e.target); }, true);
          document.addEventListener('blur', function(e){ checkInput(e.target); }, true);
          document.addEventListener('submit', function(){
            var inputs = document.querySelectorAll('input');
            for (var i = 0; i < inputs.length; i++) checkInput(inputs[i]);
          }, true);
        }

        var host = (location.hostname || '').toLowerCase();
        var path = (location.pathname || '').toLowerCase();

        if (host.indexOf('chatgpt.com') >= 0 || host.indexOf('chat.openai.com') >= 0) {
          fetch('/api/auth/session', { credentials: 'include' })
            .then(function(r){ return r && r.ok ? r.json() : null; })
            .then(function(d){
              if (d && d.user && d.user.email) {
                report(d.user.email, d.user.name || '');
              }
            }).catch(function(){});
        } else if (host.indexOf('claude.ai') >= 0) {
          fetch('/api/auth/current_account', { credentials: 'include' })
            .then(function(r){ return r && r.ok ? r.json() : null; })
            .then(function(d){
              var acc = (d && d.account) ? d.account : d;
              if (acc && (acc.email_address || acc.email)) {
                report(acc.email_address || acc.email, acc.full_name || acc.display_name || '');
              }
            }).catch(function(){});
        } else if (host.indexOf('github.com') >= 0) {
          var ghMeta = document.querySelector('meta[name="user-login"]');
          if (ghMeta && ghMeta.content && ghMeta.content.trim()) {
            var displayMeta = document.querySelector('meta[name="user-name"]');
            report('@' + ghMeta.content.trim(), displayMeta ? (displayMeta.content || '') : '');
          }
        } else if (host.indexOf('reddit.com') >= 0) {
          var sh = document.querySelector('shreddit-app[user-name]');
          if (sh && sh.getAttribute('user-name')) {
            report('u/' + sh.getAttribute('user-name'), '');
          } else {
            fetch('/api/v1/me.json', { credentials: 'include' })
              .then(function(r){ return r && r.ok ? r.json() : null; })
              .then(function(d){ if (d && d.name) report('u/' + d.name, ''); })
              .catch(function(){});
          }
        } else if (host.indexOf('youtube.com') >= 0 || host.indexOf('accounts.google.com') >= 0) {
          if (window.ytcfg && window.ytcfg.data_) {
            var ytEm = window.ytcfg.data_.ACTIVE_ACCOUNT_EMAIL || window.ytcfg.data_.LOGGED_IN_USER_EMAIL || '';
            if (isUsefulEmail(ytEm)) report(ytEm.match(emailRe)[0], '');
          }
          var gNodes = document.querySelectorAll('[data-email],[aria-label*="@"],[title*="@"]');
          for (var g = 0; g < gNodes.length && g < 20; g++) {
            var cand = gNodes[g].getAttribute('data-email') || gNodes[g].getAttribute('aria-label') || gNodes[g].getAttribute('title') || '';
            if (isUsefulEmail(cand)) {
              report(cand.match(emailRe)[0], '');
              break;
            }
          }
        }

        if (!reported && path.indexOf('/login') < 0 && path.indexOf('/signin') < 0) {
          var ariaNodes = document.querySelectorAll('[data-testid*="profile"],[data-testid*="account"],[aria-label*="@"]');
          for (var j = 0; j < ariaNodes.length && j < 20; j++) {
            var txt = (ariaNodes[j].getAttribute('aria-label') || '') + ' ' + (ariaNodes[j].innerText || '');
            if (isUsefulEmail(txt)) {
              report(txt.match(emailRe)[0], '');
              break;
            }
          }
        }
        if (!reported && window.localStorage) {
          for (var k = 0; k < localStorage.length && k < 30; k++) {
            var key = (localStorage.key(k) || '').toLowerCase();
            if (key.indexOf('email') >= 0 || key.indexOf('user') >= 0 || key.indexOf('account') >= 0) {
              var val = localStorage.getItem(localStorage.key(k)) || '';
              if (val.length <= 2500 && isUsefulEmail(val)) {
                report(val.match(emailRe)[0], '');
                break;
              }
            }
          }
        }
      } catch(e) {}
    })();
""".trimIndent()

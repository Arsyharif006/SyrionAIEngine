package com.example.data

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Html
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.browser.WebViewRuntimeGuard
import com.example.model.WatchItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

enum class WatchPluginKind(val label: String) {
    FILM("FILM"),
    DRAMA("DRAMA"),
    ANIME("ANIME"),
    MANGA("MANGA")
}

data class WatchPlugin(
    val id: String,
    val name: String,
    val badge: String,
    val baseUrl: String,
    val kind: WatchPluginKind,
    val categories: List<String>
) {
    val isAnime: Boolean get() = kind == WatchPluginKind.ANIME
    val defaultCategory: String get() = categories.firstOrNull().orEmpty()

    fun browseUrl(category: String, query: String): String {
        val cleanBase = baseUrl.trimEnd('/')
        val trimmedQuery = query.trim()
        if (trimmedQuery.isNotBlank()) {
            val encoded = URLEncoder.encode(trimmedQuery, "UTF-8")
            return when (kind) {
                WatchPluginKind.MANGA -> "$cleanBase/?s=$encoded"
                else -> "$cleanBase/?s=$encoded"
            }
        }
        return when (id) {
            "samehadaku" -> when {
                category.contains("Populer", true) -> "$cleanBase/anime/?status=&type=&order=popular"
                category.contains("Movie", true) -> "$cleanBase/anime/?type=Movie&order=popular"
                category.contains("Ongoing", true) -> "$cleanBase/anime/?status=Ongoing&order=update"
                else -> "$cleanBase/"
            }
            "komiku" -> when {
                category.contains("Populer", true) -> "$cleanBase/pustaka/?orderby=meta_value_num"
                category.contains("Manhwa", true) -> "$cleanBase/pustaka/?tipe=manhwa"
                category.contains("Manhua", true) -> "$cleanBase/pustaka/?tipe=manhua"
                else -> "$cleanBase/"
            }
            "nontondrama" -> when {
                category.contains("Populer", true) -> "$cleanBase/populer/"
                category.contains("Korea", true) || category.contains("K-Drama", true) -> "$cleanBase/country/south-korea/"
                category.contains("Ongoing", true) -> "$cleanBase/ongoing/"
                else -> "$cleanBase/"
            }
            else -> when {
                category.contains("Populer", true) -> "$cleanBase/populer/"
                category.contains("Series", true) -> "$cleanBase/series/"
                category.contains("Rating", true) -> "$cleanBase/rating/"
                else -> "$cleanBase/"
            }
        }
    }
}

class WatchDiscoveryRepository(private val context: Context? = null) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val plugins = listOf(
        WatchPlugin(
            id = "lk21",
            name = "LK21",
            badge = "L",
            baseUrl = "https://tv14.lk21official.cc/",
            kind = WatchPluginKind.FILM,
            categories = listOf("Terbaru", "Populer", "Series", "Top Rating")
        ),
        WatchPlugin(
            id = "nontondrama",
            name = "NontonDrama",
            badge = "D",
            baseUrl = "https://tv1.nontondrama.vip/",
            kind = WatchPluginKind.DRAMA,
            categories = listOf("Terbaru", "Populer", "K-Drama", "Ongoing")
        ),
        WatchPlugin(
            id = "samehadaku",
            name = "Samehadaku",
            badge = "S",
            baseUrl = "https://samehadaku.li/",
            kind = WatchPluginKind.ANIME,
            categories = listOf("Terbaru", "Populer", "Ongoing", "Movie")
        ),
        WatchPlugin(
            id = "komiku",
            name = "Komiku",
            badge = "K",
            baseUrl = "https://komiku.org/",
            kind = WatchPluginKind.MANGA,
            categories = listOf("Terbaru", "Populer", "Manhwa", "Manhua")
        )
    )

    private val webViewFetchMutex = Mutex()

    suspend fun fetchCatalog(
        plugin: WatchPlugin,
        category: String,
        query: String,
        allowWebViewFallback: Boolean = true
    ): List<WatchItem> =
        withContext(Dispatchers.IO) {
            when (plugin.id) {
                "samehadaku" -> fetchSamehadaku(plugin, category, query, allowWebViewFallback)
                "komiku" -> fetchKomiku(plugin, category, query, allowWebViewFallback)
                "lk21", "nontondrama" -> fetchLk21StyleSite(plugin, category, query, allowWebViewFallback)
                else -> emptyList()
            }
        }

    private fun hasWebViewCookieStore(): Boolean {
        val ctx = context ?: return false
        return runCatching {
            val dataDir = ctx.applicationInfo?.dataDir ?: return@runCatching false
            File(dataDir, "app_webview/Default/Cookies").exists() ||
                File(dataDir, "app_webview/Cookies").exists()
        }.getOrDefault(false)
    }

    private fun fetchHtml(url: String, referer: String): Pair<String?, String> {
        var resolvedFinalUrl = url
        val body = runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
                .header("Upgrade-Insecure-Requests", "1")
                .header("Referer", referer)

            if (hasWebViewCookieStore()) {
                val savedCookie = runCatching { CookieManager.getInstance()?.getCookie(url) }.getOrNull()
                if (!savedCookie.isNullOrBlank()) {
                    builder.header("Cookie", savedCookie)
                }
            }

            client.newCall(builder.build()).execute().use { resp ->
                resolvedFinalUrl = resp.request.url.toString()
                if (!resp.isSuccessful) return@use null
                val text = resp.body?.string().orEmpty()
                if (isChallengePage(text)) {
                    return@use null
                }
                text
            }
        }.getOrNull()
        return body to resolvedFinalUrl
    }

    private suspend fun fetchSamehadaku(
        plugin: WatchPlugin,
        category: String,
        query: String,
        allowWebViewFallback: Boolean
    ): List<WatchItem> {
        val url = plugin.browseUrl(category, query)
        val (html, _) = fetchHtml(url, plugin.baseUrl)
        if (!html.isNullOrBlank()) {
            val parsed = parseSamehadakuHtml(html, plugin.id, category)
            if (parsed.isNotEmpty()) return parsed
        }
        if (!allowWebViewFallback) return emptyList()
        val webResult = fetchViaHiddenWebView(url)
        if (webResult != null) {
            val fromHtml = parseSamehadakuHtml(webResult.html, plugin.id, category)
            if (fromHtml.isNotEmpty()) return fromHtml
            val fromDom = parseWebViewDomCards(webResult.domJson, webResult.finalUrl, plugin.id, category)
            if (fromDom.isNotEmpty()) return fromDom
        }
        return emptyList()
    }

    private suspend fun fetchKomiku(
        plugin: WatchPlugin,
        category: String,
        query: String,
        allowWebViewFallback: Boolean
    ): List<WatchItem> {
        val trimmed = query.trim()
        val candidateUrls = buildList {
            if (trimmed.isNotBlank()) {
                val enc = URLEncoder.encode(trimmed, "UTF-8")
                add("https://api.komiku.org/?post_type=manga&s=$enc")
                add("https://komiku.org/?s=$enc")
            } else {
                when {
                    category.contains("Populer", true) -> add("https://api.komiku.org/manga/?orderby=meta_value_num")
                    category.contains("Manhwa", true) -> add("https://api.komiku.org/manga/?tipe=manhwa")
                    category.contains("Manhua", true) -> add("https://api.komiku.org/manga/?tipe=manhua")
                    else -> {
                        add(plugin.baseUrl)
                        add("https://api.komiku.org/manga/")
                    }
                }
            }
        }

        for (targetUrl in candidateUrls) {
            val (html, _) = fetchHtml(targetUrl, plugin.baseUrl)
            if (!html.isNullOrBlank()) {
                val items = parseKomikuHtml(html, plugin.id, category)
                if (items.isNotEmpty()) return items
            }
        }

        if (!allowWebViewFallback) return emptyList()
        val webTarget = candidateUrls.first()
        val webResult = fetchViaHiddenWebView(webTarget)
        if (webResult != null) {
            val fromHtml = parseKomikuHtml(webResult.html, plugin.id, category)
            if (fromHtml.isNotEmpty()) return fromHtml
            val fromDom = parseWebViewDomCards(webResult.domJson, webResult.finalUrl, plugin.id, category)
            if (fromDom.isNotEmpty()) return fromDom
        }
        return emptyList()
    }

    private suspend fun fetchLk21StyleSite(
        plugin: WatchPlugin,
        category: String,
        query: String,
        allowWebViewFallback: Boolean
    ): List<WatchItem> {
        val url = plugin.browseUrl(category, query)
        val (html, finalUrl) = fetchHtml(url, plugin.baseUrl)
        if (!html.isNullOrBlank()) {
            val directItems = parseLk21StyleHtml(html, finalUrl.ifBlank { plugin.baseUrl }, plugin.id, category)
            if (directItems.isNotEmpty()) return directItems
        }

        if (!allowWebViewFallback) return emptyList()
        // Cloudflare / JS challenge bypass via real Android Chromium WebView
        val webResult = fetchViaHiddenWebView(url)
        if (webResult != null) {
            val baseForResolve = webResult.finalUrl.ifBlank { plugin.baseUrl }
            val fromHtml = parseLk21StyleHtml(webResult.html, baseForResolve, plugin.id, category)
            if (fromHtml.isNotEmpty()) return fromHtml
            val fromDom = parseWebViewDomCards(webResult.domJson, baseForResolve, plugin.id, category)
            if (fromDom.isNotEmpty()) return fromDom
        }
        return emptyList()
    }

    private data class WebViewFetchPayload(
        val finalUrl: String,
        val html: String,
        val domJson: String
    )

    private suspend fun fetchViaHiddenWebView(targetUrl: String): WebViewFetchPayload? {
        val ctx = context ?: return null
        return webViewFetchMutex.withLock {
            withTimeoutOrNull(11_000L) {
                withContext(Dispatchers.Main) {
                    suspendCancellableCoroutine { cont ->
                        val mainHandler = Handler(Looper.getMainLooper())
                        var finished = false
                        var webView: WebView? = null
                        var pageFinishedAt = 0L

                        fun cleanup() {
                            mainHandler.removeCallbacksAndMessages(null)
                            val active = webView
                            webView = null
                            WebViewRuntimeGuard.destroyWebViewSafely(active)
                        }

                        fun complete(result: WebViewFetchPayload?) {
                            if (finished) return
                            finished = true
                            cleanup()
                            if (cont.isActive) cont.resume(result)
                        }

                        cont.invokeOnCancellation {
                            mainHandler.post { cleanup() }
                        }

                        val wv = runCatching { WebView(ctx.applicationContext) }.getOrNull()
                        if (wv == null) {
                            complete(null)
                            return@suspendCancellableCoroutine
                        }
                        webView = wv
                        WebViewRuntimeGuard.configureSafeRendering(wv, forceSoftware = true)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            runCatching { wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true) }
                        }

                        runCatching {
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(wv, true)
                        }

                        wv.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            loadsImagesAutomatically = false
                            blockNetworkImage = true
                            mediaPlaybackRequiresUserGesture = true
                            userAgentString = DESKTOP_UA
                            cacheMode = WebSettings.LOAD_DEFAULT
                        }
                        wv.layout(0, 0, 1080, 1920)

                        wv.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString()?.lowercase().orEmpty()
                                if (SCRAPER_BLOCKED_PATTERNS.any { reqUrl.contains(it) }) {
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (pageFinishedAt == 0L) {
                                    pageFinishedAt = System.currentTimeMillis()
                                }
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                WebViewRuntimeGuard.markRendererCrashed()
                                complete(null)
                                return true
                            }
                        }

                        val startedAt = System.currentTimeMillis()
                        val pollRunnable = object : Runnable {
                            override fun run() {
                                if (finished) return
                                val activeWv = webView ?: return complete(null)
                                val elapsed = System.currentTimeMillis() - startedAt
                                if (elapsed >= 9_800L) {
                                    runCatching {
                                        activeWv.evaluateJavascript(DOM_SNAPSHOT_SCRIPT) { raw ->
                                            complete(decodeEvaluateJsJson(raw))
                                        }
                                    }.onFailure { complete(null) }
                                    return
                                }

                                runCatching {
                                    activeWv.evaluateJavascript(DOM_CHECK_SCRIPT) { raw ->
                                        if (finished) return@evaluateJavascript
                                        val status = decodeEvaluateJsString(raw)
                                        val hasCards = status.startsWith("READY:")
                                        val count = status.removePrefix("READY:").toIntOrNull() ?: 0
                                        val settledAfterFinish = pageFinishedAt > 0L && (System.currentTimeMillis() - pageFinishedAt) >= 1_100L
                                        if (hasCards && count >= 3 && (settledAfterFinish || elapsed >= 2_500L)) {
                                            runCatching {
                                                activeWv.evaluateJavascript(DOM_SNAPSHOT_SCRIPT) { snapRaw ->
                                                    runCatching { CookieManager.getInstance()?.flush() }
                                                    complete(decodeEvaluateJsJson(snapRaw))
                                                }
                                            }.onFailure { complete(null) }
                                        } else {
                                            mainHandler.postDelayed(this, 450L)
                                        }
                                    }
                                }.onFailure { complete(null) }
                            }
                        }

                        wv.loadUrl(targetUrl)
                        mainHandler.postDelayed(pollRunnable, 900L)
                    }
                }
            }
        }
    }

    private fun decodeEvaluateJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching {
            org.json.JSONTokener(raw).nextValue()?.toString().orEmpty()
        }.getOrDefault("")
    }

    private fun decodeEvaluateJsJson(raw: String?): WebViewFetchPayload? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            val jsonStr = org.json.JSONTokener(raw).nextValue()?.toString().orEmpty()
            val obj = org.json.JSONObject(jsonStr)
            val html = obj.optString("html", "")
            val finalUrl = obj.optString("url", "")
            val cards = obj.optJSONArray("cards")?.toString().orEmpty()
            if (html.isBlank() && cards.isBlank()) null
            else WebViewFetchPayload(finalUrl = finalUrl, html = html, domJson = cards)
        }.getOrNull()
    }

    companion object {
        private val SCRAPER_BLOCKED_PATTERNS = listOf(
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "adservice.google",
            ".mp4",
            ".m3u8",
            ".mpd",
            ".webm",
            ".woff2"
        )
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val DOM_CHECK_SCRIPT = """
            (function(){
              var t = (document.title || '').toLowerCase();
              var b = (document.body && document.body.innerText ? document.body.innerText.slice(0, 600) : '').toLowerCase();
              if (t.indexOf('just a moment') !== -1 || t.indexOf('attention required') !== -1 || b.indexOf('checking your browser') !== -1 || document.getElementById('challenge-form')) {
                return 'CHALLENGE';
              }
              var els = document.querySelectorAll('article, figure, .bge, .ls4, .ls2, .gmr-item-module, .grid-item, .movie-item, .mega-item, .card');
              var imgs = document.querySelectorAll('a img');
              var count = Math.max(els.length, imgs.length);
              return 'READY:' + count;
            })();
        """.trimIndent()

        private val DOM_SNAPSHOT_SCRIPT = """
            (function(){
              var cards = [];
              var seen = {};
              var nodes = document.querySelectorAll('article, figure, .bge, .ls4, .ls2, .gmr-item-module, .grid-item, .movie-item, .mega-item, .post-item, .card');
              var pushNode = function(node, anchorOverride) {
                var a = anchorOverride || node.querySelector('a[href]');
                if (!a || !a.href) return;
                var href = a.href;
                if (!href || href.indexOf('javascript:') === 0 || href.indexOf('#') === 0) return;
                if (/\/(genre|country|year|tag|author|login|register|dmca|privacy|page)\b/i.test(href) && href.length < 48) return;
                if (seen[href]) return;
                var imgEl = node.querySelector('img');
                var poster = '';
                if (imgEl) {
                  poster = imgEl.getAttribute('data-src') || imgEl.getAttribute('data-lazy-src') || imgEl.getAttribute('src') || '';
                }
                var hEl = node.querySelector('h1,h2,h3,h4,figcaption,.title,.judul,.entry-title');
                var title = (hEl && hEl.textContent) || a.getAttribute('title') || (imgEl && imgEl.getAttribute('alt')) || a.textContent || '';
                title = title.replace(/\s+/g, ' ').trim();
                if (!title || title.length < 2) return;
                if (!poster && (!hEl || title.length > 100)) return;
                seen[href] = true;
                var ratingEl = node.querySelector('.rating,.score,.imdb');
                cards.push({
                  href: href,
                  title: title,
                  poster: poster,
                  score: ratingEl ? (ratingEl.textContent || '').trim() : ''
                });
              };
              nodes.forEach(function(n){ pushNode(n, null); });
              if (cards.length < 3) {
                document.querySelectorAll('a[href]').forEach(function(a){
                  if (a.querySelector('img')) pushNode(a, a);
                });
              }
              return JSON.stringify({
                url: location.href,
                html: document.documentElement ? document.documentElement.outerHTML : '',
                cards: cards.slice(0, 30)
              });
            })();
        """.trimIndent()

        private fun isChallengePage(html: String): Boolean {
            return (html.contains("Just a moment", ignoreCase = true) &&
                html.contains("cloudflare", ignoreCase = true)) ||
                html.contains("cf-browser-verification", ignoreCase = true) ||
                html.contains("Checking your browser before accessing", ignoreCase = true)
        }

        private val ARTICLE_BS_REGEX = Regex(
            """<article[^>]*class="[^"]*\bbs\b[^"]*"[^>]*>(.*?)</article>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val ARTICLE_GENERIC_REGEX = Regex(
            """<article\b[^>]*>(.*?)</article>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val FIGURE_GENERIC_REGEX = Regex(
            """<figure\b[^>]*>(.*?)</figure>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val CARD_DIV_REGEX = Regex(
            """<div[^>]*class="[^"]*\b(?:grid-item|movie-item|drama-item|video-item|gmr-item-module|gmr-box-content|mega-item|post-item|item-article)\b[^"]*"[^>]*>(.*?)</div>\s*(?:</div>)?""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val ANCHOR_WITH_IMG_REGEX = Regex(
            """<a\b([^>]*href\s*=\s*["']([^"']+)["'][^>]*)>((?:(?!</a>).)*?<img\b[^>]*>(?:(?!</a>).)*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val LS4_OR_LS2_REGEX = Regex(
            """<article[^>]*class="[^"]*\b(?:ls4|ls2)\b[^"]*"[^>]*>(.*?)</article>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val BGE_OPEN_REGEX = Regex(
            """<div[^>]*class\s*=\s*["'][^"']*\bbge\b[^"']*["'][^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val HREF_REGEX = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val TITLE_ATTR_REGEX = Regex("""title\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val ALT_ATTR_REGEX = Regex("""alt\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val DATA_SRC_REGEX = Regex("""data-(?:lazy-)?src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val SRC_REGEX = Regex("""\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val TYPEZ_REGEX = Regex("""class="[^"]*typez[^"]*"[^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val EPX_REGEX = Regex("""class="[^"]*epx[^"]*"[^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val H4_A_REGEX = Regex("""<h4[^>]*>\s*<a[^>]*>(.*?)</a>\s*</h4>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val H3_REGEX = Regex("""<h3[^>]*>(.*?)</h3>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val H2_REGEX = Regex("""<h2[^>]*>(.*?)</h2>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val FIGCAPTION_REGEX = Regex("""<figcaption[^>]*>(.*?)</figcaption>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val LS4S_REGEX = Regex("""<span[^>]*class="[^"]*\bls4s\b[^"]*"[^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val TPE_INF_REGEX = Regex("""<div[^>]*class="[^"]*\btpe1_inf\b[^"]*"[^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val RATING_REGEX = Regex("""\b(\d\.\d|10\.0)\b""")
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
        private val NAV_URL_FILTER_REGEX = Regex("""/(?:genre|country|year|tag|category|author|login|register|dmca|privacy|terms)/?""", RegexOption.IGNORE_CASE)

        fun parseSamehadakuHtml(
            html: String,
            pluginId: String = "samehadaku",
            category: String = "Terbaru"
        ): List<WatchItem> {
            val base = "https://samehadaku.li"
            val items = mutableListOf<WatchItem>()
            val seen = LinkedHashSet<String>()
            val matches = ARTICLE_BS_REGEX.findAll(html).toList().ifEmpty {
                ARTICLE_GENERIC_REGEX.findAll(html).toList()
            }
            matches.forEach { match ->
                val block = match.groupValues[1]
                val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val detailUrl = resolveAbsoluteUrl(base, rawHref) ?: return@forEach
                if (!seen.add(detailUrl)) return@forEach

                val rawTitle = TITLE_ATTR_REGEX.find(block)?.groupValues?.get(1)
                    ?: H2_REGEX.find(block)?.groupValues?.get(1)
                    ?: H3_REGEX.find(block)?.groupValues?.get(1)
                    ?: ""
                val title = cleanHtmlText(rawTitle)
                if (title.isBlank()) return@forEach

                val rawImg = DATA_SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: ""
                val poster = resolveAbsoluteUrl(base, unescapeHtml(rawImg))
                    ?.takeIf { !it.endsWith("lazy.jpg", true) }
                    .orEmpty()

                val typeLabel = cleanHtmlText(TYPEZ_REGEX.find(block)?.groupValues?.get(1).orEmpty())
                val epLabel = cleanHtmlText(EPX_REGEX.find(block)?.groupValues?.get(1).orEmpty())
                val subtitle = listOf(typeLabel, epLabel).filter { it.isNotBlank() }.joinToString(" · ")
                    .ifBlank { "Anime" }

                items.add(
                    WatchItem(
                        id = "${pluginId}_${detailUrl.hashCode()}",
                        title = title,
                        subtitle = subtitle,
                        posterUrl = poster,
                        pluginId = pluginId,
                        category = category,
                        score = "",
                        detailUrl = detailUrl
                    )
                )
            }
            return items.take(24)
        }

        fun parseKomikuHtml(
            html: String,
            pluginId: String = "komiku",
            category: String = "Terbaru"
        ): List<WatchItem> {
            val base = "https://komiku.org"
            val items = mutableListOf<WatchItem>()
            val seen = LinkedHashSet<String>()

            // 1. Komiku main page (<article class="ls4"> or <article class="ls2">)
            LS4_OR_LS2_REGEX.findAll(html).forEach { match ->
                val block = match.groupValues[1]
                val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val detailUrl = resolveAbsoluteUrl(base, rawHref) ?: return@forEach
                if (!seen.add(detailUrl)) return@forEach

                val title = cleanHtmlText(
                    H4_A_REGEX.find(block)?.groupValues?.get(1)
                        ?: H3_REGEX.find(block)?.groupValues?.get(1)
                        ?: TITLE_ATTR_REGEX.find(block)?.groupValues?.get(1).orEmpty()
                )
                if (title.isBlank()) return@forEach

                val rawImg = DATA_SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: ""
                val poster = resolveAbsoluteUrl(base, unescapeHtml(rawImg))
                    ?.takeIf { !it.endsWith("lazy.jpg", true) }
                    .orEmpty()

                val subtitle = cleanHtmlText(LS4S_REGEX.find(block)?.groupValues?.get(1).orEmpty())
                    .ifBlank { "Komik" }

                items.add(
                    WatchItem(
                        id = "${pluginId}_${detailUrl.hashCode()}",
                        title = title,
                        subtitle = subtitle,
                        posterUrl = poster,
                        pluginId = pluginId,
                        category = category,
                        score = "",
                        detailUrl = detailUrl
                    )
                )
            }

            if (items.isNotEmpty()) return items.take(24)

            // 2. Komiku search / pustaka / api.komiku.org (<div class="bge">)
            val bgeChunks = BGE_OPEN_REGEX.split(html).drop(1)
            for (chunk in bgeChunks) {
                val block = chunk.take(2800)
                val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val detailUrl = resolveAbsoluteUrl(base, rawHref) ?: continue
                if (!seen.add(detailUrl)) continue

                val title = cleanHtmlText(
                    H3_REGEX.find(block)?.groupValues?.get(1)
                        ?: H4_A_REGEX.find(block)?.groupValues?.get(1)
                        ?: TITLE_ATTR_REGEX.find(block)?.groupValues?.get(1).orEmpty()
                )
                if (title.isBlank()) continue

                val rawImg = DATA_SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: ""
                val poster = resolveAbsoluteUrl(base, unescapeHtml(rawImg))
                    ?.takeIf { !it.endsWith("lazy.jpg", true) }
                    .orEmpty()

                val subtitle = cleanHtmlText(TPE_INF_REGEX.find(block)?.groupValues?.get(1).orEmpty())
                    .ifBlank { "Manga" }

                items.add(
                    WatchItem(
                        id = "${pluginId}_${detailUrl.hashCode()}",
                        title = title,
                        subtitle = subtitle,
                        posterUrl = poster,
                        pluginId = pluginId,
                        category = category,
                        score = "",
                        detailUrl = detailUrl
                    )
                )
            }

            return items.take(24)
        }

        fun parseLk21StyleHtml(
            html: String,
            baseUrl: String,
            pluginId: String,
            category: String
        ): List<WatchItem> {
            val items = mutableListOf<WatchItem>()
            val seen = LinkedHashSet<String>()
            val defaultSubtitle = if (pluginId == "nontondrama") "Drama" else "Film"

            fun tryAddBlock(block: String) {
                val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val detailUrl = resolveAbsoluteUrl(baseUrl, rawHref) ?: return
                if (NAV_URL_FILTER_REGEX.containsMatchIn(detailUrl) && detailUrl.length < baseUrl.length + 28) return

                val rawTitle = H3_REGEX.find(block)?.groupValues?.get(1)
                    ?: H2_REGEX.find(block)?.groupValues?.get(1)
                    ?: FIGCAPTION_REGEX.find(block)?.groupValues?.get(1)
                    ?: H4_A_REGEX.find(block)?.groupValues?.get(1)
                    ?: TITLE_ATTR_REGEX.find(block)?.groupValues?.get(1)
                    ?: ALT_ATTR_REGEX.find(block)?.groupValues?.get(1)
                    ?: ""
                val title = cleanHtmlText(rawTitle)
                if (title.isBlank() || title.length < 2) return

                val rawImg = DATA_SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: ""
                val poster = resolveAbsoluteUrl(baseUrl, unescapeHtml(rawImg)).orEmpty()
                if (!seen.add(detailUrl)) return

                val ratingMatch = RATING_REGEX.find(cleanHtmlText(block))?.groupValues?.get(1).orEmpty()
                items.add(
                    WatchItem(
                        id = "${pluginId}_${detailUrl.hashCode()}",
                        title = title,
                        subtitle = defaultSubtitle,
                        posterUrl = poster,
                        pluginId = pluginId,
                        category = category,
                        score = ratingMatch,
                        detailUrl = detailUrl
                    )
                )
            }

            ARTICLE_GENERIC_REGEX.findAll(html).forEach { tryAddBlock(it.groupValues[1]) }
            if (items.size < 3) {
                FIGURE_GENERIC_REGEX.findAll(html).forEach { tryAddBlock(it.groupValues[1]) }
            }
            if (items.size < 3) {
                CARD_DIV_REGEX.findAll(html).forEach { tryAddBlock(it.groupValues[1]) }
            }
            if (items.size < 3) {
                ANCHOR_WITH_IMG_REGEX.findAll(html).forEach { match ->
                    val attrs = match.groupValues[1]
                    val rawHref = match.groupValues[2].trim()
                    val inner = match.groupValues[3]
                    val detailUrl = resolveAbsoluteUrl(baseUrl, rawHref) ?: return@forEach
                    if (NAV_URL_FILTER_REGEX.containsMatchIn(detailUrl)) return@forEach
                    val title = cleanHtmlText(
                        TITLE_ATTR_REGEX.find(attrs)?.groupValues?.get(1)
                            ?: ALT_ATTR_REGEX.find(inner)?.groupValues?.get(1)
                            ?: H3_REGEX.find(inner)?.groupValues?.get(1)
                            ?: ""
                    )
                    if (title.isBlank() || title.length < 2 || title.equals("logo", true)) return@forEach
                    val rawImg = DATA_SRC_REGEX.find(inner)?.groupValues?.get(1)
                        ?: SRC_REGEX.find(inner)?.groupValues?.get(1)
                        ?: ""
                    val poster = resolveAbsoluteUrl(baseUrl, unescapeHtml(rawImg)).orEmpty()
                    if (poster.isBlank() || poster.contains("logo", true)) return@forEach
                    if (!seen.add(detailUrl)) return@forEach
                    items.add(
                        WatchItem(
                            id = "${pluginId}_${detailUrl.hashCode()}",
                            title = title,
                            subtitle = defaultSubtitle,
                            posterUrl = poster,
                            pluginId = pluginId,
                            category = category,
                            score = "",
                            detailUrl = detailUrl
                        )
                    )
                }
            }
            return items.take(24)
        }

        private fun parseWebViewDomCards(
            domJson: String,
            baseUrl: String,
            pluginId: String,
            category: String
        ): List<WatchItem> {
            if (domJson.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(domJson)
                val out = mutableListOf<WatchItem>()
                val seen = LinkedHashSet<String>()
                val defaultSub = when (pluginId) {
                    "nontondrama" -> "Drama"
                    "komiku" -> "Komik"
                    "samehadaku" -> "Anime"
                    else -> "Film"
                }
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val href = resolveAbsoluteUrl(baseUrl, obj.optString("href", "")) ?: continue
                    if (!seen.add(href)) continue
                    val title = cleanHtmlText(obj.optString("title", ""))
                    if (title.isBlank() || title.length < 2) continue
                    val posterRaw = unescapeHtml(obj.optString("poster", ""))
                    val poster = resolveAbsoluteUrl(baseUrl, posterRaw)
                        ?.takeIf { !it.endsWith("lazy.jpg", true) }
                        .orEmpty()
                    val score = RATING_REGEX.find(obj.optString("score", ""))?.groupValues?.get(1).orEmpty()
                    out.add(
                        WatchItem(
                            id = "${pluginId}_${href.hashCode()}",
                            title = title,
                            subtitle = defaultSub,
                            posterUrl = poster,
                            pluginId = pluginId,
                            category = category,
                            score = score,
                            detailUrl = href
                        )
                    )
                }
                out.take(24)
            }.getOrDefault(emptyList())
        }

        private fun resolveAbsoluteUrl(baseUrl: String, raw: String): String? {
            val cleaned = raw.trim()
            if (cleaned.isBlank() || cleaned.startsWith("javascript:", true) || cleaned.startsWith("#")) {
                return null
            }
            return when {
                cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true) -> cleaned
                cleaned.startsWith("//") -> "https:$cleaned"
                else -> runCatching { URI(baseUrl).resolve(cleaned).toString() }.getOrNull()
            }
        }

        private fun unescapeHtml(raw: String): String =
            raw.replace("&#038;", "&").replace("&amp;", "&").trim()

        private fun cleanHtmlText(raw: String): String {
            if (raw.isBlank()) return ""
            val noTags = HTML_TAG_REGEX.replace(raw, " ")
            return runCatching {
                Html.fromHtml(noTags, Html.FROM_HTML_MODE_LEGACY).toString()
            }.getOrDefault(noTags)
                .replace(Regex("""\s+"""), " ")
                .trim()
        }
    }
}

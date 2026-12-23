package com.example.data

import android.text.Html
import android.webkit.CookieManager
import com.example.model.WatchItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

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

class WatchDiscoveryRepository {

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

    suspend fun fetchCatalog(plugin: WatchPlugin, category: String, query: String): List<WatchItem> =
        withContext(Dispatchers.IO) {
            when (plugin.id) {
                "samehadaku" -> fetchSamehadaku(plugin, category, query)
                "komiku" -> fetchKomiku(plugin, category, query)
                "lk21", "nontondrama" -> fetchLk21StyleSite(plugin, category, query)
                else -> emptyList()
            }
        }

    private fun fetchHtml(url: String, referer: String): String? {
        return runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
                .header("Referer", referer)

            val cookieHeader = runCatching { CookieManager.getInstance()?.getCookie(url) }.getOrNull()
            if (!cookieHeader.isNullOrBlank()) {
                builder.header("Cookie", cookieHeader)
            }

            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (body.contains("Just a moment", ignoreCase = true) &&
                    body.contains("cloudflare", ignoreCase = true)
                ) {
                    return null
                }
                body
            }
        }.getOrNull()
    }

    private fun fetchSamehadaku(plugin: WatchPlugin, category: String, query: String): List<WatchItem> {
        val url = plugin.browseUrl(category, query)
        val html = fetchHtml(url, plugin.baseUrl) ?: return emptyList()
        return parseSamehadakuHtml(html, plugin.id, category)
    }

    private fun fetchKomiku(plugin: WatchPlugin, category: String, query: String): List<WatchItem> {
        val trimmed = query.trim()
        val url = when {
            trimmed.isNotBlank() ->
                "https://api.komiku.org/?post_type=manga&s=${URLEncoder.encode(trimmed, "UTF-8")}"
            category.contains("Populer", true) ->
                "https://api.komiku.org/manga/?orderby=meta_value_num"
            category.contains("Manhwa", true) ->
                "https://api.komiku.org/manga/?tipe=manhwa"
            category.contains("Manhua", true) ->
                "https://api.komiku.org/manga/?tipe=manhua"
            else -> plugin.baseUrl
        }
        val html = fetchHtml(url, plugin.baseUrl) ?: return emptyList()
        return parseKomikuHtml(html, plugin.id, category)
    }

    private fun fetchLk21StyleSite(plugin: WatchPlugin, category: String, query: String): List<WatchItem> {
        val url = plugin.browseUrl(category, query)
        val html = fetchHtml(url, plugin.baseUrl) ?: return emptyList()
        return parseLk21StyleHtml(html, plugin.baseUrl, plugin.id, category)
    }

    companion object {
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val ARTICLE_BS_REGEX = Regex(
            """<article[^>]*class="[^"]*\bbs\b[^"]*"[^>]*>(.*?)</article>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val ARTICLE_GENERIC_REGEX = Regex(
            """<article\b[^>]*>(.*?)</article>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val LS4_REGEX = Regex(
            """<article[^>]*class="[^"]*\bls4\b[^"]*"[^>]*>(.*?)</article>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val HREF_REGEX = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val TITLE_ATTR_REGEX = Regex("""title\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val DATA_SRC_REGEX = Regex("""data-src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val SRC_REGEX = Regex("""\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val TYPEZ_REGEX = Regex("""class="[^"]*typez[^"]*"[^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val EPX_REGEX = Regex("""class="[^"]*epx[^"]*"[^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val H4_A_REGEX = Regex("""<h4[^>]*>\s*<a[^>]*>(.*?)</a>\s*</h4>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val H3_REGEX = Regex("""<h3[^>]*>(.*?)</h3>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val H2_REGEX = Regex("""<h2[^>]*>(.*?)</h2>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val LS4S_REGEX = Regex("""<span[^>]*class="[^"]*\bls4s\b[^"]*"[^>]*>(.*?)</span>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val TPE_INF_REGEX = Regex("""<div[^>]*class="[^"]*\btpe1_inf\b[^"]*"[^>]*>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val RATING_REGEX = Regex("""(\d\.\d|\d{1,2}\.\d)""")
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

        fun parseSamehadakuHtml(
            html: String,
            pluginId: String = "samehadaku",
            category: String = "Terbaru"
        ): List<WatchItem> {
            val base = "https://samehadaku.li"
            val items = mutableListOf<WatchItem>()
            val seen = LinkedHashSet<String>()
            ARTICLE_BS_REGEX.findAll(html).forEach { match ->
                val block = match.groupValues[1]
                val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val detailUrl = resolveAbsoluteUrl(base, rawHref) ?: return@forEach
                if (!seen.add(detailUrl)) return@forEach

                val rawTitle = TITLE_ATTR_REGEX.find(block)?.groupValues?.get(1)
                    ?: H2_REGEX.find(block)?.groupValues?.get(1)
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

            // 1. Komiku main page (<article class="ls4">)
            LS4_REGEX.findAll(html).forEach { match ->
                val block = match.groupValues[1]
                val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val detailUrl = resolveAbsoluteUrl(base, rawHref) ?: return@forEach
                if (!seen.add(detailUrl)) return@forEach

                val title = cleanHtmlText(
                    H4_A_REGEX.find(block)?.groupValues?.get(1)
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

            // 2. Komiku search / pustaka (<div class="bge">)
            val chunks = html.split("""<div class="bge">""").drop(1)
            for (chunk in chunks) {
                val block = chunk.take(2600)
                val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val detailUrl = resolveAbsoluteUrl(base, rawHref) ?: continue
                if (!seen.add(detailUrl)) continue

                val title = cleanHtmlText(H3_REGEX.find(block)?.groupValues?.get(1).orEmpty())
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

            ARTICLE_GENERIC_REGEX.findAll(html).forEach { match ->
                val block = match.groupValues[1]
                val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                val detailUrl = resolveAbsoluteUrl(baseUrl, rawHref) ?: return@forEach
                if (!seen.add(detailUrl)) return@forEach

                val rawTitle = H3_REGEX.find(block)?.groupValues?.get(1)
                    ?: H2_REGEX.find(block)?.groupValues?.get(1)
                    ?: TITLE_ATTR_REGEX.find(block)?.groupValues?.get(1)
                    ?: ""
                val title = cleanHtmlText(rawTitle)
                if (title.isBlank()) return@forEach

                val rawImg = DATA_SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: SRC_REGEX.find(block)?.groupValues?.get(1)
                    ?: ""
                val poster = resolveAbsoluteUrl(baseUrl, unescapeHtml(rawImg)).orEmpty()
                val ratingMatch = RATING_REGEX.find(cleanHtmlText(block))?.groupValues?.get(1).orEmpty()

                items.add(
                    WatchItem(
                        id = "${pluginId}_${detailUrl.hashCode()}",
                        title = title,
                        subtitle = if (pluginId == "nontondrama") "Drama" else "Film",
                        posterUrl = poster,
                        pluginId = pluginId,
                        category = category,
                        score = ratingMatch,
                        detailUrl = detailUrl
                    )
                )
            }
            return items.take(24)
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

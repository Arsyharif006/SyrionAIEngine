package com.example.data

import com.example.model.WatchItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class WatchPlugin(
    val id: String,
    val name: String,
    val badge: String,
    val isAnime: Boolean
)

class WatchDiscoveryRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    val plugins = listOf(
        WatchPlugin("moviebox", "MovieBox", "M", isAnime = false),
        WatchPlugin("kuramanime", "Kuramanime", "K", isAnime = true),
        WatchPlugin("animesail", "AnimeSail", "A", isAnime = true),
        WatchPlugin("filmapik", "Filmapik", "F", isAnime = false)
    )

    suspend fun fetchCatalog(plugin: WatchPlugin, category: String, query: String): List<WatchItem> =
        withContext(Dispatchers.IO) {
            if (plugin.isAnime) {
                fetchJikan(plugin.id, category, query)
            } else {
                fetchTvMaze(plugin.id, category, query)
            }
        }

    private fun fetchJikan(pluginId: String, category: String, query: String): List<WatchItem> {
        return try {
            val url = when {
                query.isNotBlank() ->
                    "https://api.jikan.moe/v4/anime?q=${URLEncoder.encode(query, "UTF-8")}&limit=18"
                category.contains("Top", true) || category.contains("Popular", true) ->
                    "https://api.jikan.moe/v4/top/anime?limit=18"
                else ->
                    "https://api.jikan.moe/v4/seasons/now?limit=18"
            }
            val req = Request.Builder().url(url).header("User-Agent", "Syrion/1.0").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val data = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: return emptyList()
                val items = mutableListOf<WatchItem>()
                for (i in 0 until data.length()) {
                    val obj = data.getJSONObject(i)
                    val poster = obj.optJSONObject("images")
                        ?.optJSONObject("jpg")
                        ?.optString("large_image_url", "")
                        .orEmpty()
                    items.add(
                        WatchItem(
                            id = "jikan_${obj.optInt("mal_id")}",
                            title = obj.optString("title", "Anime"),
                            subtitle = obj.optString("type", "TV"),
                            posterUrl = poster,
                            pluginId = pluginId,
                            category = category,
                            score = obj.optDouble("score", 0.0).takeIf { it > 0 }?.toString() ?: "",
                            detailUrl = obj.optString("url", "https://myanimelist.net")
                        )
                    )
                }
                items
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchTvMaze(pluginId: String, category: String, query: String): List<WatchItem> {
        return try {
            val url = if (query.isNotBlank()) {
                "https://api.tvmaze.com/search/shows?q=${URLEncoder.encode(query, "UTF-8")}"
            } else {
                val page = if (category.contains("Popular", true)) 1 else 0
                "https://api.tvmaze.com/shows?page=$page"
            }
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val arr = JSONArray(resp.body?.string().orEmpty())
                val items = mutableListOf<WatchItem>()
                val limit = minOf(arr.length(), 18)
                for (i in 0 until limit) {
                    val raw = arr.getJSONObject(i)
                    val show = if (raw.has("show")) raw.getJSONObject("show") else raw
                    val poster = show.optJSONObject("image")?.optString("original", "")
                        ?.ifBlank { show.optJSONObject("image")?.optString("medium", "") }
                        .orEmpty()
                    if (poster.isBlank()) continue
                    items.add(
                        WatchItem(
                            id = "tvm_${show.optInt("id")}",
                            title = show.optString("name", "Series"),
                            subtitle = show.optString("language", "EN"),
                            posterUrl = poster,
                            pluginId = pluginId,
                            category = category,
                            score = show.optJSONObject("rating")?.optDouble("average", 0.0)
                                ?.takeIf { !it.isNaN() && it > 0 }?.toString() ?: "",
                            detailUrl = show.optString("url", "https://www.tvmaze.com")
                        )
                    )
                }
                items
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

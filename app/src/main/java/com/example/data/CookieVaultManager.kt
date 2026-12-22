package com.example.data

import android.content.Context
import android.webkit.CookieManager
import com.example.model.CookieSession
import com.example.model.SiteShortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class CookieVaultManager(private val context: Context) {

    private val legacyVaultFile: File get() = File(context.filesDir, "cookie_vault_v1.json")
    private val vaultFile: File get() = File(context.filesDir, "cookie_vault_v2.json")

    private val defaultBubbleIds = setOf("youtube", "facebook", "chatgpt", "claude")

    private val _sites = MutableStateFlow<List<SiteShortcut>>(emptyList())
    val sites: StateFlow<List<SiteShortcut>> = _sites.asStateFlow()

    init {
        loadVault()
    }

    private fun defaultSites(): List<SiteShortcut> = listOf(
        SiteShortcut(
            id = "youtube",
            name = "YouTube",
            badgeChar = "▶",
            url = "https://m.youtube.com/",
            domain = "youtube.com",
            accentHex = 0xFFFF2B2B,
            showInBubble = true,
            sessions = listOf(
                CookieSession("yt_1", "Akun Utama", "channel.utama@gmail.com", "PREF=f6=400&tz=Asia.Jakarta", isActive = true),
                CookieSession("yt_2", "Musik & Mix", "musik.mix@gmail.com", "PREF=f6=80&tz=Asia.Jakarta")
            ),
            activeSessionId = "yt_1"
        ),
        SiteShortcut(
            id = "facebook",
            name = "Facebook",
            badgeChar = "f",
            url = "https://m.facebook.com/",
            domain = "facebook.com",
            accentHex = 0xFF1877F2,
            showInBubble = true,
            sessions = listOf(
                CookieSession("fb_1", "Feed", "fb.user@gmail.com", "", isActive = true)
            ),
            activeSessionId = "fb_1"
        ),
        SiteShortcut(
            id = "chatgpt",
            name = "ChatGPT",
            badgeChar = "C",
            url = "https://chatgpt.com/",
            domain = "chatgpt.com",
            accentHex = 0xFF10A37F,
            showInBubble = true,
            sessions = listOf(
                CookieSession("gpt_1", "Plus Akun", "gpt.main@gmail.com", "", isActive = true),
                CookieSession("gpt_2", "Free Akun", "gpt.alt@gmail.com", "")
            ),
            activeSessionId = "gpt_1"
        ),
        SiteShortcut(
            id = "claude",
            name = "Claude",
            badgeChar = "✳",
            url = "https://claude.ai/",
            domain = "claude.ai",
            accentHex = 0xFFD97757,
            showInBubble = true,
            sessions = listOf(
                CookieSession("cl_1", "Akun Kerja", "workspace.a@gmail.com", "", isActive = true),
                CookieSession("cl_2", "Coding Session", "dev.session@gmail.com", ""),
                CookieSession("cl_3", "Cadangan", "backup.ai@gmail.com", "")
            ),
            activeSessionId = "cl_1"
        ),
        SiteShortcut(
            id = "instagram",
            name = "Instagram",
            badgeChar = "◎",
            url = "https://www.instagram.com/",
            domain = "instagram.com",
            accentHex = 0xFFE1306C,
            showInBubble = false,
            sessions = listOf(
                CookieSession("ig_1", "Personal", "@bunny.user", "ig_nrcb=1", isActive = true)
            ),
            activeSessionId = "ig_1"
        ),
        SiteShortcut(
            id = "pinterest",
            name = "Pinterest",
            badgeChar = "P",
            url = "https://www.pinterest.com/",
            domain = "pinterest.com",
            accentHex = 0xFFE60023,
            showInBubble = false,
            sessions = listOf(
                CookieSession("pin_1", "Boards", "pin.boards@gmail.com", "", isActive = true)
            ),
            activeSessionId = "pin_1"
        ),
        SiteShortcut(
            id = "tiktok",
            name = "TikTok",
            badgeChar = "♪",
            url = "https://www.tiktok.com/",
            domain = "tiktok.com",
            accentHex = 0xFF25F4EE,
            showInBubble = false,
            sessions = listOf(
                CookieSession("tt_1", "FYP Utama", "@fyp.main", "", isActive = true)
            ),
            activeSessionId = "tt_1"
        ),
        SiteShortcut(
            id = "x",
            name = "X",
            badgeChar = "𝕏",
            url = "https://x.com/",
            domain = "x.com",
            accentHex = 0xFFFFFFFF,
            showInBubble = false,
            sessions = listOf(
                CookieSession("x_1", "Timeline", "@bunny_x", "", isActive = true)
            ),
            activeSessionId = "x_1"
        ),
        SiteShortcut(
            id = "kick",
            name = "Kick",
            badgeChar = "K",
            url = "https://kick.com/",
            domain = "kick.com",
            accentHex = 0xFF53FC18,
            showInBubble = false,
            sessions = listOf(
                CookieSession("kick_1", "Viewer", "stream.viewer", "", isActive = true)
            ),
            activeSessionId = "kick_1"
        ),
        SiteShortcut(
            id = "github",
            name = "GitHub",
            badgeChar = "G",
            url = "https://github.com/",
            domain = "github.com",
            accentHex = 0xFFFFFFFF,
            showInBubble = false,
            sessions = listOf(
                CookieSession("gh_1", "Main Repo", "dev@github.com", "", isActive = true)
            ),
            activeSessionId = "gh_1"
        ),
        SiteShortcut(
            id = "reddit",
            name = "Reddit",
            badgeChar = "R",
            url = "https://www.reddit.com/",
            domain = "reddit.com",
            accentHex = 0xFFFF4500,
            showInBubble = false,
            sessions = emptyList(),
            activeSessionId = null
        ),
        SiteShortcut(
            id = "threads",
            name = "Threads",
            badgeChar = "@",
            url = "https://www.threads.net/",
            domain = "threads.net",
            accentHex = 0xFFFFFFFF,
            showInBubble = false,
            sessions = emptyList(),
            activeSessionId = null
        )
    )

    private fun loadVault() {
        val sourceFile = when {
            vaultFile.exists() -> vaultFile
            legacyVaultFile.exists() -> legacyVaultFile
            else -> null
        }
        if (sourceFile == null) {
            _sites.value = defaultSites()
            saveVaultSync(_sites.value)
            return
        }
        val migratingFromLegacy = sourceFile == legacyVaultFile
        try {
            val raw = sourceFile.readText()
            val arr = JSONArray(raw)
            val parsed = mutableListOf<SiteShortcut>()
            val defaults = defaultSites()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val siteId = obj.getString("id")
                val sessionsArr = obj.optJSONArray("sessions") ?: JSONArray()
                val sessions = mutableListOf<CookieSession>()
                for (j in 0 until sessionsArr.length()) {
                    val s = sessionsArr.getJSONObject(j)
                    sessions.add(
                        CookieSession(
                            id = s.getString("id"),
                            displayName = s.getString("displayName"),
                            accountEmail = s.optString("accountEmail", ""),
                            cookieHeader = s.optString("cookieHeader", ""),
                            lastUsedMillis = s.optLong("lastUsedMillis", System.currentTimeMillis()),
                            isActive = s.optBoolean("isActive", false)
                        )
                    )
                }
                val inBubble = if (migratingFromLegacy || !obj.has("showInBubble")) {
                    siteId in defaultBubbleIds
                } else {
                    obj.optBoolean("showInBubble", false)
                }
                parsed.add(
                    SiteShortcut(
                        id = siteId,
                        name = obj.getString("name"),
                        badgeChar = obj.optString("badgeChar", obj.getString("name").take(1)),
                        url = obj.getString("url"),
                        domain = obj.getString("domain"),
                        accentHex = obj.optLong("accentHex", defaults.find { s -> s.id == siteId }?.accentHex ?: 0xFFFFFFFF),
                        showInBubble = inBubble,
                        sessions = sessions,
                        activeSessionId = obj.optString("activeSessionId").takeIf { it.isNotBlank() }
                    )
                )
            }
            _sites.value = if (parsed.isNotEmpty()) parsed else defaults
            if (migratingFromLegacy) {
                saveVaultSync(_sites.value)
            }
        } catch (_: Exception) {
            _sites.value = defaultSites()
        }
    }

    private fun saveVaultSync(list: List<SiteShortcut>) {
        try {
            val arr = JSONArray()
            list.forEach { site ->
                val sessionsArr = JSONArray()
                site.sessions.forEach { s ->
                    sessionsArr.put(
                        JSONObject().apply {
                            put("id", s.id)
                            put("displayName", s.displayName)
                            put("accountEmail", s.accountEmail)
                            put("cookieHeader", s.cookieHeader)
                            put("lastUsedMillis", s.lastUsedMillis)
                            put("isActive", s.isActive)
                        }
                    )
                }
                arr.put(
                    JSONObject().apply {
                        put("id", site.id)
                        put("name", site.name)
                        put("badgeChar", site.badgeChar)
                        put("url", site.url)
                        put("domain", site.domain)
                        put("accentHex", site.accentHex)
                        put("showInBubble", site.showInBubble)
                        put("activeSessionId", site.activeSessionId ?: "")
                        put("sessions", sessionsArr)
                    }
                )
            }
            vaultFile.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    fun captureCurrentWebViewCookies(siteId: String, currentUrl: String? = null) {
        val site = _sites.value.find { it.id == siteId } ?: return
        val cm = CookieManager.getInstance()
        val liveCookie = cm.getCookie(currentUrl ?: site.url).orEmpty()
        if (liveCookie.isBlank()) return

        val activeId = site.activeSessionId
        val updated = _sites.value.map { item ->
            if (item.id != siteId) item
            else if (activeId != null) {
                val updatedSessions = item.sessions.map { s ->
                    if (s.id == activeId) s.copy(cookieHeader = liveCookie, lastUsedMillis = System.currentTimeMillis())
                    else s
                }
                item.copy(sessions = updatedSessions)
            } else {
                val newSession = CookieSession(
                    id = UUID.randomUUID().toString(),
                    displayName = "${item.name} Sesi",
                    accountEmail = "Sesi WebView Aktif",
                    cookieHeader = liveCookie,
                    isActive = true
                )
                item.copy(
                    sessions = listOf(newSession) + item.sessions,
                    activeSessionId = newSession.id
                )
            }
        }
        _sites.value = updated
        saveVaultSync(updated)
    }

    suspend fun saveNewSessionFromLiveWebView(
        siteId: String,
        displayName: String,
        accountEmail: String,
        liveUrl: String? = null
    ) = withContext(Dispatchers.Main) {
        val site = _sites.value.find { it.id == siteId } ?: return@withContext
        val cm = CookieManager.getInstance()
        val liveCookie = cm.getCookie(liveUrl ?: site.url).orEmpty()
        val newId = UUID.randomUUID().toString()
        val newSession = CookieSession(
            id = newId,
            displayName = displayName.ifBlank { "Sesi ${site.sessions.size + 1}" },
            accountEmail = accountEmail.ifBlank { site.domain },
            cookieHeader = liveCookie,
            isActive = true
        )
        val updated = _sites.value.map { item ->
            if (item.id != siteId) item
            else item.copy(
                sessions = listOf(newSession) + item.sessions.map { it.copy(isActive = false) },
                activeSessionId = newId
            )
        }
        _sites.value = updated
        withContext(Dispatchers.IO) { saveVaultSync(updated) }
    }

    suspend fun switchSession(siteId: String, sessionId: String): Boolean =
        withContext(Dispatchers.Main) {
            val site = _sites.value.find { it.id == siteId } ?: return@withContext false
            val targetSession = site.sessions.find { it.id == sessionId } ?: return@withContext false

            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)

            // Snapshot current active session before switching
            val currentActiveId = site.activeSessionId
            val currentLiveCookies = cm.getCookie(site.url).orEmpty()

            val originHosts = listOf(
                site.url,
                "https://${site.domain}",
                "https://www.${site.domain}",
                "https://m.${site.domain}"
            ).distinct()

            // Clear existing cookies across root and subdomains cleanly without wiping unrelated sites
            originHosts.forEach { hostUrl ->
                val existing = cm.getCookie(hostUrl).orEmpty()
                existing.split(";").forEach { pair ->
                    val name = pair.substringBefore("=").trim()
                    if (name.isNotEmpty()) {
                        cm.setCookie(hostUrl, "$name=; Max-Age=0; path=/")
                        cm.setCookie(hostUrl, "$name=; Max-Age=0; domain=.${site.domain}; path=/")
                    }
                }
            }

            // Inject target session cookies into CookieManager across subdomains
            if (targetSession.cookieHeader.isNotBlank()) {
                targetSession.cookieHeader.split(";").forEach { pair ->
                    val trimmed = pair.trim()
                    if (trimmed.contains("=")) {
                        originHosts.forEach { hostUrl ->
                            cm.setCookie(hostUrl, "$trimmed; path=/")
                        }
                        cm.setCookie("https://${site.domain}", "$trimmed; domain=.${site.domain}; path=/")
                    }
                }
            }
            cm.flush()

            val updated = _sites.value.map { item ->
                if (item.id != siteId) item
                else {
                    val updatedSessions = item.sessions.map { s ->
                        when (s.id) {
                            sessionId -> s.copy(isActive = true, lastUsedMillis = System.currentTimeMillis())
                            currentActiveId -> s.copy(
                                isActive = false,
                                cookieHeader = if (currentLiveCookies.isNotBlank()) currentLiveCookies else s.cookieHeader
                            )
                            else -> s.copy(isActive = false)
                        }
                    }
                    item.copy(sessions = updatedSessions, activeSessionId = sessionId)
                }
            }
            _sites.value = updated
            withContext(Dispatchers.IO) { saveVaultSync(updated) }
            true
        }

    fun deleteSession(siteId: String, sessionId: String) {
        val updated = _sites.value.map { item ->
            if (item.id != siteId) item
            else {
                val remaining = item.sessions.filterNot { it.id == sessionId }
                val newActive = if (item.activeSessionId == sessionId) remaining.firstOrNull()?.id else item.activeSessionId
                item.copy(
                    sessions = remaining.map { it.copy(isActive = it.id == newActive) },
                    activeSessionId = newActive
                )
            }
        }
        _sites.value = updated
        saveVaultSync(updated)
    }

    fun toggleShowInBubble(siteId: String) {
        val updated = _sites.value.map { item ->
            if (item.id == siteId) item.copy(showInBubble = !item.showInBubble) else item
        }
        _sites.value = updated
        saveVaultSync(updated)
    }

    fun addCustomSite(name: String, rawUrl: String, showInBubble: Boolean = true) {
        val cleanUrl = if (rawUrl.startsWith("http")) rawUrl else "https://$rawUrl"
        val host = runCatching { android.net.Uri.parse(cleanUrl).host.orEmpty() }.getOrDefault("")
        val domain = host.removePrefix("www.").removePrefix("m.").ifBlank { cleanUrl }
        val resolvedName = name.trim().ifBlank { domain.substringBefore(".").replaceFirstChar { it.uppercase() } }
        val newSite = SiteShortcut(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = resolvedName,
            badgeChar = resolvedName.take(1).uppercase().ifBlank { "W" },
            url = cleanUrl,
            domain = domain,
            showInBubble = showInBubble,
            sessions = listOf(
                CookieSession(UUID.randomUUID().toString(), "Sesi Default", domain, "", isActive = true)
            )
        )
        val updated = _sites.value + newSite
        _sites.value = updated
        saveVaultSync(updated)
    }

    fun removeCustomSite(siteId: String) {
        if (siteId in setOf("youtube", "facebook", "chatgpt", "claude", "instagram", "pinterest", "tiktok", "x", "kick", "github", "reddit", "threads")) {
            return
        }
        val updated = _sites.value.filterNot { it.id == siteId }
        _sites.value = updated
        saveVaultSync(updated)
    }
}

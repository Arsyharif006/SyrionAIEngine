package com.example.data

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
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
    private val v2VaultFile: File get() = File(context.filesDir, "cookie_vault_v2.json")
    private val vaultFile: File get() = File(context.filesDir, "cookie_vault_v3.json")

    private val defaultSiteIds = setOf("youtube", "chatgpt", "claude", "github", "reddit")
    private val defaultBubbleIds = setOf("youtube", "chatgpt", "claude", "github")

    private val _sites = MutableStateFlow<List<SiteShortcut>>(emptyList())
    val sites: StateFlow<List<SiteShortcut>> = _sites.asStateFlow()

    private data class AccountIdentityHint(
        val identifier: String,
        val fullName: String = "",
        val isVerified: Boolean = false
    )

    private val liveAccountHints = mutableMapOf<String, AccountIdentityHint>()

    init {
        loadVault()
    }

    private val legacySeedSessionIds = setOf(
        "yt_1", "yt_2", "fb_1", "gpt_1", "gpt_2", "cl_1", "cl_2", "cl_3",
        "ig_1", "pin_1", "tt_1", "x_1", "kick_1", "gh_1"
    )
    private val legacySeedCookies = setOf(
        "",
        "PREF=f6=400&tz=Asia.Jakarta",
        "PREF=f6=80&tz=Asia.Jakarta",
        "ig_nrcb=1"
    )

    private fun defaultSites(): List<SiteShortcut> = listOf(
        SiteShortcut(
            id = "youtube",
            name = "YouTube",
            badgeChar = "▶",
            url = "https://m.youtube.com/",
            domain = "youtube.com",
            accentHex = 0xFFFF2B2B,
            showInBubble = true,
            sessions = emptyList(),
            activeSessionId = null
        ),
        SiteShortcut(
            id = "chatgpt",
            name = "ChatGPT",
            badgeChar = "C",
            url = "https://chatgpt.com/",
            domain = "chatgpt.com",
            accentHex = 0xFF10A37F,
            showInBubble = true,
            sessions = emptyList(),
            activeSessionId = null
        ),
        SiteShortcut(
            id = "claude",
            name = "Claude",
            badgeChar = "✳",
            url = "https://claude.ai/",
            domain = "claude.ai",
            accentHex = 0xFFD97757,
            showInBubble = true,
            sessions = emptyList(),
            activeSessionId = null
        ),
        SiteShortcut(
            id = "github",
            name = "GitHub",
            badgeChar = "G",
            url = "https://github.com/",
            domain = "github.com",
            accentHex = 0xFFFFFFFF,
            showInBubble = true,
            sessions = emptyList(),
            activeSessionId = null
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
        )
    )

    private fun loadVault() {
        val sourceFile = when {
            vaultFile.exists() -> vaultFile
            v2VaultFile.exists() -> v2VaultFile
            legacyVaultFile.exists() -> legacyVaultFile
            else -> null
        }
        if (sourceFile == null) {
            _sites.value = defaultSites()
            saveVaultSync(_sites.value)
            return
        }
        val migratingFromLegacy = sourceFile == legacyVaultFile
        val migratingToV3 = sourceFile != vaultFile
        var strippedSeedSessions = false
        var migratedGenericLabels = false
        try {
            val raw = sourceFile.readText()
            val arr = JSONArray(raw)
            val parsed = mutableListOf<SiteShortcut>()
            val defaults = defaultSites()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val siteId = obj.getString("id")
                val siteName = obj.getString("name")
                val sessionsArr = obj.optJSONArray("sessions") ?: JSONArray()
                val sessions = mutableListOf<CookieSession>()
                for (j in 0 until sessionsArr.length()) {
                    val s = sessionsArr.getJSONObject(j)
                    val sId = s.getString("id")
                    val rawName = s.getString("displayName")
                    val rawEmail = s.optString("accountEmail", "")
                    val sCookie = s.optString("cookieHeader", "")
                    val isUntouchedSeed = (sId in legacySeedSessionIds && sCookie.trim() in legacySeedCookies) ||
                        (rawName == "Sesi Default" && sCookie.isBlank())
                    if (isUntouchedSeed) {
                        strippedSeedSessions = true
                        continue
                    }
                    val originCookiesObj = s.optJSONObject("originCookies")
                    val originCookiesMap = linkedMapOf<String, String>()
                    if (originCookiesObj != null) {
                        val keys = originCookiesObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = originCookiesObj.optString(k, "")
                            if (k.isNotBlank() && v.isNotBlank()) {
                                originCookiesMap[k] = v
                            }
                        }
                    }

                    var finalName = rawName
                    var finalEmail = rawEmail
                    if (isGenericSessionPlaceholder(rawName, rawEmail, siteName)) {
                        val extracted = extractIdentityFromCookies(sCookie, originCookiesMap)
                        val fp = shortCookieFingerprint(sCookie, originCookiesMap)
                        if (extracted != null) {
                            finalName = extracted
                            finalEmail = buildAccountSubtitle(siteName, extracted, "")
                        } else {
                            finalName = "$siteName · Akun #${sessions.size + 1} ($fp)"
                            finalEmail = "Cookie $fp · Ketuk pensil untuk ubah"
                        }
                        migratedGenericLabels = true
                    }

                    sessions.add(
                        CookieSession(
                            id = sId,
                            displayName = finalName,
                            accountEmail = finalEmail,
                            cookieHeader = sCookie,
                            originCookies = originCookiesMap,
                            lastUsedMillis = s.optLong("lastUsedMillis", System.currentTimeMillis()),
                            isActive = s.optBoolean("isActive", false)
                        )
                    )
                }
                if (migratingToV3 && siteId !in defaultSiteIds && !siteId.startsWith("custom_") && sessions.isEmpty()) {
                    continue
                }
                val inBubble = if (migratingFromLegacy || !obj.has("showInBubble")) {
                    siteId in defaultBubbleIds
                } else {
                    val savedBubble = obj.optBoolean("showInBubble", false)
                    if (migratingToV3 && siteId == "github") true else savedBubble
                }
                val rawActiveId = obj.optString("activeSessionId").takeIf { it.isNotBlank() }
                val cleanActiveId = rawActiveId?.takeIf { aid -> sessions.any { it.id == aid } }
                parsed.add(
                    SiteShortcut(
                        id = siteId,
                        name = siteName,
                        badgeChar = obj.optString("badgeChar", siteName.take(1)),
                        url = obj.getString("url"),
                        domain = obj.getString("domain"),
                        accentHex = obj.optLong("accentHex", defaults.find { s -> s.id == siteId }?.accentHex ?: 0xFFFFFFFF),
                        showInBubble = inBubble,
                        sessions = sessions,
                        activeSessionId = cleanActiveId
                    )
                )
            }
            val ensuredSites = if (migratingToV3) {
                val byId = parsed.associateBy { it.id }
                val orderedDefaults = defaults.map { def -> byId[def.id] ?: def }
                val extras = parsed.filter { it.id !in defaultSiteIds }
                orderedDefaults + extras
            } else {
                parsed
            }
            _sites.value = if (ensuredSites.isNotEmpty()) ensuredSites else defaults
            if (migratingToV3 || strippedSeedSessions || migratedGenericLabels) {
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
                    val originsJson = JSONObject()
                    s.originCookies.forEach { (origin, header) ->
                        if (origin.isNotBlank() && header.isNotBlank()) {
                            originsJson.put(origin, header)
                        }
                    }
                    sessionsArr.put(
                        JSONObject().apply {
                            put("id", s.id)
                            put("displayName", s.displayName)
                            put("accountEmail", s.accountEmail)
                            put("cookieHeader", s.cookieHeader)
                            put("originCookies", originsJson)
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

    fun findSiteForUrl(url: String?): SiteShortcut? {
        if (url.isNullOrBlank()) return null
        val host = extractHost(url) ?: return null
        return _sites.value.firstOrNull { site ->
            hostMatchesDomains(host, allDomainsForSite(site))
        }
    }

    fun urlBelongsToSite(url: String?, site: SiteShortcut): Boolean {
        val host = extractHost(url) ?: return false
        return hostMatchesDomains(host, allDomainsForSite(site))
    }

    private fun captureLiveCookiesByOrigin(
        cm: CookieManager,
        site: SiteShortcut,
        currentUrl: String? = null
    ): Pair<Map<String, String>, String> {
        val safeExtraUrl = currentUrl?.takeIf { urlBelongsToSite(it, site) }
        val origins = originsForSite(site, safeExtraUrl)
        val originMap = linkedMapOf<String, String>()
        val mergedPairs = linkedMapOf<String, String>()

        origins.forEach { originUrl ->
            val raw = runCatching { cm.getCookie(originUrl).orEmpty() }.getOrDefault("").trim()
            if (raw.isNotBlank()) {
                originMap[originUrl] = raw
                parseCookiePairs(raw).forEach { (k, v) ->
                    mergedPairs[k] = v
                }
            }
        }
        val combined = mergedPairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
        return originMap to combined
    }

    fun captureCurrentWebViewCookies(siteId: String, currentUrl: String? = null) {
        val site = _sites.value.find { it.id == siteId } ?: return
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        runCatching { cm.flush() }

        val (originMap, combinedCookie) = captureLiveCookiesByOrigin(cm, site, currentUrl)
        if (combinedCookie.isBlank()) return

        val liveHasStrongAuth = hasStrongSessionCookie(site.id, combinedCookie, originMap)
        val isUnauthGate = looksLikeUnauthenticatedPage(currentUrl)
        val cookiePairCount = parseCookiePairs(combinedCookie).size

        val activeId = site.activeSessionId
        val activeSession = site.sessions.find { it.id == activeId }

        if (activeSession != null) {
            val activeHadStrongAuth = hasStrongSessionCookie(
                site.id,
                activeSession.cookieHeader,
                activeSession.originCookies
            )
            // Never overwrite a valid authenticated session with logged-out / pre-login cookies!
            if (activeHadStrongAuth && !liveHasStrongAuth) {
                return
            }
            if (isUnauthGate && !liveHasStrongAuth && activeSession.cookieHeader.isNotBlank()) {
                return
            }
        } else {
            // Do not auto-create a bogus empty/pre-login session while sitting on Cloudflare /login!
            if (!liveHasStrongAuth && (isUnauthGate || site.id in STRICT_AUTH_SITE_IDS || cookiePairCount < 2)) {
                return
            }
        }

        val hint = liveAccountHints[siteId]
        val cookieIdentity = extractIdentityFromCookies(combinedCookie, originMap)
        val resolvedIdentifier = hint?.identifier ?: cookieIdentity
        val resolvedFullName = hint?.fullName.orEmpty()
        val fp = shortCookieFingerprint(combinedCookie, originMap)

        val updated = _sites.value.map { item ->
            if (item.id != siteId) item
            else if (activeId != null) {
                val updatedSessions = item.sessions.map { s ->
                    if (s.id == activeId) {
                        val isPlaceholder = isGenericSessionPlaceholder(s.displayName, s.accountEmail, item.name)
                        val nextDisplay = if (resolvedIdentifier != null && isPlaceholder) {
                            resolvedIdentifier
                        } else {
                            s.displayName
                        }
                        val nextSubtitle = when {
                            resolvedIdentifier != null && isPlaceholder ->
                                buildAccountSubtitle(item.name, resolvedIdentifier, resolvedFullName)
                            resolvedIdentifier != null &&
                                (s.accountEmail.isBlank() ||
                                    s.accountEmail.equals("Sesi WebView Aktif", ignoreCase = true) ||
                                    s.accountEmail.startsWith("Cookie ")) ->
                                resolvedIdentifier
                            else -> s.accountEmail
                        }
                        s.copy(
                            displayName = nextDisplay,
                            accountEmail = nextSubtitle,
                            cookieHeader = combinedCookie,
                            originCookies = mergeOriginMaps(s.originCookies, originMap),
                            lastUsedMillis = System.currentTimeMillis()
                        )
                    } else s
                }
                item.copy(sessions = updatedSessions)
            } else {
                val nextIndex = item.sessions.size + 1
                val autoDisplayName = resolvedIdentifier ?: "${item.name} · Akun #$nextIndex ($fp)"
                val autoAccountEmail = if (resolvedIdentifier != null) {
                    buildAccountSubtitle(item.name, resolvedIdentifier, resolvedFullName)
                } else {
                    "Cookie $fp · Ketuk pensil untuk ubah"
                }
                val newSession = CookieSession(
                    id = UUID.randomUUID().toString(),
                    displayName = autoDisplayName,
                    accountEmail = autoAccountEmail,
                    cookieHeader = combinedCookie,
                    originCookies = originMap,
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

    fun getDetectedAccountHint(siteId: String): String? = liveAccountHints[siteId]?.identifier

    fun recordLiveAccountIdentity(
        siteId: String,
        rawIdentifier: String,
        rawFullName: String = "",
        fromTypedHint: Boolean = false
    ) {
        val cleanId = sanitizeAccountIdentifier(rawIdentifier) ?: return
        val cleanFull = rawFullName.trim().take(60)
        val existingHint = liveAccountHints[siteId]
        if (fromTypedHint && existingHint?.isVerified == true) {
            return
        }
        liveAccountHints[siteId] = AccountIdentityHint(
            identifier = cleanId,
            fullName = if (cleanFull.isNotBlank()) cleanFull else existingHint?.fullName.orEmpty(),
            isVerified = !fromTypedHint
        )

        val site = _sites.value.find { it.id == siteId } ?: return
        val activeId = site.activeSessionId ?: return
        val activeSession = site.sessions.find { it.id == activeId } ?: return
        val isPlaceholder = isGenericSessionPlaceholder(activeSession.displayName, activeSession.accountEmail, site.name)
        if (fromTypedHint && !isPlaceholder) {
            return
        }

        val customLabel = !isPlaceholder &&
            !activeSession.displayName.contains("@") &&
            !activeSession.displayName.startsWith("@") &&
            !activeSession.displayName.startsWith("u/")
        val targetDisplay = if (customLabel) activeSession.displayName else cleanId
        val targetEmail = if (customLabel) {
            cleanId
        } else {
            buildAccountSubtitle(site.name, cleanId, cleanFull)
        }

        if (activeSession.displayName == targetDisplay && activeSession.accountEmail == targetEmail) {
            return
        }

        val updated = _sites.value.map { item ->
            if (item.id != siteId) item
            else item.copy(
                sessions = item.sessions.map { s ->
                    if (s.id == activeId) {
                        s.copy(
                            displayName = targetDisplay,
                            accountEmail = targetEmail
                        )
                    } else s
                }
            )
        }
        _sites.value = updated
        saveVaultSync(updated)
    }

    suspend fun saveNewSessionFromLiveWebView(
        siteId: String,
        displayName: String,
        accountEmail: String,
        liveUrl: String? = null
    ): Boolean = withContext(Dispatchers.Main) {
        val site = _sites.value.find { it.id == siteId } ?: return@withContext false
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return@withContext false
        runCatching { cm.flush() }

        val (originMap, combinedCookie) = captureLiveCookiesByOrigin(cm, site, liveUrl)
        if (combinedCookie.isBlank()) {
            return@withContext false
        }

        val detected = liveAccountHints[siteId]?.identifier ?: extractIdentityFromCookies(combinedCookie, originMap)
        val fp = shortCookieFingerprint(combinedCookie, originMap)
        val cleanName = displayName.trim()
        val cleanEmail = accountEmail.trim()
        val resolvedEmail = cleanEmail.ifBlank {
            detected ?: "Cookie $fp · ${site.domain}"
        }
        val resolvedName = cleanName.ifBlank {
            detected ?: "${site.name} · Akun #${site.sessions.size + 1} ($fp)"
        }

        val newId = UUID.randomUUID().toString()
        val newSession = CookieSession(
            id = newId,
            displayName = resolvedName,
            accountEmail = resolvedEmail,
            cookieHeader = combinedCookie,
            originCookies = originMap,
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
        true
    }

    fun ensureActiveSessionLoaded(siteId: String) {
        val site = _sites.value.find { it.id == siteId } ?: return
        val activeSession = site.sessions.find { it.id == site.activeSessionId } ?: return
        if (activeSession.cookieHeader.isBlank() && activeSession.originCookies.isEmpty()) return

        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        val (liveOriginMap, liveCombined) = captureLiveCookiesByOrigin(cm, site, site.url)

        val liveHasAuth = hasStrongSessionCookie(site.id, liveCombined, liveOriginMap)
        val savedHasAuth = hasStrongSessionCookie(site.id, activeSession.cookieHeader, activeSession.originCookies)

        // Inject stored session cookies whenever live WebView lacks the saved session's cookies
        if (liveCombined.isBlank() || (savedHasAuth && !liveHasAuth)) {
            injectSessionCookies(cm, site, activeSession)
            runCatching { cm.flush() }
        }
    }

    suspend fun switchSession(siteId: String, sessionId: String): Boolean =
        withContext(Dispatchers.Main) {
            val site = _sites.value.find { it.id == siteId } ?: return@withContext false
            val targetSession = site.sessions.find { it.id == sessionId } ?: return@withContext false
            liveAccountHints.remove(siteId)

            val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return@withContext false
            cm.setAcceptCookie(true)
            runCatching { cm.flush() }

            // Snapshot current active session before clearing, protecting against logged-out overwrites
            val currentActiveId = site.activeSessionId
            val currentActiveSession = site.sessions.find { it.id == currentActiveId }
            val (liveOriginMap, liveCombined) = captureLiveCookiesByOrigin(cm, site, site.url)

            val canSnapshotCurrent = currentActiveSession != null &&
                currentActiveId != sessionId &&
                liveCombined.isNotBlank() &&
                (
                    hasStrongSessionCookie(site.id, liveCombined, liveOriginMap) ||
                        !hasStrongSessionCookie(
                            site.id,
                            currentActiveSession.cookieHeader,
                            currentActiveSession.originCookies
                        )
                    )

            val originsToClear = (originsForSite(site) + targetSession.originCookies.keys).distinct()
            clearSiteCookiesAndStorage(cm, site, originsToClear)
            injectSessionCookies(cm, site, targetSession)
            runCatching { cm.flush() }

            val updated = _sites.value.map { item ->
                if (item.id != siteId) item
                else {
                    val updatedSessions = item.sessions.map { s ->
                        when (s.id) {
                            sessionId -> s.copy(isActive = true, lastUsedMillis = System.currentTimeMillis())
                            currentActiveId -> if (canSnapshotCurrent) {
                                s.copy(
                                    isActive = false,
                                    cookieHeader = liveCombined,
                                    originCookies = mergeOriginMaps(s.originCookies, liveOriginMap)
                                )
                            } else {
                                s.copy(isActive = false)
                            }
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

    suspend fun prepareFreshLoginSession(siteId: String): Boolean =
        withContext(Dispatchers.Main) {
            val site = _sites.value.find { it.id == siteId } ?: return@withContext false
            liveAccountHints.remove(siteId)
            val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return@withContext false
            cm.setAcceptCookie(true)
            runCatching { cm.flush() }

            // Preserve the current active session before clearing the live browser sandbox
            val currentActiveId = site.activeSessionId
            val currentActiveSession = site.sessions.find { it.id == currentActiveId }
            val (liveOriginMap, liveCombined) = captureLiveCookiesByOrigin(cm, site, site.url)
            val canSnapshotCurrent = currentActiveSession != null &&
                liveCombined.isNotBlank() &&
                (
                    hasStrongSessionCookie(site.id, liveCombined, liveOriginMap) ||
                        !hasStrongSessionCookie(
                            site.id,
                            currentActiveSession.cookieHeader,
                            currentActiveSession.originCookies
                        )
                    )

            clearSiteCookiesAndStorage(cm, site, originsForSite(site))
            runCatching { cm.flush() }

            val updated = _sites.value.map { item ->
                if (item.id != siteId) item
                else {
                    val updatedSessions = item.sessions.map { s ->
                        if (s.id == currentActiveId && canSnapshotCurrent) {
                            s.copy(
                                isActive = false,
                                cookieHeader = liveCombined,
                                originCookies = mergeOriginMaps(s.originCookies, liveOriginMap)
                            )
                        } else {
                            s.copy(isActive = false)
                        }
                    }
                    item.copy(sessions = updatedSessions, activeSessionId = null)
                }
            }
            _sites.value = updated
            withContext(Dispatchers.IO) { saveVaultSync(updated) }
            true
        }

    private fun clearSiteCookiesAndStorage(
        cm: CookieManager,
        site: SiteShortcut,
        origins: List<String>
    ) {
        val allDomains = allDomainsForSite(site)
        origins.forEach { originUrl ->
            val isHttps = originUrl.startsWith("https://", ignoreCase = true)
            val host = extractHost(originUrl).orEmpty()
            val matchingDomains = allDomains.filter { d ->
                host == d || host.endsWith(".$d")
            }.ifEmpty { listOf(site.domain) }

            val existing = runCatching { cm.getCookie(originUrl).orEmpty() }.getOrDefault("")
            parseCookiePairs(existing).keys.forEach { name ->
                buildClearCookieStrings(
                    name = name,
                    domains = matchingDomains,
                    isHttps = isHttps
                ).forEach { setCookieLine ->
                    runCatching { cm.setCookie(originUrl, setCookieLine) }
                }
            }
            runCatching { WebStorage.getInstance().deleteOrigin(originUrl) }
        }
    }

    private fun injectSessionCookies(
        cm: CookieManager,
        site: SiteShortcut,
        session: CookieSession
    ) {
        cm.setAcceptCookie(true)
        if (session.originCookies.isNotEmpty()) {
            session.originCookies.forEach { (originUrl, header) ->
                val host = extractHost(originUrl).orEmpty()
                val apexDomain = allDomainsForSite(site).firstOrNull { d ->
                    host == d || host.endsWith(".$d")
                } ?: site.domain
                parseCookiePairs(header).forEach { (name, value) ->
                    buildSetCookieStrings(
                        originUrl = originUrl,
                        apexDomain = apexDomain,
                        name = name,
                        value = value,
                        allowDomainScope = host == apexDomain
                    ).forEach { cookieLine ->
                        runCatching { cm.setCookie(originUrl, cookieLine) }
                    }
                }
            }
            return
        }

        // Legacy fallback when only a single flat cookieHeader is stored
        if (session.cookieHeader.isBlank()) return
        val primaryOrigin = normalizeOrigin(site.url) ?: "https://${site.domain}"
        val pairs = parseCookiePairs(session.cookieHeader)
        pairs.forEach { (name, value) ->
            if (name.startsWith("__Host-")) {
                originsForSite(site).forEach { originUrl ->
                    buildSetCookieStrings(
                        originUrl = originUrl,
                        apexDomain = site.domain,
                        name = name,
                        value = value,
                        allowDomainScope = false
                    ).forEach { cookieLine ->
                        runCatching { cm.setCookie(originUrl, cookieLine) }
                    }
                }
            } else {
                buildSetCookieStrings(
                    originUrl = primaryOrigin,
                    apexDomain = site.domain,
                    name = name,
                    value = value,
                    allowDomainScope = true
                ).forEach { cookieLine ->
                    runCatching { cm.setCookie(primaryOrigin, cookieLine) }
                }
            }
        }
    }

    fun deleteSession(siteId: String, sessionId: String) {
        val targetSite = _sites.value.find { it.id == siteId }
        val activeTargetSite = targetSite?.takeIf { it.activeSessionId == sessionId }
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

        if (activeTargetSite != null) {
            val cm = runCatching { CookieManager.getInstance() }.getOrNull()
            if (cm != null) {
                val nextSession = updated.find { it.id == siteId }?.let { s ->
                    s.sessions.find { it.id == s.activeSessionId }
                }
                clearSiteCookiesAndStorage(cm, activeTargetSite, originsForSite(activeTargetSite))
                if (nextSession != null) {
                    injectSessionCookies(cm, activeTargetSite, nextSession)
                }
                runCatching { cm.flush() }
            }
        }
    }

    fun renameSession(siteId: String, sessionId: String, newDisplayName: String, newAccountEmail: String = "") {
        val trimmedName = newDisplayName.trim()
        val trimmedEmail = newAccountEmail.trim()
        if (trimmedName.isBlank() && trimmedEmail.isBlank()) return
        val updated = _sites.value.map { item ->
            if (item.id != siteId) item
            else {
                item.copy(
                    sessions = item.sessions.map { s ->
                        if (s.id == sessionId) {
                            s.copy(
                                displayName = trimmedName.ifBlank { s.displayName },
                                accountEmail = trimmedEmail.ifBlank { s.accountEmail }
                            )
                        } else s
                    }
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
        val host = runCatching { Uri.parse(cleanUrl).host.orEmpty() }.getOrDefault("")
        val domain = host.removePrefix("www.").removePrefix("m.").ifBlank { cleanUrl }
        val resolvedName = name.trim().ifBlank { domain.substringBefore(".").replaceFirstChar { it.uppercase() } }
        val newSite = SiteShortcut(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = resolvedName,
            badgeChar = resolvedName.take(1).uppercase().ifBlank { "W" },
            url = cleanUrl,
            domain = domain,
            showInBubble = showInBubble,
            sessions = emptyList(),
            activeSessionId = null
        )
        val updated = _sites.value + newSite
        _sites.value = updated
        saveVaultSync(updated)
    }

    fun removeCustomSite(siteId: String) {
        if (siteId in defaultSiteIds) {
            return
        }
        val updated = _sites.value.filterNot { it.id == siteId }
        _sites.value = updated
        saveVaultSync(updated)
    }

    companion object {
        private val STRICT_AUTH_SITE_IDS = setOf(
            "chatgpt", "claude", "youtube", "facebook", "instagram", "x", "github", "reddit"
        )

        private val SITE_RELATED_ORIGINS: Map<String, List<String>> = mapOf(
            "chatgpt" to listOf(
                "https://chatgpt.com",
                "https://auth.openai.com",
                "https://openai.com",
                "https://chat.openai.com"
            ),
            "claude" to listOf(
                "https://claude.ai",
                "https://anthropic.com",
                "https://accounts.anthropic.com",
                "https://console.anthropic.com",
                "https://platform.claude.com"
            ),
            "youtube" to listOf(
                "https://m.youtube.com",
                "https://www.youtube.com",
                "https://youtube.com",
                "https://accounts.youtube.com"
            ),
            "facebook" to listOf(
                "https://m.facebook.com",
                "https://www.facebook.com",
                "https://facebook.com"
            ),
            "instagram" to listOf(
                "https://www.instagram.com",
                "https://instagram.com"
            ),
            "tiktok" to listOf(
                "https://www.tiktok.com",
                "https://m.tiktok.com",
                "https://tiktok.com"
            ),
            "x" to listOf(
                "https://x.com",
                "https://twitter.com"
            ),
            "github" to listOf(
                "https://github.com",
                "https://gist.github.com"
            ),
            "reddit" to listOf(
                "https://www.reddit.com",
                "https://reddit.com",
                "https://accounts.reddit.com"
            ),
            "threads" to listOf(
                "https://www.threads.net",
                "https://threads.net",
                "https://www.threads.com",
                "https://threads.com"
            )
        )

        private val SITE_AUTH_DOMAINS: Map<String, List<String>> = mapOf(
            "chatgpt" to listOf("chatgpt.com", "openai.com"),
            "claude" to listOf("claude.ai", "anthropic.com"),
            "youtube" to listOf("youtube.com", "youtu.be"),
            "x" to listOf("x.com", "twitter.com"),
            "threads" to listOf("threads.net", "threads.com")
        )

        private val STRONG_AUTH_COOKIE_NAMES = setOf(
            "sessionkey",
            "lastactiveorg",
            "claude_session",
            "ajs_user_id",
            "__secure-next-auth.session-token",
            "__secure-next-auth.session-token.0",
            "__secure-next-auth.session-token.1",
            "next-auth.session-token",
            "__secure-authjs.session-token",
            "__secure-authjs.session-token.0",
            "oai-h",
            "auth0",
            "auth0_compat",
            "sid",
            "sapisid",
            "login_info",
            "c_user",
            "xs",
            "sessionid",
            "ds_user_id",
            "auth_token",
            "user_session",
            "__host-user_session_same_site",
            "reddit_session",
            "token_v2"
        )

        fun extractHost(url: String?): String? {
            if (url.isNullOrBlank()) return null
            val host = runCatching { Uri.parse(url).host }.getOrNull()
                ?: runCatching { java.net.URI(url).host }.getOrNull()
            return host?.lowercase()?.takeIf { it.isNotBlank() }
        }

        fun normalizeOrigin(url: String?): String? {
            if (url.isNullOrBlank()) return null
            val parsed = runCatching { Uri.parse(url) }.getOrNull()
            val scheme = parsed?.scheme?.lowercase()
            val host = parsed?.host?.lowercase()
            if (!scheme.isNullOrBlank() && !host.isNullOrBlank() && (scheme == "https" || scheme == "http")) {
                return "$scheme://$host"
            }
            val javaUri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
            val jScheme = javaUri.scheme?.lowercase() ?: return null
            val jHost = javaUri.host?.lowercase() ?: return null
            return if (jScheme == "https" || jScheme == "http") "$jScheme://$jHost" else null
        }

        fun allDomainsForSite(site: SiteShortcut): List<String> {
            val base = site.domain.lowercase().removePrefix("www.")
            val extras = SITE_AUTH_DOMAINS[site.id].orEmpty()
            return (listOf(base) + extras).distinct()
        }

        fun hostMatchesDomains(host: String, domains: List<String>): Boolean {
            val cleanHost = host.lowercase()
            return domains.any { d ->
                val cleanDomain = d.lowercase().removePrefix(".")
                cleanHost == cleanDomain || cleanHost.endsWith(".$cleanDomain")
            }
        }

        fun originsForSite(site: SiteShortcut, extraUrl: String? = null): List<String> {
            val list = linkedSetOf<String>()
            normalizeOrigin(extraUrl)?.let { list.add(it) }
            normalizeOrigin(site.url)?.let { list.add(it) }
            SITE_RELATED_ORIGINS[site.id].orEmpty().forEach { list.add(it) }
            list.add("https://${site.domain}")
            if (!site.domain.startsWith("www.")) {
                list.add("https://www.${site.domain}")
            }
            return list.toList()
        }

        fun parseCookiePairs(cookieHeader: String): LinkedHashMap<String, String> {
            val out = LinkedHashMap<String, String>()
            if (cookieHeader.isBlank()) return out
            cookieHeader.split(";").forEach { segment ->
                val trimmed = segment.trim()
                val eqIdx = trimmed.indexOf('=')
                if (eqIdx > 0) {
                    val name = trimmed.substring(0, eqIdx).trim()
                    val value = trimmed.substring(eqIdx + 1).trim()
                    if (name.isNotEmpty()) {
                        out[name] = value
                    }
                }
            }
            return out
        }

        fun buildSetCookieStrings(
            originUrl: String,
            apexDomain: String,
            name: String,
            value: String,
            allowDomainScope: Boolean = true
        ): List<String> {
            if (name.isBlank()) return emptyList()
            val isHttps = originUrl.startsWith("https://", ignoreCase = true)

            // RFC 6265bis: __Host- cookies MUST have Secure, Path=/, and MUST NOT specify Domain=
            if (name.startsWith("__Host-")) {
                if (!isHttps) return emptyList()
                return listOf("$name=$value; Path=/; Secure")
            }

            // RFC 6265bis: __Secure- cookies MUST include the Secure attribute over HTTPS
            if (name.startsWith("__Secure-")) {
                if (!isHttps) return emptyList()
                return if (allowDomainScope && apexDomain.contains(".")) {
                    listOf("$name=$value; Domain=.$apexDomain; Path=/; Secure")
                } else {
                    listOf("$name=$value; Path=/; Secure")
                }
            }

            val securePart = if (isHttps) "; Secure" else ""
            return if (allowDomainScope && apexDomain.contains(".")) {
                listOf("$name=$value; Domain=.$apexDomain; Path=/$securePart")
            } else {
                listOf("$name=$value; Path=/$securePart")
            }
        }

        fun buildClearCookieStrings(
            name: String,
            domains: List<String>,
            isHttps: Boolean
        ): List<String> {
            if (name.isBlank()) return emptyList()
            val expiry = "Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0"
            val out = mutableListOf<String>()
            // Host-only clear (both Secure and non-Secure so all variants get evicted)
            if (isHttps) {
                out.add("$name=; $expiry; Path=/; Secure")
            }
            out.add("$name=; $expiry; Path=/")

            // RFC 6265bis forbids Domain= on __Host- cookies
            if (!name.startsWith("__Host-")) {
                domains.forEach { domain ->
                    val clean = domain.removePrefix(".")
                    if (clean.contains(".")) {
                        if (isHttps) {
                            out.add("$name=; Domain=.$clean; $expiry; Path=/; Secure")
                        }
                        out.add("$name=; Domain=.$clean; $expiry; Path=/")
                    }
                }
            }
            return out
        }

        fun hasStrongSessionCookie(
            siteId: String,
            combinedHeader: String,
            originCookies: Map<String, String> = emptyMap()
        ): Boolean {
            val allNames = linkedSetOf<String>()
            parseCookiePairs(combinedHeader).keys.forEach { allNames.add(it.lowercase()) }
            originCookies.values.forEach { hdr ->
                parseCookiePairs(hdr).keys.forEach { allNames.add(it.lowercase()) }
            }
            if (allNames.isEmpty()) return false
            if (allNames.any { it in STRONG_AUTH_COOKIE_NAMES }) return true
            if (allNames.any { it.contains("session-token") || it.contains("session_token") }) return true

            return when (siteId) {
                "claude" -> "sessionkey" in allNames ||
                    "lastactiveorg" in allNames ||
                    "claude_session" in allNames ||
                    anyStartsWith(allNames, "__secure-session") ||
                    allNames.any { it.contains("session") && !it.startsWith("__cf") }
                "chatgpt" -> anyContains(allNames, "next-auth.session-token") || anyContains(allNames, "authjs.session-token")
                else -> false
            }
        }

        private fun anyStartsWith(names: Set<String>, prefix: String): Boolean =
            names.any { it.startsWith(prefix) }

        private fun anyContains(names: Set<String>, needle: String): Boolean =
            names.any { it.contains(needle) }

        fun looksLikeUnauthenticatedPage(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val lower = url.lowercase()
            return lower.contains("/login") ||
                lower.contains("/signin") ||
                lower.contains("/sign-in") ||
                lower.contains("/auth/") ||
                lower.contains("/oauth") ||
                lower.contains("/logout")
        }

        private fun mergeOriginMaps(
            existing: Map<String, String>,
            incoming: Map<String, String>
        ): Map<String, String> {
            val out = LinkedHashMap<String, String>(existing)
            incoming.forEach { (origin, header) ->
                if (header.isNotBlank()) {
                    out[origin] = header
                }
            }
            return out
        }

        private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,24}""")
        private val NOISY_EMAIL_PREFIXES = setOf(
            "noreply", "no-reply", "donotreply", "do-not-reply", "support", "help",
            "privacy", "legal", "security", "abuse", "postmaster", "admin", "mailer-daemon"
        )
        private val NOISY_EMAIL_DOMAINS = setOf(
            "example.com", "example.org", "example.net", "test.com", "sentry.io",
            "ingest.sentry.io", "localhost", "domain.com", "email.com"
        )

        fun sanitizeAccountIdentifier(raw: String?): String? {
            val text = raw?.trim().orEmpty()
            if (text.isBlank() || text.length > 120) return null
            val emailMatch = EMAIL_REGEX.find(text)?.value?.lowercase()
            if (emailMatch != null) {
                val local = emailMatch.substringBefore("@")
                val domain = emailMatch.substringAfter("@")
                if (local in NOISY_EMAIL_PREFIXES || domain in NOISY_EMAIL_DOMAINS) return null
                return emailMatch
            }
            if ((text.startsWith("@") || text.startsWith("u/")) && text.length in 3..42 && !text.contains(" ")) {
                return text
            }
            return null
        }

        fun isGenericSessionPlaceholder(displayName: String, accountEmail: String, siteName: String): Boolean {
            val name = displayName.trim()
            val email = accountEmail.trim()
            if (email.equals("Sesi WebView Aktif", ignoreCase = true)) return true
            val genericName = name == "$siteName Sesi" ||
                name.startsWith("$siteName · Akun #") ||
                name.startsWith("Sesi ") ||
                name.startsWith("Akun #")
            val genericEmail = email.isBlank() ||
                email.startsWith("Cookie ") ||
                email.startsWith("ID Cookie ") ||
                email.contains("WebView", ignoreCase = true)
            return genericName && genericEmail
        }

        fun buildAccountSubtitle(siteName: String, identifier: String, fullName: String): String {
            val cleanFull = fullName.trim()
            return if (cleanFull.isNotBlank() && !cleanFull.equals(identifier, ignoreCase = true)) {
                "$cleanFull · $siteName"
            } else {
                "$siteName · Akun Terhubung"
            }
        }

        fun shortCookieFingerprint(
            combinedCookie: String,
            originCookies: Map<String, String> = emptyMap()
        ): String {
            val allPairs = linkedMapOf<String, String>()
            parseCookiePairs(combinedCookie).forEach { (k, v) -> allPairs[k] = v }
            originCookies.values.forEach { hdr ->
                parseCookiePairs(hdr).forEach { (k, v) -> allPairs[k] = v }
            }
            val prioritySeed = allPairs.entries.firstOrNull { (k, _) ->
                val low = k.lowercase()
                low in STRONG_AUTH_COOKIE_NAMES || low.contains("session") || low == "c_user" || low == "dotcom_user"
            }?.let { "${it.key}=${it.value}" } ?: combinedCookie.ifBlank { originCookies.values.joinToString(";") }

            val crc = java.util.zip.CRC32()
            crc.update(prioritySeed.toByteArray(Charsets.UTF_8))
            val num = (crc.value and 0xFFFFL).toInt()
            return num.toString(16).uppercase().padStart(4, '0')
        }

        fun extractIdentityFromCookies(
            combinedCookie: String,
            originCookies: Map<String, String> = emptyMap()
        ): String? {
            val allPairs = linkedMapOf<String, String>()
            originCookies.values.forEach { hdr ->
                parseCookiePairs(hdr).forEach { (k, v) -> allPairs[k] = v }
            }
            parseCookiePairs(combinedCookie).forEach { (k, v) -> allPairs[k] = v }
            if (allPairs.isEmpty()) return null

            // 1. Direct email scan inside decoded cookie values & JWT payloads
            for ((key, rawVal) in allPairs) {
                val decoded = runCatching { java.net.URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
                sanitizeAccountIdentifier(decoded)?.let { return it }

                // Check JWT body if cookie value is header.payload.signature
                val parts = decoded.split(".")
                if (parts.size == 3 && parts[1].length >= 12) {
                    val jsonText = runCatching {
                        val b = android.util.Base64.decode(
                            parts[1],
                            android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
                        )
                        String(b, Charsets.UTF_8)
                    }.getOrNull()
                    if (!jsonText.isNullOrBlank()) {
                        runCatching {
                            val obj = JSONObject(jsonText)
                            val candidate = obj.optString("email", "").ifBlank {
                                obj.optJSONObject("user")?.optString("email", "").orEmpty()
                            }.ifBlank {
                                obj.optString("preferred_username", "")
                            }.ifBlank {
                                obj.optString("upn", "")
                            }.ifBlank {
                                obj.optString("login", "").let { if (it.isNotBlank()) "@$it" else "" }
                            }
                            sanitizeAccountIdentifier(candidate)?.let { return it }
                        }
                    }
                }

                // 2. GitHub plain cookie: dotcom_user=<username>
                if (key.equals("dotcom_user", ignoreCase = true) && decoded.isNotBlank()) {
                    val handle = if (decoded.startsWith("@")) decoded else "@$decoded"
                    sanitizeAccountIdentifier(handle)?.let { return it }
                }
            }
            return null
        }
    }
}

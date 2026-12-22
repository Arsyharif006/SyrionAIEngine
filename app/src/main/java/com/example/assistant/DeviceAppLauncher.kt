package com.example.assistant

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import java.net.URLEncoder

private const val LAUNCHER_TAG = "DeviceAppLauncher"

data class InstalledAppInfo(
    val label: String,
    val packageName: String
)

data class DeviceExecutionResult(
    val launched: Boolean,
    val message: String,
    val needsAccessibilitySetup: Boolean = false
)

object DeviceAppLauncher {

    private val APP_ALIASES = mapOf(
        "wa" to listOf("whatsapp", "whatsapp business"),
        "watsap" to listOf("whatsapp"),
        "whats app" to listOf("whatsapp"),
        "ig" to listOf("instagram"),
        "insta" to listOf("instagram"),
        "yt" to listOf("youtube"),
        "yutub" to listOf("youtube"),
        "tt" to listOf("tiktok"),
        "tik tok" to listOf("tiktok"),
        "fb" to listOf("facebook"),
        "tele" to listOf("telegram"),
        "tg" to listOf("telegram"),
        "ml" to listOf("mobile legends", "mobile legends: bang bang"),
        "mlbb" to listOf("mobile legends", "mobile legends: bang bang"),
        "mobile legend" to listOf("mobile legends", "mobile legends: bang bang"),
        "ff" to listOf("free fire", "garena free fire"),
        "pubg" to listOf("pubg mobile"),
        "codm" to listOf("call of duty"),
        "genshin" to listOf("genshin impact"),
        "galeri" to listOf("gallery", "photos", "google photos", "galeri"),
        "kamera" to listOf("camera", "kamera"),
        "kalkulator" to listOf("calculator", "kalkulator"),
        "pengaturan" to listOf("settings", "setelan"),
        "telepon" to listOf("phone", "telepon", "dialer"),
        "maps" to listOf("google maps", "maps"),
        "chrome" to listOf("chrome", "google chrome"),
        "spotify" to listOf("spotify"),
        "discord" to listOf("discord"),
        "roblox" to listOf("roblox"),
        "shopee" to listOf("shopee"),
        "tokopedia" to listOf("tokopedia"),
        "gojek" to listOf("gojek"),
        "grab" to listOf("grab")
    )

    fun listInstalledApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }.getOrDefault(emptyList())

        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.isBlank()) return@mapNotNull null
                InstalledAppInfo(label = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    private fun normalizeAlphaNum(text: String): String {
        return text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun resolveInstalledApp(context: Context, appQuery: String): InstalledAppInfo? {
        val clean = normalizeAlphaNum(appQuery)
        if (clean.isBlank()) return null

        val apps = listInstalledApps(context)
        val candidateNames = buildList {
            add(clean)
            APP_ALIASES[clean]?.forEach { add(normalizeAlphaNum(it)) }
        }.distinct()

        // Exact package-aware fast matches
        if (clean in setOf("wa", "whatsapp", "watsap", "whats app")) {
            apps.firstOrNull { it.packageName == "com.whatsapp" || it.packageName == "com.whatsapp.w4b" }
                ?.let { return it }
        }
        if (clean in setOf("yt", "youtube", "yutub")) {
            apps.firstOrNull { it.packageName == "com.google.android.youtube" }?.let { return it }
        }
        if (clean in setOf("ig", "instagram", "insta")) {
            apps.firstOrNull { it.packageName == "com.instagram.android" }?.let { return it }
        }

        // 1. Exact label match (normalized)
        for (target in candidateNames) {
            apps.firstOrNull { normalizeAlphaNum(it.label) == target }?.let { return it }
        }
        // 2. Prefix match
        for (target in candidateNames) {
            apps.firstOrNull { normalizeAlphaNum(it.label).startsWith(target) }?.let { return it }
        }
        // 3. Substring match
        for (target in candidateNames) {
            apps.firstOrNull { normalizeAlphaNum(it.label).contains(target) }?.let { return it }
        }
        // 4. All-token match (e.g., "mobile legends" matches "Mobile Legends: Bang Bang")
        for (target in candidateNames) {
            val tokens = target.split(" ").filter { it.length >= 2 }
            if (tokens.size >= 2) {
                apps.firstOrNull { app ->
                    val normLabel = normalizeAlphaNum(app.label)
                    tokens.all { normLabel.contains(it) }
                }?.let { return it }
            }
        }
        // 5. Package name match
        return apps.firstOrNull { app ->
            val pkgLow = app.packageName.lowercase()
            candidateNames.any { pkgLow.contains(it.replace(" ", "")) }
        }
    }

    fun executeDeviceCommand(context: Context, plan: DeviceCommandPlan): DeviceExecutionResult {
        val resolvedApp = resolveInstalledApp(context, plan.appQuery)
        if (resolvedApp == null) {
            return DeviceExecutionResult(
                launched = false,
                message = "Aplikasi \"${plan.appQuery}\" belum ditemukan terpasang di perangkat ini."
            )
        }

        val pkg = resolvedApp.packageName
        val hasDeepStep = plan.chatTarget.isNotBlank() || plan.tabTarget.isNotBlank() ||
            (plan.searchQuery.isNotBlank() && pkg != "com.google.android.youtube")
        val a11yReady = SyrionAccessibilityService.isEnabled()

        // Queue multi-step UI automation if any follow-up step is needed
        if (plan.searchQuery.isNotBlank() || plan.chatTarget.isNotBlank() || plan.tabTarget.isNotBlank()) {
            SyrionAccessibilityService.enqueueTask(
                AutomationTask(
                    targetPackage = pkg,
                    searchQuery = if (pkg == "com.google.android.youtube") "" else plan.searchQuery,
                    chatTarget = plan.chatTarget,
                    tabTarget = plan.tabTarget,
                    preferChannel = plan.preferChannel
                )
            )
        }

        val started = launchSpecificOrDefaultIntent(context, resolvedApp, plan)
        if (!started) {
            return DeviceExecutionResult(
                launched = false,
                message = "Gagal membuka ${resolvedApp.label}. Pastikan izin Overlay atau Aksesibilitas Syrion aktif."
            )
        }

        val summary = buildString {
            append("Membuka ${resolvedApp.label}")
            if (plan.searchQuery.isNotBlank()) append(" dan mencari \"${plan.searchQuery}\"")
            if (plan.tabTarget.isNotBlank()) append(" lalu beralih ke tab ${plan.tabTarget}")
            if (plan.chatTarget.isNotBlank()) append(" lalu membuka chat \"${plan.chatTarget}\"")
            if (hasDeepStep && !a11yReady) {
                append(". Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar langkah di dalam aplikasi berjalan otomatis.")
            }
        }
        return DeviceExecutionResult(
            launched = true,
            message = summary,
            needsAccessibilitySetup = hasDeepStep && !a11yReady
        )
    }

    private fun launchSpecificOrDefaultIntent(
        context: Context,
        app: InstalledAppInfo,
        plan: DeviceCommandPlan
    ): Boolean {
        val pkg = app.packageName
        // 1. YouTube direct search deep link
        if (pkg == "com.google.android.youtube" && plan.searchQuery.isNotBlank()) {
            val encoded = URLEncoder.encode(plan.searchQuery, "UTF-8")
            val ytIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (tryStartActivity(context, ytIntent)) return true

            val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage(pkg)
                putExtra("query", plan.searchQuery)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStartActivity(context, searchIntent)) return true
        }

        // 2. Instagram Reels deep link (with AccessibilityService backup)
        if (pkg == "com.instagram.android" && plan.tabTarget.equals("reels", ignoreCase = true)) {
            val reelsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/reels/")).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (tryStartActivity(context, reelsIntent)) return true
        }

        // 3. Generic app launcher
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        } ?: return false
        return tryStartActivity(context, launchIntent)
    }

    private fun tryStartActivity(context: Context, intent: Intent): Boolean {
        // AccessibilityService context is exempt from Android background activity launch restrictions
        val a11yContext = SyrionAccessibilityService.getInstance()
        if (a11yContext != null) {
            val ok = runCatching {
                a11yContext.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.onFailure { e ->
            Log.w(LAUNCHER_TAG, "Failed starting intent ${intent.data ?: intent.component}", e)
        }.getOrDefault(false)
    }
}

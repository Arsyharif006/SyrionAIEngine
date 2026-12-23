package com.example.assistant

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.util.Log
import com.example.data.AppControlRepository
import java.net.URLEncoder
import java.util.Locale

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
                val label = info.loadLabel(pm).toString().trim()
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

    fun executeDeviceCommand(
        context: Context,
        plan: DeviceCommandPlan,
        onCloseSyrionBrowserTabs: (() -> Unit)? = null,
        onAsyncFeedback: ((String) -> Unit)? = null
    ): DeviceExecutionResult {
        val a11y = SyrionAccessibilityService.getInstance()

        when (plan.actionType) {
            DeviceActionType.CLOSE_ALL_TABS -> {
                onCloseSyrionBrowserTabs?.invoke()
                if (a11y != null) {
                    a11y.executeCloseAllTabs { _, msg -> onAsyncFeedback?.invoke(msg) }
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Menutup semua tab aplikasi dan browser..."
                    )
                }
                return DeviceExecutionResult(
                    launched = true,
                    message = "Tab browser Syrion ditutup. Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas untuk membersihkan semua tab HP.",
                    needsAccessibilitySetup = true
                )
            }

            DeviceActionType.CLOSE_APP -> {
                if (a11y != null) {
                    a11y.executeCloseApp(plan.appQuery) { _, msg -> onAsyncFeedback?.invoke(msg) }
                    val label = plan.appQuery.ifBlank { "aplikasi aktif" }
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Menutup $label..."
                    )
                }
                return DeviceExecutionResult(
                    launched = false,
                    message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa menutup aplikasi otomatis.",
                    needsAccessibilitySetup = true
                )
            }

            DeviceActionType.TYPE_IN_CHAT -> {
                if (plan.awaitDictationPrompt) {
                    return if (a11y != null) {
                        DeviceExecutionResult(
                            launched = true,
                            message = "Siap mengetik ke chat! Ucapkan pesan yang ingin diketik..."
                        )
                    } else {
                        DeviceExecutionResult(
                            launched = false,
                            message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa mengetik di WhatsApp.",
                            needsAccessibilitySetup = true
                        )
                    }
                }
                if (a11y != null) {
                    a11y.executeTypeInActiveChat(plan.typeText) { _, msg -> onAsyncFeedback?.invoke(msg) }
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Mengetikkan ke chat: \"${plan.typeText}\""
                    )
                }
                return DeviceExecutionResult(
                    launched = false,
                    message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa mengetik di chat.",
                    needsAccessibilitySetup = true
                )
            }

            DeviceActionType.OPEN_REELS -> {
                val targetTab = plan.tabTarget.ifBlank { "reels" }
                val targetPkg = if (targetTab.equals("shorts", ignoreCase = true)) {
                    "com.google.android.youtube"
                } else {
                    "com.instagram.android"
                }
                val blockRes = AppControlRepository.get(context).checkPackageBlocked(targetPkg)
                if (blockRes.blocked) {
                    return DeviceExecutionResult(
                        launched = false,
                        message = "${blockRes.appLabel} sedang dikunci oleh Syrion (${blockRes.reason})."
                    )
                }
                if (a11y != null) {
                    a11y.executeSwitchToReelsOrShorts(targetTab) { ok, msg ->
                        if (!ok) {
                            val fallbackApp = if (targetTab.equals("shorts", ignoreCase = true)) "youtube" else "instagram"
                            val fallbackPlan = DeviceCommandPlan(appQuery = fallbackApp, tabTarget = targetTab)
                            val fallbackRes = executeDeviceCommand(context, fallbackPlan)
                            onAsyncFeedback?.invoke(fallbackRes.message)
                        } else {
                            onAsyncFeedback?.invoke(msg)
                        }
                    }
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Membuka ${targetTab.replaceFirstChar { it.uppercase() }}..."
                    )
                }
                val fallbackApp = if (targetTab.equals("shorts", ignoreCase = true)) "youtube" else "instagram"
                return executeDeviceCommand(
                    context = context,
                    plan = DeviceCommandPlan(appQuery = fallbackApp, tabTarget = targetTab)
                )
            }

            DeviceActionType.SCROLL_SHORT_VIDEO -> {
                if (plan.tabTarget == "youtube_home") {
                    return DeviceExecutionResult(
                        launched = false,
                        message = "Perintah scroll hanya aktif untuk Instagram Reels dan YouTube Shorts, bukan Beranda YouTube."
                    )
                }
                if (a11y != null) {
                    a11y.executeScrollShortVideo(
                        directionDown = plan.scrollDirection >= 0,
                        requestedTarget = plan.tabTarget
                    ) { _, msg -> onAsyncFeedback?.invoke(msg) }
                    val message = when (plan.tabTarget) {
                        "reels" -> "Menggulir Reels ke ${if (plan.scrollDirection >= 0) "berikutnya" else "sebelumnya"}..."
                        "shorts" -> "Menggulir Shorts ke ${if (plan.scrollDirection >= 0) "berikutnya" else "sebelumnya"}..."
                        else -> "Menggulir layar ${if (plan.scrollDirection >= 0) "ke bawah" else "ke atas"}..."
                    }
                    return DeviceExecutionResult(
                        launched = true,
                        message = message
                    )
                }
                return DeviceExecutionResult(
                    launched = false,
                    message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa menggulir layar otomatis.",
                    needsAccessibilitySetup = true
                )
            }

            DeviceActionType.SET_ALARM -> {
                if (plan.alarmHour !in 0..23) {
                    return DeviceExecutionResult(
                        launched = false,
                        message = "Sebutkan jam alarm yang diinginkan, misalnya \"Set alarm jam 5 pagi label Sahur\"."
                    )
                }
                val mins = plan.alarmMinutes.coerceIn(0, 59)
                val baseIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, plan.alarmHour)
                    putExtra(AlarmClock.EXTRA_MINUTES, mins)
                    if (plan.alarmLabel.isNotBlank()) {
                        putExtra(AlarmClock.EXTRA_MESSAGE, plan.alarmLabel)
                    }
                    if (plan.alarmDays.isNotEmpty()) {
                        putExtra(AlarmClock.EXTRA_DAYS, ArrayList(plan.alarmDays))
                    }
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = tryStartActivity(context, baseIntent) ||
                    tryStartActivity(context, Intent(baseIntent).apply { putExtra(AlarmClock.EXTRA_SKIP_UI, false) })
                val timeStr = String.format(Locale.US, "%02d:%02d", plan.alarmHour, mins)
                val labelPart = if (plan.alarmLabel.isNotBlank()) " (${plan.alarmLabel})" else ""
                val daysPart = if (plan.alarmDays.isNotEmpty()) " berulang" else ""
                return if (launched) {
                    DeviceExecutionResult(
                        launched = true,
                        message = "Menyetel alarm pukul $timeStr$labelPart$daysPart."
                    )
                } else {
                    DeviceExecutionResult(
                        launched = false,
                        message = "Aplikasi Jam untuk menyetel alarm tidak ditemukan di perangkat ini."
                    )
                }
            }

            DeviceActionType.SET_TIMER -> {
                if (plan.timerSeconds <= 0) {
                    return DeviceExecutionResult(
                        launched = false,
                        message = "Sebutkan durasi timer, misalnya \"Set timer 15 menit buat masak mie\"."
                    )
                }
                val baseIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, plan.timerSeconds)
                    if (plan.alarmLabel.isNotBlank()) {
                        putExtra(AlarmClock.EXTRA_MESSAGE, plan.alarmLabel)
                    }
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = tryStartActivity(context, baseIntent) ||
                    tryStartActivity(context, Intent(baseIntent).apply { putExtra(AlarmClock.EXTRA_SKIP_UI, false) })
                val durationLabel = formatDurationIndonesian(plan.timerSeconds)
                val labelPart = if (plan.alarmLabel.isNotBlank()) " (${plan.alarmLabel})" else ""
                return if (launched) {
                    DeviceExecutionResult(
                        launched = true,
                        message = "Menyetel timer $durationLabel$labelPart."
                    )
                } else {
                    DeviceExecutionResult(
                        launched = false,
                        message = "Aplikasi Jam untuk menyetel timer tidak ditemukan di perangkat ini."
                    )
                }
            }

            DeviceActionType.SHOW_ALARMS -> {
                val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = tryStartActivity(context, intent)
                return if (launched) {
                    DeviceExecutionResult(
                        launched = true,
                        message = "Membuka daftar alarm."
                    )
                } else {
                    DeviceExecutionResult(
                        launched = false,
                        message = "Aplikasi Jam tidak ditemukan di perangkat ini."
                    )
                }
            }

            DeviceActionType.DISMISS_ALARM -> {
                val dismissIntent = Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
                    if (plan.alarmLabel.isNotBlank()) {
                        putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
                        putExtra(AlarmClock.EXTRA_MESSAGE, plan.alarmLabel)
                    } else {
                        putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT)
                    }
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (tryStartActivity(context, dismissIntent)) {
                    val detail = if (plan.alarmLabel.isNotBlank()) " \"${plan.alarmLabel}\"" else " terdekat"
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Mematikan alarm$detail."
                    )
                }
                val showIntent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                return if (tryStartActivity(context, showIntent)) {
                    DeviceExecutionResult(
                        launched = true,
                        message = "Membuka daftar alarm untuk mematikan alarm..."
                    )
                } else {
                    DeviceExecutionResult(
                        launched = false,
                        message = "Aplikasi Jam tidak ditemukan di perangkat ini."
                    )
                }
            }

            DeviceActionType.NAVIGATE_MAPS -> {
                val dest = plan.searchQuery.trim()
                if (dest.isBlank()) {
                    val mapsApp = resolveInstalledApp(context, "maps")
                    val opened = mapsApp != null && launchSpecificOrDefaultIntent(context, mapsApp, plan)
                    return if (opened) {
                        DeviceExecutionResult(launched = true, message = "Membuka Google Maps.")
                    } else {
                        DeviceExecutionResult(launched = false, message = "Sebutkan tujuan atau tempat yang ingin dicari di Maps.")
                    }
                }
                val encoded = URLEncoder.encode(dest, "UTF-8")
                val launched = if (plan.mapsSearchOnly) {
                    tryStartActivity(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).apply {
                            setPackage("com.google.android.apps.maps")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    ) || tryStartActivity(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    ) || tryStartActivity(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                } else {
                    tryStartActivity(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$encoded")).apply {
                            setPackage("com.google.android.apps.maps")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    ) || tryStartActivity(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).apply {
                            setPackage("com.google.android.apps.maps")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    ) || tryStartActivity(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encoded")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
                return if (launched) {
                    DeviceExecutionResult(
                        launched = true,
                        message = if (plan.mapsSearchOnly) {
                            "Mencari \"$dest\" di Google Maps."
                        } else {
                            "Membuka rute navigasi Google Maps ke \"$dest\"."
                        }
                    )
                } else {
                    DeviceExecutionResult(
                        launched = false,
                        message = "Gagal membuka Google Maps atau aplikasi peta."
                    )
                }
            }

            DeviceActionType.CLICK_SCREEN_ELEMENT -> {
                if (a11y != null) {
                    a11y.executeClickScreenElement(plan.screenTargetText) { _, msg ->
                        onAsyncFeedback?.invoke(msg)
                    }
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Mencari & menekan tombol \"${plan.screenTargetText}\" di layar..."
                    )
                }
                return DeviceExecutionResult(
                    launched = false,
                    message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa menekan tombol di layar.",
                    needsAccessibilitySetup = true
                )
            }

            DeviceActionType.TAKE_SCREENSHOT -> {
                if (a11y != null) {
                    a11y.executeTakeScreenshot { _, msg ->
                        onAsyncFeedback?.invoke(msg)
                    }
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Mengambil screenshot layar..."
                    )
                }
                return DeviceExecutionResult(
                    launched = false,
                    message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa mengambil screenshot otomatis.",
                    needsAccessibilitySetup = true
                )
            }

            DeviceActionType.CAPTURE_SCREEN_CONTEXT -> {
                return if (a11y == null) {
                    DeviceExecutionResult(
                        launched = false,
                        message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa membaca layar aplikasi lain.",
                        needsAccessibilitySetup = true
                    )
                } else {
                    DeviceExecutionResult(
                        launched = false,
                        message = "Tidak ada teks halaman/aplikasi lain yang terbaca di layar aktif saat ini."
                    )
                }
            }

            DeviceActionType.OPEN_APP_CONTROL -> {
                return DeviceExecutionResult(
                    launched = true,
                    message = "Membuka menu Kontrol Aplikasi & Analisis."
                )
            }

            DeviceActionType.LOCK_APP -> {
                val resolvedApp = resolveInstalledApp(context, plan.appQuery)
                    ?: return DeviceExecutionResult(
                        launched = false,
                        message = "Aplikasi \"${plan.appQuery}\" belum ditemukan terpasang di perangkat ini."
                    )
                val repo = AppControlRepository.get(context)
                if (repo.isExemptSystemPackage(resolvedApp.packageName)) {
                    return DeviceExecutionResult(
                        launched = false,
                        message = "${resolvedApp.label} adalah aplikasi sistem inti sehingga tidak dapat dikunci."
                    )
                }
                val unlockAt = if (plan.timerSeconds > 0) {
                    val h = plan.timerSeconds / 3600
                    val m = (plan.timerSeconds % 3600) / 60
                    repo.lockAppForHours(resolvedApp.packageName, resolvedApp.label, h, m)
                } else {
                    val (defH, defM) = repo.defaultUnlockTime.value
                    val targetH = if (plan.alarmHour in 0..23) plan.alarmHour else defH
                    val targetM = if (plan.alarmHour in 0..23) plan.alarmMinutes else defM
                    repo.lockAppUntilTomorrow(resolvedApp.packageName, resolvedApp.label, targetH, targetM)
                }
                a11y?.dismissIfForegroundPackage(resolvedApp.packageName)
                return DeviceExecutionResult(
                    launched = true,
                    message = "${resolvedApp.label} dikunci oleh Syrion sampai ${AppControlRepository.formatUnlockSchedule(unlockAt)}."
                )
            }

            DeviceActionType.UNLOCK_APP -> {
                val resolvedApp = resolveInstalledApp(context, plan.appQuery)
                    ?: return DeviceExecutionResult(
                        launched = false,
                        message = "Aplikasi \"${plan.appQuery}\" belum ditemukan terpasang di perangkat ini."
                    )
                AppControlRepository.get(context).unlockApp(resolvedApp.packageName)
                return DeviceExecutionResult(
                    launched = true,
                    message = "Kunci ${resolvedApp.label} telah dibuka."
                )
            }

            DeviceActionType.NAVIGATE_BACK -> {
                if (a11y != null) {
                    a11y.executeNavigateBack { _, msg -> onAsyncFeedback?.invoke(msg) }
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Kembali ke layar sebelumnya..."
                    )
                }
                return DeviceExecutionResult(
                    launched = false,
                    message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa menekan tombol Kembali otomatis.",
                    needsAccessibilitySetup = true
                )
            }

            DeviceActionType.NAVIGATE_HOME -> {
                if (a11y != null) {
                    a11y.executeNavigateHome { _, msg -> onAsyncFeedback?.invoke(msg) }
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Kembali ke beranda HP..."
                    )
                }
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                return if (tryStartActivity(context, homeIntent)) {
                    DeviceExecutionResult(
                        launched = true,
                        message = "Kembali ke beranda HP."
                    )
                } else {
                    DeviceExecutionResult(
                        launched = false,
                        message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa kembali ke beranda.",
                        needsAccessibilitySetup = true
                    )
                }
            }

            DeviceActionType.LOCK_SCREEN -> {
                if (a11y != null) {
                    a11y.executeLockScreen { _, msg -> onAsyncFeedback?.invoke(msg) }
                    return DeviceExecutionResult(
                        launched = true,
                        message = "Mengunci layar perangkat..."
                    )
                }
                return DeviceExecutionResult(
                    launched = false,
                    message = "Aktifkan 'Syrion Assistant Kontrol Layar' di Aksesibilitas agar Syrion bisa mengunci layar otomatis.",
                    needsAccessibilitySetup = true
                )
            }

            DeviceActionType.LAUNCH_OR_NAVIGATE -> Unit
        }

        val resolvedApp = resolveInstalledApp(context, plan.appQuery)
        if (resolvedApp == null) {
            return DeviceExecutionResult(
                launched = false,
                message = "Aplikasi \"${plan.appQuery}\" belum ditemukan terpasang di perangkat ini."
            )
        }

        val pkg = resolvedApp.packageName
        val blockResult = AppControlRepository.get(context).checkPackageBlocked(pkg)
        if (blockResult.blocked) {
            return DeviceExecutionResult(
                launched = false,
                message = "${resolvedApp.label} sedang dikunci oleh Syrion (${blockResult.reason})."
            )
        }
        val hasDeepStep = plan.chatTarget.isNotBlank() || plan.tabTarget.isNotBlank() || plan.typeText.isNotBlank() ||
            (plan.searchQuery.isNotBlank() && pkg != "com.google.android.youtube")
        val a11yReady = SyrionAccessibilityService.isEnabled()

        // Queue multi-step UI automation if any follow-up step is needed
        if (plan.searchQuery.isNotBlank() || plan.chatTarget.isNotBlank() || plan.tabTarget.isNotBlank() || plan.typeText.isNotBlank()) {
            SyrionAccessibilityService.enqueueTask(
                AutomationTask(
                    targetPackage = pkg,
                    searchQuery = if (pkg == "com.google.android.youtube") "" else plan.searchQuery,
                    chatTarget = plan.chatTarget,
                    tabTarget = plan.tabTarget,
                    typeText = plan.typeText,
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
            if (plan.typeText.isNotBlank()) append(" lalu mengetik \"${plan.typeText}\"")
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

    private fun formatDurationIndonesian(totalSeconds: Int): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return buildList {
            if (h > 0) add("$h jam")
            if (m > 0) add("$m menit")
            if (s > 0) add("$s detik")
        }.joinToString(" ").ifBlank { "$totalSeconds detik" }
    }
}

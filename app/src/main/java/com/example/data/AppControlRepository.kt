package com.example.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.example.assistant.DeviceAppLauncher
import com.example.assistant.InstalledAppInfo
import com.example.model.AppBlockCheckResult
import com.example.model.AppControlCategory
import com.example.model.AppLimitRule
import com.example.model.AppUsageSummary
import com.example.model.CategoryLimitRule
import com.example.model.CategoryUsageSummary
import com.example.model.DailyUsageBar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class AppControlRepository private constructor(private val context: Context) {

    private val storageFile: File
        get() = File(context.filesDir, "app_control_rules_v1.json")

    private val stateLock = Any()

    private val _defaultUnlockTime = MutableStateFlow(7 to 0)
    val defaultUnlockTime: StateFlow<Pair<Int, Int>> = _defaultUnlockTime.asStateFlow()

    private val _appRules = MutableStateFlow<Map<String, AppLimitRule>>(emptyMap())
    val appRules: StateFlow<Map<String, AppLimitRule>> = _appRules.asStateFlow()

    private val _categoryRules = MutableStateFlow<Map<AppControlCategory, CategoryLimitRule>>(defaultCategoryRules())
    val categoryRules: StateFlow<Map<AppControlCategory, CategoryLimitRule>> = _categoryRules.asStateFlow()

    private val _hasUsagePermission = MutableStateFlow(false)
    val hasUsagePermission: StateFlow<Boolean> = _hasUsagePermission.asStateFlow()

    private val _appUsageSummaries = MutableStateFlow<List<AppUsageSummary>>(emptyList())
    val appUsageSummaries: StateFlow<List<AppUsageSummary>> = _appUsageSummaries.asStateFlow()

    private val _categorySummaries = MutableStateFlow<List<CategoryUsageSummary>>(emptyList())
    val categorySummaries: StateFlow<List<CategoryUsageSummary>> = _categorySummaries.asStateFlow()

    private val _weeklyUsageBars = MutableStateFlow<List<DailyUsageBar>>(emptyList())
    val weeklyUsageBars: StateFlow<List<DailyUsageBar>> = _weeklyUsageBars.asStateFlow()

    private val _totalTodayUsageMillis = MutableStateFlow(0L)
    val totalTodayUsageMillis: StateFlow<Long> = _totalTodayUsageMillis.asStateFlow()

    // Real-time fallback foreground dwell tracking for devices or intervals before UsageStats flushes
    private var liveDayKey: String = currentDayKey(System.currentTimeMillis())
    private val liveAccumulatedMsByPackage = ConcurrentHashMap<String, Long>()
    private var activeLivePackage: String? = null
    private var activeLiveStartedAtMs: Long = 0L

    @Volatile
    private var cachedLauncherPackages: Set<String> = emptySet()

    init {
        loadFromDisk()
        refreshLauncherPackages()
        refreshUsageAnalytics()
    }

    private fun defaultCategoryRules(): Map<AppControlCategory, CategoryLimitRule> {
        return AppControlCategory.entries.associateWith { cat ->
            CategoryLimitRule(category = cat, dailyLimitMinutes = 0, unlockHour = 7, unlockMinute = 0)
        }
    }

    private fun refreshLauncherPackages() {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val pkgs = runCatching {
            context.packageManager.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        }.getOrDefault(emptySet())
        cachedLauncherPackages = pkgs
    }

    fun isExemptSystemPackage(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == context.packageName) return true
        if (pkg in cachedLauncherPackages) return true
        val low = pkg.lowercase()
        return low == "com.android.systemui" ||
            low == "com.android.settings" ||
            low.contains("inputmethod") ||
            low.contains("permissioncontroller") ||
            low.contains("packageinstaller") ||
            low.contains("nexuslauncher") ||
            low.contains("trebuchet") ||
            low.endsWith(".launcher")
    }

    fun hasUsageStatsPermission(): Boolean {
        val granted = runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return@runCatching false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
        _hasUsagePermission.value = granted
        return granted
    }

    fun recordLiveForegroundPackage(pkg: String, nowMillis: Long = System.currentTimeMillis()) {
        val day = currentDayKey(nowMillis)
        synchronized(stateLock) {
            if (day != liveDayKey) {
                liveDayKey = day
                liveAccumulatedMsByPackage.clear()
                activeLivePackage = null
                activeLiveStartedAtMs = 0L
            }
            val prev = activeLivePackage
            if (prev != null && activeLiveStartedAtMs in 1L until nowMillis) {
                val delta = (nowMillis - activeLiveStartedAtMs).coerceAtMost(4 * 3600_000L)
                liveAccumulatedMsByPackage[prev] = (liveAccumulatedMsByPackage[prev] ?: 0L) + delta
            }
            if (pkg.isNotBlank() && !isExemptSystemPackage(pkg)) {
                activeLivePackage = pkg
                activeLiveStartedAtMs = nowMillis
            } else {
                activeLivePackage = null
                activeLiveStartedAtMs = 0L
            }
        }
    }

    fun recordUsageDurationForTest(packageName: String, durationMillis: Long, nowMillis: Long = System.currentTimeMillis()) {
        val day = currentDayKey(nowMillis)
        synchronized(stateLock) {
            if (day != liveDayKey) {
                liveDayKey = day
                liveAccumulatedMsByPackage.clear()
            }
            liveAccumulatedMsByPackage[packageName] = durationMillis.coerceAtLeast(0L)
        }
        refreshUsageAnalytics(nowMillis)
    }

    fun computeTodayUsageByPackage(nowMillis: Long = System.currentTimeMillis()): Map<String, Long> {
        val merged = HashMap<String, Long>()
        val startOfDay = startOfDayMillis(nowMillis)

        if (hasUsageStatsPermission()) {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            if (usm != null) {
                val eventTotals = queryForegroundTotalsFromEvents(usm, startOfDay, nowMillis)
                if (eventTotals.isNotEmpty()) {
                    eventTotals.forEach { (pkg, ms) ->
                        if (!isExemptSystemPackage(pkg) && ms > 0L) {
                            merged[pkg] = ms
                        }
                    }
                } else {
                    val dailyStats = runCatching {
                        usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startOfDay, nowMillis)
                    }.getOrNull().orEmpty()
                    dailyStats.forEach { stat ->
                        val pkg = stat.packageName ?: return@forEach
                        val ms = stat.totalTimeInForeground
                        if (!isExemptSystemPackage(pkg) && ms > 0L) {
                            merged[pkg] = maxOf(merged[pkg] ?: 0L, ms)
                        }
                    }
                }
            }
        }

        synchronized(stateLock) {
            if (currentDayKey(nowMillis) == liveDayKey) {
                liveAccumulatedMsByPackage.forEach { (pkg, ms) ->
                    if (!isExemptSystemPackage(pkg) && ms > 0L) {
                        merged[pkg] = maxOf(merged[pkg] ?: 0L, ms)
                    }
                }
                val activePkg = activeLivePackage
                if (activePkg != null && activeLiveStartedAtMs in 1L until nowMillis && !isExemptSystemPackage(activePkg)) {
                    val liveTotal = (liveAccumulatedMsByPackage[activePkg] ?: 0L) +
                        (nowMillis - activeLiveStartedAtMs).coerceAtMost(4 * 3600_000L)
                    merged[activePkg] = maxOf(merged[activePkg] ?: 0L, liveTotal)
                }
            }
        }
        return merged
    }

    private fun queryForegroundTotalsFromEvents(
        usm: UsageStatsManager,
        startMillis: Long,
        endMillis: Long
    ): Map<String, Long> {
        val events = runCatching { usm.queryEvents(startMillis, endMillis) }.getOrNull() ?: return emptyMap()
        val totals = HashMap<String, Long>()
        val openStarts = HashMap<String, Long>()
        val event = UsageEvents.Event()
        var sawAny = false

        @Suppress("DEPRECATION")
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            sawAny = true
            val pkg = event.packageName ?: continue
            val ts = event.timeStamp.coerceIn(startMillis, endMillis)
            val isResume = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            val isPause = event.eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
                event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND ||
                event.eventType == UsageEvents.Event.ACTIVITY_STOPPED

            if (isResume) {
                if (!openStarts.containsKey(pkg)) {
                    openStarts[pkg] = ts
                }
            } else if (isPause) {
                val started = openStarts.remove(pkg)
                if (started != null && ts > started) {
                    totals[pkg] = (totals[pkg] ?: 0L) + (ts - started)
                }
            }
        }
        if (!sawAny) return emptyMap()
        openStarts.forEach { (pkg, started) ->
            if (endMillis > started) {
                totals[pkg] = (totals[pkg] ?: 0L) + (endMillis - started)
            }
        }
        return totals
    }

    fun computeLast7DaysUsage(nowMillis: Long = System.currentTimeMillis()): List<DailyUsageBar> {
        val dayFmt = SimpleDateFormat("EEE", Locale("id", "ID"))
        val bars = mutableListOf<DailyUsageBar>()
        val usm = if (hasUsageStatsPermission()) {
            context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        } else {
            null
        }
        val todayUsageSum = computeTodayUsageByPackage(nowMillis).values.sum()

        for (daysAgo in 6 downTo 0) {
            val dayStart = startOfDayOffsetMillis(nowMillis, -daysAgo)
            val dayEnd = if (daysAgo == 0) nowMillis else (startOfDayOffsetMillis(nowMillis, -(daysAgo - 1)) - 1L)
            val totalMs = if (daysAgo == 0) {
                todayUsageSum
            } else if (usm != null) {
                val eventSum = queryForegroundTotalsFromEvents(usm, dayStart, dayEnd)
                    .filterKeys { !isExemptSystemPackage(it) }
                    .values
                    .sum()
                if (eventSum > 0L) {
                    eventSum
                } else {
                    runCatching {
                        usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, dayStart, dayEnd)
                    }.getOrNull().orEmpty()
                        .filter { !isExemptSystemPackage(it.packageName.orEmpty()) && it.lastTimeStamp in dayStart..dayEnd }
                        .sumOf { it.totalTimeInForeground }
                }
            } else {
                0L
            }
            val label = if (daysAgo == 0) "Hari Ini" else dayFmt.format(Date(dayStart)).take(3)
            bars.add(DailyUsageBar(dayLabel = label, dateMillis = dayStart, totalMillis = totalMs))
        }
        return bars
    }

    fun setGlobalUnlockTime(hour: Int, minute: Int) {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        synchronized(stateLock) {
            _defaultUnlockTime.value = h to m
            saveToDiskLocked()
        }
        refreshUsageAnalytics()
    }

    fun assignAppCategory(packageName: String, appLabel: String, category: AppControlCategory) {
        synchronized(stateLock) {
            val map = _appRules.value.toMutableMap()
            val (defH, defM) = _defaultUnlockTime.value
            val existing = map[packageName] ?: AppLimitRule(
                packageName = packageName,
                appLabel = appLabel,
                unlockHour = defH,
                unlockMinute = defM
            )
            map[packageName] = existing.copy(
                appLabel = appLabel.ifBlank { existing.appLabel },
                category = category
            )
            _appRules.value = map
            saveToDiskLocked()
        }
        refreshUsageAnalytics()
    }

    fun setAppDailyLimit(
        packageName: String,
        appLabel: String,
        dailyLimitMinutes: Int,
        unlockHour: Int = _defaultUnlockTime.value.first,
        unlockMinute: Int = _defaultUnlockTime.value.second,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val cleanLimit = dailyLimitMinutes.coerceAtLeast(0)
        val cleanHour = unlockHour.coerceIn(0, 23)
        val cleanMin = unlockMinute.coerceIn(0, 59)
        val usageNow = computeTodayUsageByPackage(nowMillis)[packageName] ?: 0L
        synchronized(stateLock) {
            val map = _appRules.value.toMutableMap()
            val existing = map[packageName] ?: AppLimitRule(packageName = packageName, appLabel = appLabel)
            val keepLimitLock = if (cleanLimit == 0 || usageNow < cleanLimit * 60_000L) {
                0L
            } else {
                existing.limitLockUntilMillis
            }
            map[packageName] = existing.copy(
                appLabel = appLabel.ifBlank { existing.appLabel },
                dailyLimitMinutes = cleanLimit,
                unlockHour = cleanHour,
                unlockMinute = cleanMin,
                limitLockUntilMillis = keepLimitLock
            )
            _appRules.value = map
            saveToDiskLocked()
        }
        refreshUsageAnalytics(nowMillis)
    }

    fun lockAppUntilTomorrow(
        packageName: String,
        appLabel: String,
        unlockHour: Int = _defaultUnlockTime.value.first,
        unlockMinute: Int = _defaultUnlockTime.value.second,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val cleanHour = unlockHour.coerceIn(0, 23)
        val cleanMin = unlockMinute.coerceIn(0, 59)
        val unlockAt = computeTomorrowAtMillis(cleanHour, cleanMin, nowMillis)
        synchronized(stateLock) {
            val map = _appRules.value.toMutableMap()
            val existing = map[packageName] ?: AppLimitRule(packageName = packageName, appLabel = appLabel)
            map[packageName] = existing.copy(
                appLabel = appLabel.ifBlank { existing.appLabel },
                unlockHour = cleanHour,
                unlockMinute = cleanMin,
                manualLockUntilMillis = unlockAt
            )
            _appRules.value = map
            saveToDiskLocked()
        }
        refreshUsageAnalytics(nowMillis)
        return unlockAt
    }

    fun lockAppForHours(
        packageName: String,
        appLabel: String,
        hours: Int,
        minutes: Int = 0,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val durationMs = ((hours.coerceAtLeast(0) * 60L + minutes.coerceAtLeast(0)) * 60_000L).coerceAtLeast(60_000L)
        val unlockAt = nowMillis + durationMs
        synchronized(stateLock) {
            val map = _appRules.value.toMutableMap()
            val existing = map[packageName] ?: AppLimitRule(packageName = packageName, appLabel = appLabel)
            map[packageName] = existing.copy(
                appLabel = appLabel.ifBlank { existing.appLabel },
                manualLockUntilMillis = unlockAt
            )
            _appRules.value = map
            saveToDiskLocked()
        }
        refreshUsageAnalytics(nowMillis)
        return unlockAt
    }

    fun unlockApp(packageName: String) {
        synchronized(stateLock) {
            val map = _appRules.value.toMutableMap()
            val existing = map[packageName]
            if (existing != null) {
                map[packageName] = existing.copy(manualLockUntilMillis = 0L, limitLockUntilMillis = 0L)
                _appRules.value = map
                saveToDiskLocked()
            }
        }
        refreshUsageAnalytics()
    }

    fun setCategoryRule(
        category: AppControlCategory,
        dailyLimitMinutes: Int,
        unlockHour: Int = _defaultUnlockTime.value.first,
        unlockMinute: Int = _defaultUnlockTime.value.second,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val cleanLimit = dailyLimitMinutes.coerceAtLeast(0)
        val cleanHour = unlockHour.coerceIn(0, 23)
        val cleanMin = unlockMinute.coerceIn(0, 59)
        val usageByPkg = computeTodayUsageByPackage(nowMillis)
        val catUsageNow = _appRules.value.values
            .filter { it.category == category }
            .sumOf { usageByPkg[it.packageName] ?: 0L }

        synchronized(stateLock) {
            val map = _categoryRules.value.toMutableMap()
            val existing = map[category] ?: CategoryLimitRule(category = category)
            val keepLimitLock = if (cleanLimit == 0 || catUsageNow < cleanLimit * 60_000L) {
                0L
            } else {
                existing.limitLockUntilMillis
            }
            map[category] = existing.copy(
                dailyLimitMinutes = cleanLimit,
                unlockHour = cleanHour,
                unlockMinute = cleanMin,
                limitLockUntilMillis = keepLimitLock
            )
            _categoryRules.value = map
            saveToDiskLocked()
        }
        refreshUsageAnalytics(nowMillis)
    }

    fun lockCategoryUntilTomorrow(
        category: AppControlCategory,
        unlockHour: Int = _defaultUnlockTime.value.first,
        unlockMinute: Int = _defaultUnlockTime.value.second,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val cleanHour = unlockHour.coerceIn(0, 23)
        val cleanMin = unlockMinute.coerceIn(0, 59)
        val unlockAt = computeTomorrowAtMillis(cleanHour, cleanMin, nowMillis)
        synchronized(stateLock) {
            val map = _categoryRules.value.toMutableMap()
            val existing = map[category] ?: CategoryLimitRule(category = category)
            map[category] = existing.copy(
                unlockHour = cleanHour,
                unlockMinute = cleanMin,
                manualLockUntilMillis = unlockAt
            )
            _categoryRules.value = map
            saveToDiskLocked()
        }
        refreshUsageAnalytics(nowMillis)
        return unlockAt
    }

    fun unlockCategory(category: AppControlCategory) {
        synchronized(stateLock) {
            val map = _categoryRules.value.toMutableMap()
            val existing = map[category] ?: CategoryLimitRule(category = category)
            map[category] = existing.copy(manualLockUntilMillis = 0L, limitLockUntilMillis = 0L)
            _categoryRules.value = map
            saveToDiskLocked()
        }
        refreshUsageAnalytics()
    }

    fun checkPackageBlocked(
        packageName: String,
        nowMillis: Long = System.currentTimeMillis()
    ): AppBlockCheckResult {
        if (isExemptSystemPackage(packageName)) {
            return AppBlockCheckResult(blocked = false, packageName = packageName)
        }
        purgeExpiredLocksIfNeeded(nowMillis)

        val appRule = _appRules.value[packageName]
        val category = appRule?.category ?: AppControlCategory.OTHER
        val catRule = _categoryRules.value[category]
        val appLabel = appRule?.appLabel?.ifBlank { resolveAppLabel(packageName) } ?: resolveAppLabel(packageName)
        val usageByPkg = computeTodayUsageByPackage(nowMillis)
        val appUsageMs = usageByPkg[packageName] ?: 0L

        // 1. Direct manual lock on app
        if (appRule != null && appRule.manualLockUntilMillis > nowMillis) {
            return AppBlockCheckResult(
                blocked = true,
                packageName = packageName,
                appLabel = appLabel,
                category = category,
                reason = "Dikunci sampai ${formatUnlockSchedule(appRule.manualLockUntilMillis, nowMillis)}",
                todayUsageMillis = appUsageMs,
                limitMinutes = appRule.dailyLimitMinutes,
                unlockAtMillis = appRule.manualLockUntilMillis
            )
        }

        // 2. Direct manual lock on category
        if (catRule != null && catRule.manualLockUntilMillis > nowMillis) {
            return AppBlockCheckResult(
                blocked = true,
                packageName = packageName,
                appLabel = appLabel,
                category = category,
                reason = "Kategori ${category.label} dikunci sampai ${formatUnlockSchedule(catRule.manualLockUntilMillis, nowMillis)}",
                todayUsageMillis = appUsageMs,
                limitMinutes = catRule.dailyLimitMinutes,
                unlockAtMillis = catRule.manualLockUntilMillis
            )
        }

        // 3. Per-app daily usage limit lock (active lock OR newly exceeded)
        if (appRule != null && appRule.limitLockUntilMillis > nowMillis) {
            return AppBlockCheckResult(
                blocked = true,
                packageName = packageName,
                appLabel = appLabel,
                category = category,
                reason = "Batas harian ${formatDurationShort(appRule.dailyLimitMinutes * 60_000L)} tercapai · Terkunci sampai ${formatUnlockSchedule(appRule.limitLockUntilMillis, nowMillis)}",
                todayUsageMillis = appUsageMs,
                limitMinutes = appRule.dailyLimitMinutes,
                unlockAtMillis = appRule.limitLockUntilMillis
            )
        }
        if (appRule != null && appRule.dailyLimitMinutes > 0 && appUsageMs >= appRule.dailyLimitMinutes * 60_000L) {
            val unlockAt = computeTomorrowAtMillis(appRule.unlockHour, appRule.unlockMinute, nowMillis)
            synchronized(stateLock) {
                val map = _appRules.value.toMutableMap()
                val cur = map[packageName]
                if (cur != null) {
                    map[packageName] = cur.copy(limitLockUntilMillis = unlockAt)
                    _appRules.value = map
                    saveToDiskLocked()
                }
            }
            return AppBlockCheckResult(
                blocked = true,
                packageName = packageName,
                appLabel = appLabel,
                category = category,
                reason = "Batas harian ${formatDurationShort(appRule.dailyLimitMinutes * 60_000L)} tercapai · Terkunci sampai ${formatUnlockSchedule(unlockAt, nowMillis)}",
                todayUsageMillis = appUsageMs,
                limitMinutes = appRule.dailyLimitMinutes,
                unlockAtMillis = unlockAt
            )
        }

        // 4. Category daily usage limit lock (sum of all apps manually assigned to that category)
        val catAppsUsageMs = _appRules.value.values
            .filter { it.category == category }
            .sumOf { usageByPkg[it.packageName] ?: 0L }
        if (catRule != null && catRule.limitLockUntilMillis > nowMillis) {
            return AppBlockCheckResult(
                blocked = true,
                packageName = packageName,
                appLabel = appLabel,
                category = category,
                reason = "Batas kategori ${category.label} (${formatDurationShort(catRule.dailyLimitMinutes * 60_000L)}) habis · Terkunci sampai ${formatUnlockSchedule(catRule.limitLockUntilMillis, nowMillis)}",
                todayUsageMillis = catAppsUsageMs,
                limitMinutes = catRule.dailyLimitMinutes,
                unlockAtMillis = catRule.limitLockUntilMillis
            )
        }
        if (catRule != null && catRule.dailyLimitMinutes > 0 && catAppsUsageMs >= catRule.dailyLimitMinutes * 60_000L) {
            val unlockAt = computeTomorrowAtMillis(catRule.unlockHour, catRule.unlockMinute, nowMillis)
            synchronized(stateLock) {
                val map = _categoryRules.value.toMutableMap()
                val cur = map[category] ?: CategoryLimitRule(category = category)
                map[category] = cur.copy(limitLockUntilMillis = unlockAt)
                _categoryRules.value = map
                saveToDiskLocked()
            }
            return AppBlockCheckResult(
                blocked = true,
                packageName = packageName,
                appLabel = appLabel,
                category = category,
                reason = "Batas kategori ${category.label} (${formatDurationShort(catRule.dailyLimitMinutes * 60_000L)}) habis · Terkunci sampai ${formatUnlockSchedule(unlockAt, nowMillis)}",
                todayUsageMillis = catAppsUsageMs,
                limitMinutes = catRule.dailyLimitMinutes,
                unlockAtMillis = unlockAt
            )
        }

        return AppBlockCheckResult(
            blocked = false,
            packageName = packageName,
            appLabel = appLabel,
            category = category,
            todayUsageMillis = appUsageMs
        )
    }

    fun refreshUsageAnalytics(nowMillis: Long = System.currentTimeMillis()) {
        purgeExpiredLocksIfNeeded(nowMillis)
        val installedApps: List<InstalledAppInfo> = DeviceAppLauncher.listInstalledApps(context)
        val usageByPkg = computeTodayUsageByPackage(nowMillis)
        val rulesMap = _appRules.value
        val catRulesMap = _categoryRules.value
        val (defH, defM) = _defaultUnlockTime.value

        // Merge installed apps + any rule-tracked apps
        val appEntries = LinkedHashMap<String, String>()
        installedApps.forEach { appEntries[it.packageName] = it.label }
        rulesMap.values.forEach { rule ->
            if (!appEntries.containsKey(rule.packageName) && !isExemptSystemPackage(rule.packageName)) {
                appEntries[rule.packageName] = rule.appLabel.ifBlank { resolveAppLabel(rule.packageName) }
            }
        }
        usageByPkg.keys.forEach { pkg ->
            if (!appEntries.containsKey(pkg) && !isExemptSystemPackage(pkg)) {
                appEntries[pkg] = resolveAppLabel(pkg)
            }
        }

        // Precompute category totals
        val catUsageTotals = EnumMapLike(usageByPkg, rulesMap)

        val summaries = appEntries.entries.map { (pkg, label) ->
            val rule = rulesMap[pkg]
            val cat = rule?.category ?: AppControlCategory.OTHER
            val catRule = catRulesMap[cat]
            val appUsageMs = usageByPkg[pkg] ?: 0L
            val catUsageMs = catUsageTotals[cat] ?: 0L
            val appLimitMin = rule?.dailyLimitMinutes ?: 0
            val catLimitMin = catRule?.dailyLimitMinutes ?: 0

            val manualAppLock = rule != null && rule.manualLockUntilMillis > nowMillis
            val manualCatLock = catRule != null && catRule.manualLockUntilMillis > nowMillis
            val appLimitLocked = (rule != null && rule.limitLockUntilMillis > nowMillis) ||
                (appLimitMin > 0 && appUsageMs >= appLimitMin * 60_000L)
            val catLimitLocked = (catRule != null && catRule.limitLockUntilMillis > nowMillis) ||
                (catLimitMin > 0 && catUsageMs >= catLimitMin * 60_000L)

            val isLocked = manualAppLock || manualCatLock || appLimitLocked || catLimitLocked
            val unlockAt = when {
                rule != null && manualAppLock -> rule.manualLockUntilMillis
                catRule != null && manualCatLock -> catRule.manualLockUntilMillis
                rule != null && rule.limitLockUntilMillis > nowMillis -> rule.limitLockUntilMillis
                catRule != null && catRule.limitLockUntilMillis > nowMillis -> catRule.limitLockUntilMillis
                appLimitLocked -> computeTomorrowAtMillis(rule?.unlockHour ?: defH, rule?.unlockMinute ?: defM, nowMillis)
                catLimitLocked -> computeTomorrowAtMillis(catRule?.unlockHour ?: defH, catRule?.unlockMinute ?: defM, nowMillis)
                else -> 0L
            }
            val lockReason = when {
                manualAppLock -> "Dikunci manual"
                manualCatLock -> "Kategori ${cat.label} dikunci"
                appLimitLocked -> "Batas harian habis"
                catLimitLocked -> "Batas ${cat.shortLabel} habis"
                else -> ""
            }

            AppUsageSummary(
                packageName = pkg,
                appLabel = label,
                category = cat,
                todayUsageMillis = appUsageMs,
                dailyLimitMinutes = appLimitMin,
                categoryLimitMinutes = catLimitMin,
                unlockHour = rule?.unlockHour ?: defH,
                unlockMinute = rule?.unlockMinute ?: defM,
                isLocked = isLocked,
                isManualLock = manualAppLock || manualCatLock,
                lockReason = lockReason,
                lockedUntilMillis = unlockAt
            )
        }.sortedWith(
            compareByDescending<AppUsageSummary> { it.isLocked }
                .thenByDescending { it.todayUsageMillis }
                .thenBy { it.appLabel.lowercase() }
        )

        val categorySummaries = AppControlCategory.entries.map { cat ->
            val rule = catRulesMap[cat] ?: CategoryLimitRule(category = cat, unlockHour = defH, unlockMinute = defM)
            val appsInCat = summaries.filter { it.category == cat }
            val catUsageMs = appsInCat.sumOf { it.todayUsageMillis }
            val manualLocked = rule.manualLockUntilMillis > nowMillis
            val limitLocked = rule.limitLockUntilMillis > nowMillis ||
                (rule.dailyLimitMinutes > 0 && catUsageMs >= rule.dailyLimitMinutes * 60_000L)
            val lockedUntil = when {
                manualLocked -> rule.manualLockUntilMillis
                rule.limitLockUntilMillis > nowMillis -> rule.limitLockUntilMillis
                limitLocked -> computeTomorrowAtMillis(rule.unlockHour, rule.unlockMinute, nowMillis)
                else -> 0L
            }
            CategoryUsageSummary(
                category = cat,
                appCount = appsInCat.size,
                todayUsageMillis = catUsageMs,
                dailyLimitMinutes = rule.dailyLimitMinutes,
                unlockHour = rule.unlockHour,
                unlockMinute = rule.unlockMinute,
                isLocked = manualLocked || limitLocked,
                lockedUntilMillis = lockedUntil
            )
        }

        _appUsageSummaries.value = summaries
        _categorySummaries.value = categorySummaries
        _totalTodayUsageMillis.value = usageByPkg.values.sum()
        _weeklyUsageBars.value = computeLast7DaysUsage(nowMillis)
    }

    private fun EnumMapLike(
        usageByPkg: Map<String, Long>,
        rulesMap: Map<String, AppLimitRule>
    ): Map<AppControlCategory, Long> {
        val out = HashMap<AppControlCategory, Long>()
        usageByPkg.forEach { (pkg, ms) ->
            if (!isExemptSystemPackage(pkg)) {
                val cat = rulesMap[pkg]?.category ?: AppControlCategory.OTHER
                out[cat] = (out[cat] ?: 0L) + ms
            }
        }
        return out
    }

    private fun purgeExpiredLocksIfNeeded(nowMillis: Long) {
        synchronized(stateLock) {
            var changed = false
            val newApps = _appRules.value.mapValues { (_, rule) ->
                val clearedManual = if (rule.manualLockUntilMillis in 1L..nowMillis) 0L else rule.manualLockUntilMillis
                val clearedLimit = if (rule.limitLockUntilMillis in 1L..nowMillis) 0L else rule.limitLockUntilMillis
                if (clearedManual != rule.manualLockUntilMillis || clearedLimit != rule.limitLockUntilMillis) {
                    changed = true
                    rule.copy(manualLockUntilMillis = clearedManual, limitLockUntilMillis = clearedLimit)
                } else {
                    rule
                }
            }
            val newCats = _categoryRules.value.mapValues { (_, rule) ->
                val clearedManual = if (rule.manualLockUntilMillis in 1L..nowMillis) 0L else rule.manualLockUntilMillis
                val clearedLimit = if (rule.limitLockUntilMillis in 1L..nowMillis) 0L else rule.limitLockUntilMillis
                if (clearedManual != rule.manualLockUntilMillis || clearedLimit != rule.limitLockUntilMillis) {
                    changed = true
                    rule.copy(manualLockUntilMillis = clearedManual, limitLockUntilMillis = clearedLimit)
                } else {
                    rule
                }
            }
            if (changed) {
                _appRules.value = newApps
                _categoryRules.value = newCats
                saveToDiskLocked()
            }
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val ai = context.packageManager.getApplicationInfo(pkg, 0)
            context.packageManager.getApplicationLabel(ai).toString().trim()
        }.getOrNull().orEmpty().ifBlank {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    private fun loadFromDisk() {
        val file = storageFile
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val defH = root.optInt("defaultUnlockHour", 7).coerceIn(0, 23)
            val defM = root.optInt("defaultUnlockMinute", 0).coerceIn(0, 59)
            _defaultUnlockTime.value = defH to defM

            val catMap = defaultCategoryRules().toMutableMap()
            val catArr = root.optJSONArray("categories") ?: JSONArray()
            for (i in 0 until catArr.length()) {
                val obj = catArr.optJSONObject(i) ?: continue
                val cat = AppControlCategory.fromKey(obj.optString("category"))
                catMap[cat] = CategoryLimitRule(
                    category = cat,
                    dailyLimitMinutes = obj.optInt("dailyLimitMinutes", 0).coerceAtLeast(0),
                    unlockHour = obj.optInt("unlockHour", defH).coerceIn(0, 23),
                    unlockMinute = obj.optInt("unlockMinute", defM).coerceIn(0, 59),
                    manualLockUntilMillis = obj.optLong("manualLockUntilMillis", 0L).coerceAtLeast(0L),
                    limitLockUntilMillis = obj.optLong("limitLockUntilMillis", 0L).coerceAtLeast(0L)
                )
            }
            _categoryRules.value = catMap

            val appMap = LinkedHashMap<String, AppLimitRule>()
            val appArr = root.optJSONArray("apps") ?: JSONArray()
            for (i in 0 until appArr.length()) {
                val obj = appArr.optJSONObject(i) ?: continue
                val pkg = obj.optString("packageName").trim()
                if (pkg.isBlank()) continue
                appMap[pkg] = AppLimitRule(
                    packageName = pkg,
                    appLabel = obj.optString("appLabel", pkg),
                    category = AppControlCategory.fromKey(obj.optString("category")),
                    dailyLimitMinutes = obj.optInt("dailyLimitMinutes", 0).coerceAtLeast(0),
                    unlockHour = obj.optInt("unlockHour", defH).coerceIn(0, 23),
                    unlockMinute = obj.optInt("unlockMinute", defM).coerceIn(0, 59),
                    manualLockUntilMillis = obj.optLong("manualLockUntilMillis", 0L).coerceAtLeast(0L),
                    limitLockUntilMillis = obj.optLong("limitLockUntilMillis", 0L).coerceAtLeast(0L)
                )
            }
            _appRules.value = appMap
        }
    }

    private fun saveToDiskLocked() {
        runCatching {
            val root = JSONObject()
            val (defH, defM) = _defaultUnlockTime.value
            root.put("defaultUnlockHour", defH)
            root.put("defaultUnlockMinute", defM)

            val catArr = JSONArray()
            _categoryRules.value.values.forEach { rule ->
                catArr.put(JSONObject().apply {
                    put("category", rule.category.storageKey)
                    put("dailyLimitMinutes", rule.dailyLimitMinutes)
                    put("unlockHour", rule.unlockHour)
                    put("unlockMinute", rule.unlockMinute)
                    put("manualLockUntilMillis", rule.manualLockUntilMillis)
                    put("limitLockUntilMillis", rule.limitLockUntilMillis)
                })
            }
            root.put("categories", catArr)

            val appArr = JSONArray()
            _appRules.value.values.forEach { rule ->
                appArr.put(JSONObject().apply {
                    put("packageName", rule.packageName)
                    put("appLabel", rule.appLabel)
                    put("category", rule.category.storageKey)
                    put("dailyLimitMinutes", rule.dailyLimitMinutes)
                    put("unlockHour", rule.unlockHour)
                    put("unlockMinute", rule.unlockMinute)
                    put("manualLockUntilMillis", rule.manualLockUntilMillis)
                    put("limitLockUntilMillis", rule.limitLockUntilMillis)
                })
            }
            root.put("apps", appArr)
            storageFile.writeText(root.toString(), Charsets.UTF_8)
        }
    }

    companion object {
        @Volatile
        private var instance: AppControlRepository? = null

        fun get(context: Context): AppControlRepository {
            return instance ?: synchronized(this) {
                instance ?: AppControlRepository(context.applicationContext).also { instance = it }
            }
        }

        fun computeTomorrowAtMillis(
            unlockHour: Int,
            unlockMinute: Int,
            nowMillis: Long = System.currentTimeMillis()
        ): Long {
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, unlockHour.coerceIn(0, 23))
                set(Calendar.MINUTE, unlockMinute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        }

        fun formatUnlockSchedule(unlockAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
            if (unlockAtMillis <= 0L) return ""
            val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
            val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
            val targetCal = Calendar.getInstance().apply { timeInMillis = unlockAtMillis }
            val sameDay = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
            val tomorrowCal = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_YEAR, 1)
            }
            val isTomorrow = tomorrowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
                tomorrowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
            val timeStr = timeFmt.format(Date(unlockAtMillis))
            return when {
                sameDay -> "hari ini pukul $timeStr"
                isTomorrow -> "besok pukul $timeStr"
                else -> SimpleDateFormat("dd MMM HH:mm", Locale("id", "ID")).format(Date(unlockAtMillis))
            }
        }

        fun formatDurationShort(durationMillis: Long): String {
            val totalMinutes = (durationMillis / 60_000L).toInt().coerceAtLeast(0)
            if (totalMinutes == 0 && durationMillis > 0L) return "<1 mnt"
            val h = totalMinutes / 60
            val m = totalMinutes % 60
            return when {
                h > 0 && m > 0 -> "${h}j ${m}m"
                h > 0 -> "${h} jam"
                else -> "$m mnt"
            }
        }

        private fun startOfDayMillis(nowMillis: Long): Long {
            return Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        private fun startOfDayOffsetMillis(nowMillis: Long, dayOffset: Int): Long {
            return Calendar.getInstance().apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_YEAR, dayOffset)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        private fun currentDayKey(nowMillis: Long): String {
            val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
            return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
        }
    }
}

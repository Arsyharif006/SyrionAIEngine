package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.AppControlRepository
import com.example.model.AppControlCategory
import com.example.model.AppUsageSummary
import com.example.model.CategoryUsageSummary
import com.example.model.DailyUsageBar
import com.example.ui.components.AppPackageIcon
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyDanger
import com.example.ui.theme.BunnyObsidian
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextPrimary
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionBlueGlow
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent
import com.example.ui.theme.SyrionMidnightBlue
import java.util.Locale

@Composable
fun AppControlScreen(
    appSummaries: List<AppUsageSummary>,
    categorySummaries: List<CategoryUsageSummary>,
    weeklyUsageBars: List<DailyUsageBar>,
    totalTodayUsageMillis: Long,
    defaultUnlockTime: Pair<Int, Int>,
    hasUsagePermission: Boolean,
    isAccessibilityEnabled: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onSetGlobalUnlockTime: (Int, Int) -> Unit,
    onAssignAppCategory: (String, String, AppControlCategory) -> Unit,
    onSetAppDailyLimit: (String, String, Int, Int, Int) -> Unit,
    onLockAppUntilTomorrow: (String, String, Int, Int) -> Unit,
    onLockAppForHours: (String, String, Int, Int) -> Unit,
    onUnlockApp: (String) -> Unit,
    onSetCategoryRule: (AppControlCategory, Int, Int, Int) -> Unit,
    onLockCategoryUntilTomorrow: (AppControlCategory, Int, Int) -> Unit,
    onUnlockCategory: (AppControlCategory) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedSubTab by remember { mutableIntStateOf(0) } // 0 = Analisis, 1 = Kontrol & Kunci
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategoryFilter by remember { mutableStateOf<AppControlCategory?>(null) }

    var editingApp by remember { mutableStateOf<AppUsageSummary?>(null) }
    var editingCategory by remember { mutableStateOf<CategoryUsageSummary?>(null) }
    var showGlobalScheduleDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openUsageAccessSettings: () -> Unit = {
        val specific = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        val generic = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        runCatching { context.startActivity(specific) }
            .onFailure { runCatching { context.startActivity(generic) } }
    }

    val lockedCount = remember(appSummaries) { appSummaries.count { it.isLocked } }
    val activeLimitCount = remember(appSummaries, categorySummaries) {
        appSummaries.count { it.dailyLimitMinutes > 0 } + categorySummaries.count { it.dailyLimitMinutes > 0 }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("app_control_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Kembali",
                        tint = BunnyWhite
                    )
                }
                Column {
                    Text(
                        text = "Kontrol Aplikasi",
                        style = MaterialTheme.typography.titleLarge,
                        color = BunnyWhite
                    )
                    Text(
                        text = "Analisis pemakaian, kategori & kunci aplikasi",
                        style = MaterialTheme.typography.labelSmall,
                        color = BunnyTextSecondary
                    )
                }
            }
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.testTag("app_control_refresh_btn")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Muat ulang analisis",
                    tint = BunnyWhite
                )
            }
        }

        // Sub-Tab Selector: Analisis | Kontrol & Kunci
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = { selectedSubTab = 0 },
                shape = RoundedCornerShape(14.dp),
                color = if (selectedSubTab == 0) BunnyWhite else BunnySurface,
                border = BorderStroke(1.dp, if (selectedSubTab == 0) BunnyWhite else BunnyBorder),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("app_control_tab_analisis")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Analytics,
                        contentDescription = null,
                        tint = if (selectedSubTab == 0) BunnyBlack else BunnyWhite,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Analisis",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (selectedSubTab == 0) BunnyBlack else BunnyWhite
                    )
                }
            }
            Surface(
                onClick = { selectedSubTab = 1 },
                shape = RoundedCornerShape(14.dp),
                color = if (selectedSubTab == 1) BunnyWhite else BunnySurface,
                border = BorderStroke(1.dp, if (selectedSubTab == 1) BunnyWhite else BunnyBorder),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("app_control_tab_kontrol")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = if (selectedSubTab == 1) BunnyBlack else BunnyWhite,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Kontrol & Kunci",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (selectedSubTab == 1) BunnyBlack else BunnyWhite
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!hasUsagePermission) {
                item {
                    PermissionPromptBanner(
                        title = "Izin Akses Penggunaan Belum Aktif",
                        subtitle = "Aktifkan Akses Penggunaan Android agar Syrion bisa menghitung durasi jam pemakaian aplikasi.",
                        buttonText = "Izinkan",
                        testTag = "app_control_usage_perm_btn",
                        onClick = openUsageAccessSettings
                    )
                }
            }
            if (!isAccessibilityEnabled) {
                item {
                    PermissionPromptBanner(
                        title = "Kontrol Layar (Aksesibilitas) Belum Aktif",
                        subtitle = "Syrion sudah memblokir perintah suara/AI untuk app terkunci. Aktifkan Aksesibilitas agar aplikasi terkunci juga tertutup otomatis saat dibuka langsung.",
                        buttonText = "Aktifkan",
                        testTag = "app_control_a11y_perm_btn",
                        onClick = onOpenAccessibilitySettings
                    )
                }
            }

            if (selectedSubTab == 0) {
                // TAB 0: ANALISIS
                item {
                    UsageHeroCard(
                        totalTodayMillis = totalTodayUsageMillis,
                        lockedCount = lockedCount,
                        activeLimitCount = activeLimitCount,
                        defaultUnlockTime = defaultUnlockTime,
                        onOpenSchedule = { showGlobalScheduleDialog = true }
                    )
                }

                if (weeklyUsageBars.isNotEmpty()) {
                    item {
                        WeeklyUsageChartCard(bars = weeklyUsageBars)
                    }
                }

                item {
                    Text(
                        text = "Pemakaian per Kategori",
                        style = MaterialTheme.typography.titleMedium,
                        color = BunnyWhite,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(
                    items = categorySummaries.filter { it.appCount > 0 || it.todayUsageMillis > 0L || it.dailyLimitMinutes > 0 },
                    key = { "cat_an_${it.category.storageKey}" }
                ) { catSummary ->
                    CategorySummaryCard(
                        summary = catSummary,
                        onClick = { editingCategory = catSummary }
                    )
                }

                if (categorySummaries.none { it.appCount > 0 || it.todayUsageMillis > 0L || it.dailyLimitMinutes > 0 }) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = BunnySurface,
                            border = BorderStroke(1.dp, BunnyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Belum ada kategori atau pemakaian tercatat",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = BunnyWhite
                                )
                                Text(
                                    text = "Masuk ke tab Kontrol & Kunci untuk memasukkan aplikasi ke kategori Media Sosial, Game, atau lainnya secara mandiri.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BunnyTextSecondary
                                )
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Pemakaian Aplikasi Hari Ini",
                            style = MaterialTheme.typography.titleMedium,
                            color = BunnyWhite
                        )
                        Text(
                            text = "${appSummaries.size} app",
                            style = MaterialTheme.typography.labelMedium,
                            color = BunnyTextSecondary
                        )
                    }
                }

                val rankedApps = appSummaries
                    .filter { it.todayUsageMillis > 0L || it.isLocked || it.dailyLimitMinutes > 0 }
                    .ifEmpty { appSummaries.take(15) }

                items(rankedApps, key = { "an_${it.packageName}" }) { item ->
                    AppControlRowCard(
                        item = item,
                        onClick = { editingApp = item }
                    )
                }
            } else {
                // TAB 1: KONTROL & KUNCI
                item {
                    GlobalUnlockScheduleCard(
                        defaultUnlockTime = defaultUnlockTime,
                        onClick = { showGlobalScheduleDialog = true }
                    )
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Kategori & Batas Harian",
                            style = MaterialTheme.typography.titleMedium,
                            color = BunnyWhite
                        )
                        Text(
                            text = "Pilih kategori secara mandiri lalu atur batas jam pemakaian atau kunci sampai besok.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary
                        )
                    }
                }

                items(categorySummaries, key = { "cat_ctrl_${it.category.storageKey}" }) { catSummary ->
                    CategorySummaryCard(
                        summary = catSummary,
                        onClick = { editingCategory = catSummary }
                    )
                }

                item {
                    Column(
                        modifier = Modifier.padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Atur Aplikasi Mandiri",
                            style = MaterialTheme.typography.titleMedium,
                            color = BunnyWhite
                        )
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Cari aplikasi terpasang...", color = BunnyTextSecondary) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Search, contentDescription = null, tint = BunnyTextSecondary)
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = BunnyWhite,
                                unfocusedTextColor = BunnyWhite,
                                focusedBorderColor = SyrionElectricBlue,
                                unfocusedBorderColor = BunnyBorder,
                                focusedContainerColor = BunnySurface,
                                unfocusedContainerColor = BunnySurface
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("app_control_search_field")
                        )

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterCategoryChip(
                                    label = "Semua",
                                    selected = selectedCategoryFilter == null,
                                    onClick = { selectedCategoryFilter = null }
                                )
                            }
                            items(AppControlCategory.entries) { cat ->
                                FilterCategoryChip(
                                    label = cat.label,
                                    selected = selectedCategoryFilter == cat,
                                    onClick = {
                                        selectedCategoryFilter = if (selectedCategoryFilter == cat) null else cat
                                    }
                                )
                            }
                        }
                    }
                }

                val filteredApps = appSummaries.filter { app ->
                    val matchCat = selectedCategoryFilter == null || app.category == selectedCategoryFilter
                    val matchQuery = searchQuery.isBlank() ||
                        app.appLabel.contains(searchQuery, ignoreCase = true) ||
                        app.packageName.contains(searchQuery, ignoreCase = true)
                    matchCat && matchQuery
                }

                items(filteredApps, key = { "ctrl_${it.packageName}" }) { item ->
                    AppControlRowCard(
                        item = item,
                        onClick = { editingApp = item }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(76.dp)) }
        }
    }

    editingApp?.let { targetApp ->
        val latest = appSummaries.firstOrNull { it.packageName == targetApp.packageName } ?: targetApp
        AppRuleEditorDialog(
            app = latest,
            defaultUnlockTime = defaultUnlockTime,
            onDismiss = { editingApp = null },
            onSelectCategory = { cat -> onAssignAppCategory(latest.packageName, latest.appLabel, cat) },
            onSaveLimit = { limitMin, unlockH, unlockM ->
                onSetAppDailyLimit(latest.packageName, latest.appLabel, limitMin, unlockH, unlockM)
            },
            onLockTomorrow = { unlockH, unlockM ->
                onLockAppUntilTomorrow(latest.packageName, latest.appLabel, unlockH, unlockM)
                editingApp = null
            },
            onLockHours = { hrs ->
                onLockAppForHours(latest.packageName, latest.appLabel, hrs, 0)
                editingApp = null
            },
            onUnlock = {
                onUnlockApp(latest.packageName)
                editingApp = null
            }
        )
    }

    editingCategory?.let { targetCat ->
        val latestCat = categorySummaries.firstOrNull { it.category == targetCat.category } ?: targetCat
        CategoryRuleEditorDialog(
            categorySummary = latestCat,
            allApps = appSummaries,
            onDismiss = { editingCategory = null },
            onToggleAppInCategory = { app, assign ->
                onAssignAppCategory(
                    app.packageName,
                    app.appLabel,
                    if (assign) latestCat.category else AppControlCategory.OTHER
                )
            },
            onSaveLimit = { limitMin, unlockH, unlockM ->
                onSetCategoryRule(latestCat.category, limitMin, unlockH, unlockM)
            },
            onLockTomorrow = { unlockH, unlockM ->
                onLockCategoryUntilTomorrow(latestCat.category, unlockH, unlockM)
                editingCategory = null
            },
            onUnlock = {
                onUnlockCategory(latestCat.category)
                editingCategory = null
            }
        )
    }

    if (showGlobalScheduleDialog) {
        GlobalUnlockTimeDialog(
            currentHour = defaultUnlockTime.first,
            currentMinute = defaultUnlockTime.second,
            onDismiss = { showGlobalScheduleDialog = false },
            onSave = { h, m ->
                onSetGlobalUnlockTime(h, m)
                showGlobalScheduleDialog = false
            }
        )
    }
}

@Composable
private fun PermissionPromptBanner(
    title: String,
    subtitle: String,
    buttonText: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = BunnyWhite)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = BunnyTextSecondary)
            }
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(containerColor = BunnyWhite, contentColor = BunnyBlack),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(testTag)
            ) {
                Text(buttonText)
            }
        }
    }
}

@Composable
private fun UsageHeroCard(
    totalTodayMillis: Long,
    lockedCount: Int,
    activeLimitCount: Int,
    defaultUnlockTime: Pair<Int, Int>,
    onOpenSchedule: () -> Unit
) {
    val unlockStr = String.format(Locale.US, "%02d:%02d", defaultUnlockTime.first, defaultUnlockTime.second)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorderBright),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(SyrionMidnightBlue.copy(alpha = 0.72f), BunnySurface)
                    )
                )
                .padding(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Pemakaian Hari Ini",
                        style = MaterialTheme.typography.labelMedium,
                        color = SyrionBlueGlow
                    )
                    Text(
                        text = AppControlRepository.formatDurationShort(totalTodayMillis),
                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                        color = BunnyWhite
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatMiniPill(
                        label = "Dikunci",
                        value = "$lockedCount app",
                        highlight = lockedCount > 0,
                        modifier = Modifier.weight(1f)
                    )
                    StatMiniPill(
                        label = "Batas Aktif",
                        value = "$activeLimitCount aturan",
                        highlight = false,
                        modifier = Modifier.weight(1f)
                    )
                    StatMiniPill(
                        label = "Buka Besok",
                        value = unlockStr,
                        highlight = false,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onOpenSchedule() }
                    )
                }
            }
        }
    }
}

@Composable
private fun StatMiniPill(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (highlight) BunnyDanger.copy(alpha = 0.16f) else BunnySurfaceElevated,
        border = BorderStroke(1.dp, if (highlight) BunnyDanger.copy(alpha = 0.55f) else BunnyBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = BunnyTextSecondary)
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (highlight) BunnyDanger else BunnyWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WeeklyUsageChartCard(bars: List<DailyUsageBar>) {
    val maxMs = (bars.maxOfOrNull { it.totalMillis } ?: 0L).coerceAtLeast(3600_000L)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Tren Pemakaian 7 Hari",
                style = MaterialTheme.typography.titleSmall,
                color = BunnyWhite
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
            ) {
                val count = bars.size.coerceAtLeast(1)
                val slotWidth = size.width / count
                val barWidth = (slotWidth * 0.48f).coerceAtMost(36.dp.toPx())
                bars.forEachIndexed { idx, bar ->
                    val ratio = (bar.totalMillis.toFloat() / maxMs.toFloat()).coerceIn(0.06f, 1f)
                    val barHeight = size.height * ratio
                    val x = slotWidth * idx + (slotWidth - barWidth) / 2f
                    val y = size.height - barHeight
                    val isToday = idx == bars.lastIndex
                    drawRoundRect(
                        color = if (isToday) SyrionBlueGlow else SyrionElectricBlue.copy(alpha = 0.55f),
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                bars.forEachIndexed { idx, bar ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = bar.dayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (idx == bars.lastIndex) BunnyWhite else BunnyTextSecondary
                        )
                        Text(
                            text = if (bar.totalMillis > 0L) AppControlRepository.formatDurationShort(bar.totalMillis) else "-",
                            style = MaterialTheme.typography.labelSmall,
                            color = BunnyTextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalUnlockScheduleCard(
    defaultUnlockTime: Pair<Int, Int>,
    onClick: () -> Unit
) {
    val timeText = String.format(Locale.US, "%02d:%02d", defaultUnlockTime.first, defaultUnlockTime.second)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, BunnyBorderBright),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_control_global_schedule_card")
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.AccessTime,
                    contentDescription = null,
                    tint = SyrionBlueGlow,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Jadwal Buka Kunci Besok",
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite
                    )
                    Text(
                        text = "Aplikasi yang habis batasnya dibuka lagi besok jam $timeText",
                        style = MaterialTheme.typography.bodySmall,
                        color = BunnyTextSecondary
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SyrionMidnightAccent
            ) {
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = BunnyWhite,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun CategorySummaryCard(
    summary: CategoryUsageSummary,
    onClick: () -> Unit
) {
    val limitMs = summary.dailyLimitMinutes * 60_000L
    val progress = if (limitMs > 0L) (summary.todayUsageMillis.toFloat() / limitMs.toFloat()).coerceIn(0f, 1f) else 0f
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = BunnySurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (summary.isLocked) BunnyDanger.copy(alpha = 0.65f) else BunnyBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("category_card_${summary.category.storageKey}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (summary.isLocked) BunnyDanger.copy(alpha = 0.18f) else BunnySurfaceElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (summary.isLocked) Icons.Outlined.Lock else Icons.Outlined.Category,
                            contentDescription = null,
                            tint = if (summary.isLocked) BunnyDanger else SyrionBlueGlow,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = summary.category.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = BunnyWhite
                        )
                        Text(
                            text = "${summary.appCount} aplikasi dipilih · Pemakaian ${AppControlRepository.formatDurationShort(summary.todayUsageMillis)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (summary.isLocked) BunnyDanger.copy(alpha = 0.18f) else BunnySurfaceElevated
                ) {
                    Text(
                        text = when {
                            summary.isLocked -> "Terkunci"
                            summary.dailyLimitMinutes > 0 -> AppControlRepository.formatDurationShort(limitMs)
                            else -> "Atur"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (summary.isLocked) BunnyDanger else BunnyWhite,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
            if (summary.dailyLimitMinutes > 0) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (summary.isLocked || progress >= 1f) BunnyDanger else SyrionBlueGlow,
                    trackColor = BunnySurfaceElevated
                )
            }
            if (summary.isLocked && summary.lockedUntilMillis > 0L) {
                Text(
                    text = "Dibuka kembali ${AppControlRepository.formatUnlockSchedule(summary.lockedUntilMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BunnyDanger
                )
            }
        }
    }
}

@Composable
private fun AppControlRowCard(
    item: AppUsageSummary,
    onClick: () -> Unit
) {
    val limitMs = item.dailyLimitMinutes * 60_000L
    val progress = if (limitMs > 0L) (item.todayUsageMillis.toFloat() / limitMs.toFloat()).coerceIn(0f, 1f) else 0f
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = BunnySurface,
        border = BorderStroke(1.dp, if (item.isLocked) BunnyDanger.copy(alpha = 0.65f) else BunnyBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_row_${item.packageName}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AppPackageIcon(
                    packageName = item.packageName,
                    appLabel = item.appLabel,
                    isLocked = item.isLocked,
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(12.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.appLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = BunnyWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = item.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = SyrionBlueGlow
                        )
                        Text(
                            text = "· ${AppControlRepository.formatDurationShort(item.todayUsageMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = BunnyTextSecondary
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (item.isLocked) BunnyDanger.copy(alpha = 0.18f) else BunnySurfaceElevated
                ) {
                    Text(
                        text = when {
                            item.isLocked -> "Terkunci"
                            item.dailyLimitMinutes > 0 -> "Batas ${AppControlRepository.formatDurationShort(limitMs)}"
                            else -> "Atur"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.isLocked) BunnyDanger else BunnyTextPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
            if (item.dailyLimitMinutes > 0) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (item.isLocked || progress >= 1f) BunnyDanger else SyrionBlueGlow,
                    trackColor = BunnySurfaceElevated
                )
            }
            if (item.isLocked && item.lockedUntilMillis > 0L) {
                Text(
                    text = "${item.lockReason} · Buka ${AppControlRepository.formatUnlockSchedule(item.lockedUntilMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BunnyDanger
                )
            }
        }
    }
}

@Composable
private fun FilterCategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) SyrionMidnightAccent else BunnySurface,
        border = BorderStroke(1.dp, if (selected) SyrionBlueGlow else BunnyBorder),
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = BunnyWhite
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppRuleEditorDialog(
    app: AppUsageSummary,
    defaultUnlockTime: Pair<Int, Int>,
    onDismiss: () -> Unit,
    onSelectCategory: (AppControlCategory) -> Unit,
    onSaveLimit: (Int, Int, Int) -> Unit,
    onLockTomorrow: (Int, Int) -> Unit,
    onLockHours: (Int) -> Unit,
    onUnlock: () -> Unit
) {
    var limitMinutes by remember(app.packageName) { mutableIntStateOf(app.dailyLimitMinutes) }
    var unlockHour by remember(app.packageName) {
        mutableIntStateOf(if (app.unlockHour in 0..23) app.unlockHour else defaultUnlockTime.first)
    }
    var unlockMinute by remember(app.packageName) {
        mutableIntStateOf(if (app.unlockMinute in 0..59) app.unlockMinute else defaultUnlockTime.second)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = BunnySurface,
            border = BorderStroke(1.dp, BunnyBorderBright),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("app_rule_editor_dialog")
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppPackageIcon(
                        packageName = app.packageName,
                        appLabel = app.appLabel,
                        isLocked = app.isLocked,
                        modifier = Modifier.size(44.dp),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Column {
                        Text(
                            text = app.appLabel,
                            style = MaterialTheme.typography.titleLarge,
                            color = BunnyWhite
                        )
                        Text(
                            text = "Pemakaian hari ini: ${AppControlRepository.formatDurationShort(app.todayUsageMillis)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary
                        )
                    }
                }

                Text("Kategori Mandiri", style = MaterialTheme.typography.labelLarge, color = BunnyWhite)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppControlCategory.entries.forEach { cat ->
                        val isSel = app.category == cat
                        Surface(
                            onClick = { onSelectCategory(cat) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) SyrionMidnightAccent else BunnySurfaceElevated,
                            border = BorderStroke(1.dp, if (isSel) SyrionBlueGlow else BunnyBorder),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(cat.label, style = MaterialTheme.typography.labelSmall, color = BunnyWhite)
                            }
                        }
                    }
                }

                Text("Batas Harian Aplikasi", style = MaterialTheme.typography.labelLarge, color = BunnyWhite)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Tanpa Batas", 30 to "30 mnt", 60 to "1 jam", 120 to "2 jam", 180 to "3 jam").forEach { (mins, lbl) ->
                        val isSel = limitMinutes == mins
                        Surface(
                            onClick = { limitMinutes = mins },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) SyrionMidnightAccent else BunnySurfaceElevated,
                            border = BorderStroke(1.dp, if (isSel) SyrionBlueGlow else BunnyBorder),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(lbl, style = MaterialTheme.typography.labelSmall, color = BunnyWhite)
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(
                        onClick = { limitMinutes = (limitMinutes - 15).coerceAtLeast(0) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("-15 mnt", color = BunnyWhite) }
                    Text(
                        text = if (limitMinutes <= 0) "Tanpa batas" else AppControlRepository.formatDurationShort(limitMinutes * 60_000L),
                        style = MaterialTheme.typography.titleSmall,
                        color = SyrionBlueGlow
                    )
                    OutlinedButton(
                        onClick = { limitMinutes = (limitMinutes + 15).coerceAtMost(720) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("+15 mnt", color = BunnyWhite) }
                }

                Text("Jam Buka Kunci Besok", style = MaterialTheme.typography.labelLarge, color = BunnyWhite)
                TimeStepperRow(
                    hour = unlockHour,
                    minute = unlockMinute,
                    onChange = { h, m ->
                        unlockHour = h
                        unlockMinute = m
                    }
                )

                Button(
                    onClick = {
                        onSaveLimit(limitMinutes, unlockHour, unlockMinute)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BunnyWhite, contentColor = BunnyBlack),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("save_app_limit_btn")
                ) {
                    Text("Simpan Batas & Kategori")
                }

                if (app.isLocked) {
                    Button(
                        onClick = onUnlock,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SyrionMidnightAccent,
                            contentColor = BunnyWhite
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("unlock_app_btn")
                    ) {
                        Icon(Icons.Outlined.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Buka Kunci Sekarang")
                    }
                } else {
                    val timeStr = String.format(Locale.US, "%02d:%02d", unlockHour, unlockMinute)
                    Button(
                        onClick = { onLockTomorrow(unlockHour, unlockMinute) },
                        colors = ButtonDefaults.buttonColors(containerColor = BunnyDanger, contentColor = BunnyWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("lock_app_tomorrow_btn")
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Kunci Sampai Besok $timeStr")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(1, 3, 6).forEach { hrs ->
                            OutlinedButton(
                                onClick = { onLockHours(hrs) },
                                border = BorderStroke(1.dp, BunnyBorderBright),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("${hrs}j", color = BunnyWhite)
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text("Tutup", color = BunnyTextSecondary)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryRuleEditorDialog(
    categorySummary: CategoryUsageSummary,
    allApps: List<AppUsageSummary>,
    onDismiss: () -> Unit,
    onToggleAppInCategory: (AppUsageSummary, Boolean) -> Unit,
    onSaveLimit: (Int, Int, Int) -> Unit,
    onLockTomorrow: (Int, Int) -> Unit,
    onUnlock: () -> Unit
) {
    var limitMinutes by remember(categorySummary.category) { mutableIntStateOf(categorySummary.dailyLimitMinutes) }
    var unlockHour by remember(categorySummary.category) { mutableIntStateOf(categorySummary.unlockHour) }
    var unlockMinute by remember(categorySummary.category) { mutableIntStateOf(categorySummary.unlockMinute) }
    var appFilter by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = BunnySurface,
            border = BorderStroke(1.dp, BunnyBorderBright),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("category_rule_editor_dialog")
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Kategori: ${categorySummary.category.label}",
                    style = MaterialTheme.typography.titleLarge,
                    color = BunnyWhite
                )
                Text(
                    text = "Pemakaian hari ini: ${AppControlRepository.formatDurationShort(categorySummary.todayUsageMillis)} · ${categorySummary.appCount} app",
                    style = MaterialTheme.typography.bodySmall,
                    color = BunnyTextSecondary
                )

                Text("Batas Gabungan Kategori", style = MaterialTheme.typography.labelLarge, color = BunnyWhite)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Tanpa Batas", 30 to "30 mnt", 60 to "1 jam", 120 to "2 jam", 180 to "3 jam").forEach { (mins, lbl) ->
                        val isSel = limitMinutes == mins
                        Surface(
                            onClick = { limitMinutes = mins },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) SyrionMidnightAccent else BunnySurfaceElevated,
                            border = BorderStroke(1.dp, if (isSel) SyrionBlueGlow else BunnyBorder),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(lbl, style = MaterialTheme.typography.labelSmall, color = BunnyWhite)
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(
                        onClick = { limitMinutes = (limitMinutes - 15).coerceAtLeast(0) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("-15 mnt", color = BunnyWhite) }
                    Text(
                        text = if (limitMinutes <= 0) "Tanpa batas" else AppControlRepository.formatDurationShort(limitMinutes * 60_000L),
                        style = MaterialTheme.typography.titleSmall,
                        color = SyrionBlueGlow
                    )
                    OutlinedButton(
                        onClick = { limitMinutes = (limitMinutes + 15).coerceAtMost(720) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("+15 mnt", color = BunnyWhite) }
                }

                Text("Jam Buka Kunci Besok", style = MaterialTheme.typography.labelLarge, color = BunnyWhite)
                TimeStepperRow(
                    hour = unlockHour,
                    minute = unlockMinute,
                    onChange = { h, m ->
                        unlockHour = h
                        unlockMinute = m
                    }
                )

                if (categorySummary.category != AppControlCategory.OTHER) {
                    Text(
                        text = "Pilih Aplikasi ke ${categorySummary.category.label}",
                        style = MaterialTheme.typography.labelLarge,
                        color = BunnyWhite
                    )
                    OutlinedTextField(
                        value = appFilter,
                        onValueChange = { appFilter = it },
                        placeholder = { Text("Cari nama aplikasi...", color = BunnyTextSecondary) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val shownApps = allApps
                        .filter { appFilter.isBlank() || it.appLabel.contains(appFilter, ignoreCase = true) }
                        .sortedByDescending { it.category == categorySummary.category }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(shownApps, key = { "pick_${it.packageName}" }) { app ->
                            val checked = app.category == categorySummary.category
                            Surface(
                                onClick = { onToggleAppInCategory(app, !checked) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (checked) BunnySurfaceElevated else BunnyObsidian,
                                border = BorderStroke(1.dp, if (checked) SyrionBlueGlow else BunnyBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { onToggleAppInCategory(app, it) },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = SyrionMidnightAccent,
                                            checkmarkColor = BunnyWhite
                                        )
                                    )
                                    AppPackageIcon(
                                        packageName = app.packageName,
                                        appLabel = app.appLabel,
                                        modifier = Modifier.size(32.dp),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(app.appLabel, style = MaterialTheme.typography.bodySmall, color = BunnyWhite)
                                        if (!checked && app.category != AppControlCategory.OTHER) {
                                            Text(
                                                text = "Saat ini: ${app.category.label}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BunnyTextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        onSaveLimit(limitMinutes, unlockHour, unlockMinute)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BunnyWhite, contentColor = BunnyBlack),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("save_category_limit_btn")
                ) {
                    Text("Simpan Batas Kategori")
                }

                if (categorySummary.isLocked) {
                    Button(
                        onClick = onUnlock,
                        colors = ButtonDefaults.buttonColors(containerColor = SyrionMidnightAccent, contentColor = BunnyWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Buka Kunci Kategori Sekarang")
                    }
                } else {
                    val timeStr = String.format(Locale.US, "%02d:%02d", unlockHour, unlockMinute)
                    Button(
                        onClick = { onLockTomorrow(unlockHour, unlockMinute) },
                        colors = ButtonDefaults.buttonColors(containerColor = BunnyDanger, contentColor = BunnyWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Kunci Semua di Kategori Ini s.d. Besok $timeStr")
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text("Tutup", color = BunnyTextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalUnlockTimeDialog(
    currentHour: Int,
    currentMinute: Int,
    onDismiss: () -> Unit,
    onSave: (Int, Int) -> Unit
) {
    var hour by remember { mutableIntStateOf(currentHour) }
    var minute by remember { mutableIntStateOf(currentMinute) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = BunnySurface,
            border = BorderStroke(1.dp, BunnyBorderBright),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Jam Buka Kunci Besok",
                    style = MaterialTheme.typography.titleLarge,
                    color = BunnyWhite
                )
                Text(
                    text = "Bebas atur jam berapa aplikasi terbuka kembali besok pagi/siang.",
                    style = MaterialTheme.typography.bodySmall,
                    color = BunnyTextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(5, 6, 7, 8, 9).forEach { h ->
                        val isSel = hour == h && minute == 0
                        Surface(
                            onClick = { hour = h; minute = 0 },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) SyrionMidnightAccent else BunnySurfaceElevated,
                            border = BorderStroke(1.dp, if (isSel) SyrionBlueGlow else BunnyBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = String.format(Locale.US, "%02d:00", h),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BunnyWhite
                                )
                            }
                        }
                    }
                }
                TimeStepperRow(
                    hour = hour,
                    minute = minute,
                    onChange = { h, m -> hour = h; minute = m }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Batal", color = BunnyTextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onSave(hour, minute) },
                        colors = ButtonDefaults.buttonColors(containerColor = BunnyWhite, contentColor = BunnyBlack),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Simpan")
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeStepperRow(
    hour: Int,
    minute: Int,
    onChange: (Int, Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        OutlinedButton(
            onClick = { onChange((hour + 23) % 24, minute) },
            modifier = Modifier.heightIn(min = 48.dp)
        ) { Text("-1 Jam", color = BunnyWhite) }
        Text(
            text = String.format(Locale.US, "%02d:%02d", hour, minute),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = BunnyWhite
        )
        OutlinedButton(
            onClick = { onChange((hour + 1) % 24, minute) },
            modifier = Modifier.heightIn(min = 48.dp)
        ) { Text("+1 Jam", color = BunnyWhite) }
    }
}

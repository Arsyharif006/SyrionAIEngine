package com.example.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.AppLockBlockedActivity
import com.example.data.AppControlRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private const val A11Y_TAG = "SyrionA11yService"

data class ActiveScreenSnapshot(
    val packageName: String,
    val appLabel: String,
    val contentText: String
)

data class AutomationTask(
    val targetPackage: String,
    val searchQuery: String = "",
    val chatTarget: String = "",
    val tabTarget: String = "",
    val typeText: String = "",
    val preferChannel: Boolean = false,
    val expiresAtMs: Long = System.currentTimeMillis() + 18_000L
)

class SyrionAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var runnerJob: Job? = null
    private var quickActionJob: Job? = null

    @Volatile
    private var lastNonOverlayPackage: String = ""

    @Volatile
    private var lastBlockedPackage: String = ""

    @Volatile
    private var lastBlockedAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isServiceConnected.value = true
        Log.i(A11Y_TAG, "Syrion AccessibilityService connected")
        pendingTask?.let { startTaskRunner(it) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() &&
            pkg != packageName &&
            !pkg.contains("systemui", ignoreCase = true) &&
            !pkg.contains("inputmethod", ignoreCase = true)
        ) {
            lastNonOverlayPackage = pkg
        }

        val activeWindowPkg = rootInActiveWindow?.packageName?.toString()?.takeIf { it.isNotBlank() } ?: pkg
        if (activeWindowPkg.isNotBlank() &&
            (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED)
        ) {
            val appControl = AppControlRepository.get(this)
            appControl.recordLiveForegroundPackage(activeWindowPkg)
            if (activeWindowPkg != packageName && !appControl.isExemptSystemPackage(activeWindowPkg)) {
                val blockCheck = appControl.checkPackageBlocked(activeWindowPkg)
                if (blockCheck.blocked) {
                    val now = System.currentTimeMillis()
                    if (activeWindowPkg != lastBlockedPackage || now - lastBlockedAtMs > 900L) {
                        lastBlockedPackage = activeWindowPkg
                        lastBlockedAtMs = now
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        launchBlockedScreen(blockCheck)
                    }
                    return
                }
            }
        }

        val task = pendingTask ?: return
        if (System.currentTimeMillis() > task.expiresAtMs) {
            pendingTask = null
            return
        }
        if (pkg == task.targetPackage && (runnerJob == null || runnerJob?.isActive == false)) {
            startTaskRunner(task)
        }
    }

    fun dismissIfForegroundPackage(targetPackage: String) {
        val activePkg = currentActivePackage()
        if (activePkg == targetPackage) {
            val blockCheck = AppControlRepository.get(this).checkPackageBlocked(targetPackage)
            performGlobalAction(GLOBAL_ACTION_HOME)
            if (blockCheck.blocked) {
                launchBlockedScreen(blockCheck)
            }
        }
    }

    private fun launchBlockedScreen(blockCheck: com.example.model.AppBlockCheckResult) {
        val blockIntent = Intent(this, AppLockBlockedActivity::class.java).apply {
            putExtra(AppLockBlockedActivity.EXTRA_APP_LABEL, blockCheck.appLabel)
            putExtra(AppLockBlockedActivity.EXTRA_CATEGORY_LABEL, blockCheck.category.label)
            putExtra(AppLockBlockedActivity.EXTRA_REASON, blockCheck.reason)
            putExtra(AppLockBlockedActivity.EXTRA_USAGE_MILLIS, blockCheck.todayUsageMillis)
            putExtra(AppLockBlockedActivity.EXTRA_UNLOCK_AT_MILLIS, blockCheck.unlockAtMillis)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { startActivity(blockIntent) }
    }

    override fun onInterrupt() {
        runnerJob?.cancel()
        quickActionJob?.cancel()
    }

    override fun onDestroy() {
        runnerJob?.cancel()
        quickActionJob?.cancel()
        scope.cancel()
        if (instance === this) instance = null
        _isServiceConnected.value = false
        super.onDestroy()
    }

    private fun triggerPendingTask() {
        val task = pendingTask ?: return
        startTaskRunner(task)
    }

    private fun startTaskRunner(task: AutomationTask) {
        runnerJob?.cancel()
        runnerJob = scope.launch {
            try {
                // Wait up to 6s for target app window to appear
                var ready = false
                for (attempt in 0 until 24) {
                    if (System.currentTimeMillis() > task.expiresAtMs) {
                        pendingTask = null
                        return@launch
                    }
                    val root = rootInActiveWindow
                    if (root != null && root.packageName?.toString() == task.targetPackage) {
                        ready = true
                        break
                    }
                    delay(250L)
                }
                if (!ready) return@launch

                // Small settle delay for first frame / tabs
                delay(450L)

                if (task.tabTarget.isNotBlank()) {
                    executeTabSwitch(task.tabTarget)
                }

                val targetText = task.chatTarget.ifBlank { task.searchQuery }
                if (targetText.isNotBlank()) {
                    executeSearchAndOpen(
                        targetPackage = task.targetPackage,
                        queryText = targetText,
                        isChatOrGroup = task.chatTarget.isNotBlank(),
                        preferChannel = task.preferChannel
                    )
                }

                if (task.typeText.isNotBlank()) {
                    delay(650L)
                    typeTextIntoCurrentChat(task.typeText)
                }
            } catch (e: Exception) {
                Log.w(A11Y_TAG, "Automation task failed", e)
            } finally {
                if (pendingTask == task) {
                    pendingTask = null
                }
            }
        }
    }

    fun executeCloseAllTabs(onResult: (Boolean, String) -> Unit) {
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            val openedRecents = performGlobalAction(GLOBAL_ACTION_RECENTS)
            if (!openedRecents) {
                onResult(false, "Gagal membuka daftar tab Recent Apps.")
                return@launch
            }
            delay(600L)

            val clearLabels = listOf(
                "clear all",
                "hapus semua",
                "tutup semua",
                "close all",
                "bersihkan",
                "bersihkan semua"
            )

            // Look on initial Recents page, then swipe right toward the far-left Clear All button (Pixel/AOSP)
            for (pass in 0 until 4) {
                val nodes = collectActiveAndWindowNodes()
                val clearBtn = nodes.firstOrNull { node ->
                    val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                    val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                    val viewId = node.viewIdResourceName?.lowercase().orEmpty()
                    val labelMatch = clearLabels.any { lbl -> text == lbl || desc == lbl || text.contains(lbl) || desc.contains(lbl) }
                    val idMatch = viewId.contains("clear_all") || viewId.contains("close_all") || viewId.contains("dismiss_all")
                    (labelMatch || idMatch) && (node.isClickable || findClickableParent(node) != null)
                }
                if (clearBtn != null && clickNodeOrAncestor(clearBtn)) {
                    delay(280L)
                    onResult(true, "Semua tab aplikasi di HP telah ditutup.")
                    return@launch
                }
                if (pass < 3) {
                    performNormalizedSwipe(
                        startXRatio = 0.22f,
                        startYRatio = 0.50f,
                        endXRatio = 0.86f,
                        endYRatio = 0.50f,
                        durationMs = 220L
                    )
                    delay(320L)
                }
            }

            // Fallback: dismiss visible Recents cards one by one, then go Home
            repeat(4) {
                performNormalizedSwipe(
                    startXRatio = 0.50f,
                    startYRatio = 0.58f,
                    endXRatio = 0.50f,
                    endYRatio = 0.12f,
                    durationMs = 200L
                )
                delay(240L)
            }
            performGlobalAction(GLOBAL_ACTION_HOME)
            onResult(true, "Tab aplikasi terbaru telah dibersihkan.")
        }
    }

    fun executeCloseApp(targetQuery: String, onResult: (Boolean, String) -> Unit) {
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            val activePkg = currentActivePackage()
            val openedRecents = performGlobalAction(GLOBAL_ACTION_RECENTS)
            if (!openedRecents) {
                performGlobalAction(GLOBAL_ACTION_HOME)
                onResult(true, "Keluar ke layar utama.")
                return@launch
            }
            delay(520L)
            // Swipe up center card to dismiss active app
            performNormalizedSwipe(
                startXRatio = 0.50f,
                startYRatio = 0.58f,
                endXRatio = 0.50f,
                endYRatio = 0.10f,
                durationMs = 240L
            )
            delay(320L)
            performGlobalAction(GLOBAL_ACTION_HOME)
            val label = targetQuery.ifBlank {
                activePkg.substringAfterLast('.').ifBlank { "aplikasi aktif" }
            }
            onResult(true, "Menutup $label dan kembali ke beranda.")
        }
    }

    fun executeTypeInActiveChat(text: String, onResult: (Boolean, String) -> Unit) {
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            val ok = typeTextIntoCurrentChat(text)
            if (ok) {
                onResult(true, "Mengetikkan: \"$text\"")
            } else {
                onResult(false, "Kotak ketik chat tidak ditemukan di layar. Buka ruang chat dulu ya.")
            }
        }
    }

    fun executeSwitchToReelsOrShorts(tabTarget: String, onResult: (Boolean, String) -> Unit) {
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            val switched = executeTabSwitch(tabTarget)
            if (switched) {
                onResult(true, "Berhasil pindah ke tab ${tabTarget.replaceFirstChar { it.uppercase() }}.")
            } else {
                onResult(false, "Tab $tabTarget belum terlihat di layar. Pastikan Instagram atau YouTube terbuka.")
            }
        }
    }

    fun executeScrollShortVideo(
        directionDown: Boolean,
        requestedTarget: String,
        onResult: (Boolean, String) -> Unit
    ) {
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            if (requestedTarget == "youtube_home") {
                onResult(false, "Perintah scroll hanya aktif untuk Instagram Reels dan YouTube Shorts, bukan Beranda YouTube.")
                return@launch
            }

            val nodes = collectActiveAndWindowNodes()
            val pkg = detectForegroundPackage(nodes)

            when {
                pkg == "com.instagram.android" && (requestedTarget == "reels" || (requestedTarget.isBlank() && isInstagramReelsActive(nodes))) -> {
                    val inReels = isInstagramReelsActive(nodes)
                    if (!inReels) {
                        if (executeTabSwitch("reels")) {
                            delay(750L)
                        } else {
                            onResult(false, "Pindah ke tab Reels Instagram dulu atau ucapkan \"buka Reels\".")
                            return@launch
                        }
                    }
                    val ok = dispatchVerticalShortSwipe(directionDown)
                    if (ok) {
                        onResult(true, if (directionDown) "Scroll Reels ke berikutnya." else "Scroll Reels ke sebelumnya.")
                    } else {
                        onResult(false, "Gagal melakukan gesture scroll di Reels.")
                    }
                }

                pkg == "com.google.android.youtube" && (requestedTarget == "shorts" || (requestedTarget.isBlank() && isYouTubeShortsActive(nodes))) -> {
                    val inShorts = isYouTubeShortsActive(nodes)
                    if (!inShorts) {
                        val switched = executeTabSwitch("shorts")
                        if (switched) {
                            delay(800L)
                        } else {
                            onResult(false, "Tab YouTube Shorts belum terbuka.")
                            return@launch
                        }
                    }
                    val ok = dispatchVerticalShortSwipe(directionDown)
                    if (ok) {
                        onResult(true, if (directionDown) "Scroll Shorts ke berikutnya." else "Scroll Shorts ke sebelumnya.")
                    } else {
                        onResult(false, "Gagal melakukan gesture scroll di YouTube Shorts.")
                    }
                }

                requestedTarget == "reels" -> {
                    onResult(false, "Buka Instagram Reels dulu untuk perintah scroll Reels.")
                }

                requestedTarget == "shorts" -> {
                    onResult(false, "Buka YouTube Shorts dulu untuk perintah scroll Shorts.")
                }

                else -> {
                    val ok = dispatchReadingScroll(directionDown) || performNodeScrollFallback(nodes, directionDown)
                    if (ok) {
                        onResult(true, if (directionDown) "Menggulir layar ke bawah." else "Menggulir layar ke atas.")
                    } else {
                        onResult(false, "Gagal menggulir halaman di layar ini.")
                    }
                }
            }
        }
    }

    private suspend fun dispatchVerticalShortSwipe(directionDown: Boolean): Boolean {
        return if (directionDown) {
            // Next Reel / Short = swipe finger upward cleanly
            performNormalizedSwipe(
                startXRatio = 0.50f,
                startYRatio = 0.78f,
                endXRatio = 0.50f,
                endYRatio = 0.20f,
                durationMs = 260L
            )
        } else {
            // Previous Reel / Short = swipe finger downward cleanly
            performNormalizedSwipe(
                startXRatio = 0.50f,
                startYRatio = 0.26f,
                endXRatio = 0.50f,
                endYRatio = 0.82f,
                durationMs = 260L
            )
        }
    }

    private suspend fun dispatchReadingScroll(directionDown: Boolean): Boolean {
        return if (directionDown) {
            // Scroll down an article/recipe smoothly (~46% screen height) without overshooting
            performNormalizedSwipe(
                startXRatio = 0.50f,
                startYRatio = 0.72f,
                endXRatio = 0.50f,
                endYRatio = 0.26f,
                durationMs = 380L
            )
        } else {
            // Scroll back up smoothly
            performNormalizedSwipe(
                startXRatio = 0.50f,
                startYRatio = 0.28f,
                endXRatio = 0.50f,
                endYRatio = 0.74f,
                durationMs = 380L
            )
        }
    }

    private fun performNodeScrollFallback(nodes: List<AccessibilityNodeInfo>, directionDown: Boolean): Boolean {
        val action = if (directionDown) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val rect = Rect()
        val scrollTarget = nodes
            .filter { it.isScrollable }
            .maxByOrNull { node ->
                node.getBoundsInScreen(rect)
                rect.width().coerceAtLeast(0).toLong() * rect.height().coerceAtLeast(0).toLong()
            }
        return scrollTarget?.performAction(action) == true
    }

    private suspend fun performNormalizedSwipe(
        startXRatio: Float,
        startYRatio: Float,
        endXRatio: Float,
        endYRatio: Float,
        durationMs: Long
    ): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.coerceAtLeast(320)
        val h = dm.heightPixels.coerceAtLeast(480)
        val path = Path().apply {
            moveTo(w * startXRatio, h * startYRatio)
            lineTo(w * endXRatio, h * endYRatio)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        return suspendCancellableCoroutine { cont ->
            val dispatched = runCatching {
                dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
            }.getOrDefault(false)
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }
    }

    private suspend fun performScreenTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        return suspendCancellableCoroutine { cont ->
            val dispatched = runCatching {
                dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
            }.getOrDefault(false)
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }
    }

    fun executeTakeScreenshot(onResult: (Boolean, String) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onResult(false, "Screenshot otomatis lewat Aksesibilitas memerlukan Android 9 atau lebih baru.")
            return
        }
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            delay(180L)
            val ok = runCatching {
                performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            }.getOrDefault(false)
            if (ok) {
                onResult(true, "Screenshot layar berhasil diambil.")
            } else {
                onResult(false, "Gagal memicu screenshot sistem.")
            }
        }
    }

    fun executeNavigateBack(onResult: (Boolean, String) -> Unit) {
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            delay(90L)
            val ok = runCatching {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }.getOrDefault(false)
            if (ok) {
                onResult(true, "Kembali ke layar sebelumnya.")
            } else {
                onResult(false, "Gagal menjalankan perintah kembali.")
            }
        }
    }

    fun executeNavigateHome(onResult: (Boolean, String) -> Unit) {
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            delay(90L)
            val ok = runCatching {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }.getOrDefault(false)
            if (ok) {
                onResult(true, "Kembali ke beranda HP.")
            } else {
                onResult(false, "Gagal kembali ke beranda HP.")
            }
        }
    }

    fun executeLockScreen(onResult: (Boolean, String) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onResult(false, "Kunci layar otomatis lewat Aksesibilitas memerlukan Android 9 atau lebih baru.")
            return
        }
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            delay(140L)
            val ok = runCatching {
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }.getOrDefault(false)
            if (ok) {
                onResult(true, "Layar perangkat dikunci.")
            } else {
                onResult(false, "Gagal mengunci layar perangkat.")
            }
        }
    }

    fun executeClickScreenElement(targetText: String, onResult: (Boolean, String) -> Unit) {
        val cleanQuery = targetText.trim()
        if (cleanQuery.isBlank()) {
            onResult(false, "Sebutkan nama tombol atau elemen yang ingin diklik.")
            return
        }
        quickActionJob?.cancel()
        quickActionJob = scope.launch {
            val nodes = collectForeignAppNodes()
            val normQuery = cleanQuery.lowercase()
            val matched = nodes.filter { node ->
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                if (text.isBlank() && desc.isBlank()) return@filter false
                text == normQuery || desc == normQuery || text.contains(normQuery) || desc.contains(normQuery)
            }.minByOrNull { node ->
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val clickableBonus = if (node.isClickable || findClickableParent(node) != null) 0 else 10
                val textRank = when {
                    text == normQuery || desc == normQuery -> 0
                    text.startsWith(normQuery) || desc.startsWith(normQuery) -> 1
                    else -> 2
                }
                clickableBonus + textRank
            }

            if (matched == null) {
                onResult(false, "Tombol \"$cleanQuery\" tidak ditemukan di layar aktif.")
                return@launch
            }

            if (clickNodeOrAncestor(matched)) {
                onResult(true, "Mengklik \"$cleanQuery\".")
                return@launch
            }

            val rect = Rect()
            matched.getBoundsInScreen(rect)
            if (!rect.isEmpty) {
                val tapped = performScreenTap(rect.centerX().toFloat(), rect.centerY().toFloat())
                if (tapped) {
                    onResult(true, "Mengetuk \"$cleanQuery\".")
                    return@launch
                }
            }
            onResult(false, "Elemen \"$cleanQuery\" ditemukan tetapi tidak bisa diklik.")
        }
    }

    fun captureActiveScreenSnapshot(): ActiveScreenSnapshot? {
        val foreignRoots = collectForeignWindowRoots()
        val primaryRoot = foreignRoots.firstOrNull() ?: return null
        val pkg = primaryRoot.packageName?.toString().orEmpty()
        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString().trim()
        }.getOrNull().orEmpty().ifBlank {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }

        val collected = LinkedHashSet<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(primaryRoot)
        var visited = 0
        var totalChars = 0
        while (queue.isNotEmpty() && visited < 700 && totalChars < 2_600) {
            val cur = queue.removeFirst()
            visited++
            val t = cur.text?.toString()?.trim().orEmpty()
            val d = cur.contentDescription?.toString()?.trim().orEmpty()
            val chosen = t.ifBlank { d }
            if (chosen.length >= 2 && collected.add(chosen)) {
                totalChars += chosen.length + 1
            }
            for (i in 0 until cur.childCount) {
                cur.getChild(i)?.let { queue.add(it) }
            }
        }
        val joined = collected.joinToString("\n").take(2_500).trim()
        if (joined.isBlank()) return null
        return ActiveScreenSnapshot(
            packageName = pkg,
            appLabel = appLabel,
            contentText = joined
        )
    }

    private fun collectForeignWindowRoots(): List<AccessibilityNodeInfo> {
        val roots = mutableListOf<AccessibilityNodeInfo>()
        fun isForeign(root: AccessibilityNodeInfo?): Boolean {
            val p = root?.packageName?.toString().orEmpty()
            return p.isNotBlank() &&
                p != packageName &&
                !p.contains("systemui", ignoreCase = true) &&
                !p.contains("inputmethod", ignoreCase = true)
        }
        rootInActiveWindow?.takeIf(::isForeign)?.let { roots.add(it) }
        runCatching { windows }.getOrNull().orEmpty()
            .sortedByDescending { it.layer }
            .forEach { win ->
                val r = win.root
                if (r != null && isForeign(r) && roots.none { it == r }) {
                    roots.add(r)
                }
            }
        return roots
    }

    private fun collectForeignAppNodes(): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        val roots = collectForeignWindowRoots().ifEmpty {
            listOfNotNull(rootInActiveWindow)
        }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        roots.forEach { queue.add(it) }
        while (queue.isNotEmpty() && out.size < 650) {
            val cur = queue.removeFirst()
            out.add(cur)
            for (i in 0 until cur.childCount) {
                cur.getChild(i)?.let { queue.add(it) }
            }
        }
        return out
    }

    private fun currentActivePackage(): String {
        val rootPkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (rootPkg.isNotBlank() && rootPkg != packageName && !rootPkg.contains("systemui", ignoreCase = true)) {
            return rootPkg
        }
        return lastNonOverlayPackage
    }

    private fun detectForegroundPackage(nodes: List<AccessibilityNodeInfo>): String {
        val rootPkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (rootPkg.isNotBlank() && rootPkg != packageName && !rootPkg.contains("systemui", ignoreCase = true)) {
            return rootPkg
        }
        val nodePkg = nodes.firstOrNull {
            val p = it.packageName?.toString().orEmpty()
            p.isNotBlank() && p != packageName && !p.contains("systemui", ignoreCase = true)
        }?.packageName?.toString().orEmpty()
        if (nodePkg.isNotBlank()) return nodePkg
        return lastNonOverlayPackage
    }

    private fun isInstagramReelsActive(nodes: List<AccessibilityNodeInfo>): Boolean {
        return nodes.any { node ->
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val clipsPlayer = viewId.contains("clips_video") ||
                viewId.contains("clips_viewer") ||
                viewId.contains("clips_media") ||
                viewId.contains("clips_ufi") ||
                viewId.contains("reel_viewer")
            val selectedTab = node.isSelected && (
                text == "reels" || desc == "reels" || viewId.contains("clips_tab")
                )
            clipsPlayer || selectedTab
        }
    }

    private fun isYouTubeShortsActive(nodes: List<AccessibilityNodeInfo>): Boolean {
        val hasShortsPlayer = nodes.any { node ->
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            viewId.contains("reel_watch") ||
                viewId.contains("reel_player") ||
                viewId.contains("reel_recycler") ||
                viewId.contains("reel_progress") ||
                viewId.contains("shorts_player") ||
                (node.isSelected && (text == "shorts" || desc == "shorts" || desc.contains("shorts")))
        }
        return hasShortsPlayer
    }

    private fun typeTextIntoCurrentChat(textToType: String): Boolean {
        val dmHeight = resources.displayMetrics.heightPixels.coerceAtLeast(800)
        val nodes = collectActiveAndWindowNodes()
        val editables = nodes.filter { node ->
            val cls = node.className?.toString().orEmpty()
            node.isEditable || cls.contains("EditText", ignoreCase = true)
        }.filter { node ->
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.lowercase().orEmpty()
            } else {
                ""
            }
            !viewId.contains("search") && !hint.contains("cari") && !hint.contains("search")
        }

        if (editables.isEmpty()) return false

        val bounds = Rect()
        val target = editables.minByOrNull { node ->
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            node.getBoundsInScreen(bounds)
            val isBottomHalf = bounds.bottom > dmHeight * 0.45f
            val looksComposer = viewId.contains("entry") ||
                viewId.contains("message") ||
                viewId.contains("composer") ||
                viewId.contains("chat_input") ||
                viewId.contains("comment") ||
                viewId.contains("input")
            when {
                looksComposer && isBottomHalf -> 0
                looksComposer -> 1
                node.isFocused && isBottomHalf -> 2
                isBottomHalf -> 3
                else -> 4
            }
        } ?: return false

        clickNodeOrAncestor(target)
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

        val currentText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && target.isShowingHintText) {
            ""
        } else {
            target.text?.toString().orEmpty()
        }
        val finalText = if (currentText.isNotBlank() && !currentText.equals(textToType, ignoreCase = true)) {
            "$currentText $textToType".trim()
        } else {
            textToType
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private suspend fun executeTabSwitch(tabTarget: String): Boolean {
        val normalized = tabTarget.trim().lowercase()
        repeat(8) {
            val nodes = collectActiveAndWindowNodes()
            val matching = nodes.filter { node ->
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val viewId = node.viewIdResourceName?.lowercase().orEmpty()
                val matchesReelsId = normalized == "reels" && (viewId.contains("clips_tab") || viewId.contains("reels_tab"))
                val matchesText = text == normalized || desc == normalized ||
                    text.contains(normalized) || desc.contains(normalized)
                (matchesReelsId || matchesText) &&
                    (node.isClickable || findClickableParent(node) != null)
            }
            val candidate = matching.minByOrNull { node ->
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val viewId = node.viewIdResourceName?.lowercase().orEmpty()
                val isNavId = viewId.contains("tab") || viewId.contains("clips") ||
                    viewId.contains("reels") || viewId.contains("nav") || viewId.contains("bottom") ||
                    viewId.contains("pivot")
                val isExact = text == normalized || desc == normalized ||
                    (normalized == "reels" && viewId.contains("clips_tab"))
                when {
                    isExact && isNavId -> 0
                    isExact && !node.isSelected -> 1
                    isExact -> 2
                    isNavId -> 3
                    else -> 4
                }
            }
            if (candidate != null && clickNodeOrAncestor(candidate)) {
                Log.i(A11Y_TAG, "Clicked tab '$tabTarget'")
                return true
            }
            delay(350L)
        }
        return false
    }

    private suspend fun executeSearchAndOpen(
        targetPackage: String,
        queryText: String,
        isChatOrGroup: Boolean,
        preferChannel: Boolean
    ) {
        val normQuery = queryText.trim().lowercase()

        // Step A: If the target chat/item is already visible on the main list (e.g. recent WhatsApp chat), tap directly
        if (isChatOrGroup) {
            val directHit = findResultNodeByQuery(normQuery, excludeEditText = true)
            if (directHit != null && clickNodeOrAncestor(directHit)) {
                Log.i(A11Y_TAG, "Opened visible chat directly: $queryText")
                return
            }
        }

        // Step B: Find or activate the Search input field
        var editNode = findSearchInputNode()
        if (editNode == null) {
            val searchTrigger = findSearchButtonNode(targetPackage)
            if (searchTrigger != null) {
                clickNodeOrAncestor(searchTrigger)
                delay(480L)
                editNode = findSearchInputNode()
            }
        }

        if (editNode != null) {
            editNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, queryText)
            }
            editNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

            // Wait for search results (or press Enter for YouTube on API 30+)
            delay(650L)
            if (!isChatOrGroup && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    editNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
                delay(900L)
            }

            // Step C: Find and click matching row / channel / chat
            repeat(8) {
                val matchNode = if (preferChannel) {
                    findResultNodeByQuery(normQuery, excludeEditText = true, preferSubtitle = "@$normQuery")
                        ?: findResultNodeByQuery(normQuery, excludeEditText = true)
                } else {
                    findResultNodeByQuery(normQuery, excludeEditText = true)
                }
                if (matchNode != null && clickNodeOrAncestor(matchNode)) {
                    Log.i(A11Y_TAG, "Opened matched search result for '$queryText'")
                    return
                }
                delay(350L)
            }
        }
    }

    private fun findSearchButtonNode(targetPackage: String): AccessibilityNodeInfo? {
        val nodes = collectActiveAndWindowNodes()
        return nodes.firstOrNull { node ->
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val text = node.text?.toString()?.lowercase().orEmpty()
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val looksSearch = desc.contains("search") || desc.contains("cari") ||
                text.contains("search") || text.contains("cari") ||
                text.contains("ask meta") ||
                viewId.contains("menuitem_search") ||
                viewId.contains("search_button") ||
                viewId.contains("search_bar") ||
                (targetPackage.contains("whatsapp") && viewId.contains("search"))
            looksSearch && (node.isClickable || findClickableParent(node) != null)
        }
    }

    private fun findSearchInputNode(): AccessibilityNodeInfo? {
        val nodes = collectActiveAndWindowNodes()
        val editables = nodes.filter { node ->
            val cls = node.className?.toString().orEmpty()
            node.isEditable || cls.contains("EditText", ignoreCase = true)
        }
        return editables.firstOrNull {
            val viewId = it.viewIdResourceName?.lowercase().orEmpty()
            it.isFocused || viewId.contains("search")
        } ?: editables.firstOrNull()
    }

    private fun findResultNodeByQuery(
        normQuery: String,
        excludeEditText: Boolean,
        preferSubtitle: String? = null
    ): AccessibilityNodeInfo? {
        val nodes = collectActiveAndWindowNodes()
        val candidates = nodes.filter { node ->
            if (excludeEditText && (node.isEditable || node.className?.toString()?.contains("EditText", true) == true)) {
                return@filter false
            }
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            if (text.isBlank() && desc.isBlank()) return@filter false
            val matchesQuery = text.contains(normQuery) || desc.contains(normQuery)
            val matchesAlt = preferSubtitle != null && (text.contains(preferSubtitle) || desc.contains(preferSubtitle))
            (matchesQuery || matchesAlt) && (node.isClickable || findClickableParent(node) != null)
        }
        return candidates.minByOrNull { node ->
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            when {
                text == normQuery -> 0
                preferSubtitle != null && text.contains(preferSubtitle) -> 1
                text.startsWith(normQuery) -> 2
                else -> 3
            }
        }
    }

    private fun collectActiveAndWindowNodes(): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        val roots = buildList {
            rootInActiveWindow?.let { add(it) }
            runCatching { windows }.getOrNull().orEmpty().forEach { win ->
                win.root?.let { root ->
                    if (none { it == root }) add(root)
                }
            }
        }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        roots.forEach { queue.add(it) }
        while (queue.isNotEmpty() && out.size < 650) {
            val cur = queue.removeFirst()
            out.add(cur)
            for (i in 0 until cur.childCount) {
                cur.getChild(i)?.let { queue.add(it) }
            }
        }
        return out
    }

    private fun findClickableParent(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur = node.parent
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable) return cur
            cur = cur.parent
            depth++
        }
        return null
    }

    private fun clickNodeOrAncestor(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        val parent = findClickableParent(node)
        return parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    companion object {
        @Volatile
        private var instance: SyrionAccessibilityService? = null

        @Volatile
        private var pendingTask: AutomationTask? = null

        private val _isServiceConnected = MutableStateFlow(false)
        val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()

        fun isEnabled(): Boolean = instance != null

        fun getInstance(): SyrionAccessibilityService? = instance

        fun enqueueTask(task: AutomationTask) {
            pendingTask = task
            instance?.triggerPendingTask()
        }
    }
}

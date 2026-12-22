package com.example.assistant

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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

private const val A11Y_TAG = "SyrionA11yService"

data class AutomationTask(
    val targetPackage: String,
    val searchQuery: String = "",
    val chatTarget: String = "",
    val tabTarget: String = "",
    val preferChannel: Boolean = false,
    val expiresAtMs: Long = System.currentTimeMillis() + 18_000L
)

class SyrionAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var runnerJob: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isServiceConnected.value = true
        Log.i(A11Y_TAG, "Syrion AccessibilityService connected")
        pendingTask?.let { startTaskRunner(it) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val task = pendingTask ?: return
        if (System.currentTimeMillis() > task.expiresAtMs) {
            pendingTask = null
            return
        }
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg == task.targetPackage && (runnerJob == null || runnerJob?.isActive == false)) {
            startTaskRunner(task)
        }
    }

    override fun onInterrupt() {
        runnerJob?.cancel()
    }

    override fun onDestroy() {
        runnerJob?.cancel()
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
            } catch (e: Exception) {
                Log.w(A11Y_TAG, "Automation task failed", e)
            } finally {
                if (pendingTask == task) {
                    pendingTask = null
                }
            }
        }
    }

    private suspend fun executeTabSwitch(tabTarget: String) {
        val normalized = tabTarget.trim().lowercase()
        repeat(8) {
            val root = rootInActiveWindow ?: return@repeat
            val nodes = collectAllNodes(root)
            val matching = nodes.filter { node ->
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                (text == normalized || desc == normalized ||
                    text.contains(normalized) || desc.contains(normalized)) &&
                    (node.isClickable || findClickableParent(node) != null)
            }
            val candidate = matching.minByOrNull { node ->
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val viewId = node.viewIdResourceName?.lowercase().orEmpty()
                val isNavId = viewId.contains("tab") || viewId.contains("clips") ||
                    viewId.contains("reels") || viewId.contains("nav") || viewId.contains("bottom")
                val isExact = text == normalized || desc == normalized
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
                return
            }
            delay(350L)
        }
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

            // Wait for search results (or press Enter for YouTube)
            delay(650L)
            if (!isChatOrGroup) {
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
        val root = rootInActiveWindow ?: return null
        val nodes = collectAllNodes(root)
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
        val root = rootInActiveWindow ?: return null
        val nodes = collectAllNodes(root)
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
        val root = rootInActiveWindow ?: return null
        val nodes = collectAllNodes(root)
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

    private fun collectAllNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty() && out.size < 450) {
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

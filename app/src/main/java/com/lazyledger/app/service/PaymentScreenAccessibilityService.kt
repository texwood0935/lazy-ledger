package com.lazyledger.app.service

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.lazyledger.app.LazyLedgerApplication
import com.lazyledger.app.domain.PaymentNotificationParser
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

/**
 * Strictly scoped AccessibilityService for WeChat & Alipay payment screens.
 *
 * Key engineering fixes (v1.3.3):
 * 1. Trailing-edge debounce (220ms) + settle rescan (480ms on window transitions) so dynamically loaded
 *    WeChat payment/bill nodes are never dropped by a leading-edge throttle.
 * 2. Per-window independent snapshot collection (topmost/dialog window first) so a background chat window
 *    never poisons a foreground payment dialog.
 * 3. Deep traversal (MAX_TREE_DEPTH = 48, MAX_NODES_PER_WINDOW = 320) with flagIncludeNotImportantViews,
 *    collecting both text and distinct contentDescription.
 * 4. Snapshots UI nodes safely on Main looper, then offloads parsing & Room DB work to Dispatchers.IO.
 */
class PaymentScreenAccessibilityService : AccessibilityService() {

    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var debounceScanJob: Job? = null
    private var settleRescanJob: Job? = null
    private var burstStartElapsedMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        _isConnected.value = true
        Log.i(TAG, "PaymentScreenAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in ALLOWED_PACKAGES) return

        val eventType = event.eventType
        val className = event.className?.toString()?.substringAfterLast('.')
        val now = System.currentTimeMillis()

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            burstStartElapsedMs = 0L
            debounceScanJob?.cancel()
            settleRescanJob?.cancel()

            // Quick post-transition scan + delayed settle scan for async WeChat wallet/bill rendering
            debounceScanJob = mainScope.launch {
                delay(STATE_CHANGE_INITIAL_DELAY_MS)
                captureAndDispatch(pkg, "WINDOW_STATE", className)
            }
            settleRescanJob = mainScope.launch {
                delay(STATE_CHANGE_SETTLE_DELAY_MS)
                captureAndDispatch(pkg, "WINDOW_SETTLE", className)
            }
        } else {
            // Trailing-edge debounce with max-wait ceiling so continuous animations cannot starve scans
            if (burstStartElapsedMs == 0L) {
                burstStartElapsedMs = now
            }
            val elapsedInBurst = now - burstStartElapsedMs
            if (elapsedInBurst >= MAX_DEBOUNCE_WAIT_MS) {
                burstStartElapsedMs = 0L
                debounceScanJob?.cancel()
                captureAndDispatch(pkg, "CONTENT_FLUSH", className)
            } else {
                debounceScanJob?.cancel()
                debounceScanJob = mainScope.launch {
                    delay(CONTENT_DEBOUNCE_MS)
                    burstStartElapsedMs = 0L
                    captureAndDispatch(pkg, "CONTENT_SETTLE", className)
                }
            }
        }
    }

    private fun captureAndDispatch(
        pkg: String,
        triggerTag: String,
        className: String?
    ) {
        val windowSnapshots = collectIndependentWindows(pkg)
        val capturedAtMs = System.currentTimeMillis()
        val app = application as? LazyLedgerApplication ?: return

        ioScope.launch {
            runCatching {
                app.ingestionCoordinator.processScreenSnapshots(
                    packageName = pkg,
                    windowTextLists = windowSnapshots,
                    triggerTag = triggerTag,
                    className = className,
                    eventTimeMs = capturedAtMs
                )
            }.onFailure { err ->
                Log.w(TAG, "Failed to process screen snapshots for $pkg", err)
            }
        }
    }

    /**
     * Collects text nodes from EACH window belonging to [pkg] independently,
     * ordered topmost/active first (dialog overlays before underlying pages).
     */
    private fun collectIndependentWindows(pkg: String): List<List<String>> {
        val result = ArrayList<List<String>>(4)
        val seenWindowIds = HashSet<Int>()

        try {
            // 1. Active window root first (usually the topmost dialog or foreground page)
            val activeRoot = rootInActiveWindow
            if (activeRoot != null && activeRoot.packageName?.toString() == pkg) {
                seenWindowIds.add(activeRoot.windowId)
                val texts = ArrayList<String>(64)
                collectVisibleTexts(activeRoot, texts, depth = 0)
                result.add(texts)
            }

            // 2. Remaining interactive windows sorted by layer descending (highest overlay first)
            val allWindows = windows?.sortedByDescending { it.layer }.orEmpty()
            for (win in allWindows) {
                val root = win.root ?: continue
                if (root.packageName?.toString() != pkg) continue
                if (!seenWindowIds.add(root.windowId)) continue
                val texts = ArrayList<String>(64)
                collectVisibleTexts(root, texts, depth = 0)
                result.add(texts)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Window snapshot error", e)
        }

        return result
    }

    private fun collectVisibleTexts(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        depth: Int
    ) {
        if (node == null || depth > MAX_TREE_DEPTH || out.size >= MAX_NODES_PER_WINDOW) return

        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty() && text.length <= MAX_NODE_TEXT_LENGTH) {
            out.add(text)
        }
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty() && desc.length <= MAX_NODE_TEXT_LENGTH && desc != text && out.size < MAX_NODES_PER_WINDOW) {
            out.add(desc)
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (out.size >= MAX_NODES_PER_WINDOW) break
            val child = node.getChild(i) ?: continue
            collectVisibleTexts(child, out, depth + 1)
        }
    }

    override fun onInterrupt() {
        debounceScanJob?.cancel()
        settleRescanJob?.cancel()
    }

    override fun onDestroy() {
        _isConnected.value = false
        debounceScanJob?.cancel()
        settleRescanJob?.cancel()
        mainScope.cancel()
        ioScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LazyLedgerA11y"
        private const val STATE_CHANGE_INITIAL_DELAY_MS = 120L
        private const val STATE_CHANGE_SETTLE_DELAY_MS = 480L
        private const val CONTENT_DEBOUNCE_MS = 220L
        private const val MAX_DEBOUNCE_WAIT_MS = 650L
        private const val MAX_TREE_DEPTH = 48
        private const val MAX_NODES_PER_WINDOW = 320
        private const val MAX_NODE_TEXT_LENGTH = 80

        private val ALLOWED_PACKAGES: Set<String> =
            PaymentNotificationParser.WECHAT_PACKAGES + PaymentNotificationParser.ALIPAY_PACKAGES

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}

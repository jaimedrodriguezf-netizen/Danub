package com.danub.v2.service

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.danub.v2.detection.OfferDetectionEngine
import com.danub.v2.overlay.OfferOverlayController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reads Uber Driver window text through accessibility and feeds the shared offer
 * detection engine. It is a lightweight reading path; OCR covers cards that are not
 * exposed in the accessibility tree.
 */
class DanubAccessibilityService : AccessibilityService() {

    companion object {
        const val UBER_DRIVER_PACKAGE = "com.ubercab.driver"

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engine = OfferDetectionEngine()
    private var lastEventAt = 0L
    private var lastText = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (!isUberPackage(pkg)) return
        val now = SystemClock.uptimeMillis()
        if (now - lastEventAt < 250L) return
        lastEventAt = now

        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return
        val text = collectText(root)
        if (text.isBlank() || text == lastText) return
        lastText = text

        scope.launch {
            val evaluation = withContext(Dispatchers.Default) { engine.evaluate(text) }
            if (evaluation != null) {
                OfferOverlayController.showOffer(applicationContext, evaluation)
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        isRunning = false
        scope.cancel()
        super.onDestroy()
    }

    private fun isUberPackage(pkg: String): Boolean =
        pkg == UBER_DRIVER_PACKAGE || pkg.contains("ubercab")

    private fun collectText(root: AccessibilityNodeInfo): String {
        val lines = LinkedHashSet<String>()
        val visited = intArrayOf(0)
        collectNode(root, lines, 0, visited)
        return lines.joinToString("\n").take(5000)
    }

    private fun collectNode(
        node: AccessibilityNodeInfo?,
        lines: MutableSet<String>,
        depth: Int,
        visited: IntArray
    ) {
        if (node == null || depth > 30 || visited[0] >= 800) return
        visited[0]++
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(lines::add)
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(lines::add)
        for (i in 0 until node.childCount) {
            collectNode(node.getChild(i), lines, depth + 1, visited)
        }
    }
}

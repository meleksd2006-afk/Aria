package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bridges AccessibilityService actions safely to ScreenTools.
 * Fixes PDF bugs:
 * - Caps collected nodes to prevent blowing up LLM context windows.
 * - Filters empty non-interactive containers to keep snapshots clean.
 * - Captures node reference atomically before tap/gesture to avoid race crashes.
 * - Guards stale AccessibilityNodeInfo calls with refresh() + runCatching.
 * - Guards negative gesture coordinates before dispatchGesture.
 */
class AccessibilityBridge(@Suppress("unused") private val context: Context) {

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    @Volatile
    private var service: ScreenReaderService? = null

    @Volatile
    private var lastNodes: List<UiNode> = emptyList()

    fun attach(s: ScreenReaderService) {
        service = s
        _isConnected.value = true
    }

    fun detach() {
        service = null
        lastNodes = emptyList()
        _isConnected.value = false
    }

    fun snapshot(): ScreenSnapshot? {
        val svc = service ?: return null
        val root = runCatching { svc.rootInActiveWindow }.getOrNull() ?: return null
        val collected = mutableListOf<UiNode>()
        var counter = 0

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_DEPTH || collected.size >= MAX_NODES) return
            val rect = Rect()
            val gotBounds = runCatching {
                node.getBoundsInScreen(rect)
                true
            }.getOrDefault(false)
            if (gotBounds && rect.width() > 0 && rect.height() > 0) {
                val text = runCatching { node.text?.toString() }.getOrNull()
                val desc = runCatching { node.contentDescription?.toString() }.getOrNull()
                val clickable = runCatching { node.isClickable }.getOrDefault(false)
                val editable = runCatching { node.isEditable }.getOrDefault(false)
                val scrollable = runCatching { node.isScrollable }.getOrDefault(false)
                val hasInfo = !text.isNullOrBlank() || !desc.isNullOrBlank() || clickable || editable || scrollable

                if (hasInfo) {
                    collected += UiNode(
                        index = counter++,
                        depth = depth,
                        className = runCatching { node.className?.toString() }.getOrNull() ?: "View",
                        text = text,
                        desc = desc,
                        clickable = clickable,
                        editable = editable,
                        scrollable = scrollable,
                        bounds = rect,
                        node = node
                    )
                }
            }
            val childCount = runCatching { node.childCount }.getOrDefault(0)
            for (i in 0 until childCount) {
                if (collected.size >= MAX_NODES) break
                val child = runCatching { node.getChild(i) }.getOrNull()
                walk(child, depth + 1)
            }
        }

        walk(root, 0)
        lastNodes = collected
        val pkg = runCatching { root.packageName?.toString() }.getOrNull() ?: "?"
        return ScreenSnapshot(pkg, collected)
    }

    fun tap(index: Int): Boolean {
        val uiNode = lastNodes.getOrNull(index) ?: return false
        val node = uiNode.node
        runCatching { node.refresh() }
        val clickedDirect = runCatching {
            node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }.getOrDefault(false)
        if (clickedDirect) return true

        var parent = runCatching { node.parent }.getOrNull()
        var hops = 0
        while (parent != null && hops < 4) {
            val clickedParent = runCatching {
                parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }.getOrDefault(false)
            if (clickedParent) return true
            parent = runCatching { parent.parent }.getOrNull()
            hops++
        }
        return tapGesture(uiNode.bounds)
    }

    private fun tapGesture(bounds: Rect): Boolean {
        val svc = service ?: return false
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        if (x < 0f || y < 0f) return false
        return runCatching {
            val path = Path().apply { moveTo(x, y) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
                .build()
            svc.dispatchGesture(gesture, null, null)
        }.getOrDefault(false)
    }

    fun setText(index: Int, text: String): Boolean {
        val uiNode = lastNodes.getOrNull(index) ?: return false
        val node = uiNode.node
        runCatching { node.refresh() }
        return runCatching {
            if (!node.isEditable) return false
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
    }

    fun scroll(forward: Boolean): Boolean {
        val target = lastNodes.firstOrNull { it.scrollable }?.node
            ?: runCatching { service?.rootInActiveWindow }.getOrNull()
            ?: return false
        runCatching { target.refresh() }
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        return runCatching { target.performAction(action) }.getOrDefault(false)
    }

    fun global(action: String): Boolean {
        val svc = service ?: return false
        val code = when (action) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        return runCatching { svc.performGlobalAction(code) }.getOrDefault(false)
    }

    private companion object {
        const val MAX_DEPTH = 40
        const val MAX_NODES = 160
    }
}

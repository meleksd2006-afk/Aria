package com.example.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

data class UiNode(
    val index: Int,
    val depth: Int,
    val className: String,
    val text: String?,
    val desc: String?,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val bounds: Rect,
    val node: AccessibilityNodeInfo
)

data class ScreenSnapshot(
    val packageName: String,
    val nodes: List<UiNode>
) {
    fun render(): String = buildString {
        appendLine("package=$packageName nodes=${nodes.size}")
        for (n in nodes) {
            append('[').append(n.index).append("] ")
            append(n.className.substringAfterLast('.'))
            if (n.clickable) append(" clickable")
            if (n.editable) append(" editable")
            if (n.scrollable) append(" scrollable")
            n.text?.takeIf { it.isNotBlank() }?.let {
                append(" text=\"").append(it.take(120)).append('"')
            }
            n.desc?.takeIf { it.isNotBlank() }?.let {
                append(" desc=\"").append(it.take(120)).append('"')
            }
            append(" bounds=").append(n.bounds.toShortString())
            appendLine()
        }
    }.trimEnd()
}

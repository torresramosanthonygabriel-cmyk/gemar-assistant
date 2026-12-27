package com.gemar.android

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

object GemarBridge {
    var accessibilityService: GemarAccessibilityService? = null
    var notificationService: GemarNotificationService? = null

    fun dumpScreenTexts(): List<String> {
        val root = accessibilityService?.rootInActiveWindow ?: return emptyList()
        val items = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(items::add)
            node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(items::add)
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(root)
        return items.distinct().take(50)
    }

    fun clickByText(text: String): Boolean {
        val root = accessibilityService?.rootInActiveWindow ?: return false
        root.findAccessibilityNodeInfosByText(text).forEach { node ->
            var current: AccessibilityNodeInfo? = node
            while (current != null) {
                if (current.isClickable) return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                current = current.parent
            }
        }
        return false
    }

    fun setText(text: String): Boolean {
        val root = accessibilityService?.rootInActiveWindow ?: return false
        fun findEdit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isEditable) return node
            for (i in 0 until node.childCount) {
                findEdit(node.getChild(i))?.let { return it }
            }
            return null
        }
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEdit(root) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun globalAction(actionId: Int): Boolean =
        accessibilityService?.performGlobalAction(actionId) ?: false
}

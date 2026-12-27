package com.ewana.assistant

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class EwanaAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile
        var activeInstance: EwanaAccessibilityService? = null

        fun captureCurrentScreenText(maxChars: Int = 2500): String {
            val svc = activeInstance ?: return ""
            val root = svc.rootInActiveWindow ?: return ""
            val sb = StringBuilder()
            collectNodes(root, sb, maxChars)
            return sb.toString().trim()
        }

        private fun collectNodes(node: AccessibilityNodeInfo?, sb: StringBuilder, maxChars: Int) {
            if (node == null || sb.length >= maxChars) return
            val txt = node.text?.toString()?.trim()
            if (!txt.isNullOrEmpty()) {
                sb.append(txt).append("\n")
            }
            for (i in 0 until node.childCount) {
                collectNodes(node.getChild(i), sb, maxChars)
                if (sb.length >= maxChars) break
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        activeInstance = null
        super.onDestroy()
    }
}

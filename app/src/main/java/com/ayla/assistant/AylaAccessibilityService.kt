package com.ayla.assistant

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class AylaAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { }
    override fun onInterrupt() { }
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }
    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }
    fun screenshot(): Boolean =
        performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun recents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun notifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun quickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    fun lockScreen(): Boolean = try {
        performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    } catch (e: Exception) { false }
    fun scroll(forward: Boolean): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val action = if (forward)
                android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            fun walk(n: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
                if (n == null) return false
                if (n.isScrollable && n.performAction(action)) return true
                for (i in 0 until n.childCount) if (walk(n.getChild(i))) return true
                return false
            }
            walk(root)
        } catch (e: Exception) { false }
    }

    companion object {
        var instance: AylaAccessibilityService? = null
    }
}

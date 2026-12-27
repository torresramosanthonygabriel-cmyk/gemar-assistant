package com.gemar.android

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class GemarAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        GemarBridge.accessibilityService = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (GemarBridge.accessibilityService == this) GemarBridge.accessibilityService = null
        super.onDestroy()
    }
}

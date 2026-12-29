package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.example.di.AppGraph

class ScreenReaderService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        AppGraph.install(applicationContext)
        AppGraph.get().screen.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        runCatching { AppGraph.get().screen.detach() }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        runCatching { AppGraph.get().screen.detach() }
        super.onDestroy()
    }
}

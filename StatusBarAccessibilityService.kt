package com.example.ringstatusbar

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

class StatusBarAccessibilityService : AccessibilityService() {

    companion object {
        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, StatusBarAccessibilityService::class.java)
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabledServices.split(':').any { entry ->
                ComponentName.unflattenFromString(entry)?.equals(expected) == true
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (Settings.canDrawOverlays(this)) {
            startForegroundService(Intent(this, OverlayService::class.java))
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Не перезапускаем оверлей, если пользователь сам нажал «Остановить»
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            OverlayService.isRunning &&
            Settings.canDrawOverlays(this)
        ) {
            startForegroundService(
                Intent(this, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_UPDATE_LAYOUT
                }
            )
        }
    }

    override fun onInterrupt() { }
}

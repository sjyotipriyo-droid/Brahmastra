package com.jyotipriyo.brahmastra.services

import android.app.NotificationManager
import android.content.Context
import android.content.Intent

object ModeAutomationHelper {
    private const val PREFS_NAME = "brahmastra_prefs"

    fun applyMode(context: Context, mode: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isFocusMode = mode == "Study Mode" || mode == "Gaming Mode" || mode == "Sleep Mode"

        prefs.edit()
            .putString("active_working_mode", mode)
            .putBoolean("auto_reply_on", isFocusMode)
            .apply()

        // Apply Priority DND automatically if user has granted DND policy access
        try {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm != null && nm.isNotificationPolicyAccessGranted) {
                val targetFilter = if (isFocusMode) {
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY
                } else {
                    NotificationManager.INTERRUPTION_FILTER_ALL
                }
                nm.setInterruptionFilter(targetFilter)
            }
        } catch (_: Exception) {}

        val modeIntent = Intent(FloatingToggleService.ACTION_MODE_CHANGED).apply {
            setPackage(context.packageName)
            putExtra(FloatingToggleService.EXTRA_MODE, mode)
        }
        context.sendBroadcast(modeIntent)

        val syncIntent = Intent(FloatingToggleService.ACTION_STATE_SYNC).apply {
            setPackage(context.packageName)
        }
        context.sendBroadcast(syncIntent)
    }
}

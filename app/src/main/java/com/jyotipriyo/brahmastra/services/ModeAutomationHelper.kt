package com.jyotipriyo.brahmastra.services

import android.app.NotificationManager
import android.content.Context
import android.content.Intent

object ModeAutomationHelper {
    private const val PREFS_NAME = "brahmastra_prefs"

    fun applyMode(context: Context, modeName: String) {
        val profile = ModeRepository.getModeByName(context, modeName)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val editor = prefs.edit()
            .putString("active_working_mode", profile.name)
            .putBoolean("auto_reply_on", profile.enableAutoReply)
            .putBoolean("vip_bypass_on", profile.enableVipBypass)
            .putBoolean("phishing_guard_on", profile.enablePhishingGuard)
            .putBoolean("smart_otp_on", profile.enableSmartOtp)

        if (profile.enableAutoReply && profile.customReplyMsg.isNotBlank()) {
            editor.putString("auto_reply_msg", profile.customReplyMsg.trim())
        }
        editor.apply()

        // Apply Priority DND according to the mode's toggle
        try {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm != null && nm.isNotificationPolicyAccessGranted) {
                val targetFilter = if (profile.enableDnd) {
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY
                } else {
                    NotificationManager.INTERRUPTION_FILTER_ALL
                }
                nm.setInterruptionFilter(targetFilter)
            }
        } catch (_: Exception) {}

        val modeIntent = Intent(FloatingToggleService.ACTION_MODE_CHANGED).apply {
            setPackage(context.packageName)
            putExtra(FloatingToggleService.EXTRA_MODE, profile.name)
        }
        context.sendBroadcast(modeIntent)

        val syncIntent = Intent(FloatingToggleService.ACTION_STATE_SYNC).apply {
            setPackage(context.packageName)
        }
        context.sendBroadcast(syncIntent)
    }
}

package com.jyotipriyo.brahmastra.core

import android.content.Context
import android.content.SharedPreferences

enum class WorkingMode(val label: String) {
    NORMAL("Normal"),
    STUDY("Study Mode"),
    GAMING("Gaming Mode"),
    SLEEP("Sleep Mode"),
    BATTERY("Battery Saver")
}

class BrahmastraPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("brahmastra_offline_prefs", Context.MODE_PRIVATE)

    var activeMode: WorkingMode
        get() = WorkingMode.entries.find { it.name == prefs.getString("active_mode", "NORMAL") } ?: WorkingMode.NORMAL
        set(value) = prefs.edit().putString("active_mode", value.name).apply()

    var floatingToggleEnabled: Boolean
        get() = prefs.getBoolean("floating_toggle", false)
        set(value) = prefs.edit().putBoolean("floating_toggle", value).apply()

    var autoReplyEnabled: Boolean
        get() = prefs.getBoolean("auto_reply_enabled", false)
        set(value) = prefs.edit().putBoolean("auto_reply_enabled", value).apply()

    var unknownOnly: Boolean
        get() = prefs.getBoolean("unknown_only", true)
        set(value) = prefs.edit().putBoolean("unknown_only", value).apply()

    var humanDelaySec: Int
        get() = prefs.getInt("human_delay_sec", 4)
        set(value) = prefs.edit().putInt("human_delay_sec", value).apply()

    var greetingMessage: String
        get() = prefs.getString("greeting_msg", "Hello! How can I help you?") ?: "Hello! How can I help you?"
        set(value) = prefs.edit().putString("greeting_msg", value).apply()

    var phishingGuardEnabled: Boolean
        get() = prefs.getBoolean("phishing_guard", true)
        set(value) = prefs.edit().putBoolean("phishing_guard", value).apply()

    var smartOtpEnabled: Boolean
        get() = prefs.getBoolean("smart_otp", true)
        set(value) = prefs.edit().putBoolean("smart_otp", value).apply()

    var lockScreenOtpEnabled: Boolean
        get() = prefs.getBoolean("lockscreen_otp", true)
        set(value) = prefs.edit().putBoolean("lockscreen_otp", value).apply()

    var antiDeleteEnabled: Boolean
        get() = prefs.getBoolean("anti_delete", true)
        set(value) = prefs.edit().putBoolean("anti_delete", value).apply()

    var vipBypassEnabled: Boolean
        get() = prefs.getBoolean("vip_bypass", true)
        set(value) = prefs.edit().putBoolean("vip_bypass", value).apply()

    var vipContactsRaw: String
        get() = prefs.getString("vip_contacts", "Maa, Baba") ?: "Maa, Baba"
        set(value) = prefs.edit().putString("vip_contacts", value).apply()
}

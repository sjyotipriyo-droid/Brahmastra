package com.jyotipriyo.brahmastra.services

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class CustomModeProfile(
    val id: String,
    val name: String,
    val colorHex: String,
    val faceStyle: String, // NORMAL, STUDY, GAMING, SLEEP, WORK
    val enableDnd: Boolean,
    val enableAutoReply: Boolean,
    val customReplyMsg: String,
    val enableVipBypass: Boolean,
    val enablePhishingGuard: Boolean,
    val enableSmartOtp: Boolean,
    val isLockedDefault: Boolean = false,
    val autoExpireMinutes: Int = 0
) {
    fun colorInt(): Int = try {
        Color.parseColor(colorHex)
    } catch (_: Exception) {
        Color.parseColor("#38BDF8")
    }

    fun shortSummary(): String {
        val parts = mutableListOf<String>()
        if (enableDnd) parts.add("DND")
        if (enableAutoReply) parts.add("Reply")
        if (enableVipBypass) parts.add("VIP")
        if (!enableSmartOtp) parts.add("No OTP")
        if (autoExpireMinutes > 0) parts.add("${autoExpireMinutes}m")
        return if (parts.isEmpty()) "All Standard" else parts.joinToString(" • ")
    }
}

object ModeRepository {
    private const val PREFS_NAME = "brahmastra_prefs"
    private const val KEY_MODES_JSON = "custom_modes_json"

    val colorPalette = listOf(
        "#38BDF8" to "Cyan",
        "#EAB308" to "Gold",
        "#22C55E" to "Green",
        "#A855F7" to "Violet",
        "#F43F5E" to "Crimson",
        "#FB923C" to "Amber"
    )

    val faceStyles = listOf(
        "NORMAL" to "^ ^ Relaxed",
        "STUDY" to "— — Focus",
        "GAMING" to "\\ / Gaming",
        "SLEEP" to "u u Sleep",
        "WORK" to "[• •] Work"
    )

    val extraFaceStyles = listOf(
        "WINK" to "^ - Wink",
        "COOL" to "■ ■ Shades",
        "BOLT" to "⚡ Bolt",
        "STAR" to "★ Star",
        "SHIELD" to "◆ Shield",
        "DEAD" to "× × Stealth"
    )

    private fun defaultModes(): List<CustomModeProfile> = listOf(
        CustomModeProfile(
            id = "mode_normal",
            name = "Normal",
            colorHex = "#38BDF8",
            faceStyle = "NORMAL",
            enableDnd = false,
            enableAutoReply = false,
            customReplyMsg = "",
            enableVipBypass = false,
            enablePhishingGuard = true,
            enableSmartOtp = true,
            isLockedDefault = true
        ),
        CustomModeProfile(
            id = "mode_study",
            name = "Study Mode",
            colorHex = "#EAB308",
            faceStyle = "STUDY",
            enableDnd = true,
            enableAutoReply = true,
            customReplyMsg = "Currently in class, will reply once I'm free.",
            enableVipBypass = true,
            enablePhishingGuard = true,
            enableSmartOtp = true,
            isLockedDefault = false
        ),
        CustomModeProfile(
            id = "mode_gaming",
            name = "Gaming Mode",
            colorHex = "#22C55E",
            faceStyle = "GAMING",
            enableDnd = true,
            enableAutoReply = true,
            customReplyMsg = "In a match right now, will reply shortly.",
            enableVipBypass = true,
            enablePhishingGuard = true,
            enableSmartOtp = true,
            isLockedDefault = false
        ),
        CustomModeProfile(
            id = "mode_sleep",
            name = "Sleep Mode",
            colorHex = "#A855F7",
            faceStyle = "SLEEP",
            enableDnd = true,
            enableAutoReply = true,
            customReplyMsg = "Sleeping right now. Call if it's urgent.",
            enableVipBypass = true,
            enablePhishingGuard = true,
            enableSmartOtp = false,
            isLockedDefault = false
        )
    )

    fun getModes(context: Context): List<CustomModeProfile> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_MODES_JSON, null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultModes()
            saveAll(context, defaults)
            return defaults
        }
        val list = mutableListOf<CustomModeProfile>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    CustomModeProfile(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        name = o.optString("name", "Custom"),
                        colorHex = o.optString("colorHex", "#38BDF8"),
                        faceStyle = o.optString("faceStyle", "WORK"),
                        enableDnd = o.optBoolean("enableDnd", false),
                        enableAutoReply = o.optBoolean("enableAutoReply", false),
                        customReplyMsg = o.optString("customReplyMsg", ""),
                        enableVipBypass = o.optBoolean("enableVipBypass", false),
                        enablePhishingGuard = o.optBoolean("enablePhishingGuard", true),
                        enableSmartOtp = o.optBoolean("enableSmartOtp", true),
                        isLockedDefault = o.optBoolean("isLockedDefault", false),
                        autoExpireMinutes = o.optInt("autoExpireMinutes", 0)
                    )
                )
            }
        } catch (_: Exception) {}
        return if (list.isEmpty()) defaultModes() else list
    }

    fun getModeByName(context: Context, name: String): CustomModeProfile {
        val modes = getModes(context)
        return modes.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: modes.first()
    }

    fun saveMode(context: Context, mode: CustomModeProfile): List<CustomModeProfile> {
        val current = getModes(context).toMutableList()
        val idx = current.indexOfFirst { it.id == mode.id }
        val cleanName = mode.name.trim().ifEmpty { "Custom Mode" }
        val finalMode = mode.copy(name = cleanName)
        if (idx >= 0) {
            val oldName = current[idx].name
            current[idx] = finalMode
            // If currently active mode was renamed or edited, keep active mode updated
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val active = prefs.getString("active_working_mode", "Normal") ?: "Normal"
            if (active.equals(oldName, ignoreCase = true)) {
                saveAll(context, current)
                ModeAutomationHelper.applyMode(context, finalMode.name)
                return current
            }
        } else {
            current.add(finalMode)
        }
        saveAll(context, current)
        return current
    }

    fun deleteMode(context: Context, id: String): List<CustomModeProfile> {
        val current = getModes(context).toMutableList()
        val target = current.firstOrNull { it.id == id } ?: return current
        if (target.isLockedDefault) return current
        current.removeAll { it.id == id }
        saveAll(context, current)

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val active = prefs.getString("active_working_mode", "Normal") ?: "Normal"
        if (active.equals(target.name, ignoreCase = true)) {
            ModeAutomationHelper.applyMode(context, "Normal")
        }
        return current
    }

    private fun saveAll(context: Context, modes: List<CustomModeProfile>) {
        val arr = JSONArray()
        modes.forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("name", m.name)
                    put("colorHex", m.colorHex)
                    put("faceStyle", m.faceStyle)
                    put("enableDnd", m.enableDnd)
                    put("enableAutoReply", m.enableAutoReply)
                    put("customReplyMsg", m.customReplyMsg)
                    put("enableVipBypass", m.enableVipBypass)
                    put("enablePhishingGuard", m.enablePhishingGuard)
                    put("enableSmartOtp", m.enableSmartOtp)
                    put("isLockedDefault", m.isLockedDefault)
                    put("autoExpireMinutes", m.autoExpireMinutes)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODES_JSON, arr.toString()).apply()
    }
}



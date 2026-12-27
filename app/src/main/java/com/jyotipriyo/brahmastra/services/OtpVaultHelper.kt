package com.jyotipriyo.brahmastra.services

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class VaultItem(
    val value: String,
    val source: String,
    val time: String,
    val timestamp: Long = System.currentTimeMillis()
)

object OtpVaultHelper {
    private const val PREFS_NAME = "brahmastra_prefs"
    private const val KEY_OTPS = "vault_otps_json"
    private const val KEY_CLIPS = "vault_clips_json"
    private const val MAX_OTPS = 8
    private const val MAX_CLIPS = 10
    private const val OTP_TTL_MS = 10 * 60 * 1000L

    private val otpKeywordRegex = Regex(
        "(?i)\\b(otp|one[- ]?time|verification|verify|passcode|auth|login|security|pin|code)\\b"
    )
    private val labeledCodeRegex = Regex(
        "(?i)(?:otp|code|pin|passcode|verification)[^0-9]{0,20}(\\d{4,8})\\b"
    )
    private val genericCodeRegex = Regex("\\b(\\d{4,8})\\b")

    fun captureFromNotification(context: Context, sbn: StatusBarNotification) {
        if (sbn.packageName == context.packageName) return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?: ""

        val combined = "$title $text".trim()
        if (combined.isEmpty() || !otpKeywordRegex.containsMatchIn(combined)) return

        val code = labeledCodeRegex.find(combined)?.groupValues?.getOrNull(1)
            ?: genericCodeRegex.find(combined)?.groupValues?.getOrNull(1)
            ?: return

        val sender = title.ifEmpty { sbn.packageName.substringAfterLast('.') }
        saveOtp(context, code, sender.take(18))
    }

    fun saveOtp(context: Context, code: String, source: String) {
        saveItem(context, KEY_OTPS, code.trim(), source, MAX_OTPS)
        try {
            val intent = Intent(FloatingToggleService.ACTION_OTP_CAPTURED).apply {
                setPackage(context.packageName)
                putExtra("otp_code", code.trim())
            }
            context.sendBroadcast(intent)
        } catch (_: Exception) {}
    }

    fun saveClip(context: Context, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        saveItem(context, KEY_CLIPS, clean.take(160), "Copied", MAX_CLIPS)
    }

    fun getOtps(context: Context): List<VaultItem> {
        val now = System.currentTimeMillis()
        val all = loadItems(context, KEY_OTPS)
        val fresh = all.filter { it.timestamp == 0L || (now - it.timestamp) <= OTP_TTL_MS }
        if (fresh.size != all.size) {
            persistItems(context, KEY_OTPS, fresh)
        }
        return fresh
    }

    fun getClips(context: Context): List<VaultItem> = loadItems(context, KEY_CLIPS)

    fun removeClip(context: Context, value: String) {
        removeItem(context, KEY_CLIPS, value)
    }

    fun removeOtp(context: Context, value: String) {
        removeItem(context, KEY_OTPS, value)
    }

    private fun saveItem(context: Context, key: String, value: String, source: String, limit: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = loadItems(context, key).filterNot { it.value == value }.toMutableList()
        val timeStr = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
        existing.add(0, VaultItem(value, source, timeStr))

        val trimmed = existing.take(limit)
        val arr = JSONArray()
        trimmed.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("v", item.value)
                    put("s", item.source)
                    put("t", item.time); put("ts", item.timestamp)
                }
            )
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun removeItem(context: Context, key: String, value: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val remaining = loadItems(context, key).filterNot { it.value == value }
        val arr = JSONArray()
        remaining.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("v", item.value)
                    put("s", item.source)
                    put("t", item.time); put("ts", item.timestamp)
                }
            )
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun persistItems(context: Context, key: String, items: List<VaultItem>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("v", item.value)
                    put("s", item.source)
                    put("t", item.time)
                    put("ts", item.timestamp)
                }
            )
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun loadItems(context: Context, key: String): List<VaultItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(key, null) ?: return emptyList()
        val result = mutableListOf<VaultItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                result.add(
                    VaultItem(
                        value = obj.optString("v", ""),
                        source = obj.optString("s", ""),
                        time = obj.optString("t", ""), timestamp = obj.optLong("ts", 0L)
                    )
                )
            }
        } catch (_: Exception) {}
        return result.filter { it.value.isNotEmpty() }
    }
}



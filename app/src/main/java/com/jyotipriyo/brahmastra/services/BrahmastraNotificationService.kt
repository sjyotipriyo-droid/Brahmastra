package com.jyotipriyo.brahmastra.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

data class OtpEntry(val label: String, val code: String, val timestamp: Long)

object BrahmastraRuntime {
    val recentOtps = mutableListOf<OtpEntry>()
    val antiDeleteVault = mutableListOf<String>()
}

class BrahmastraNotificationService : NotificationListenerService() {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val replyCooldowns = ConcurrentHashMap<String, Long>()
    private val pendingOtpBuffer = mutableListOf<OtpEntry>()
    private var otpBufferJob: Job? = null

    private val whatsappPackages = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val otpRegex = Regex("""\b(\d{4,8})\b""")
    private val urlRegex = Regex("""https?://\S+|www\.\S+""", RegexOption.IGNORE_CASE)

    override fun onCreate() {
        super.onCreate()
        createAlertChannel()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        try { if (sbn != null) OtpVaultHelper.captureFromNotification(applicationContext, sbn) } catch (_: Exception) {}
        sbn ?: return
        if (sbn.packageName == packageName) return

        val prefs = getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?: return

        if (title.isEmpty() || text.isEmpty()) return

        val activeMode = prefs.getString("active_working_mode", "Normal") ?: "Normal"

        // 1. Local Anti-Delete Vault (WhatsApp messages)
        if (sbn.packageName in whatsappPackages) {
            synchronized(BrahmastraRuntime.antiDeleteVault) {
                BrahmastraRuntime.antiDeleteVault.add(0, "$title: $text")
                if (BrahmastraRuntime.antiDeleteVault.size > 50) {
                    BrahmastraRuntime.antiDeleteVault.removeAt(BrahmastraRuntime.antiDeleteVault.lastIndex)
                }
            }
        }

        // 2. VIP Vibrate Bypass (Synced with WhatsApp-style VIP Contact Picker)
        if (prefs.getBoolean("vip_bypass_on", false)) {
            val vipSet = prefs.getStringSet("vip_contacts_set", emptySet()) ?: emptySet()
            if (isVipMatch(title, vipSet)) {
                triggerVipVibration()
            }
        }

        // 3. Offline Phishing Link Guard (Synced with App Selector)
        if (prefs.getBoolean("phishing_guard_on", true)) {
            val phishingApps = prefs.getStringSet(
                "phishing_guard_apps",
                setOf("WhatsApp", "SMS", "Telegram")
            ) ?: setOf("WhatsApp", "SMS", "Telegram")

            if (matchesSelectedApp(sbn.packageName, phishingApps) && isSuspiciousPhishing(text)) {
                postLocalAlert(
                    id = 9001,
                    title = "Phishing Link Alert",
                    message = "Suspicious link detected from $title. Verify before clicking!"
                )
            }
        }

        // 4. Smart Multi-OTP Buffer (Active in all modes except Sleep Mode)
        if (activeMode != "Sleep Mode") {
            handlePotentialOtp(title, text)
        }

        // 5. Smart On-Device Auto-Reply (Synced with AutoReplyTab)
        if (prefs.getBoolean("auto_reply_on", false)) {
            val replyApps = prefs.getStringSet("auto_reply_apps", setOf("WhatsApp")) ?: setOf("WhatsApp")
            if (matchesSelectedApp(sbn.packageName, replyApps)) {
                handleSmartAutoReply(sbn, title, extras, prefs)
            }
        }
    }

    private fun matchesSelectedApp(pkg: String, selectedApps: Set<String>): Boolean {
        val lower = pkg.lowercase()
        return selectedApps.any { app ->
            when (app.trim().lowercase()) {
                "whatsapp" -> lower == "com.whatsapp" || lower == "com.whatsapp.w4b"
                "whatsapp business" -> lower == "com.whatsapp.w4b"
                "telegram" -> lower.contains("telegram")
                "instagram" -> lower == "com.instagram.android"
                "sms", "messages" -> lower.contains("messaging") || lower.contains("mms") || lower.contains("sms")
                "gmail" -> lower == "com.google.android.gm"
                "messenger" -> lower == "com.facebook.orca"
                else -> lower.contains(app.trim().lowercase())
            }
        }
    }

    private fun isVipMatch(senderTitle: String, vipEntries: Set<String>): Boolean {
        if (vipEntries.isEmpty()) return false
        val lowerTitle = senderTitle.lowercase()
        val titleDigits = senderTitle.replace(Regex("[^0-9]"), "")

        return vipEntries.any { entry ->
            val namePart = entry.substringBefore("•")
                .substringBefore("(")
                .substringBefore("—")
                .substringBefore(" - ")
                .trim()
                .lowercase()
            val entryDigits = entry.replace(Regex("[^0-9]"), "")
            val last10 = if (entryDigits.length >= 10) entryDigits.takeLast(10) else ""

            val nameMatch = namePart.length >= 2 && lowerTitle.contains(namePart)
            val numMatch = last10.isNotEmpty() && titleDigits.contains(last10)
            nameMatch || numMatch
        }
    }

    private fun parseCooldownMs(cooldownLabel: String): Long {
        val lower = cooldownLabel.lowercase()
        if (lower.contains("none") || lower.contains("off") || lower.contains("instant")) return 0L
        val num = Regex("""(\d+)""").find(lower)?.groupValues?.get(1)?.toLongOrNull() ?: 15L
        return when {
            lower.contains("day") || lower.contains("24") -> num * 60 * 60 * 1000L
            lower.contains("hr") || lower.contains("hour") -> num * 60 * 60 * 1000L
            lower.contains("sec") -> num * 1000L
            else -> num * 60 * 1000L
        }
    }

    private fun handleSmartAutoReply(
        sbn: StatusBarNotification,
        sender: String,
        extras: Bundle,
        prefs: android.content.SharedPreferences
    ) {
        val ignoreGroups = prefs.getBoolean("auto_reply_ignore_groups", true)
        val isGroupNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        } else {
            false
        }
        if (ignoreGroups && (sender.contains(":") || isGroupNotif)) return

        val rule = prefs.getString("auto_reply_rule", "Everyone") ?: "Everyone"
        val isUnknown = sender.startsWith("+") || sender.replace(Regex("[^0-9]"), "").length >= 10
        if (rule.contains("Unknown", ignoreCase = true) && !isUnknown) return
        if (rule.contains("Contact", ignoreCase = true) && isUnknown) return

        val cooldownLabel = prefs.getString("auto_reply_cooldown", "15 min") ?: "15 min"
        val cooldownMs = parseCooldownMs(cooldownLabel)
        val cooldownKey = "${sbn.packageName}|$sender"
        val now = System.currentTimeMillis()
        val lastReplied = replyCooldowns[cooldownKey] ?: 0L
        if (cooldownMs > 0L && now - lastReplied < cooldownMs) return

        val actions = sbn.notification.actions ?: return
        val replyAction = actions.firstOrNull { !it.remoteInputs.isNullOrEmpty() } ?: return
        val remoteInput = replyAction.remoteInputs.first()

        val replyMsg = prefs.getString(
            "auto_reply_msg",
            "I'm currently busy. I'll get back to you soon."
        )?.takeIf { it.isNotBlank() } ?: "I'm currently busy. I'll get back to you soon."

        replyCooldowns[cooldownKey] = now

        scope.launch {
            delay(3000L) // Natural 3-second human delay
            try {
                val intent = Intent()
                val bundle = Bundle().apply {
                    putCharSequence(remoteInput.resultKey, replyMsg)
                }
                RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
                replyAction.actionIntent.send(this@BrahmastraNotificationService, 0, intent)
            } catch (_: Exception) {
                // Ignored if notification was already dismissed
            }
        }
    }

    private fun handlePotentialOtp(sender: String, text: String) {
        val lower = text.lowercase()
        val isOtpContext = listOf("otp", "verification", "code", "passcode", "pin", "uidai", "aadhaar")
            .any { lower.contains(it) }
        if (!isOtpContext) return

        val code = otpRegex.find(text)?.groupValues?.get(1) ?: return
        val label = when {
            lower.contains("aadhaar") || lower.contains("uidai") -> "Aadhaar OTP"
            listOf("bank", "sbi", "hdfc", "icici", "axis", "upi", "txn").any { lower.contains(it) } -> "Bank OTP"
            else -> "$sender OTP"
        }

        synchronized(pendingOtpBuffer) {
            pendingOtpBuffer.add(OtpEntry(label, code, System.currentTimeMillis()))
        }

        otpBufferJob?.cancel()
        otpBufferJob = scope.launch {
            delay(2000L)
            val batch: List<OtpEntry>
            synchronized(pendingOtpBuffer) {
                batch = pendingOtpBuffer.toList()
                pendingOtpBuffer.clear()
            }
            if (batch.size == 1) {
                copyToClipboard(batch.first().label, batch.first().code)
            } else if (batch.size > 1) {
                synchronized(BrahmastraRuntime.recentOtps) {
                    BrahmastraRuntime.recentOtps.addAll(0, batch)
                }
                val summary = batch.joinToString(" | ") { "${it.label}: ${it.code}" }
                postLocalAlert(
                    id = 9002,
                    title = "${batch.size} OTPs Received",
                    message = summary
                )
            }
        }
    }

    private fun isSuspiciousPhishing(text: String): Boolean {
        if (!urlRegex.containsMatchIn(text)) return false
        val lower = text.lowercase()
        val badDomains = listOf("bit.ly", "tinyurl", "ngrok", ".xyz", ".top", ".tk", ".ml", "free-gift")
        val scamWords = listOf("kyc", "account blocked", "urgent", "lottery", "verify pan", "apk", "reward")
        return badDomains.any { lower.contains(it) } || scamWords.count { lower.contains(it) } >= 2
    }

    private fun copyToClipboard(label: String, text: String) {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (_: Exception) {}
    }

    private fun triggerVipVibration() {
        val pattern = longArrayOf(0, 250, 150, 250)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
    }

    private fun createAlertChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            "brahmastra_alerts",
            "Brahmastra Security & OTP Alerts",
            NotificationManager.IMPORTANCE_HIGH
        )
        nm.createNotificationChannel(channel)
    }

    private fun postLocalAlert(id: Int, title: String, message: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(this, "brahmastra_alerts")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(id, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}

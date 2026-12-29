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
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

data class OtpEntry(val label: String, val code: String, val timestamp: Long)

object BrahmastraRuntime {
    val recentOtps = mutableListOf<OtpEntry>()
    val antiDeleteVault = mutableListOf<String>()
}

class BrahmastraNotificationService : NotificationListenerService() {

    companion object {
        private val replyLock = Any()
        private val replyCooldowns = ConcurrentHashMap<String, Long>()
        private val phishingCooldowns = ConcurrentHashMap<String, Long>()
        private const val PHISHING_CHANNEL_ID = "brahmastra_phishing_high"
        private const val ALERT_CHANNEL_ID = "brahmastra_alerts"
    }

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingOtpBuffer = mutableListOf<OtpEntry>()
    private var otpBufferJob: Job? = null

    private val whatsappPackages = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val otpRegex = Regex("""\b(\d{4,8})\b""")
    private val urlRegex = Regex("""https?://\S+|www\.\S+""", RegexOption.IGNORE_CASE)
    private val msgCountSuffixRegex = Regex("""\s*\(\d+(\s+messages?)?\)$""", RegexOption.IGNORE_CASE)
    private val invisibleCharsRegex = Regex("""[\u200B-\u200F\u202A-\u202E\uFEFF]""")

    // English & Banglish greeting/ping detector (supports repeated letters like hiiiii, oiiii, kireee)
    private val greetingRegex = Regex(
        """(?i)(?:^|\s)(hi+|hlo+|helo+|hello+|hey+|yo+|oi+|oy+|bhai+|vai+|bro+|kire+|ki\s*re|ki\s*korchis|ki\s*korcho|ki\s*koro|kothay|kothai|achis|acho|free\s*achis|free\s*acho|busy\s*naki|kemon\s*achis|kemon\s*acho|shun+|shono+|phone\s*dhor|call\s*kor|call\s*me|pick\s*up|urgent|emergency|wyd|gm|gn|good\s*morning|good\s*night|free\??|busy\??|are\s*you\s*there)(?:$|\s|[?!.,])"""
    )

    private val bengaliGreetings = listOf(
        "হাই", "হ্যালো", "ওই", "ভাই", "কিরে", "কি করছিস", "কি করছো",
        "কোথায়", "কোথায়", "আছিস", "আছো", "শোন", "ফোন ধর", "কল কর", "জরুরি", "দরকার"
    )

    private val urgentKeywords = listOf(
        "urgent", "emergency", "call me", "pick up",
        "phone dhor", "call kor", "khub dorkar", "taratari", "joldi", "bipod",
        "জরুরি", "ফোন ধর", "কল কর", "তাড়াতাড়ি", "দরকার"
    )

    override fun onCreate() {
        super.onCreate()
        createAlertChannels()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        try { if (sbn != null) OtpVaultHelper.captureFromNotification(applicationContext, sbn) } catch (_: Exception) {}
        sbn ?: return
        if (sbn.packageName == packageName) return

        // Ignore summary/bundled & ongoing notifications
        if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (sbn.isOngoing) return

        val prefs = getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
        val extras = sbn.notification.extras ?: return
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
        val title = cleanSenderName(rawTitle)

        // Extract exact latest message from MessagingStyle if present (avoids "2 new messages" & self-reply echo)
        var isSelfMessage = false
        var latestMsgText: String? = null
        try {
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(sbn.notification)
            val lastMsg = style?.messages?.lastOrNull()
            if (lastMsg != null) {
                latestMsgText = lastMsg.text?.toString()?.trim()
                val personName = lastMsg.person?.name?.toString()?.trim()
                if (personName.isNullOrEmpty() || personName.equals("You", ignoreCase = true)) {
                    isSelfMessage = true
                }
            }
        } catch (_: Exception) {}

        val fallbackText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?: ""

        val text = latestMsgText?.takeIf { it.isNotEmpty() } ?: fallbackText
        if (title.isEmpty() || text.isEmpty()) return

        val activeMode = prefs.getString("active_working_mode", "Normal") ?: "Normal"

        // 1. Local Anti-Delete Vault (WhatsApp incoming messages only)
        if (!isSelfMessage && sbn.packageName in whatsappPackages && !isSystemNoiseMessage(text)) {
            synchronized(BrahmastraRuntime.antiDeleteVault) {
                val entry = "$title: $text"
                if (BrahmastraRuntime.antiDeleteVault.firstOrNull() != entry) {
                    BrahmastraRuntime.antiDeleteVault.add(0, entry)
                    if (BrahmastraRuntime.antiDeleteVault.size > 50) {
                        BrahmastraRuntime.antiDeleteVault.removeAt(BrahmastraRuntime.antiDeleteVault.lastIndex)
                    }
                }
            }
        }

        // 2. VIP Vibrate Bypass
        if (!isSelfMessage && prefs.getBoolean("vip_bypass_on", false)) {
            val vipSet = prefs.getStringSet("vip_contacts_set", emptySet()) ?: emptySet()
            if (isVipMatch(title, vipSet)) {
                triggerVipVibration()
            }
        }

        // 3. Offline Phishing Link Guard (Checks both latestMsgText & fallbackText + Toast + Vibration + Heads-up)
        if (!isSelfMessage && prefs.getBoolean("phishing_guard_on", true)) {
            val phishingApps = prefs.getStringSet(
                "phishing_guard_apps",
                setOf("WhatsApp", "SMS", "Telegram")
            ) ?: setOf("WhatsApp", "SMS", "Telegram")

            val combinedCheckText = "$text $fallbackText".take(500)
            if (matchesSelectedApp(sbn.packageName, phishingApps) && isSuspiciousPhishing(combinedCheckText)) {
                val pKey = "${sbn.packageName}|${title.lowercase()}|${text.take(40)}"
                val now = System.currentTimeMillis()
                val lastAlert = phishingCooldowns[pKey] ?: 0L
                if (now - lastAlert > 15_000L) {
                    phishingCooldowns[pKey] = now
                    triggerPhishingVibration()
                    postPhishingAlert(
                        title = "⚠️ Phishing Link Alert",
                        message = "Suspicious link from $title — Do NOT click without verifying!"
                    )
                    mainHandler.post {
                        Toast.makeText(
                            applicationContext,
                            "⚠️ Phishing Link Alert from $title!",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }

        // 4. Smart Multi-OTP Buffer
        if (!isSelfMessage && prefs.getBoolean("smart_otp_on", activeMode != "Sleep Mode")) {
            handlePotentialOtp(title, text)
        }

        // 5. Smart On-Device Auto-Reply (Greetings & Pings Only by default, zero double-replies)
        if (!isSelfMessage && prefs.getBoolean("auto_reply_on", false)) {
            val replyApps = prefs.getStringSet("auto_reply_apps", setOf("WhatsApp")) ?: setOf("WhatsApp")
            if (matchesSelectedApp(sbn.packageName, replyApps)) {
                handleSmartAutoReply(sbn, title, text, extras, prefs)
            }
        }
    }

    private fun cleanSenderName(raw: String): String {
        return raw
            .replace(invisibleCharsRegex, "")
            .replace(msgCountSuffixRegex, "")
            .trim()
    }

    private fun isSystemNoiseMessage(text: String): Boolean {
        val lower = text.trim().lowercase()
        return lower.startsWith("you:") ||
            lower.contains("checking for new messages") ||
            lower.contains("new messages") ||
            lower.contains("missed voice call") ||
            lower.contains("missed video call") ||
            lower.contains("incoming voice call") ||
            lower.contains("incoming video call") ||
            lower.contains("ongoing voice call") ||
            lower.contains("ongoing video call") ||
            lower.contains("backup in progress") ||
            lower.contains("sending ") ||
            lower.contains("this message was deleted")
    }

    private fun isMediaOrLinkMessage(text: String): Boolean {
        val t = text.trim()
        val lower = t.lowercase()
        if (urlRegex.containsMatchIn(t)) return true
        if (t.startsWith("📷") || t.startsWith("🎥") || t.startsWith("🎤") || t.startsWith("📄") || t.startsWith("👾")) return true
        return lower == "photo" || lower == "video" || lower == "sticker" || lower == "gif" ||
            lower == "audio" || lower == "voice message" || lower == "document" ||
            lower.startsWith("📷 ") || lower.startsWith("🎥 ") || lower.startsWith("🎤 ")
    }

    private fun isGreetingOrPing(text: String): Boolean {
        if (isMediaOrLinkMessage(text)) return false
        val clean = text.trim()
        if (clean.length > 60) return false
        if (greetingRegex.containsMatchIn(clean)) return true
        return bengaliGreetings.any { clean.contains(it) }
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
        if (lower.contains("none") || lower.contains("off") || lower.contains("instant")) return 30_000L
        val num = Regex("""(\d+)""").find(lower)?.groupValues?.get(1)?.toLongOrNull() ?: 15L
        return when {
            lower.contains("day") || lower.contains("24") -> num * 60 * 60 * 1000L
            lower.contains("hr") || lower.contains("hour") -> num * 60 * 60 * 1000L
            lower.contains("sec") -> maxOf(num * 1000L, 30_000L)
            else -> num * 60 * 1000L
        }
    }

    private fun handleSmartAutoReply(
        sbn: StatusBarNotification,
        sender: String,
        incomingText: String,
        extras: Bundle,
        prefs: android.content.SharedPreferences
    ) {
        if (isSystemNoiseMessage(incomingText)) return

        val replyMsg = prefs.getString(
            "auto_reply_msg",
            "I'm currently busy. I'll get back to you soon."
        )?.takeIf { it.isNotBlank() } ?: "I'm currently busy. I'll get back to you soon."

        // Never reply to our own echoed auto-reply message
        if (incomingText.trim().equals(replyMsg.trim(), ignoreCase = true)) return

        // Smart Greeting & Ping Filter (default ON): ignores random photos, links, reels & forwards
        val greetingsOnly = prefs.getBoolean("auto_reply_greetings_only", true)
        if (greetingsOnly && !isGreetingOrPing(incomingText)) return

        val ignoreGroups = prefs.getBoolean("auto_reply_ignore_groups", true)
        val isGroupNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        } else {
            false
        }
        if (ignoreGroups && (sender.contains(":") || isGroupNotif)) return

        val rule = prefs.getString("auto_reply_rule", "Everyone") ?: "Everyone"
        val isUnknown = sender.startsWith("+") ||
            sender.replace(Regex("[^0-9]"), "").length >= 10
        if (rule.contains("Unknown", ignoreCase = true) && !isUnknown) return
        if (rule.contains("Contact", ignoreCase = true) && isUnknown) return

        val actions = sbn.notification.actions ?: return
        val replyAction = actions.firstOrNull { !it.remoteInputs.isNullOrEmpty() } ?: return
        val remoteInput = replyAction.remoteInputs.first()

        // Ironclad global + persistent cooldown lock (impossible to send twice)
        val cooldownLabel = prefs.getString("auto_reply_cooldown", "15 min") ?: "15 min"
        val effectiveCooldownMs = maxOf(parseCooldownMs(cooldownLabel), 30_000L)
        val cooldownKey = "${sbn.packageName}|${sender.lowercase()}"
        val now = System.currentTimeMillis()
        val cachePrefs = getSharedPreferences("brahmastra_reply_cache", Context.MODE_PRIVATE)

        synchronized(replyLock) {
            val memLast = replyCooldowns[cooldownKey] ?: 0L
            val diskLast = cachePrefs.getLong(cooldownKey, 0L)
            val lastReplied = maxOf(memLast, diskLast)
            if (now - lastReplied < effectiveCooldownMs) return
            replyCooldowns[cooldownKey] = now
            cachePrefs.edit().putLong(cooldownKey, now).commit()
        }

        // Banglish / Bengali / English urgent keyword gentle vibrate alert
        val lowerIncoming = incomingText.lowercase()
        if (urgentKeywords.any { lowerIncoming.contains(it) }) {
            triggerVipVibration()
        }

        scope.launch {
            delay(2200L)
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

    private val rawIpUrlRegex = Regex("""https?://\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}""")
    private val atSpoofUrlRegex = Regex("""https?://[^/\s]+@[^/\s]+""")

    private fun isSuspiciousPhishing(text: String): Boolean {
        if (!urlRegex.containsMatchIn(text)) return false
        val lower = text.lowercase()

        // Structural AI-Phishing Signals (catches fluent AI scams even without classic keywords)
        if (lower.contains("xn--")) return true // Punycode / Homograph fake domain
        if (rawIpUrlRegex.containsMatchIn(lower)) return true // Direct IP phishing server
        if (atSpoofUrlRegex.containsMatchIn(lower)) return true // Credential/URL @ spoofing
        if (lower.contains(".apk")) return true // Direct APK dropper link in chat

        val rules = ThreatIntelManager.getRules(applicationContext)
        return rules.badDomains.any { lower.contains(it) } ||
            rules.scamKeywords.count { lower.contains(it) } >= 2
    }

    private fun copyToClipboard(label: String, text: String) {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (_: Exception) {}
    }

    private fun triggerVipVibration() {
        val pattern = longArrayOf(0, 250, 150, 250)
        vibratePattern(pattern)
    }

    private fun triggerPhishingVibration() {
        val pattern = longArrayOf(0, 180, 100, 180, 100, 320)
        vibratePattern(pattern)
    }

    private fun vibratePattern(pattern: LongArray) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        } catch (_: Exception) {}
    }

    private fun createAlertChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                ALERT_CHANNEL_ID,
                "Brahmastra Security & OTP Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                PHISHING_CHANNEL_ID,
                "Phishing Link Warnings",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
                description = "High-priority offline phishing link warnings"
            }
        )
    }

    private fun postPhishingAlert(title: String, message: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(this, PHISHING_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .build()
        nm.notify(9001, notif)
    }

    private fun postLocalAlert(id: Int, title: String, message: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify(id, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}




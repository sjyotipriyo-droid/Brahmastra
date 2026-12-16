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
import com.jyotipriyo.brahmastra.core.BrahmastraPrefs
import com.jyotipriyo.brahmastra.core.WorkingMode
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
        sbn ?: return
        if (sbn.packageName == packageName) return

        val prefs = BrahmastraPrefs(this)
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: return

        if (title.isEmpty() || text.isEmpty()) return

        // 1. Local Anti-Delete Vault (normal messages)
        if (prefs.antiDeleteEnabled && sbn.packageName in whatsappPackages) {
            synchronized(BrahmastraRuntime.antiDeleteVault) {
                BrahmastraRuntime.antiDeleteVault.add(0, "$title: $text")
                if (BrahmastraRuntime.antiDeleteVault.size > 50) {
                    BrahmastraRuntime.antiDeleteVault.removeAt(BrahmastraRuntime.antiDeleteVault.lastIndex)
                }
            }
        }

        // 2. VIP Vibrate Bypass (works even when phone is on Mute)
        if (prefs.vipBypassEnabled) {
            val vips = prefs.vipContactsRaw.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (vips.any { title.lowercase().contains(it) }) {
                triggerVipVibration()
            }
        }

        // 3. Offline Phishing Link Guard
        if (prefs.phishingGuardEnabled && isSuspiciousPhishing(text)) {
            postLocalAlert(
                id = 9001,
                title = "Phishing Link Alert",
                message = "Suspicious link detected from $title. Verify before clicking!"
            )
        }

        // 4. Smart Multi-OTP Buffer (Active in all modes except Sleep)
        if (prefs.smartOtpEnabled && prefs.activeMode != WorkingMode.SLEEP) {
            handlePotentialOtp(title, text)
        }

        // 5. WhatsApp Offline Auto-Reply (Direct Reply API + Cooldown)
        if (prefs.autoReplyEnabled && sbn.packageName in whatsappPackages) {
            handleWhatsAppAutoReply(sbn, title, prefs)
        }
    }

    private fun handleWhatsAppAutoReply(sbn: StatusBarNotification, sender: String, prefs: BrahmastraPrefs) {
        // Skip group chats (usually contain ":")
        if (sender.contains(":")) return

        // Unknown Number Detector (offline check: starts with + or mostly digits)
        val isUnknown = sender.startsWith("+") || sender.replace(Regex("[^0-9]"), "").length >= 10
        if (prefs.unknownOnly && !isUnknown) return

        // 24-hour Cooldown check per contact
        val now = System.currentTimeMillis()
        val lastReplied = replyCooldowns[sender] ?: 0L
        if (now - lastReplied < 24 * 60 * 60 * 1000L) return

        val actions = sbn.notification.actions ?: return
        val replyAction = actions.firstOrNull { !it.remoteInputs.isNullOrEmpty() } ?: return
        val remoteInput = replyAction.remoteInputs.first()

        replyCooldowns[sender] = now

        scope.launch {
            delay(prefs.humanDelaySec * 1000L)
            try {
                val intent = Intent()
                val bundle = Bundle().apply {
                    putCharSequence(remoteInput.resultKey, prefs.greetingMessage)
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
            delay(2000L) // 2-second smart buffer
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
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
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

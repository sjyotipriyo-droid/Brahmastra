package com.jyotipriyo.brahmastra.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat

class PackageGuardReceiver : BroadcastReceiver() {

    companion object {
        private const val CHANNEL_ID = "brahmastra_malware_defender"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_PACKAGE_ADDED) return
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return

        val prefs = context.getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("realtime_install_guard_on", true)) return

        val pkg = intent.data?.schemeSpecificPart ?: return
        val threat = MalwareScannerEngine.scanSinglePackage(context, pkg) ?: return

        triggerAlertVibration(context)
        postThreatNotification(context, threat)
    }

    private fun postThreatNotification(context: Context, threat: MalwareThreat) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Brahmastra Real-Time Malware Defender",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
                description = "Instant alerts when a high-risk RAT or sideloaded dropper is installed"
            }
        )

        val uninstallIntent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${threat.packageName}")).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val uninstallPi = PendingIntent.getActivity(
            context,
            threat.packageName.hashCode(),
            uninstallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val summary = "${threat.threatCategory} (Risk ${threat.riskScore}/100)\nSource: ${threat.installSource}\n• " +
            threat.behaviors.take(2).joinToString("\n• ")

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("🚨 Malware Blocked: ${threat.appName}")
            .setContentText("${threat.threatCategory} detected! Tap Uninstall.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(uninstallPi)
            .addAction(android.R.drawable.ic_menu_delete, "UNINSTALL NOW", uninstallPi)
            .build()

        nm.notify(4100 + (threat.packageName.hashCode() and 0x3FF), notif)
    }

    private fun triggerAlertVibration(context: Context) {
        val pattern = longArrayOf(0, 250, 120, 250, 120, 400)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        } catch (_: Exception) {}
    }
}

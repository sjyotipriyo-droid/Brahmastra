package com.jyotipriyo.brahmastra.services

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jyotipriyo.brahmastra.MainActivity
import java.util.UUID

class SecurityShieldService : Service() {

    companion object {
        const val ACTION_START_TRAVEL_GUARD = "com.jyotipriyo.brahmastra.START_TRAVEL_GUARD"
        const val ACTION_STOP_TRAVEL_GUARD = "com.jyotipriyo.brahmastra.STOP_TRAVEL_GUARD"
        const val ACTION_START_BLE_DETECTOR = "com.jyotipriyo.brahmastra.START_BLE_DETECTOR"
        const val ACTION_STOP_BLE_DETECTOR = "com.jyotipriyo.brahmastra.STOP_BLE_DETECTOR"
        const val ACTION_CANCEL_ALARM = "com.jyotipriyo.brahmastra.CANCEL_SHIELD_ALARM"
        const val ACTION_SHIELD_SYNC = "com.jyotipriyo.brahmastra.SHIELD_SYNC"

        private const val FG_CHANNEL_ID = "brahmastra_shield_fg"
        private const val ALERT_CHANNEL_ID = "brahmastra_shield_alert"
        private const val FG_NOTIF_ID = 3001
        private const val GRACE_NOTIF_ID = 3002
        private const val BLE_NOTIF_ID = 3003
        private const val GRACE_WINDOW_MS = 5000L

        @Volatile var isTravelGuardRunning: Boolean = false
        @Volatile var isBleDetectorRunning: Boolean = false
        @Volatile var travelGuardState: String = "IDLE" // IDLE, ARMED, GRACE, ALARM
        @Volatile var lastDeviceName: String = "No device tracked yet"
        @Volatile var lastBleAlertSummary: String = "No BLE spam detected"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var btReceiverRegistered = false
    private var userTurnedOffBtAt = 0L
    private var pendingDisconnectRunnable: Runnable? = null
    private var graceCountdownRunnable: Runnable? = null
    private var mediaPlayer: MediaPlayer? = null
    private var savedAlarmVolume: Int = -1

    private var bleScanner: BluetoothLeScanner? = null
    private var bleScanActive = false
    private val bleEvents = ArrayDeque<Pair<Long, String>>() // (timestamp, "type|mac")
    private var lastBleAlertAt = 0L

    private val fastPairUuid = ParcelUuid(UUID.fromString("0000fe2c-0000-1000-8000-00805f9b34fb"))

    private val btReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!isTravelGuardRunning) return
            when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
                        userTurnedOffBtAt = System.currentTimeMillis()
                        cancelPendingAndAlarm(returnToArmed = true)
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val dev: BluetoothDevice? = getBtDevice(intent)
                    val devName = safeDeviceName(dev)
                    if (devName.isNotBlank()) lastDeviceName = devName
                    if (travelGuardState == "GRACE") {
                        cancelPendingAndAlarm(returnToArmed = true)
                    } else {
                        broadcastSync()
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val dev: BluetoothDevice? = getBtDevice(intent)
                    val devName = safeDeviceName(dev).ifBlank { "Bluetooth Device" }
                    lastDeviceName = devName

                    // Wait 650ms to confirm user did not manually turn off Bluetooth
                    pendingDisconnectRunnable?.let { handler.removeCallbacks(it) }
                    pendingDisconnectRunnable = Runnable {
                        val btAdapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                        val btOff = btAdapter == null || !btAdapter.isEnabled
                        val manualOffRecent = (System.currentTimeMillis() - userTurnedOffBtAt) < 3500L
                        if (!btOff && !manualOffRecent && isTravelGuardRunning) {
                            startGraceWindow(devName)
                        }
                    }
                    handler.postDelayed(pendingDisconnectRunnable!!, 650L)
                }
            }
        }
    }

    private val bleScanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            if (!isBleDetectorRunning || result == null) return
            val record = result.scanRecord ?: return
            val mac = result.device?.address ?: return

            val spamType = when {
                record.getManufacturerSpecificData(0x004C) != null -> {
                    val bytes = record.getManufacturerSpecificData(0x004C)
                    if (bytes != null && bytes.isNotEmpty() && (bytes[0].toInt() == 0x07 || bytes[0].toInt() == 0x0F)) {
                        "Apple Proximity/AirPods"
                    } else null
                }
                record.serviceUuids?.contains(fastPairUuid) == true -> "Google Fast Pair"
                record.getManufacturerSpecificData(0x0075) != null -> "Samsung EasySetup"
                record.getManufacturerSpecificData(0x0006) != null -> "Microsoft Swift Pair"
                else -> null
            } ?: return

            val now = System.currentTimeMillis()
            synchronized(bleEvents) {
                bleEvents.addLast(now to "$spamType|$mac")
                while (bleEvents.isNotEmpty() && now - bleEvents.first().first > 10_000L) {
                    bleEvents.removeFirst()
                }
                val uniqueSpamSources = bleEvents.map { it.second }.toSet()
                // >= 12 unique spam beacons in 10 seconds strongly indicates Flipper Zero / BLE Spam flood
                if (uniqueSpamSources.size >= 12 && (now - lastBleAlertAt) > 30_000L) {
                    lastBleAlertAt = now
                    val topType = bleEvents.groupingBy { it.second.substringBefore("|") }
                        .eachCount().maxByOrNull { it.value }?.key ?: spamType
                    lastBleAlertSummary = "ALERT: $topType flood (${uniqueSpamSources.size} beacons/10s)"
                    triggerBleSpamAlert(lastBleAlertSummary)
                    broadcastSync()
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            bleScanActive = false
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_TRAVEL_GUARD -> {
                isTravelGuardRunning = true
                travelGuardState = "ARMED"
                registerBtReceiverIfNeeded()
                startForegroundSafe()
            }
            ACTION_STOP_TRAVEL_GUARD -> {
                isTravelGuardRunning = false
                cancelPendingAndAlarm(returnToArmed = false)
                unregisterBtReceiverIfNeeded()
                travelGuardState = "IDLE"
            }
            ACTION_START_BLE_DETECTOR -> {
                isBleDetectorRunning = true
                lastBleAlertSummary = "Monitoring BLE packets (10s window)..."
                startBleScanning()
                startForegroundSafe()
            }
            ACTION_STOP_BLE_DETECTOR -> {
                isBleDetectorRunning = false
                stopBleScanning()
                lastBleAlertSummary = "Scanner paused"
            }
            ACTION_CANCEL_ALARM -> {
                cancelPendingAndAlarm(returnToArmed = isTravelGuardRunning)
            }
        }

        broadcastSync()

        if (!isTravelGuardRunning && !isBleDetectorRunning) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        updateForegroundNotification()
        return START_STICKY
    }

    @Suppress("DEPRECATION")
    private fun getBtDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice?): String {
        if (device == null) return ""
        val hasConnect = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        return if (hasConnect) (device.name ?: "Bluetooth Device") else "Bluetooth Device"
    }

    private fun registerBtReceiverIfNeeded() {
        if (btReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(this, btReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        btReceiverRegistered = true
    }

    private fun unregisterBtReceiverIfNeeded() {
        if (!btReceiverRegistered) return
        try { unregisterReceiver(btReceiver) } catch (_: Exception) {}
        btReceiverRegistered = false
    }

    private fun startGraceWindow(deviceName: String) {
        if (travelGuardState == "GRACE" || travelGuardState == "ALARM") return
        travelGuardState = "GRACE"
        vibratePattern(longArrayOf(0, 220, 140, 220, 140, 220), repeat = -1)
        postGraceOrAlarmNotification(
            isAlarm = false,
            title = "⚠️ $deviceName Disconnected!",
            body = "Anti-Theft Siren activates in 5 seconds. Tap Cancel if it's you."
        )
        broadcastSync()

        graceCountdownRunnable?.let { handler.removeCallbacks(it) }
        graceCountdownRunnable = Runnable {
            if (travelGuardState == "GRACE" && isTravelGuardRunning) {
                triggerSiren(deviceName)
            }
        }
        handler.postDelayed(graceCountdownRunnable!!, GRACE_WINDOW_MS)
    }

    private fun triggerSiren(deviceName: String) {
        travelGuardState = "ALARM"
        postGraceOrAlarmNotification(
            isAlarm = true,
            title = "🚨 TRAVEL GUARD SIREN ACTIVE",
            body = "$deviceName disconnected! Tap STOP SIREN to silence."
        )
        broadcastSync()

        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
        } catch (_: Exception) {}

        try {
            stopMediaPlayer()
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(applicationContext, alarmUri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) {}

        vibratePattern(longArrayOf(0, 500, 250, 500), repeat = 0)
    }

    private fun cancelPendingAndAlarm(returnToArmed: Boolean) {
        pendingDisconnectRunnable?.let { handler.removeCallbacks(it) }
        pendingDisconnectRunnable = null
        graceCountdownRunnable?.let { handler.removeCallbacks(it) }
        graceCountdownRunnable = null

        stopMediaPlayer()
        stopVibration()

        if (savedAlarmVolume >= 0) {
            try {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0)
            } catch (_: Exception) {}
            savedAlarmVolume = -1
        }

        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.cancel(GRACE_NOTIF_ID)
        } catch (_: Exception) {}

        travelGuardState = if (returnToArmed) "ARMED" else "IDLE"
        broadcastSync()
    }

    private fun stopMediaPlayer() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {}
        mediaPlayer = null
    }

    @SuppressLint("MissingPermission")
    private fun startBleScanning() {
        if (bleScanActive) return
        val hasScan = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        if (!hasScan) {
            lastBleAlertSummary = "Bluetooth Scan permission required"
            isBleDetectorRunning = false
            return
        }
        val btAdapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            lastBleAlertSummary = "Turn ON Bluetooth to monitor BLE spam"
            return
        }
        try {
            bleScanner = btAdapter.bluetoothLeScanner
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
                .build()
            bleScanner?.startScan(null, settings, bleScanCallback)
            bleScanActive = true
        } catch (e: Exception) {
            lastBleAlertSummary = "BLE Scanner unavailable: ${e.message}"
            bleScanActive = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBleScanning() {
        if (!bleScanActive) return
        try {
            bleScanner?.stopScan(bleScanCallback)
        } catch (_: Exception) {}
        bleScanActive = false
        synchronized(bleEvents) { bleEvents.clear() }
    }

    private fun triggerBleSpamAlert(summary: String) {
        vibratePattern(longArrayOf(0, 180, 90, 180, 90, 320), repeat = -1)
        val nm = getSystemService(NotificationManager::class.java)
        val notif = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("⚠️ Flipper Zero / BLE Spam Detected")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary\nTurn off Bluetooth or move away from the attacker."))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .build()
        nm.notify(BLE_NOTIF_ID, notif)
    }

    private fun postGraceOrAlarmNotification(isAlarm: Boolean, title: String, body: String) {
        val cancelIntent = Intent(this, SecurityShieldService::class.java).apply {
            action = ACTION_CANCEL_ALARM
        }
        val cancelPi = PendingIntent.getService(
            this,
            3099,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            3098,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nm = getSystemService(NotificationManager::class.java)
        val notif = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                if (isAlarm) "STOP SIREN" else "CANCEL ALARM (I'M SAFE)",
                cancelPi
            )
            .build()
        nm.notify(GRACE_NOTIF_ID, notif)
    }

    private fun startForegroundSafe() {
        val notif = buildForegroundNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(FG_NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(FG_NOTIF_ID, notif)
        }
    }

    private fun updateForegroundNotification() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(FG_NOTIF_ID, buildForegroundNotification())
        } catch (_: Exception) {}
    }

    private fun buildForegroundNotification(): Notification {
        val activeParts = mutableListOf<String>()
        if (isTravelGuardRunning) activeParts.add("Travel Guard")
        if (isBleDetectorRunning) activeParts.add("BLE Spam Detector")
        val statusText = activeParts.joinToString(" + ").ifEmpty { "Shield Active" }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            3000,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, FG_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("Brahmastra Shield • $statusText")
            .setContentText("Privacy-First Active Protection")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(FG_CHANNEL_ID, "Brahmastra Active Shield", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "Brahmastra Security Alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
        )
    }

    private fun vibratePattern(pattern: LongArray, repeat: Int) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, repeat))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createWaveform(pattern, repeat))
            }
        } catch (_: Exception) {}
    }

    private fun stopVibration() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.cancel()
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.cancel()
            }
        } catch (_: Exception) {}
    }

    private fun broadcastSync() {
        try {
            sendBroadcast(Intent(ACTION_SHIELD_SYNC).setPackage(packageName))
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        cancelPendingAndAlarm(returnToArmed = false)
        unregisterBtReceiverIfNeeded()
        stopBleScanning()
        isTravelGuardRunning = false
        isBleDetectorRunning = false
        travelGuardState = "IDLE"
        broadcastSync()
    }
}


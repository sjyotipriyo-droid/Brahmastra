package com.jyotipriyo.brahmastra.services

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jyotipriyo.brahmastra.MainActivity
import kotlin.math.abs

class FloatingToggleService : Service() {

    companion object {
        const val ACTION_MODE_CHANGED = "com.jyotipriyo.brahmastra.MODE_CHANGED"
        const val ACTION_THEME_CHANGED = "com.jyotipriyo.brahmastra.THEME_CHANGED"
        const val ACTION_STATE_SYNC = "com.jyotipriyo.brahmastra.STATE_SYNC"
        const val ACTION_OTP_CAPTURED = "com.jyotipriyo.brahmastra.OTP_CAPTURED"
        const val EXTRA_MODE = "extra_mode"
        private const val CHANNEL_ID = "brahmastra_floating_channel"
        private const val NOTIF_ID = 2026
        private const val AUTO_DOCK_DELAY_MS = 2200L
        private const val MENU_WIDTH_DP = 258
        private const val ORB_SIZE_DP = 46
        private const val OPEN_EDGE_MARGIN_DP = 8

        @Volatile
        var isRunning: Boolean = false
    }

    private lateinit var uiContext: Context
    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var rootContainer: LinearLayout? = null
    private lateinit var badgeFrame: FrameLayout
    private lateinit var cyberFaceView: CyberFaceView
    private lateinit var edgeBarView: View
    private lateinit var menuContainer: LinearLayout

    // Drag-to-dismiss target at bottom center
    private var dismissTargetView: TextView? = null
    private var isOverDismiss = false

    // Privacy Screen Shade overlay
    private var privacyShadeView: View? = null
    private var isPrivacyShadeOn = false
    private var shadeLevel = 1 // 0 = 35%, 1 = 60%, 2 = 80%

    private var isVaultOpen = false
    private var vaultTab = 0 // 0 = OTPs, 1 = Clips

    private val handler = Handler(Looper.getMainLooper())
    private val autoDockRunnable = Runnable {
        if (!isExpanded && !isDragging) {
            dockToEdge(animate = true)
        }
    }

    private var snapAnimator: ValueAnimator? = null
    private var otpPulseAnimator: ValueAnimator? = null
    private var menuAnimToken = 0
    private var preExpandY: Int? = null

    private var isExpanded = false
    private var isDocked = false
    private var isDragging = false
    private var isOnRightEdge = true
    private var currentMode = "Normal"
    private var isLandscape = false

    private val modeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_MODE_CHANGED -> {
                    val newMode = intent.getStringExtra(EXTRA_MODE) ?: return
                    currentMode = newMode
                    refreshUi()
                }
                ACTION_THEME_CHANGED, ACTION_STATE_SYNC -> {
                    refreshUi()
                }
                ACTION_OTP_CAPTURED -> {
                    refreshUi()
                    triggerOtpPulse()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        val prefs = getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
        currentMode = prefs.getString("active_working_mode", "Normal") ?: "Normal"
        shadeLevel = prefs.getInt("privacy_shade_level", 1).coerceIn(0, 2)

        try {
            startForegroundNotification()
        } catch (e: Exception) {
            Toast.makeText(this, "FGS Error: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Overlay permission missing", Toast.LENGTH_SHORT).show()
            stopSelf()
            return
        }

        try {
            uiContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val dm = getSystemService(DisplayManager::class.java)
                val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
                createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            } else {
                this
            }
            windowManager = uiContext.getSystemService(WindowManager::class.java)
            setupFloatingView()
        } catch (e: Exception) {
            Toast.makeText(this, "Overlay Error: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }

        val filter = IntentFilter().apply {
            addAction(ACTION_MODE_CHANGED)
            addAction(ACTION_THEME_CHANGED)
            addAction(ACTION_STATE_SYNC)
            addAction(ACTION_OTP_CAPTURED)
        }
        ContextCompat.registerReceiver(this, modeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Brahmastra Floating Engine",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the edge-docked quick command orb active"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("Brahmastra Active • $currentMode")
            .setContentText("Command Orb running (Privacy-First)")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun dp(value: Int): Int = (value * uiContext.resources.displayMetrics.density).toInt()

    private fun overlayWindowType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
    }

    private fun getScreenBounds(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = windowManager.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = uiContext.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun getModeProfile(mode: String = currentMode): CustomModeProfile =
        ModeRepository.getModeByName(this, mode)

    private fun getModeColorInt(mode: String = currentMode): Int =
        getModeProfile(mode).colorInt()

    private fun baseWindowFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

    private fun anchorGravity(rightEdge: Boolean): Int =
        Gravity.TOP or if (rightEdge) Gravity.RIGHT else Gravity.LEFT

    private fun cancelSnapAnimator() {
        snapAnimator?.cancel()
        snapAnimator = null
    }

    private fun setupFloatingView() {
        val (_, screenH) = getScreenBounds()
        val prefs = getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
        val prefix = if (isLandscape) "land_" else "port_"
        isOnRightEdge = prefs.getBoolean("${prefix}is_right", true)
        val maxY = (screenH - dp(140)).coerceAtLeast(dp(100))
        val savedY = prefs.getInt("${prefix}y", screenH / 3).coerceIn(dp(64), maxY)

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            baseWindowFlags(),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = anchorGravity(isOnRightEdge)
            x = dp(OPEN_EDGE_MARGIN_DP)
            y = savedY
        }

        val container = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isOnRightEdge) Gravity.RIGHT else Gravity.LEFT
            clipChildren = false
            clipToPadding = false
        }
        rootContainer = container

        // Tapping outside the window always collapses and docks flush against the edge
        container.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && isExpanded) {
                collapseMenu(dockImmediately = true)
                true
            } else {
                false
            }
        }

        badgeFrame = FrameLayout(uiContext).apply {
            layoutParams = LinearLayout.LayoutParams(dp(ORB_SIZE_DP), dp(ORB_SIZE_DP))
            elevation = dp(8).toFloat()
        }

        cyberFaceView = CyberFaceView(uiContext).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        edgeBarView = View(uiContext).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(4),
                dp(26),
                Gravity.CENTER_VERTICAL or if (isOnRightEdge) Gravity.RIGHT else Gravity.LEFT
            ).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
            }
            visibility = View.GONE
        }

        badgeFrame.addView(cyberFaceView)
        badgeFrame.addView(edgeBarView)

        menuContainer = LinearLayout(uiContext).apply {
            layoutParams = LinearLayout.LayoutParams(
                dp(MENU_WIDTH_DP),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            elevation = dp(12).toFloat()
        }

        container.addView(badgeFrame)
        container.addView(View(uiContext).apply {
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(6))
        })
        container.addView(menuContainer)

        setupDragAndTap()
        refreshUi()
        windowManager.addView(container, params)
        scheduleAutoDock()
    }

    private fun scheduleAutoDock() {
        handler.removeCallbacks(autoDockRunnable)
        handler.postDelayed(autoDockRunnable, AUTO_DOCK_DELAY_MS)
    }

    private fun cancelAutoDock() {
        handler.removeCallbacks(autoDockRunnable)
    }

    private fun safeUpdateLayout() {
        val container = rootContainer ?: return
        try {
            windowManager.updateViewLayout(container, params)
        } catch (_: Exception) {}
    }

    private fun styleBadgeDrawable() {
        val accent = getModeColorInt()
        if (isDocked) {
            edgeBarView.layoutParams = FrameLayout.LayoutParams(
                dp(4),
                dp(26),
                Gravity.CENTER_VERTICAL or if (isOnRightEdge) Gravity.RIGHT else Gravity.LEFT
            ).apply {
                leftMargin = dp(5)
                rightMargin = dp(5)
            }
            edgeBarView.background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(4).toFloat()
            }
            val r = dp(12).toFloat()
            val radii = if (isOnRightEdge) {
                floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            } else {
                floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }
            badgeFrame.background = GradientDrawable().apply {
                setColor(Color.parseColor("#E30A0D12"))
                cornerRadii = radii
                setStroke(dp(1), Color.argb(135, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
        } else {
            badgeFrame.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F20B0F17"))
                setStroke(dp(2), accent)
            }
        }
    }

    private fun dockToEdge(animate: Boolean) {
        val container = rootContainer ?: return
        cancelSnapAnimator()
        otpPulseAnimator?.cancel()
        isDocked = true

        // Larger 22dp transparent-feel tab hit target so tapping works easily even with a phone case
        badgeFrame.layoutParams = LinearLayout.LayoutParams(dp(22), dp(48))
        cyberFaceView.visibility = View.GONE
        edgeBarView.visibility = View.VISIBLE
        badgeFrame.animate().alpha(0.72f).setDuration(140).start()
        styleBadgeDrawable()

        container.gravity = if (isOnRightEdge) Gravity.RIGHT else Gravity.LEFT
        params.gravity = anchorGravity(isOnRightEdge)

        preExpandY?.let { oldY ->
            params.y = oldY
            preExpandY = null
        }

        if (!animate || params.x == 0) {
            params.x = 0
            safeUpdateLayout()
            return
        }

        val startX = params.x
        snapAnimator = ValueAnimator.ofInt(startX, 0).apply {
            duration = 150
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                safeUpdateLayout()
            }
            start()
        }
    }

    private fun undockOrb(keepCurrentPos: Boolean = false) {
        val container = rootContainer ?: return
        cancelSnapAnimator()
        otpPulseAnimator?.cancel()
        isDocked = false

        badgeFrame.layoutParams = LinearLayout.LayoutParams(dp(ORB_SIZE_DP), dp(ORB_SIZE_DP))
        cyberFaceView.visibility = View.VISIBLE
        edgeBarView.visibility = View.GONE
        badgeFrame.animate().alpha(1.0f).setDuration(110).start()
        styleBadgeDrawable()

        if (!keepCurrentPos) {
            container.gravity = if (isOnRightEdge) Gravity.RIGHT else Gravity.LEFT
            params.gravity = anchorGravity(isOnRightEdge)
            params.x = dp(OPEN_EDGE_MARGIN_DP)
        }
        safeUpdateLayout()
    }

    private fun expandMenu() {
        if (isExpanded) return
        cancelSnapAnimator()
        otpPulseAnimator?.cancel()
        cancelAutoDock()
        menuAnimToken++

        isExpanded = true
        val (_, screenH) = getScreenBounds()
        if (preExpandY == null) preExpandY = params.y
        val maxOpenY = (screenH - dp(330)).coerceAtLeast(dp(56))
        if (params.y > maxOpenY) {
            params.y = maxOpenY
        }

        undockOrb(keepCurrentPos = false)
        refreshUi()

        menuContainer.animate().cancel()
        menuContainer.animate().setListener(null)
        menuContainer.visibility = View.VISIBLE
        menuContainer.alpha = 0f
        menuContainer.scaleX = 0.88f
        menuContainer.scaleY = 0.88f
        menuContainer.pivotX = if (isOnRightEdge) dp(MENU_WIDTH_DP).toFloat() else 0f
        menuContainer.pivotY = 0f

        menuContainer.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(175)
            .setInterpolator(OvershootInterpolator(0.85f))
            .setListener(null)
            .start()
    }

    private fun collapseMenu(dockImmediately: Boolean) {
        cancelSnapAnimator()
        otpPulseAnimator?.cancel()
        cancelAutoDock()

        if (!isExpanded && menuContainer.visibility != View.VISIBLE) {
            if (dockImmediately) dockToEdge(animate = true) else scheduleAutoDock()
            return
        }

        isExpanded = false
        isVaultOpen = false
        val token = ++menuAnimToken

        menuContainer.animate().cancel()
        menuContainer.animate().setListener(null)
        menuContainer.pivotX = if (isOnRightEdge) dp(MENU_WIDTH_DP).toFloat() else 0f
        menuContainer.pivotY = 0f

        menuContainer.animate()
            .alpha(0f)
            .scaleX(0.88f)
            .scaleY(0.88f)
            .setDuration(120)
            .setInterpolator(AccelerateInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (token != menuAnimToken || isExpanded || isDragging) return
                    menuContainer.animate().setListener(null)
                    menuContainer.visibility = View.GONE

                    preExpandY?.let { oldY ->
                        params.y = oldY
                        preExpandY = null
                    }

                    if (dockImmediately) {
                        dockToEdge(animate = true)
                    } else {
                        undockOrb(keepCurrentPos = false)
                        scheduleAutoDock()
                    }
                }
            })
            .start()
    }

    private fun pulseOrb() {
        badgeFrame.animate()
            .scaleX(1.14f)
            .scaleY(1.14f)
            .setDuration(85)
            .withEndAction {
                badgeFrame.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(110)
                    .setInterpolator(OvershootInterpolator(1.2f))
                    .start()
            }
            .start()
    }

    private fun shadeColorForLevel(level: Int): Int = when (level) {
        0 -> Color.parseColor("#59000000") // 35% Light
        2 -> Color.parseColor("#CC000000") // 80% Dark
        else -> Color.parseColor("#99000000") // 60% Medium
    }

    private fun togglePrivacyShade() {
        if (isPrivacyShadeOn) {
            privacyShadeView?.let {
                try { windowManager.removeView(it) } catch (_: Exception) {}
            }
            privacyShadeView = null
            isPrivacyShadeOn = false
            Toast.makeText(this, "Privacy Shade OFF", Toast.LENGTH_SHORT).show()
        } else {
            val shade = View(uiContext).apply {
                setBackgroundColor(shadeColorForLevel(shadeLevel))
            }
            val shadeParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            try {
                windowManager.addView(shade, shadeParams)
                privacyShadeView = shade
                isPrivacyShadeOn = true

                // Keep command orb above the privacy shade layer
                rootContainer?.let { rc ->
                    try {
                        windowManager.removeView(rc)
                        windowManager.addView(rc, params)
                    } catch (_: Exception) {}
                }
                Toast.makeText(this, "Privacy Shade ON", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {}
        }
        refreshUi()
    }

    private fun setShadeIntensity(level: Int) {
        shadeLevel = level.coerceIn(0, 2)
        getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
            .edit().putInt("privacy_shade_level", shadeLevel).apply()
        privacyShadeView?.setBackgroundColor(shadeColorForLevel(shadeLevel))
        refreshUi()
    }

    private fun toggleDndPriority() {
        val nm = getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            Toast.makeText(this, "Grant DND access first", Toast.LENGTH_SHORT).show()
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
            return
        }
        val isDndOn = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        val next = if (isDndOn) NotificationManager.INTERRUPTION_FILTER_ALL
        else NotificationManager.INTERRUPTION_FILTER_PRIORITY
        nm.setInterruptionFilter(next)
        Toast.makeText(this, if (isDndOn) "DND OFF" else "Priority DND ON (VIP allowed)", Toast.LENGTH_SHORT).show()
        refreshUi()
    }

    private fun syncCurrentClipboardIntoVault(onDone: () -> Unit) {
        val container = rootContainer ?: return
        try {
            params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            windowManager.updateViewLayout(container, params)
        } catch (_: Exception) {}

        handler.postDelayed({
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = cm.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    val txt = clip.getItemAt(0).coerceToText(this)?.toString()?.trim() ?: ""
                    if (txt.isNotEmpty()) {
                        OtpVaultHelper.saveClip(this, txt)
                    }
                }
            } catch (_: Exception) {}

            try {
                params.flags = baseWindowFlags()
                windowManager.updateViewLayout(container, params)
            } catch (_: Exception) {}

            onDone()
        }, 120L)
    }

    private fun copyTextToClipboard(text: String, label: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(this, "Copied: ${text.take(24)}", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {}
    }

    private fun showDismissTarget() {
        if (dismissTargetView != null) return
        isOverDismiss = false
        val tv = TextView(uiContext).apply {
            text = "×"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC111827"))
                setStroke(dp(2), Color.parseColor("#94A3B8"))
            }
            alpha = 0f
            scaleX = 0.7f
            scaleY = 0.7f
        }
        val dParams = WindowManager.LayoutParams(
            dp(58),
            dp(58),
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }
        try {
            windowManager.addView(tv, dParams)
            dismissTargetView = tv
            tv.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start()
        } catch (_: Exception) {}
    }

    private fun updateDismissHover(rawX: Float, rawY: Float) {
        val tv = dismissTargetView ?: return
        val (screenW, screenH) = getScreenBounds()
        val targetCenterY = screenH - dp(77)
        val overNow = abs(rawX - screenW / 2f) < dp(58) && abs(rawY - targetCenterY) < dp(58)
        if (overNow != isOverDismiss) {
            isOverDismiss = overNow
            if (overNow) {
                tv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                tv.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#E6DC2626"))
                    setStroke(dp(2), Color.WHITE)
                }
                tv.animate().scaleX(1.2f).scaleY(1.2f).setDuration(100).start()
            } else {
                tv.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#CC111827"))
                    setStroke(dp(2), Color.parseColor("#94A3B8"))
                }
                tv.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
            }
        }
    }

    private fun hideDismissTarget() {
        dismissTargetView?.let { tv ->
            try { windowManager.removeView(tv) } catch (_: Exception) {}
        }
        dismissTargetView = null
        isOverDismiss = false
    }

    private fun refreshUi() {
        val accent = getModeColorInt()
        val prefs = getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
        val autoReplyOn = prefs.getBoolean("auto_reply_on", false)
        val nm = getSystemService(NotificationManager::class.java)
        val dndAllowed = nm.isNotificationPolicyAccessGranted
        val dndOn = dndAllowed && nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

        cyberFaceView.updateState(getModeProfile(currentMode).faceStyle, accent)
        styleBadgeDrawable()

        menuContainer.background = GradientDrawable().apply {
            setColor(Color.parseColor("#F00B0F17"))
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.argb(125, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }

        menuContainer.removeAllViews()

        // 1. Header Row: Brand + Hide icon
        val headerRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val brandTv = TextView(uiContext).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            text = "BRAHMASTRA"
            textSize = 10f
            letterSpacing = 0.14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(dp(2), 0, 0, 0)
        }
        val hideBtn = TextView(uiContext).apply {
            text = "Hide ›"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                collapseMenu(dockImmediately = true)
            }
        }
        headerRow.addView(brandTv)
        headerRow.addView(hideBtn)
        menuContainer.addView(headerRow)

        // 2. Dynamic Custom Mode Grid (Synced with ModeRepository)
        val allModes = ModeRepository.getModes(this)
        val modeGridContainer = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        allModes.chunked(2).forEachIndexed { rowIdx, pair ->
            val row = LinearLayout(uiContext).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
            pair.forEachIndexed { idx, profile ->
                val selected = profile.name.equals(currentMode, ignoreCase = true)
                val mColor = profile.colorInt()
                val chip = TextView(uiContext).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx == 0 && pair.size > 1) marginEnd = dp(6)
                    }
                    text = if (selected) "● ${profile.name}" else profile.name
                    gravity = Gravity.CENTER
                    textSize = 11.5f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (selected) mColor else Color.parseColor("#CBD5E1"))
                    setPadding(dp(6), dp(9), dp(6), dp(9))
                    background = GradientDrawable().apply {
                        setColor(
                            if (selected) Color.argb(46, Color.red(mColor), Color.green(mColor), Color.blue(mColor))
                            else Color.parseColor("#141A24")
                        )
                        cornerRadius = dp(10).toFloat()
                        setStroke(dp(1), if (selected) mColor else Color.parseColor("#232C3C"))
                    }
                    setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        selectMode(profile.name)
                        pulseOrb()
                        collapseMenu(dockImmediately = false)
                    }
                }
                row.addView(chip)
            }
            modeGridContainer.addView(row)
        }
        if (allModes.size > 6) {
            val modeScroll = ScrollView(uiContext).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(130)
                ).apply { bottomMargin = dp(2) }
            }
            modeScroll.addView(modeGridContainer)
            menuContainer.addView(modeScroll)
        } else {
            menuContainer.addView(modeGridContainer)
        }

        // 3. Full-Label Quick Toggle Row (Privacy Shade | Auto-Reply)
        val toggleRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }

        fun makeToggleCard(title: String, stateText: String, active: Boolean, marginRight: Int, onClick: () -> Unit): LinearLayout {
            return LinearLayout(uiContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = marginRight
                }
                setPadding(dp(9), dp(8), dp(9), dp(8))
                background = GradientDrawable().apply {
                    setColor(
                        if (active) Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent))
                        else Color.parseColor("#141A24")
                    )
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), if (active) accent else Color.parseColor("#232C3C"))
                }
                val lbl = TextView(uiContext).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    text = title
                    textSize = 11f
                    maxLines = 1
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor("#E2E8F0"))
                }
                val badge = TextView(uiContext).apply {
                    text = stateText
                    textSize = 9.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (active) accent else Color.parseColor("#94A3B8"))
                }
                addView(lbl)
                addView(badge)
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            }
        }

        toggleRow.addView(
            makeToggleCard("Privacy Shade", if (isPrivacyShadeOn) "ON" else "OFF", isPrivacyShadeOn, dp(6)) {
                togglePrivacyShade()
            }
        )
        toggleRow.addView(
            makeToggleCard("Auto-Reply", if (autoReplyOn) "ON" else "OFF", autoReplyOn, 0) {
                val next = !autoReplyOn
                prefs.edit().putBoolean("auto_reply_on", next).apply(); sendBroadcast(Intent(ACTION_STATE_SYNC).setPackage(packageName))
                Toast.makeText(this, if (next) "Auto-Reply ON" else "Auto-Reply OFF", Toast.LENGTH_SHORT).show()
                refreshUi()
            }
        )
        menuContainer.addView(toggleRow)

        // Shade Intensity Selector (only visible when Privacy Shade is ON)
        if (isPrivacyShadeOn) {
            val shadeRow = LinearLayout(uiContext).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
            listOf("Dim 35%", "Mid 60%", "Dark 80%").forEachIndexed { lvl, label ->
                val sel = shadeLevel == lvl
                val pill = TextView(uiContext).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (lvl < 2) marginEnd = dp(4)
                    }
                    text = label
                    gravity = Gravity.CENTER
                    textSize = 10f
                    typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (sel) Color.parseColor("#0B0F17") else Color.parseColor("#CBD5E1"))
                    setPadding(dp(4), dp(5), dp(4), dp(5))
                    background = GradientDrawable().apply {
                        setColor(if (sel) accent else Color.parseColor("#141A24"))
                        cornerRadius = dp(7).toFloat()
                        setStroke(dp(1), if (sel) accent else Color.parseColor("#232C3C"))
                    }
                    setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        setShadeIntensity(lvl)
                    }
                }
                shadeRow.addView(pill)
            }
            menuContainer.addView(shadeRow)
        }

        // 4. Priority DND Quick Switch
        val dndStateText = when {
            !dndAllowed -> "SETUP"
            dndOn -> "ON"
            else -> "OFF"
        }
        menuContainer.addView(
            makeToggleCard("Priority DND (VIP Bypass)", dndStateText, dndOn, 0) {
                toggleDndPriority()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
        )

        // 5. OTP & Clips Vault Row (with 1-tap quick Copy chip when OTP available)
        val otps = OtpVaultHelper.getOtps(this)
        val clips = OtpVaultHelper.getClips(this)
        val latestOtp = otps.firstOrNull()?.value

        val vaultBtn = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setPadding(dp(10), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(
                    if (isVaultOpen) Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent))
                    else Color.parseColor("#141A24")
                )
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), if (isVaultOpen) accent else Color.parseColor("#232C3C"))
            }

            val titleTv = TextView(uiContext).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = if (latestOtp != null && !isVaultOpen) "OTP: $latestOtp" else "OTP & Clips Vault"
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (latestOtp != null || isVaultOpen) accent else Color.parseColor("#E2E8F0"))
            }
            addView(titleTv)

            if (latestOtp != null && !isVaultOpen) {
                val quickCopy = TextView(uiContext).apply {
                    text = "COPY"
                    textSize = 9.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor("#0B0F17"))
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    background = GradientDrawable().apply {
                        setColor(accent)
                        cornerRadius = dp(6).toFloat()
                    }
                    setOnClickListener {
                        it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        copyTextToClipboard(latestOtp, "OTP")
                        collapseMenu(dockImmediately = true)
                    }
                }
                addView(quickCopy)
                addView(View(uiContext).apply { layoutParams = LinearLayout.LayoutParams(dp(6), dp(1)) })
            }

            val arrowTv = TextView(uiContext).apply {
                text = if (isVaultOpen) "▲" else "▼"
                textSize = 10f
                setTextColor(Color.parseColor("#94A3B8"))
                setPadding(dp(2), 0, dp(2), 0)
            }
            addView(arrowTv)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (!isVaultOpen) {
                    isVaultOpen = true
                    syncCurrentClipboardIntoVault { refreshUi() }
                } else {
                    isVaultOpen = false
                    refreshUi()
                }
            }
        }
        menuContainer.addView(vaultBtn)

        // Expandable OTP & Clips Drawer
        if (isVaultOpen) {
            val subTabs = LinearLayout(uiContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(5) }
            }
            listOf("OTPs (${otps.size})", "Clips (${clips.size})").forEachIndexed { idx, tLabel ->
                val active = vaultTab == idx
                val tabTv = TextView(uiContext).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(4)
                    }
                    text = tLabel
                    gravity = Gravity.CENTER
                    textSize = 10.5f
                    typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (active) Color.parseColor("#0B0F17") else Color.parseColor("#94A3B8"))
                    setPadding(dp(4), dp(6), dp(4), dp(6))
                    background = GradientDrawable().apply {
                        setColor(if (active) accent else Color.parseColor("#141A24"))
                        cornerRadius = dp(7).toFloat()
                    }
                    setOnClickListener {
                        vaultTab = idx
                        if (idx == 1) syncCurrentClipboardIntoVault { refreshUi() } else refreshUi()
                    }
                }
                subTabs.addView(tabTv)
            }

            val items = if (vaultTab == 0) otps else clips
            if (items.isNotEmpty()) {
                val clearTv = TextView(uiContext).apply {
                    text = "Clear"
                    textSize = 10f
                    setTextColor(Color.parseColor("#F87171"))
                    setPadding(dp(6), dp(5), dp(4), dp(5))
                    setOnClickListener {
                        if (vaultTab == 0) {
                            otps.forEach { OtpVaultHelper.removeOtp(this@FloatingToggleService, it.value) }
                        } else {
                            clips.forEach { OtpVaultHelper.removeClip(this@FloatingToggleService, it.value) }
                        }
                        refreshUi()
                    }
                }
                subTabs.addView(clearTv)
            }
            menuContainer.addView(subTabs)

            val scroll = ScrollView(uiContext).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(136)
                ).apply { bottomMargin = dp(8) }
            }
            val listCol = LinearLayout(uiContext).apply {
                orientation = LinearLayout.VERTICAL
            }

            if (items.isEmpty()) {
                val emptyTv = TextView(uiContext).apply {
                    text = if (vaultTab == 0) "No OTPs captured yet.\nIncoming OTPs appear automatically."
                    else "No copied clips yet.\nCopy any text & open Clips."
                    textSize = 10.5f
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#64748B"))
                    setPadding(dp(8), dp(24), dp(8), dp(24))
                }
                listCol.addView(emptyTv)
            } else {
                items.forEach { item ->
                    val row = LinearLayout(uiContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(4) }
                        setPadding(dp(8), dp(6), dp(6), dp(6))
                        background = GradientDrawable().apply {
                            setColor(Color.parseColor("#141A24"))
                            cornerRadius = dp(8).toFloat()
                            setStroke(dp(1), Color.parseColor("#202938"))
                        }

                        val infoCol = LinearLayout(uiContext).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        val valTv = TextView(uiContext).apply {
                            text = item.value
                            textSize = if (vaultTab == 0) 13f else 11f
                            typeface = if (vaultTab == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                            setTextColor(if (vaultTab == 0) accent else Color.parseColor("#E2E8F0"))
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        val metaTv = TextView(uiContext).apply {
                            text = "${item.source} • ${item.time}"
                            textSize = 9.5f
                            setTextColor(Color.parseColor("#64748B"))
                        }
                        infoCol.addView(valTv)
                        infoCol.addView(metaTv)

                        val delTv = TextView(uiContext).apply {
                            text = "×"
                            textSize = 15f
                            setTextColor(Color.parseColor("#64748B"))
                            setPadding(dp(8), dp(2), dp(4), dp(2))
                            setOnClickListener {
                                if (vaultTab == 0) OtpVaultHelper.removeOtp(this@FloatingToggleService, item.value)
                                else OtpVaultHelper.removeClip(this@FloatingToggleService, item.value)
                                refreshUi()
                            }
                        }

                        addView(infoCol)
                        addView(delTv)

                        setOnClickListener {
                            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            copyTextToClipboard(item.value, if (vaultTab == 0) "OTP" else "Clip")
                            collapseMenu(dockImmediately = true)
                        }
                    }
                    listCol.addView(row)
                }
            }
            scroll.addView(listCol)
            menuContainer.addView(scroll)
        }

        // 6. High-Contrast Footer Button
        val openLink = TextView(uiContext).apply {
            text = "Open Brahmastra  ↗"
            gravity = Gravity.CENTER
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(dp(8), dp(7), dp(8), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#18202C"))
                cornerRadius = dp(9).toFloat()
                setStroke(dp(1), Color.parseColor("#2A3446"))
            }
            setOnClickListener {
                val intent = Intent(this@FloatingToggleService, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                startActivity(intent)
                collapseMenu(dockImmediately = true)
            }
        }
        menuContainer.addView(openLink)

        // Update foreground notification
        try {
            val openIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pi = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle("Brahmastra Active • $currentMode")
                .setContentText("Command Orb running (Privacy-First)")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pi)
                .build()
            nm.notify(NOTIF_ID, notif)
        } catch (_: Exception) {}
    }

    private fun selectMode(mode: String) {
        currentMode = mode
        ModeAutomationHelper.applyMode(this, mode)
        refreshUi()
    }

    private fun triggerOtpPulse() {
        otpPulseAnimator?.cancel()
        if (isDocked) {
            val green = Color.parseColor("#22C55E")
            edgeBarView.background = GradientDrawable().apply {
                setColor(green)
                cornerRadius = dp(4).toFloat()
            }
            otpPulseAnimator = ValueAnimator.ofFloat(0.65f, 1.0f).apply {
                duration = 280
                repeatMode = ValueAnimator.REVERSE
                repeatCount = 5
                addUpdateListener { anim ->
                    val v = anim.animatedValue as Float
                    badgeFrame.alpha = v
                    edgeBarView.scaleX = 1.0f + (v - 0.65f) * 1.3f
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        edgeBarView.scaleX = 1.0f
                        if (isDocked) {
                            badgeFrame.alpha = 0.72f
                            styleBadgeDrawable()
                        }
                    }
                })
                start()
            }
        } else {
            pulseOrb()
        }
    }

    private fun setupDragAndTap() {
        var touchX = 0f
        var touchY = 0f

        badgeFrame.setOnTouchListener { v, event ->
            val container = rootContainer ?: return@setOnTouchListener false
            val (screenW, screenH) = getScreenBounds()
            val orbHalf = dp(ORB_SIZE_DP) / 2

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    cancelAutoDock()
                    cancelSnapAnimator()
        otpPulseAnimator?.cancel()
                    touchX = event.rawX
                    touchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (!isDragging && (abs(dx) > 12f || abs(dy) > 12f)) {
                        isDragging = true
                        menuAnimToken++
                        preExpandY = null
                        if (isExpanded || menuContainer.visibility == View.VISIBLE) {
                            isExpanded = false
                            isVaultOpen = false
                            menuContainer.animate().cancel()
                            menuContainer.animate().setListener(null)
                            menuContainer.visibility = View.GONE
                        }
                        if (isDocked) undockOrb(keepCurrentPos = true)
                        container.gravity = Gravity.LEFT
                        params.gravity = Gravity.TOP or Gravity.LEFT
                        showDismissTarget()
                    }
                    if (isDragging) {
                        params.x = (event.rawX - orbHalf).toInt().coerceIn(0, (screenW - dp(ORB_SIZE_DP)).coerceAtLeast(0))
                        params.y = (event.rawY - orbHalf).toInt().coerceIn(dp(32), (screenH - dp(72)).coerceAtLeast(dp(72)))
                        safeUpdateLayout()
                        updateDismissHover(event.rawX, event.rawY)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        val dropToDismiss = isOverDismiss && event.action == MotionEvent.ACTION_UP
                        hideDismissTarget()
                        isDragging = false

                        if (dropToDismiss) {
                            Toast.makeText(this, "Command Orb closed", Toast.LENGTH_SHORT).show()
                            stopSelf()
                            return@setOnTouchListener true
                        }

                        // Snap smoothly to nearest physical edge and lock anchor gravity
                        val centerX = event.rawX
                        isOnRightEdge = centerX >= screenW / 2f
                        val startInset = if (isOnRightEdge) {
                            (screenW - params.x - dp(ORB_SIZE_DP)).coerceAtLeast(0)
                        } else {
                            params.x.coerceAtLeast(0)
                        }

                        container.gravity = if (isOnRightEdge) Gravity.RIGHT else Gravity.LEFT
                        params.gravity = anchorGravity(isOnRightEdge)
                        params.x = startInset
                        safeUpdateLayout()

                        val prefix = if (isLandscape) "land_" else "port_"
                        getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE).edit()
                            .putBoolean("${prefix}is_right", isOnRightEdge)
                            .putInt("${prefix}y", params.y)
                            .apply()

                        cancelSnapAnimator()
        otpPulseAnimator?.cancel()
                        snapAnimator = ValueAnimator.ofInt(startInset, dp(OPEN_EDGE_MARGIN_DP)).apply {
                            duration = 190
                            interpolator = DecelerateInterpolator()
                            addUpdateListener { anim ->
                                params.x = anim.animatedValue as Int
                                safeUpdateLayout()
                            }
                            start()
                        }
                        scheduleAutoDock()
                    } else if (event.action == MotionEvent.ACTION_UP) {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        if (isDocked || !isExpanded) {
                            expandMenu()
                        } else {
                            collapseMenu(dockImmediately = false)
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val nowLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (nowLandscape != isLandscape) {
            isLandscape = nowLandscape
            menuAnimToken++
            cancelSnapAnimator()
        otpPulseAnimator?.cancel()
            cancelAutoDock()
            hideDismissTarget()
            isExpanded = false
            isVaultOpen = false
            preExpandY = null
            menuContainer.animate().cancel()
            menuContainer.animate().setListener(null)
            menuContainer.visibility = View.GONE

            val (_, screenH) = getScreenBounds()
            val prefs = getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
            val prefix = if (isLandscape) "land_" else "port_"
            isOnRightEdge = prefs.getBoolean("${prefix}is_right", true)
            val maxY = (screenH - dp(100)).coerceAtLeast(dp(60))
            params.y = prefs.getInt("${prefix}y", screenH / 3).coerceIn(dp(36), maxY)
            dockToEdge(animate = false)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        cancelAutoDock()
        cancelSnapAnimator()
        otpPulseAnimator?.cancel()
        hideDismissTarget()
        try { unregisterReceiver(modeReceiver) } catch (_: Exception) {}
        privacyShadeView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        privacyShadeView = null
        rootContainer?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        rootContainer = null
    }

    private class CyberFaceView(context: Context) : View(context) {
        private var mode: String = "NORMAL"
        private var accentColor: Int = Color.parseColor("#38BDF8")

        private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }

        fun updateState(newMode: String, newAccent: Int) {
            mode = newMode
            accentColor = newAccent
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val cx = w / 2f
            val cy = h / 2f
            val stroke = w * 0.085f

            eyePaint.color = accentColor
            eyePaint.strokeWidth = stroke
            glowPaint.color = Color.argb(65, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            glowPaint.strokeWidth = stroke * 2.1f
            dotPaint.color = accentColor

            // User's own Custom Text / Kaomoji / Emoji Expression
            if (mode.startsWith("CUSTOM:")) {
                val label = mode.removePrefix("CUSTOM:").trim().take(4).ifEmpty { "★" }
                textPaint.color = accentColor
                textPaint.textSize = when (label.length) {
                    1 -> w * 0.46f
                    2 -> w * 0.35f
                    3 -> w * 0.27f
                    else -> w * 0.22f
                }
                val yPos = cy - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(label, cx, yPos, textPaint)
                return
            }

            val leftX = cx - w * 0.17f
            val rightX = cx + w * 0.17f
            val eyeW = w * 0.11f

            when (mode.uppercase()) {
                "NORMAL" -> {
                    val leftArc = RectF(leftX - eyeW, cy - eyeW * 0.7f, leftX + eyeW, cy + eyeW * 1.1f)
                    val rightArc = RectF(rightX - eyeW, cy - eyeW * 0.7f, rightX + eyeW, cy + eyeW * 1.1f)
                    canvas.drawArc(leftArc, 200f, 140f, false, glowPaint)
                    canvas.drawArc(rightArc, 200f, 140f, false, glowPaint)
                    canvas.drawArc(leftArc, 200f, 140f, false, eyePaint)
                    canvas.drawArc(rightArc, 200f, 140f, false, eyePaint)
                    canvas.drawCircle(cx, cy + h * 0.14f, stroke * 0.45f, dotPaint)
                }
                "STUDY" -> {
                    val y = cy - h * 0.03f
                    canvas.drawLine(leftX - eyeW, y, leftX + eyeW, y, glowPaint)
                    canvas.drawLine(rightX - eyeW, y, rightX + eyeW, y, glowPaint)
                    canvas.drawLine(leftX - eyeW, y, leftX + eyeW, y, eyePaint)
                    canvas.drawLine(rightX - eyeW, y, rightX + eyeW, y, eyePaint)
                    val dashW = w * 0.09f
                    canvas.drawLine(cx - dashW, cy + h * 0.15f, cx + dashW, cy + h * 0.15f, eyePaint)
                }
                "GAMING" -> {
                    val p = Path().apply {
                        moveTo(leftX - eyeW, cy - eyeW * 0.55f)
                        lineTo(leftX + eyeW, cy + eyeW * 0.45f)
                        moveTo(rightX + eyeW, cy - eyeW * 0.55f)
                        lineTo(rightX - eyeW, cy + eyeW * 0.45f)
                    }
                    canvas.drawPath(p, glowPaint)
                    canvas.drawPath(p, eyePaint)
                    val mouth = Path().apply {
                        moveTo(cx - w * 0.09f, cy + h * 0.17f)
                        lineTo(cx, cy + h * 0.11f)
                        lineTo(cx + w * 0.09f, cy + h * 0.17f)
                    }
                    canvas.drawPath(mouth, eyePaint)
                }
                "SLEEP" -> {
                    val leftArc = RectF(leftX - eyeW, cy - eyeW * 0.9f, leftX + eyeW, cy + eyeW * 0.8f)
                    val rightArc = RectF(rightX - eyeW, cy - eyeW * 0.9f, rightX + eyeW, cy + eyeW * 0.8f)
                    canvas.drawArc(leftArc, 20f, 140f, false, glowPaint)
                    canvas.drawArc(rightArc, 20f, 140f, false, glowPaint)
                    canvas.drawArc(leftArc, 20f, 140f, false, eyePaint)
                    canvas.drawArc(rightArc, 20f, 140f, false, eyePaint)
                    canvas.drawCircle(cx + w * 0.22f, cy - h * 0.18f, stroke * 0.4f, dotPaint)
                }
                "WINK" -> {
                    val leftArc = RectF(leftX - eyeW, cy - eyeW * 0.7f, leftX + eyeW, cy + eyeW * 1.1f)
                    canvas.drawArc(leftArc, 200f, 140f, false, glowPaint)
                    canvas.drawArc(leftArc, 200f, 140f, false, eyePaint)
                    canvas.drawLine(rightX - eyeW, cy, rightX + eyeW, cy, glowPaint)
                    canvas.drawLine(rightX - eyeW, cy, rightX + eyeW, cy, eyePaint)
                    val smile = RectF(cx - w * 0.10f, cy + h * 0.04f, cx + w * 0.10f, cy + h * 0.20f)
                    canvas.drawArc(smile, 20f, 140f, false, eyePaint)
                }
                "COOL" -> {
                    val boxH = eyeW * 0.95f
                    val leftRect = RectF(leftX - eyeW * 1.1f, cy - boxH * 0.6f, leftX + eyeW * 1.0f, cy + boxH * 0.6f)
                    val rightRect = RectF(rightX - eyeW * 1.0f, cy - boxH * 0.6f, rightX + eyeW * 1.1f, cy + boxH * 0.6f)
                    val cr = w * 0.06f
                    canvas.drawRoundRect(leftRect, cr, cr, dotPaint)
                    canvas.drawRoundRect(rightRect, cr, cr, dotPaint)
                    canvas.drawLine(leftX + eyeW, cy - boxH * 0.15f, rightX - eyeW, cy - boxH * 0.15f, eyePaint)
                }
                "BOLT" -> {
                    val bolt = Path().apply {
                        moveTo(cx + w * 0.04f, cy - h * 0.24f)
                        lineTo(cx - w * 0.13f, cy + h * 0.02f)
                        lineTo(cx + w * 0.01f, cy + h * 0.02f)
                        lineTo(cx - w * 0.05f, cy + h * 0.24f)
                        lineTo(cx + w * 0.13f, cy - h * 0.02f)
                        lineTo(cx - w * 0.01f, cy - h * 0.02f)
                        close()
                    }
                    canvas.drawPath(bolt, glowPaint)
                    canvas.drawPath(bolt, eyePaint)
                }
                "STAR" -> {
                    val rOuter = w * 0.24f
                    val rInner = w * 0.10f
                    val star = Path()
                    for (i in 0 until 10) {
                        val r = if (i % 2 == 0) rOuter else rInner
                        val angle = Math.toRadians((i * 36 - 90).toDouble())
                        val x = cx + (kotlin.math.cos(angle) * r).toFloat()
                        val y = cy + (kotlin.math.sin(angle) * r).toFloat()
                        if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                    }
                    star.close()
                    canvas.drawPath(star, glowPaint)
                    canvas.drawPath(star, eyePaint)
                }
                "SHIELD" -> {
                    val sh = Path().apply {
                        moveTo(cx, cy - h * 0.23f)
                        lineTo(cx + w * 0.20f, cy - h * 0.13f)
                        lineTo(cx + w * 0.17f, cy + h * 0.08f)
                        lineTo(cx, cy + h * 0.23f)
                        lineTo(cx - w * 0.17f, cy + h * 0.08f)
                        lineTo(cx - w * 0.20f, cy - h * 0.13f)
                        close()
                    }
                    canvas.drawPath(sh, glowPaint)
                    canvas.drawPath(sh, eyePaint)
                }
                "DEAD" -> {
                    val d = eyeW * 0.78f
                    val p = Path().apply {
                        moveTo(leftX - d, cy - d); lineTo(leftX + d, cy + d)
                        moveTo(leftX + d, cy - d); lineTo(leftX - d, cy + d)
                        moveTo(rightX - d, cy - d); lineTo(rightX + d, cy + d)
                        moveTo(rightX + d, cy - d); lineTo(rightX - d, cy + d)
                    }
                    canvas.drawPath(p, glowPaint)
                    canvas.drawPath(p, eyePaint)
                }
                else -> {
                    // WORK visor [• •]
                    val boxH = eyeW * 1.05f
                    val leftRect = RectF(leftX - eyeW, cy - boxH * 0.65f, leftX + eyeW, cy + boxH * 0.65f)
                    val rightRect = RectF(rightX - eyeW, cy - boxH * 0.65f, rightX + eyeW, cy + boxH * 0.65f)
                    val cr = w * 0.05f
                    canvas.drawRoundRect(leftRect, cr, cr, glowPaint)
                    canvas.drawRoundRect(rightRect, cr, cr, glowPaint)
                    canvas.drawRoundRect(leftRect, cr, cr, eyePaint)
                    canvas.drawRoundRect(rightRect, cr, cr, eyePaint)
                    canvas.drawLine(leftX + eyeW, cy, rightX - eyeW, cy, eyePaint)
                    canvas.drawCircle(leftX, cy, stroke * 0.45f, dotPaint)
                    canvas.drawCircle(rightX, cy, stroke * 0.45f, dotPaint)
                }
            }
        }
    }
}


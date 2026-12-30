package com.jyotipriyo.brahmastra
import androidx.compose.runtime.key
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class PhoneContactItem(
    val name: String,
    val number: String
) {
    val displayEntry: String get() = "$name ($number)"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Security Hardening: Block silent screen-recorders & tapjacking overlays (toggleable in Shield tab)
        val shieldPrefs = getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE)
        if (shieldPrefs.getBoolean("screen_privacy_shield_on", true)) {
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE
            )
        }
        window.decorView.filterTouchesWhenObscured = true
        setContent {
            BrahmastraRootApp()
        }
    }
}

@Composable
fun BrahmastraRootApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE) }

    var showSplash by remember { mutableStateOf(true) }
    var currentTheme by remember {
        val savedName = prefs.getString("app_theme", AppThemePreset.OBSIDIAN_GOLD.name)
        mutableStateOf(
            try { AppThemePreset.valueOf(savedName ?: AppThemePreset.OBSIDIAN_GOLD.name) }
            catch (e: Exception) { AppThemePreset.OBSIDIAN_GOLD }
        )
    }

    if (showSplash) {
        ProfessionalSplashScreen(theme = currentTheme) {
            showSplash = false
        }
    } else {
        BrahmastraMainShell(
            theme = currentTheme,
            onThemeSelected = { newTheme ->
                currentTheme = newTheme
                prefs.edit().putString("app_theme", newTheme.name).apply(); context.sendBroadcast(Intent(com.jyotipriyo.brahmastra.services.FloatingToggleService.ACTION_THEME_CHANGED).setPackage(context.packageName))
            }
        )
    }
}

@Composable
fun ProfessionalSplashScreen(theme: AppThemePreset, onFinished: () -> Unit) {
    val scale = remember { Animatable(0.78f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        alpha.animateTo(1f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        scale.animateTo(1f, animationSpec = tween(650, easing = FastOutSlowInEasing))
        delay(550)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(theme.accentSoft, theme.bg),
                    radius = 750f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .scale(scale.value)
                .alpha(alpha.value)
        ) {
            Box(
                modifier = Modifier
                    .size(124.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .border(1.5.dp, theme.accent.copy(alpha = 0.65f), RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_brahmastra_logo),
                    contentDescription = "Brahmastra Logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().scale(1.16f)
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "BRAHMASTRA",
                color = theme.textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 4.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "PRIVACY-FIRST THREAT & FOCUS SUITE",
                color = theme.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.5.sp
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrahmastraMainShell(
    theme: AppThemePreset,
    onThemeSelected: (AppThemePreset) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showAboutDev by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = theme.bg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = theme.bg,
                    titleContentColor = theme.textPrimary
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { showAboutDev = true }.padding(end = 8.dp, top = 2.dp, bottom = 2.dp)) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_brahmastra_logo),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .scale(1.16f)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("Brahmastra", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("Privacy-First Threat Engine", fontSize = 11.sp, color = theme.accent)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showThemeSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Change Theme",
                            tint = theme.accent
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = theme.surface, tonalElevation = 0.dp) {
                val tabs = listOf(
                    Triple("Home", Icons.Default.Home, 0),
                    Triple("Shield", Icons.Default.Lock, 1),
                    Triple("Tools", Icons.Default.Build, 2)
                )
                tabs.forEach { (label, icon, index) ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = theme.accent,
                            selectedTextColor = theme.accent,
                            indicatorColor = theme.accentSoft,
                            unselectedIconColor = theme.textSecondary,
                            unselectedTextColor = theme.textSecondary
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> HomeTab(theme)
                1 -> ShieldTab(theme)
                2 -> ToolsTab(theme)
            }
        }
    }

    if (showAboutDev) {
        val devContext = LocalContext.current
        AlertDialog(
            onDismissRequest = { showAboutDev = false },
            containerColor = theme.surface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_brahmastra_logo),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).scale(1.15f)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("Brahmastra", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("v1.1.0 â€¢ Signed Release", color = theme.accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(theme.bg)
                            .border(1.dp, theme.accent.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text("DEVELOPED BY", color = theme.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Spacer(modifier = Modifier.height(3.dp))
                        Text("Jyotipriyo Saha", color = theme.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Founder of Three Pixels", color = theme.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("Cybersecurity Researcher & Full-Stack App Developer", color = theme.textSecondary, fontSize = 11.5.sp)
                    }

                    Text(
                        "Engineered to defend Android devices against modern RATs, hidden APK droppers, AI-phishing, BLE spam, and privacy leaks â€” with zero user tracking.",
                        color = theme.textSecondary,
                        fontSize = 12.sp
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                devContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/sjyotipriyo-droid")))
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                        ) {
                            Text("GitHub", color = theme.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                devContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.linkedin.com/in/jyotipriyo-saha-575652380")))
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                        ) {
                            Text("LinkedIn", color = theme.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            devContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.facebook.com/share/19rqH7xxfY/")))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.35f))
                    ) {
                        Text("Facebook Profile", color = theme.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDev = false }) {
                    Text("Close", color = theme.accent, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showThemeSheet) {
        AlertDialog(
            onDismissRequest = { showThemeSheet = false },
            containerColor = theme.surface,
            title = {
                Text("Select App Theme", color = theme.textPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppThemePreset.entries.forEach { preset ->
                        val isSelected = preset == theme
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) preset.accentSoft else preset.bg)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) preset.accent else Color.White.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    onThemeSelected(preset)
                                    showThemeSheet = false
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(preset.accent)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(preset.title, color = theme.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(preset.subtitle, color = theme.textSecondary, fontSize = 11.sp)
                            }
                            if (isSelected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = preset.accent)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeSheet = false }) {
                    Text("Close", color = theme.accent)
                }
            }
        )
    }
}

@Composable
fun SelectableChipGrid(
    items: List<String>,
    selectedItems: Set<String>,
    theme: AppThemePreset,
    columns: Int = 2,
    onToggle: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                rowItems.forEach { item ->
                    val selected = selectedItems.contains(item)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) theme.accentSoft else theme.bg)
                            .border(
                                1.dp,
                                if (selected) theme.accent else Color.White.copy(alpha = 0.1f),
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onToggle(item) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (selected) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = theme.accent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                        }
                        Text(
                            item,
                            color = if (selected) theme.accent else theme.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
                if (rowItems.size < columns) {
                    repeat(columns - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun HomeTab(theme: AppThemePreset) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    var modes by remember {
        mutableStateOf(com.jyotipriyo.brahmastra.services.ModeRepository.getModes(context))
    }
    var activeMode by remember {
        mutableStateOf(prefs.getString("active_working_mode", "Normal") ?: "Normal")
    }
    var floatingEnabled by remember {
        mutableStateOf(com.jyotipriyo.brahmastra.services.FloatingToggleService.isRunning)
    }
    var editingMode by remember {
        mutableStateOf<com.jyotipriyo.brahmastra.services.CustomModeProfile?>(null)
    }

    fun hasNotifAccess(): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
        return enabled.contains(context.packageName)
    }

    var notifGranted by remember { mutableStateOf(hasNotifAccess()) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    fun hasPostNotif(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
    var postNotifGranted by remember { mutableStateOf(hasPostNotif()) }
    val postNotifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> postNotifGranted = granted }

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                notifGranted = hasNotifAccess()
                overlayGranted = Settings.canDrawOverlays(context)
                postNotifGranted = hasPostNotif()
                floatingEnabled = com.jyotipriyo.brahmastra.services.FloatingToggleService.isRunning
                activeMode = prefs.getString("active_working_mode", "Normal") ?: "Normal"
                modes = com.jyotipriyo.brahmastra.services.ModeRepository.getModes(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val m = intent?.getStringExtra(com.jyotipriyo.brahmastra.services.FloatingToggleService.EXTRA_MODE)
                if (!m.isNullOrEmpty()) activeMode = m
                floatingEnabled = com.jyotipriyo.brahmastra.services.FloatingToggleService.isRunning
                modes = com.jyotipriyo.brahmastra.services.ModeRepository.getModes(context)
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(com.jyotipriyo.brahmastra.services.FloatingToggleService.ACTION_MODE_CHANGED)
            addAction(com.jyotipriyo.brahmastra.services.FloatingToggleService.ACTION_STATE_SYNC)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        }
    }

    val activeProfile = modes.firstOrNull { it.name.equals(activeMode, ignoreCase = true) } ?: modes.firstOrNull()

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = theme.surface),
                    border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = theme.accent, modifier = Modifier.size(28.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("Privacy-First Threat Shield", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("HTTPS Rule Sync Only â€¢ Zero Telemetry â€¢ No File Uploads", color = theme.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Working Modes", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        val expireAtMs = prefs.getLong("mode_expire_at", 0L)
                        val minsLeft = ((expireAtMs - System.currentTimeMillis()) / 60_000L).toInt()
                        val timerTag = if (!activeMode.equals("Normal", ignoreCase = true) && minsLeft > 0) " â€¢ Auto-off in ${minsLeft}m" else ""
                        Text(
                            (activeProfile?.let { "${it.name} â€¢ ${it.shortSummary()}" } ?: activeMode) + timerTag,
                            color = theme.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Surface(
                        color = theme.accentSoft,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.6f)),
                        modifier = Modifier.clickable {
                            editingMode = com.jyotipriyo.brahmastra.services.CustomModeProfile(
                                id = java.util.UUID.randomUUID().toString(),
                                name = "",
                                colorHex = "#FB923C",
                                faceStyle = "WORK",
                                enableDnd = true,
                                enableAutoReply = true,
                                customReplyMsg = "I'm busy right now, will reply soon.",
                                enableVipBypass = true,
                                enablePhishingGuard = true,
                                enableSmartOtp = true,
                                isLockedDefault = false
                            )
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "New Mode", tint = theme.accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("New Mode", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    modes.chunked(2).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            rowItems.forEach { profile ->
                                val selected = activeMode.equals(profile.name, ignoreCase = true)
                                val mColor = Color(profile.colorInt())
                                Card(
                                    modifier = Modifier.weight(1f).clickable {
                                        activeMode = profile.name
                                        com.jyotipriyo.brahmastra.services.ModeAutomationHelper.applyMode(context, profile.name)
                                    },
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (selected) mColor.copy(alpha = 0.16f) else theme.surface
                                    ),
                                    border = BorderStroke(1.dp, if (selected) mColor else Color.White.copy(alpha = 0.08f)),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(9.dp)
                                                    .clip(CircleShape)
                                                    .background(mColor)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                profile.name,
                                                color = if (selected) mColor else theme.textPrimary,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                                fontSize = 13.5.sp,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { editingMode = profile },
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(
                                                    androidx.compose.material.icons.Icons.Default.Edit,
                                                    contentDescription = "Edit Mode",
                                                    tint = theme.textSecondary,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            profile.shortSummary(),
                                            color = theme.textSecondary,
                                            fontSize = 10.5.sp,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (rowItems.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = theme.surface),
                    border = BorderStroke(1.dp, if (floatingEnabled) theme.accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Edge-Docked Floating Toggle", color = theme.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(
                                if (floatingEnabled) "Active on screen edge â€¢ Synced with custom modes"
                                else "Snaps to screen edge â€¢ Separate Portrait & Landscape positions",
                                color = theme.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = floatingEnabled,
                            onCheckedChange = { turnOn ->
                                if (turnOn) {
                                    if (!Settings.canDrawOverlays(context)) {
                                        Toast.makeText(context, "Please allow Overlay permission first", Toast.LENGTH_SHORT).show()
                                        context.startActivity(
                                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                                        )
                                    } else {
                                        val svcIntent = Intent(context, com.jyotipriyo.brahmastra.services.FloatingToggleService::class.java)
                                        ContextCompat.startForegroundService(context, svcIntent)
                                        floatingEnabled = true
                                    }
                                } else {
                                    context.stopService(Intent(context, com.jyotipriyo.brahmastra.services.FloatingToggleService::class.java))
                                    floatingEnabled = false
                                }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                        )
                    }
                }
            }

            item {
                if (notifGranted && overlayGranted && postNotifGranted) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = theme.surface),
                        border = BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF22C55E), modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                "All Core Permissions Active",
                                color = theme.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                } else {
                    Text("Required Security Permissions", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (!notifGranted) {
                        Button(
                            onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.surface, contentColor = theme.textPrimary),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("1. Grant Notification Access (Auto-Reply & OTP)", modifier = Modifier.padding(vertical = 4.dp))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    if (!overlayGranted) {
                        Button(
                            onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.surface, contentColor = theme.textPrimary),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("2. Grant Overlay Permission (Floating Toggle)", modifier = Modifier.padding(vertical = 4.dp))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    if (!postNotifGranted && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        Button(
                            onClick = { postNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.surface, contentColor = theme.textPrimary),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("3. Allow Alert Notifications (Phishing & OTP)", modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }
                }
            }
        
            item { AutoReplyExpandableCard(theme) }
        }

        // Full-Screen In-Tab Custom Mode Editor (No Dialog clipping on Android 16)
        editingMode?.let { draft ->
            androidx.activity.compose.BackHandler(onBack = { editingMode = null })
            CustomModeEditorOverlay(
                theme = theme,
                initial = draft,
                isNew = modes.none { it.id == draft.id },
                onDismiss = { editingMode = null },
                onSave = { saved ->
                    modes = com.jyotipriyo.brahmastra.services.ModeRepository.saveMode(context, saved)
                    context.sendBroadcast(
                        Intent(com.jyotipriyo.brahmastra.services.FloatingToggleService.ACTION_STATE_SYNC)
                            .setPackage(context.packageName)
                    )
                    editingMode = null
                    Toast.makeText(context, "Saved mode: ${saved.name}", Toast.LENGTH_SHORT).show()
                },
                onDelete = { id ->
                    modes = com.jyotipriyo.brahmastra.services.ModeRepository.deleteMode(context, id)
                    activeMode = prefs.getString("active_working_mode", "Normal") ?: "Normal"
                    context.sendBroadcast(
                        Intent(com.jyotipriyo.brahmastra.services.FloatingToggleService.ACTION_STATE_SYNC)
                            .setPackage(context.packageName)
                    )
                    editingMode = null
                    Toast.makeText(context, "Mode deleted", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

@Composable
fun CustomModeEditorOverlay(
    theme: AppThemePreset,
    initial: com.jyotipriyo.brahmastra.services.CustomModeProfile,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (com.jyotipriyo.brahmastra.services.CustomModeProfile) -> Unit,
    onDelete: (String) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var colorHex by remember { mutableStateOf(initial.colorHex) }
    var faceStyle by remember { mutableStateOf(initial.faceStyle) }
    var enableDnd by remember { mutableStateOf(initial.enableDnd) }
    var enableAutoReply by remember { mutableStateOf(initial.enableAutoReply) }
    var customReplyMsg by remember { mutableStateOf(initial.customReplyMsg) }
    var enableVipBypass by remember { mutableStateOf(initial.enableVipBypass) }
    var enablePhishingGuard by remember { mutableStateOf(initial.enablePhishingGuard) }
    var enableSmartOtp by remember { mutableStateOf(initial.enableSmartOtp) }
    var autoExpireMinutes by remember { mutableStateOf(initial.autoExpireMinutes) }

    var showColorWheel by remember { mutableStateOf(false) }
    var showMoreFaces by remember {
        mutableStateOf(
            initial.faceStyle.startsWith("CUSTOM:") ||
                com.jyotipriyo.brahmastra.services.ModeRepository.extraFaceStyles.any { it.first == initial.faceStyle }
        )
    }
    var customFaceInput by remember {
        mutableStateOf(if (initial.faceStyle.startsWith("CUSTOM:")) initial.faceStyle.removePrefix("CUSTOM:") else "")
    }

    val initialHsv = remember(initial.colorHex) {
        val hsv = FloatArray(3)
        val c = try { android.graphics.Color.parseColor(initial.colorHex) } catch (_: Exception) { android.graphics.Color.parseColor("#38BDF8") }
        android.graphics.Color.colorToHSV(c, hsv)
        hsv
    }
    var wheelHue by remember { mutableStateOf(initialHsv[0]) }
    var wheelSat by remember { mutableStateOf(initialHsv[1].coerceAtLeast(0.15f)) }
    var wheelVal by remember { mutableStateOf(initialHsv[2].coerceAtLeast(0.45f)) }

    val selectedColor = Color(
        try { android.graphics.Color.parseColor(colorHex) } catch (_: Exception) { android.graphics.Color.parseColor("#38BDF8") }
    )

    fun facePreviewGlyph(style: String): String = when {
        style.startsWith("CUSTOM:") -> style.removePrefix("CUSTOM:").trim().take(4).ifEmpty { "â˜…" }
        style == "NORMAL" -> "^ ^"
        style == "STUDY" -> "â€” â€”"
        style == "GAMING" -> "\\ /"
        style == "SLEEP" -> "u u"
        style == "WORK" -> "[â€¢ â€¢]"
        style == "WINK" -> "^ -"
        style == "COOL" -> "â–  â– "
        style == "BOLT" -> "âš¡"
        style == "STAR" -> "â˜…"
        style == "SHIELD" -> "â—†"
        style == "DEAD" -> "Ã— Ã—"
        else -> "[â€¢ â€¢]"
    }

    @Composable
    fun ModeToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(theme.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = theme.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                Text(subtitle, color = theme.textSecondary, fontSize = 11.5.sp)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = selectedColor)
            )
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = theme.bg) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // Header with Live Floating Orb Preview
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0B0F17))
                        .border(2.dp, selectedColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        facePreviewGlyph(faceStyle),
                        color = selectedColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isNew) "Create Custom Mode" else "Edit Mode Controls",
                        color = theme.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Live Orb Preview â€¢ $colorHex",
                        color = theme.textSecondary,
                        fontSize = 11.5.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = theme.textSecondary)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { if (!initial.isLockedDefault) name = it },
                        enabled = !initial.isLockedDefault,
                        label = { Text("Mode Name (e.g., Work, Office, Driving)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = selectedColor,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                            focusedTextColor = theme.textPrimary,
                            unfocusedTextColor = theme.textPrimary,
                            disabledTextColor = theme.textSecondary
                        )
                    )
                }

                // Accent Color Presets + Interactive Custom Color Wheel Button
                item {
                    Text("Accent Color", color = theme.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        com.jyotipriyo.brahmastra.services.ModeRepository.colorPalette.forEach { (hex, _) ->
                            val c = Color(android.graphics.Color.parseColor(hex))
                            val isSel = hex.equals(colorHex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(
                                        width = if (isSel) 3.dp else 1.dp,
                                        color = if (isSel) Color.White else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        colorHex = hex
                                        val hsv = FloatArray(3)
                                        android.graphics.Color.colorToHSV(android.graphics.Color.parseColor(hex), hsv)
                                        wheelHue = hsv[0]
                                        wheelSat = hsv[1]
                                        wheelVal = hsv[2]
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSel) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        // Rainbow Custom Color Wheel Toggle (+)
                        val isCustomColor = com.jyotipriyo.brahmastra.services.ModeRepository.colorPalette.none {
                            it.first.equals(colorHex, ignoreCase = true)
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    androidx.compose.ui.graphics.Brush.sweepGradient(
                                        listOf(
                                            Color(0xFFFF3B30),
                                            Color(0xFFFFCC00),
                                            Color(0xFF34C759),
                                            Color(0xFF00C7BE),
                                            Color(0xFF007AFF),
                                            Color(0xFFAF52DE),
                                            Color(0xFFFF3B30)
                                        )
                                    )
                                )
                                .border(
                                    width = if (showColorWheel || isCustomColor) 3.dp else 1.dp,
                                    color = if (showColorWheel || isCustomColor) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                                .clickable { showColorWheel = !showColorWheel },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(if (isCustomColor) selectedColor else Color(0xCC0B0F17)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = "Custom Color Wheel",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = showColorWheel) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(theme.surface)
                                .border(1.dp, selectedColor.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "Drag on the wheel to craft your custom color",
                                color = theme.textSecondary,
                                fontSize = 11.5.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))

                            fun updateFromOffset(offset: androidx.compose.ui.geometry.Offset, sizePx: Float) {
                                val r = sizePx / 2f
                                if (r <= 0f) return
                                val dx = offset.x - r
                                val dy = offset.y - r
                                var deg = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
                                if (deg < 0f) deg += 360f
                                val sat = (kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat() / r).coerceIn(0f, 1f)
                                wheelHue = deg
                                wheelSat = sat
                                val cInt = android.graphics.Color.HSVToColor(floatArrayOf(wheelHue, wheelSat, wheelVal))
                                colorHex = String.format("#%06X", 0xFFFFFF and cInt)
                            }

                            androidx.compose.foundation.Canvas(
                                modifier = Modifier
                                    .size(164.dp)
                                    .clip(CircleShape)
                                    .pointerInput(Unit) {
                                        detectTapGestures { offset ->
                                            updateFromOffset(offset, size.width.toFloat())
                                        }
                                    }
                                    .pointerInput(Unit) {
                                        detectDragGestures { change, _ ->
                                            change.consume()
                                            updateFromOffset(change.position, size.width.toFloat())
                                        }
                                    }
                            ) {
                                val r = size.minDimension / 2f
                                val center = androidx.compose.ui.geometry.Offset(r, r)

                                // Full HSV Hue Spectrum
                                drawCircle(
                                    brush = androidx.compose.ui.graphics.Brush.sweepGradient(
                                        colors = listOf(
                                            Color.Red,
                                            Color.Yellow,
                                            Color.Green,
                                            Color.Cyan,
                                            Color.Blue,
                                            Color.Magenta,
                                            Color.Red
                                        ),
                                        center = center
                                    ),
                                    radius = r,
                                    center = center
                                )
                                // Radial Saturation (white center -> vivid rim)
                                drawCircle(
                                    brush = androidx.compose.ui.graphics.Brush.radialGradient(
                                        colors = listOf(Color.White, Color.Transparent),
                                        center = center,
                                        radius = r
                                    ),
                                    radius = r,
                                    center = center
                                )
                                // Brightness dimming overlay
                                if (wheelVal < 1f) {
                                    drawCircle(
                                        color = Color.Black.copy(alpha = (1f - wheelVal).coerceIn(0f, 0.85f)),
                                        radius = r,
                                        center = center
                                    )
                                }

                                // Selector knob
                                val rad = Math.toRadians(wheelHue.toDouble())
                                val kx = center.x + (kotlin.math.cos(rad) * wheelSat * r).toFloat()
                                val ky = center.y + (kotlin.math.sin(rad) * wheelSat * r).toFloat()
                                val knobCenter = androidx.compose.ui.geometry.Offset(kx, ky)
                                drawCircle(color = Color.White, radius = 11.dp.toPx(), center = knobCenter)
                                drawCircle(color = selectedColor, radius = 8.dp.toPx(), center = knobCenter)
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Brightness", color = theme.textSecondary, fontSize = 11.sp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Slider(
                                    value = wheelVal,
                                    onValueChange = { v ->
                                        wheelVal = v
                                        val cInt = android.graphics.Color.HSVToColor(floatArrayOf(wheelHue, wheelSat, wheelVal))
                                        colorHex = String.format("#%06X", 0xFFFFFF and cInt)
                                    },
                                    valueRange = 0.25f..1.0f,
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(
                                        thumbColor = selectedColor,
                                        activeTrackColor = selectedColor
                                    )
                                )
                            }
                        }
                    }
                }

                // Floating Orb Expressions + (+ More / Custom) Picker
                item {
                    Text("Floating Orb Expression", color = theme.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val mainItems = com.jyotipriyo.brahmastra.services.ModeRepository.faceStyles + ("MORE_CUSTOM" to "+ Custom")
                        mainItems.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                row.forEach { (key, label) ->
                                    val isMoreBtn = key == "MORE_CUSTOM"
                                    val sel = if (isMoreBtn) {
                                        showMoreFaces || faceStyle.startsWith("CUSTOM:") ||
                                            com.jyotipriyo.brahmastra.services.ModeRepository.extraFaceStyles.any { it.first == faceStyle }
                                    } else {
                                        faceStyle == key
                                    }
                                    Surface(
                                        modifier = Modifier.weight(1f).clickable {
                                            if (isMoreBtn) {
                                                showMoreFaces = !showMoreFaces
                                            } else {
                                                faceStyle = key
                                            }
                                        },
                                        color = if (sel) selectedColor.copy(alpha = 0.18f) else theme.surface,
                                        border = BorderStroke(1.dp, if (sel) selectedColor else Color.White.copy(alpha = 0.08f)),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(
                                            label,
                                            color = if (sel) selectedColor else theme.textPrimary,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = showMoreFaces) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(theme.surface)
                                .border(1.dp, selectedColor.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("More Cyber Expressions", color = theme.textSecondary, fontSize = 11.5.sp)
                            com.jyotipriyo.brahmastra.services.ModeRepository.extraFaceStyles.chunked(3).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    row.forEach { (key, label) ->
                                        val sel = faceStyle == key
                                        Surface(
                                            modifier = Modifier.weight(1f).clickable { faceStyle = key },
                                            color = if (sel) selectedColor.copy(alpha = 0.22f) else theme.bg,
                                            border = BorderStroke(1.dp, if (sel) selectedColor else Color.White.copy(alpha = 0.08f)),
                                            shape = RoundedCornerShape(9.dp)
                                        ) {
                                            Text(
                                                label,
                                                color = if (sel) selectedColor else theme.textPrimary,
                                                fontSize = 11.sp,
                                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = customFaceInput,
                                onValueChange = { raw ->
                                    val trimmed = raw.take(4)
                                    customFaceInput = trimmed
                                    if (trimmed.isNotBlank()) {
                                        faceStyle = "CUSTOM:$trimmed"
                                    }
                                },
                                label = { Text("Or Type Your Own (max 4 chars: >_<, o_O, âš¡)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = selectedColor,
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = theme.textPrimary,
                                    unfocusedTextColor = theme.textPrimary
                                )
                            )
                        }
                    }
                }

                if (!initial.isLockedDefault) {
                    item {
                        Text("Auto-Return to Normal (Timer)", color = theme.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(0 to "Off", 30 to "30m", 45 to "45m", 60 to "1h", 120 to "2h").forEach { (mins, lbl) ->
                                val sel = autoExpireMinutes == mins
                                Surface(
                                    modifier = Modifier.weight(1f).clickable { autoExpireMinutes = mins },
                                    color = if (sel) selectedColor.copy(alpha = 0.2f) else theme.surface,
                                    border = BorderStroke(1.dp, if (sel) selectedColor else Color.White.copy(alpha = 0.08f)),
                                    shape = RoundedCornerShape(9.dp)
                                ) {
                                    Text(
                                        lbl,
                                        color = if (sel) selectedColor else theme.textPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier.padding(vertical = 8.dp),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text("Mode Automation Checklist", color = theme.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }

                item {
                    ModeToggleRow(
                        title = "Priority DND (Silence Alerts)",
                        subtitle = "Mutes non-VIP calls & notifications automatically",
                        checked = enableDnd,
                        onCheckedChange = { enableDnd = it }
                    )
                }

                item {
                    ModeToggleRow(
                        title = "Smart Auto-Reply",
                        subtitle = "Replies to greetings/pings in selected apps",
                        checked = enableAutoReply,
                        onCheckedChange = { enableAutoReply = it }
                    )
                }

                if (enableAutoReply) {
                    item {
                        OutlinedTextField(
                            value = customReplyMsg,
                            onValueChange = { customReplyMsg = it },
                            label = { Text("Auto-Reply Message for this Mode") },
                            placeholder = { Text("e.g., In a meeting, will reply soon.") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = selectedColor,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                focusedTextColor = theme.textPrimary,
                                unfocusedTextColor = theme.textPrimary
                            )
                        )
                    }
                }

                item {
                    ModeToggleRow(
                        title = "VIP Vibrate Bypass",
                        subtitle = "Selected VIP contacts still vibrate through silent/DND",
                        checked = enableVipBypass,
                        onCheckedChange = { enableVipBypass = it }
                    )
                }

                item {
                    ModeToggleRow(
                        title = "Offline Phishing Link Guard",
                        subtitle = "Warn immediately on scam/shortened links",
                        checked = enablePhishingGuard,
                        onCheckedChange = { enablePhishingGuard = it }
                    )
                }

                item {
                    ModeToggleRow(
                        title = "Smart OTP Auto-Copy",
                        subtitle = "Automatically copy incoming OTPs to clipboard",
                        checked = enableSmartOtp,
                        onCheckedChange = { enableSmartOtp = it }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (!isNew && !initial.isLockedDefault) {
                    Button(
                        onClick = { onDelete(initial.id) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFDC2626).copy(alpha = 0.16f),
                            contentColor = Color(0xFFF87171)
                        ),
                        border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(androidx.compose.material.icons.Icons.Default.Delete, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                    }
                }

                Button(
                    onClick = {
                        onSave(
                            initial.copy(
                                name = name.trim().ifEmpty { "Custom Mode" },
                                colorHex = colorHex,
                                faceStyle = faceStyle,
                                enableDnd = enableDnd,
                                enableAutoReply = enableAutoReply,
                                customReplyMsg = customReplyMsg.trim(),
                                enableVipBypass = enableVipBypass,
                                enablePhishingGuard = enablePhishingGuard,
                                enableSmartOtp = enableSmartOtp
                            )
                        )
                    },
                    enabled = name.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = selectedColor,
                        contentColor = Color(0xFF0B0F17)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isNew) "Create Mode" else "Save Changes", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
@Composable
fun AutoReplyExpandableCard(theme: AppThemePreset) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE) }

    var autoReplyOn by remember { mutableStateOf(prefs.getBoolean("auto_reply_on", false)) }
    var replyText by remember {
        mutableStateOf(prefs.getString("auto_reply_msg", "I am currently in Focus Mode. Will get back to you soon.") ?: "")
    }
    var selectedApps by remember {
        mutableStateOf(prefs.getStringSet("auto_reply_apps", setOf("WhatsApp", "Instagram")) ?: setOf("WhatsApp"))
    }
    var replyRule by remember {
        mutableStateOf(prefs.getString("auto_reply_rule", "Everyone") ?: "Everyone")
    }
    var ignoreGroups by remember { mutableStateOf(prefs.getBoolean("auto_reply_ignore_groups", true)) }
    var cooldown by remember { mutableStateOf(prefs.getString("auto_reply_cooldown", "15 min") ?: "15 min") }

    // Keep toggle & message synced when user switches Working Mode
    DisposableEffect(context) {
        val syncReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                autoReplyOn = prefs.getBoolean("auto_reply_on", false)
                replyText = prefs.getString("auto_reply_msg", replyText) ?: replyText
            }
        }
        val filter = android.content.IntentFilter(com.jyotipriyo.brahmastra.services.FloatingToggleService.ACTION_STATE_SYNC)
        ContextCompat.registerReceiver(context, syncReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            try { context.unregisterReceiver(syncReceiver) } catch (_: Exception) {}
        }
    }

    val availableApps = listOf("WhatsApp", "WA Business", "Instagram", "Telegram", "SMS", "Messenger")
    val templates = listOf(
        "In Class" to "Currently in class, will reply once I'm free.",
        "Gaming" to "In a match right now, will text back soon!",
        "Driving" to "Driving right now. Will call or message you shortly.",
        "Sleeping" to "Sleeping right now. Will reply in the morning."
    )
    val rules = listOf("Everyone", "Contacts Only")
    val cooldowns = listOf("5 min", "15 min", "30 min")

    Card(
        colors = CardDefaults.cardColors(containerColor = theme.surface),
        border = BorderStroke(1.dp, if (autoReplyOn) theme.accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Smart Auto-Reply (On-Device)", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("Humanized 2sâ€“10s delay â€¢ Zero cloud", color = theme.textSecondary, fontSize = 12.sp)
                }
                Switch(
                    checked = autoReplyOn,
                    onCheckedChange = {
                        autoReplyOn = it
                        prefs.edit().putBoolean("auto_reply_on", it).apply()
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                )
            }

            AnimatedVisibility(visible = autoReplyOn) {
                Column(
                    modifier = Modifier.padding(top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    Column {
                        Text("Target Apps", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Text("Choose which apps receive auto-replies", color = theme.textSecondary, fontSize = 11.5.sp)
                        Spacer(modifier = Modifier.height(8.dp))
                        SelectableChipGrid(
                            items = availableApps,
                            selectedItems = selectedApps,
                            theme = theme,
                            columns = 2
                        ) { app ->
                            val updated = if (selectedApps.contains(app)) selectedApps - app else selectedApps + app
                            selectedApps = updated
                            prefs.edit().putStringSet("auto_reply_apps", updated).apply()
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    Column {
                        Text("Quick Templates", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Spacer(modifier = Modifier.height(8.dp))
                        SelectableChipGrid(
                            items = templates.map { it.first },
                            selectedItems = emptySet(),
                            theme = theme,
                            columns = 2
                        ) { label ->
                            val msg = templates.firstOrNull { it.first == label }?.second ?: return@SelectableChipGrid
                            replyText = msg
                            prefs.edit().putString("auto_reply_msg", msg).apply()
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = replyText,
                            onValueChange = {
                                replyText = it
                                prefs.edit().putString("auto_reply_msg", it).apply()
                            },
                            label = { Text("Auto-Reply Message", color = theme.textSecondary) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = theme.accent,
                                unfocusedBorderColor = theme.textSecondary.copy(alpha = 0.4f),
                                focusedTextColor = theme.textPrimary,
                                unfocusedTextColor = theme.textPrimary
                            ),
                            minLines = 2
                        )
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    Column {
                        Text("Reply Rules & Cooldown", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Spacer(modifier = Modifier.height(8.dp))
                        SelectableChipGrid(
                            items = rules,
                            selectedItems = setOf(replyRule),
                            theme = theme,
                            columns = 2
                        ) { r ->
                            replyRule = r
                            prefs.edit().putString("auto_reply_rule", r).apply()
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Ignore Group Chats", color = theme.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Switch(
                                checked = ignoreGroups,
                                onCheckedChange = {
                                    ignoreGroups = it
                                    prefs.edit().putBoolean("auto_reply_ignore_groups", it).apply()
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Cooldown per contact (avoid spam)", color = theme.textSecondary, fontSize = 11.5.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        SelectableChipGrid(
                            items = cooldowns,
                            selectedItems = setOf(cooldown),
                            theme = theme,
                            columns = 3
                        ) { c ->
                            cooldown = c
                            prefs.edit().putString("auto_reply_cooldown", c).apply()
                        }
                    }
                }
            }
        }
    }
}
@Composable
fun ShieldTab(theme: AppThemePreset) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE) }

    // Active Shield Service states (Real-time synced)
    var travelGuardOn by remember { mutableStateOf(com.jyotipriyo.brahmastra.services.SecurityShieldService.isTravelGuardRunning) }
    var travelState by remember { mutableStateOf(com.jyotipriyo.brahmastra.services.SecurityShieldService.travelGuardState) }
    var trackedDevice by remember { mutableStateOf(com.jyotipriyo.brahmastra.services.SecurityShieldService.lastDeviceName) }
    var bleDetectorOn by remember { mutableStateOf(com.jyotipriyo.brahmastra.services.SecurityShieldService.isBleDetectorRunning) }
    var bleSummary by remember { mutableStateOf(com.jyotipriyo.brahmastra.services.SecurityShieldService.lastBleAlertSummary) }

    // Real-Time Malware & RAT Defender state
    var realtimeInstallGuard by remember { mutableStateOf(prefs.getBoolean("realtime_install_guard_on", true)) }
    var malwareScanResult by remember { mutableStateOf<com.jyotipriyo.brahmastra.services.MalwareScanResult?>(null) }
    var isScanningMalware by remember { mutableStateOf(false) }
    var scanProgressCurrent by remember { mutableStateOf(0) }
    var scanProgressTotal by remember { mutableStateOf(0) }
    var scanCurrentApp by remember { mutableStateOf("") }
    var removingThreatPkgs by remember { mutableStateOf(setOf<String>()) }

    // Auto-animate out any app that the user just uninstalled when returning to Brahmastra
    val resumeCleanupScope = rememberCoroutineScope()
    val shieldLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(shieldLifecycleOwner, malwareScanResult) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val curRes = malwareScanResult ?: return@LifecycleEventObserver
                val uninstalled = curRes.threats.map { it.packageName }.filter { pkg ->
                    try {
                        context.packageManager.getPackageInfo(pkg, 0)
                        false
                    } catch (_: Exception) {
                        true
                    }
                }
                if (uninstalled.isNotEmpty()) {
                    removingThreatPkgs = removingThreatPkgs + uninstalled
                    resumeCleanupScope.launch {
                        kotlinx.coroutines.delay(280)
                        malwareScanResult = malwareScanResult?.let { latest ->
                            latest.copy(threats = latest.threats.filterNot { it.packageName in uninstalled })
                        }
                        removingThreatPkgs = removingThreatPkgs - uninstalled.toSet()
                    }
                }
            }
        }
        shieldLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { shieldLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var isSyncingRules by remember { mutableStateOf(false) }
    var rulesInfo by remember { mutableStateOf(com.jyotipriyo.brahmastra.services.ThreatIntelManager.getRules(context)) }
    var screenShieldOn by remember { mutableStateOf(prefs.getBoolean("screen_privacy_shield_on", true)) }
    var storageApkResult by remember { mutableStateOf<com.jyotipriyo.brahmastra.services.StorageApkScanResult?>(null) }
    var isScanningStorageApks by remember { mutableStateOf(false) }
    var storageScanStatus by remember { mutableStateOf("") }
    var pinnedApps by remember { mutableStateOf(com.jyotipriyo.brahmastra.services.ThreatIntelManager.getWhitelist(context).values.sortedBy { it.packageName }) }
    var showPinnedManager by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        com.jyotipriyo.brahmastra.services.ThreatSyncJobService.scheduleDailySync(context)
    }
    val uiScope = rememberCoroutineScope()

    // Anti-AI Spyware Audit state
    var auditReport by remember { mutableStateOf<com.jyotipriyo.brahmastra.services.SecurityAuditReport?>(null) }

    // Existing Phishing Guard & VIP Bypass states
    var phishingGuard by remember { mutableStateOf(prefs.getBoolean("phishing_guard_on", true)) }
    var phishingApps by remember {
        mutableStateOf(
            prefs.getStringSet("phishing_guard_apps", setOf("WhatsApp", "SMS", "Telegram")) ?: setOf("WhatsApp", "SMS")
        )
    }
    var vipBypassOn by remember { mutableStateOf(prefs.getBoolean("vip_bypass_on", false)) }
    var vipContacts by remember {
        val saved = prefs.getStringSet("vip_contacts_set", emptySet())?.toList()?.sorted() ?: emptyList()
        mutableStateOf(saved)
    }
    var showMultiPicker by remember { mutableStateOf(false) }

    val availableShieldApps = listOf("WhatsApp", "SMS", "Telegram", "Instagram", "Gmail", "Messenger")

    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                travelGuardOn = com.jyotipriyo.brahmastra.services.SecurityShieldService.isTravelGuardRunning
                travelState = com.jyotipriyo.brahmastra.services.SecurityShieldService.travelGuardState
                trackedDevice = com.jyotipriyo.brahmastra.services.SecurityShieldService.lastDeviceName
                bleDetectorOn = com.jyotipriyo.brahmastra.services.SecurityShieldService.isBleDetectorRunning
                bleSummary = com.jyotipriyo.brahmastra.services.SecurityShieldService.lastBleAlertSummary
            }
        }
        val filter = android.content.IntentFilter(com.jyotipriyo.brahmastra.services.SecurityShieldService.ACTION_SHIELD_SYNC)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        }
    }

    fun sendShieldAction(action: String) {
        val svcIntent = Intent(context, com.jyotipriyo.brahmastra.services.SecurityShieldService::class.java).apply {
            this.action = action
        }
        ContextCompat.startForegroundService(context, svcIntent)
    }

    var pendingBtAction by remember { mutableStateOf<String?>(null) }
    val btPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            pendingBtAction?.let { sendShieldAction(it) }
        } else {
            Toast.makeText(context, "Bluetooth permission required for Shield protection", Toast.LENGTH_SHORT).show()
        }
        pendingBtAction = null
    }

    fun requestBtAndRun(perms: Array<String>, action: String) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val missing = perms.filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty()) {
                pendingBtAction = action
                btPermLauncher.launch(missing.toTypedArray())
                return
            }
        }
        sendShieldAction(action)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showMultiPicker = true
        } else {
            Toast.makeText(context, "Contacts permission needed to select VIPs", Toast.LENGTH_SHORT).show()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Live Alarm / 5s Grace Window Emergency Cancel Banner
            if (travelState == "GRACE" || travelState == "ALARM") {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF7F1D1D)),
                        border = BorderStroke(1.5.dp, Color(0xFFF87171)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(
                                if (travelState == "ALARM") "ðŸš¨ ANTI-THEFT SIREN ACTIVE" else "âš ï¸ 5-SECOND GRACE WINDOW",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "$trackedDevice disconnected! Tap below immediately if you are safe.",
                                color = Color(0xFFFECACA),
                                fontSize = 12.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = { sendShieldAction(com.jyotipriyo.brahmastra.services.SecurityShieldService.ACTION_CANCEL_ALARM) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF7F1D1D)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    if (travelState == "ALARM") "STOP SIREN" else "CANCEL ALARM (I'M SAFE)",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // 0. Real-Time Malware & RAT Defender (Windows Defender-style Install Shield + Deep Scanner)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = theme.surface),
                    border = BorderStroke(1.dp, if (realtimeInstallGuard) theme.accent.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.08f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Real-Time RAT & Malware Defender", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Instantly scans new APKs (KillerRAT/Droppers) & hidden apps", color = theme.textSecondary, fontSize = 12.sp)
                            }
                            Switch(
                                checked = realtimeInstallGuard,
                                onCheckedChange = {
                                    realtimeInstallGuard = it
                                    prefs.edit().putBoolean("realtime_install_guard_on", it).apply()
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Threat DB v${rulesInfo.version} (${rulesInfo.updated}) â€¢ ${rulesInfo.badDomains.size} domains â€¢ DEX + Cert-Pinning",
                            color = theme.accent,
                            fontSize = 11.sp
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    if (!isScanningMalware) {
                                        isScanningMalware = true
                                        scanProgressCurrent = 0
                                        scanProgressTotal = 0
                                        scanCurrentApp = "Initializing scanner..."
                                        removingThreatPkgs = emptySet()
                                        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                                        uiScope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                com.jyotipriyo.brahmastra.services.MalwareScannerEngine.scanAllInstalledApps(context) { cur, tot, appLabel ->
                                                    mainHandler.post {
                                                        scanProgressCurrent = cur
                                                        scanProgressTotal = tot
                                                        scanCurrentApp = appLabel
                                                    }
                                                }
                                            }
                                            malwareScanResult = result
                                            isScanningMalware = false
                                        }
                                    }
                                },
                                enabled = !isScanningMalware,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    if (isScanningMalware) "Scanning DEX..." else "Deep Scan Apps",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    if (!isSyncingRules) {
                                        isSyncingRules = true
                                        uiScope.launch {
                                            val res = withContext(Dispatchers.IO) {
                                                com.jyotipriyo.brahmastra.services.ThreatIntelManager.syncRulesOnline(context)
                                            }
                                            isSyncingRules = false
                                            res.onSuccess { updated ->
                                                rulesInfo = updated
                                                Toast.makeText(context, "Threat DB synced (v${updated.version})", Toast.LENGTH_SHORT).show()
                                            }.onFailure { err ->
                                                Toast.makeText(context, "Sync: ${err.message}", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                },
                                enabled = !isSyncingRules,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    if (isSyncingRules) "Syncing..." else "Sync Rules",
                                    color = theme.accent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        if (isScanningMalware) {
                            Spacer(modifier = Modifier.height(10.dp))
                            val fraction = if (scanProgressTotal > 0) {
                                (scanProgressCurrent.toFloat() / scanProgressTotal.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            val pct = (fraction * 100).toInt()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(theme.bg)
                                    .border(1.dp, theme.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        if (scanProgressTotal > 0) "Scanning $scanProgressCurrent / $scanProgressTotal apps" else "Reading installed packages...",
                                        color = theme.textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        "$pct%",
                                        color = theme.accent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = theme.accent,
                                    trackColor = theme.surface
                                )
                                if (scanCurrentApp.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Text(
                                        "Checking DEX & Cert: $scanCurrentApp",
                                        color = theme.textSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        malwareScanResult?.let { res ->
                            Spacer(modifier = Modifier.height(10.dp))
                            if (res.threats.isEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(theme.bg)
                                        .border(1.dp, Color(0xFF22C55E).copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "âœ“ Clean â€” Scanned ${res.totalAppsScanned} user apps. Zero RATs or hidden droppers found.",
                                        color = Color(0xFF22C55E),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else {
                                Text(
                                    "âš  ${res.threats.size} Suspicious App(s) Found (Scanned ${res.totalAppsScanned} apps):",
                                    color = Color(0xFFF87171),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    res.threats.forEach { threat ->
                                        key(threat.packageName) {
                                            AnimatedVisibility(
                                                visible = threat.packageName !in removingThreatPkgs,
                                                exit = shrinkVertically(animationSpec = tween(260)) + fadeOut(animationSpec = tween(220))
                                            ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(theme.bg)
                                                .border(1.dp, Color(0xFFF87171).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                                .padding(12.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(threat.appName, color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                                    Text(threat.packageName, color = theme.textSecondary, fontSize = 10.5.sp)
                                                }
                                                Surface(
                                                    color = Color(0xFFDC2626).copy(alpha = 0.2f),
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        "Risk ${threat.riskScore}/100",
                                                        color = Color(0xFFF87171),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                "Type: ${threat.threatCategory} â€¢ Via: ${threat.installSource}",
                                                color = Color(0xFFFBBF24),
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            threat.behaviors.forEach { b ->
                                                Text("â€¢ $b", color = theme.textSecondary, fontSize = 11.sp)
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        val delIntent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${threat.packageName}"))
                                                        context.startActivity(delIntent)
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = Color(0xFFDC2626),
                                                        contentColor = Color.White
                                                    ),
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Text("Uninstall", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                                if (!threat.isTampered && threat.certSha256.length == 64) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            com.jyotipriyo.brahmastra.services.ThreatIntelManager.pinTrustedApp(
                                                                context, threat.packageName, threat.certSha256, threat.apkSha256
                                                            )
                                                            pinnedApps = com.jyotipriyo.brahmastra.services.ThreatIntelManager.getWhitelist(context).values.sortedBy { it.packageName }
                                                            Toast.makeText(context, "Trusted via SHA-256 Cert Pinning", Toast.LENGTH_SHORT).show()
                                                            uiScope.launch {
                                                                malwareScanResult = withContext(Dispatchers.IO) {
                                                                    com.jyotipriyo.brahmastra.services.MalwareScannerEngine.scanAllInstalledApps(context)
                                                                }
                                                            }
                                                        },
                                                        shape = RoundedCornerShape(8.dp),
                                                        border = BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.55f))
                                                    ) {
                                                        Text("Trust Pin", color = Color(0xFF22C55E), fontSize = 11.5.sp)
                                                    }
                                                }
                                                if (threat.apkSha256.length == 64) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            val vtIntent = Intent(
                                                                Intent.ACTION_VIEW,
                                                                Uri.parse("https://www.virustotal.com/gui/file/${threat.apkSha256}")
                                                            )
                                                            context.startActivity(vtIntent)
                                                        },
                                                        shape = RoundedCornerShape(8.dp),
                                                        border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                                                    ) {
                                                        Text("VT Hash", color = theme.accent, fontSize = 11.5.sp)
                                                    }
                                                }
                                            }
                                        }
                                    
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Pre-Install Downloads & WhatsApp APK Scanner + Trusted Pin Manager
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = theme.surface),
                    border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Pre-Install APK Scanner", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Scans Downloads, WhatsApp & Telegram APKs before install + 1-tap delete", color = theme.textSecondary, fontSize = 12.sp)
                        Spacer(modifier = Modifier.height(10.dp))

                        val hasStorageAccess = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R ||
                            android.os.Environment.isExternalStorageManager()

                        Button(
                            onClick = {
                                val granted = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R ||
                                    android.os.Environment.isExternalStorageManager()
                                if (!granted) {
                                    try {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                    }
                                    Toast.makeText(context, "Allow All Files Access, then tap Scan again", Toast.LENGTH_LONG).show()
                                } else if (!isScanningStorageApks) {
                                    isScanningStorageApks = true
                                    storageScanStatus = "Searching Downloads, WhatsApp & Telegram..."
                                    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                                    uiScope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            com.jyotipriyo.brahmastra.services.StorageApkScanner.scanStorageApks(context) { cur, tot, name ->
                                                mainHandler.post {
                                                    storageScanStatus = "Scanning APK $cur/$tot: $name"
                                                }
                                            }
                                        }
                                        storageApkResult = res
                                        isScanningStorageApks = false
                                    }
                                }
                            },
                            enabled = !isScanningStorageApks,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                when {
                                    isScanningStorageApks -> "Scanning Storage APKs..."
                                    !hasStorageAccess -> "Grant Storage Access & Scan APKs"
                                    else -> "Scan Downloads & WhatsApp APKs"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            )
                        }

                        if (isScanningStorageApks && storageScanStatus.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                color = theme.accent,
                                trackColor = theme.bg
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(storageScanStatus, color = theme.textSecondary, fontSize = 11.sp, maxLines = 1)
                        }

                        storageApkResult?.let { res ->
                            Spacer(modifier = Modifier.height(10.dp))
                            if (res.threats.isEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(theme.bg)
                                        .border(1.dp, Color(0xFF22C55E).copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        "âœ“ Clean â€” Checked ${res.totalApksFound} APK file(s) in Downloads/WhatsApp/Telegram. Zero malicious APKs found.",
                                        color = Color(0xFF22C55E),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else {
                                Text(
                                    "âš  ${res.threats.size} Risky APK File(s) Found (out of ${res.totalApksFound}):",
                                    color = Color(0xFFF87171),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    res.threats.forEach { apk ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(theme.bg)
                                                .border(1.dp, Color(0xFFF87171).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                                .padding(12.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(apk.fileName, color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                                    Text("${apk.folderLabel} â€¢ ${apk.packageName}", color = theme.textSecondary, fontSize = 10.5.sp)
                                                }
                                                Surface(color = Color(0xFFDC2626).copy(alpha = 0.2f), shape = RoundedCornerShape(6.dp)) {
                                                    Text(
                                                        "Risk ${apk.riskScore}/100",
                                                        color = Color(0xFFF87171),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(apk.threatCategory, color = Color(0xFFFBBF24), fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp)
                                            Spacer(modifier = Modifier.height(4.dp))
                                            apk.behaviors.forEach { b ->
                                                Text("â€¢ $b", color = theme.textSecondary, fontSize = 11.sp)
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        val deleted = com.jyotipriyo.brahmastra.services.StorageApkScanner.deleteApkFile(apk.filePath)
                                                        if (deleted) {
                                                            Toast.makeText(context, "Deleted ${apk.fileName}", Toast.LENGTH_SHORT).show()
                                                            storageApkResult = res.copy(
                                                                threats = res.threats.filterNot { it.filePath == apk.filePath }
                                                            )
                                                        } else {
                                                            Toast.makeText(context, "Could not delete file", Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626), contentColor = Color.White),
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Text("Delete APK", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                                if (apk.apkSha256.length == 64) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            context.startActivity(
                                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.virustotal.com/gui/file/${apk.apkSha256}"))
                                                            )
                                                        },
                                                        shape = RoundedCornerShape(8.dp),
                                                        border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                                                    ) {
                                                        Text("VT Hash", color = theme.accent, fontSize = 11.5.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Trusted Cert-Pinned Apps Manager + Auto-Sync Status
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto Daily Sync: Active", color = Color(0xFF22C55E), fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp)
                                Text("SHA-256 Cert-Pinned Apps: ${pinnedApps.size}", color = theme.textSecondary, fontSize = 11.sp)
                            }
                            TextButton(onClick = {
                                pinnedApps = com.jyotipriyo.brahmastra.services.ThreatIntelManager.getWhitelist(context).values.sortedBy { it.packageName }
                                showPinnedManager = !showPinnedManager
                            }) {
                                Text(if (showPinnedManager) "Hide Pins" else "Manage Pins", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }

                        AnimatedVisibility(visible = showPinnedManager) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                                if (pinnedApps.isEmpty()) {
                                    Text("No apps pinned yet.", color = theme.textSecondary, fontSize = 11.5.sp)
                                } else {
                                    pinnedApps.forEach { pin ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(theme.bg)
                                                .border(1.dp, Color(0xFF22C55E).copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(pin.packageName, color = theme.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                                Text("SHA-256: ${pin.certSha256.take(18)}...", color = theme.textSecondary, fontSize = 10.sp)
                                            }
                                            TextButton(onClick = {
                                                com.jyotipriyo.brahmastra.services.ThreatIntelManager.removePinnedApp(context, pin.packageName)
                                                pinnedApps = com.jyotipriyo.brahmastra.services.ThreatIntelManager.getWhitelist(context).values.sortedBy { it.packageName }
                                            }) {
                                                Text("Unpin", color = Color(0xFFF87171), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 1-Tap OS Hardening Shortcuts (Unknown Apps, Private DNS, SIM PIN & Theft Lock)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = theme.surface),
                    border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.25f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("OS Hardening Shortcuts", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("1-tap access to lock down Android's top attack vectors", color = theme.textSecondary, fontSize = 12.sp)
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
                                    } catch (_: Exception) {
                                        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                            ) {
                                Text("Unknown Apps", color = theme.accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                                    } catch (_: Exception) {
                                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                            ) {
                                Text("Private DNS", color = theme.accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                try {
                                    context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                                } catch (_: Exception) {
                                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                        ) {
                            Text("SIM PIN, Theft Lock & Device Security", color = theme.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Screen Privacy Shield Toggle (FLAG_SECURE)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = theme.surface),
                    border = BorderStroke(1.dp, if (screenShieldOn) theme.accent.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.06f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Screen Privacy Shield", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Blocks screenshots & silent screen-recorder spyware", color = theme.textSecondary, fontSize = 12.sp)
                        }
                        Switch(
                            checked = screenShieldOn,
                            onCheckedChange = { turnOn ->
                                screenShieldOn = turnOn
                                prefs.edit().putBoolean("screen_privacy_shield_on", turnOn).apply()
                                val win = (context as? android.app.Activity)?.window
                                if (turnOn) {
                                    win?.setFlags(
                                        android.view.WindowManager.LayoutParams.FLAG_SECURE,
                                        android.view.WindowManager.LayoutParams.FLAG_SECURE
                                    )
                                } else {
                                    win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                                }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                        )
                    }
                }
            }

            // 1. Bluetooth Disconnect Travel Guard (5s Grace Window)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = theme.surface),
                    border = BorderStroke(1.dp, if (travelGuardOn) theme.accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Bluetooth Travel Guard", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("5s Grace Window + Siren if earbuds/watch disconnect", color = theme.textSecondary, fontSize = 12.sp)
                            }
                            Switch(
                                checked = travelGuardOn,
                                onCheckedChange = { turnOn ->
                                    if (turnOn) {
                                        requestBtAndRun(
                                            arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                                            com.jyotipriyo.brahmastra.services.SecurityShieldService.ACTION_START_TRAVEL_GUARD
                                        )
                                    } else {
                                        sendShieldAction(com.jyotipriyo.brahmastra.services.SecurityShieldService.ACTION_STOP_TRAVEL_GUARD)
                                    }
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                            )
                        }
                        if (travelGuardOn) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "Status: $travelState â€¢ Last device: $trackedDevice",
                                color = theme.accent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // 2. Flipper Zero / BLE Spam Detector
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = theme.surface),
                    border = BorderStroke(1.dp, if (bleDetectorOn) theme.accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Flipper Zero / BLE Spam Guard", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Detects nearby AirPods/Fast Pair BLE flood attacks", color = theme.textSecondary, fontSize = 12.sp)
                            }
                            Switch(
                                checked = bleDetectorOn,
                                onCheckedChange = { turnOn ->
                                    if (turnOn) {
                                        requestBtAndRun(
                                            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT),
                                            com.jyotipriyo.brahmastra.services.SecurityShieldService.ACTION_START_BLE_DETECTOR
                                        )
                                    } else {
                                        sendShieldAction(com.jyotipriyo.brahmastra.services.SecurityShieldService.ACTION_STOP_BLE_DETECTOR)
                                    }
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                            )
                        }
                        if (bleDetectorOn) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                bleSummary,
                                color = if (bleSummary.startsWith("ALERT")) Color(0xFFF87171) else theme.accent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // 3. Anti-AI Behavioral Spyware & Device Hardening Auditor
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = theme.surface),
                    border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.3f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Anti-AI Spyware Auditor", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Scans Accessibility RATs, Device Admins & USB vector", color = theme.textSecondary, fontSize = 12.sp)
                            }
                            auditReport?.let { rep ->
                                Surface(
                                    color = if (rep.score >= 85) Color(0xFF22C55E).copy(alpha = 0.18f) else Color(0xFFEAB308).copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        "${rep.score}/100",
                                        color = if (rep.score >= 85) Color(0xFF22C55E) else Color(0xFFEAB308),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                auditReport = com.jyotipriyo.brahmastra.services.SecurityAuditHelper.runAudit(context)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (auditReport == null) "Run Device Security Audit" else "Re-Scan Device", fontWeight = FontWeight.Bold)
                        }

                        auditReport?.let { rep ->
                            Spacer(modifier = Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                rep.items.forEach { check ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(theme.bg)
                                            .border(
                                                1.dp,
                                                if (check.isSafe) Color(0xFF22C55E).copy(alpha = 0.3f) else Color(0xFFF87171).copy(alpha = 0.45f),
                                                RoundedCornerShape(10.dp)
                                            )
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                (if (check.isSafe) "âœ“ " else "âš  ") + check.title,
                                                color = if (check.isSafe) Color(0xFF22C55E) else Color(0xFFF87171),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp
                                            )
                                            Text(check.detail, color = theme.textSecondary, fontSize = 11.sp)
                                        }
                                        if (check.actionSettings != null) {
                                            TextButton(onClick = {
                                                try {
                                                    context.startActivity(Intent(check.actionSettings))
                                                } catch (_: Exception) {
                                                    context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                                                }
                                            }) {
                                                Text("Fix", color = theme.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Offline Phishing Link Guard with App Selector
            item {
                Card(colors = CardDefaults.cardColors(containerColor = theme.surface), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Offline Phishing Link Guard", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Flags suspicious shortened & scam URLs", color = theme.textSecondary, fontSize = 12.sp)
                            }
                            Switch(
                                checked = phishingGuard,
                                onCheckedChange = {
                                    phishingGuard = it
                                    prefs.edit().putBoolean("phishing_guard_on", it).apply()
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                            )
                        }

                        AnimatedVisibility(visible = phishingGuard) {
                            Column(modifier = Modifier.padding(top = 14.dp)) {
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                Spacer(modifier = Modifier.height(10.dp))
                                Text("Monitor Links In:", color = theme.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(8.dp))
                                SelectableChipGrid(
                                    items = availableShieldApps,
                                    selectedItems = phishingApps,
                                    theme = theme,
                                    columns = 2
                                ) { app ->
                                    val updated = if (phishingApps.contains(app)) phishingApps - app else phishingApps + app
                                    phishingApps = updated
                                    prefs.edit().putStringSet("phishing_guard_apps", updated).apply()
                                }
                            }
                        }
                    }
                }
            }

            // 5. Smart VIP Vibrate Bypass
            item {
                Card(colors = CardDefaults.cardColors(containerColor = theme.surface), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("VIP Vibrate Bypass", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Allow selected contacts to bypass silent/focus mode", color = theme.textSecondary, fontSize = 12.sp)
                            }
                            Switch(
                                checked = vipBypassOn,
                                onCheckedChange = {
                                    vipBypassOn = it
                                    prefs.edit().putBoolean("vip_bypass_on", it).apply()
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                            )
                        }

                        AnimatedVisibility(visible = vipBypassOn) {
                            Column(modifier = Modifier.padding(top = 14.dp)) {
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                Spacer(modifier = Modifier.height(12.dp))

                                if (vipContacts.isEmpty()) {
                                    Text(
                                        "No VIP contacts added yet.",
                                        color = theme.textSecondary,
                                        fontSize = 12.sp
                                    )
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        vipContacts.forEach { contact ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(theme.bg)
                                                    .border(1.dp, theme.accent.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Default.Person, contentDescription = null, tint = theme.accent, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(contact, color = theme.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                                IconButton(
                                                    onClick = {
                                                        val updated = vipContacts - contact
                                                        vipContacts = updated
                                                        prefs.edit().putStringSet("vip_contacts_set", updated.toSet()).apply()
                                                    },
                                                    modifier = Modifier.size(24.dp)
                                                ) {
                                                    Icon(Icons.Default.Close, contentDescription = "Remove", tint = theme.textSecondary, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                                            showMultiPicker = true
                                        } else {
                                            permissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Contacts from Phone", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showMultiPicker) {
            androidx.activity.compose.BackHandler(onBack = { showMultiPicker = false })
            WhatsAppStyleContactPickerDialog(
                theme = theme,
                alreadyAdded = vipContacts.toSet(),
                onDismiss = { showMultiPicker = false },
                onConfirm = { newlySelected ->
                    val merged = (vipContacts + newlySelected).distinct().sorted()
                    vipContacts = merged
                    prefs.edit().putStringSet("vip_contacts_set", merged.toSet()).apply()
                    showMultiPicker = false
                }
            )
        }
    }
}
@Composable
fun WhatsAppStyleContactPickerDialog(
    theme: AppThemePreset,
    alreadyAdded: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    val context = LocalContext.current
    var allContacts by remember { mutableStateOf<List<PhoneContactItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    val selectedEntries = remember { mutableStateListOf<String>() }

    LaunchedEffect(Unit) {
        allContacts = withContext(Dispatchers.IO) {
            val result = mutableListOf<PhoneContactItem>()
            val seen = mutableSetOf<String>()
            try {
                val cursor = context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                    ),
                    null,
                    null,
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
                )
                cursor?.use { c ->
                    val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    while (c.moveToNext()) {
                        val name = if (nameIdx >= 0) c.getString(nameIdx)?.trim() ?: "" else ""
                        val rawNum = if (numIdx >= 0) c.getString(numIdx)?.trim() ?: "" else ""
                        val cleanNum = rawNum.replace("\\s+".toRegex(), "")
                        if (name.isNotEmpty() && cleanNum.isNotEmpty() && seen.add("$name|$cleanNum")) {
                            result.add(PhoneContactItem(name, rawNum))
                        }
                    }
                }
            } catch (_: Exception) {
            }
            result
        }
        isLoading = false
    }

    val filtered = remember(allContacts, searchQuery) {
        if (searchQuery.isBlank()) allContacts
        else allContacts.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.number.contains(searchQuery, ignoreCase = true)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = theme.bg
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Select VIP Contacts", color = theme.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (selectedEntries.isEmpty()) "Tap contacts to select multiple"
                        else "${selectedEntries.size} selected",
                        color = theme.accent,
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = theme.textSecondary)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search name or number...", color = theme.textSecondary, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = theme.accent) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = theme.accent,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                    focusedTextColor = theme.textPrimary,
                    unfocusedTextColor = theme.textPrimary
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = theme.accent,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else if (filtered.isEmpty()) {
                    Text(
                        "No contacts found.",
                        color = theme.textSecondary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filtered) { item ->
                            val entry = item.displayEntry
                            val isAlready = alreadyAdded.contains(entry)
                            val isSelected = selectedEntries.contains(entry) || isAlready

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) theme.accentSoft else theme.surface)
                                    .border(
                                        1.dp,
                                        if (isSelected) theme.accent else Color.Transparent,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable(enabled = !isAlready) {
                                        if (selectedEntries.contains(entry)) {
                                            selectedEntries.remove(entry)
                                        } else {
                                            selectedEntries.add(entry)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) theme.accent else theme.bg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = theme.bg, modifier = Modifier.size(20.dp))
                                    } else {
                                        Text(
                                            item.name.take(1).uppercase(),
                                            color = theme.accent,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.name, color = theme.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(
                                        if (isAlready) "${item.number} â€¢ Already VIP" else item.number,
                                        color = theme.textSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { onConfirm(selectedEntries.toList()) },
                enabled = selectedEntries.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = theme.accent,
                    contentColor = theme.bg,
                    disabledContainerColor = theme.surface,
                    disabledContentColor = theme.textSecondary
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (selectedEntries.isEmpty()) "Select Contacts to Add"
                    else "Add Selected (${selectedEntries.size})",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
@Composable
fun ToolsTab(theme: AppThemePreset) {
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()

    // 1. PDF Toolkit state (Batch Queue + Zero-RAM Streaming)
    var pdfQueue by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pdfStatus by remember { mutableStateOf("") }
    var isBuildingPdf by remember { mutableStateOf(false) }
    var pdfCurrentPage by remember { mutableStateOf(0) }
    var pdfTotalPages by remember { mutableStateOf(0) }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            pdfQueue = pdfQueue + uris
            pdfStatus = "${pdfQueue.size} photo(s) ready in queue — tap Add More or Create PDF."
        }
    }
    // 2. EXIF Stripper state
    var exifStatus by remember { mutableStateOf("") }
    var lastCleanPhotoUri by remember { mutableStateOf<Uri?>(null) }
    val exifPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            exifStatus = "Stripping GPS & device metadata..."
            uiScope.launch {
                val res = withContext(Dispatchers.IO) {
                    com.jyotipriyo.brahmastra.services.PrivacyToolsHelper.stripExifFromImage(context, uri)
                }
                res.onSuccess { (name, savedUri) ->
                    lastCleanPhotoUri = savedUri
                    exifStatus = "âœ“ Metadata wiped! Saved: Pictures/Brahmastra_Clean/$name"
                    Toast.makeText(context, "EXIF stripped cleanly!", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    exifStatus = "Error: ${err.message}"
                }
            }
        }
    }

    // 3. Auto-Clear Clipboard timer state
    var clipCountdown by remember { mutableStateOf(0) }
    LaunchedEffect(clipCountdown) {
        if (clipCountdown > 0) {
            kotlinx.coroutines.delay(1000)
            if (clipCountdown == 1) {
                com.jyotipriyo.brahmastra.services.PrivacyToolsHelper.wipeClipboard(context)
                Toast.makeText(context, "Clipboard auto-wiped!", Toast.LENGTH_SHORT).show()
            }
            clipCountdown -= 1
        }
    }

    // 4. Privacy Screen Shade state
    var shadeOn by remember { mutableStateOf(com.jyotipriyo.brahmastra.services.PrivacyShadeOverlay.isActive) }
    var shadeLevel by remember { mutableStateOf(0.55f) }

    // 5. Study Pomodoro Timer state
    var pomoDurationMin by remember { mutableStateOf(25) }
    var pomoSecondsLeft by remember { mutableStateOf(25 * 60) }
    var pomoRunning by remember { mutableStateOf(false) }

    LaunchedEffect(pomoRunning, pomoSecondsLeft) {
        if (pomoRunning && pomoSecondsLeft > 0) {
            kotlinx.coroutines.delay(1000)
            pomoSecondsLeft -= 1
        } else if (pomoRunning && pomoSecondsLeft == 0) {
            pomoRunning = false
            Toast.makeText(context, "Pomodoro Session Complete! Take a break.", Toast.LENGTH_LONG).show()
            try {
                val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vib?.vibrate(android.os.VibrationEffect.createOneShot(400, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                }
            } catch (_: Exception) {}
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Tool 1: Image to PDF Toolkit (Streaming 200-500+ Pages)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = theme.surface),
                border = BorderStroke(1.dp, if (pdfQueue.isNotEmpty()) theme.accent.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.06f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(theme.accentSoft),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Edit, contentDescription = null, tint = theme.accent) }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Image to PDF Toolkit", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Streaming engine • 200–500+ pages, zero RAM crash", color = theme.textSecondary, fontSize = 12.sp)
                        }
                        if (pdfQueue.isNotEmpty() && !isBuildingPdf) {
                            TextButton(onClick = {
                                pdfQueue = emptyList()
                                pdfStatus = ""
                            }) {
                                Text("Clear", color = Color(0xFFF87171), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { if (!isBuildingPdf) pdfPicker.launch("image/*") },
                            enabled = !isBuildingPdf,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.55f))
                        ) {
                            Text(
                                if (pdfQueue.isEmpty()) "+ Add Photos" else "+ Add More (${pdfQueue.size})",
                                color = theme.accent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        Button(
                            onClick = {
                                if (!isBuildingPdf && pdfQueue.isNotEmpty()) {
                                    val batch = pdfQueue
                                    isBuildingPdf = true
                                    pdfCurrentPage = 0
                                    pdfTotalPages = batch.size
                                    pdfStatus = "Streaming ${batch.size} page(s) to PDF..."
                                    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                                    uiScope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            com.jyotipriyo.brahmastra.services.PrivacyToolsHelper.imagesToPdfStreaming(context, batch) { cur, tot ->
                                                mainHandler.post {
                                                    pdfCurrentPage = cur
                                                    pdfTotalPages = tot
                                                }
                                            }
                                        }
                                        isBuildingPdf = false
                                        res.onSuccess { (name, count) ->
                                            pdfQueue = emptyList()
                                            pdfStatus = "✓ Saved in Downloads: $name ($count pages)"
                                            Toast.makeText(context, "PDF saved ($count pages): $name", Toast.LENGTH_LONG).show()
                                        }.onFailure { err ->
                                            pdfStatus = "Error: ${err.message}"
                                        }
                                    }
                                }
                            },
                            enabled = !isBuildingPdf && pdfQueue.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                if (isBuildingPdf) "Building..." else "Create PDF",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                    if (isBuildingPdf && pdfTotalPages > 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (pdfCurrentPage.toFloat() / pdfTotalPages.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = theme.accent,
                            trackColor = theme.bg
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Streaming page $pdfCurrentPage / $pdfTotalPages...", color = theme.textSecondary, fontSize = 11.sp)
                    } else if (pdfStatus.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(pdfStatus, color = if (pdfStatus.startsWith("✓")) Color(0xFF22C55E) else theme.textSecondary, fontSize = 11.5.sp)
                    }
                }
            }
        }
        // Tool 2: Photo EXIF Stripper
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = theme.surface),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(theme.accentSoft),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Lock, contentDescription = null, tint = theme.accent) }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Photo EXIF Stripper", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Wipe hidden GPS location & camera info before sharing", color = theme.textSecondary, fontSize = 12.sp)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { exifPicker.launch("image/*") },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Select & Clean Photo", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        if (lastCleanPhotoUri != null) {
                            OutlinedButton(
                                onClick = {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/jpeg"
                                        putExtra(Intent.EXTRA_STREAM, lastCleanPhotoUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Share Clean Photo"))
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                            ) {
                                Text("Share", color = theme.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    if (exifStatus.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(exifStatus, color = if (exifStatus.startsWith("âœ“")) Color(0xFF22C55E) else theme.textSecondary, fontSize = 11.5.sp)
                    }
                }
            }
        }

        // Tool 3: Auto-Clear Clipboard
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = theme.surface),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(theme.accentSoft),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Refresh, contentDescription = null, tint = theme.accent) }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Clear Clipboard", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Wipe copied OTPs & passwords immediately or in 30s", color = theme.textSecondary, fontSize = 12.sp)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                clipCountdown = 0
                                com.jyotipriyo.brahmastra.services.PrivacyToolsHelper.wipeClipboard(context)
                                Toast.makeText(context, "Clipboard wiped now!", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Wipe Now", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { clipCountdown = 30 },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                        ) {
                            Text(
                                if (clipCountdown > 0) "Wiping in ${clipCountdown}s" else "Auto-Wipe 30s",
                                color = theme.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Tool 4: Privacy Screen Shade (Anti-Shoulder-Surfing Filter)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = theme.surface),
                border = BorderStroke(1.dp, if (shadeOn) theme.accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(theme.accentSoft),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Warning, contentDescription = null, tint = theme.accent) }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Privacy Screen Shade", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Anti-shoulder-surfing dark filter across all apps", color = theme.textSecondary, fontSize = 12.sp)
                        }
                        Switch(
                            checked = shadeOn,
                            onCheckedChange = { enable ->
                                val ok = com.jyotipriyo.brahmastra.services.PrivacyShadeOverlay.setShade(context, enable, shadeLevel)
                                if (ok) {
                                    shadeOn = enable
                                } else {
                                    Toast.makeText(context, "Allow Overlay permission first", Toast.LENGTH_SHORT).show()
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                                }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                        )
                    }
                    AnimatedVisibility(visible = shadeOn) {
                        Column(modifier = Modifier.padding(top = 8.dp)) {
                            Text("Shade Darkness: ${(shadeLevel * 100).toInt()}%", color = theme.textSecondary, fontSize = 11.5.sp)
                            Slider(
                                value = shadeLevel,
                                onValueChange = {
                                    shadeLevel = it
                                    com.jyotipriyo.brahmastra.services.PrivacyShadeOverlay.setShade(context, true, it)
                                },
                                valueRange = 0.25f..0.80f,
                                colors = SliderDefaults.colors(thumbColor = theme.accent, activeTrackColor = theme.accent)
                            )
                        }
                    }
                }
            }
        }

        // Tool 5: 1-Tap Cache Cleaner & Storage Manager
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = theme.surface),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(theme.accentSoft),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Delete, contentDescription = null, tint = theme.accent) }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("1-Tap Cache & Junk Cleaner", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Clear local cache & open Android storage cleaner", color = theme.textSecondary, fontSize = 12.sp)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val freedKb = com.jyotipriyo.brahmastra.services.PrivacyToolsHelper.clearAppCacheKb(context)
                                Toast.makeText(context, "Cleared $freedKb KB local cache", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Clear Cache", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                try {
                                    context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                                } catch (_: Exception) {
                                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                        ) {
                            Text("System Storage", color = theme.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Tool 6: Study Pomodoro Timer
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = theme.surface),
                border = BorderStroke(1.dp, if (pomoRunning) theme.accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(theme.accentSoft),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = theme.accent) }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Study Pomodoro Timer", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Distraction-free deep focus countdown", color = theme.textSecondary, fontSize = 12.sp)
                        }
                        val mins = pomoSecondsLeft / 60
                        val secs = pomoSecondsLeft % 60
                        Text(
                            "%02d:%02d".format(mins, secs),
                            color = theme.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(25 to "25m Focus", 50 to "50m Deep", 5 to "5m Break").forEach { (minsOpt, lbl) ->
                            val selected = pomoDurationMin == minsOpt
                            OutlinedButton(
                                onClick = {
                                    pomoRunning = false
                                    pomoDurationMin = minsOpt
                                    pomoSecondsLeft = minsOpt * 60
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) theme.accent else theme.textSecondary.copy(alpha = 0.3f))
                            ) {
                                Text(lbl, color = if (selected) theme.accent else theme.textSecondary, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { pomoRunning = !pomoRunning },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (pomoRunning) "Pause" else "Start Focus", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                pomoRunning = false
                                pomoSecondsLeft = pomoDurationMin * 60
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f))
                        ) {
                            Text("Reset", color = theme.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}


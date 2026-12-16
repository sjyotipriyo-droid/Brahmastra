package com.jyotipriyo.brahmastra

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jyotipriyo.brahmastra.core.BrahmastraPrefs
import com.jyotipriyo.brahmastra.core.WorkingMode
import com.jyotipriyo.brahmastra.ui.theme.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = BrahmastraPrefs(this)
        setContent {
            BrahmastraTheme {
                var showSplash by remember { mutableStateOf(true) }
                if (showSplash) {
                    BrahmastraSplashScreen(onFinished = { showSplash = false })
                } else {
                    BrahmastraDashboard(prefs)
                }
            }
        }
    }
}

@Composable
fun BrahmastraSplashScreen(onFinished: () -> Unit) {
    var startAnim by remember { mutableStateOf(false) }

    val rotation by animateFloatAsState(
        targetValue = if (startAnim) 360f else 0f,
        animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "chakra_spin"
    )
    val textAlpha by animateFloatAsState(
        targetValue = if (startAnim) 1f else 0f,
        animationSpec = tween(durationMillis = 800, delayMillis = 250),
        label = "title_fade"
    )

    LaunchedEffect(Unit) {
        startAnim = true
        delay(1250)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(modifier = Modifier.size(130.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                rotate(degrees = rotation, pivot = center) {
                    drawCircle(
                        color = AgniGold,
                        radius = size.minDimension * 0.44f,
                        style = Stroke(width = 7f)
                    )
                    drawCircle(
                        color = CyberCyan,
                        radius = size.minDimension * 0.30f,
                        style = Stroke(width = 3.5f)
                    )
                    for (angle in listOf(0f, 90f, 180f, 270f)) {
                        rotate(degrees = angle, pivot = center) {
                            val blade = Path().apply {
                                moveTo(center.x, center.y - size.minDimension * 0.50f)
                                lineTo(center.x + 10f, center.y - size.minDimension * 0.28f)
                                lineTo(center.x - 10f, center.y - size.minDimension * 0.28f)
                                close()
                            }
                            drawPath(blade, color = AgniGoldLight)
                        }
                    }
                }
                drawCircle(color = AgniGoldLight, radius = 14f, center = center)
                drawCircle(color = ObsidianBg, radius = 6f, center = center)
            }

            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "BRAHMASTRA",
                color = AgniGold,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 5.sp,
                modifier = Modifier.alpha(textAlpha)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "100% OFFLINE PRIVACY & FOCUS SUITE",
                color = TextMuted,
                fontSize = 11.sp,
                letterSpacing = 2.sp,
                modifier = Modifier.alpha(textAlpha)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrahmastraDashboard(prefs: BrahmastraPrefs) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        Pair("Modes", Icons.Default.Home),
        Pair("Auto-Reply", Icons.Default.Chat),
        Pair("Shield", Icons.Default.Shield),
        Pair("Tools", Icons.Default.Build)
    )

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "BRAHMASTRA",
                            color = AgniGold,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp,
                            fontSize = 18.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ShieldEmerald.copy(alpha = 0.15f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("OFFLINE", color = ShieldEmerald, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ObsidianBg)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = SurfaceCard) {
                tabs.forEachIndexed { index, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AgniGold,
                            selectedTextColor = AgniGold,
                            unselectedIconColor = TextMuted,
                            unselectedTextColor = TextMuted,
                            indicatorColor = AgniGold.copy(alpha = 0.15f)
                        )
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            when (selectedTab) {
                0 -> ModesTab(prefs)
                1 -> AutoReplyTab(prefs)
                2 -> ShieldTab(prefs)
                3 -> ToolsTab()
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun ModesTab(prefs: BrahmastraPrefs) {
    val context = LocalContext.current
    var activeMode by remember { mutableStateOf(prefs.activeMode) }
    var floatingOn by remember { mutableStateOf(prefs.floatingToggleEnabled) }

    SectionTitle("Multi-Working Modes")
    val modeItems = listOf(
        Triple(WorkingMode.NORMAL, "Normal", Icons.Default.PowerSettingsNew),
        Triple(WorkingMode.STUDY, "Study Mode", Icons.Default.MenuBook),
        Triple(WorkingMode.GAMING, "Gaming (2x Tap Lock)", Icons.Default.SportsEsports),
        Triple(WorkingMode.SLEEP, "Sleep (Net Block + Calls)", Icons.Default.Bedtime),
        Triple(WorkingMode.BATTERY, "Battery Saver", Icons.Default.BatteryChargingFull)
    )

    modeItems.forEach { (mode, desc, icon) ->
        val selected = activeMode == mode
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (selected) AgniGold.copy(alpha = 0.15f) else SurfaceCard)
                .border(
                    width = 1.dp,
                    color = if (selected) AgniGold else Color.Transparent,
                    shape = RoundedCornerShape(14.dp)
                )
                .clickable {
                    activeMode = mode
                    prefs.activeMode = mode
                }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = if (selected) AgniGold else TextMuted)
            Spacer(modifier = Modifier.width(12.dp))
            Text(desc, color = TextPrimary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (selected) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = AgniGold)
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))
    FeatureToggleCard(
        title = "Floating Quick Toggle",
        subtitle = "Screen overlay with mode switcher & OTP tray",
        checked = floatingOn,
        onCheckedChange = {
            floatingOn = it
            prefs.floatingToggleEnabled = it
        }
    )

    Spacer(modifier = Modifier.height(14.dp))
    SectionTitle("Required Offline Permissions")
    OutlinedButton(
        onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = CyberCyan)
    ) {
        Text("1. Grant Notification Access (Auto-Reply & OTP)")
    }
    Spacer(modifier = Modifier.height(8.dp))
    OutlinedButton(
        onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) },
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = CyberCyan)
    ) {
        Text("2. Grant Overlay Permission (Floating Toggle)")
    }
}

@Composable
fun AutoReplyTab(prefs: BrahmastraPrefs) {
    var enabled by remember { mutableStateOf(prefs.autoReplyEnabled) }
    var unknownOnly by remember { mutableStateOf(prefs.unknownOnly) }
    var delaySec by remember { mutableFloatStateOf(prefs.humanDelaySec.toFloat()) }
    var greeting by remember { mutableStateOf(prefs.greetingMessage) }

    SectionTitle("WhatsApp Offline Auto-Reply")
    FeatureToggleCard(
        title = "Enable Auto-Reply Bot",
        subtitle = "Zero-ban Direct Reply API with 24h cooldown",
        checked = enabled,
        onCheckedChange = {
            enabled = it
            prefs.autoReplyEnabled = it
        }
    )
    FeatureToggleCard(
        title = "Unknown Numbers Only",
        subtitle = "Detects unsaved numbers offline without Contacts access",
        checked = unknownOnly,
        onCheckedChange = {
            unknownOnly = it
            prefs.unknownOnly = it
        }
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text("Human-Like Reply Delay: ${delaySec.toInt()}s", color = TextPrimary, fontWeight = FontWeight.SemiBold)
            Slider(
                value = delaySec,
                onValueChange = {
                    delaySec = it
                    prefs.humanDelaySec = it.toInt()
                },
                valueRange = 2f..10f,
                steps = 7,
                colors = SliderDefaults.colors(thumbColor = AgniGold, activeTrackColor = AgniGold)
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = greeting,
                onValueChange = {
                    greeting = it
                    prefs.greetingMessage = it
                },
                label = { Text("Auto-Reply Greeting Message") },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun ShieldTab(prefs: BrahmastraPrefs) {
    var phishing by remember { mutableStateOf(prefs.phishingGuardEnabled) }
    var smartOtp by remember { mutableStateOf(prefs.smartOtpEnabled) }
    var lockOtp by remember { mutableStateOf(prefs.lockScreenOtpEnabled) }
    var antiDelete by remember { mutableStateOf(prefs.antiDeleteEnabled) }
    var vipBypass by remember { mutableStateOf(prefs.vipBypassEnabled) }
    var vipList by remember { mutableStateOf(prefs.vipContactsRaw) }

    SectionTitle("Cybersecurity & Smart OTP")
    FeatureToggleCard(
        title = "Offline Phishing Link Guard",
        subtitle = "Warns on suspicious URLs & scam patterns locally",
        checked = phishing,
        onCheckedChange = { phishing = it; prefs.phishingGuardEnabled = it }
    )
    FeatureToggleCard(
        title = "Smart Multi-OTP Buffer (2s Delay)",
        subtitle = "Auto-copies 1 OTP; stacks 2+ OTPs with Aadhaar/Bank tags",
        checked = smartOtp,
        onCheckedChange = { smartOtp = it; prefs.smartOtpEnabled = it }
    )
    FeatureToggleCard(
        title = "Lock-Screen AMOLED OTP Stack",
        subtitle = "Shows animated OTP stack on black screen without unlocking",
        checked = lockOtp,
        onCheckedChange = { lockOtp = it; prefs.lockScreenOtpEnabled = it }
    )
    FeatureToggleCard(
        title = "Local Anti-Delete Vault",
        subtitle = "Saves normal chat notifications locally for 7 days",
        checked = antiDelete,
        onCheckedChange = { antiDelete = it; prefs.antiDeleteEnabled = it }
    )
    FeatureToggleCard(
        title = "VIP Vibrate Bypass",
        subtitle = "Vibrates even on Mute for selected family contacts",
        checked = vipBypass,
        onCheckedChange = { vipBypass = it; prefs.vipBypassEnabled = it }
    )

    OutlinedTextField(
        value = vipList,
        onValueChange = { vipList = it; prefs.vipContactsRaw = it },
        label = { Text("VIP Names (comma separated)") },
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
    )
}

@Composable
fun ToolsTab() {
    SectionTitle("System & Student Offline Tools")
    ToolActionCard(
        title = "1-Tap All Apps Cache Cleaner",
        subtitle = "Uses Accessibility Service to clear cache without root",
        icon = Icons.Default.CleaningServices,
        buttonText = "Clean Cache"
    ) {}
    ToolActionCard(
        title = "Image to PDF Converter",
        subtitle = "Convert book photos/gallery images to PDF offline",
        icon = Icons.Default.PictureAsPdf,
        buttonText = "Create PDF"
    ) {}
    ToolActionCard(
        title = "PDF Page Extractor",
        subtitle = "Extract selected pages as new PDF or JPG images",
        icon = Icons.Default.PictureAsPdf,
        buttonText = "Extract Pages"
    ) {}
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        color = AgniGoldLight,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 10.dp, bottom = 8.dp)
    )
}

@Composable
fun FeatureToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceCard)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(modifier = Modifier.height(2.dp))
            Text(subtitle, color = TextMuted, fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = AgniGold)
        )
    }
}

@Composable
fun ToolActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    buttonText: String,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(AgniGold.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = AgniGold)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(subtitle, color = TextMuted, fontSize = 12.sp)
            }
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(containerColor = AgniGold, contentColor = ObsidianBg),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(buttonText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

package com.jyotipriyo.brahmastra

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                prefs.edit().putString("app_theme", newTheme.name).apply()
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
                    modifier = Modifier.fillMaxSize()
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
                text = "100% OFFLINE PRIVACY & FOCUS SUITE",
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

    Scaffold(
        containerColor = theme.bg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = theme.bg,
                    titleContentColor = theme.textPrimary
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_brahmastra_logo),
                            contentDescription = null,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("Brahmastra", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("Zero-Internet Engine", fontSize = 11.sp, color = theme.accent)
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
                    Triple("Auto-Reply", Icons.Default.Send, 1),
                    Triple("Shield", Icons.Default.Lock, 2),
                    Triple("Tools", Icons.Default.Build, 3)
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
                1 -> AutoReplyTab(theme)
                2 -> ShieldTab(theme)
                3 -> ToolsTab(theme)
            }
        }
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
fun HomeTab(theme: AppThemePreset) {
    val context = LocalContext.current
    var activeMode by remember { mutableStateOf("Normal") }
    var floatingEnabled by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        // Zero-Internet Trust Badge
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
                        Text("100% Offline Verified", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Zero INTERNET permission • 0 Bytes sent", color = theme.textSecondary, fontSize = 12.sp)
                    }
                }
            }
        }

        // Working Modes
        item {
            Text("Working Modes", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(modifier = Modifier.height(8.dp))
            val modes = listOf("Normal", "Study Mode", "Gaming Mode", "Sleep Mode")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                modes.chunked(2).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        rowItems.forEach { mode ->
                            val selected = activeMode == mode
                            Card(
                                modifier = Modifier.weight(1f).clickable { activeMode = mode },
                                colors = CardDefaults.cardColors(containerColor = if (selected) theme.accentSoft else theme.surface),
                                border = BorderStroke(1.dp, if (selected) theme.accent else Color.White.copy(alpha = 0.08f)),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Box(modifier = Modifier.padding(16.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        mode,
                                        color = if (selected) theme.accent else theme.textPrimary,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Quick Toggle Preview Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = theme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Edge-Docked Floating Toggle", color = theme.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Snaps to screen edge • Separate Portrait & Landscape positions", color = theme.textSecondary, fontSize = 12.sp)
                    }
                    Switch(
                        checked = floatingEnabled,
                        onCheckedChange = {
                            floatingEnabled = it
                            Toast.makeText(context, "Floating Engine will be wired in Step 2", Toast.LENGTH_SHORT).show()
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                    )
                }
            }
        }

        // Permissions Section
        item {
            Text("Required Offline Permissions", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(modifier = Modifier.height(8.dp))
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
            Button(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:"))
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = theme.surface, contentColor = theme.textPrimary),
                border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("2. Grant Overlay Permission (Floating Toggle)", modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

@Composable
fun AutoReplyTab(theme: AppThemePreset) {
    var autoReplyOn by remember { mutableStateOf(false) }
    var replyText by remember { mutableStateOf("I am currently in Focus Mode. Will get back to you soon.") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = theme.surface), shape = RoundedCornerShape(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Offline Auto-Reply", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Humanized 2s–10s delay", color = theme.textSecondary, fontSize = 12.sp)
                    }
                    Switch(
                        checked = autoReplyOn,
                        onCheckedChange = { autoReplyOn = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                    )
                }
            }
        }
        item {
            OutlinedTextField(
                value = replyText,
                onValueChange = { replyText = it },
                label = { Text("Auto-Reply Message", color = theme.textSecondary) },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = theme.accent,
                    unfocusedBorderColor = theme.textSecondary.copy(alpha = 0.4f),
                    focusedTextColor = theme.textPrimary,
                    unfocusedTextColor = theme.textPrimary
                ),
                minLines = 3
            )
        }
    }
}

@Composable
fun ShieldTab(theme: AppThemePreset) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("brahmastra_prefs", Context.MODE_PRIVATE) }

    var phishingGuard by remember { mutableStateOf(true) }
    var vipBypassOn by remember { mutableStateOf(prefs.getBoolean("vip_bypass_on", false)) }
    var vipContacts by remember {
        val saved = prefs.getStringSet("vip_contacts_set", emptySet())?.toList() ?: emptyList()
        mutableStateOf(saved)
    }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickContact()
    ) { contactUri: Uri? ->
        if (contactUri != null) {
            val cursor = context.contentResolver.query(contactUri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val nameIdx = it.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
                    val idIdx = it.getColumnIndex(ContactsContract.Contacts._ID)
                    val name = if (nameIdx >= 0) it.getString(nameIdx) else "Unknown"
                    val contactId = if (idIdx >= 0) it.getString(idIdx) else null
                    var number = ""

                    if (contactId != null) {
                        val phoneCursor = context.contentResolver.query(
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            null,
                            " = ?",
                            arrayOf(contactId),
                            null
                        )
                        phoneCursor?.use { pc ->
                            if (pc.moveToFirst()) {
                                val numIdx = pc.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                                if (numIdx >= 0) number = pc.getString(numIdx)
                            }
                        }
                    }

                    val entry = if (number.isNotBlank()) " ()" else name
                    if (!vipContacts.contains(entry)) {
                        val updated = vipContacts + entry
                        vipContacts = updated
                        prefs.edit().putStringSet("vip_contacts_set", updated.toSet()).apply()
                    }
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            contactPickerLauncher.launch(null)
        } else {
            Toast.makeText(context, "Contacts permission needed to pick VIPs", Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = theme.surface), shape = RoundedCornerShape(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Offline Phishing Link Guard", color = theme.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Flags suspicious shortened & scam URLs", color = theme.textSecondary, fontSize = 12.sp)
                    }
                    Switch(
                        checked = phishingGuard,
                        onCheckedChange = { phishingGuard = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = theme.bg, checkedTrackColor = theme.accent)
                    )
                }
            }
        }

        // Smart VIP Vibrate Bypass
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
                                        contactPickerLauncher.launch(null)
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
                                Text("Add Contact from Phone", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ToolsTab(theme: AppThemePreset) {
    val context = LocalContext.current
    val tools = listOf(
        Triple("Offline PDF Toolkit", "Image to PDF & Page Extractor", Icons.Default.Edit),
        Triple("1-Tap Cache Cleaner", "Quickly free up app junk storage", Icons.Default.Delete),
        Triple("Photo EXIF Stripper", "Remove GPS & device info before sharing", Icons.Default.Lock),
        Triple("Auto-Clear Clipboard", "Wipe copied OTP/passwords after 30s", Icons.Default.Refresh),
        Triple("Privacy Screen Shade", "Anti-shoulder-surfing dark filter", Icons.Default.Warning),
        Triple("Study Pomodoro Timer", "25-min deep focus lock overlay", Icons.Default.PlayArrow)
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(tools.size) { idx ->
            val (title, desc, icon) = tools[idx]
            Card(
                modifier = Modifier.fillMaxWidth().clickable {
                    Toast.makeText(context, " — Coming in Step 3", Toast.LENGTH_SHORT).show()
                },
                colors = CardDefaults.cardColors(containerColor = theme.surface),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(theme.accentSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = theme.accent)
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, color = theme.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(desc, color = theme.textSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

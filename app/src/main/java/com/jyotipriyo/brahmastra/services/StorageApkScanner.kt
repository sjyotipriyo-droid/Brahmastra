package com.jyotipriyo.brahmastra.services

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

data class ApkFileThreat(
    val fileName: String,
    val filePath: String,
    val folderLabel: String,
    val sizeKb: Long,
    val appLabel: String,
    val packageName: String,
    val threatCategory: String,
    val riskScore: Int,
    val apkSha256: String,
    val behaviors: List<String>
)

data class StorageApkScanResult(
    val totalApksFound: Int,
    val threats: List<ApkFileThreat>
)

object StorageApkScanner {

    private const val MAX_APK_FILES = 150
    private const val MAX_DEX_BYTES = 6 * 1024 * 1024

    fun scanStorageApks(
        context: Context,
        onProgress: ((scanned: Int, total: Int, fileName: String) -> Unit)? = null
    ): StorageApkScanResult {
        val root = Environment.getExternalStorageDirectory()
        val scanDirs = listOf(
            "Downloads" to File(root, "Download"),
            "Documents" to File(root, "Documents"),
            "WhatsApp Docs" to File(root, "WhatsApp/Media/WhatsApp Documents"),
            "WhatsApp Docs" to File(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"),
            "WA Business" to File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Documents"),
            "Telegram Docs" to File(root, "Telegram/Telegram Documents"),
            "Telegram Docs" to File(root, "Android/data/org.telegram.messenger/files/Telegram/Telegram Documents")
        )

        val apkItems = mutableListOf<Pair<String, File>>()
        val seenPaths = mutableSetOf<String>()

        for ((label, dir) in scanDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            collectApks(dir, label, depth = 0, maxDepth = 3, seenPaths = seenPaths, out = apkItems)
            if (apkItems.size >= MAX_APK_FILES) break
        }

        val rules = ThreatIntelManager.getRules(context)
        val threats = mutableListOf<ApkFileThreat>()
        val total = apkItems.size

        apkItems.forEachIndexed { idx, (folderLabel, file) ->
            onProgress?.invoke(idx + 1, total, file.name)
            analyzeApkFile(context, file, folderLabel, rules)?.let { threats.add(it) }
        }

        return StorageApkScanResult(
            totalApksFound = total,
            threats = threats.sortedByDescending { it.riskScore }
        )
    }

    fun deleteApkFile(path: String): Boolean {
        return try {
            val file = File(path).canonicalFile
            val extRoot = Environment.getExternalStorageDirectory().canonicalPath
            if (!file.path.startsWith(extRoot) || !file.name.lowercase().endsWith(".apk")) return false
            file.exists() && file.delete()
        } catch (_: Exception) {
            false
        }
    }

    private fun collectApks(
        dir: File,
        label: String,
        depth: Int,
        maxDepth: Int,
        seenPaths: MutableSet<String>,
        out: MutableList<Pair<String, File>>
    ) {
        if (depth > maxDepth || out.size >= MAX_APK_FILES) return
        val children = try { dir.listFiles() } catch (_: Exception) { null } ?: return
        for (child in children) {
            if (out.size >= MAX_APK_FILES) break
            if (child.isDirectory) {
                collectApks(child, label, depth + 1, maxDepth, seenPaths, out)
            } else if (child.isFile && child.name.lowercase().endsWith(".apk")) {
                val p = child.absolutePath
                if (seenPaths.add(p)) {
                    out.add(label to child)
                }
            }
        }
    }

    private fun analyzeApkFile(
        context: Context,
        file: File,
        folderLabel: String,
        rules: ThreatRules
    ): ApkFileThreat? {
        val pm = context.packageManager
        val pkgInfo: PackageInfo? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_PERMISSIONS)
            }
        } catch (_: Exception) {
            null
        }

        val sha256 = computeSha256(file)
        val sizeKb = (file.length() / 1024L).coerceAtLeast(1L)
        val pkgName = pkgInfo?.packageName ?: "Unparsed / Obfuscated APK"
        val appLabel = try {
            val ai = pkgInfo?.applicationInfo
            if (ai != null) {
                ai.sourceDir = file.absolutePath
                ai.publicSourceDir = file.absolutePath
                pm.getApplicationLabel(ai).toString().trim().ifBlank { file.name }
            } else file.name
        } catch (_: Exception) {
            file.name
        }

        if (sha256.isNotEmpty() && sha256 in rules.maliciousHashes) {
            return ApkFileThreat(
                fileName = file.name,
                filePath = file.absolutePath,
                folderLabel = folderLabel,
                sizeKb = sizeKb,
                appLabel = appLabel,
                packageName = pkgName,
                threatCategory = "🚨 Confirmed Malware (Hash Match)",
                riskScore = 100,
                apkSha256 = sha256,
                behaviors = listOf("SHA-256 matches MalwareBazaar / Threat DB!")
            )
        }

        val perms = pkgInfo?.requestedPermissions?.toSet() ?: emptySet()
        val hasInternet = "android.permission.INTERNET" in perms
        val hasAccessibility = "android.permission.BIND_ACCESSIBILITY_SERVICE" in perms
        val hasReadSms = "android.permission.READ_SMS" in perms || "android.permission.RECEIVE_SMS" in perms
        val hasSendSms = "android.permission.SEND_SMS" in perms
        val hasOverlay = "android.permission.SYSTEM_ALERT_WINDOW" in perms
        val hasInstallPkgs = "android.permission.REQUEST_INSTALL_PACKAGES" in perms
        val hasMic = "android.permission.RECORD_AUDIO" in perms
        val hasCamera = "android.permission.CAMERA" in perms
        val hasLocation = "android.permission.ACCESS_FINE_LOCATION" in perms || "android.permission.ACCESS_BACKGROUND_LOCATION" in perms
        val hasBoot = "android.permission.RECEIVE_BOOT_COMPLETED" in perms

        var score = if (folderLabel.contains("WhatsApp") || folderLabel.contains("Telegram")) 25 else 15
        val behaviors = mutableListOf<String>()
        behaviors.add("Unverified APK found in $folderLabel ($sizeKb KB)")

        if (pkgInfo == null) {
            score += 30
            behaviors.add("Malformed/obfuscated APK header — common dropper evasion technique")
        }
        if (hasAccessibility && hasInternet) {
            score += 40
            behaviors.add("Requests Accessibility + Internet (KillerRAT / CraxsRAT vector)")
        }
        if (hasReadSms && hasInternet) {
            score += 30
            behaviors.add("Requests SMS/OTP reading + Internet access")
        }
        if (hasSendSms) {
            score += 20
            behaviors.add("Can send SMS silently in background")
        }
        if (hasInstallPkgs) {
            score += 20
            behaviors.add("Can drop & install secondary hidden APKs")
        }
        if (hasOverlay && hasInternet) {
            score += 15
            behaviors.add("Can draw fake login overlays over banking/UPI apps")
        }
        if (hasMic && hasCamera && hasLocation && hasInternet) {
            score += 25
            behaviors.add("Full Surveillance Combo: Mic + Camera + GPS + Internet")
        }
        if (hasBoot && (hasAccessibility || hasReadSms)) {
            score += 10
            behaviors.add("Auto-starts silently after phone reboot")
        }

        val dexHits = scanDexSafe(file)
        if ("DYNAMIC_DEX" in dexHits) {
            score += 20
            behaviors.add("DEX Code: Uses InMemory/DexClassLoader (hidden runtime payload)")
        }
        if ("SHELL_EXEC" in dexHits) {
            score += 18
            behaviors.add("DEX Code: Contains shell execution (Runtime.exec / /system/bin/sh)")
        }
        if ("SCREEN_CAPTURE" in dexHits && hasInternet) {
            score += 22
            behaviors.add("DEX Code: Uses MediaProjection screen-recording API")
        }
        if ("AUTO_CLICK" in dexHits && hasAccessibility) {
            score += 25
            behaviors.add("DEX Code: Uses Accessibility performGlobalAction (auto-click RAT)")
        }

        if (score < 35) return null

        val category = when {
            hasAccessibility && hasInternet -> "RAT / Remote Access Trojan APK"
            hasReadSms && hasInternet -> "OTP & Banking Stealer APK"
            hasMic && hasCamera && hasLocation -> "Spyware / Stalkerware APK"
            hasInstallPkgs -> "Hidden APK Dropper"
            else -> "Suspicious Sideload APK"
        }

        return ApkFileThreat(
            fileName = file.name,
            filePath = file.absolutePath,
            folderLabel = folderLabel,
            sizeKb = sizeKb,
            appLabel = appLabel,
            packageName = pkgName,
            threatCategory = category,
            riskScore = score.coerceAtMost(100),
            apkSha256 = sha256,
            behaviors = behaviors
        )
    }

    private fun scanDexSafe(file: File): Set<String> {
        val hits = mutableSetOf<String>()
        val indicators = mapOf(
            "DYNAMIC_DEX" to listOf("InMemoryDexClassLoader", "Ldalvik/system/DexClassLoader;"),
            "SHELL_EXEC" to listOf("Ljava/lang/Runtime;->exec", "/system/bin/sh"),
            "SCREEN_CAPTURE" to listOf("MediaProjectionManager", "createVirtualDisplay"),
            "AUTO_CLICK" to listOf("performGlobalAction")
        )
        try {
            ZipFile(file).use { zip ->
                val dexEntries = zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(".dex") && !it.name.contains("/") }
                    .take(3)
                    .toList()
                val buf = ByteArray(64 * 1024)
                for (entry in dexEntries) {
                    zip.getInputStream(entry).use { input ->
                        var totalRead = 0
                        var tail = ""
                        while (totalRead < MAX_DEX_BYTES) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            totalRead += n
                            val chunk = tail + String(buf, 0, n, Charsets.ISO_8859_1)
                            for ((tag, needles) in indicators) {
                                if (tag !in hits && needles.any { chunk.contains(it) }) hits.add(tag)
                            }
                            if (hits.size == indicators.size) return hits
                            tail = if (chunk.length > 96) chunk.takeLast(96) else chunk
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        return hits
    }

    private fun computeSha256(file: File): String {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = fis.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            ""
        }
    }
}

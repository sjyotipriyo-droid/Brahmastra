package com.jyotipriyo.brahmastra.services

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL

data class PinnedTrustEntry(
    val packageName: String,
    val certSha256: String,
    val apkSha256: String,
    val trustedAt: Long
)

data class ThreatRules(
    val version: Int,
    val updated: String,
    val badDomains: Set<String>,
    val scamKeywords: Set<String>,
    val maliciousHashes: Set<String>
)

object ThreatIntelManager {
    private const val PREFS_NAME = "brahmastra_threat_intel"
    private const val KEY_RULES_JSON = "cached_rules_json"
    private const val KEY_WHITELIST_JSON = "cert_pinned_whitelist_json"
    private const val KEY_LAST_SYNC = "last_rules_sync_ms"

    // Strict HTTPS raw feed from your repository (zero telemetry, read-only)
    private const val RULES_URL = "https://raw.githubusercontent.com/sjyotipriyo-droid/Brahmastra/main/threat_rules.json"
    private const val MAX_RULES_BYTES = 512 * 1024 // 512 KB hard cap against memory abuse

    private val defaultBadDomains = setOf(
        "bit.ly", "tinyurl", "ngrok", ".xyz", ".top", ".tk", ".ml",
        "free-gift", "cutt.ly", "rb.gy", "is.gd", ".gq", ".cf", ".icu"
    )

    private val defaultScamKeywords = setOf(
        "kyc", "account blocked", "urgent", "lottery", "verify pan",
        "apk", "reward", "aadhaar update", "pan suspended", "electricity bill"
    )

    fun getRules(context: Context): ThreatRules {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RULES_JSON, null)
        if (!raw.isNullOrBlank()) {
            parseRulesSafe(raw)?.let { return it }
        }
        return ThreatRules(
            version = 1,
            updated = "Built-in",
            badDomains = defaultBadDomains,
            scamKeywords = defaultScamKeywords,
            maliciousHashes = emptySet()
        )
    }

    fun getLastSyncTime(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_SYNC, 0L)

    fun syncRulesOnline(context: Context): Result<ThreatRules> {
        return try {
            val current = getRules(context)
            val url = URL(RULES_URL)
            if (!url.protocol.equals("https", ignoreCase = true)) {
                return Result.failure(SecurityException("Non-HTTPS feed rejected"))
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                useCaches = false
                instanceFollowRedirects = false // Prevent open-redirect downgrade
            }
            try {
                if (conn.responseCode != 200) {
                    return Result.failure(Exception("HTTP ${conn.responseCode} (Push threat_rules.json to GitHub first)"))
                }
                val bytes = BufferedInputStream(conn.inputStream).use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_RULES_BYTES) {
                            throw SecurityException("Threat feed exceeded 512KB safety cap")
                        }
                        out.write(buf, 0, read)
                    }
                    out.toString("UTF-8")
                }

                val parsed = parseRulesSafe(bytes)
                    ?: return Result.failure(Exception("Invalid threat rules format"))

                // Anti-downgrade protection
                if (parsed.version < current.version) {
                    return Result.failure(SecurityException("Downgrade blocked (v${parsed.version} < v${current.version})"))
                }

                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_RULES_JSON, bytes)
                    .putLong(KEY_LAST_SYNC, System.currentTimeMillis())
                    .apply()

                Result.success(parsed)
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseRulesSafe(raw: String): ThreatRules? {
        return try {
            val obj = JSONObject(raw)
            val version = obj.optInt("version", 1)
            val updated = obj.optString("updated", "Unknown").take(32)
            val domains = jsonArrayToSafeSet(obj.optJSONArray("badDomains"), maxItems = 500, maxLen = 80)
            val keywords = jsonArrayToSafeSet(obj.optJSONArray("scamKeywords"), maxItems = 300, maxLen = 60)
            val hashes = jsonArrayToSafeSet(obj.optJSONArray("maliciousHashes"), maxItems = 2000, maxLen = 64)
                .filter { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
                .toSet()

            ThreatRules(
                version = version,
                updated = updated,
                badDomains = if (domains.isEmpty()) defaultBadDomains else domains,
                scamKeywords = if (keywords.isEmpty()) defaultScamKeywords else keywords,
                maliciousHashes = hashes
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun jsonArrayToSafeSet(arr: JSONArray?, maxItems: Int, maxLen: Int): Set<String> {
        if (arr == null) return emptySet()
        val out = mutableSetOf<String>()
        val limit = minOf(arr.length(), maxItems)
        for (i in 0 until limit) {
            val s = arr.optString(i, "").trim().lowercase()
            if (s.isNotEmpty() && s.length <= maxLen) out.add(s)
        }
        return out
    }

    // --- Cryptographic SHA-256 Certificate-Pinned Whitelist ---

    fun getWhitelist(context: Context): Map<String, PinnedTrustEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_WHITELIST_JSON, null) ?: return emptyMap()
        val map = mutableMapOf<String, PinnedTrustEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val pkg = o.optString("pkg", "")
                val cert = o.optString("cert", "")
                val apk = o.optString("apk", "")
                val ts = o.optLong("ts", 0L)
                if (pkg.isNotEmpty() && cert.length == 64) {
                    map[pkg] = PinnedTrustEntry(pkg, cert, apk, ts)
                }
            }
        } catch (_: Exception) {}
        return map
    }

    fun pinTrustedApp(context: Context, packageName: String, certSha256: String, apkSha256: String) {
        if (certSha256.length != 64) return
        val current = getWhitelist(context).toMutableMap()
        current[packageName] = PinnedTrustEntry(packageName, certSha256, apkSha256, System.currentTimeMillis())
        saveWhitelist(context, current)
    }

    fun removePinnedApp(context: Context, packageName: String) {
        val current = getWhitelist(context).toMutableMap()
        current.remove(packageName)
        saveWhitelist(context, current)
    }

    private fun saveWhitelist(context: Context, map: Map<String, PinnedTrustEntry>) {
        val arr = JSONArray()
        map.values.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("pkg", e.packageName)
                    put("cert", e.certSha256)
                    put("apk", e.apkSha256)
                    put("ts", e.trustedAt)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_WHITELIST_JSON, arr.toString()).apply()
    }
}

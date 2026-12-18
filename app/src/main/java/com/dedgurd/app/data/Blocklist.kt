package com.dedgurd.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * قائمة الإعلانات والتتبع. تنحفظ كهاشات مرتبة (8 بايت لكل نطاق) حتى حتى القوائم الكبيرة
 * (مئات الآلاف من النطاقات) تاخذ ذاكرة قليلة والبحث يكون لحظي.
 */
object Blocklist {
    data class Level(val name: String, val desc: String, val urls: List<String>)

    val levels = listOf(
        Level("أساسي", "قائمة صغيرة مدمجة بالتطبيق", emptyList()),
        Level("متوازن", "StevenBlack: إعلانات ومتتبعين بدون ما يخرب مواقع", listOf("https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts")),
        Level("قوي", "HaGeZi Normal: تغطية أوسع مع أخطاء قليلة جداً", listOf("https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/multi.txt")),
        Level("قوي جداً", "HaGeZi Pro: يحظر أغلب المتتبعين والإعلانات", listOf("https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/pro.txt")),
        Level("أقصى", "HaGeZi Pro++: صارم، ممكن يحتاج سماح لبعض المواقع", listOf("https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/pro.plus.txt"))
    )

    @Volatile private var hashes = LongArray(0)
    private lateinit var file: File
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count
    private val _updated = MutableStateFlow(0L)
    val updated: StateFlow<Long> = _updated

    private val builtin = listOf(
        "doubleclick.net", "googleadservices.com", "googlesyndication.com", "adservice.google.com",
        "app-measurement.com", "admob.com", "adcolony.com", "applovin.com", "applvn.com", "unityads.unity3d.com",
        "inmobi.com", "vungle.com", "chartboost.com", "startappservice.com", "ironsrc.com", "supersonicads.com",
        "adjust.com", "appsflyer.com", "flurry.com", "an.facebook.com", "ads.tiktok.com", "analytics.tiktok.com",
        "taboola.com", "outbrain.com", "criteo.com", "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net",
        "adnxs.com", "amazon-adsystem.com", "scorecardresearch.com", "moatads.com", "mopub.com", "tapjoy.com",
        "adsrvr.org", "smaato.net", "fyber.com", "mintegral.com", "rayjump.com", "pangle.io", "pangleglobal.com",
        "byteoversea.com", "yandexadexchange.net", "mc.yandex.ru", "data.mistat.xiaomi.com", "tracking.miui.com"
    )

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "hosts.txt")
        reload()
    }

    fun reload() {
        val set = HashSet<Long>(builtin.size * 2)
        builtin.forEach { set += Hash.fnv(it) }
        if (file.exists() && Prefs.blockLevel > 0) {
            runCatching { file.forEachLine { parseLine(it)?.let { d -> set += Hash.fnv(d) } } }
                .onFailure { Crash.error("blocklist-read", it) }
            _updated.value = file.lastModified()
        }
        hashes = set.toLongArray().also { it.sort() }
        _count.value = hashes.size
    }

    private fun parseLine(raw: String): String? {
        val line = raw.substringBefore('#').trim()
        if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return null
        val parts = line.split(Regex("\\s+"))
        val host = when {
            parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::") -> parts[1]
            line.startsWith("||") -> line.removePrefix("||").substringBefore('^')
            parts.size == 1 -> line
            else -> return null
        }.lowercase().removePrefix("*.").trimEnd('.')
        if (host == "localhost" || host == "0.0.0.0" || host.endsWith(".localdomain") || '.' !in host) return null
        return host
    }

    fun contains(domain: String): Boolean = Hash.matches(domain, hashes)

    /** تنزيل القائمة حسب المستوى المختار. */
    suspend fun download(): Int = withContext(Dispatchers.IO) {
        val lvl = levels.getOrNull(Prefs.blockLevel) ?: levels[1]
        if (lvl.urls.isEmpty()) { file.delete(); reload(); return@withContext _count.value }
        val tmp = File(file.parentFile, "hosts.tmp")
        tmp.outputStream().use { out ->
            for (u in lvl.urls) {
                val conn = URL(u).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000; conn.readTimeout = 60000
                try {
                    if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                    conn.inputStream.use { it.copyTo(out) }
                    out.write('\n'.code)
                } finally { conn.disconnect() }
            }
        }
        if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
        reload()
        _count.value
    }
}

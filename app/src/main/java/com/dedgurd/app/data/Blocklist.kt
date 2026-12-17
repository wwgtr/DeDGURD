package com.dedgurd.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** قائمة نطاقات الإعلانات والتتبع. تتحمل من ملف hosts وتنحفظ محلياً. */
object Blocklist {
    @Volatile private var domains: HashSet<String> = HashSet()
    private lateinit var file: File
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count
    private val _updated = MutableStateFlow(0L)
    val updated: StateFlow<Long> = _updated

    // قائمة أساسية حتى يشتغل الحظر قبل أول تحديث
    private val builtin = listOf(
        "doubleclick.net", "googleadservices.com", "googlesyndication.com", "adservice.google.com",
        "pagead2.googlesyndication.com", "admob.com", "ads.google.com", "app-measurement.com",
        "adcolony.com", "applovin.com", "applvn.com", "unityads.unity3d.com", "ads.mopub.com",
        "inmobi.com", "vungle.com", "chartboost.com", "startappservice.com", "ironsrc.com",
        "supersonicads.com", "adjust.com", "appsflyer.com", "branch.io", "flurry.com",
        "crashlytics.com", "an.facebook.com", "graph.facebook.com.ads", "ads.tiktok.com",
        "analytics.tiktok.com", "ads-api.tiktok.com", "taboola.com", "outbrain.com",
        "criteo.com", "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net",
        "adnxs.com", "amazon-adsystem.com", "scorecardresearch.com", "moatads.com",
        "mopub.com", "tapjoy.com", "yandexadexchange.net", "mc.yandex.ru", "ads.yahoo.com",
        "adsrvr.org", "smaato.net", "fyber.com", "mintegral.com", "rayjump.com", "pangle.io",
        "pangolin-sdk-toutiao.com", "byteoversea.com", "mobads.baidu.com"
    )

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "hosts.txt")
        reload()
    }

    fun reload() {
        val set = HashSet<String>(builtin)
        if (file.exists()) {
            file.forEachLine { parseLine(it)?.let(set::add) }
            _updated.value = file.lastModified()
        }
        domains = set
        _count.value = set.size
    }

    private fun parseLine(raw: String): String? {
        val line = raw.substringBefore('#').trim()
        if (line.isEmpty()) return null
        val parts = line.split(Regex("\\s+"))
        val host = when {
            parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::") -> parts[1]
            parts.size == 1 && line.startsWith("||") -> line.removePrefix("||").substringBefore('^')
            parts.size == 1 && '.' in line -> line
            else -> return null
        }.lowercase().trimEnd('.')
        if (host == "localhost" || host == "0.0.0.0" || host.endsWith(".localdomain") || '.' !in host) return null
        return host
    }

    /** يرجع true إذا النطاق أو أي نطاق أب إله محظور. */
    fun isBlocked(domain: String): Boolean {
        val d = domain.lowercase().trimEnd('.')
        if (matches(d, Prefs.allowDomains())) return false
        if (matches(d, Prefs.customDomains())) return true
        if (!Prefs.adBlock) return false
        return matches(d, domains)
    }

    private fun matches(d: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        var cur = d
        while (true) {
            if (cur in set) return true
            val i = cur.indexOf('.')
            if (i < 0 || i == cur.length - 1) return false
            cur = cur.substring(i + 1)
            if ('.' !in cur) return false
        }
    }

    /** تنزيل القائمة. يرجع عدد النطاقات أو يرمي خطأ. */
    suspend fun download(): Int = withContext(Dispatchers.IO) {
        val conn = URL(Prefs.hostsUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000; conn.readTimeout = 30000
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val tmp = File(file.parentFile, "hosts.tmp")
            conn.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
            if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
        } finally { conn.disconnect() }
        reload()
        _count.value
    }
}

package com.dedgurd.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.nio.ByteBuffer

/** هاش FNV-1a بـ 64 بت: نفس الدالة بسكربت البناء حتى تتطابق القوائم. */
object Hash {
    fun fnv(s: String): Long {
        var h = -0x340d631b7bdddcdbL
        for (b in s.toByteArray(Charsets.UTF_8)) { h = h xor (b.toLong() and 0xFF); h *= 0x100000001b3L }
        return h
    }

    /** يفحص النطاق وكل النطاقات الأب بمصفوفة هاشات مرتبة. */
    fun matches(domain: String, sorted: LongArray): Boolean {
        if (sorted.isEmpty()) return false
        var cur = domain.lowercase().trimEnd('.')
        while (true) {
            if (java.util.Arrays.binarySearch(sorted, fnv(cur)) >= 0) return true
            val i = cur.indexOf('.')
            if (i < 0) return false
            cur = cur.substring(i + 1)
            if ('.' !in cur) return false
        }
    }

    fun ipv4(ip: String): Int? = runCatching {
        val a = InetAddress.getByName(ip)
        if (a !is Inet4Address) null else ByteBuffer.wrap(a.address).int
    }.getOrNull()
}

/**
 * قوائم التهديدات المعروفة (برمجيات خبيثة، خوادم تحكم، تصيّد) وعناوين شبكة Tor.
 * الأساس ينبني وقت البناء من مصادر مفتوحة، والتحديث الأسبوعي يضيف عليه.
 */
object Lists {
    @Volatile private var threatDom = LongArray(0)
    @Volatile private var threatIp = IntArray(0)
    @Volatile private var torIp = IntArray(0)
    @Volatile private var extraDom = LongArray(0)
    @Volatile private var extraIp = IntArray(0)
    private lateinit var extraFile: File

    private val _info = MutableStateFlow("")
    val info: StateFlow<String> = _info
    @Volatile var updated = 0L; private set

    fun load(ctx: Context) {
        extraFile = File(ctx.filesDir, "threats_extra.txt")
        runCatching {
            val b = ByteBuffer.wrap(ctx.assets.open("threats.bin").use { it.readBytes() })
            val m = ByteArray(5); b.get(m)
            if (String(m) == "DGTH1") {
                val nd = b.int; val d = LongArray(nd); b.asLongBuffer().get(d); b.position(b.position() + nd * 8)
                val ni = b.int; val ip = IntArray(ni); b.asIntBuffer().get(ip)
                threatDom = d; threatIp = ip
            }
        }.onFailure { Crash.error("threats-load", it) }
        runCatching {
            val b = ByteBuffer.wrap(ctx.assets.open("tor.bin").use { it.readBytes() })
            val m = ByteArray(5); b.get(m)
            if (String(m) == "DGTR1") { val n = b.int; val t = IntArray(n); b.asIntBuffer().get(t); torIp = t }
        }.onFailure { Crash.error("tor-load", it) }
        loadExtra()
        publish()
    }

    private fun loadExtra() {
        if (!extraFile.exists()) return
        val d = ArrayList<Long>(); val i = ArrayList<Int>()
        extraFile.forEachLine { l ->
            when {
                l.startsWith("d ") -> d += Hash.fnv(l.substring(2))
                l.startsWith("i ") -> Hash.ipv4(l.substring(2))?.let { i += it }
            }
        }
        extraDom = d.toLongArray().also { it.sort() }
        extraIp = i.toIntArray().also { it.sort() }
        updated = extraFile.lastModified()
    }

    private fun publish() {
        _info.value = "${threatDom.size + extraDom.size} نطاق خبيث  •  ${threatIp.size + extraIp.size} عنوان خبيث  •  ${torIp.size} عقدة Tor"
    }

    fun isThreatDomain(d: String) = Hash.matches(d, threatDom) || Hash.matches(d, extraDom)

    fun isThreatIp(ip: String): Boolean {
        val v = Hash.ipv4(ip) ?: return false
        return java.util.Arrays.binarySearch(threatIp, v) >= 0 || java.util.Arrays.binarySearch(extraIp, v) >= 0
    }

    fun isTor(ip: String): Boolean {
        val v = Hash.ipv4(ip) ?: return false
        return java.util.Arrays.binarySearch(torIp, v) >= 0
    }

    private fun fetch(url: String): List<String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 45000
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readLines()
        } finally { c.disconnect() }
    }

    /** تحديث أسبوعي: URLhaus (روابط برمجيات خبيثة نشطة) + Feodo (خوادم تحكم بوتنت). */
    suspend fun update(): Int = withContext(Dispatchers.IO) {
        val out = StringBuilder()
        var n = 0
        runCatching { fetch("https://urlhaus.abuse.ch/downloads/text_online/") }.getOrNull()?.forEach { raw ->
            val l = raw.substringBefore('#').trim()
            if ("://" in l) {
                val h = l.substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
                if (h.isNotEmpty()) {
                    if (h.any { it.isLetter() }) out.append("d ").append(h).append('\n') else out.append("i ").append(h).append('\n')
                    n++
                }
            }
        }
        runCatching { fetch("https://feodotracker.abuse.ch/downloads/ipblocklist.txt") }.getOrNull()?.forEach { raw ->
            val l = raw.substringBefore('#').trim()
            if (l.isNotEmpty() && l[0].isDigit()) { out.append("i ").append(l.split(Regex("\\s+"))[0]).append('\n'); n++ }
        }
        if (n == 0) error("ما وصلنا للمصادر")
        val tmp = File(extraFile.parentFile, "threats_extra.tmp")
        tmp.writeText(out.toString())
        if (!tmp.renameTo(extraFile)) { extraFile.writeText(out.toString()); tmp.delete() }
        loadExtra(); publish()
        n
    }
}

package com.dedgurd.app.data

import android.content.Context
import java.net.Inet4Address
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.Locale

data class GeoInfo(val cc: String, val asn: Int, val org: String) {
    val country: String get() = Geo.countryName(cc)
}

/**
 * يعرف مالك كل عنوان IP (الشركة/الشبكة) ودولته، بدون إنترنت.
 * البيانات من iptoasn.com (ملكية عامة) وتنبني وقت البناء على GitHub.
 */
object Geo {
    @Volatile var ready = false; private set
    private var orgAsn = IntArray(0)
    private var orgCc = arrayOf<String>()
    private var orgName = arrayOf<String>()
    private var s4 = IntArray(0); private var e4 = IntArray(0); private var i4 = IntArray(0)
    private var s6 = LongArray(0); private var e6 = LongArray(0); private var i6 = IntArray(0)
    private val ar = Locale("ar")

    fun load(ctx: Context) {
        if (ready) return
        try {
            val bytes = ctx.assets.open("ipdb.bin").use { it.readBytes() }
            val b = ByteBuffer.wrap(bytes)
            val magic = ByteArray(5); b.get(magic)
            if (String(magic) != "DGDB1") return
            val n = b.int
            val asn = IntArray(n); val cc = Array(n) { "" }; val nm = Array(n) { "" }
            val c2 = ByteArray(2)
            for (i in 0 until n) {
                asn[i] = b.int
                b.get(c2); cc[i] = String(c2, Charsets.US_ASCII)
                val l = b.short.toInt() and 0xFFFF
                val nb = ByteArray(l); b.get(nb); nm[i] = String(nb, Charsets.UTF_8)
            }
            val n4 = b.int
            val a4 = IntArray(n4); val b4 = IntArray(n4); val x4 = IntArray(n4)
            b.asIntBuffer().get(a4); b.position(b.position() + n4 * 4)
            b.asIntBuffer().get(b4); b.position(b.position() + n4 * 4)
            b.asIntBuffer().get(x4); b.position(b.position() + n4 * 4)
            val n6 = b.int
            val a6 = LongArray(n6); val b6 = LongArray(n6); val x6 = IntArray(n6)
            b.asLongBuffer().get(a6); b.position(b.position() + n6 * 8)
            b.asLongBuffer().get(b6); b.position(b.position() + n6 * 8)
            b.asIntBuffer().get(x6)
            orgAsn = asn; orgCc = cc; orgName = nm
            s4 = a4; e4 = b4; i4 = x4; s6 = a6; e6 = b6; i6 = x6
            ready = true
        } catch (_: Exception) { }
    }

    fun lookup(ip: InetAddress): GeoInfo? {
        if (!ready) return null
        val a = ip.address
        val idx = if (ip is Inet4Address) {
            val v = ((a[0].toLong() and 0xFF) shl 24) or ((a[1].toLong() and 0xFF) shl 16) or
                ((a[2].toLong() and 0xFF) shl 8) or (a[3].toLong() and 0xFF)
            find4(v)
        } else {
            var hi = 0L
            for (i in 0 until 8) hi = (hi shl 8) or (a[i].toLong() and 0xFF)
            find6(hi)
        }
        if (idx < 0) return null
        return GeoInfo(orgCc[idx], orgAsn[idx], friendly(orgAsn[idx], orgName[idx]))
    }

    fun lookup(ip: String): GeoInfo? = runCatching { lookup(InetAddress.getByName(ip)) }.getOrNull()

    private fun u(x: Int) = x.toLong() and 0xFFFFFFFFL

    private fun find4(v: Long): Int {
        var lo = 0; var hi = s4.size - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            when {
                u(s4[m]) > v -> hi = m - 1
                u(e4[m]) < v -> lo = m + 1
                else -> return i4[m]
            }
        }
        return -1
    }

    private fun find6(v: Long): Int {
        var lo = 0; var hi = s6.size - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            when {
                java.lang.Long.compareUnsigned(s6[m], v) > 0 -> hi = m - 1
                java.lang.Long.compareUnsigned(e6[m], v) < 0 -> lo = m + 1
                else -> return i6[m]
            }
        }
        return -1
    }

    fun countryName(cc: String): String {
        if (cc.length != 2 || cc == "--") return "غير معروف"
        val n = Locale("", cc).getDisplayCountry(ar)
        return if (n.isBlank() || n == cc) cc else n
    }

    /** أسماء مفهومة لأشهر الشبكات بدل رموز ASN. */
    private val known = mapOf(
        15169 to "Google", 396982 to "Google Cloud", 36040 to "YouTube (Google)", 43515 to "YouTube (Google)",
        13335 to "Cloudflare", 32934 to "Meta (Facebook)", 63293 to "Meta (Facebook)",
        16509 to "Amazon AWS", 14618 to "Amazon AWS", 8987 to "Amazon", 7224 to "Amazon AWS",
        8075 to "Microsoft", 8068 to "Microsoft", 3598 to "Microsoft",
        714 to "Apple", 6185 to "Apple", 2906 to "Netflix", 40027 to "Netflix",
        54113 to "Fastly", 20940 to "Akamai", 16625 to "Akamai", 63949 to "Akamai (Linode)",
        138699 to "TikTok (ByteDance)", 396986 to "ByteDance", 45102 to "Alibaba Cloud", 37963 to "Alibaba", 132203 to "Tencent Cloud", 45090 to "Tencent",
        13414 to "X (Twitter)", 35995 to "X (Twitter)", 36459 to "GitHub", 46489 to "Twitch",
        19679 to "Dropbox", 14061 to "DigitalOcean", 24940 to "Hetzner", 16276 to "OVH",
        20473 to "Vultr", 9009 to "M247", 32590 to "Valve (Steam)", 62041 to "Telegram",
        44907 to "Telegram", 59930 to "Telegram", 62014 to "Telegram", 15133 to "Edgio (Edgecast)", 60068 to "CDN77", 22822 to "Edgio (Limelight)",
        8560 to "IONOS", 51167 to "Contabo", 12876 to "Scaleway", 36351 to "IBM Cloud",
        31898 to "Oracle Cloud", 55990 to "Huawei Cloud", 136907 to "Huawei Cloud",
        4134 to "China Telecom", 4837 to "China Unicom",
        9808 to "China Mobile", 13238 to "Yandex", 47764 to "VK (Mail.ru)", 26101 to "Yahoo", 10310 to "Yahoo", 22612 to "Namecheap", 26496 to "GoDaddy",
        46606 to "Unified Layer", 30148 to "Sucuri"
    )

    private fun friendly(asn: Int, raw: String): String {
        known[asn]?.let { return it }
        val n = raw.substringBefore(" - ").substringBefore(",").trim()
        if (n.isEmpty()) return "AS$asn"
        return n.lowercase().split('-', '_', ' ').filter { it.isNotEmpty() }
            .joinToString(" ") { w -> if (w.length <= 3 && w.all { it.isLetter() }) w.uppercase() else w.replaceFirstChar { it.uppercase() } }
    }
}

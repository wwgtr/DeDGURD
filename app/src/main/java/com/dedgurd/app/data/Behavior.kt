package com.dedgurd.app.data

import java.util.Calendar
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * كشف السلوك المخفي من نمط الاتصالات نفسها (مو من قوائم):
 * نبض دوري، اتصال مباشر بـ IP، منافذ غريبة، نطاقات عشوائية (DGA)،
 * أنفاق DNS، TLS بدون اسم، ECH، بروتوكول مموّه على 443، رفع أكثر من التنزيل.
 * يشتغل على خيط المحرك فقط.
 */
object Behavior {
    const val BEACON = "اتصال دوري منتظم"
    const val DIRECT_IP = "اتصال مباشر بـ IP بدون اسم"
    const val PORT = "منفذ غير معتاد"
    const val DGA = "نطاق عشوائي الشكل (DGA)"
    const val TUNNEL = "يشبه نفق DNS لتهريب بيانات"
    const val NO_SNI = "TLS بدون اسم موقع"
    const val ECH = "اسم الموقع مشفر (ECH)"
    const val NOT_TLS = "بروتوكول مموّه على منفذ HTTPS"
    const val UPLOAD = "رفع أكثر بكثير من التنزيل"
    const val NEW_HIDDEN = "نطاق جديد والتطبيق بالخلفية"
    const val NIGHT = "نشاط فجراً والشاشة مقفولة"
    const val WEAK_TLS = "تشفير ضعيف أو قديم"
    const val PLAIN = "بيانات بدون تشفير"
    const val THREAT = "تهديد معروف (برمجيات خبيثة / تصيّد)"
    const val TOR = "اتصال بشبكة Tor"
    const val VPN = "نفق VPN أو بروكسي"
    const val LAN_SCAN = "يمسح أجهزة شبكة البيت"
    const val LEAK = "تسريب بيانات شخصية"
    const val CERT_BAD = "شهادة الخادم مشبوهة"
    const val PINNED = "التطبيق يرفض الفحص (تثبيت شهادة)"

    /** المؤشرات اللي ينحظر بيها الاتصال تلقائياً إذا تفعّل "الحظر التلقائي". */
    val AUTO_BLOCK = setOf(BEACON, DGA, TUNNEL, NOT_TLS, THREAT)

    private val vpnPortsUdp = setOf(51820, 1194, 500, 4500, 1701)
    private val vpnPortsTcp = setOf(1194, 1723, 9001, 9030)
    private val vpnDomains = setOf("nordvpn.com", "nordvpn.net", "expressvpn.com", "protonvpn.com", "protonvpn.net",
        "psiphon.ca", "psiphon3.com", "surfshark.com", "windscribe.com", "hotspotshield.com", "tunnelbear.com",
        "privateinternetaccess.com", "mullvad.net", "cyberghostvpn.com", "hide.me", "ipvanish.com", "vyprvpn.com",
        "torproject.org", "lantern.io", "getlantern.org", "ultrasurf.us", "turbovpn.com", "thundervpn.com", "secure-vpn.com")

    fun isVpnPort(proto: String, port: Int) = (proto == "UDP" && port in vpnPortsUdp) || (proto == "TCP" && port in vpnPortsTcp)
    fun isVpnDomain(d: String) = Rules.match(d.lowercase(), vpnDomains)

    /** شرح كل مؤشر للمستخدم. */
    val explain = mapOf(
        BEACON to "التطبيق يتصل بنفس الجهة بفواصل زمنية ثابتة. هذا نمط برامج التجسس وأدوات التحكم عن بعد، وأيضاً بعض الإشعارات.",
        DIRECT_IP to "اتصل بعنوان IP مباشرة بدون ما يسأل DNS ولا يرسل اسم موقع. طريقة شائعة للتهرب من الفلترة.",
        PORT to "استخدم منفذ مو من المنافذ المعروفة للويب أو التطبيقات الشائعة.",
        DGA to "اسم النطاق يبين مولّد عشوائياً. البرمجيات الخبيثة تولّد أسماء جديدة حتى ما تنحظر.",
        TUNNEL to "استعلام DNS طويل بشكل غير طبيعي. ممكن يستخدم DNS لتهريب بيانات بشكل مخفي.",
        NO_SNI to "اتصال مشفر ما يذكر اسم الموقع. صعب تعرف وين رايح.",
        ECH to "التطبيق يشفر اسم الموقع نفسه (Encrypted Client Hello)، فما ينعرف وين رايح إلا من العنوان.",
        NOT_TLS to "يستخدم منفذ HTTPS بس البيانات مو TLS. بروتوكول خاص مموّه.",
        UPLOAD to "رفع بيانات أكثر بكثير من اللي نزّل. ممكن يكون رفع صور أو ملفات أو تسجيلات.",
        NEW_HIDDEN to "التطبيق اتصل بجهة جديدة عليه وهو مو ظاهر على الشاشة.",
        NIGHT to "اتصل بين 12 و 6 الفجر والشاشة مقفولة.",
        WEAK_TLS to "يستخدم نسخة تشفير قديمة ممكن تنكسر.",
        PLAIN to "البيانات تنرسل بدون تشفير، أي واحد بالشبكة يگدر يقراها.",
        THREAT to "الجهة موجودة بقوائم عالمية لخوادم البرمجيات الخبيثة أو التحكم عن بعد أو التصيّد.",
        TOR to "التطبيق يتصل بعقدة من شبكة Tor حتى يخفي وين رايح فعلياً.",
        VPN to "التطبيق يفتح نفق VPN أو بروكسي خاص بيه، فاتصالاته الحقيقية تختفي داخله.",
        LAN_SCAN to "التطبيق اتصل بأجهزة كثيرة بشبكتك المحلية خلال دقيقة، يعني يمسح الراوتر والكاميرات والأجهزة.",
        LEAK to "لگينا بيانات شخصية تنرسل: بريد، هاتف، موقع، كلمة سر أو غيرها.",
        CERT_BAD to "شهادة الموقع منتهية أو موقّعة ذاتياً أو ما تطابق اسمه. ممكن أحد يعترض الاتصال.",
        PINNED to "التطبيق يرفض أي شهادة غير شهادته، فما ينفك تشفيره. هذا طبيعي بالتطبيقات المصرفية والحساسة."
    )

    private val commonTcp = setOf(80, 443, 853, 8080, 8443, 5228, 5229, 5230, 5222, 5223, 993, 995, 143, 110, 465, 587, 25,
        1935, 22, 21, 3478, 3479, 4244, 5242, 1883, 8883, 554, 9000, 8000, 8888, 2195, 2196, 5223, 6697, 7275, 3128, 5061, 5060)
    private val twoPartTld = setOf("co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go")

    private val beats = HashMap<String, LongArray>()      // uid|target -> آخر 10 أوقات
    private val beatCount = HashMap<String, Int>()
    private val beaconFlagged = HashMap<String, Long>()
    private val seen = HashMap<Int, HashSet<String>>()

    private fun cal() = Calendar.getInstance()

    /** اتصال TCP/UDP جديد. يرجع المؤشرات. */
    fun onConnection(c: Conn): List<String> {
        val f = ArrayList<String>(2)
        if (c.proto == "TCP" && c.port !in commonTcp) f += PORT
        if ((c.proto == "UDP") && c.port < 1024 && c.port !in setOf(53, 123, 443, 500, 67, 68)) f += PORT
        if (c.screenOff && cal().get(Calendar.HOUR_OF_DAY) < 6) f += NIGHT
        beacon(c)?.let { f += it }
        return f
    }

    /** استعلام DNS. */
    fun onDns(c: Conn, name: String, type: Int): List<String> {
        val f = ArrayList<String>(2)
        val labels = name.split('.')
        val longest = labels.maxOfOrNull { it.length } ?: 0
        if (longest >= 45 || name.length >= 120 || ((type == 16 || type == 10) && longest >= 30)) f += TUNNEL
        if (isDga(name)) f += DGA
        if (c.hidden && c.uid >= 10000) {
            val s = seen.getOrPut(c.uid) { HashSet() }
            val reg = registrable(name)
            if (s.add(reg) && s.size > 15) f += NEW_HIDDEN
        } else seen.getOrPut(c.uid) { HashSet() }.add(registrable(name))
        if (c.screenOff && cal().get(Calendar.HOUR_OF_DAY) < 6) f += NIGHT
        beacon(c)?.let { f += it }
        return f
    }

    /** نتيجة تحليل أول بيانات بالاتصال. */
    fun onPayload(c: Conn, tls: Boolean, sni: String?, ech: Boolean, http: Boolean): List<String> {
        val f = ArrayList<String>(2)
        if (tls && sni == null && !ech) f += NO_SNI
        if (ech) f += ECH
        if (!tls && !http && c.port == 443 && c.proto == "TCP") f += NOT_TLS
        if (http) f += PLAIN
        sni?.let { if (isDga(it)) f += DGA }
        return f
    }

    /** نهاية الاتصال. */
    fun onFinish(c: Conn): List<String> {
        val f = ArrayList<String>(2)
        if (c.proto != "DNS" && c.reason == null && c.domain == null && !isPrivate(c.ip) && c.up + c.down > 0) f += DIRECT_IP
        if (c.up > 64 * 1024 && c.up > c.down * 3) f += UPLOAD
        if (c.tls?.contains("ضعيف") == true) f += WEAK_TLS
        return f
    }

    private fun beacon(c: Conn): String? {
        if (c.uid < 10000) return null
        val key = c.uid.toString() + "|" + (c.domain ?: c.ip)
        val arr = beats.getOrPut(key) { LongArray(10) }
        val n = (beatCount[key] ?: 0)
        arr[n % 10] = c.start
        beatCount[key] = n + 1
        if (beats.size > 5000) { beats.clear(); beatCount.clear() }
        if (n + 1 < 6) return null
        val k = minOf(n + 1, 10)
        val times = (0 until k).map { arr[(n + 1 - k + it) % 10] }.sorted()
        val iv = times.zipWithNext { a, b -> (b - a).toDouble() }
        val mean = iv.average()
        if (mean < 15_000) return null
        val sd = sqrt(iv.sumOf { (it - mean) * (it - mean) } / iv.size)
        if (sd / mean > 0.2) return null
        val last = beaconFlagged[key] ?: 0L
        if (c.start - last < 10 * 60_000L && last != 0L) return BEACON
        beaconFlagged[key] = c.start
        val s = (mean / 1000).toInt()
        c.note = (c.note?.let { "$it\n" } ?: "") + "نبض كل ~" + if (s < 120) "$s ثانية" else "${s / 60} دقيقة"
        return BEACON
    }

    fun registrable(d: String): String {
        val p = d.split('.')
        if (p.size <= 2) return d
        val n = if (p[p.size - 2] in twoPartTld && p.last().length == 2) 3 else 2
        return p.takeLast(n).joinToString(".")
    }

    /** نطاق يبين مولّد آلياً: الجزء الرئيسي طويل، عشوائي، وقليل الحروف الصوتية. */
    fun isDga(d: String): Boolean {
        val reg = registrable(d)
        if (Trackers.lookup(d) != null) return false
        val label = reg.substringBefore('.')
        if (label.length < 12) return false
        val letters = label.filter { it.isLetter() }
        if (letters.isEmpty()) return false
        val vowels = letters.count { it in "aeiouy" }.toDouble() / letters.length
        val digits = label.count { it.isDigit() }.toDouble() / label.length
        val ent = entropy(label)
        return ent > 3.6 && (vowels < 0.22 || (digits > 0.25 && digits < 0.7))
    }

    private fun entropy(s: String): Double {
        val m = HashMap<Char, Int>()
        s.forEach { m[it] = (m[it] ?: 0) + 1 }
        return -m.values.sumOf { val p = it.toDouble() / s.length; p * ln(p) / ln(2.0) }
    }

    fun isPrivate(ip: String) = ip.startsWith("10.") || ip.startsWith("192.168.") || ip.startsWith("127.") ||
        ip.startsWith("169.254.") || ip.startsWith("fe80") || ip.startsWith("fd") || ip.startsWith("fc") ||
        (ip.startsWith("172.") && ip.split('.').getOrNull(1)?.toIntOrNull()?.let { it in 16..31 } == true) ||
        ip.startsWith("100.") && ip.split('.').getOrNull(1)?.toIntOrNull()?.let { it in 64..127 } == true
}

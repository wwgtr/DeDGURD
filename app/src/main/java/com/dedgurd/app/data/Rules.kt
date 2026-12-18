package com.dedgurd.app.data

import android.content.Context
import android.os.Process

/**
 * نسخة ثابتة من القواعد يقرأها المحرك بسرعة بدون ما يلمس SharedPreferences.
 * تنبني من جديد كل ما تتغير الإعدادات أو الشبكة أو حالة الشاشة.
 */
object Rules {
    class Snap(
        val blocked: Map<Int, String>,       // uid -> سبب الحظر
        val lockdown: Boolean,
        val lockAllowed: Set<Int>,
        val killAll: Boolean,
        val blockQuic: Boolean,
        val blockDoh: Boolean,
        val blockIpv6: Boolean,
        val adBlock: Boolean,
        val ips: Set<String>,
        val custom: Set<String>,
        val allow: Set<String>,
        val onWifi: Boolean,
        val screenOn: Boolean,
        val bgBlocked: Set<Int> = emptySet(),
        val trackerBlocked: Set<Int> = emptySet(),
        val budgets: Map<Int, LongArray> = emptyMap(),    // uid -> [mobileBytes, wifiBytes]
        val cc: Set<String> = emptySet(),
        val appCc: Map<Int, Set<String>> = emptyMap(),
        val asn: Set<Int> = emptySet(),
        val noLan: Set<Int> = emptySet(),
        val mitm: Set<Int> = emptySet(),
        val threats: Boolean = true,
        val tor: Boolean = false
    ) {
        fun budgetFor(uid: Int, wifi: Boolean): Long = budgets[uid]?.get(if (wifi) 1 else 0) ?: 0L
    }

    @Volatile var snap = Snap(emptyMap(), false, emptySet(), false, true, true, false, true,
        emptySet(), emptySet(), emptySet(), true, true)
        private set

    private val myUid = Process.myUid()

    val DOH_DOMAINS = setOf(
        "dns.google", "dns.google.com", "8888.google", "cloudflare-dns.com", "one.one.one.one",
        "1dot1dot1dot1.cloudflare-dns.com", "mozilla.cloudflare-dns.com", "chrome.cloudflare-dns.com",
        "security.cloudflare-dns.com", "family.cloudflare-dns.com", "dns.quad9.net", "dns9.quad9.net",
        "dns10.quad9.net", "dns11.quad9.net", "doh.opendns.com", "dns.adguard.com", "dns.adguard-dns.com",
        "dns-unfiltered.adguard.com", "doh.cleanbrowsing.org", "dns.nextdns.io", "doh.dns.sb",
        "dns.controld.com", "freedns.controld.com", "doh.mullvad.net", "dns.mullvad.net",
        "dns.alidns.com", "doh.pub", "doh.360.cn", "dns.twnic.tw", "doh.libredns.gr",
        "doh-jp.blahdns.com", "dns.digitale-gesellschaft.ch", "ordns.he.net", "doh.applied-privacy.net",
        "dns.rabbitdns.org", "use-application-dns.net", "dns.brahma.world"
    )

    val DOH_IPS = setOf(
        "8.8.8.8", "8.8.4.4", "1.1.1.1", "1.0.0.1", "1.1.1.2", "1.0.0.2", "1.1.1.3", "1.0.0.3",
        "9.9.9.9", "149.112.112.112", "9.9.9.10", "9.9.9.11", "208.67.222.222", "208.67.220.220",
        "94.140.14.14", "94.140.15.15", "94.140.14.140", "45.90.28.0", "45.90.30.0",
        "185.228.168.168", "185.228.169.168", "223.5.5.5", "223.6.6.6", "76.76.2.0", "76.76.10.0",
        "2001:4860:4860::8888", "2001:4860:4860::8844", "2606:4700:4700::1111", "2606:4700:4700::1001",
        "2620:fe::fe", "2620:fe::9"
    )

    fun rebuild(ctx: Context, onWifi: Boolean, screenOn: Boolean, roaming: Boolean = false) {
        val pm = ctx.packageManager
        fun uidOf(p: String) = runCatching { pm.getApplicationInfo(p, 0).uid }.getOrNull()
        val net = if (onWifi) Prefs.set(Prefs.K_WIFI) else Prefs.set(Prefs.K_DATA)
        val blocked = HashMap<Int, String>()
        for (p in net) uidOf(p)?.let { blocked[it] = if (onWifi) "محظور على الواي فاي" else "محظور على البيانات" }
        if (!screenOn) for (p in Prefs.set(Prefs.K_SCREEN)) uidOf(p)?.let { blocked.putIfAbsent(it, "محظور عند قفل الشاشة") }
        for (p in Policy.scheduledNow()) uidOf(p)?.let { blocked.putIfAbsent(it, "محظور حسب الجدول الزمني") }
        if (roaming) for (p in Prefs.set(Prefs.K_ROAM)) uidOf(p)?.let { blocked.putIfAbsent(it, "محظور بالتجوال") }
        val ssid = Prefs.pstr("cur_ssid")
        if (onWifi && ssid.isNotEmpty()) for (e in Prefs.set(Prefs.K_SSID)) {
            val p = e.split('|', limit = 2); if (p.size == 2 && p[1] == ssid) uidOf(p[0])?.let { blocked.putIfAbsent(it, "محظور على شبكة $ssid") }
        }
        val budgets = HashMap<Int, LongArray>()
        for (b in Policy.budgets().values) uidOf(b.pkg)?.let { budgets[it] = longArrayOf(b.limitBytes(false), b.limitBytes(true)) }
        snap = Snap(
            blocked = blocked,
            lockdown = Prefs.lockdown,
            lockAllowed = Prefs.set(Prefs.K_LOCK_ALLOW).mapNotNull(::uidOf).toSet(),
            killAll = Prefs.killAll,
            blockQuic = Prefs.blockQuic,
            blockDoh = Prefs.blockDoh,
            blockIpv6 = Prefs.blockIpv6,
            adBlock = Prefs.adBlock,
            ips = Prefs.set(Prefs.K_IPS),
            custom = Prefs.set(Prefs.K_DOMAINS),
            allow = Prefs.set(Prefs.K_ALLOW_DOMAINS),
            onWifi = onWifi, screenOn = screenOn,
            bgBlocked = Prefs.set(Prefs.K_BG).mapNotNull(::uidOf).toSet(),
            trackerBlocked = Prefs.set(Prefs.K_TRACKERS).mapNotNull(::uidOf).toSet(),
            budgets = budgets,
            cc = Prefs.set(Prefs.K_CC),
            appCc = Prefs.set(Prefs.K_APP_CC).mapNotNull { e ->
                val p = e.split('|'); if (p.size != 2) null else uidOf(p[0])?.let { it to p[1] }
            }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() },
            asn = Prefs.set(Prefs.K_ASN).mapNotNull { it.toIntOrNull() }.toSet(),
            noLan = Prefs.set(Prefs.K_NOLAN).mapNotNull(::uidOf).toSet(),
            mitm = if (Prefs.mitmEnabled) Prefs.set(Prefs.K_MITM).mapNotNull(::uidOf).toSet() else emptySet(),
            threats = Prefs.blockThreats,
            tor = Prefs.blockTor
        )
    }

    /** سبب حظر التطبيق نفسه، أو null إذا مسموح. */
    fun appReason(uid: Int, hidden: Boolean = false): String? {
        val s = snap
        if (uid == myUid) return null
        if (s.killAll) return "الإنترنت مقطوع عن الكل"
        s.blocked[uid]?.let { return it }
        if (hidden && uid in s.bgBlocked) return "محظور لما يكون بالخلفية"
        if (s.budgets.containsKey(uid) && Budgets.over(uid, s.onWifi))
            return "تجاوز ميزانية البيانات اليومية (" + (if (s.onWifi) "واي فاي" else "بيانات") + ")"
        if (s.lockdown && uid >= Process.FIRST_APPLICATION_UID && uid !in s.lockAllowed) return "وضع الإغلاق"
        return null
    }

    /** فحص اتصال جديد حسب التطبيق والعنوان والمنفذ. */
    fun connReason(uid: Int, ip: String, port: Int, proto: Int, v6: Boolean, hidden: Boolean = false): String? {
        appReason(uid, hidden)?.let { return it }
        val s = snap
        if (ip in s.ips) return "عنوان IP محظور"
        if (v6 && s.blockIpv6) return "IPv6 محظور"
        if (s.blockDoh) {
            if (port == 853) return "منع تجاوز DNS (DoT)"
            if (port == 443 && ip in DOH_IPS) return "منع تجاوز DNS (DoH)"
        }
        if (s.blockQuic && proto == 17 && (port == 443 || port == 80)) return "QUIC محظور (لكشف أدق)"
        return null
    }

    /** فحص الوجهة حسب الدولة والشبكة والتهديدات والشبكة المحلية. */
    fun destReason(uid: Int, ip: String, cc: String?, asn: Int): String? {
        val s = snap
        if (uid in s.noLan && Behavior.isPrivate(ip) && !ip.startsWith("10.111.222.")) return "الشبكة المحلية ممنوعة لهذا التطبيق"
        if (s.threats && Lists.isThreatIp(ip)) return "تهديد معروف: عنوان خبيث"
        if (s.tor && Lists.isTor(ip)) return "شبكة Tor محظورة"
        if (cc != null) {
            if (cc in s.cc) return "دولة محظورة: " + Geo.countryName(cc)
            if (s.appCc[uid]?.contains(cc) == true) return "دولة محظورة لهذا التطبيق: " + Geo.countryName(cc)
        }
        if (asn > 0 && asn in s.asn) return "شبكة محظورة (AS$asn)"
        return null
    }

    /** فحص اسم نطاق (من DNS أو SNI). */
    fun domainReason(domain: String, uid: Int = -1): String? {
        val s = snap
        val d = domain.lowercase().trimEnd('.')
        if (match(d, s.allow)) return null
        if (uid >= 0 && uid in s.trackerBlocked) {
            Trackers.lookup(d)?.let { c -> if (c.tracker) return "متتبع محظور بهذا التطبيق (${c.name})" }
        }
        if (match(d, s.custom)) return "نطاق محظور يدوياً"
        if (s.threats && Lists.isThreatDomain(d)) return "تهديد معروف: نطاق خبيث"
        if (s.blockDoh && match(d, DOH_DOMAINS)) return "منع تجاوز DNS (DoH)"
        if (s.adBlock && Blocklist.contains(d)) return "إعلانات / تتبع"
        return null
    }

    fun match(d: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        var cur = d
        while (true) {
            if (cur in set) return true
            val i = cur.indexOf('.')
            if (i < 0) return false
            cur = cur.substring(i + 1)
            if ('.' !in cur) return cur in set
        }
    }
}

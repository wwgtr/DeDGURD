package com.dedgurd.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** سجل اتصال واحد. المحرك يعدّل الحقول، والواجهة تاخذ نسخة ثابتة [ConnView]. */
class Conn(
    val id: Long,
    val uid: Int,
    val app: String,
    val proto: String,       // TCP / UDP / QUIC / DNS
    val ip: String,
    val port: Int,
    var domain: String?,
    val start: Long,
    val hidden: Boolean,
    val screenOff: Boolean,
    val foreground: String?,
    val net: String          // واي فاي / بيانات
) {
    var end = 0L
    var up = 0L
    var down = 0L
    var reason: String? = null
    var note: String? = null
    var domainSource = ""
    var count = 1
    var extra: String? = null
    // مالك الخادم
    var cc: String? = null
    var org: String? = null
    var asn = 0
    // الجهة المالكة للنطاق
    var company: String? = null
    var category: String? = null
    var tracker = false
    // تفاصيل التشفير والبروتوكول
    var tls: String? = null        // TLS 1.3 • cipher
    var alpn: String? = null
    var ja3: String? = null
    var plain = false              // HTTP غير مشفر
    var http: String? = null       // GET /path
    var ua: String? = null         // User-Agent
    var connectMs = -1L
    var recorded = false
    val flags = ArrayList<String>(2)
    var cert: String? = null
    var leaks: List<String> = emptyList()
    var mitm = false
    val mitmLog = ArrayList<String>(0)
    var pktUp = 0
    var pktDown = 0

    val blocked get() = reason != null
    val active get() = end == 0L && reason == null

    fun assignDomain(d: String?) {
        domain = d
        val c = Trackers.lookup(d)
        company = c?.name; category = c?.category; tracker = c?.tracker == true
    }

    fun view() = ConnView(id, uid, app, proto, ip, port, domain, start, end, up, down, reason, note,
        domainSource, count, hidden, screenOff, foreground, extra, net, cc, org, asn, company, category,
        tracker, tls, alpn, ja3, plain, http, ua, connectMs, flags.toList(), pktUp, pktDown, cert, leaks, mitm,
        synchronized(mitmLog) { mitmLog.toList() })
}

data class ConnView(
    val id: Long, val uid: Int, val app: String, val proto: String, val ip: String, val port: Int,
    val domain: String?, val start: Long, val end: Long, val up: Long, val down: Long,
    val reason: String?, val note: String?, val domainSource: String, val count: Int,
    val hidden: Boolean, val screenOff: Boolean, val foreground: String?, val extra: String?,
    val net: String, val cc: String?, val org: String?, val asn: Int,
    val company: String?, val category: String?, val tracker: Boolean,
    val tls: String?, val alpn: String?, val ja3: String?, val plain: Boolean,
    val http: String?, val ua: String?, val connectMs: Long,
    val flags: List<String>, val pktUp: Int, val pktDown: Int,
    val cert: String?, val leaks: List<String>, val mitm: Boolean, val mitmLog: List<String>
) {
    val suspicious get() = flags.isNotEmpty()
    val blocked get() = reason != null
    val active get() = end == 0L && reason == null
    val target get() = domain ?: ip
}

/** إحصائيات تطبيق خلال الجلسة. */
data class AppStat(
    val uid: Int, val app: String, val conns: Int, val blocked: Int, val hidden: Int,
    val up: Long, val down: Long, val hiddenUp: Long, val lastSeen: Long,
    val domains: List<String>, val trackers: List<String>, val countries: List<String>, val plain: Int,
    val suspicious: Int, val flagKinds: List<Pair<String, Int>>
)

private class Agg(val uid: Int, val app: String) {
    var conns = 0; var blocked = 0; var hidden = 0; var up = 0L; var down = 0L; var hiddenUp = 0L; var last = 0L; var plain = 0
    val domains = LinkedHashMap<String, Int>()
    val trackers = LinkedHashSet<String>()
    val countries = LinkedHashMap<String, Int>()
    var suspicious = 0
    val flags = LinkedHashMap<String, Int>()
}

object ConnLog {
    private const val MAX = 3000
    private val buf = ArrayDeque<Conn>()
    private val agg = HashMap<Int, Agg>()
    private var nextId = 1L
    private var dirty = false

    private val _entries = MutableStateFlow<List<ConnView>>(emptyList())
    val entries: StateFlow<List<ConnView>> = _entries
    private val _apps = MutableStateFlow<List<AppStat>>(emptyList())
    val apps: StateFlow<List<AppStat>> = _apps

    class Totals(
        val total: Long = 0, val blocked: Long = 0, val hidden: Long = 0, val active: Int = 0,
        val dns: Long = 0, val ads: Long = 0, val trackers: Long = 0, val plain: Long = 0,
        val up: Long = 0, val down: Long = 0, val suspicious: Long = 0
    )
    private val _totals = MutableStateFlow(Totals())
    val totals: StateFlow<Totals> = _totals
    private var tTotal = 0L; private var tBlocked = 0L; private var tHidden = 0L; private var tDns = 0L
    private var tAds = 0L; private var tTrackers = 0L; private var tPlain = 0L; private var tUp = 0L; private var tDown = 0L
    private var tSusp = 0L

    /** سرعة لحظية: آخر 60 ثانية (رفع، تنزيل) بالبايت/ثانية. */
    private val _speed = MutableStateFlow<List<Pair<Long, Long>>>(List(60) { 0L to 0L })
    val speed: StateFlow<List<Pair<Long, Long>>> = _speed
    private var secUp = 0L; private var secDown = 0L

    /** يستدعى لما ينتهي اتصال أو ينحظر حتى ينحفظ بالسجل الدائم. */
    @Volatile var onFinished: ((Conn) -> Unit)? = null

    @Synchronized fun newId() = nextId++

    @Synchronized
    fun add(c: Conn): Conn {
        tTotal++
        if (c.blocked) tBlocked++
        if (c.hidden) tHidden++
        if (c.proto == "DNS") tDns++
        if (c.reason == "إعلانات / تتبع") tAds++
        if (c.tracker) tTrackers++
        val a = agg.getOrPut(c.uid) { Agg(c.uid, c.app) }
        a.conns++; if (c.blocked) a.blocked++; if (c.hidden) a.hidden++; a.last = c.start
        c.domain?.let { a.domains[it] = (a.domains[it] ?: 0) + 1 }
        c.company?.let { if (c.tracker) a.trackers.add(it) }
        c.cc?.let { a.countries[it] = (a.countries[it] ?: 0) + 1 }
        if (c.flags.isNotEmpty()) { tSusp++; a.suspicious++; c.flags.forEach { f -> a.flags[f] = (a.flags[f] ?: 0) + 1 } }
        dirty = true
        if (c.blocked) {
            val dup = buf.take(60).firstOrNull {
                it.blocked && it.uid == c.uid && it.reason == c.reason && it.port == c.port &&
                    (it.domain ?: it.ip) == (c.domain ?: c.ip) && c.start - it.start < 30_000
            }
            if (dup != null) { dup.count++; return dup }
            finished(c)
        }
        buf.addFirst(c)
        while (buf.size > MAX) buf.removeLast()
        return c
    }

    @Synchronized
    fun domainFound(c: Conn, d: String) {
        c.assignDomain(d)
        agg[c.uid]?.let {
            it.domains[d] = (it.domains[d] ?: 0) + 1
            if (c.tracker) c.company?.let { n -> it.trackers.add(n) }
        }
        if (c.tracker) tTrackers++
        dirty = true
    }

    @Synchronized
    fun plain(c: Conn) {
        if (!c.plain) { c.plain = true; tPlain++; agg[c.uid]?.let { it.plain++ }; dirty = true }
    }

    @Synchronized
    fun bytes(c: Conn, up: Int, down: Int) {
        c.up += up; c.down += down
        tUp += up; tDown += down; secUp += up; secDown += down
        Budgets.add(c.uid, (up + down).toLong(), Rules.snap.onWifi)
        agg[c.uid]?.let { it.up += up; it.down += down; if (c.hidden) it.hiddenUp += up }
        dirty = true
    }

    @Synchronized fun touch() { dirty = true }

    /** يضيف مؤشرات مشبوهة لاتصال موجود. */
    @Synchronized
    fun flag(c: Conn, list: List<String>) {
        val fresh = list.filter { it !in c.flags }
        if (fresh.isEmpty()) return
        if (c.flags.isEmpty()) { tSusp++; agg[c.uid]?.let { it.suspicious++ } }
        c.flags += fresh
        agg[c.uid]?.let { a -> fresh.forEach { f -> a.flags[f] = (a.flags[f] ?: 0) + 1 } }
        dirty = true
    }

    @Synchronized
    fun finished(c: Conn) {
        if (c.recorded) return
        runCatching { flag(c, Behavior.onFinish(c)) }
        c.recorded = true
        dirty = true
        onFinished?.invoke(c)
    }

    @Synchronized
    fun blockedLater(c: Conn) {
        tBlocked++
        if (c.reason == "إعلانات / تتبع") tAds++
        agg[c.uid]?.let { it.blocked++ }
        dirty = true
    }

    /** يسجل عينة سرعة كل ثانية. */
    @Synchronized
    fun speedTick() {
        val l = _speed.value
        _speed.value = (l.drop(1) + (secUp to secDown))
        secUp = 0; secDown = 0
    }

    @Synchronized
    fun publish(force: Boolean = false) {
        if (!dirty && !force) return
        dirty = false
        _entries.value = buf.map { it.view() }
        _apps.value = agg.values.map {
            AppStat(it.uid, it.app, it.conns, it.blocked, it.hidden, it.up, it.down, it.hiddenUp, it.last,
                it.domains.entries.sortedByDescending { e -> e.value }.take(300).map { e -> e.key },
                it.trackers.toList(),
                it.countries.entries.sortedByDescending { e -> e.value }.map { e -> e.key }, it.plain,
                it.suspicious, it.flags.entries.sortedByDescending { e -> e.value }.map { e -> e.key to e.value })
        }.sortedByDescending { it.lastSeen }
        _totals.value = Totals(tTotal, tBlocked, tHidden, buf.count { it.active }, tDns, tAds, tTrackers, tPlain, tUp, tDown, tSusp)
    }

    @Synchronized
    fun clear() {
        buf.clear(); agg.clear()
        tTotal = 0; tBlocked = 0; tHidden = 0; tDns = 0; tAds = 0; tTrackers = 0; tPlain = 0; tUp = 0; tDown = 0; tSusp = 0
        dirty = true; publish()
    }
}

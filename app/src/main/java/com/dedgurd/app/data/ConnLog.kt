package com.dedgurd.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** سجل اتصال واحد. المحرك يعدّل الحقول، والواجهة تاخذ نسخة ثابتة [ConnView]. */
class Conn(
    val id: Long,
    val uid: Int,
    val app: String,
    val proto: String,       // TCP / UDP / DNS
    val ip: String,
    val port: Int,
    var domain: String?,
    val start: Long,
    val hidden: Boolean,     // صار والتطبيق مو بالواجهة أو الشاشة مقفولة
    val screenOff: Boolean,
    val foreground: String?  // التطبيق اللي كان بالواجهة وقتها
) {
    var end = 0L
    var up = 0L
    var down = 0L
    var reason: String? = null     // سبب الحظر
    var note: String? = null       // ملاحظة: فشل اتصال، CNAME مخفي، ...
    var domainSource = ""          // DNS / SNI / HTTP
    var count = 1
    var extra: String? = null      // تفاصيل إضافية (نوع استعلام DNS، العناوين المرجعة...)

    val blocked get() = reason != null
    val active get() = end == 0L && reason == null

    fun view() = ConnView(id, uid, app, proto, ip, port, domain, start, end, up, down, reason, note,
        domainSource, count, hidden, screenOff, foreground, extra)
}

data class ConnView(
    val id: Long, val uid: Int, val app: String, val proto: String, val ip: String, val port: Int,
    val domain: String?, val start: Long, val end: Long, val up: Long, val down: Long,
    val reason: String?, val note: String?, val domainSource: String, val count: Int,
    val hidden: Boolean, val screenOff: Boolean, val foreground: String?, val extra: String?
) {
    val blocked get() = reason != null
    val active get() = end == 0L && reason == null
    val target get() = domain ?: ip
}

/** إحصائيات تطبيق خلال الجلسة. */
data class AppStat(
    val uid: Int, val app: String, val conns: Int, val blocked: Int, val hidden: Int,
    val up: Long, val down: Long, val lastSeen: Long, val domains: List<String>
)

private class Agg(val uid: Int, val app: String) {
    var conns = 0; var blocked = 0; var hidden = 0; var up = 0L; var down = 0L; var last = 0L
    val domains = LinkedHashMap<String, Int>()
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

    class Totals(val total: Long = 0, val blocked: Long = 0, val hidden: Long = 0, val active: Int = 0,
                 val dns: Long = 0, val ads: Long = 0)
    private val _totals = MutableStateFlow(Totals())
    val totals: StateFlow<Totals> = _totals
    private var tTotal = 0L; private var tBlocked = 0L; private var tHidden = 0L; private var tDns = 0L; private var tAds = 0L

    @Synchronized fun newId() = nextId++

    /** يضيف سجل. للمحظور المتكرر نزيد العداد على السجل السابق بدل ما نضيف جديد. */
    @Synchronized
    fun add(c: Conn): Conn {
        tTotal++
        if (c.blocked) tBlocked++
        if (c.hidden) tHidden++
        if (c.proto == "DNS") tDns++
        if (c.reason == "إعلانات / تتبع") tAds++
        val a = agg.getOrPut(c.uid) { Agg(c.uid, c.app) }
        a.conns++; if (c.blocked) a.blocked++; if (c.hidden) a.hidden++; a.last = c.start
        c.domain?.let { a.domains[it] = (a.domains[it] ?: 0) + 1 }
        dirty = true
        if (c.blocked) {
            val dup = buf.take(60).firstOrNull {
                it.blocked && it.uid == c.uid && it.reason == c.reason && it.port == c.port &&
                    (it.domain ?: it.ip) == (c.domain ?: c.ip) && c.start - it.start < 30_000
            }
            if (dup != null) { dup.count++; return dup }
        }
        buf.addFirst(c)
        while (buf.size > MAX) buf.removeLast()
        return c
    }

    @Synchronized
    fun domainFound(c: Conn, d: String) {
        agg[c.uid]?.let { it.domains[d] = (it.domains[d] ?: 0) + 1 }
        dirty = true
    }

    @Synchronized
    fun bytes(c: Conn, up: Int, down: Int) {
        c.up += up; c.down += down
        agg[c.uid]?.let { it.up += up; it.down += down }
        dirty = true
    }

    @Synchronized fun touch() { dirty = true }

    /** اتصال كان مسموح وبعدين انحظر (SNI، CNAME مخفي، تغيير قاعدة). */
    @Synchronized
    fun blockedLater(c: Conn) {
        tBlocked++
        if (c.reason == "إعلانات / تتبع") tAds++
        agg[c.uid]?.let { it.blocked++ }
        dirty = true
    }

    /** ينشر نسخة جديدة للواجهة. يستدعيه المحرك كل ~700ms. */
    @Synchronized
    fun publish(force: Boolean = false) {
        if (!dirty && !force) return
        dirty = false
        _entries.value = buf.map { it.view() }
        _apps.value = agg.values.map {
            AppStat(it.uid, it.app, it.conns, it.blocked, it.hidden, it.up, it.down, it.last,
                it.domains.entries.sortedByDescending { e -> e.value }.take(300).map { e -> e.key })
        }.sortedByDescending { it.lastSeen }
        _totals.value = Totals(tTotal, tBlocked, tHidden, buf.count { it.active }, tDns, tAds)
    }

    @Synchronized
    fun clear() {
        buf.clear(); agg.clear()
        tTotal = 0; tBlocked = 0; tHidden = 0; tDns = 0; tAds = 0
        dirty = true; publish()
    }
}

package com.dedgurd.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.util.Calendar
import java.util.concurrent.LinkedBlockingQueue

/** السجل الدائم: كل اتصال ينحفظ بقاعدة بيانات على الجهاز ويبقى بعد إعادة التشغيل. */
object History {
    private lateinit var db: SQLiteDatabase
    private val queue = LinkedBlockingQueue<ContentValues>()
    @Volatile private var started = false

    private class Helper(ctx: Context) : SQLiteOpenHelper(ctx, "history.db", null, 2) {
        override fun onCreate(d: SQLiteDatabase) {
            d.execSQL("""CREATE TABLE conn(
                id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, dur INTEGER, uid INTEGER, app TEXT,
                proto TEXT, domain TEXT, ip TEXT, port INTEGER, cc TEXT, org TEXT, company TEXT,
                category TEXT, tracker INTEGER, up INTEGER, down INTEGER, reason TEXT, hidden INTEGER,
                screen_off INTEGER, fg TEXT, net TEXT, tls TEXT, plain INTEGER, http TEXT, flags TEXT)""")
            d.execSQL("CREATE INDEX i_ts ON conn(ts)")
            d.execSQL("CREATE INDEX i_uid ON conn(uid, ts)")
        }
        override fun onUpgrade(d: SQLiteDatabase, o: Int, n: Int) {
            if (o < 2) runCatching { d.execSQL("ALTER TABLE conn ADD COLUMN flags TEXT") }
        }
    }

    fun init(ctx: Context) {
        if (started) return
        started = true
        db = Helper(ctx.applicationContext).writableDatabase
        db.enableWriteAheadLogging()
        ConnLog.onFinished = { c -> record(c) }
        Thread({ writer() }, "dedgurd-db").apply { isDaemon = true; start() }
        Thread({ runCatching { prune(Prefs.historyDays) } }, "dedgurd-prune").apply { isDaemon = true; start() }
    }

    private fun record(c: Conn) {
        queue.offer(ContentValues().apply {
            put("ts", c.start); put("dur", if (c.end > 0) c.end - c.start else 0)
            put("uid", c.uid); put("app", c.app); put("proto", c.proto); put("domain", c.domain)
            put("ip", c.ip); put("port", c.port); put("cc", c.cc); put("org", c.org)
            put("company", c.company); put("category", c.category); put("tracker", if (c.tracker) 1 else 0)
            put("up", c.up); put("down", c.down); put("reason", c.reason)
            put("hidden", if (c.hidden) 1 else 0); put("screen_off", if (c.screenOff) 1 else 0)
            put("fg", c.foreground); put("net", c.net); put("tls", c.tls)
            put("plain", if (c.plain) 1 else 0); put("http", c.http)
            put("flags", if (c.flags.isEmpty()) null else c.flags.joinToString("|"))
        })
    }

    private fun writer() {
        val batch = ArrayList<ContentValues>()
        while (true) {
            try {
                batch.add(queue.take())
                queue.drainTo(batch, 500)
                db.beginTransaction()
                try {
                    for (v in batch) db.insert("conn", null, v)
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
                batch.clear()
                Thread.sleep(400)
            } catch (_: InterruptedException) { return } catch (_: Exception) { batch.clear() }
        }
    }

    fun prune(days: Int) {
        if (!started) return
        db.delete("conn", "ts < ?", arrayOf((System.currentTimeMillis() - days * 86400_000L).toString()))
    }

    fun clear() { if (started) db.delete("conn", null, null) }

    fun count(): Long = if (!started) 0 else
        db.rawQuery("SELECT COUNT(*) FROM conn", null).use { if (it.moveToFirst()) it.getLong(0) else 0 }

    fun sizeBytes(ctx: Context): Long = File(ctx.getDatabasePath("history.db").path).length()

    // ------------------------------------------------------------------ تحليلات

    /** نشاط تطبيق حسب ساعات اليوم (آخر N يوم): عدد الاتصالات لكل ساعة + كم منها خفي. */
    fun hourly(uid: Int?, days: Int = 7): Array<IntArray> {
        val out = Array(24) { IntArray(2) }
        if (!started) return out
        val since = System.currentTimeMillis() - days * 86400_000L
        val sql = "SELECT ts, hidden FROM conn WHERE ts > ?" + if (uid != null) " AND uid = ?" else ""
        val args = if (uid != null) arrayOf(since.toString(), uid.toString()) else arrayOf(since.toString())
        val cal = Calendar.getInstance()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                cal.timeInMillis = c.getLong(0)
                val h = cal.get(Calendar.HOUR_OF_DAY)
                out[h][0]++
                if (c.getInt(1) == 1) out[h][1]++
            }
        }
        return out
    }

    /** اتصالات لكل يوم (آخر N يوم): [مسموح، محظور]. */
    fun daily(uid: Int?, days: Int = 14): List<Triple<Long, Int, Int>> {
        if (!started) return emptyList()
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.DAY_OF_YEAR, -(days - 1))
        val start = cal.timeInMillis
        val allowed = IntArray(days); val blocked = IntArray(days)
        val sql = "SELECT ts, reason IS NOT NULL FROM conn WHERE ts >= ?" + if (uid != null) " AND uid = ?" else ""
        val args = if (uid != null) arrayOf(start.toString(), uid.toString()) else arrayOf(start.toString())
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val d = ((c.getLong(0) - start) / 86400_000L).toInt()
                if (d in 0 until days) { if (c.getInt(1) == 1) blocked[d]++ else allowed[d]++ }
            }
        }
        return (0 until days).map { Triple(start + it * 86400_000L, allowed[it], blocked[it]) }
    }

    data class Group(val key: String, val label: String, val conns: Int, val blocked: Int, val bytes: Long, val apps: Int)

    private fun group(col: String, extraWhere: String, days: Int, uid: Int?): List<Group> {
        if (!started) return emptyList()
        val since = System.currentTimeMillis() - days * 86400_000L
        val w = "ts > ? AND $col IS NOT NULL AND $col != ''" + extraWhere + if (uid != null) " AND uid = ?" else ""
        val args = if (uid != null) arrayOf(since.toString(), uid.toString()) else arrayOf(since.toString())
        val sql = "SELECT $col, COUNT(*), SUM(reason IS NOT NULL), SUM(up + down), COUNT(DISTINCT uid) FROM conn WHERE $w GROUP BY $col ORDER BY COUNT(*) DESC LIMIT 200"
        val out = ArrayList<Group>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) out += Group(c.getString(0), c.getString(0), c.getInt(1), c.getInt(2), c.getLong(3), c.getInt(4))
        }
        return out
    }

    fun countries(days: Int, uid: Int? = null) = group("cc", " AND proto != 'DNS'", days, uid)
        .map { it.copy(label = Geo.countryName(it.key)) }
    fun companies(days: Int, uid: Int? = null) = group("company", "", days, uid)
    fun trackers(days: Int, uid: Int? = null) = group("company", " AND tracker = 1", days, uid)
    fun orgs(days: Int, uid: Int? = null) = group("org", " AND proto != 'DNS'", days, uid)
    fun domains(days: Int, uid: Int? = null) = group("domain", "", days, uid)

    /** عدد مرات كل مؤشر مشبوه، وعدد التطبيقات. */
    fun flagCounts(days: Int, uid: Int? = null): List<Group> {
        if (!started) return emptyList()
        val since = System.currentTimeMillis() - days * 86400_000L
        val sql = "SELECT flags, uid FROM conn WHERE ts > ? AND flags IS NOT NULL" + if (uid != null) " AND uid = ?" else ""
        val args = if (uid != null) arrayOf(since.toString(), uid.toString()) else arrayOf(since.toString())
        val cnt = HashMap<String, Int>(); val apps = HashMap<String, HashSet<Int>>()
        db.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) for (f in c.getString(0).split('|')) {
                cnt[f] = (cnt[f] ?: 0) + 1; apps.getOrPut(f) { HashSet() }.add(c.getInt(1))
            }
        }
        return cnt.entries.sortedByDescending { it.value }.map { Group(it.key, it.key, it.value, 0, 0, apps[it.key]?.size ?: 0) }
    }

    /** التطبيقات الأكثر بمؤشرات مشبوهة. */
    fun suspiciousApps(days: Int): List<Group> {
        if (!started) return emptyList()
        val since = System.currentTimeMillis() - days * 86400_000L
        val out = ArrayList<Group>()
        db.rawQuery("SELECT uid, app, COUNT(*), SUM(reason IS NOT NULL), SUM(up+down) FROM conn WHERE ts > ? AND flags IS NOT NULL GROUP BY uid ORDER BY COUNT(*) DESC LIMIT 50",
            arrayOf(since.toString())).use { c ->
            while (c.moveToNext()) out += Group(c.getInt(0).toString(), c.getString(1) ?: "?", c.getInt(2), c.getInt(3), c.getLong(4), 1)
        }
        return out
    }

    /** ملخص سلوك كل تطبيق (للكشف عن المراقبة). */
    class Behave(val uid: Int, val app: String) {
        var conns = 0; var hidden = 0; var hiddenUp = 0L; var screenOffUp = 0L; var night = 0
        var beacon = 0; var dga = 0; var tunnel = 0; var notTls = 0; var directIp = 0; var upload = 0; var trackers = 0
        var threat = 0; var lan = 0; var leak = 0; var tor = 0; var vpn = 0
        var first = Long.MAX_VALUE; var last = 0L
        val beaconTargets = LinkedHashSet<String>()
        val countries = LinkedHashSet<String>()
    }

    fun behaviorSummary(days: Int): Map<Int, Behave> {
        val out = HashMap<Int, Behave>()
        if (!started) return out
        val since = System.currentTimeMillis() - days * 86400_000L
        val cal = Calendar.getInstance()
        db.rawQuery("SELECT uid, app, ts, up, hidden, screen_off, flags, domain, ip, cc, tracker FROM conn WHERE ts > ? AND uid >= 10000",
            arrayOf(since.toString())).use { c ->
            while (c.moveToNext()) {
                val b = out.getOrPut(c.getInt(0)) { Behave(c.getInt(0), c.getString(1) ?: "?") }
                val ts = c.getLong(2); val up = c.getLong(3); val hid = c.getInt(4) == 1; val off = c.getInt(5) == 1
                b.conns++; if (hid) { b.hidden++; b.hiddenUp += up }; if (off) b.screenOffUp += up
                if (ts < b.first) b.first = ts; if (ts > b.last) b.last = ts
                cal.timeInMillis = ts
                if (off && cal.get(Calendar.HOUR_OF_DAY) < 6) b.night++
                if (c.getInt(10) == 1) b.trackers++
                c.getString(9)?.let { if (it != "--") b.countries.add(it) }
                val fl = c.getString(6) ?: continue
                if (Behavior.BEACON in fl) { b.beacon++; b.beaconTargets.add(c.getString(7) ?: c.getString(8) ?: "?") }
                if (Behavior.DGA in fl) b.dga++
                if (Behavior.TUNNEL in fl) b.tunnel++
                if (Behavior.NOT_TLS in fl) b.notTls++
                if (Behavior.DIRECT_IP in fl && hid) b.directIp++
                if (Behavior.UPLOAD in fl) b.upload++
                if (Behavior.THREAT in fl) b.threat++
                if (Behavior.LAN_SCAN in fl) b.lan++
                if (Behavior.LEAK in fl) b.leak++
                if (Behavior.TOR in fl) b.tor++
                if (Behavior.VPN in fl) b.vpn++
            }
        }
        return out
    }

    /** أقدم سجل محفوظ (حتى نعرف كم يوم بيانات عندنا). */
    fun oldest(): Long = if (!started) 0L else
        db.rawQuery("SELECT MIN(ts) FROM conn", null).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L }

    /** الدول اللي سبق واتصل بيها كل تطبيق (حتى ننبه على دولة جديدة). */
    fun knownCountries(): HashMap<Int, HashSet<String>> {
        val m = HashMap<Int, HashSet<String>>()
        if (!started) return m
        db.rawQuery("SELECT DISTINCT uid, cc FROM conn WHERE cc IS NOT NULL AND cc != '--'", null).use { c ->
            while (c.moveToNext()) m.getOrPut(c.getInt(0)) { HashSet() }.add(c.getString(1))
        }
        return m
    }

    /** يصدّر السجل كملف CSV. */
    fun exportCsv(ctx: Context, days: Int): File {
        val f = File(ctx.cacheDir, "exports").apply { mkdirs() }.let { File(it, "DeDGURD-history.csv") }
        val since = System.currentTimeMillis() - days * 86400_000L
        f.bufferedWriter().use { w ->
            w.write("\uFEFF")
            w.write("time,app,uid,protocol,domain,ip,port,country,network_owner,company,category,tracker,upload,download,duration_ms,blocked_reason,hidden,screen_off,foreground,net,tls,plain_http,http,suspicious_flags\n")
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
            db.rawQuery("SELECT ts,app,uid,proto,domain,ip,port,cc,org,company,category,tracker,up,down,dur,reason,hidden,screen_off,fg,net,tls,plain,http,flags FROM conn WHERE ts > ? ORDER BY ts",
                arrayOf(since.toString())).use { c ->
                while (c.moveToNext()) {
                    val cols = ArrayList<String>()
                    cols += fmt.format(java.util.Date(c.getLong(0)))
                    for (i in 1 until c.columnCount) cols += c.getString(i) ?: ""
                    w.write(cols.joinToString(",") { v -> if (v.any { it == ',' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v })
                    w.write("\n")
                }
            }
        }
        return f
    }
}

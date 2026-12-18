package com.dedgurd.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * سياج النطاقات لكل تطبيق:
 *  - مرحلة التعلم (افتراضياً 3 أيام): نسجل كل جهة يتصل بيها التطبيق (حسب النطاق الأساسي).
 *  - بعدها ينقفل: أي جهة جديدة تنحظر، وأي اتصال بدون اسم (IP مباشر أو TLS بلا اسم) ينحظر.
 * هيچ حتى برنامج تجسس جديد ما نعرفه ما يگدر يوصل لخادمه.
 */
object Fence {
    class Entry(val pkg: String, var since: Long, val domains: LinkedHashSet<String>, var locked: Boolean)

    private lateinit var file: File
    private val map = HashMap<String, Entry>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version
    private var dirty = false

    @Synchronized
    fun init(ctx: Context) {
        file = File(ctx.filesDir, "fence.json")
        runCatching {
            if (!file.exists()) return@runCatching
            val o = JSONObject(file.readText())
            o.keys().forEach { k ->
                val e = o.getJSONObject(k)
                val a = e.getJSONArray("d")
                map[k] = Entry(k, e.getLong("s"), LinkedHashSet((0 until a.length()).map { a.getString(it) }), e.optBoolean("l"))
            }
        }.onFailure { Crash.error("fence-load", it) }
    }

    @Synchronized fun get(pkg: String): Entry? = map[pkg]?.also { refresh(it) }

    private fun refresh(e: Entry) {
        if (!e.locked && System.currentTimeMillis() - e.since >= Prefs.fenceDays * 86400_000L) { e.locked = true; dirty = true; save() }
    }

    /** تفعيل السياج: يبدأ التعلم من الآن. */
    @Synchronized
    fun enable(pkg: String) {
        if (map.containsKey(pkg)) return
        map[pkg] = Entry(pkg, System.currentTimeMillis(), LinkedHashSet(), false)
        dirty = true; save()
    }

    @Synchronized fun disable(pkg: String) { map.remove(pkg); dirty = true; save() }

    @Synchronized fun lockNow(pkg: String) { map[pkg]?.let { it.locked = true; dirty = true; save() } }

    @Synchronized fun relearn(pkg: String) { map[pkg]?.let { it.locked = false; it.since = System.currentTimeMillis(); it.domains.clear(); dirty = true; save() } }

    @Synchronized fun allow(pkg: String, domain: String) { map[pkg]?.let { it.domains.add(Behavior.registrable(domain.lowercase())); dirty = true; save() } }

    @Synchronized fun remove(pkg: String, domain: String) { map[pkg]?.let { it.domains.remove(domain); dirty = true; save() } }

    /**
     * يرجع سبب الحظر أو null. أثناء التعلم يضيف النطاق ويرجع null.
     * domain = null يعني اتصال بدون اسم.
     */
    @Synchronized
    fun check(pkgs: Array<String>, domain: String?): String? {
        for (p in pkgs) {
            val e = map[p] ?: continue
            refresh(e)
            if (domain == null) return if (e.locked) "خارج السياج: اتصال بدون اسم" else null
            val reg = Behavior.registrable(domain.lowercase().trimEnd('.'))
            if (!e.locked) { if (e.domains.add(reg)) { dirty = true; if (e.domains.size % 10 == 0) save() }; return null }
            if (reg !in e.domains) return "خارج سياج التطبيق ($reg)"
        }
        return null
    }

    @Synchronized fun active(pkgs: Array<String>) = pkgs.any { map.containsKey(it) }
    @Synchronized fun lockedFor(pkgs: Array<String>) = pkgs.any { map[it]?.let { e -> refresh(e); e.locked } == true }

    @Synchronized
    fun save() {
        if (!dirty || !::file.isInitialized) return
        dirty = false
        runCatching {
            val o = JSONObject()
            map.values.forEach { e -> o.put(e.pkg, JSONObject().put("s", e.since).put("l", e.locked).put("d", JSONArray(e.domains.toList()))) }
            val tmp = File(file.parentFile, "fence.tmp"); tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) { file.writeText(o.toString()); tmp.delete() }
        }.onFailure { Crash.error("fence-save", it) }
        _version.value++
    }
}

/** كشف مسح الشبكة المحلية: تطبيق يتصل بأجهزة محلية كثيرة خلال دقيقة. */
object LanScan {
    private val seen = HashMap<Int, ArrayDeque<Pair<Long, String>>>()
    private val flagged = HashMap<Int, Long>()

    /** يرجع عدد الأجهزة المحلية المختلفة خلال آخر 60 ثانية إذا تعدى الحد، وإلا 0. */
    fun observe(uid: Int, ip: String, now: Long): Int {
        if (!Behavior.isPrivate(ip) || ip.startsWith("10.111.222.")) return 0
        val q = seen.getOrPut(uid) { ArrayDeque() }
        q.addLast(now to ip)
        while (q.isNotEmpty() && now - q.first().first > 60_000) q.removeFirst()
        while (q.size > 300) q.removeFirst()
        val distinct = q.map { it.second }.toSet().size
        if (distinct >= 8 && now - (flagged[uid] ?: 0L) > 10 * 60_000L) { flagged[uid] = now; return distinct }
        return 0
    }
}

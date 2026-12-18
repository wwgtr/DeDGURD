package com.dedgurd.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * عدّاد استهلاك يومي لكل تطبيق ولكل نوع شبكة، يحسبه المحرك نفسه بدقة (بايت ببايت).
 * ينحفظ على القرص كل 20 ثانية حتى يبقى بعد إعادة التشغيل، وينصفر بنص الليل.
 */
object Budgets {
    private lateinit var file: File
    private var day = ""
    private val wifi = HashMap<Int, Long>()
    private val mobile = HashMap<Int, Long>()
    private val exceeded = HashSet<Int>()
    private var dirty = false
    private var lastSave = 0L
    private val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)

    /** يستدعى لما تطبيق يتجاوز ميزانيته (uid، اسم الشبكة). */
    @Volatile var onExceeded: ((Int, Boolean) -> Unit)? = null

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    @Synchronized
    fun init(ctx: Context) {
        file = File(ctx.filesDir, "budgets.json")
        day = fmt.format(Date())
        runCatching {
            if (!file.exists()) return@runCatching
            val o = JSONObject(file.readText())
            if (o.optString("day") != day) return@runCatching
            o.optJSONObject("w")?.let { w -> w.keys().forEach { k -> wifi[k.toInt()] = w.getLong(k) } }
            o.optJSONObject("m")?.let { m -> m.keys().forEach { k -> mobile[k.toInt()] = m.getLong(k) } }
        }
    }

    private fun rollover() {
        val d = fmt.format(Date())
        if (d != day) { day = d; wifi.clear(); mobile.clear(); exceeded.clear(); dirty = true; _version.value++ }
    }

    /** يضيف بايتات لاستهلاك التطبيق اليوم. */
    @Synchronized
    fun add(uid: Int, bytes: Long, onWifi: Boolean) {
        if (uid < 0 || bytes <= 0 || !::file.isInitialized) return
        rollover()
        val m = if (onWifi) wifi else mobile
        val v = (m[uid] ?: 0L) + bytes
        m[uid] = v
        dirty = true
        val limit = Rules.snap.budgetFor(uid, onWifi)
        if (limit > 0 && v >= limit && exceeded.add(uid * 2 + if (onWifi) 1 else 0)) {
            _version.value++
            onExceeded?.invoke(uid, onWifi)
        }
        val now = System.currentTimeMillis()
        if (now - lastSave > 20_000) save()
    }

    @Synchronized
    fun used(uid: Int, onWifi: Boolean): Long { rollover(); return (if (onWifi) wifi else mobile)[uid] ?: 0L }

    /** هل التطبيق تجاوز ميزانيته على الشبكة الحالية؟ */
    @Synchronized
    fun over(uid: Int, onWifi: Boolean): Boolean {
        rollover()
        val limit = Rules.snap.budgetFor(uid, onWifi)
        return limit > 0 && ((if (onWifi) wifi else mobile)[uid] ?: 0L) >= limit
    }

    /** يصفر عداد تطبيق (مثلاً لما المستخدم يرفع الحد أو يسمح مؤقتاً). */
    @Synchronized
    fun reset(uid: Int) {
        wifi.remove(uid); mobile.remove(uid); exceeded.remove(uid * 2); exceeded.remove(uid * 2 + 1)
        dirty = true; save(); _version.value++
    }

    @Synchronized
    fun save() {
        if (!dirty || !::file.isInitialized) return
        lastSave = System.currentTimeMillis()
        dirty = false
        runCatching {
            val o = JSONObject().put("day", day)
                .put("w", JSONObject().apply { wifi.forEach { (k, v) -> put(k.toString(), v) } })
                .put("m", JSONObject().apply { mobile.forEach { (k, v) -> put(k.toString(), v) } })
            val tmp = File(file.parentFile, "budgets.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) { file.writeText(o.toString()); tmp.delete() }
        }.onFailure { Crash.error("budgets-save", it) }
    }
}

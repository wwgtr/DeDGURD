package com.dedgurd.app.data

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.dedgurd.app.DeDApp
import com.dedgurd.app.R
import com.dedgurd.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * أشعة التطبيق: نسجل كل شي يسويه تطبيق خلال أول N ثانية من فتحه،
 * ونطلع تقرير مفصل (متتبعين، دول، شركات، بيانات، خط زمني) ينحفظ وينشارك كصورة.
 */
object XRay {
    data class Event(val t: Long, val proto: String, val target: String, val company: String?, val tracker: Boolean,
                     val cc: String?, val blocked: Boolean, val up: Long, val down: Long, val flags: List<String>)

    data class Report(
        val id: Long, val uid: Int, val pkg: String, val label: String, val start: Long, val seconds: Int,
        val events: List<Event>, val dns: Int
    ) {
        val conns get() = events.filter { it.proto != "DNS" }
        val domains get() = events.map { it.target }.distinct()
        val trackers get() = events.filter { it.tracker }.mapNotNull { it.company }.distinct()
        val companies get() = events.mapNotNull { it.company }.distinct()
        val countries get() = events.mapNotNull { it.cc }.filter { it != "--" }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }
        val up get() = events.sumOf { it.up }
        val down get() = events.sumOf { it.down }
        val blocked get() = events.count { it.blocked }
        val firstMs get() = events.minOfOrNull { it.t } ?: -1L
        val trackersEarly get() = events.filter { it.tracker && it.t <= 10_000 }.mapNotNull { it.company }.distinct()
        val flags get() = events.flatMap { it.flags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }

        /** تقييم بسيط من 100 للتقرير. */
        val score: Int get() {
            var v = 100
            v -= minOf(trackers.size * 7, 42)
            v -= minOf(trackersEarly.size * 4, 16)
            v -= minOf(countries.size * 2, 10)
            if (events.any { it.flags.contains(Behavior.PLAIN) }) v -= 10
            v -= minOf(flags.sumOf { it.second } * 2, 16)
            return v.coerceIn(0, 100)
        }

        fun toJson(): JSONObject = JSONObject().put("id", id).put("uid", uid).put("pkg", pkg).put("label", label)
            .put("start", start).put("seconds", seconds).put("dns", dns)
            .put("events", JSONArray().apply {
                events.forEach { e ->
                    put(JSONObject().put("t", e.t).put("p", e.proto).put("x", e.target).put("c", e.company ?: JSONObject.NULL)
                        .put("tr", e.tracker).put("cc", e.cc ?: JSONObject.NULL).put("b", e.blocked).put("u", e.up).put("d", e.down)
                        .put("f", JSONArray(e.flags)))
                }
            })

        companion object {
            fun fromJson(o: JSONObject): Report {
                val a = o.getJSONArray("events")
                val ev = (0 until a.length()).map { i ->
                    val e = a.getJSONObject(i)
                    val f = e.optJSONArray("f")
                    Event(e.getLong("t"), e.getString("p"), e.getString("x"), e.optString("c").takeIf { !e.isNull("c") && it.isNotEmpty() },
                        e.optBoolean("tr"), e.optString("cc").takeIf { !e.isNull("cc") && it.isNotEmpty() }, e.optBoolean("b"),
                        e.optLong("u"), e.optLong("d"), (0 until (f?.length() ?: 0)).map { j -> f!!.getString(j) })
                }
                return Report(o.getLong("id"), o.getInt("uid"), o.getString("pkg"), o.getString("label"),
                    o.getLong("start"), o.getInt("seconds"), ev, o.optInt("dns"))
            }
        }
    }

    data class Session(val uid: Int, val pkg: String, val label: String, val start: Long, val seconds: Int)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + Crash.coroutineHandler)
    private var job: Job? = null
    private lateinit var dir: File

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session
    private val _elapsed = MutableStateFlow(0)
    val elapsed: StateFlow<Int> = _elapsed
    private val _reports = MutableStateFlow<List<Report>>(emptyList())
    val reports: StateFlow<List<Report>> = _reports

    private const val NID = 90001

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "xray").apply { mkdirs() }
        scope.launch {
            val list = dir.listFiles { f -> f.name.endsWith(".json") }?.sortedByDescending { it.lastModified() }.orEmpty()
            list.drop(40).forEach { it.delete() }
            _reports.value = list.take(40).mapNotNull { f -> runCatching { Report.fromJson(JSONObject(f.readText())) }.getOrNull() }
        }
    }

    fun find(id: Long) = _reports.value.firstOrNull { it.id == id }

    /** يبدأ جلسة أشعة: يفتح التطبيق ويسجل لمدة [seconds]. */
    fun start(ctx: Context, pkg: String, seconds: Int): Boolean {
        if (_session.value != null) return false
        val app = ctx.applicationContext
        val pm = app.packageManager
        val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return false
        val label = ai.loadLabel(pm).toString()
        val s = Session(ai.uid, pkg, label, System.currentTimeMillis(), seconds)
        _session.value = s
        _elapsed.value = 0
        pm.getLaunchIntentForPackage(pkg)?.let { runCatching { app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        job = scope.launch {
            while (isActive && _elapsed.value < seconds) {
                notifyProgress(app, s, _elapsed.value)
                delay(1000)
                _elapsed.value = _elapsed.value + 1
            }
            finish(app)
        }
        return true
    }

    fun cancel(ctx: Context) {
        job?.cancel(); job = null
        _session.value = null
        ctx.getSystemService(NotificationManager::class.java).cancel(NID)
    }

    /** ينهي الجلسة مبكراً ويطلع التقرير بالبيانات اللي انجمعت. */
    fun stopNow(ctx: Context) {
        val app = ctx.applicationContext
        job?.cancel(); job = null
        scope.launch { finish(app) }
    }

    private suspend fun finish(ctx: Context) {
        val s = _session.value ?: return
        delay(1200)   // نخلي آخر الاتصالات تنقفل وتنسجل
        ConnLog.publish(true)
        val end = s.start + _elapsed.value.coerceAtLeast(1) * 1000L + 1200
        val items = ConnLog.entries.value.filter { it.uid == s.uid && it.start >= s.start - 500 && it.start <= end }.sortedBy { it.start }
        val events = items.map { c ->
            Event(c.start - s.start, c.proto, c.target, c.company, c.tracker, c.cc, c.blocked,
                c.up, c.down, c.flags)
        }
        val r = Report(System.currentTimeMillis(), s.uid, s.pkg, s.label, s.start, _elapsed.value, events, items.count { it.proto == "DNS" })
        runCatching { File(dir, "${r.id}.json").writeText(r.toJson().toString()) }.onFailure { Crash.error("xray-save", it) }
        _reports.value = listOf(r) + _reports.value
        _session.value = null
        notifyDone(ctx, r)
    }

    fun delete(r: Report) {
        File(dir, "${r.id}.json").delete()
        _reports.value = _reports.value.filter { it.id != r.id }
    }

    private fun notifyProgress(ctx: Context, s: Session, sec: Int) {
        val n = Notification.Builder(ctx, DeDApp.CHANNEL_VPN)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("أشعة: ${s.label}")
            .setContentText("نسجل كل اتصالاته… باقي ${s.seconds - sec} ثانية")
            .setProgress(s.seconds, sec, false)
            .setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(ctx, NID, Intent(ctx, MainActivity::class.java)
                .putExtra("xray_live", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE))
            .build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(NID, n) }
    }

    private fun notifyDone(ctx: Context, r: Report) {
        val n = Notification.Builder(ctx, DeDApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("تقرير أشعة ${r.label} جاهز")
            .setContentText("${r.conns.size} اتصال  •  ${r.trackers.size} متتبع  •  ${r.countries.size} دولة")
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, NID + 1, Intent(ctx, MainActivity::class.java)
                .putExtra("xray", r.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(NID, n) }
    }
}

package com.dedgurd.app.data

import android.app.Notification
import android.app.NotificationManager
import android.app.admin.DeviceAdminReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.dedgurd.app.DeDApp
import com.dedgurd.app.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** حماية من الحذف: لازم تنشال صلاحية مدير الجهاز أولاً. */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "إذا شلت هذي الصلاحية، DeDGURD يصير ممكن ينحذف بسهولة. متأكد؟"
}

/** نسخ احتياطي واستعادة لكل القواعد والإعدادات. */
object Backup {
    fun export(ctx: Context): String {
        val o = JSONObject()
        val prefs = ctx.getSharedPreferences("dedgurd", Context.MODE_PRIVATE).all
        val p = JSONObject()
        for ((k, v) in prefs) {
            if (k.startsWith("pin_") || k == "seen_uids" || k == "root_granted") continue
            when (v) {
                is Set<*> -> p.put(k, JSONObject().put("t", "set").put("v", JSONArray(v.map { it.toString() })))
                is Boolean -> p.put(k, JSONObject().put("t", "b").put("v", v))
                is Int -> p.put(k, JSONObject().put("t", "i").put("v", v))
                is Long -> p.put(k, JSONObject().put("t", "l").put("v", v))
                is String -> p.put(k, JSONObject().put("t", "s").put("v", v))
            }
        }
        o.put("version", 1).put("time", System.currentTimeMillis()).put("prefs", p)
        File(ctx.filesDir, "fence.json").takeIf { it.exists() }?.let { o.put("fence", JSONObject(it.readText())) }
        val name = "DeDGURD-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".json"
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DeDGURD")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IllegalStateException("insert failed")
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(o.toString(2).toByteArray()) }
        return "Download/DeDGURD/$name"
    }

    fun import(ctx: Context, uri: Uri): String {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return "ما انقرى الملف"
        val o = JSONObject(text)
        val p = o.getJSONObject("prefs")
        val e = ctx.getSharedPreferences("dedgurd", Context.MODE_PRIVATE).edit()
        var n = 0
        p.keys().forEach { k ->
            val x = p.getJSONObject(k)
            when (x.getString("t")) {
                "set" -> { val a = x.getJSONArray("v"); e.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
                "b" -> e.putBoolean(k, x.getBoolean("v"))
                "i" -> e.putInt(k, x.getInt("v"))
                "l" -> e.putLong(k, x.getLong("v"))
                "s" -> e.putString(k, x.getString("v"))
            }
            n++
        }
        e.apply()
        o.optJSONObject("fence")?.let { File(ctx.filesDir, "fence.json").writeText(it.toString()); Fence.init(ctx) }
        Prefs.bump()
        return "انسترجعت $n إعداد"
    }
}

/** تقرير يومي بالإشعارات. */
object DailyReport {
    fun maybeSend(ctx: Context) {
        if (!Prefs.pflag("daily_report", true)) return
        val c = Calendar.getInstance()
        if (c.get(Calendar.HOUR_OF_DAY) < 21) return
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        if (Prefs.pstr("daily_sent") == today) return
        Prefs.setPstr("daily_sent", today)
        Thread {
            runCatching {
                val beh = History.behaviorSummary(1).values
                val worst = beh.maxByOrNull { it.hidden + it.beacon * 3 + it.threat * 10 }
                val up = beh.maxByOrNull { it.hiddenUp }
                val cc = History.countries(1).firstOrNull()
                val trk = History.trackers(1).size
                val text = buildString {
                    append("اليوم: ${beh.sumOf { it.conns }} اتصال من ${beh.size} تطبيق  •  $trk جهة تتبع")
                    worst?.let { if (it.hidden > 0) append("\nأكثر واحد بالخفاء: ${it.app} (${it.hidden} اتصال)") }
                    up?.let { if (it.hiddenUp > 0) append("\nأكثر رفع خفي: ${it.app} (${it.hiddenUp / 1024} KB)") }
                    cc?.let { append("\nأكثر دولة: ${it.label}") }
                }
                val n = Notification.Builder(ctx, DeDApp.CHANNEL_ALERTS).setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("تقرير DeDGURD اليومي").setContentText(text.lineSequence().first())
                    .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).build()
                ctx.getSystemService(NotificationManager::class.java).notify(95001, n)
            }.onFailure { Crash.error("daily", it) }
        }.start()
    }
}

/** وضع الجهاز النظيف: يقطع ويجمّد كل التطبيقات غير الضرورية، ويرجعها بضغطة. */
object CleanMode {
    suspend fun enable(ctx: Context): String {
        Prefs.killAll = true
        if (!Priv.available) return "انقطع النت عن الكل (التجميد يحتاج شيزوكو أو روت)"
        val keep = Prefs.set(Prefs.K_LOCK_ALLOW) + setOf(ctx.packageName)
        val apps = Apps.list.value.orEmpty().filter { !it.system && it.pkg !in keep && Priv.safePkg(it.pkg) }
        val done = ArrayList<String>()
        for (a in apps) if (Priv.sh("pm suspend ${a.pkg}").ok) done += a.pkg
        Prefs.setPstr("clean_suspended", done.joinToString(","))
        return "انقطع النت عن الكل وانجمد ${done.size} تطبيق"
    }

    suspend fun disable(): String {
        Prefs.killAll = false
        val list = Prefs.pstr("clean_suspended").split(',').filter { it.isNotBlank() && Priv.safePkg(it) }
        if (list.isNotEmpty() && Priv.available) Priv.sh(list.joinToString("; ") { "pm unsuspend $it" })
        Prefs.setPstr("clean_suspended", "")
        return "رجع كلشي طبيعي"
    }

    fun active() = Prefs.pstr("clean_suspended").isNotEmpty()
}

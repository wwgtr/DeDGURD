package com.dedgurd.app.vpn

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Process
import com.dedgurd.app.DeDApp
import com.dedgurd.app.R
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.Conn
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.ui.MainActivity

/** تنبيهات: تطبيق يتصل لأول مرة، واتصالات خفية بالخلفية. */
object Alerts {
    private var seen: MutableSet<Int>? = null
    private val lastHidden = HashMap<Int, Long>()

    fun onConn(ctx: Context, c: Conn) {
        if (c.uid < Process.FIRST_APPLICATION_UID) return
        val s = seen ?: Prefs.set("seen_uids").mapNotNull { it.toIntOrNull() }.toMutableSet().also { seen = it }
        if (c.uid !in s) {
            s.add(c.uid)
            Prefs.markSeen(c.uid)
            // أول دقيقتين بعد أول تشغيل: نسجل التطبيقات الموجودة بصمت حتى ما تنزل عشرات التنبيهات
            if (Prefs.notifyNew && System.currentTimeMillis() - Prefs.firstRun > 120_000) {
                show(ctx, c, "تطبيق يتصل بالإنترنت لأول مرة", newApp = true)
            }
            return
        }
        if (Prefs.notifyHidden && c.hidden && !c.blocked) {
            val now = System.currentTimeMillis()
            if (now - (lastHidden[c.uid] ?: 0L) > 10 * 60_000L) {
                lastHidden[c.uid] = now
                show(ctx, c, if (c.screenOff) "اتصال والشاشة مقفولة" else "اتصال خفي بالخلفية", newApp = false)
            }
        }
    }

    /** تطبيق رفع كمية كبيرة وهو بالخلفية أو والشاشة مقفولة. */
    fun upload(ctx: Context, c: Conn, bytes: Long) {
        val mb = "%.1f".format(bytes / 1048576.0)
        show(ctx, c, "رفع مشبوه: $mb ميگا بالخلفية", newApp = false, idOffset = 20000)
        Apps.packagesForUid(ctx, c.uid).firstOrNull()?.let { com.dedgurd.app.data.PrivMonitor.autoKill(it) }
    }

    private val lastSusp = HashMap<String, Long>()

    /** تطبيق خلّص ميزانية بياناته اليومية وانقطع. */
    fun budget(ctx: Context, uid: Int, wifi: Boolean) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val app = Apps.labelForUid(ctx, uid)
        val open = PendingIntent.getActivity(ctx, 80000 + uid % 20000,
            Intent(ctx, MainActivity::class.java).putExtra("uid", uid)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, DeDApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("$app خلّص ميزانيته اليومية")
            .setContentText("انقطع عن " + (if (wifi) "الواي فاي" else "بيانات الهاتف") + " لحد نص الليل")
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { nm.notify(80000 + uid % 20000, n) }
    }

    /** سلوك مخفي خطير: نبض دوري، نفق DNS، نطاق عشوائي، بروتوكول مموّه. */
    fun suspicious(ctx: Context, c: Conn) {
        if (c.uid < Process.FIRST_APPLICATION_UID || !Prefs.alertSuspicious) return
        val hit = c.flags.firstOrNull { it in SERIOUS } ?: return
        val key = "${c.uid}|$hit"
        val now = System.currentTimeMillis()
        if (now - (lastSusp[key] ?: 0L) < 30 * 60_000L) return
        lastSusp[key] = now
        show(ctx, c, "سلوك مشبوه: $hit", newApp = false, idOffset = 60000)
        Apps.packagesForUid(ctx, c.uid).firstOrNull()?.let { com.dedgurd.app.data.PrivMonitor.autoKill(it) }
    }

    private val SERIOUS = setOf(
        com.dedgurd.app.data.Behavior.THREAT, com.dedgurd.app.data.Behavior.BEACON, com.dedgurd.app.data.Behavior.TUNNEL,
        com.dedgurd.app.data.Behavior.DGA, com.dedgurd.app.data.Behavior.NOT_TLS, com.dedgurd.app.data.Behavior.LAN_SCAN,
        com.dedgurd.app.data.Behavior.TOR
    )

    private val lastLeak = HashMap<Int, Long>()

    /** تطبيق جديد انحظر لحظة تنصيبه. */
    fun newAppBlocked(ctx: Context, pkg: String, uid: Int) {
        val label = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).loadLabel(ctx.packageManager).toString() }.getOrDefault(pkg)
        val id = 110000 + uid % 20000
        val allow = PendingIntent.getBroadcast(ctx, id, Intent(ctx, ActionReceiver::class.java).setAction(ActionReceiver.ALLOW)
            .putExtra("uid", uid).putExtra("nid", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, DeDApp.CHANNEL_ALERTS).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("تطبيق جديد انحظر: $label").setContentText("ما يگدر يتصل بالإنترنت لحد ما تسمحله")
            .addAction(Notification.Action.Builder(null, "اسمح", allow).build()).setAutoCancel(true).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(id, n) }
    }

    /** تسريب بيانات شخصية مكشوف. */
    fun leak(ctx: Context, c: Conn, kinds: List<String>) {
        if (c.uid < Process.FIRST_APPLICATION_UID) return
        val now = System.currentTimeMillis()
        if (now - (lastLeak[c.uid] ?: 0L) < 10 * 60_000L) return
        lastLeak[c.uid] = now
        show(ctx, c, "${c.app} أرسل: " + kinds.joinToString("، "), newApp = false, idOffset = 100000)
    }

    /** تطبيق اتصل بدولة ما اتصل بيها قبل. */
    fun newCountry(ctx: Context, c: Conn) {
        val name = com.dedgurd.app.data.Geo.countryName(c.cc ?: "--")
        show(ctx, c, "${c.app} اتصل بدولة جديدة: $name", newApp = false, idOffset = 40000)
    }

    private fun show(ctx: Context, c: Conn, title: String, newApp: Boolean, idOffset: Int = 1000) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val id = idOffset + c.uid % 20000
        fun action(a: String, req: Int) = PendingIntent.getBroadcast(
            ctx, id * 4 + req,
            Intent(ctx, ActionReceiver::class.java).setAction(a).putExtra("uid", c.uid).putExtra("nid", id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val open = PendingIntent.getActivity(ctx, id,
            Intent(ctx, MainActivity::class.java).putExtra("uid", c.uid)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val target = (c.domain ?: c.ip) + ":" + c.port
        val owner = listOfNotNull(c.company ?: c.org, c.cc?.let { com.dedgurd.app.data.Geo.countryName(it) }).joinToString(" • ")
        val text = "${c.app}  ←  $target" + if (c.blocked) "  (محظور)" else ""
        val b = Notification.Builder(ctx, DeDApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(
                "${c.app}\n$target\n${c.proto}" + (if (owner.isNotEmpty()) "\n$owner" else "") +
                    (c.foreground?.let { "\nبالواجهة وقتها: $it" } ?: "")))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setGroup("dedgurd_alerts")
            .addAction(Notification.Action.Builder(null, "احظره", action(ActionReceiver.BLOCK, 0)).build())
        if (newApp) b.addAction(Notification.Action.Builder(null, "اسمح", action(ActionReceiver.ALLOW, 1)).build())
        runCatching { nm.notify(id, b.build()) }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val uid = i.getIntExtra("uid", -1)
        if (uid < 0) return
        val pkgs = Apps.packagesForUid(ctx, uid).toList()
        if (pkgs.isEmpty()) return
        when (i.action) {
            BLOCK -> Prefs.blockApp(pkgs, true)
            ALLOW -> Prefs.blockApp(pkgs, false)
        }
        ctx.getSystemService(NotificationManager::class.java).cancel(i.getIntExtra("nid", 0))
    }

    companion object {
        const val BLOCK = "com.dedgurd.BLOCK_APP"
        const val ALLOW = "com.dedgurd.ALLOW_APP"
    }
}

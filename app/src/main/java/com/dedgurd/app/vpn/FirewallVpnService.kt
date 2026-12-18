package com.dedgurd.app.vpn

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.ServiceCompat
import com.dedgurd.app.DeDApp
import com.dedgurd.app.R
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.Budgets
import com.dedgurd.app.data.Policy
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.Foreground
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.data.Rules
import com.dedgurd.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * خدمة جدار الحماية. كل تطبيقات الجهاز (عدا DeDGURD نفسه) تمر عبر واجهة VPN محلية
 * ومحرك [Engine] يقرر لكل اتصال. ما في سيرفر خارجي، كل شي يصير على الجهاز.
 */
class FirewallVpnService : VpnService() {

    private var tun: ParcelFileDescriptor? = null
    private var engine: Engine? = null
    private lateinit var net: NetState
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val pkgRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            Apps.invalidate(c)
            // حظر التطبيقات الجديدة فوراً لحظة تنصيبها (إذا مفعّل)
            val pkg = i.data?.schemeSpecificPart
            if (i.action == Intent.ACTION_PACKAGE_ADDED && !i.getBooleanExtra(Intent.EXTRA_REPLACING, false) &&
                pkg != null && Prefs.pflag("block_new_apps")) {
                Prefs.blockApp(listOf(pkg), true)
                runCatching {
                    val uid = c.packageManager.getApplicationInfo(pkg, 0).uid
                    Alerts.newAppBlocked(c, pkg, uid)
                }
            }
            onRulesChanged()
        }
    }

    private var lastScheduled: Set<String> = emptySet()
    private var lastSsid = ""

    private val tick = object : Runnable {
        override fun run() {
            updateNotification()
            // الجداول الزمنية: نفحص كل 5 ثواني إذا تغيرت الفترات الفعالة
            val now = runCatching { Policy.scheduledNow() }.getOrDefault(emptySet())
            if (now != lastScheduled) { lastScheduled = now; onRulesChanged() }
            val ss = Prefs.pstr("cur_ssid")
            if (ss != lastSsid) { lastSsid = ss; onRulesChanged() }
            com.dedgurd.app.data.DailyReport.maybeSend(this@FirewallVpnService)
            main.postDelayed(this, 5000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        net = NetState(this) { main.post { onRulesChanged() } }
        net.start()
        Foreground.start(this)
        com.dedgurd.app.data.PrivMonitor.start(this)
        registerReceiver(pkgRx, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED); addDataScheme("package")
        })
        scope.launch { Prefs.version.collect { onRulesChanged() } }
        scope.launch { Budgets.version.collect { engine?.requestReevaluate() } }
        scope.launch(Dispatchers.IO) { autoUpdate() }
        main.postDelayed(tick, 5000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.enabled = false
            shutdown()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this, NOTIF_ID, notification(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        Prefs.firstRun
        onRulesChanged()
        if (tun == null) startVpn()
        return START_STICKY
    }

    /** تحديث أسبوعي تلقائي لقوائم الإعلانات والتهديدات. */
    private suspend fun autoUpdate() {
        if (System.currentTimeMillis() - Prefs.lastAutoUpdate < 7 * 86400_000L) return
        kotlinx.coroutines.delay(30_000)
        var ok = false
        if (Prefs.blockLevel > 0) runCatching { com.dedgurd.app.data.Blocklist.download(); ok = true }
            .onFailure { com.dedgurd.app.data.Crash.error("auto-blocklist", it) }
        runCatching { com.dedgurd.app.data.Lists.update(); ok = true }.onFailure { com.dedgurd.app.data.Crash.error("auto-threats", it) }
        if (ok) Prefs.lastAutoUpdate = System.currentTimeMillis()
    }

    private fun startVpn() {
        val b = Builder()
            .setSession("DeDGURD")
            .setMtu(MTU)
            .setBlocking(true)
            .addAddress(VPN_ADDR4, 32)
            .addAddress(VPN_ADDR6, 128)
            .addRoute("0.0.0.0", 0)
            .addRoute("::", 0)
            .addDnsServer(DNS_FAKE)
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        runCatching { b.addDisallowedApplication(packageName) }
        b.setConfigureIntent(PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        val pfd = try { b.establish() } catch (e: Exception) { Log.e(TAG, "establish", e); null }
        if (pfd == null) { _running.value = false; return }
        tun = pfd
        engine = Engine(this, pfd).also { it.start() }
        _running.value = true
        updateNotification()
    }

    private fun onRulesChanged() {
        Rules.rebuild(this, net.onWifi, net.screenOn, net.roaming)
        com.dedgurd.app.data.PrivMonitor.requestSync(this)
        engine?.requestReevaluate()
        updateNotification()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, FirewallVpnService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val t = ConnLog.totals.value
        val s = Rules.snap
        val title = when {
            s.killAll -> "الإنترنت مقطوع عن الجهاز"
            s.lockdown -> "DeDGURD — وضع الإغلاق"
            else -> "DeDGURD يحمي جهازك"
        }
        val text = "${t.active} اتصال نشط  •  ${t.blocked} محظور  •  ${t.hidden} خفي"
        return Notification.Builder(this, DeDApp.CHANNEL_VPN)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply { if (!Prefs.pinSet()) addAction(Notification.Action.Builder(null, "إيقاف الحماية", stop).build()) }
            .build()
    }

    private fun updateNotification() {
        if (tun == null) return
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification()) }
    }

    private fun shutdown() {
        engine?.stop(); engine = null
        runCatching { tun?.close() }; tun = null
        _running.value = false
    }

    override fun onRevoke() {
        Prefs.enabled = false
        shutdown()
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        Budgets.save()
        com.dedgurd.app.data.Fence.save()
        runCatching { unregisterReceiver(pkgRx) }
        net.stop()
        Foreground.stop()
        scope.cancel()
        shutdown()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "DeDGURD"
        private const val NOTIF_ID = 1
        const val MTU = 1500
        const val ACTION_STOP = "com.dedgurd.STOP"
        const val VPN_ADDR4 = "10.111.222.1"
        const val VPN_ADDR6 = "fd00:de:d6::1"
        const val DNS_FAKE = "10.111.222.2"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running

        fun start(ctx: Context) {
            Prefs.enabled = true
            ctx.startForegroundService(Intent(ctx, FirewallVpnService::class.java))
        }

        fun stop(ctx: Context) {
            Prefs.enabled = false
            ctx.startService(Intent(ctx, FirewallVpnService::class.java).setAction(ACTION_STOP))
        }

        /** القواعد تتحدث تلقائياً عبر Prefs.version؛ هذا موجود للتوافق. */
        @Suppress("UNUSED_PARAMETER")
        fun reload(ctx: Context) {}
    }
}

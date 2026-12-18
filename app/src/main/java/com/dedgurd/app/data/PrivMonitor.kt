package com.dedgurd.app.data

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.dedgurd.app.DeDApp
import com.dedgurd.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * مراقب خلفي يشتغل مع الخدمة إذا عندنا شيزوكو أو روت:
 * يزامن جدار النواة وجدار النظام مع القواعد، يقرأ استخدام الحساسات، يكشف هجمات الشبكة،
 * ويعيد تطبيق الشهادة وملف hosts بعد الإقلاع.
 */
object PrivMonitor {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + Crash.coroutineHandler)
    private var job: Job? = null
    private var syncJob: Job? = null
    @Volatile var ssid: String? = null; private set
    private val _alerts = MutableStateFlow<List<RootPowers.NetAlert>>(emptyList())
    val alerts: StateFlow<List<RootPowers.NetAlert>> = _alerts
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (job?.isActive == true) return
        job = scope.launch {
            delay(3000)
            Priv.refresh()
            if (Priv.isRoot) {
                if (Prefs.pflag("system_ca")) RootPowers.injectSystemCa(app)
                if (Prefs.pflag("hosts_mounted")) RootPowers.mountHosts(app, true)
            }
            var tick = 0L
            while (isActive) {
                if (Priv.available) runCatching { cycle(app, tick) }.onFailure { Crash.error("priv-monitor", it) }
                tick++
                delay(30_000)
            }
        }
    }

    fun stop() { job?.cancel(); job = null }

    private suspend fun cycle(ctx: Context, tick: Long) {
        // اسم الواي فاي الحالي (لقواعد حسب الشبكة)
        val st = Priv.sh("cmd wifi status 2>/dev/null | grep -m1 'SSID'").out
        val s = Regex("SSID: \"?([^\",]+)\"?").find(st)?.groupValues?.get(1)?.takeIf { it != "<unknown ssid>" }
        if (s != ssid) { ssid = s; Prefs.setPstr("cur_ssid", s ?: "") }
        if (Prefs.pflag("sensors", true) && tick % 2 == 0L) Powers.pollOps()
        if (Prefs.pflag("net_watch", true) && tick % 2 == 1L) {
            val a = RootPowers.watch(ctx)
            if (a.isNotEmpty()) {
                _alerts.value = (a + _alerts.value).take(30)
                a.forEach { notify(ctx, it.title, it.detail) }
            }
        }
    }

    /** يزامن جدران الحماية مع القواعد (مع تأخير بسيط حتى ما يتكرر بسرعة). */
    fun requestSync(ctx: Context) {
        val app = ctx.applicationContext
        syncJob?.cancel()
        syncJob = scope.launch {
            delay(1500)
            if (!Priv.available) return@launch
            val msgs = ArrayList<String>()
            if (Priv.isRoot && Prefs.pflag("kernel_fw")) msgs += RootPowers.applyFirewall(app)
            if (Prefs.set(Prefs.K_SYS_FW).isNotEmpty() || Prefs.pstr("sys_fw_applied").isNotEmpty()) msgs += Powers.syncSystemFirewall()
            if (msgs.isNotEmpty()) _status.value = msgs.joinToString("\n")
        }
    }

    private fun notify(ctx: Context, title: String, text: String) {
        val n = Notification.Builder(ctx, DeDApp.CHANNEL_ALERTS).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(70000 + (title.hashCode() and 0xFFF), n) }
    }

    /** إيقاف إجباري تلقائي للتطبيقات المشبوهة (إذا مفعّل). */
    fun autoKill(pkg: String) {
        if (!Prefs.pflag("auto_kill") || !Priv.available) return
        scope.launch { Powers.forceStop(pkg) }
    }
}

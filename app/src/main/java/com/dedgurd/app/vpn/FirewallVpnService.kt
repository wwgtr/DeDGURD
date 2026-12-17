package com.dedgurd.app.vpn

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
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
import com.dedgurd.app.data.Blocklist
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.LogEntry
import com.dedgurd.app.data.Mode
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.data.Verdict
import com.dedgurd.app.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * جدار الحماية. وضعين:
 *  STRICT  — التطبيقات المحظورة تنحبس داخل الـ VPN وكل حزمها تنرمي (حظر كامل على مستوى IP، ما ينلف عليه).
 *  FILTER  — كل استعلامات DNS تمر علينا: حظر إعلانات + سجل نطاقات لكل تطبيق + حظر التطبيقات عبر DNS.
 */
class FirewallVpnService : VpnService() {

    private var tun: ParcelFileDescriptor? = null
    private var worker: Thread? = null
    @Volatile private var out: FileOutputStream? = null
    private val dnsPool = Executors.newFixedThreadPool(12)
    private lateinit var net: NetState
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var blockedPkgs: Set<String> = emptySet()
    @Volatile private var blockedUids: Set<Int> = emptySet()
    private var lastMode: Mode? = null
    private var lastBlocked: Set<String>? = null

    private val reloadRunnable = Runnable { apply() }

    override fun onCreate() {
        super.onCreate()
        net = NetState(this) { scheduleReload() }
        net.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.enabled = false
            shutdown(); stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this, 1, notification(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        if (intent?.action == ACTION_RELOAD) { lastMode = null; lastBlocked = null }
        apply()
        return START_STICKY
    }

    private fun scheduleReload() {
        main.removeCallbacks(reloadRunnable)
        main.postDelayed(reloadRunnable, 400)
    }

    /** يبني الواجهة من جديد فقط إذا تغير شي يأثر عليها. */
    @Synchronized
    private fun apply() {
        val mode = Prefs.mode
        val blocked = Prefs.blockedNow(net.onWifi, net.screenOn)
        blockedPkgs = blocked
        blockedUids = blocked.mapNotNull {
            runCatching { packageManager.getApplicationInfo(it, 0).uid }.getOrNull()
        }.toSet()
        // وضع الفلترة ما يحتاج إعادة بناء عند تغيير قائمة الحظر لأن القرار يصير وقت الاستعلام
        val needRebuild = tun == null || mode != lastMode || (mode == Mode.STRICT && blocked != lastBlocked)
        lastMode = mode; lastBlocked = blocked
        if (needRebuild) rebuild(mode, blocked)
        _running.value = tun != null
        updateNotification()
    }

    private fun rebuild(mode: Mode, blocked: Set<String>) {
        val b = Builder().setSession("DeDGURD").setMtu(1500).setBlocking(true)
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        b.setConfigureIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        )
        b.addAddress(VPN_ADDR4, 32)
        when (mode) {
            Mode.STRICT -> {
                b.addAddress(VPN_ADDR6, 128)
                b.addRoute("0.0.0.0", 0)
                b.addRoute("::", 0)
                // نطلع كل التطبيقات غير المحظورة من الـ VPN، فتظل المحظورة بس محبوسة
                val all = packageManager.getInstalledApplications(0).map { it.packageName }
                for (p in all) if (p !in blocked) runCatching { b.addDisallowedApplication(p) }
            }
            Mode.FILTER -> {
                b.addRoute(DNS_FAKE, 32)
                b.addDnsServer(DNS_FAKE)
                runCatching { b.addDisallowedApplication(packageName) }
            }
        }
        val newTun = try { b.establish() } catch (e: Exception) {
            Log.e(TAG, "establish failed", e); null
        }
        val oldTun = tun
        val oldWorker = worker
        tun = newTun
        runCatching { oldTun?.close() }
        oldWorker?.interrupt()
        if (newTun == null) { out = null; return }
        val output = FileOutputStream(newTun.fileDescriptor)
        out = output
        val input = FileInputStream(newTun.fileDescriptor)
        worker = Thread({ loop(input, output, mode) }, "dedgurd-tun").apply { start() }
    }

    private fun loop(input: FileInputStream, output: FileOutputStream, mode: Mode) {
        val buf = ByteArray(32767)
        while (!Thread.currentThread().isInterrupted) {
            val n = try { input.read(buf) } catch (e: Exception) { break }
            if (n <= 0) { if (n < 0) break else continue }
            val p = Packets.parse(buf, n) ?: continue
            try {
                if (mode == Mode.FILTER) onFilterPacket(buf, n, p, output)
                else onStrictPacket(p)
            } catch (e: Exception) { Log.w(TAG, "packet", e) }
        }
    }

    // ---------- STRICT: نسجل المحاولة ونرمي الحزمة ----------
    private fun onStrictPacket(p: Packets.Parsed) {
        if (p.proto != Packets.PROTO_TCP && p.proto != Packets.PROTO_UDP) return
        val uid = ownerUid(p)
        val proto = if (p.proto == Packets.PROTO_TCP) "TCP" else "UDP"
        ConnLog.add(
            LogEntry(System.currentTimeMillis(), uid, Apps.labelForUid(this, uid),
                p.dst.hostAddress ?: "?", "$proto:${p.dstPort}", Verdict.BLOCKED_APP),
            dedupeMs = 15_000
        )
    }

    // ---------- FILTER: نجاوب DNS بأنفسنا ----------
    private fun onFilterPacket(buf: ByteArray, n: Int, p: Packets.Parsed, output: FileOutputStream) {
        if (p.version != 4 || p.proto != Packets.PROTO_UDP || p.dstPort != 53) return
        if (p.dst.hostAddress != DNS_FAKE || p.payloadLen <= 0) return
        val query = buf.copyOfRange(p.payloadOff, p.payloadOff + p.payloadLen)
        dnsPool.execute { handleDns(query, p, output) }
    }

    private fun handleDns(query: ByteArray, p: Packets.Parsed, output: FileOutputStream) {
        val q = Packets.dnsQuestion(query, 0, query.size) ?: return
        val uid = ownerUid(p)
        val app = Apps.labelForUid(this, uid)
        val typeName = when (q.type) { 1 -> "A"; 28 -> "AAAA"; 65 -> "HTTPS"; 5 -> "CNAME"; 12 -> "PTR"; else -> "T${q.type}" }
        val now = System.currentTimeMillis()

        val reply: ByteArray
        val verdict: Verdict
        if (uid >= 0 && uid in blockedUids) {
            reply = Packets.dnsBlocked(query, 0, q, sinkIp = false); verdict = Verdict.BLOCKED_APP
        } else if (Blocklist.isBlocked(q.name)) {
            reply = Packets.dnsBlocked(query, 0, q, sinkIp = true); verdict = Verdict.BLOCKED_AD
        } else {
            reply = forward(query) ?: return; verdict = Verdict.ALLOWED
        }
        val pkt = Packets.udp4Reply(p.dst, 53, p.src, p.srcPort, reply, reply.size)
        synchronized(output) { runCatching { output.write(pkt) } }
        ConnLog.add(LogEntry(now, uid, app, q.name, typeName, verdict), dedupeMs = 3_000)
    }

    private fun forward(query: ByteArray): ByteArray? {
        val servers = Prefs.upstreamDns.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOf("1.1.1.1") } + listOf("8.8.8.8")
        for (s in servers.distinct()) {
            try {
                DatagramSocket().use { sock ->
                    protect(sock)
                    sock.soTimeout = 3500
                    val addr = InetAddress.getByName(s)
                    sock.send(DatagramPacket(query, query.size, addr, 53))
                    val rb = ByteArray(4096)
                    val rp = DatagramPacket(rb, rb.size)
                    sock.receive(rp)
                    return rb.copyOf(rp.length)
                }
            } catch (e: Exception) { Log.w(TAG, "dns upstream $s: ${e.message}") }
        }
        return null
    }

    private fun ownerUid(p: Packets.Parsed): Int {
        if (Build.VERSION.SDK_INT < 29) return -1
        return try {
            getSystemService(ConnectivityManager::class.java).getConnectionOwnerUid(
                p.proto, InetSocketAddress(p.src, p.srcPort), InetSocketAddress(p.dst, p.dstPort)
            )
        } catch (e: Exception) { -1 }
    }

    // ---------- إشعار ----------
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, FirewallVpnService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val modeTxt = if (Prefs.mode == Mode.STRICT) "حظر صارم" else "فلترة ذكية"
        val n = blockedPkgs.size
        return Notification.Builder(this, DeDApp.CHANNEL_VPN)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("DeDGURD شغّال — $modeTxt")
            .setContentText("$n تطبيق محظور الآن • ${if (net.onWifi) "واي فاي" else "بيانات"}")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "إيقاف", stop).build())
            .build()
    }

    private fun updateNotification() {
        runCatching { getSystemService(android.app.NotificationManager::class.java).notify(1, notification()) }
    }

    private fun shutdown() {
        main.removeCallbacks(reloadRunnable)
        worker?.interrupt(); worker = null
        runCatching { tun?.close() }; tun = null; out = null
        _running.value = false
    }

    override fun onRevoke() {
        // مستخدم شغّل VPN ثاني أو سحب الصلاحية
        Prefs.enabled = false
        shutdown(); stopSelf()
    }

    override fun onDestroy() {
        net.stop()
        shutdown()
        dnsPool.shutdownNow()
        dnsPool.awaitTermination(1, TimeUnit.SECONDS)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "DeDGURD"
        const val ACTION_RELOAD = "com.dedgurd.RELOAD"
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

        /** تُستدعى بعد أي تغيير بالقواعد أو الإعدادات. */
        fun reload(ctx: Context) {
            if (!Prefs.enabled || !_running.value) return
            ctx.startForegroundService(Intent(ctx, FirewallVpnService::class.java).setAction(ACTION_RELOAD))
        }
    }
}

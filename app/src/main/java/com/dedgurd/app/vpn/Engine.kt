package com.dedgurd.app.vpn

import android.net.ConnectivityManager
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.Behavior
import com.dedgurd.app.data.Budgets
import com.dedgurd.app.data.Fence
import com.dedgurd.app.data.LanScan
import com.dedgurd.app.data.Leaks
import com.dedgurd.app.data.Lists
import com.dedgurd.app.data.Conn
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.Crash
import com.dedgurd.app.data.Foreground
import com.dedgurd.app.data.Geo
import com.dedgurd.app.data.History
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.data.Rules
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * محرك الشبكة: كل حزمة من كل تطبيق تمر من هنا.
 * TCP و UDP ينعاد توجيههم عبر sockets محمية، فنشوف ونتحكم بكل اتصال:
 * التطبيق، النطاق (من DNS أو SNI أو Host)، العنوان، المنفذ، البايتات، والمدة.
 */
class Engine(private val svc: FirewallVpnService, pfd: ParcelFileDescriptor) {
    private val input = FileInputStream(pfd.fileDescriptor)
    private val output = FileOutputStream(pfd.fileDescriptor)
    private val selector: Selector = Selector.open()
    private val inbox = ConcurrentLinkedQueue<ByteArray>()
    private val woken = AtomicBoolean(false)
    @Volatile private var running = true
    @Volatile private var reevaluate = false
    private val tcp = HashMap<String, TcpSession>()
    private val udp = HashMap<String, UdpSession>()
    private val dns = HashSet<DnsQuery>()
    private val udpBlocked = HashMap<String, Long>()
    private val cm = svc.getSystemService(ConnectivityManager::class.java)
    private val readBuf: ByteBuffer = ByteBuffer.allocate(65536)
    private var upstreams: List<InetAddress> = parseUpstreams()
    private var readerT: Thread? = null
    private val pcap: Pcap? = if (Prefs.pcap) runCatching { Pcap(svc) }.getOrNull() else null
    /** دول سبق واتصل بيها كل تطبيق. */
    private var known: HashMap<Int, HashSet<String>>? = null
    /** رفع بالخلفية لكل تطبيق: (بداية النافذة، البايتات). */
    private val bgUp = HashMap<Int, LongArray>()
    private var loopT: Thread? = null

    /** IP -> آخر نطاق رجع هذا العنوان بـ DNS. */
    private val ipDomain = object : LinkedHashMap<String, String>(4096, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 30000
    }

    fun start() {
        Budgets.onExceeded = { uid, wifi -> requestReevaluate(); runCatching { Alerts.budget(svc, uid, wifi) } }
        Foreground.onChange = { requestReevaluate() }
        Thread({ known = runCatching { History.knownCountries() }.getOrDefault(HashMap()) }, "dedgurd-known").apply { isDaemon = true; start() }
        readerT = Thread({ readLoop() }, "dedgurd-rx").apply { isDaemon = true; start() }
        loopT = Thread({ eventLoop() }, "dedgurd-ev").apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        selector.wakeup()
        readerT?.interrupt()
        loopT?.join(1500)
    }

    /** بعد تغيير القواعد: نعيد فحص كل الاتصالات المفتوحة ونقطع المحظور فوراً. */
    fun requestReevaluate() { reevaluate = true; wake() }

    private fun wake() { if (woken.compareAndSet(false, true)) selector.wakeup() }

    private fun now() = SystemClock.elapsedRealtime()

    // ------------------------------------------------------------------ threads

    private fun readLoop() {
        val buf = ByteArray(32767)
        while (running) {
            val n = try { input.read(buf) } catch (e: Exception) { break }
            if (n < 0) break
            if (n == 0) continue
            inbox.add(buf.copyOf(n))
            wake()
        }
    }

    private fun eventLoop() {
        var lastTimer = 0L
        var lastPublish = 0L
        var lastSpeed = 0L
        while (running) {
            try { selector.select(250) } catch (e: Exception) { }
            woken.set(false)
            while (true) {
                val p = inbox.poll() ?: break
                try { onPacket(p) } catch (e: Throwable) { Crash.error("engine-packet", e) }
            }
            try {
                val it = selector.selectedKeys().iterator()
                while (it.hasNext()) {
                    val k = it.next(); it.remove()
                    if (!k.isValid) continue
                    try {
                        when (val a = k.attachment()) {
                            is TcpSession -> a.onKey(k)
                            is UdpSession -> a.onKey()
                            is DnsQuery -> a.onKey()
                        }
                    } catch (e: Throwable) { Crash.error("engine-key", e) }
                }
            } catch (e: Throwable) { Crash.error("engine-select", e) }
            if (reevaluate) { reevaluate = false; try { doReevaluate() } catch (e: Throwable) { Crash.error("engine-rules", e) } }
            val t = now()
            if (t - lastTimer >= 250) { lastTimer = t; try { timers(t) } catch (e: Throwable) { Crash.error("engine-timer", e) } }
            if (t - lastPublish >= 700) { lastPublish = t; try { ConnLog.publish() } catch (e: Throwable) { Crash.error("publish", e) } }
            if (t - lastSpeed >= 1000) { lastSpeed = t; try { ConnLog.speedTick() } catch (e: Throwable) { Crash.error("speed", e) } }
        }
        // تنظيف
        tcp.values.toList().forEach { it.abort() }
        udp.values.toList().forEach { it.close() }
        dns.toList().forEach { it.close() }
        runCatching { selector.close() }
        pcap?.close()
        ConnLog.publish(true)
    }

    private fun write(p: ByteArray) {
        pcap?.write(p)
        try { output.write(p) } catch (e: Exception) { Log.w(TAG, "tun write: ${e.message}") }
    }

    private fun owner(proto: Int, src: InetAddress, sp: Int, dst: InetAddress, dp: Int): Int = try {
        cm.getConnectionOwnerUid(proto, InetSocketAddress(src, sp), InetSocketAddress(dst, dp))
    } catch (e: Exception) { -1 }

    private fun newConn(uid: Int, proto: String, ip: String, port: Int, domain: String?, addr: InetAddress? = null): Conn {
        val s = Rules.snap
        val screenOff = !s.screenOn
        val fgUid = Foreground.uid
        val bg = Foreground.available && fgUid != -1 && uid >= Process.FIRST_APPLICATION_UID && uid != fgUid
        val fgName = Foreground.pkg?.let { p ->
            if (fgUid >= 0) Apps.labelForUid(svc, fgUid) else p
        }
        val c = Conn(ConnLog.newId(), uid, Apps.labelForUid(svc, uid), proto, ip, port, domain,
            System.currentTimeMillis(), screenOff || bg, screenOff, fgName, if (s.onWifi) "واي فاي" else "بيانات")
        c.assignDomain(domain)
        if (addr != null) Geo.lookup(addr)?.let { g -> c.cc = g.cc; c.org = g.org; c.asn = g.asn }
        return c
    }

    private val pkgCache = HashMap<Int, Array<String>>()
    private fun pkgs(uid: Int): Array<String> = if (uid < 0) emptyArray() else pkgCache.getOrPut(uid) { Apps.packagesForUid(svc, uid) }

    /** فحوصات الوجهة: تهديدات، Tor، VPN، مسح الشبكة، الدول، الحظر التلقائي، والسياج. */
    private fun extraChecks(c: Conn, ip: String, port: Int, protoName: String): String? {
        val t = now()
        if (Lists.isThreatIp(ip)) c.flags += Behavior.THREAT
        if (Lists.isTor(ip)) c.flags += Behavior.TOR
        if (Behavior.isVpnPort(protoName, port)) c.flags += Behavior.VPN
        if (LanScan.observe(c.uid, ip, t) > 0) { c.flags += Behavior.LAN_SCAN }
        Rules.destReason(c.uid, ip, c.cc, c.asn)?.let { return it }
        if (Prefs.autoBlockSuspicious) c.flags.firstOrNull { it in Behavior.AUTO_BLOCK }?.let { return "حظر تلقائي: $it" }
        val p = pkgs(c.uid)
        if (p.isNotEmpty() && Fence.active(p)) {
            val d = c.domain
            if (d != null) Fence.check(p, d)?.let { return it }
            else if (protoName != "TCP" || (port != 443 && port != 80)) Fence.check(p, null)?.let { return it }
        }
        return null
    }

    /** تنبيه دولة جديدة: التطبيق اتصل بدولة ما اتصل بيها قبل. */
    private fun checkCountry(c: Conn) {
        val cc = c.cc ?: return
        if (cc == "--" || c.uid < Process.FIRST_APPLICATION_UID || c.blocked) return
        val k = known ?: return
        val set = k.getOrPut(c.uid) { HashSet() }
        if (set.add(cc) && set.size > 1 && Prefs.alertCountry) Alerts.newCountry(svc, c)
    }

    /** رفع البيانات + كشف رفع مشبوه بالخلفية. */
    private fun up(c: Conn, n: Int) {
        c.pktUp++
        ConnLog.bytes(c, n, 0)
        if (!c.hidden || c.uid < Process.FIRST_APPLICATION_UID) return
        val t = now()
        val w = bgUp.getOrPut(c.uid) { longArrayOf(t, 0L) }
        if (t - w[0] > 10 * 60_000L) { w[0] = t; w[1] = 0 }
        val before = w[1]
        w[1] += n
        val limit = Prefs.uploadMb * 1048576L
        if (Prefs.alertUpload && before < limit && w[1] >= limit) Alerts.upload(svc, c, w[1])
    }

    private fun parseUpstreams(): List<InetAddress> {
        val l = Prefs.upstreamDns.split(',', ' ', ';', '\n').map { it.trim() }
            .filter { s -> s.isNotEmpty() && (s.contains('.') || s.contains(':')) &&
                s.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F' } }
            .mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        val fb = InetAddress.getByName("8.8.8.8")
        return (l.ifEmpty { listOf(InetAddress.getByName("1.1.1.1")) } + fb).distinct()
    }

    // ------------------------------------------------------------------ dispatch

    private fun onPacket(b: ByteArray) {
        pcap?.write(b)
        val ip = Packets.parseIp(b, b.size) ?: return
        when (ip.proto) {
            Packets.TCP -> onTcp(b, ip)
            Packets.UDP -> onUdp(b, ip)
            // ICMP وغيره ينرمي (ping ما يطلع، وهذا مقصود حتى ما يتسرب شي)
        }
    }

    private fun key(p: Char, ip: Packets.Ip, sp: Int, dp: Int) =
        "$p${ip.src.hostAddress}:$sp>${ip.dst.hostAddress}:$dp"

    // ------------------------------------------------------------------ TCP

    private fun onTcp(b: ByteArray, ip: Packets.Ip) {
        val t = Packets.parseTcp(b, ip) ?: return
        val k = key('T', ip, t.srcPort, t.dstPort)
        tcp[k]?.let { it.onPacket(t, b); return }
        if (t.has(Packets.RST)) return
        if (!t.has(Packets.SYN) || t.has(Packets.ACK)) {
            // حزمة لاتصال ما نعرفه: نرجع RST حتى التطبيق يسكّره فوراً
            if (t.has(Packets.ACK)) write(Packets.tcp(ip.dst, t.dstPort, ip.src, t.srcPort, t.ack, 0, Packets.RST, 0))
            else write(Packets.tcp(ip.dst, t.dstPort, ip.src, t.srcPort, 0,
                t.seq + t.dataLen + (if (t.has(Packets.FIN)) 1 else 0), Packets.RST or Packets.ACK, 0))
            return
        }
        val dstIp = ip.dst.hostAddress ?: "?"
        if (dstIp == FirewallVpnService.DNS_FAKE) {
            // DNS عبر TCP أو DoT لعنوان الـ DNS الوهمي: رفض فوري حتى النظام يرجع لـ UDP
            write(Packets.tcp(ip.dst, t.dstPort, ip.src, t.srcPort, 0, t.seq + 1, Packets.RST or Packets.ACK, 0))
            return
        }
        val uid = owner(Packets.TCP, ip.src, t.srcPort, ip.dst, t.dstPort)
        val c = newConn(uid, "TCP", dstIp, t.dstPort, ipDomain[dstIp], ip.dst)
        if (c.domain != null) c.domainSource = "DNS"
        runCatching { c.flags += Behavior.onConnection(c) }
        val reason = Rules.connReason(uid, dstIp, t.dstPort, Packets.TCP, ip.ver == 6, c.hidden) ?: extraChecks(c, dstIp, t.dstPort, "TCP")
        if (reason != null) {
            c.reason = reason; c.end = System.currentTimeMillis()
            ConnLog.add(c); Alerts.onConn(svc, c)
            // رفض فوري: التطبيق ياخذ "connection refused" بدون انتظار
            write(Packets.tcp(ip.dst, t.dstPort, ip.src, t.srcPort, 0, t.seq + 1, Packets.RST or Packets.ACK, 0))
            return
        }
        val s = TcpSession(k, ip.src, t.srcPort, ip.dst, t.dstPort, t.seq, t.mss, t.window, c)
        tcp[k] = s
        ConnLog.add(c); Alerts.onConn(svc, c); checkCountry(c)
        if (c.flags.isNotEmpty()) Alerts.suspicious(svc, c)
        try { s.open() } catch (e: Exception) { s.fail("تعذر فتح الاتصال: ${e.message}") }
    }

    inner class TcpSession(
        private val key: String,
        private val app: InetAddress, private val appPort: Int,
        private val rem: InetAddress, private val remPort: Int,
        clientIsn: Int, clientMss: Int, private var wnd: Int,
        val conn: Conn
    ) {
        private val ch: SocketChannel = SocketChannel.open()
        private var sk: SelectionKey? = null
        private var rcvNxt = clientIsn + 1
        private val isn = Random.nextInt()
        private var sndUna = isn
        private var sndNxt = isn
        private val mss = when { clientMss <= 0 -> 536; clientMss > 1380 -> 1380; else -> clientMss }
        private val unacked = ByteQueue()
        private val toServer = ByteQueue()
        private var state = CONNECTING
        private var clientFin = false
        private var serverEof = false
        private var finSent = false
        private var finAcked = false
        private var shut = false
        private var closed = false
        private var sniffed = false
        private var advSmall = false
        private val created = now()
        private var lastAct = created
        private var lastSend = created
        private var rto = 0

        fun open() {
            ch.configureBlocking(false)
            svc.protect(ch.socket())
            val done = ch.connect(InetSocketAddress(rem, remPort))
            sk = ch.register(selector, if (done) 0 else SelectionKey.OP_CONNECT, this)
            if (done) onConnected()
        }

        private fun pkt(seq: Int, flags: Int, data: ByteArray? = null, off: Int = 0, len: Int = 0, mss: Int = 0) =
            Packets.tcp(rem, remPort, app, appPort, seq, rcvNxt, flags, window(), data, off, len, mss)

        private fun window(): Int {
            val w = (MAX_BUF - toServer.size).coerceIn(0, 65535)
            if (w < 8192) advSmall = true
            return w
        }

        private fun onConnected() {
            conn.connectMs = now() - created
            state = SYNACK
            sndNxt = isn + 1
            write(pkt(isn, Packets.SYN or Packets.ACK, mss = 1380))
            lastSend = now()
            interest()
        }

        fun onKey(k: SelectionKey) {
            try {
                if (k.isConnectable) {
                    if (ch.finishConnect()) onConnected()
                    return
                }
                if (k.isReadable) readServer()
                if (k.isValid && k.isWritable) flush()
            } catch (e: Exception) {
                if (state == CONNECTING) fail("تعذر الوصول للخادم") else abort()
            }
        }

        fun onPacket(t: Packets.Tcp, b: ByteArray) {
            if (closed) return
            lastAct = now()
            if (t.has(Packets.RST)) { close(); return }
            if (t.has(Packets.SYN)) {
                if (state == SYNACK) write(pkt(isn, Packets.SYN or Packets.ACK, mss = 1380))
                return
            }
            if (state == CONNECTING) return
            if (t.has(Packets.ACK)) onAck(t.ack, t.window)
            if (state == SYNACK) {
                if (sndUna == sndNxt) { state = EST; interest() } else return
            }
            if (t.dataLen > 0) {
                if (t.seq == rcvNxt) {
                    if (toServer.size + t.dataLen > MAX_BUF) { sendAck(); return }
                    if (!sniffed) {
                        sniffed = true
                        if (!sniff(b, t.dataOff, t.dataLen)) return
                    }
                    val br = bridge
                    if (br != null) {
                        try { br.fromApp(b, t.dataOff, t.dataLen) } catch (e: TlsBridge.SideException) { bridgeFailed(e); return }
                        rcvNxt += t.dataLen
                        up(conn, t.dataLen)
                        drainBridge()
                        flush()
                    } else {
                        toServer.append(b, t.dataOff, t.dataLen)
                        rcvNxt += t.dataLen
                        up(conn, t.dataLen)
                        flush()
                    }
                    if (closed) return
                    sendAck()
                } else sendAck()
            }
            if (t.has(Packets.FIN)) {
                if (!clientFin && t.seq + t.dataLen == rcvNxt) {
                    rcvNxt += 1; clientFin = true
                    sendAck()
                    if (toServer.isEmpty()) shutOut()
                } else sendAck()
            }
            checkDone()
        }

        /** يحلل أول بيانات: TLS (SNI، النسخة، ALPN، بصمة JA3) أو HTTP غير مشفر، ويحظر إذا لازم. */
        private fun sniff(b: ByteArray, off: Int, len: Int): Boolean {
            var host: String? = null
            val ch = Inspect.clientHello(b, off, len)
            var isHttp = false
            if (ch != null) {
                host = ch.sni
                conn.domainSource = "SNI"
                conn.ja3 = ch.ja3
                if (ch.alpn.isNotEmpty()) conn.alpn = ch.alpn.joinToString(" ، ")
            } else {
                val h = Inspect.http(b, off, len)
                if (h != null) {
                    isHttp = true
                    host = h.host
                    conn.domainSource = "HTTP"
                    conn.http = h.request
                    conn.ua = h.ua
                    ConnLog.plain(conn)
                }
            }
            runCatching { ConnLog.flag(conn, Behavior.onPayload(conn, ch != null, ch?.sni, ch?.ech == true, isHttp)) }
            if (ch?.ech == true) conn.domainSource = "ECH"
            if (ch != null && (ch.sni == null || ch.ech) && Prefs.blockHiddenName) return blockNow("اتصال يخفي اسم الموقع")
            if (isHttp && Prefs.detectLeaks) checkLeaks(String(b, off, minOf(len, 16_000), Charsets.ISO_8859_1))
            val p = pkgs(conn.uid)
            if (p.isNotEmpty() && Fence.active(p) && (host != null || conn.domain == null)) {
                Fence.check(p, host ?: conn.domain)?.let { return blockNow(it) }
            }
            if (host == null) return true
            ConnLog.domainFound(conn, host)
            if (Behavior.isVpnDomain(host)) ConnLog.flag(conn, listOf(Behavior.VPN))
            Rules.domainReason(host, conn.uid)?.let { return blockNow(it) }
            if (ch != null && !ch.ech && remPort == 443 && conn.uid in Rules.snap.mitm && Mitm.ready() && !Mitm.isPinned(conn.uid, host)) {
                try {
                    bridge = TlsBridge(host, Mitm.serverContext(host), { httpUp(it) }, { httpDown(it) })
                    conn.mitm = true
                } catch (e: Throwable) { Crash.error("mitm-start", e); bridge = null }
            }
            return true
        }

        private var bridge: TlsBridge? = null
        private val toApp = ByteQueue()
        private val head = java.io.ByteArrayOutputStream()
        private var tls13 = false

        private fun blockNow(r: String): Boolean {
            conn.reason = r
            ConnLog.blockedLater(conn)
            abort()
            return false
        }

        private fun checkLeaks(text: String) {
            val l = Leaks.scan(text)
            if (l.isEmpty()) return
            conn.leaks = (conn.leaks + l).distinct()
            ConnLog.flag(conn, listOf(Behavior.LEAK))
            runCatching { Alerts.leak(svc, conn, l) }
        }

        private fun logMitm(line: String) {
            synchronized(conn.mitmLog) { if (conn.mitmLog.size < 60) conn.mitmLog += line }
            ConnLog.touch()
        }

        /** طلب HTTP مفكوك صادر من التطبيق. */
        private fun httpUp(d: ByteArray) {
            val h = Inspect.http(d, 0, d.size) ?: return
            val path = h.request.substringAfter(' ').take(200)
            logMitm("← " + h.request.substringBefore(' ') + " https://" + (h.host ?: bridge?.host ?: "") + path)
            if (conn.http == null) conn.http = h.request
            h.ua?.let { conn.ua = it }
            if (Prefs.detectLeaks) checkLeaks(String(d, 0, minOf(d.size, 16_000), Charsets.ISO_8859_1))
        }

        /** رد HTTP مفكوك من الخادم. */
        private fun httpDown(d: ByteArray) {
            if (d.size < 12 || d[0] != 'H'.code.toByte() || d[1] != 'T'.code.toByte()) return
            val head = String(d, 0, minOf(d.size, 2048), Charsets.ISO_8859_1)
            val status = head.substringBefore("\r\n").substringAfter(' ').take(40)
            val type = head.lines().firstOrNull { it.startsWith("Content-Type:", true) }?.substringAfter(':')?.trim()?.substringBefore(';') ?: ""
            val len = head.lines().firstOrNull { it.startsWith("Content-Length:", true) }?.substringAfter(':')?.trim()
            logMitm("→ " + status + (if (type.isNotEmpty()) "  •  $type" else "") + (len?.let { "  •  $it بايت" } ?: ""))
        }

        private fun drainBridge() {
            val br = bridge ?: return
            if (!br.toSrv.isEmpty()) { toServer.append(br.toSrv.array(), br.toSrv.offset(), br.toSrv.size); br.toSrv.clear() }
            if (!br.toApp.isEmpty()) { toApp.append(br.toApp.array(), br.toApp.offset(), br.toApp.size); br.toApp.clear() }
            pumpApp()
        }

        private fun pumpApp() {
            while (!toApp.isEmpty()) {
                val room = minOf(canSend(), mss)
                if (room <= 0 || unacked.size >= MAX_UNACKED) break
                val n = minOf(room, toApp.size)
                unacked.append(toApp.array(), toApp.offset(), n)
                write(pkt(sndNxt, Packets.ACK or Packets.PSH, toApp.array(), toApp.offset(), n))
                conn.pktDown++
                sndNxt += n
                toApp.discard(n)
                lastSend = now()
            }
            if (bridge != null && serverEof && toApp.isEmpty() && !finSent) sendFin()
            interest()
        }

        private fun bridgeFailed(e: TlsBridge.SideException) {
            val h = bridge?.host ?: ""
            if (e.appSide) {
                Mitm.markPinned(conn.uid, h)
                ConnLog.flag(conn, listOf(Behavior.PINNED))
                conn.note = "التطبيق رفض شهادة الفحص، الاتصال الجاي لهذا الموقع يمر بدون فحص"
            } else {
                ConnLog.flag(conn, listOf(Behavior.CERT_BAD))
                conn.note = "شهادة الخادم فشلت بالتحقق: " + (e.message ?: "").take(140)
            }
            bridge = null
            abort()
        }

        private fun describeCert(c: java.security.cert.X509Certificate, host: String?) {
            val (d, problem) = CertPeek.describe(c, host)
            conn.cert = d + (problem?.let { "  •  تحذير: $it" } ?: "")
            if (problem != null && !Mitm.isOurs(c)) ConnLog.flag(conn, listOf(Behavior.CERT_BAD))
        }

        private var serverSeen = false

        private fun onAck(ack: Int, w: Int) {
            val acked = ack - sndUna
            val inflight = sndNxt - sndUna
            if (acked in 1..inflight) {
                var dataAcked = acked
                if (state == SYNACK) dataAcked -= 1
                if (finSent && ack == sndNxt) { finAcked = true; dataAcked -= 1 }
                if (dataAcked > 0) unacked.discard(dataAcked)
                sndUna = ack
                rto = 0
                lastSend = now()
            }
            wnd = w
            if (bridge != null) pumpApp() else interest()
        }

        private fun canSend(): Int = (sndUna + wnd - sndNxt).coerceAtLeast(0)

        private fun readServer() {
            if (serverEof) { interest(); return }
            val br = bridge
            if (br != null) {
                if (toApp.size > 512 * 1024) { interest(); return }
                readBuf.clear()
                val n = ch.read(readBuf)
                if (n < 0) { serverEof = true; pumpApp(); checkDone(); return }
                if (n == 0) return
                ConnLog.bytes(conn, 0, n)
                try { br.fromSrv(readBuf.array(), 0, n) } catch (e: TlsBridge.SideException) { bridgeFailed(e); return }
                if (conn.cert == null) br.serverCert?.let { describeCert(it, br.host); conn.tls = br.tlsInfo() }
                drainBridge()
                flush()
                return
            }
            val room = minOf(canSend(), readBuf.capacity())
            if (room <= 0 || unacked.size >= MAX_UNACKED) { interest(); return }
            readBuf.clear(); readBuf.limit(room)
            val n = ch.read(readBuf)
            if (n < 0) {
                serverEof = true
                if (!finSent) sendFin()
                interest(); checkDone()
                return
            }
            if (n == 0) return
            val arr = readBuf.array()
            if (!serverSeen) {
                serverSeen = true
                Inspect.serverHello(arr, 0, n)?.let { sh ->
                    conn.tls = Inspect.versionName(sh.version) + "  •  " + Inspect.cipherName(sh.cipher) +
                        if (Inspect.weak(sh.version, sh.cipher)) "  (تشفير ضعيف)" else ""
                    sh.alpn?.let { conn.alpn = it }
                    tls13 = sh.version >= 0x0304
                    if (tls13) conn.cert = "الشهادة مشفرة ضمن TLS 1.3 (ما تنقرى بدون فحص HTTPS)"
                }
            }
            // TLS 1.2: الشهادة مكشوفة بأول رسائل الخادم، نقراها ونفحصها
            if (!tls13 && conn.cert == null && head.size() < 24 * 1024 && arr[0].toInt() == 0x16 || (head.size() in 1 until 24 * 1024 && conn.cert == null)) {
                head.write(arr, 0, n)
                val hb = head.toByteArray()
                CertPeek.parse(hb, hb.size)?.let { describeCert(it, conn.domain); head.reset() }
                if (head.size() >= 24 * 1024) head.reset()
            }
            unacked.append(arr, 0, n)
            var off = 0
            while (off < n) {
                val l = minOf(mss, n - off)
                write(pkt(sndNxt, Packets.ACK or Packets.PSH, arr, off, l))
                conn.pktDown++
                sndNxt += l; off += l
            }
            lastSend = now()
            ConnLog.bytes(conn, 0, n)
            interest()
        }

        private fun sendFin() {
            write(pkt(sndNxt, Packets.FIN or Packets.ACK))
            sndNxt += 1; finSent = true; lastSend = now()
        }

        private fun sendAck() = write(pkt(sndNxt, Packets.ACK))

        private fun flush() {
            if (state != EST) return
            while (!toServer.isEmpty()) {
                val n = ch.write(ByteBuffer.wrap(toServer.array(), toServer.offset(), toServer.size))
                if (n <= 0) break
                toServer.discard(n)
            }
            if (toServer.isEmpty() && clientFin) shutOut()
            if (advSmall && toServer.size < MAX_BUF / 2) { advSmall = false; sendAck() }
            interest()
        }

        private fun shutOut() {
            if (shut) return
            shut = true
            runCatching { ch.shutdownOutput() }
        }

        private fun interest() {
            val k = sk ?: return
            if (!k.isValid) return
            var ops = 0
            if (state == CONNECTING) ops = SelectionKey.OP_CONNECT
            else if (state == EST) {
                if (bridge != null) {
                    if (!serverEof && toApp.size < 512 * 1024) ops = ops or SelectionKey.OP_READ
                } else if (!serverEof && canSend() > 0 && unacked.size < MAX_UNACKED) ops = ops or SelectionKey.OP_READ
                if (!toServer.isEmpty()) ops = ops or SelectionKey.OP_WRITE
            }
            if (k.interestOps() != ops) k.interestOps(ops)
        }

        private fun checkDone() {
            if (!closed && clientFin && finAcked) close()
        }

        private fun retransmit() {
            val len = minOf(unacked.size, maxOf(wnd, mss))
            var off = 0
            val arr = unacked.array(); val base = unacked.offset()
            while (off < len) {
                val l = minOf(mss, len - off)
                write(pkt(sndUna + off, Packets.ACK or Packets.PSH, arr, base + off, l))
                off += l
            }
            if (finSent && !finAcked && len == unacked.size) write(pkt(sndNxt - 1, Packets.FIN or Packets.ACK))
        }

        fun timer(t: Long) {
            when (state) {
                CONNECTING -> if (t - created > 20_000) fail("انتهت مهلة الاتصال بالخادم")
                SYNACK -> if (t - lastSend > (1000L shl rto)) {
                    if (++rto > 5) abort()
                    else { write(pkt(isn, Packets.SYN or Packets.ACK, mss = 1380)); lastSend = t }
                }
                else -> {
                    if (sndNxt != sndUna && t - lastSend > minOf(1000L shl rto, 8000L)) {
                        if (++rto > 10) { abort(); return }
                        retransmit(); lastSend = t
                    }
                    val limit = if (clientFin || finSent) 60_000L else 30 * 60_000L
                    if (t - lastAct > limit) abort()
                }
            }
        }

        fun fail(note: String) {
            conn.note = note
            write(Packets.tcp(rem, remPort, app, appPort, 0, rcvNxt, Packets.RST or Packets.ACK, 0))
            close()
        }

        fun abort() {
            if (closed) return
            write(Packets.tcp(rem, remPort, app, appPort, sndNxt, rcvNxt, Packets.RST or Packets.ACK, 0))
            close()
        }

        fun close() {
            if (closed) return
            closed = true
            runCatching { sk?.cancel() }
            runCatching { ch.close() }
            tcp.remove(key)
            conn.end = System.currentTimeMillis()
            ConnLog.finished(conn)
        }

        fun remIp() = rem.hostAddress ?: ""
        fun remPort() = remPort
        fun v6() = rem !is java.net.Inet4Address
    }

    // ------------------------------------------------------------------ UDP

    private fun onUdp(b: ByteArray, ip: Packets.Ip) {
        val u = Packets.parseUdp(b, ip) ?: return
        if (u.dstPort == 53) { onDns(b, ip, u); return }
        val k = key('U', ip, u.srcPort, u.dstPort)
        udp[k]?.let { it.send(b, u.dataOff, u.dataLen); return }
        val t = now()
        udpBlocked[k]?.let { if (t - it < 15_000) return }
        val uid = owner(Packets.UDP, ip.src, u.srcPort, ip.dst, u.dstPort)
        val dstIp = ip.dst.hostAddress ?: "?"
        val c = newConn(uid, if (u.dstPort == 443) "QUIC" else "UDP", dstIp, u.dstPort, ipDomain[dstIp], ip.dst)
        if (c.domain != null) c.domainSource = "DNS"
        runCatching { c.flags += Behavior.onConnection(c) }
        val r = Rules.connReason(uid, dstIp, u.dstPort, Packets.UDP, ip.ver == 6, c.hidden) ?: extraChecks(c, dstIp, u.dstPort, "UDP")
        if (r != null) {
            c.reason = r; c.end = System.currentTimeMillis()
            ConnLog.add(c); Alerts.onConn(svc, c)
            udpBlocked[k] = t
            return
        }
        val s = UdpSession(k, ip.src, u.srcPort, ip.dst, u.dstPort, c)
        try { s.open() } catch (e: Exception) {
            c.note = "تعذر فتح الاتصال"; c.end = System.currentTimeMillis(); ConnLog.add(c); ConnLog.finished(c); return
        }
        udp[k] = s
        ConnLog.add(c); Alerts.onConn(svc, c); checkCountry(c)
        if (c.flags.isNotEmpty()) Alerts.suspicious(svc, c)
        s.send(b, u.dataOff, u.dataLen)
    }

    inner class UdpSession(
        private val key: String,
        private val app: InetAddress, private val appPort: Int,
        private val rem: InetAddress, private val remPort: Int,
        val conn: Conn
    ) {
        private val ch: DatagramChannel = DatagramChannel.open()
        private var sk: SelectionKey? = null
        var lastAct = now(); private set
        private var closed = false

        fun open() {
            ch.configureBlocking(false)
            svc.protect(ch.socket())
            ch.connect(InetSocketAddress(rem, remPort))
            sk = ch.register(selector, SelectionKey.OP_READ, this)
        }

        fun send(b: ByteArray, off: Int, len: Int) {
            lastAct = now()
            try { ch.write(ByteBuffer.wrap(b, off, len)); up(conn, len) } catch (e: Exception) { close() }
        }

        fun onKey() {
            try {
                while (true) {
                    readBuf.clear()
                    val n = ch.read(readBuf)
                    if (n <= 0) break
                    write(Packets.udp(rem, remPort, app, appPort, readBuf.array(), 0, n))
                    conn.pktDown++
                    ConnLog.bytes(conn, 0, n)
                    lastAct = now()
                }
            } catch (e: Exception) { close() }
        }

        fun close() {
            if (closed) return
            closed = true
            runCatching { sk?.cancel() }
            runCatching { ch.close() }
            udp.remove(key)
            conn.end = System.currentTimeMillis()
            ConnLog.finished(conn)
        }

        fun remIp() = rem.hostAddress ?: ""
        fun remPort() = remPort
        fun v6() = rem !is java.net.Inet4Address
    }

    // ------------------------------------------------------------------ DNS

    private fun onDns(b: ByteArray, ip: Packets.Ip, u: Packets.Udp) {
        val query = b.copyOfRange(u.dataOff, u.dataOff + u.dataLen)
        val q = Dns.question(query, 0, query.size) ?: return
        val uid = owner(Packets.UDP, ip.src, u.srcPort, ip.dst, u.dstPort)
        val c = newConn(uid, "DNS", ip.dst.hostAddress ?: "?", 53, q.name)
        c.domainSource = "DNS"
        c.extra = Dns.typeName(q.type)
        runCatching { c.flags += Behavior.onDns(c, q.name, q.type) }
        if (Lists.isThreatDomain(q.name)) c.flags += Behavior.THREAT
        if (Behavior.isVpnDomain(q.name)) c.flags += Behavior.VPN
        val ar = Rules.appReason(uid, c.hidden)
        val dr = if (ar == null) Rules.domainReason(q.name, uid) else null
        val fr = if (ar == null && dr == null) pkgs(uid).let { p -> if (p.isNotEmpty() && Fence.active(p)) Fence.check(p, q.name) else null } else null
        val auto = if (ar == null && dr == null && fr == null && Prefs.autoBlockSuspicious)
            c.flags.firstOrNull { it in Behavior.AUTO_BLOCK }?.let { "حظر تلقائي: $it" } else null
        val reply: ByteArray? = when {
            ar != null -> { c.reason = ar; Dns.reply(query, 0, q, false, 3) }
            dr != null -> { c.reason = dr; Dns.reply(query, 0, q, true, 0) }
            fr != null -> { c.reason = fr; Dns.reply(query, 0, q, false, 3) }
            auto != null -> { c.reason = auto; Dns.reply(query, 0, q, true, 0) }
            q.type == 28 && Rules.snap.blockIpv6 -> { c.note = "IPv6 محظور: أرجعنا رد فارغ"; Dns.reply(query, 0, q, false, 0) }
            else -> null
        }
        if (reply != null) {
            c.end = System.currentTimeMillis()
            ConnLog.add(c)
            ConnLog.finished(c)
            if (c.blocked) Alerts.onConn(svc, c)
            write(Packets.udp(ip.dst, 53, ip.src, u.srcPort, reply, 0, reply.size))
            return
        }
        if (c.flags.isNotEmpty()) Alerts.suspicious(svc, c)
        val dq = DnsQuery(ip.src, u.srcPort, ip.dst, query, q, c)
        try { dq.open(); dq.send() } catch (e: Exception) { dq.close(); return }
        ConnLog.add(c)
        Alerts.onConn(svc, c)
    }

    inner class DnsQuery(
        private val app: InetAddress, private val appPort: Int, private val srv: InetAddress,
        private val query: ByteArray, private val q: Dns.Question, val conn: Conn
    ) {
        private val ch: DatagramChannel = DatagramChannel.open()
        private var sk: SelectionKey? = null
        val created = now()
        var tries = 0; private set
        private var closed = false

        fun open() {
            ch.configureBlocking(false)
            svc.protect(ch.socket())
            sk = ch.register(selector, SelectionKey.OP_READ, this)
            dns.add(this)
        }

        fun send() {
            val ups = upstreams
            val target = ups[tries % ups.size]
            tries++
            ch.send(ByteBuffer.wrap(query), InetSocketAddress(target, 53))
        }

        fun onKey() {
            readBuf.clear()
            val from = try { ch.receive(readBuf) } catch (e: Exception) { null } ?: return
            val n = readBuf.position()
            if (n < 12 || from == null) return
            var resp = readBuf.array().copyOf(n)
            if (Packets.u16(resp, 0) != q.id) return
            val a = Dns.inspect(resp, n)
            if (a != null) {
                // كشف CNAME المخفي: نطاق بريء يحوّل على نطاق إعلانات/تتبع
                val hit = a.cnames.firstNotNullOfOrNull { cn -> Rules.domainReason(cn, conn.uid)?.let { cn to it } }
                if (hit != null) {
                    conn.reason = "${hit.second} (CNAME مخفي: ${hit.first})"
                    ConnLog.blockedLater(conn)
                    resp = Dns.reply(query, 0, q, true, 0)
                } else {
                    for (x in a.ips) if (x.isNotEmpty()) ipDomain[x] = q.name
                    val parts = ArrayList<String>()
                    if (a.cnames.isNotEmpty()) parts += "CNAME: " + a.cnames.take(3).joinToString(" ، ")
                    if (a.ips.isNotEmpty()) parts += a.ips.take(6).joinToString(" ، ")
                    conn.extra = Dns.typeName(q.type) + if (parts.isEmpty()) "" else "\n" + parts.joinToString("\n")
                    if (a.rcode == 3) conn.note = "النطاق غير موجود (NXDOMAIN)"
                }
            }
            ConnLog.bytes(conn, query.size, resp.size)
            write(Packets.udp(srv, 53, app, appPort, resp, 0, resp.size))
            close()
        }

        fun close() {
            if (closed) return
            closed = true
            runCatching { sk?.cancel() }
            runCatching { ch.close() }
            dns.remove(this)
            conn.end = System.currentTimeMillis()
            ConnLog.finished(conn)
        }
    }

    // ------------------------------------------------------------------ timers / rules

    private fun timers(t: Long) {
        for (s in tcp.values.toList()) s.timer(t)
        for (s in udp.values.toList()) if (t - s.lastAct > UDP_IDLE) s.close()
        for (d in dns.toList()) {
            val age = t - d.created
            if (age > 7000) { d.conn.note = "لا يوجد رد من خادم DNS"; d.close() }
            else if (age > 1800L * d.tries && d.tries < 3) runCatching { d.send() }
        }
        if (udpBlocked.size > 4000) udpBlocked.entries.removeAll { t - it.value > 15_000 }
    }

    private fun doReevaluate() {
        upstreams = parseUpstreams()
        udpBlocked.clear()
        val fg = Foreground.uid
        val screenOff = !Rules.snap.screenOn
        fun hiddenNow(uid: Int) = screenOff || (Foreground.available && fg != -1 && uid >= Process.FIRST_APPLICATION_UID && uid != fg)
        for (s in tcp.values.toList()) {
            val c = s.conn
            val r = Rules.connReason(c.uid, s.remIp(), s.remPort(), Packets.TCP, s.v6(), hiddenNow(c.uid))
                ?: c.domain?.takeIf { c.domainSource == "SNI" || c.domainSource == "HTTP" }?.let { Rules.domainReason(it, c.uid) }
            if (r != null) { c.reason = r; ConnLog.blockedLater(c); s.abort() }
        }
        for (s in udp.values.toList()) {
            val c = s.conn
            val r = Rules.connReason(c.uid, s.remIp(), s.remPort(), Packets.UDP, s.v6(), hiddenNow(c.uid))
            if (r != null) { c.reason = r; ConnLog.blockedLater(c); s.close() }
        }
        ConnLog.publish(true)
    }

    fun activeCount() = tcp.size + udp.size

    companion object {
        private const val TAG = "DeDGURD"
        private const val CONNECTING = 0
        private const val SYNACK = 1
        private const val EST = 2
        private const val MAX_BUF = 256 * 1024
        private const val MAX_UNACKED = 512 * 1024
        private const val UDP_IDLE = 120_000L
    }
}

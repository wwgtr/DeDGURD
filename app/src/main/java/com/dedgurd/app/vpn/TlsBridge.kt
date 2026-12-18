package com.dedgurd.app.vpn

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLException

/**
 * جسر TLS: طرف مع التطبيق (بشهادتنا) وطرف مع الخادم الحقيقي (بتحقق كامل من شهادته).
 * البيانات المفكوكة تمر بالمحللات، وبعدين تنشفر من جديد. كل شي غير متزامن داخل حلقة المحرك.
 */
class TlsBridge(val host: String, appCtx: SSLContext, private val onUp: (ByteArray) -> Unit, private val onDown: (ByteArray) -> Unit) {
    class SideException(val appSide: Boolean, cause: Throwable) : Exception(cause.message, cause)

    private val app: SSLEngine = appCtx.createSSLEngine().apply {
        useClientMode = false
        sslParameters = sslParameters.apply { applicationProtocols = arrayOf("http/1.1") }
    }
    private val srv: SSLEngine = SSLContext.getDefault().createSSLEngine(host, 443).apply {
        useClientMode = true
        sslParameters = sslParameters.apply {
            endpointIdentificationAlgorithm = "HTTPS"
            serverNames = listOf(SNIHostName(host))
            applicationProtocols = arrayOf("http/1.1")
        }
    }
    private var appIn: ByteBuffer = ByteBuffer.allocate(app.session.packetBufferSize)
    private var srvIn: ByteBuffer = ByteBuffer.allocate(srv.session.packetBufferSize)
    private val plainUp = ByteQueue()     // من التطبيق، ينتظر يتشفر للخادم
    private val plainDown = ByteQueue()   // من الخادم، ينتظر يتشفر للتطبيق
    val toApp = ByteQueue()
    val toSrv = ByteQueue()
    var appClosed = false; private set
    var srvClosed = false; private set
    var serverCert: X509Certificate? = null; private set

    init {
        app.beginHandshake()
        srv.beginHandshake()
        pump()
    }

    private fun grow(b: ByteBuffer, extra: Int): ByteBuffer {
        if (b.remaining() >= extra) return b
        val n = ByteBuffer.allocate(maxOf(b.capacity() * 2, b.position() + extra))
        b.flip(); n.put(b); return n
    }

    fun fromApp(b: ByteArray, off: Int, len: Int) { appIn = grow(appIn, len); appIn.put(b, off, len); pump() }
    fun fromSrv(b: ByteArray, off: Int, len: Int) { srvIn = grow(srvIn, len); srvIn.put(b, off, len); pump() }

    fun handshakeDone() = app.handshakeStatus == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING &&
        srv.handshakeStatus == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING

    fun pump() {
        var guard = 0
        while (guard++ < 512) {
            val a = try { step(app, true) } catch (e: SSLException) { throw SideException(true, e) }
            val s = try { step(srv, false) } catch (e: SSLException) { throw SideException(false, e) }
            if (!a && !s) break
        }
    }

    private fun step(e: SSLEngine, isApp: Boolean): Boolean {
        var progress = false
        val netOut = if (isApp) toApp else toSrv
        val produced = if (isApp) plainUp else plainDown
        val pending = if (isApp) plainDown else plainUp
        when (e.handshakeStatus) {
            SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                while (true) { (e.delegatedTask ?: break).run() }
                progress = true
            }
            SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                val out = ByteBuffer.allocate(e.session.packetBufferSize)
                val r = e.wrap(EMPTY, out)
                out.flip()
                if (out.hasRemaining()) { netOut.append(out.array(), 0, out.remaining()); progress = true }
                if (r.status == SSLEngineResult.Status.CLOSED) { if (isApp) appClosed = true else srvClosed = true }
                else if (r.handshakeStatus != SSLEngineResult.HandshakeStatus.NEED_WRAP) progress = true
            }
            else -> {}
        }
        // فك أي بيانات واصلة
        val inBuf = if (isApp) appIn else srvIn
        if (inBuf.position() > 0) {
            inBuf.flip()
            val out = ByteBuffer.allocate(e.session.applicationBufferSize + 1024)
            val r = e.unwrap(inBuf, out)
            inBuf.compact()
            if (r.bytesConsumed() > 0 || r.bytesProduced() > 0) progress = true
            if (r.bytesProduced() > 0) {
                out.flip()
                val arr = ByteArray(out.remaining()); out.get(arr)
                produced.append(arr, 0, arr.size)
                runCatching { if (isApp) onUp(arr) else onDown(arr) }
            }
            if (r.status == SSLEngineResult.Status.CLOSED) { if (isApp) appClosed = true else srvClosed = true }
            if (!isApp && serverCert == null && r.handshakeStatus == SSLEngineResult.HandshakeStatus.FINISHED) captureCert()
        }
        // تشفير البيانات المنتظرة بعد ما يكمل التفاوض
        if (!pending.isEmpty() && e.handshakeStatus == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING) {
            val src = ByteBuffer.wrap(pending.array(), pending.offset(), minOf(pending.size, 16 * 1024))
            val out = ByteBuffer.allocate(e.session.packetBufferSize + 1024)
            val r = e.wrap(src, out)
            pending.discard(r.bytesConsumed())
            out.flip()
            if (out.hasRemaining()) netOut.append(out.array(), 0, out.remaining())
            if (r.bytesConsumed() > 0) progress = true
            if (!isApp && serverCert == null) captureCert()
        }
        return progress
    }

    private fun captureCert() {
        serverCert = runCatching { srv.session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
    }

    fun tlsInfo(): String = runCatching { srv.session.protocol + "  •  " + srv.session.cipherSuite.removePrefix("TLS_") }.getOrDefault("")

    companion object { private val EMPTY: ByteBuffer = ByteBuffer.allocate(0) }
}

/** قراءة شهادة الخادم من أول بيانات TLS 1.2 (بالـ 1.3 الشهادة مشفرة وما تنقرى). */
object CertPeek {
    fun parse(b: ByteArray, len: Int): X509Certificate? {
        try {
            val hs = java.io.ByteArrayOutputStream()
            var i = 0
            while (i + 5 <= len) {
                val type = b[i].toInt() and 0xFF
                val rl = Packets.u16(b, i + 3)
                if (type != 0x16) break
                if (i + 5 + rl > len) { hs.write(b, i + 5, len - i - 5); break }
                hs.write(b, i + 5, rl)
                i += 5 + rl
            }
            val h = hs.toByteArray()
            var j = 0
            while (j + 4 <= h.size) {
                val t = h[j].toInt() and 0xFF
                val l = ((h[j + 1].toInt() and 0xFF) shl 16) or ((h[j + 2].toInt() and 0xFF) shl 8) or (h[j + 3].toInt() and 0xFF)
                if (t == 11) {
                    val p = j + 4 + 3
                    if (p + 3 > h.size) return null
                    val cl = ((h[p].toInt() and 0xFF) shl 16) or ((h[p + 1].toInt() and 0xFF) shl 8) or (h[p + 2].toInt() and 0xFF)
                    if (p + 3 + cl > h.size) return null
                    return CertificateFactory.getInstance("X.509")
                        .generateCertificate(ByteArrayInputStream(h, p + 3, cl)) as X509Certificate
                }
                j += 4 + l
            }
        } catch (_: Exception) { }
        return null
    }

    private fun cn(dn: String) = dn.split(",").map { it.trim() }.firstOrNull { it.startsWith("CN=") }?.substringAfter("CN=")
        ?: dn.split(",").firstOrNull()?.substringAfter("=") ?: dn

    private fun names(c: X509Certificate): List<String> = runCatching {
        c.subjectAlternativeNames?.filter { it[0] == 2 }?.map { it[1].toString().lowercase() }
    }.getOrNull().orEmpty().ifEmpty { listOf(cn(c.subjectX500Principal.name).lowercase()) }

    private fun nameMatches(c: X509Certificate, host: String): Boolean = names(c).any { n ->
        n == host || (n.startsWith("*.") && host.endsWith(n.substring(1)) && host.count { it == '.' } == n.count { it == '.' })
    }

    /** وصف الشهادة + هل بيها مشكلة. */
    fun describe(c: X509Certificate, host: String?): Pair<String, String?> {
        val f = SimpleDateFormat("yyyy/MM/dd", Locale.US)
        val subject = cn(c.subjectX500Principal.name)
        val issuer = cn(c.issuerX500Principal.name)
        val now = Date()
        val problem = when {
            now.after(c.notAfter) -> "منتهية الصلاحية"
            now.before(c.notBefore) -> "مو صالحة بعد"
            c.subjectX500Principal == c.issuerX500Principal -> "موقّعة ذاتياً"
            host != null && host.any { it.isLetter() } && !nameMatches(c, host) -> "ما تطابق اسم الموقع"
            Mitm.isOurs(c) -> null
            else -> null
        }
        return ("صادرة لـ $subject من $issuer  •  صالحة لحد ${f.format(c.notAfter)}") to problem
    }
}

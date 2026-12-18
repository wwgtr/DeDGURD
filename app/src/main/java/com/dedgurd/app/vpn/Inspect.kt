package com.dedgurd.app.vpn

import java.security.MessageDigest

/** تحليل أول بيانات بالاتصال: TLS ClientHello/ServerHello أو طلب HTTP غير مشفر. */
object Inspect {
    class ClientHello(val sni: String?, val alpn: List<String>, val maxVersion: Int, val ja3: String, val ech: Boolean = false)
    class ServerHello(val version: Int, val cipher: Int, val alpn: String?)
    class Http(val host: String?, val request: String, val ua: String?)

    private fun u16(b: ByteArray, o: Int) = Packets.u16(b, o)
    private fun grease(v: Int) = (v and 0x0F0F) == 0x0A0A && (v ushr 8) == (v and 0xFF)

    fun clientHello(b: ByteArray, off: Int, len: Int): ClientHello? {
        try {
            val end = off + len
            if (len < 47 || b[off].toInt() != 0x16 || b[off + 5].toInt() != 0x01) return null
            var i = off + 9
            val legacy = u16(b, i); i += 2 + 32
            i += 1 + (b[i].toInt() and 0xFF)                     // session id
            val csLen = u16(b, i); i += 2
            val ciphers = ArrayList<Int>()
            var k = 0
            while (k < csLen && i + k + 1 < end) { val c = u16(b, i + k); if (!grease(c)) ciphers += c; k += 2 }
            i += csLen
            i += 1 + (b[i].toInt() and 0xFF)                     // compression
            if (i + 2 > end) return ClientHello(null, emptyList(), legacy, "")
            val extEnd = minOf(end, i + 2 + u16(b, i)); i += 2
            var sni: String? = null
            val alpn = ArrayList<String>()
            val exts = ArrayList<Int>(); val groups = ArrayList<Int>(); val fmts = ArrayList<Int>()
            var maxV = legacy
            var ech = false
            while (i + 4 <= extEnd) {
                val type = u16(b, i); val l = u16(b, i + 2); val d = i + 4
                if (d + l > extEnd) break
                if (!grease(type)) exts += type
                when (type) {
                    0 -> if (l >= 5) {
                        val nl = u16(b, d + 3)
                        if (d + 5 + nl <= d + l) sni = String(b, d + 5, nl, Charsets.US_ASCII).lowercase()
                    }
                    16 -> {
                        var j = d + 2
                        while (j < d + l) { val sl = b[j].toInt() and 0xFF; if (j + 1 + sl > d + l) break
                            alpn += String(b, j + 1, sl, Charsets.US_ASCII); j += 1 + sl }
                    }
                    10 -> { var j = d + 2; while (j + 1 < d + l) { val g = u16(b, j); if (!grease(g)) groups += g; j += 2 } }
                    11 -> { for (j in d + 1 until d + l) fmts += b[j].toInt() and 0xFF }
                    0xFE0D -> ech = true
                    43 -> { var j = d + 1; while (j + 1 < d + l) { val v = u16(b, j); if (!grease(v) && v > maxV) maxV = v; j += 2 } }
                }
                i = d + l
            }
            val ja3s = listOf(legacy.toString(), ciphers.joinToString("-"), exts.joinToString("-"),
                groups.joinToString("-"), fmts.joinToString("-")).joinToString(",")
            val md5 = MessageDigest.getInstance("MD5").digest(ja3s.toByteArray()).joinToString("") { "%02x".format(it) }
            return ClientHello(sni, alpn, maxV, md5, ech)
        } catch (_: Exception) { return null }
    }

    fun serverHello(b: ByteArray, off: Int, len: Int): ServerHello? {
        try {
            val end = off + len
            if (len < 45 || b[off].toInt() != 0x16 || b[off + 5].toInt() != 0x02) return null
            var i = off + 9
            var ver = u16(b, i); i += 2 + 32
            i += 1 + (b[i].toInt() and 0xFF)
            val cipher = u16(b, i); i += 2
            i += 1
            var alpn: String? = null
            if (i + 2 <= end) {
                val extEnd = minOf(end, i + 2 + u16(b, i)); i += 2
                while (i + 4 <= extEnd) {
                    val type = u16(b, i); val l = u16(b, i + 2); val d = i + 4
                    if (d + l > extEnd) break
                    if (type == 43 && l == 2) ver = u16(b, d)
                    if (type == 16 && l >= 3) { val sl = b[d + 2].toInt() and 0xFF; if (d + 3 + sl <= d + l) alpn = String(b, d + 3, sl, Charsets.US_ASCII) }
                    i = d + l
                }
            }
            return ServerHello(ver, cipher, alpn)
        } catch (_: Exception) { return null }
    }

    private val methods = listOf("GET ", "POST ", "HEAD ", "PUT ", "DELETE ", "OPTIONS ", "PATCH ", "CONNECT ")

    fun http(b: ByteArray, off: Int, len: Int): Http? {
        if (len < 14) return null
        val head = String(b, off, minOf(len, 4096), Charsets.ISO_8859_1)
        if (methods.none { head.startsWith(it) }) return null
        val lines = head.split("\r\n")
        val req = lines.first().substringBeforeLast(" HTTP/").take(300)
        fun hdr(n: String) = lines.firstOrNull { it.startsWith("$n:", ignoreCase = true) }?.substringAfter(':')?.trim()
        val host = hdr("Host")?.substringBefore(':')?.lowercase()?.ifEmpty { null }
        return Http(host, req, hdr("User-Agent")?.take(200))
    }

    fun versionName(v: Int) = when (v) {
        0x0304 -> "TLS 1.3"; 0x0303 -> "TLS 1.2"; 0x0302 -> "TLS 1.1"; 0x0301 -> "TLS 1.0"; 0x0300 -> "SSL 3.0"
        else -> "TLS 0x%04x".format(v)
    }

    fun cipherName(c: Int) = when (c) {
        0x1301 -> "AES-128-GCM"; 0x1302 -> "AES-256-GCM"; 0x1303 -> "ChaCha20-Poly1305"
        0xC02B -> "ECDHE-ECDSA-AES128-GCM"; 0xC02C -> "ECDHE-ECDSA-AES256-GCM"
        0xC02F -> "ECDHE-RSA-AES128-GCM"; 0xC030 -> "ECDHE-RSA-AES256-GCM"
        0xCCA8 -> "ECDHE-RSA-ChaCha20"; 0xCCA9 -> "ECDHE-ECDSA-ChaCha20"
        0x009C -> "RSA-AES128-GCM"; 0x009D -> "RSA-AES256-GCM"; 0x002F -> "RSA-AES128-CBC"; 0x0035 -> "RSA-AES256-CBC"
        0x000A -> "3DES (ضعيف)"; 0x0005 -> "RC4 (ضعيف)"
        else -> "0x%04X".format(c)
    }

    fun weak(version: Int, cipher: Int) = version < 0x0303 || cipher == 0x000A || cipher == 0x0005
}

package com.dedgurd.app.vpn

import java.net.InetAddress

object Dns {
    class Question(val id: Int, val name: String, val type: Int, val end: Int)

    fun typeName(t: Int) = when (t) {
        1 -> "A"; 28 -> "AAAA"; 5 -> "CNAME"; 65 -> "HTTPS"; 64 -> "SVCB"; 12 -> "PTR"
        15 -> "MX"; 16 -> "TXT"; 33 -> "SRV"; 2 -> "NS"; 6 -> "SOA"; else -> "TYPE$t"
    }

    fun question(b: ByteArray, off: Int, len: Int): Question? {
        if (len < 17) return null
        if ((b[off + 2].toInt() and 0x80) != 0) return null    // رد مو استعلام
        if (Packets.u16(b, off + 4) < 1) return null
        val r = readName(b, off, len, off + 12) ?: return null
        val i = r.second
        if (i + 4 > off + len) return null
        return Question(Packets.u16(b, off), r.first.lowercase(), Packets.u16(b, i), i + 4)
    }

    /** يقرأ اسم DNS مع دعم الضغط. يرجع (الاسم، الموضع بعد الاسم). */
    fun readName(b: ByteArray, base: Int, len: Int, start: Int): Pair<String, Int>? {
        val lim = base + len
        val sb = StringBuilder()
        var i = start
        var after = -1
        var jumps = 0
        while (true) {
            if (i >= lim) return null
            val l = b[i].toInt() and 0xFF
            if (l == 0) { if (after < 0) after = i + 1; break }
            if (l and 0xC0 == 0xC0) {
                if (i + 1 >= lim || ++jumps > 16) return null
                if (after < 0) after = i + 2
                i = base + (((l and 0x3F) shl 8) or (b[i + 1].toInt() and 0xFF))
                continue
            }
            if (i + 1 + l > lim || sb.length > 255) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (k in 1..l) sb.append((b[i + k].toInt() and 0xFF).toChar())
            i += l + 1
        }
        return sb.toString() to after
    }

    /** رد مصنوع: sinkhole (0.0.0.0 / ::) أو rcode محدد بدون إجابات. */
    fun reply(b: ByteArray, off: Int, q: Question, sinkhole: Boolean, rcode: Int): ByteArray {
        val qLen = q.end - off
        val answer = sinkhole && (q.type == 1 || q.type == 28)
        val rd = if (q.type == 1) 4 else 16
        val out = ByteArray(qLen + if (answer) 12 + rd else 0)
        System.arraycopy(b, off, out, 0, qLen)
        out[2] = (0x80 or (out[2].toInt() and 0x79)).toByte()
        out[3] = (0x80 or if (answer) 0 else (rcode and 0xF)).toByte()
        out[4] = 0; out[5] = 1
        out[6] = 0; out[7] = if (answer) 1 else 0
        out[8] = 0; out[9] = 0; out[10] = 0; out[11] = 0
        if (answer) {
            var o = qLen
            out[o++] = 0xC0.toByte(); out[o++] = 0x0C
            out[o++] = (q.type ushr 8).toByte(); out[o++] = q.type.toByte()
            out[o++] = 0; out[o++] = 1
            out[o++] = 0; out[o++] = 0; out[o++] = 0; out[o++] = 60
            out[o++] = 0; out[o] = rd.toByte()
        }
        return out
    }

    class Answer(val ips: List<String>, val cnames: List<String>, val rcode: Int)

    fun inspect(b: ByteArray, len: Int): Answer? {
        if (len < 12) return null
        val qd = Packets.u16(b, 4); val an = Packets.u16(b, 6)
        val rcode = b[3].toInt() and 0xF
        var i = 12
        repeat(qd) {
            val r = readName(b, 0, len, i) ?: return null
            i = r.second + 4
        }
        val ips = ArrayList<String>(); val cn = ArrayList<String>()
        repeat(an) {
            val r = readName(b, 0, len, i) ?: return Answer(ips, cn, rcode)
            i = r.second
            if (i + 10 > len) return Answer(ips, cn, rcode)
            val type = Packets.u16(b, i); val rdl = Packets.u16(b, i + 8)
            val rdata = i + 10
            if (rdata + rdl > len) return Answer(ips, cn, rcode)
            when {
                type == 1 && rdl == 4 -> ips += InetAddress.getByAddress(b.copyOfRange(rdata, rdata + 4)).hostAddress ?: ""
                type == 28 && rdl == 16 -> ips += InetAddress.getByAddress(b.copyOfRange(rdata, rdata + 16)).hostAddress ?: ""
                type == 5 -> readName(b, 0, len, rdata)?.let { cn += it.first.lowercase() }
            }
            i = rdata + rdl
        }
        return Answer(ips, cn, rcode)
    }
}

/** يستخرج اسم النطاق من TLS ClientHello (SNI) أو ترويسة Host بـ HTTP. */
object Sniff {
    fun host(b: ByteArray, off: Int, len: Int): String? = tls(b, off, len) ?: http(b, off, len)

    private fun tls(b: ByteArray, off: Int, len: Int): String? {
        try {
            val end = off + len
            if (len < 43 || b[off].toInt() != 0x16 || b[off + 5].toInt() != 0x01) return null
            var i = off + 5 + 4 + 2 + 32
            i += 1 + (b[i].toInt() and 0xFF)
            i += 2 + Packets.u16(b, i)
            i += 1 + (b[i].toInt() and 0xFF)
            if (i + 2 > end) return null
            val extEnd = minOf(end, i + 2 + Packets.u16(b, i))
            i += 2
            while (i + 4 <= extEnd) {
                val type = Packets.u16(b, i); val l = Packets.u16(b, i + 2)
                i += 4
                if (type == 0 && i + 5 <= extEnd) {
                    val nl = Packets.u16(b, i + 3)
                    if (b[i + 2].toInt() == 0 && i + 5 + nl <= extEnd)
                        return String(b, i + 5, nl, Charsets.US_ASCII).lowercase()
                    return null
                }
                i += l
            }
        } catch (_: Exception) { }
        return null
    }

    private val methods = listOf("GET ", "POST", "HEAD", "PUT ", "DELE", "OPTI", "PATC", "CONN")

    private fun http(b: ByteArray, off: Int, len: Int): String? {
        if (len < 16) return null
        val head = String(b, off, minOf(len, 2048), Charsets.ISO_8859_1)
        if (methods.none { head.startsWith(it) }) return null
        val idx = head.indexOf("\r\nHost:", ignoreCase = true)
        if (idx < 0) return null
        val s = idx + 7
        val e = head.indexOf("\r\n", s).let { if (it < 0) head.length else it }
        return head.substring(s, e).trim().substringBefore(':').lowercase().ifEmpty { null }
    }
}

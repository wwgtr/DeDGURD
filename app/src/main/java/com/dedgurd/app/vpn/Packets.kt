package com.dedgurd.app.vpn

import java.net.InetAddress

/** تحليل وبناء حزم IP/UDP/DNS الضرورية. */
object Packets {
    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    class Parsed(
        val version: Int, val proto: Int,
        val src: InetAddress, val dst: InetAddress,
        val srcPort: Int, val dstPort: Int,
        val payloadOff: Int, val payloadLen: Int
    )

    fun parse(b: ByteArray, len: Int): Parsed? {
        if (len < 20) return null
        val ver = (b[0].toInt() ushr 4) and 0xF
        return when (ver) {
            4 -> {
                val ihl = (b[0].toInt() and 0xF) * 4
                if (ihl < 20 || len < ihl) return null
                val proto = b[9].toInt() and 0xFF
                val src = InetAddress.getByAddress(b.copyOfRange(12, 16))
                val dst = InetAddress.getByAddress(b.copyOfRange(16, 20))
                transport(4, proto, src, dst, b, ihl, len)
            }
            6 -> {
                if (len < 40) return null
                val proto = b[6].toInt() and 0xFF   // نتجاهل extension headers (نادرة)
                val src = InetAddress.getByAddress(b.copyOfRange(8, 24))
                val dst = InetAddress.getByAddress(b.copyOfRange(24, 40))
                transport(6, proto, src, dst, b, 40, len)
            }
            else -> null
        }
    }

    private fun transport(v: Int, proto: Int, src: InetAddress, dst: InetAddress, b: ByteArray, off: Int, len: Int): Parsed {
        var sp = 0; var dp = 0; var pOff = off; var pLen = 0
        if ((proto == PROTO_TCP || proto == PROTO_UDP) && len >= off + 4) {
            sp = u16(b, off); dp = u16(b, off + 2)
            if (proto == PROTO_UDP && len >= off + 8) { pOff = off + 8; pLen = minOf(u16(b, off + 4) - 8, len - pOff) }
        }
        return Parsed(v, proto, src, dst, sp, dp, pOff, maxOf(pLen, 0))
    }

    fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
    private fun put16(b: ByteArray, o: Int, v: Int) { b[o] = (v ushr 8).toByte(); b[o + 1] = v.toByte() }

    /** يبني حزمة IPv4/UDP رد من عنوان DNS الوهمي للتطبيق. */
    fun udp4Reply(from: InetAddress, fromPort: Int, to: InetAddress, toPort: Int, data: ByteArray, dataLen: Int): ByteArray {
        val total = 20 + 8 + dataLen
        val p = ByteArray(total)
        p[0] = 0x45; put16(p, 2, total); put16(p, 6, 0x4000); p[8] = 64; p[9] = PROTO_UDP.toByte()
        System.arraycopy(from.address, 0, p, 12, 4)
        System.arraycopy(to.address, 0, p, 16, 4)
        var sum = 0
        for (i in 0 until 20 step 2) sum += u16(p, i)
        while (sum ushr 16 != 0) sum = (sum and 0xFFFF) + (sum ushr 16)
        put16(p, 10, sum.inv() and 0xFFFF)
        put16(p, 20, fromPort); put16(p, 22, toPort); put16(p, 24, 8 + dataLen) // checksum 0 = مسموح بـ IPv4
        System.arraycopy(data, 0, p, 28, dataLen)
        return p
    }

    // ---------------- DNS ----------------
    class Question(val name: String, val type: Int, val end: Int)

    fun dnsQuestion(b: ByteArray, off: Int, len: Int): Question? {
        if (len < 12) return null
        if (u16(b, off + 4) < 1) return null
        var i = off + 12
        val sb = StringBuilder()
        val lim = off + len
        while (i < lim) {
            val l = b[i].toInt() and 0xFF
            if (l == 0) { i++; break }
            if (l and 0xC0 != 0) return null
            if (i + 1 + l > lim) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (k in 1..l) sb.append((b[i + k].toInt() and 0xFF).toChar())
            i += l + 1
        }
        if (i + 4 > lim) return null
        return Question(sb.toString().lowercase(), u16(b, i), i + 4)
    }

    const val TYPE_A = 1
    const val TYPE_AAAA = 28

    /**
     * رد محظور: لـ A/AAAA نرجع 0.0.0.0 / :: (التطبيقات تتعامل وياه أسرع من NXDOMAIN)،
     * ولغيرها NXDOMAIN. [sinkIp]=false ترجع NXDOMAIN دائماً.
     */
    fun dnsBlocked(b: ByteArray, off: Int, q: Question, sinkIp: Boolean): ByteArray {
        val qLen = q.end - off
        val answer = sinkIp && (q.type == TYPE_A || q.type == TYPE_AAAA)
        val rdLen = if (q.type == TYPE_A) 4 else 16
        val out = ByteArray(qLen + if (answer) 12 + rdLen else 0)
        System.arraycopy(b, off, out, 0, qLen)
        val rd = out[2].toInt() and 0x01
        out[2] = (0x80 or (out[2].toInt() and 0x78) or rd).toByte()      // QR=1, نفس opcode و RD
        out[3] = (0x80 or if (answer) 0 else 3).toByte()                   // RA=1, rcode
        put16(out, 4, 1); put16(out, 6, if (answer) 1 else 0); put16(out, 8, 0); put16(out, 10, 0)
        if (answer) {
            var o = qLen
            out[o++] = 0xC0.toByte(); out[o++] = 0x0C
            put16(out, o, q.type); o += 2
            put16(out, o, 1); o += 2
            out[o++] = 0; out[o++] = 0; out[o++] = 0x01; out[o++] = 0x2C   // TTL 300
            put16(out, o, rdLen)
        }
        return out
    }
}

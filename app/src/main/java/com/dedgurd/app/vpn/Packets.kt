package com.dedgurd.app.vpn

import java.net.Inet4Address
import java.net.InetAddress

/** تحليل وبناء حزم IPv4/IPv6 و TCP/UDP. */
object Packets {
    const val TCP = 6
    const val UDP = 17
    const val FIN = 0x01
    const val SYN = 0x02
    const val RST = 0x04
    const val PSH = 0x08
    const val ACK = 0x10

    class Ip(val ver: Int, val proto: Int, val src: InetAddress, val dst: InetAddress, val hdrLen: Int, val end: Int)

    class Tcp(
        val srcPort: Int, val dstPort: Int, val seq: Int, val ack: Int, val flags: Int,
        val window: Int, val dataOff: Int, val dataLen: Int, val mss: Int
    ) {
        fun has(f: Int) = flags and f != 0
    }

    class Udp(val srcPort: Int, val dstPort: Int, val dataOff: Int, val dataLen: Int)

    fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
    fun u32(b: ByteArray, o: Int) = (u16(b, o) shl 16) or u16(b, o + 2)
    private fun p16(b: ByteArray, o: Int, v: Int) { b[o] = (v ushr 8).toByte(); b[o + 1] = v.toByte() }
    private fun p32(b: ByteArray, o: Int, v: Int) { p16(b, o, v ushr 16); p16(b, o + 2, v) }

    fun parseIp(b: ByteArray, len: Int): Ip? {
        if (len < 20) return null
        when ((b[0].toInt() ushr 4) and 0xF) {
            4 -> {
                val ihl = (b[0].toInt() and 0xF) * 4
                val total = minOf(u16(b, 2), len)
                if (ihl < 20 || total < ihl) return null
                // نتجاهل الأجزاء المقطعة (fragments) غير الأولى
                if ((u16(b, 6) and 0x1FFF) != 0) return null
                return Ip(4, b[9].toInt() and 0xFF,
                    InetAddress.getByAddress(b.copyOfRange(12, 16)),
                    InetAddress.getByAddress(b.copyOfRange(16, 20)), ihl, total)
            }
            6 -> {
                if (len < 40) return null
                val end = minOf(40 + u16(b, 4), len)
                var next = b[6].toInt() and 0xFF
                var off = 40
                // تخطي extension headers الشائعة
                var guard = 0
                while ((next == 0 || next == 43 || next == 60) && off + 8 <= end && guard++ < 8) {
                    next = b[off].toInt() and 0xFF
                    off += (b[off + 1].toInt() and 0xFF) * 8 + 8
                }
                if (next == 44 || off > end) return null
                return Ip(6, next,
                    InetAddress.getByAddress(b.copyOfRange(8, 24)),
                    InetAddress.getByAddress(b.copyOfRange(24, 40)), off, end)
            }
        }
        return null
    }

    fun parseTcp(b: ByteArray, ip: Ip): Tcp? {
        val o = ip.hdrLen
        if (ip.end < o + 20) return null
        val doff = ((b[o + 12].toInt() ushr 4) and 0xF) * 4
        if (doff < 20 || o + doff > ip.end) return null
        var mss = 0
        var i = o + 20
        while (i < o + doff) {
            val kind = b[i].toInt() and 0xFF
            if (kind == 0) break
            if (kind == 1) { i++; continue }
            if (i + 1 >= o + doff) break
            val l = b[i + 1].toInt() and 0xFF
            if (l < 2) break
            if (kind == 2 && l == 4 && i + 3 < o + doff) mss = u16(b, i + 2)
            i += l
        }
        return Tcp(u16(b, o), u16(b, o + 2), u32(b, o + 4), u32(b, o + 8),
            b[o + 13].toInt() and 0x3F, u16(b, o + 14), o + doff, ip.end - o - doff, mss)
    }

    fun parseUdp(b: ByteArray, ip: Ip): Udp? {
        val o = ip.hdrLen
        if (ip.end < o + 8) return null
        val l = minOf(u16(b, o + 4), ip.end - o)
        if (l < 8) return null
        return Udp(u16(b, o), u16(b, o + 2), o + 8, l - 8)
    }

    private var ipId = 0

    private fun ipHeader(p: ByteArray, src: InetAddress, dst: InetAddress, proto: Int, l4Len: Int): Int {
        return if (src is Inet4Address) {
            val total = 20 + l4Len
            p[0] = 0x45; p16(p, 2, total); p16(p, 4, (ipId++) and 0xFFFF); p16(p, 6, 0x4000)
            p[8] = 64; p[9] = proto.toByte()
            System.arraycopy(src.address, 0, p, 12, 4)
            System.arraycopy(dst.address, 0, p, 16, 4)
            p16(p, 10, checksum(p, 0, 20, 0))
            20
        } else {
            p[0] = 0x60; p16(p, 4, l4Len); p[6] = proto.toByte(); p[7] = 64
            System.arraycopy(src.address, 0, p, 8, 16)
            System.arraycopy(dst.address, 0, p, 24, 16)
            40
        }
    }

    private fun pseudo(src: InetAddress, dst: InetAddress, proto: Int, len: Int): Long {
        var s = 0L
        val a = src.address; val d = dst.address
        var i = 0
        while (i < a.size) { s += u16(a, i) + u16(d, i); i += 2 }
        return s + proto + len
    }

    fun checksum(b: ByteArray, off: Int, len: Int, initial: Long): Int {
        var sum = initial
        var i = off
        val end = off + len
        while (i < end - 1) { sum += ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF); i += 2 }
        if (i < end) sum += (b[i].toInt() and 0xFF) shl 8
        while (sum ushr 16 != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }

    fun tcp(
        src: InetAddress, srcPort: Int, dst: InetAddress, dstPort: Int,
        seq: Int, ack: Int, flags: Int, window: Int,
        data: ByteArray? = null, off: Int = 0, len: Int = 0, mss: Int = 0
    ): ByteArray {
        val opt = if (mss > 0) 4 else 0
        val l4 = 20 + opt + len
        val hl = if (src is Inet4Address) 20 else 40
        val p = ByteArray(hl + l4)
        ipHeader(p, src, dst, TCP, l4)
        val o = hl
        p16(p, o, srcPort); p16(p, o + 2, dstPort); p32(p, o + 4, seq); p32(p, o + 8, ack)
        p[o + 12] = (((20 + opt) / 4) shl 4).toByte(); p[o + 13] = flags.toByte()
        p16(p, o + 14, window.coerceIn(0, 65535))
        if (mss > 0) { p[o + 20] = 2; p[o + 21] = 4; p16(p, o + 22, mss) }
        if (len > 0 && data != null) System.arraycopy(data, off, p, o + 20 + opt, len)
        p16(p, o + 16, checksum(p, o, l4, pseudo(src, dst, TCP, l4)))
        return p
    }

    fun udp(src: InetAddress, srcPort: Int, dst: InetAddress, dstPort: Int, data: ByteArray, off: Int, len: Int): ByteArray {
        val l4 = 8 + len
        val hl = if (src is Inet4Address) 20 else 40
        val p = ByteArray(hl + l4)
        ipHeader(p, src, dst, UDP, l4)
        val o = hl
        p16(p, o, srcPort); p16(p, o + 2, dstPort); p16(p, o + 4, l4)
        System.arraycopy(data, off, p, o + 8, len)
        var c = checksum(p, o, l4, pseudo(src, dst, UDP, l4))
        if (c == 0) c = 0xFFFF
        p16(p, o + 6, c)
        return p
    }
}

/** طابور بايتات بسيط قابل للنمو. */
class ByteQueue(initial: Int = 4096) {
    private var buf = ByteArray(initial)
    private var start = 0
    var size = 0; private set

    fun isEmpty() = size == 0

    fun append(src: ByteArray, off: Int, len: Int) {
        if (start + size + len > buf.size) {
            if (size + len <= buf.size) {
                System.arraycopy(buf, start, buf, 0, size)
            } else {
                var n = buf.size * 2
                while (n < size + len) n *= 2
                val nb = ByteArray(n)
                System.arraycopy(buf, start, nb, 0, size)
                buf = nb
            }
            start = 0
        }
        System.arraycopy(src, off, buf, start + size, len)
        size += len
    }

    fun discard(n: Int) {
        val k = n.coerceIn(0, size)
        start += k; size -= k
        if (size == 0) start = 0
    }

    fun array() = buf
    fun offset() = start

    fun clear() { start = 0; size = 0 }
}

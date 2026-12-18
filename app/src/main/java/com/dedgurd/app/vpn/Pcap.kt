package com.dedgurd.app.vpn

import android.content.Context
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** يسجل كل الحزم بملف PCAP ينفتح بـ Wireshark (LINKTYPE_RAW). */
class Pcap(ctx: Context) {
    val file = File(ctx.filesDir, "capture.pcap")
    private val out: BufferedOutputStream
    private var size = 0L
    private val hdr = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
    @Volatile var full = false; private set

    init {
        out = BufferedOutputStream(FileOutputStream(file, false), 256 * 1024)
        val g = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        g.putInt(0xA1B2C3D4.toInt()); g.putShort(2); g.putShort(4); g.putInt(0); g.putInt(0)
        g.putInt(65535); g.putInt(101)
        out.write(g.array()); size = 24
    }

    fun write(p: ByteArray, len: Int = p.size) {
        if (full) return
        val now = System.currentTimeMillis()
        hdr.clear()
        hdr.putInt((now / 1000).toInt()); hdr.putInt(((now % 1000) * 1000).toInt()); hdr.putInt(len); hdr.putInt(len)
        try {
            out.write(hdr.array()); out.write(p, 0, len)
            size += 16 + len
            if (size > MAX) { full = true; out.flush() }
        } catch (_: Exception) { full = true }
    }

    fun close() { runCatching { out.flush(); out.close() } }

    companion object {
        const val MAX = 300L * 1024 * 1024
        fun file(ctx: Context) = File(ctx.filesDir, "capture.pcap")
    }
}

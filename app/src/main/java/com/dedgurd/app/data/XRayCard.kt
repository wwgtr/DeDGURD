package com.dedgurd.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** يرسم تقرير الأشعة كصورة PNG حتى تنشارك. يدعم العربي من اليمين لليسار بشكل صحيح. */
object XRayCard {
    private const val W = 1080
    private const val PAD = 64f
    private val bg = 0xFF070B10.toInt(); private val card = 0xFF0F151D.toInt(); private val line = 0xFF1F2A37.toInt()
    private val mint = 0xFF2EF2A6.toInt(); private val cyan = 0xFF4CC9F0.toInt(); private val warn = 0xFFFFB020.toInt()
    private val danger = 0xFFFF4D6D.toInt(); private val hi = 0xFFE8EEF5.toInt(); private val lo = 0xFF8A97A8.toInt()

    private fun tp(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun layout(text: String, p: TextPaint, width: Int, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL) =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width).setAlignment(align)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL).setLineSpacing(0f, 1.15f).build()

    fun render(ctx: Context, r: XRay.Report): File {
        val inner = (W - PAD * 2).toInt()
        val blocks = ArrayList<Pair<Float, (Canvas, Float) -> Unit>>()   // (height, draw at y)
        fun add(h: Float, d: (Canvas, Float) -> Unit) { blocks.add(h to d) }

        // الرأس
        add(190f) { c, y ->
            val icon = runCatching { ctx.packageManager.getApplicationIcon(r.pkg).toBitmap(132, 132) }.getOrNull()
            icon?.let { c.drawBitmap(it, W - PAD - 132, y, null) }
            val t = layout(r.label, tp(56f, hi, true), inner - 160)
            c.save(); c.translate(PAD, y + 6); t.draw(c); c.restore()
            val d = layout("أشعة أول ${r.seconds} ثانية  •  " + SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(r.start)),
                tp(30f, lo), inner - 160)
            c.save(); c.translate(PAD, y + 90); d.draw(c); c.restore()
        }
        // التقييم
        add(170f) { c, y ->
            val col = when { r.score >= 85 -> mint; r.score >= 70 -> cyan; r.score >= 55 -> warn; else -> danger }
            val rr = RectF(PAD, y, W - PAD, y + 140)
            c.drawRoundRect(rr, 36f, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = card })
            val g = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(PAD, y, W - PAD, y, col, 0x00000000, Shader.TileMode.CLAMP); alpha = 60 }
            c.drawRoundRect(rr, 36f, 36f, g)
            val s = layout("تقييم الخصوصية  ${r.score} / 100", tp(44f, col, true), inner - 60)
            c.save(); c.translate(PAD + 30, y + 40); s.draw(c); c.restore()
        }
        // الأرقام
        val stats = listOf(
            "اتصال" to r.conns.size.toString(), "متتبع" to r.trackers.size.toString(),
            "دولة" to r.countries.size.toString(), "شركة" to r.companies.size.toString(),
            "رفع" to fmt(r.up), "تنزيل" to fmt(r.down)
        )
        add(300f) { c, y ->
            val cw = (W - PAD * 2 - 40) / 3
            stats.forEachIndexed { i, (k, v) ->
                val col = i % 3; val row = i / 3
                val x = W - PAD - (col + 1) * cw - col * 20
                val yy = y + row * 150
                c.drawRoundRect(RectF(x, yy, x + cw, yy + 130), 28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = card })
                val vl = layout(v, tp(48f, hi, true), cw.toInt() - 30, Layout.Alignment.ALIGN_CENTER)
                c.save(); c.translate(x + 15, yy + 18); vl.draw(c); c.restore()
                val kl = layout(k, tp(28f, lo), cw.toInt() - 30, Layout.Alignment.ALIGN_CENTER)
                c.save(); c.translate(x + 15, yy + 84); kl.draw(c); c.restore()
            }
        }
        fun section(title: String, rows: List<Pair<String, Int>>) {
            if (rows.isEmpty()) return
            add(70f) { c, y -> val l = layout(title, tp(36f, mint, true), inner); c.save(); c.translate(PAD, y + 10); l.draw(c); c.restore() }
            rows.take(10).forEach { (t, col) ->
                add(58f) { c, y ->
                    c.drawCircle(W - PAD - 10, y + 26, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
                    val l = layout(t, tp(32f, hi), inner - 40)
                    c.save(); c.translate(PAD, y + 6); l.draw(c); c.restore()
                }
            }
            if (rows.size > 10) add(50f) { c, y -> val l = layout("و ${rows.size - 10} غيرهم", tp(28f, lo), inner); c.save(); c.translate(PAD, y); l.draw(c); c.restore() }
        }
        if (r.trackersEarly.isNotEmpty())
            section("اتصل بالمتتبعين خلال أول 10 ثواني", r.trackersEarly.map { it to danger })
        section("جهات التتبع", r.trackers.map { it to warn })
        section("الدول", r.countries.map { (cc, n) -> "${Geo.countryName(cc)}  ($n)" to cyan })
        section("مؤشرات مشبوهة", r.flags.map { (f, n) -> "$f  ($n)" to danger })
        add(120f) { c, y ->
            c.drawLine(PAD, y + 30, W - PAD, y + 30, Paint().apply { color = line; strokeWidth = 2f })
            val l = layout("DeDGURD  —  جدار حماية وكاشف تجسس", tp(28f, lo), inner, Layout.Alignment.ALIGN_CENTER)
            c.save(); c.translate(PAD, y + 55); l.draw(c); c.restore()
        }

        val h = (PAD * 2 + blocks.sumOf { it.first.toDouble() }).toInt()
        val bmp = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(bg)
        c.drawRect(0f, 0f, W.toFloat(), 8f, Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), 0f, mint, cyan, Shader.TileMode.CLAMP) })
        var y = PAD
        for ((bh, draw) in blocks) { draw(c, y); y += bh }
        val out = File(File(ctx.cacheDir, "exports").apply { mkdirs() }, "DeDGURD-xray-${r.id}.png")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return out
    }

    private fun fmt(b: Long) = when {
        b < 1024 -> "$b B"; b < 1048576 -> "%.0f KB".format(Locale.US, b / 1024.0)
        else -> "%.1f MB".format(Locale.US, b / 1048576.0)
    }
}

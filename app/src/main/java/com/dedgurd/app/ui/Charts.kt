package com.dedgurd.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** منحنى سرعة حي (تنزيل + رفع). */
@Composable
fun SpeedChart(samples: List<Pair<Long, Long>>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val max = (samples.maxOfOrNull { maxOf(it.first, it.second) } ?: 1L).coerceAtLeast(16 * 1024L).toFloat()
        val n = samples.size.coerceAtLeast(2)
        val stepX = size.width / (n - 1)
        // خطوط شبكة خفيفة
        for (i in 1..3) {
            val y = size.height * i / 4f
            drawLine(Line.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width, y), 1f)
        }
        fun series(sel: (Pair<Long, Long>) -> Long, color: Color, fill: Boolean) {
            val pts = samples.mapIndexed { i, p ->
                // الأحدث على اليسار حتى يمشي المنحنى بنفس اتجاه القراءة العربية
                Offset(size.width - i * stepX, size.height - (sel(p) / max) * size.height * 0.92f)
            }
            val path = Path()
            pts.forEachIndexed { i, o ->
                if (i == 0) path.moveTo(o.x, o.y)
                else {
                    val prev = pts[i - 1]
                    val mx = (prev.x + o.x) / 2
                    path.cubicTo(mx, prev.y, mx, o.y, o.x, o.y)
                }
            }
            if (fill) {
                val area = Path().apply { addPath(path); lineTo(pts.last().x, size.height); lineTo(pts.first().x, size.height); close() }
                drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.32f), Color.Transparent)))
            }
            drawPath(path, color, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
        }
        series({ it.first }, Warn, false)
        series({ it.second }, Mint, true)
    }
}

/** أعمدة 24 ساعة: كل عمود عدد الاتصالات، والجزء البنفسجي الخفي منها. */
@Composable
fun HourBars(data: Array<IntArray>, modifier: Modifier = Modifier) {
    val max = (data.maxOfOrNull { it[0] } ?: 1).coerceAtLeast(1)
    val anim by animateFloatAsState(1f, tween(600), label = "h")
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val gap = 3.dp.toPx()
            val w = (size.width - gap * 23) / 24
            for (h in 0 until 24) {
                // الساعة 0 على اليمين (RTL)
                val x = size.width - (h + 1) * w - h * gap
                val total = data[h][0] / max.toFloat() * size.height * anim
                val hid = data[h][1] / max.toFloat() * size.height * anim
                drawRoundRect(Surface2, Offset(x, 0f), Size(w, size.height), CornerRadius(w / 2.5f))
                if (total > 0) drawRoundRect(Cyan, Offset(x, size.height - total), Size(w, total), CornerRadius(w / 2.5f))
                if (hid > 0) drawRoundRect(Violet, Offset(x, size.height - hid), Size(w, hid), CornerRadius(w / 2.5f))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            listOf("12ص", "6ص", "12ظ", "6م", "11م").forEachIndexed { i, t ->
                Text(t, color = TextLo, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f), textAlign = when (i) { 0 -> androidx.compose.ui.text.style.TextAlign.Start; 4 -> androidx.compose.ui.text.style.TextAlign.End; else -> androidx.compose.ui.text.style.TextAlign.Center })
            }
        }
    }
}

/** أعمدة يومية: مسموح (سماوي) + محظور (أحمر) فوق بعض. */
@Composable
fun DailyBars(data: List<Triple<Long, Int, Int>>, modifier: Modifier = Modifier) {
    val max = (data.maxOfOrNull { it.second + it.third } ?: 1).coerceAtLeast(1)
    Canvas(modifier.fillMaxWidth().height(96.dp)) {
        val n = data.size.coerceAtLeast(1)
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        data.forEachIndexed { i, d ->
            val x = size.width - (i + 1) * w - i * gap
            val a = d.second / max.toFloat() * size.height
            val b = d.third / max.toFloat() * size.height
            drawRoundRect(Surface2, Offset(x, 0f), Size(w, size.height), CornerRadius(4.dp.toPx()))
            if (a + b > 0) drawRoundRect(Cyan, Offset(x, size.height - a - b), Size(w, a + b), CornerRadius(4.dp.toPx()))
            if (b > 0) drawRoundRect(Danger, Offset(x, size.height - b), Size(w, b), CornerRadius(4.dp.toPx()))
        }
    }
}

/** حلقة تقييم الخصوصية. */
@Composable
fun ScoreRing(score: Int, grade: String, size: Dp = 74.dp) {
    val color = gradeColor(grade)
    val anim by animateFloatAsState(score / 100f, tween(900), label = "s")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val st = 6.dp.toPx()
            drawArc(Surface2, 0f, 360f, false, style = Stroke(st), topLeft = Offset(st / 2, st / 2),
                size = Size(this.size.width - st, this.size.height - st))
            drawArc(Brush.sweepGradient(listOf(color.copy(alpha = 0.6f), color)), -90f, 360f * anim, false,
                style = Stroke(st, cap = StrokeCap.Round), topLeft = Offset(st / 2, st / 2),
                size = Size(this.size.width - st, this.size.height - st))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(grade, color = color, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
            Text("$score", color = TextLo, style = MaterialTheme.typography.labelSmall)
        }
    }
}

fun gradeColor(g: String) = when (g) {
    "A" -> Mint; "B" -> Cyan; "C" -> Warn; "D" -> Color(0xFFFF8A3D); else -> Danger
}

/** حلقة نسب (مثلاً واي فاي مقابل بيانات). */
@Composable
fun Donut(parts: List<Pair<Float, Color>>, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    val total = parts.sumOf { it.first.toDouble() }.toFloat().coerceAtLeast(0.0001f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val st = 12.dp.toPx()
            var start = -90f
            drawArc(Surface2, 0f, 360f, false, style = Stroke(st), topLeft = Offset(st / 2, st / 2),
                size = Size(size.width - st, size.height - st))
            for ((v, c) in parts) {
                val sweep = v / total * 360f
                if (sweep > 0.5f) drawArc(c, start, sweep - 1.5f, false, style = Stroke(st, cap = StrokeCap.Butt),
                    topLeft = Offset(st / 2, st / 2), size = Size(size.width - st, size.height - st))
                start += sweep
            }
        }
        content()
    }
}

/** شريط أفقي نسبي مع عنوان وقيمة. */
@Composable
fun MeterRow(label: String, value: String, fraction: Float, color: Color, sub: String? = null, lead: @Composable (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (lead != null) { lead(); Spacer(Modifier.width(10.dp)) }
            Column(Modifier.weight(1f)) {
                Text(label, color = TextHi, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                if (sub != null) Text(sub, color = TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            Text(value, color = TextHi, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(6.dp))
        val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(700), label = "m")
        Canvas(Modifier.fillMaxWidth().height(5.dp)) {
            drawRoundRect(Surface2, cornerRadius = CornerRadius(size.height))
            // يبدي من اليمين
            drawRoundRect(color, topLeft = Offset(size.width * (1 - f), 0f), size = Size(size.width * f, size.height),
                cornerRadius = CornerRadius(size.height))
        }
    }
}

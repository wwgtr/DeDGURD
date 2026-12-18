package com.dedgurd.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.dedgurd.app.data.AppInfo
import com.dedgurd.app.data.AppReport
import com.dedgurd.app.data.AppStat
import com.dedgurd.app.data.Score
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** تبويبات مقسمة بشكل كبسولة. */
@Composable
fun Segmented(items: List<String>, selected: Int, modifier: Modifier = Modifier, scroll: Boolean = false, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.clip(shape).background(Surface1).border(1.dp, Line, shape).padding(4.dp)
            .then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
    ) {
        items.forEachIndexed { i, t ->
            val bg by animateColorAsState(if (i == selected) Mint.copy(alpha = 0.16f) else Color.Transparent, label = "seg")
            val fg by animateColorAsState(if (i == selected) Mint else TextLo, label = "segf")
            Box(
                (if (scroll) Modifier else Modifier.weight(1f)).clip(RoundedCornerShape(10.dp)).background(bg)
                    .clickable { onSelect(i) }.padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) { Text(t, color = fg, style = MaterialTheme.typography.labelMedium, maxLines = 1, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
fun IconCircle(icon: ImageVector, color: Color, size: Dp = 34.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = color, modifier = Modifier.size(size * 0.55f))
    }
}

/** شارة رمز الدولة (بدل الأعلام). */
@Composable
fun CountryBadge(cc: String?) {
    if (cc.isNullOrEmpty() || cc == "--") return
    Text(cc, color = Cyan, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).border(1.dp, Cyan.copy(alpha = 0.4f), RoundedCornerShape(5.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp))
}

@Composable
fun GradeBadge(grade: String, size: Dp = 26.dp) {
    val c = gradeColor(grade)
    Box(Modifier.size(size).clip(CircleShape).background(c.copy(alpha = 0.15f)).border(1.dp, c.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.Center) {
        Text(grade, color = c, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelMedium)
    }
}

/** صف إعداد بأيقونة ملونة. */
@Composable
fun SettingRow(icon: ImageVector, color: Color, title: String, sub: String?, onClick: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconCircle(icon, color)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHi, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, color = TextLo, style = MaterialTheme.typography.bodySmall)
        }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
    }
}

/** تقرير التطبيق (صلاحيات، مصدر...) مع ذاكرة مؤقتة. */
object Reports {
    private val cache = ConcurrentHashMap<String, AppReport>()
    fun cached(pkg: String) = cache[pkg]
    suspend fun get(ctx: Context, pkg: String): AppReport? = cache[pkg] ?: withContext(Dispatchers.IO) {
        AppInfo.report(ctx, pkg)?.also { cache[pkg] = it }
    }
    fun clear() = cache.clear()
}

@Composable
fun rememberScore(pkg: String?, stat: AppStat?): Score? {
    val ctx = LocalContext.current
    val s by produceState<Score?>(initialValue = pkg?.let { p -> Reports.cached(p)?.let { AppInfo.score(it, stat) } }, pkg, stat) {
        if (pkg == null) { value = AppInfo.score(null, stat); return@produceState }
        value = AppInfo.score(Reports.get(ctx, pkg), stat)
    }
    return s
}

fun shareFile(ctx: Context, f: File, mime: String, title: String) {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(i, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

package com.dedgurd.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.Apps
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val CardShape = RoundedCornerShape(18.dp)

@Composable
fun AppIcon(pkg: String?, size: Dp = 40.dp) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(initialValue = pkg?.let { Apps.cachedIcon(it) }, pkg) {
        if (pkg != null && value == null) value = Apps.icon(ctx, pkg)
    }
    val shape = RoundedCornerShape(size * 0.28f)
    val b = bmp
    if (b != null) Image(b, null, Modifier.size(size).clip(shape))
    else Box(Modifier.size(size).clip(shape).background(Surface2))
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(CardShape).background(Surface1).border(1.dp, Line, CardShape).padding(16.dp),
        content = content
    )
}

@Composable
fun StatTile(label: String, value: String, color: Color, icon: ImageVector, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Row(
        modifier.clip(CardShape).background(Surface1).border(1.dp, Line, CardShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(value, color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(label, color = TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

/** زر قاعدة دائري: أخضر = مسموح، أحمر = محظور. */
@Composable
fun RulePill(blocked: Boolean, icon: ImageVector, blockedIcon: ImageVector, onClick: () -> Unit, enabledLook: Boolean = true) {
    val c = when {
        blocked -> Danger
        enabledLook -> Mint
        else -> TextLo
    }
    Box(
        Modifier.padding(horizontal = 3.dp).size(38.dp).clip(RoundedCornerShape(12.dp))
            .background(c.copy(alpha = if (blocked || enabledLook) 0.13f else 0.06f))
            .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(if (blocked) blockedIcon else icon, null, tint = c, modifier = Modifier.size(19.dp))
    }
}

@Composable
fun Tag(text: String, color: Color) {
    Text(
        text, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.13f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
fun SectionTitle(t: String, modifier: Modifier = Modifier) {
    Text(t, color = Mint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
        modifier = modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
fun SettingSwitch(title: String, desc: String?, checked: Boolean, danger: Boolean = false, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHi, style = MaterialTheme.typography.bodyLarge)
            if (desc != null) Text(desc, color = TextLo, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onChange, colors = SwitchDefaults.colors(
            checkedTrackColor = if (danger) Danger else Mint,
            checkedThumbColor = Color.White
        ))
    }
}

@Composable
fun KV(k: String, v: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(k, color = TextLo, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(110.dp))
        Text(v, color = TextHi, style = if (mono) MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            else MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 8, overflow = TextOverflow.Ellipsis)
    }
}

object Fmt {
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val full = SimpleDateFormat("yyyy/MM/dd  HH:mm:ss", Locale.US)
    fun time(t: Long): String = time.format(Date(t))
    fun full(t: Long): String = full.format(Date(t))
    fun bytes(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> "%.1f KB".format(Locale.US, b / 1024.0)
        b < 1024L * 1024 * 1024 -> "%.1f MB".format(Locale.US, b / 1048576.0)
        else -> "%.2f GB".format(Locale.US, b / 1073741824.0)
    }
    fun duration(ms: Long): String {
        val s = ms / 1000
        return when {
            s < 1 -> "${ms} ms"
            s < 60 -> "$s ث"
            s < 3600 -> "${s / 60} د ${s % 60} ث"
            else -> "${s / 3600} س ${(s % 3600) / 60} د"
        }
    }
    fun ago(t: Long): String {
        val d = (System.currentTimeMillis() - t) / 1000
        return when {
            d < 5 -> "الآن"
            d < 60 -> "قبل $d ث"
            d < 3600 -> "قبل ${d / 60} د"
            d < 86400 -> "قبل ${d / 3600} س"
            else -> "قبل ${d / 86400} يوم"
        }
    }
}

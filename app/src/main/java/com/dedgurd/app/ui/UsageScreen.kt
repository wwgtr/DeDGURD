package com.dedgurd.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.Usage
import com.dedgurd.app.data.UsageRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** بيانات الاستهلاك حسب الفترة (0 اليوم، 1 أسبوع، 2 شهر). */
@Composable
fun rememberUsage(period: Int): Pair<Boolean, List<UsageRow>?> {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Usage.hasPermission(ctx)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) granted = Usage.hasPermission(ctx) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    var rows by remember { mutableStateOf<List<UsageRow>?>(null) }
    LaunchedEffect(period, granted) {
        if (!granted) return@LaunchedEffect
        rows = null
        rows = withContext(Dispatchers.IO) { runCatching { Usage.query(ctx, Usage.startOf(period)) }.getOrDefault(emptyList()) }
    }
    return granted to rows
}

fun LazyListScope.usageItems(granted: Boolean, rows: List<UsageRow>?, openApp: (Int) -> Unit) {
    if (!granted) { item { Column(Modifier.padding(horizontal = 16.dp)) { UsagePermissionCard() } }; return }
    if (rows == null) { item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Mint) } }; return }
    val w = rows.sumOf { it.wifi }; val m = rows.sumOf { it.mobile }
    item {
        Panel(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Donut(listOf(w.toFloat() to Cyan, m.toFloat() to Warn), Modifier.size(110.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(Fmt.bytes(w + m), color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Text("المجموع", color = TextLo, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Legend(Cyan, "واي فاي", Fmt.bytes(w))
                    Legend(Warn, "بيانات الهاتف", Fmt.bytes(m))
                    Legend(TextLo, "تطبيقات استهلكت", "${rows.size}")
                }
            }
        }
    }
    item { SectionTitle("حسب التطبيق", Modifier.padding(horizontal = 16.dp)) }
    val max = (rows.firstOrNull()?.total ?: 1L).coerceAtLeast(1L)
    items(rows, key = { "u" + it.uid }) { u ->
        val ctx = LocalContext.current
        Box(Modifier.fillMaxWidth().clickable { if (u.uid >= 0) openApp(u.uid) }.padding(horizontal = 16.dp)) {
            MeterRow(u.app, Fmt.bytes(u.total), u.total.toFloat() / max, if (u.mobile > u.wifi) Warn else Cyan,
                sub = "واي فاي ${Fmt.bytes(u.wifi)}  •  بيانات ${Fmt.bytes(u.mobile)}") {
                AppIcon(Apps.packagesForUid(ctx, u.uid).firstOrNull(), 34.dp)
            }
        }
    }
}

@Composable
fun Legend(c: androidx.compose.ui.graphics.Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).padding(1.dp)) { androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawCircle(c) } }
        Spacer(Modifier.width(8.dp))
        Text(label, color = TextLo, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = TextHi, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

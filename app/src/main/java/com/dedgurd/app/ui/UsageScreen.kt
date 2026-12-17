package com.dedgurd.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

@Composable
fun UsageScreen(openApp: (Int) -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Usage.hasPermission(ctx)) }
    var period by rememberSaveable { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<UsageRow>?>(null) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) granted = Usage.hasPermission(ctx) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    if (!granted) {
        Column(Modifier.fillMaxSize().padding(16.dp)) { UsagePermissionCard() }
        return
    }
    LaunchedEffect(period) {
        rows = null
        rows = withContext(Dispatchers.IO) {
            runCatching { Usage.query(ctx, Usage.startOf(period)) }.getOrDefault(emptyList())
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("اليوم", "7 أيام", "هذا الشهر").forEachIndexed { i, t ->
                FilterChip(period == i, { period = i }, label = { Text(t) })
            }
        }
        val r = rows
        if (r == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Mint) }
            return
        }
        Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("واي فاي", Fmt.bytes(r.sumOf { it.wifi }), Cyan, Icons.Rounded.Wifi, Modifier.weight(1f))
            StatTile("بيانات الهاتف", Fmt.bytes(r.sumOf { it.mobile }), Warn, Icons.Rounded.SignalCellularAlt, Modifier.weight(1f))
        }
        val max = (r.firstOrNull()?.total ?: 1L).coerceAtLeast(1L)
        LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
            items(r, key = { it.uid }) { u ->
                Column(Modifier.fillMaxWidth().clickable { if (u.uid >= 0) openApp(u.uid) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(Apps.packagesForUid(ctx, u.uid).firstOrNull(), 34.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(u.app, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("واي فاي ${Fmt.bytes(u.wifi)}   •   بيانات ${Fmt.bytes(u.mobile)}",
                                style = MaterialTheme.typography.labelSmall, color = TextLo)
                        }
                        Text(Fmt.bytes(u.total), fontWeight = FontWeight.Bold, color = TextHi)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Surface2)) {
                        val fw = u.wifi.toFloat() / max
                        val fm = u.mobile.toFloat() / max
                        if (fw > 0f) Box(Modifier.fillMaxHeight().weight(fw).background(Cyan))
                        if (fm > 0f) Box(Modifier.fillMaxHeight().weight(fm).background(Warn))
                        val rest = 1f - fw - fm
                        if (rest > 0.001f) Spacer(Modifier.weight(rest))
                    }
                }
            }
        }
    }
}

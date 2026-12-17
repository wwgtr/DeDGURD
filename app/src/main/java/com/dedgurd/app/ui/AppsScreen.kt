package com.dedgurd.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.AppItem
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.Prefs

@Composable
fun AppsScreen(openApp: (Int) -> Unit) {
    val list by Apps.list.collectAsState()
    val version by Prefs.version.collectAsState()
    val stats by ConnLog.apps.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableIntStateOf(0) }  // 0 الكل، 1 المحظورة، 2 النشطة

    val wifi = remember(version) { Prefs.set(Prefs.K_WIFI) }
    val data = remember(version) { Prefs.set(Prefs.K_DATA) }
    val screen = remember(version) { Prefs.set(Prefs.K_SCREEN) }
    val allowL = remember(version) { Prefs.set(Prefs.K_LOCK_ALLOW) }
    val lock = remember(version) { Prefs.lockdown }
    val active = remember(stats) { stats.associateBy { it.uid } }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextLo) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, null) } },
            placeholder = { Text("ابحث باسم التطبيق أو الحزمة") },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 6.dp)
        )
        Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            FilterChip(filter == 0, { filter = 0 }, label = { Text("الكل") })
            FilterChip(filter == 1, { filter = 1 }, label = { Text("المحظورة") })
            FilterChip(filter == 2, { filter = 2 }, label = { Text("اتصلت") })
            FilterChip(showSystem, { showSystem = !showSystem }, label = { Text("النظام") })
        }

        val l = list
        if (l == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Mint) }
            return
        }
        val shown = remember(l, query, showSystem, filter, version, active) {
            l.filter { a ->
                (showSystem || !a.system || a.uid in active) &&
                    (a.hasInternet || a.uid in active) &&
                    (query.isBlank() || a.label.contains(query, true) || a.pkg.contains(query, true)) &&
                    when (filter) {
                        1 -> if (lock) a.pkg !in allowL else (a.pkg in wifi || a.pkg in data || a.pkg in screen)
                        2 -> a.uid in active
                        else -> true
                    }
            }.let { if (filter == 2) it.sortedByDescending { a -> active[a.uid]?.lastSeen ?: 0 } else it }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${shown.size} تطبيق", color = TextLo, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            if (lock) Text("مسموح", color = TextLo, style = MaterialTheme.typography.labelSmall)
            else {
                Text("واي فاي", color = TextLo, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp))
                Text("بيانات", color = TextLo, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp))
                Text("الشاشة", color = TextLo, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp))
            }
        }

        val state = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize(), state = state) {
            items(shown, key = { it.pkg }) { a ->
                AppRow(a, lock,
                    w = a.pkg in wifi, d = a.pkg in data, s = a.pkg in screen, allowed = a.pkg in allowL,
                    conns = active[a.uid]?.conns ?: 0, hidden = active[a.uid]?.hidden ?: 0,
                    onClick = { openApp(a.uid) })
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun AppRow(
    a: AppItem, lock: Boolean, w: Boolean, d: Boolean, s: Boolean, allowed: Boolean,
    conns: Int, hidden: Int, onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(a.pkg, 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextHi, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (conns > 0) { Tag("$conns اتصال", Cyan); Spacer(Modifier.width(4.dp)) }
                if (hidden > 0) { Tag("$hidden خفي", Violet); Spacer(Modifier.width(4.dp)) }
                if (conns == 0) Text(a.pkg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall, color = TextLo)
            }
        }
        if (lock) {
            RulePill(!allowed, Icons.Rounded.LockOpen, Icons.Rounded.Lock, { Prefs.toggle(Prefs.K_LOCK_ALLOW, a.pkg, !allowed) })
        } else {
            RulePill(w, Icons.Rounded.Wifi, Icons.Rounded.WifiOff, { Prefs.toggle(Prefs.K_WIFI, a.pkg, !w) })
            RulePill(d, Icons.Rounded.SignalCellularAlt, Icons.Rounded.SignalCellularOff, { Prefs.toggle(Prefs.K_DATA, a.pkg, !d) })
            RulePill(s, Icons.Rounded.Bedtime, Icons.Rounded.Bedtime, { Prefs.toggle(Prefs.K_SCREEN, a.pkg, !s) }, enabledLook = false)
        }
    }
}

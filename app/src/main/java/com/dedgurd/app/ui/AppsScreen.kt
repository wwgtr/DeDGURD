package com.dedgurd.app.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.AppItem
import com.dedgurd.app.data.AppStat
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
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var sortMenu by remember { mutableStateOf(false) }

    val wifi = remember(version) { Prefs.set(Prefs.K_WIFI) }
    val data = remember(version) { Prefs.set(Prefs.K_DATA) }
    val screen = remember(version) { Prefs.set(Prefs.K_SCREEN) }
    val allowL = remember(version) { Prefs.set(Prefs.K_LOCK_ALLOW) }
    val lock = remember(version) { Prefs.lockdown }
    val byUid = remember(stats) { stats.associateBy { it.uid } }
    val sorts = listOf("الاسم", "الأكثر نشاطاً", "الأخطر", "الأكثر بيانات")

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("التطبيقات", color = TextHi, style = MaterialTheme.typography.titleLarge)
                Text(if (lock) "وضع الإغلاق مفعّل: القفل المفتوح = مسموح" else "اضغط على أي أيقونة حتى تحظر",
                    color = TextLo, style = MaterialTheme.typography.labelSmall)
            }
            Box {
                FilledTonalButton(onClick = { sortMenu = true }, shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = Surface1, contentColor = TextHi)) {
                    Icon(Icons.Rounded.Sort, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(sorts[sort])
                }
                DropdownMenu(sortMenu, { sortMenu = false }, containerColor = Surface2) {
                    sorts.forEachIndexed { i, t -> DropdownMenuItem(text = { Text(t) }, onClick = { sort = i; sortMenu = false }) }
                }
            }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextLo) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, null) } },
            placeholder = { Text("ابحث باسم التطبيق أو الحزمة") },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Line, unfocusedContainerColor = Surface1, focusedContainerColor = Surface1),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
        )
        Segmented(listOf("الكل", "المحظورة", "اتصلت", "النظام"), if (showSystem && filter == 0) 3 else filter,
            Modifier.padding(horizontal = 14.dp).fillMaxWidth()) {
            if (it == 3) { showSystem = !showSystem; filter = 0 } else { filter = it; if (it != 0) showSystem = false }
        }

        val l = list
        if (l == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Mint) }
            return
        }
        val shown = remember(l, query, showSystem, filter, version, byUid, sort) {
            l.filter { a ->
                (showSystem || !a.system || a.uid in byUid) && (a.hasInternet || a.uid in byUid) &&
                    (query.isBlank() || a.label.contains(query, true) || a.pkg.contains(query, true)) &&
                    when (filter) {
                        1 -> if (lock) a.pkg !in allowL else (a.pkg in wifi || a.pkg in data || a.pkg in screen)
                        2 -> a.uid in byUid
                        else -> true
                    }
            }.let { r ->
                when (sort) {
                    1 -> r.sortedByDescending { byUid[it.uid]?.conns ?: 0 }
                    2 -> r.sortedByDescending { risk(byUid[it.uid]) }
                    3 -> r.sortedByDescending { (byUid[it.uid]?.up ?: 0) + (byUid[it.uid]?.down ?: 0) }
                    else -> r
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${shown.size} تطبيق", color = TextLo, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            if (!lock) {
                listOf("واي فاي", "بيانات", "الشاشة").forEach {
                    Text(it, color = TextLo, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.pkg }) { a ->
                AppRow(a, lock, a.pkg in wifi, a.pkg in data, a.pkg in screen, a.pkg in allowL, byUid[a.uid]) { openApp(a.uid) }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

private fun risk(s: AppStat?): Int = if (s == null) 0 else
    s.hidden * 3 + s.trackers.size * 5 + s.plain * 4 + (s.hiddenUp / 1048576).toInt() * 6

@Composable
private fun AppRow(a: AppItem, lock: Boolean, w: Boolean, d: Boolean, s: Boolean, allowed: Boolean, st: AppStat?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            AppIcon(a.pkg, 44.dp)
            if (st != null) {
                val score = rememberScore(a.pkg, st)
                score?.let { Box(Modifier.align(Alignment.BottomStart).offset((-6).dp, 6.dp)) { GradeBadge(it.grade, 20.dp) } }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextHi, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (st != null) {
                    Tag("${st.conns}", Cyan)
                    if (st.hidden > 0) Tag("${st.hidden} خفي", Violet)
                    if (st.trackers.isNotEmpty()) Tag("${st.trackers.size} متتبع", Warn)
                    if (st.blocked > 0) Tag("${st.blocked} محظور", Danger)
                } else Text(a.pkg, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = TextLo)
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

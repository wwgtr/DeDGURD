package com.dedgurd.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.Geo
import com.dedgurd.app.data.History
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun InsightsScreen(openApp: (Int) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var period by rememberSaveable { mutableIntStateOf(1) }
    val days = when (period) { 0 -> 1; 1 -> 7; else -> 30 }
    val totals by ConnLog.totals.collectAsState()
    // نعيد القراءة كل ما تزيد الاتصالات بشكل ملحوظ
    val tick = (totals.total / 25)

    val hourly by produceState(Array(24) { IntArray(2) }, days, tick) { value = withContext(Dispatchers.IO) { History.hourly(null, days) } }
    val daily by produceState(emptyList<Triple<Long, Int, Int>>(), tick) { value = withContext(Dispatchers.IO) { History.daily(null, 14) } }
    val countries by produceState(emptyList<History.Group>(), days, tick) { value = withContext(Dispatchers.IO) { History.countries(days) } }
    val companies by produceState(emptyList<History.Group>(), days, tick) { value = withContext(Dispatchers.IO) { History.companies(days) } }
    val trackers by produceState(emptyList<History.Group>(), days, tick) { value = withContext(Dispatchers.IO) { History.trackers(days) } }
    val orgs by produceState(emptyList<History.Group>(), days, tick) { value = withContext(Dispatchers.IO) { History.orgs(days) } }
    val usage = rememberUsage(period)
    val flags by produceState(emptyList<History.Group>(), days, tick) { value = withContext(Dispatchers.IO) { History.flagCounts(days) } }
    val suspApps by produceState(emptyList<History.Group>(), days, tick) { value = withContext(Dispatchers.IO) { History.suspiciousApps(days) } }
    val trackerNames = remember(trackers) { trackers.map { it.key }.toSet() }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp)) {
                Text("التحليل", color = TextHi, style = MaterialTheme.typography.titleLarge)
                Text("من السجل الدائم على جهازك", color = TextLo, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(10.dp))
                Segmented(listOf("نظرة عامة", "الاستهلاك", "الدول", "الشركات", "المتتبعات"), tab, Modifier.fillMaxWidth(), scroll = true) { tab = it }
                Spacer(Modifier.height(8.dp))
                Segmented(listOf("اليوم", "7 أيام", "30 يوم"), period, Modifier.fillMaxWidth()) { period = it }
                Spacer(Modifier.height(6.dp))
            }
        }
        when (tab) {
            0 -> {
                item {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        SectionTitle("نشاط الأيام (آخر 14 يوم)")
                        Panel(Modifier.fillMaxWidth()) {
                            DailyBars(daily)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                LegendDot(Cyan, "مسموح"); LegendDot(Danger, "محظور")
                            }
                        }
                        SectionTitle("ساعات النشاط")
                        Panel(Modifier.fillMaxWidth()) {
                            HourBars(hourly)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                LegendDot(Cyan, "اتصالات"); LegendDot(Violet, "منها خفية")
                            }
                            val night = (0..5).sumOf { hourly[it][1] }
                            if (night > 0) {
                                Spacer(Modifier.height(8.dp))
                                Text("$night اتصال خفي بين 12 و 6 الفجر", color = Violet, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (flags.isNotEmpty()) {
                            SectionTitle("مؤشرات السلوك المخفي")
                            Panel(Modifier.fillMaxWidth()) {
                                val mx = flags.maxOf { it.conns }.coerceAtLeast(1)
                                flags.forEach { g ->
                                    MeterRow(g.label, "${g.conns}", g.conns.toFloat() / mx, androidx.compose.ui.graphics.Color(0xFFFF5FA2), "${g.apps} تطبيق")
                                }
                            }
                        }
                        if (suspApps.isNotEmpty()) {
                            SectionTitle("أكثر التطبيقات سلوكاً مشبوهاً")
                            Panel(Modifier.fillMaxWidth()) {
                                suspApps.take(8).forEachIndexed { i, g ->
                                    if (i > 0) HorizontalDivider(color = Line)
                                    val u = g.key.toIntOrNull() ?: -1
                                    Row(Modifier.fillMaxWidth().clickable { if (u >= 0) openApp(u) }.padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        AppIcon(com.dedgurd.app.data.Apps.packagesForUid(LocalContext.current, u).firstOrNull(), 32.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Text(g.label, color = TextHi, modifier = Modifier.weight(1f), maxLines = 1)
                                        Tag("${g.conns} مؤشر", androidx.compose.ui.graphics.Color(0xFFFF5FA2))
                                    }
                                }
                            }
                        }
                        SectionTitle("ملخص")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatTile("دول", countries.size.toString(), Cyan, Icons.Rounded.Public, Modifier.weight(1f))
                            StatTile("جهات تتبع", trackers.size.toString(), Warn, Icons.Rounded.TrackChanges, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatTile("شركات", companies.size.toString(), Mint, Icons.Rounded.Business, Modifier.weight(1f))
                            StatTile("مالكي خوادم", orgs.size.toString(), Violet, Icons.Rounded.Dns, Modifier.weight(1f))
                        }
                        if (!Geo.ready) {
                            Spacer(Modifier.height(10.dp))
                            Text("قاعدة بيانات الدول ومالكي الخوادم ما محملة بهذه النسخة.", color = Warn, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            1 -> usageItems(usage.first, usage.second, openApp)
            2 -> groupItems("c", countries, Cyan, empty = "ما في بيانات دول بعد") { g ->
                Triple(g.label, "${g.conns} اتصال  •  ${g.apps} تطبيق" + if (g.blocked > 0) "  •  ${g.blocked} محظور" else "", g.key)
            }
            3 -> {
                item { SectionTitle("الشركات (من النطاقات)", Modifier.padding(horizontal = 16.dp)) }
                groupItems("m", companies, Mint, empty = "ما في بيانات بعد") { g ->
                    Triple(g.label, "${g.conns} اتصال  •  ${g.apps} تطبيق" + if (g.key in trackerNames) "  •  جهة تتبع" else "", null)
                }
                item { SectionTitle("مالكو الخوادم (من عناوين IP)", Modifier.padding(horizontal = 16.dp)) }
                groupItems("o", orgs.take(40), Violet, empty = "ما في بيانات بعد") { g ->
                    Triple(g.label, "${g.conns} اتصال  •  ${g.apps} تطبيق  •  ${Fmt.bytes(g.bytes)}", null)
                }
            }
            else -> groupItems("t", trackers, Warn, empty = "ما انكشف أي متتبع بعد") { g ->
                Triple(g.label, "${g.conns} محاولة  •  ${g.apps} تطبيق  •  ${g.blocked} انحظرت", null)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.groupItems(
    prefix: String, list: List<History.Group>, color: androidx.compose.ui.graphics.Color, empty: String,
    describe: (History.Group) -> Triple<String, String, String?>
) {
    if (list.isEmpty()) {
        item { Text(empty, color = TextLo, modifier = Modifier.padding(24.dp)) }
        return
    }
    val max = list.maxOf { it.conns }.coerceAtLeast(1)
    items(list, key = { prefix + it.key }) { g ->
        val (title, sub, badge) = describe(g)
        Box(Modifier.padding(horizontal = 16.dp)) {
            MeterRow(title, "${g.conns}", g.conns.toFloat() / max, if (g.blocked > g.conns / 2) Danger else color, sub) {
                if (badge != null) Box(Modifier.width(34.dp), contentAlignment = Alignment.Center) { CountryBadge(badge) }
                else IconCircle(Icons.Rounded.Business, color, 30.dp)
            }
        }
    }
}

@Composable
fun LegendDot(c: androidx.compose.ui.graphics.Color, t: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp)) { androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawCircle(c) } }
        Spacer(Modifier.width(6.dp))
        Text(t, color = TextLo, style = MaterialTheme.typography.labelSmall)
    }
}

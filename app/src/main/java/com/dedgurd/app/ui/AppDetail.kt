package com.dedgurd.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.AppInfo
import com.dedgurd.app.data.AppReport
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.ConnView
import com.dedgurd.app.data.History
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.data.Trackers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppDetail(uid: Int, openXray: (Long) -> Unit = {}, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val version by Prefs.version.collectAsState()
    val entries by ConnLog.entries.collectAsState()
    val stats by ConnLog.apps.collectAsState()
    val pkgs = remember(uid) { Apps.packagesForUid(ctx, uid).toList() }
    val pkg = pkgs.firstOrNull()
    val name = remember(uid) { Apps.labelForUid(ctx, uid) }
    val st = stats.firstOrNull { it.uid == uid }
    val mine = remember(entries, uid) { entries.filter { it.uid == uid }.take(300) }
    var selected by remember { mutableStateOf<ConnView?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    val report by produceState<AppReport?>(pkg?.let { Reports.cached(it) }, pkg) { if (pkg != null) value = Reports.get(ctx, pkg) }
    val score = remember(report, st) { AppInfo.score(report, st) }
    val hourly by produceState(Array(24) { IntArray(2) }, uid) { value = withContext(Dispatchers.IO) { History.hourly(uid, 7) } }
    val daily by produceState(emptyList<Triple<Long, Int, Int>>(), uid) { value = withContext(Dispatchers.IO) { History.daily(uid, 14) } }
    val countries by produceState(emptyList<History.Group>(), uid) { value = withContext(Dispatchers.IO) { History.countries(30, uid) } }
    val hTrackers by produceState(emptyList<History.Group>(), uid) { value = withContext(Dispatchers.IO) { History.trackers(30, uid) } }
    val hDomains by produceState(emptyList<History.Group>(), uid) { value = withContext(Dispatchers.IO) { History.domains(30, uid) } }
    val hFlags by produceState(emptyList<History.Group>(), uid) { value = withContext(Dispatchers.IO) { History.flagCounts(30, uid) } }
    val scan by produceState<com.dedgurd.app.data.AppScan?>(null, pkg) { if (pkg != null) value = com.dedgurd.app.data.Scanner.scanOne(ctx, pkg) }

    val w = remember(version) { pkgs.any { Prefs.has(Prefs.K_WIFI, it) } }
    val d = remember(version) { pkgs.any { Prefs.has(Prefs.K_DATA, it) } }
    val s = remember(version) { pkgs.any { Prefs.has(Prefs.K_SCREEN, it) } }
    val allowed = remember(version) { pkgs.any { Prefs.has(Prefs.K_LOCK_ALLOW, it) } }
    val lock = remember(version) { Prefs.lockdown }
    val bg = remember(version) { pkgs.any { Prefs.has(Prefs.K_BG, it) } }
    val trk = remember(version) { pkgs.any { Prefs.has(Prefs.K_TRACKERS, it) } }
    val budget = remember(version) { pkg?.let { com.dedgurd.app.data.Policy.budgets()[it] } }
    val scheds = remember(version) { pkg?.let { com.dedgurd.app.data.Policy.schedulesFor(it) }.orEmpty() }
    val bv by com.dedgurd.app.data.Budgets.version.collectAsState()
    val running by com.dedgurd.app.vpn.FirewallVpnService.running.collectAsState()
    val xrays by com.dedgurd.app.data.XRay.reports.collectAsState()
    val lastXray = xrays.firstOrNull { it.pkg == pkg }
    var editBudget by remember { mutableStateOf(false) }
    val noLan = remember(version) { pkgs.any { Prefs.has(Prefs.K_NOLAN, it) } }
    val mitmOn = remember(version) { pkgs.any { Prefs.has(Prefs.K_MITM, it) } }
    val fv by com.dedgurd.app.data.Fence.version.collectAsState()
    val fence = remember(fv, version) { pkg?.let { com.dedgurd.app.data.Fence.get(it) } }
    val appCc = remember(version) { Prefs.set(Prefs.K_APP_CC).filter { e -> pkgs.any { e.startsWith("$it|") } }.map { it.substringAfter('|') }.toSet() }
    var showFence by remember { mutableStateOf(false) }
    var addSched by remember { mutableStateOf(false) }
    val fullyBlocked = if (lock) !allowed else (w && d)

    LazyColumn(Modifier.fillMaxSize()) {
        // ---------------- الرأس
        item {
            val gc = gradeColor(score.grade)
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(gc.copy(alpha = 0.12f), Bg))).padding(horizontal = 16.dp)) {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowForward, null, tint = TextHi) }
                    Text("تفاصيل التطبيق", color = TextLo, style = MaterialTheme.typography.labelLarge)
                }
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(pkg, 64.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, color = TextHi, style = MaterialTheme.typography.titleLarge, maxLines = 2)
                        Text(pkg ?: "UID $uid", color = TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        Spacer(Modifier.height(6.dp))
                        Tag(if (fullyBlocked) "مفصول عن الإنترنت" else "متصل", if (fullyBlocked) Danger else Mint)
                    }
                    ScoreRing(score.value, score.grade)
                }
                if (pkgs.isNotEmpty()) Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { Prefs.blockApp(pkgs, !fullyBlocked) }, shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (fullyBlocked) Mint else Danger,
                            contentColor = if (fullyBlocked) Bg else Color.White), modifier = Modifier.weight(1f)) {
                        Icon(if (fullyBlocked) Icons.Rounded.Wifi else Icons.Rounded.WifiOff, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (fullyBlocked) "رجّع الاتصال" else "افصل كلياً")
                    }
                    OutlinedButton(onClick = {
                        if (!running) toast(ctx, "شغّل الحماية أولاً")
                        else if (pkg != null && !com.dedgurd.app.data.XRay.start(ctx, pkg, Prefs.xrayDuration)) toast(ctx, "ما ينفتح هذا التطبيق أو أكو فحص شغال")
                    }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.CenterFocusStrong, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("أشعة")
                    }
                }
                Segmented(listOf("نظرة عامة", "النشاط", "الوجهات", "الاتصالات"), tab, Modifier.fillMaxWidth().padding(vertical = 8.dp)) { tab = it }
            }
        }

        when (tab) {
            // ---------------- نظرة عامة
            0 -> item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    if (pkgs.isNotEmpty()) {
                        SectionTitle("قواعد الاتصال")
                        Panel(Modifier.fillMaxWidth()) {
                            if (lock) SettingRow(Icons.Rounded.LockOpen, Warn, "مسموح بوضع الإغلاق", null) {
                                Switch(allowed, { on -> Prefs.edit(Prefs.K_LOCK_ALLOW, pkgs, on) })
                            } else {
                                SettingRow(Icons.Rounded.Wifi, Cyan, "الواي فاي", if (w) "محظور" else "مسموح") {
                                    Switch(!w, { on -> Prefs.edit(Prefs.K_WIFI, pkgs, !on) })
                                }
                                HorizontalDivider(color = Line)
                                SettingRow(Icons.Rounded.SignalCellularAlt, Warn, "بيانات الهاتف", if (d) "محظور" else "مسموح") {
                                    Switch(!d, { on -> Prefs.edit(Prefs.K_DATA, pkgs, !on) })
                                }
                                HorizontalDivider(color = Line)
                                SettingRow(Icons.Rounded.Bedtime, Violet, "لما الشاشة مقفولة", if (s) "محظور" else "مسموح") {
                                    Switch(!s, { on -> Prefs.edit(Prefs.K_SCREEN, pkgs, !on) })
                                }
                            }
                            HorizontalDivider(color = Line)
                            SettingRow(Icons.Rounded.VisibilityOff, Violet, "لما يكون بالخلفية", if (bg) "محظور: يتصل بس وهو ظاهر قدامك" else "مسموح") {
                                Switch(!bg, { on -> Prefs.edit(Prefs.K_BG, pkgs, !on) })
                            }
                            HorizontalDivider(color = Line)
                            SettingRow(Icons.Rounded.TrackChanges, Warn, "حظر المتتبعين داخله", if (trk) "محظورين (ممكن تتعطل ميزة تسجيل الدخول بفيسبوك مثلاً)" else "مسموحين") {
                                Switch(trk, { on -> Prefs.edit(Prefs.K_TRACKERS, pkgs, on) })
                            }
                        }
                        SectionTitle("حماية متقدمة")
                        Panel(Modifier.fillMaxWidth()) {
                            SettingRow(Icons.Rounded.Security, Mint, "سياج النطاقات",
                                when {
                                    fence == null -> "يتعلم جهات التطبيق ${Prefs.fenceDays} أيام وبعدين يمنع أي جهة جديدة"
                                    fence.locked -> "مقفول على ${fence.domains.size} جهة. أي جهة جديدة تنحظر"
                                    else -> "يتعلم: ${fence.domains.size} جهة لحد الآن، يقفل بعد " +
                                        maxOf(0, Prefs.fenceDays - ((System.currentTimeMillis() - fence.since) / 86400_000L).toInt()) + " يوم"
                                }, onClick = { if (fence != null) showFence = true }) {
                                Switch(fence != null, { on -> pkg?.let { if (on) com.dedgurd.app.data.Fence.enable(it) else com.dedgurd.app.data.Fence.disable(it) } })
                            }
                            HorizontalDivider(color = Line)
                            SettingRow(Icons.Rounded.Router, Cyan, "منع الشبكة المحلية", if (noLan) "ما يگدر يوصل للراوتر وأجهزة البيت" else "مسموح") {
                                Switch(noLan, { on -> Prefs.edit(Prefs.K_NOLAN, pkgs, on) })
                            }
                            HorizontalDivider(color = Line)
                            SettingRow(Icons.Rounded.LockOpen, Warn, "فحص HTTPS",
                                when {
                                    !Prefs.mitmEnabled -> "فعّل فحص HTTPS من الإعدادات أولاً"
                                    !com.dedgurd.app.vpn.Mitm.ready() -> "نصّب الشهادة من الإعدادات أولاً"
                                    mitmOn -> "يفك تشفير اتصالاته ويعرض كل طلب"
                                    else -> "مطفأ"
                                }) {
                                Switch(mitmOn, { on -> Prefs.edit(Prefs.K_MITM, pkgs, on) }, enabled = Prefs.mitmEnabled)
                            }
                            val cs = (st?.countries.orEmpty() + countries.map { it.key }).distinct().filter { it != "--" }
                            if (cs.isNotEmpty()) {
                                HorizontalDivider(color = Line)
                                Text("حظر دول لهذا التطبيق فقط:", color = TextLo, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    cs.forEach { cc ->
                                        val on = cc in appCc
                                        FilterChip(on, { pkgs.forEach { p -> Prefs.toggle(Prefs.K_APP_CC, "$p|$cc", !on) } },
                                            label = { Text(com.dedgurd.app.data.Geo.countryName(cc)) },
                                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Danger.copy(alpha = 0.18f), selectedLabelColor = Danger))
                                    }
                                }
                            }
                        }
                        PrivAppPanel(uid, pkgs)
                        SectionTitle("ميزانية البيانات والجدول")
                        Panel(Modifier.fillMaxWidth()) {
                            if (bv < 0) Unit
                            val usedM = com.dedgurd.app.data.Budgets.used(uid, false)
                            val usedW = com.dedgurd.app.data.Budgets.used(uid, true)
                            SettingRow(Icons.Rounded.DataUsage, Warn, "ميزانية يومية",
                                if (budget == null) "بدون حد  •  اليوم: بيانات ${Fmt.bytes(usedM)}، واي فاي ${Fmt.bytes(usedW)}"
                                else "بيانات ${Fmt.bytes(usedM)} من ${if (budget.mobileMb > 0) "${budget.mobileMb} MB" else "∞"}  •  واي فاي ${Fmt.bytes(usedW)} من ${if (budget.wifiMb > 0) "${budget.wifiMb} MB" else "∞"}",
                                onClick = { editBudget = true }) { Icon(Icons.Rounded.ChevronLeft, null, tint = TextLo) }
                            if (budget != null && budget.mobileMb > 0) LinearProgressIndicator(
                                progress = { (usedM.toFloat() / (budget.mobileMb * 1048576f)).coerceIn(0f, 1f) },
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)), color = Warn, trackColor = Surface2)
                            HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 6.dp))
                            SettingRow(Icons.Rounded.Schedule, Cyan, "أوقات الحظر", if (scheds.isEmpty()) "ما في جدول" else "${scheds.size} فترة",
                                onClick = { addSched = true }) { Icon(Icons.Rounded.Add, null, tint = Cyan) }
                            scheds.forEach { sc ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(sc.label(), color = TextHi, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { com.dedgurd.app.data.Policy.removeSchedule(sc) }) { Icon(Icons.Rounded.Close, null, tint = TextLo) }
                                }
                            }
                        }
                        if (lastXray != null) {
                            SectionTitle("آخر أشعة")
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Surface1).border(1.dp, Line, RoundedCornerShape(18.dp))
                                .clickable { openXray(lastXray.id) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${lastXray.conns.size} اتصال  •  ${lastXray.trackers.size} متتبع  •  ${lastXray.countries.size} دولة", color = TextHi)
                                    Text(Fmt.ago(lastXray.start), color = TextLo, style = MaterialTheme.typography.labelSmall)
                                }
                                ScoreRing(lastXray.score, grade(lastXray.score), 46.dp)
                            }
                        }
                    }
                    SectionTitle("تقييم الخصوصية")
                    Panel(Modifier.fillMaxWidth()) {
                        if (score.reasons.isEmpty()) Text("ما لگينا شي مقلق لحد الآن.", color = Mint)
                        score.reasons.forEach { r ->
                            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Warning, null, tint = gradeColor(score.grade), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(r, color = TextHi, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    val flags = (st?.flagKinds.orEmpty().map { it.first to it.second } + hFlags.map { it.key to it.conns })
                        .groupBy { it.first }.map { (k, v) -> k to v.maxOf { it.second } }.sortedByDescending { it.second }
                    if (flags.isNotEmpty()) {
                        SectionTitle("سلوك مشبوه")
                        flags.forEach { (f, n) ->
                            val shape = RoundedCornerShape(14.dp)
                            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(shape).background(Color(0xFFFF5FA2).copy(alpha = 0.08f))
                                .border(1.dp, Color(0xFFFF5FA2).copy(alpha = 0.3f), shape).padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(f, color = TextHi, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Tag("$n مرة", Color(0xFFFF5FA2))
                                }
                                com.dedgurd.app.data.Behavior.explain[f]?.let { Text(it, color = TextLo, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                    val sc = scan
                    if (sc != null && sc.findings.isNotEmpty()) {
                        SectionTitle("ما لگاه الفحص")
                        Panel(Modifier.fillMaxWidth()) { sc.findings.forEach { FindingRow(it) } }
                    }
                    if (sc != null && sc.sdks.isNotEmpty()) {
                        SectionTitle("مكتبات مدمجة داخل التطبيق (${sc.sdks.size})")
                        Text("موجودة بكود التطبيق نفسه، حتى لو بعدها ما اتصلت.", color = TextLo, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            sc.sdks.forEach { k ->
                                val c = if (k.tracker) Warn else Cyan
                                Column(Modifier.clip(RoundedCornerShape(12.dp)).background(c.copy(alpha = 0.1f))
                                    .border(1.dp, c.copy(alpha = 0.3f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Text(k.name, color = TextHi, style = MaterialTheme.typography.labelMedium)
                                    Text(k.category, color = c, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    val r = report
                    if (r != null) {
                        if (r.special.isNotEmpty()) {
                            SectionTitle("صلاحيات خطيرة جداً")
                            r.special.forEach { sp ->
                                val shape = RoundedCornerShape(14.dp)
                                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(shape).background(Danger.copy(alpha = 0.1f))
                                    .border(1.dp, Danger.copy(alpha = 0.35f), shape).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Report, null, tint = Danger)
                                    Spacer(Modifier.width(10.dp))
                                    Text(sp, color = TextHi, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        SectionTitle("الصلاحيات الحساسة الممنوحة (${r.perms.size} من ${r.totalPerms})")
                        if (r.perms.isEmpty()) Text("ما عنده صلاحيات حساسة.", color = TextLo, style = MaterialTheme.typography.bodySmall)
                        else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            r.perms.forEach { p ->
                                val c = if (p.weight >= 12) Danger else if (p.weight >= 8) Warn else Cyan
                                Text(p.label, color = c, style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.copy(alpha = 0.12f))
                                        .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                        }
                        SectionTitle("معلومات")
                        Panel(Modifier.fillMaxWidth()) {
                            KV("النسخة", r.version)
                            KV("المصدر", r.installer + if (r.sideloaded) "  (خارج المتجر)" else "")
                            KV("تاريخ التنصيب", Fmt.full(r.installed))
                            KV("آخر تحديث", Fmt.full(r.updated))
                            KV("مبني لأندرويد", "API ${r.targetSdk}")
                            KV("UID", uid.toString() + if (pkgs.size > 1) "  (مشترك مع ${pkgs.size} حزم)" else "")
                            if (r.signature.isNotEmpty()) KV("بصمة التوقيع", r.signature, mono = true)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
            // ---------------- النشاط
            1 -> item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    SectionTitle("هذه الجلسة")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("اتصال", (st?.conns ?: 0).toString(), Cyan, Icons.Rounded.SwapVert, Modifier.weight(1f))
                        StatTile("خفي", (st?.hidden ?: 0).toString(), Violet, Icons.Rounded.VisibilityOff, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("رفع", Fmt.bytes(st?.up ?: 0), Warn, Icons.Rounded.ArrowUpward, Modifier.weight(1f))
                        StatTile("تنزيل", Fmt.bytes(st?.down ?: 0), Mint, Icons.Rounded.ArrowDownward, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("رفع بالخلفية", Fmt.bytes(st?.hiddenUp ?: 0), Danger, Icons.Rounded.CloudUpload, Modifier.weight(1f))
                        StatTile("محظور", (st?.blocked ?: 0).toString(), Danger, Icons.Rounded.Block, Modifier.weight(1f))
                    }
                    SectionTitle("ساعات النشاط (آخر 7 أيام)")
                    Panel(Modifier.fillMaxWidth()) {
                        HourBars(hourly)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { LegendDot(Cyan, "اتصالات"); LegendDot(Violet, "منها خفية") }
                    }
                    SectionTitle("آخر 14 يوم")
                    Panel(Modifier.fillMaxWidth()) {
                        DailyBars(daily)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { LegendDot(Cyan, "مسموح"); LegendDot(Danger, "محظور") }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
            // ---------------- الوجهات
            2 -> {
                val tr = (st?.trackers.orEmpty() + hTrackers.map { it.key }).distinct()
                if (tr.isNotEmpty()) {
                    item { SectionTitle("جهات التتبع (${tr.size})", Modifier.padding(horizontal = 16.dp)) }
                    item {
                        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            tr.forEach { t -> Tag(t, Warn) }
                        }
                    }
                }
                if (countries.isNotEmpty()) {
                    item { SectionTitle("الدول (آخر 30 يوم)", Modifier.padding(horizontal = 16.dp)) }
                    val mx = countries.maxOf { it.conns }.coerceAtLeast(1)
                    items(countries, key = { "c" + it.key }) { g ->
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            MeterRow(g.label, "${g.conns}", g.conns.toFloat() / mx, Cyan, Fmt.bytes(g.bytes)) {
                                Box(Modifier.width(34.dp), contentAlignment = Alignment.Center) { CountryBadge(g.key) }
                            }
                        }
                    }
                }
                val doms = (st?.domains.orEmpty() + hDomains.map { it.key }).distinct()
                item { SectionTitle("النطاقات (${doms.size})", Modifier.padding(horizontal = 16.dp)) }
                items(doms.take(150), key = { "d$it" }) { dm ->
                    val co = Trackers.lookup(dm)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconCircle(if (co?.tracker == true) Icons.Rounded.TrackChanges else Icons.Rounded.Public, if (co?.tracker == true) Warn else Cyan, 30.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(dm, color = TextHi, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            co?.let { Text(it.name + "  •  " + it.category, color = TextLo, style = MaterialTheme.typography.labelSmall) }
                        }
                        TextButton(onClick = { Prefs.blockDomain(dm); toast(ctx, "انحظر $dm") }) { Text("احظر", color = Danger) }
                    }
                }
            }
            // ---------------- الاتصالات
            else -> {
                if (mine.isEmpty()) item {
                    Text("ما سجلنا اتصالات لهذا التطبيق بهذه الجلسة.", color = TextLo, modifier = Modifier.padding(24.dp))
                } else items(mine, key = { it.id }) { c -> ConnRow(c, showApp = false) { selected = c } }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    selected?.let { c -> ConnSheet(c, onDismiss = { selected = null }, openApp = null) }
    if (editBudget && pkg != null) BudgetDialog(pkg, uid) { editBudget = false }
    if (addSched && pkg != null) ScheduleDialog(pkg) { addSched = false }
    if (showFence && pkg != null && fence != null) FenceDialog(pkg, fence) { showFence = false }
}

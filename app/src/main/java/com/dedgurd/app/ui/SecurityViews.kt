package com.dedgurd.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.Geo
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.data.Surveillance
import com.dedgurd.app.data.XRay
import com.dedgurd.app.data.XRayCard
import com.dedgurd.app.vpn.FirewallVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Pink = Color(0xFFFF5FA2)

fun verdictColor(l: Int) = when (l) { 3 -> Danger; 2 -> Color(0xFFFF8A3D); 1 -> Warn; else -> Mint }

// ======================================================= هل أنا مراقَب؟
fun LazyListScope.surveillanceItems(openApp: (Int) -> Unit) {
    item {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val v by Surveillance.verdict.collectAsState()
        val busy by Surveillance.busy.collectAsState()
        val progress by com.dedgurd.app.data.Scanner.progress.collectAsState()
        LaunchedEffect(Unit) { if (v == null && !busy) Surveillance.analyze(ctx) }
        val c = v?.let { verdictColor(it.level) } ?: Violet
        val shape = RoundedCornerShape(28.dp)
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(shape)
            .background(Brush.verticalGradient(listOf(c.copy(alpha = 0.18f), Surface1))).border(1.dp, c.copy(alpha = 0.35f), shape).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (busy) {
                CircularProgressIndicator(color = Violet, modifier = Modifier.size(64.dp), strokeWidth = 5.dp)
                Spacer(Modifier.height(14.dp))
                Text("نفحص الصلاحيات وسلوك الشبكة وإعدادات الجهاز…", color = TextHi)
                if (progress >= 0) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)), color = Violet, trackColor = Surface2)
                }
            } else {
                IconCircle(when (v?.level ?: -1) { 3 -> Icons.Rounded.Report; 2 -> Icons.Rounded.Warning; 1 -> Icons.Rounded.Info; 0 -> Icons.Rounded.VerifiedUser; else -> Icons.Rounded.Policy }, c, 72.dp)
                Spacer(Modifier.height(14.dp))
                Text(v?.title ?: "هل جهازي مراقَب؟", color = TextHi, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                v?.summary?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(6.dp)); Text(it, color = TextLo, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(16.dp))
                Button(onClick = { scope.launch { Surveillance.analyze(ctx) } }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = c, contentColor = Bg)) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (v == null) "افحص الآن" else "أعد الفحص")
                }
            }
        }
        v?.let { vv ->
            if (vv.dataDays < 1 || !vv.foregroundAware) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Warn.copy(alpha = 0.08f)).padding(12.dp)) {
                    Icon(Icons.Rounded.Info, null, tint = Warn, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(buildString {
                        append("دقة الكشف تزيد مع الوقت: ")
                        if (vv.dataDays < 1) append("عندنا سلوك شبكة أقل من يوم. خلي الحماية شغالة يوم أو يومين وأعد الفحص. ")
                        if (!vv.foregroundAware) append("فعّل صلاحية الوصول للاستخدام حتى نميّز الاتصالات الخفية.")
                    }, color = TextHi, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    item {
        val v by Surveillance.verdict.collectAsState()
        val vv = v ?: return@item
        if (vv.device.isNotEmpty()) {
            SectionTitle("بالجهاز نفسه", Modifier.padding(horizontal = 16.dp))
            vv.device.forEach { d ->
                val c = levelColor(d.level)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)
                    .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(12.dp)) {
                    Text(d.title + ": " + d.value, color = c, fontWeight = FontWeight.SemiBold)
                    d.detail?.let { Text(it, color = TextLo, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
    item {
        val ctx = LocalContext.current
        val v by Surveillance.verdict.collectAsState()
        val vv = v ?: return@item
        if (vv.suspects.isEmpty()) return@item
        SectionTitle("التطبيقات (${vv.suspects.size})", Modifier.padding(horizontal = 16.dp))
        vv.suspects.forEach { s ->
            var open by remember(s.pkg) { mutableStateOf(s.level >= 3) }
            val c = verdictColor(s.level)
            val shape = RoundedCornerShape(20.dp)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().clip(shape).background(Surface1)
                .border(1.dp, c.copy(alpha = if (s.level >= 2) 0.5f else 0.2f), shape).clickable { open = !open }.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(s.pkg, 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.label, color = TextHi, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.headline, color = c, style = MaterialTheme.typography.labelMedium)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Tag("قدرة ${s.capability}", Violet)
                        Spacer(Modifier.height(3.dp))
                        Tag("سلوك ${s.behavior}", Pink)
                    }
                }
                if (open) {
                    Spacer(Modifier.height(10.dp))
                    s.evidence.forEach { e ->
                        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                            Icon(if (e.behavioral) Icons.Rounded.SwapVert else Icons.Rounded.VpnKey, null,
                                tint = if (e.behavioral) Pink else Violet, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(e.text, color = TextHi, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Text("+${e.weight}", color = TextLo, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { Prefs.blockApp(listOf(s.pkg), true); toast(ctx, "انفصل ${s.label} عن الإنترنت") },
                            colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("افصله") }
                        OutlinedButton(onClick = {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${s.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger)) { Text("احذفه") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (s.evidence.any { it.text.contains("إمكانية الوصول") }) TextButton(onClick = {
                            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }) { Text("إمكانية الوصول") }
                        if (s.evidence.any { it.text.contains("مدير جهاز") }) TextButton(onClick = {
                            runCatching { ctx.startActivity(Intent().setClassName("com.android.settings", "com.android.settings.DeviceAdminSettings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                .onFailure { ctx.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }) { Text("مديرو الجهاز") }
                        TextButton(onClick = { openApp(s.uid) }) { Text("كل التفاصيل") }
                    }
                }
            }
        }
    }
}

// ======================================================= الأشعة
fun LazyListScope.xrayItems(openXray: (Long) -> Unit) {
    item {
        val ctx = LocalContext.current
        var pick by remember { mutableStateOf(false) }
        val running by FirewallVpnService.running.collectAsState()
        Column(Modifier.padding(horizontal = 16.dp)) {
            XRayLiveCard()
            val shape = RoundedCornerShape(24.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(Brush.verticalGradient(listOf(Cyan.copy(alpha = 0.14f), Surface1)))
                .border(1.dp, Cyan.copy(alpha = 0.3f), shape).padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconCircle(Icons.Rounded.CenterFocusStrong, Cyan, 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("أشعة التطبيق", color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text("افتح أي تطبيق ونسجل كل اللي يسويه بأول ثواني", color = TextLo, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Button(onClick = { if (running) pick = true else toast(ctx, "شغّل الحماية أولاً") }, Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg)) {
                    Text("اختار تطبيق وابدأ")
                }
            }
        }
        if (pick) XRayPicker(onDismiss = { pick = false }) { pkg ->
            pick = false
            if (!XRay.start(ctx, pkg, Prefs.xrayDuration)) toast(ctx, "تعذر بدء الأشعة")
        }
    }
    item {
        val reports by XRay.reports.collectAsState()
        if (reports.isNotEmpty()) SectionTitle("التقارير السابقة", Modifier.padding(horizontal = 16.dp))
        reports.forEach { r ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Surface1)
                .border(1.dp, Line, RoundedCornerShape(18.dp)).clickable { openXray(r.id) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AppIcon(r.pkg, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.label, color = TextHi, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text("${r.conns.size} اتصال  •  ${r.trackers.size} متتبع  •  ${Fmt.ago(r.start)}", color = TextLo, style = MaterialTheme.typography.labelSmall)
                }
                ScoreRing(r.score, grade(r.score), 46.dp)
            }
        }
    }
}

fun grade(v: Int) = when { v >= 85 -> "A"; v >= 70 -> "B"; v >= 55 -> "C"; v >= 40 -> "D"; else -> "F" }

@Composable
fun XRayLiveCard() {
    val ctx = LocalContext.current
    val s by XRay.session.collectAsState()
    val sec by XRay.elapsed.collectAsState()
    val ss = s ?: return
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(shape).background(Danger.copy(alpha = 0.1f)).border(1.dp, Danger.copy(alpha = 0.4f), shape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(ss.pkg, 40.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("نسجل: ${ss.label}", color = TextHi, fontWeight = FontWeight.Bold)
                Text("باقي ${ss.seconds - sec} ثانية. استخدم التطبيق بشكل طبيعي", color = TextLo, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(progress = { sec / ss.seconds.toFloat() }, Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)), color = Danger, trackColor = Surface2)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            TextButton(onClick = { XRay.stopNow(ctx) }) { Text("أنهِ الآن وطلّع التقرير") }
            TextButton(onClick = { XRay.cancel(ctx) }) { Text("إلغاء", color = TextLo) }
        }
    }
}

@Composable
private fun XRayPicker(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val list by Apps.list.collectAsState()
    var q by remember { mutableStateOf("") }
    var dur by remember { mutableIntStateOf(Prefs.xrayDuration) }
    val launchable = remember(list) { list.orEmpty().filter { ctx.packageManager.getLaunchIntentForPackage(it.pkg) != null } }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface1, shape = RoundedCornerShape(24.dp),
        title = { Text("أي تطبيق نفحص؟", color = TextHi, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Segmented(listOf("30 ث", "60 ث", "دقيقتين"), when (dur) { 30 -> 0; 120 -> 2; else -> 1 }, Modifier.fillMaxWidth()) {
                    dur = listOf(30, 60, 120)[it]; Prefs.xrayDuration = dur
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("ابحث") }, shape = RoundedCornerShape(14.dp),
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("لأدق نتيجة: سكّر التطبيق كلياً قبل الفحص (إيقاف إجباري)", color = TextLo, style = MaterialTheme.typography.labelSmall)
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(launchable.filter { q.isBlank() || it.label.contains(q, true) }, key = { it.pkg }) { a ->
                        Row(Modifier.fillMaxWidth().clickable { onPick(a.pkg) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(a.pkg, 34.dp); Spacer(Modifier.width(10.dp))
                            Text(a.label, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إلغاء", color = TextLo) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun XRayReportScreen(id: Long, onBack: () -> Unit, openApp: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val reports by XRay.reports.collectAsState()
    val r = reports.firstOrNull { it.id == id }
    if (r == null) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowForward, null, tint = TextHi) }
            Text("التقرير غير موجود", color = TextLo)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            val g = grade(r.score); val gc = gradeColor(g)
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(gc.copy(alpha = 0.14f), Bg))).padding(horizontal = 16.dp)) {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowForward, null, tint = TextHi) }
                    Text("تقرير الأشعة", color = TextLo, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        scope.launch {
                            val f = withContext(Dispatchers.Default) { runCatching { XRayCard.render(ctx, r) }.getOrNull() }
                            if (f != null) shareFile(ctx, f, "image/png", "مشاركة تقرير الأشعة") else toast(ctx, "تعذر إنشاء الصورة")
                        }
                    }) { Icon(Icons.Rounded.Share, null, tint = Cyan) }
                    IconButton(onClick = { XRay.delete(r); onBack() }) { Icon(Icons.Rounded.DeleteOutline, null, tint = TextLo) }
                }
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(r.pkg, 60.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.label, color = TextHi, style = MaterialTheme.typography.titleLarge, maxLines = 2)
                        Text("أول ${r.seconds} ثانية  •  ${Fmt.full(r.start)}", color = TextLo, style = MaterialTheme.typography.labelSmall)
                    }
                    ScoreRing(r.score, g)
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("اتصال", r.conns.size.toString(), Cyan, Icons.Rounded.SwapVert, Modifier.weight(1f))
                    StatTile("متتبع", r.trackers.size.toString(), Warn, Icons.Rounded.TrackChanges, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("دولة", r.countries.size.toString(), Violet, Icons.Rounded.Public, Modifier.weight(1f))
                    StatTile("نطاق", r.domains.size.toString(), Mint, Icons.Rounded.Dns, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("رفع", Fmt.bytes(r.up), Danger, Icons.Rounded.ArrowUpward, Modifier.weight(1f))
                    StatTile("تنزيل", Fmt.bytes(r.down), Mint, Icons.Rounded.ArrowDownward, Modifier.weight(1f))
                }
                if (r.firstMs >= 0) {
                    Spacer(Modifier.height(10.dp))
                    Text("أول اتصال بعد ${r.firstMs} ms من فتح التطبيق  •  ${r.dns} استعلام DNS  •  ${r.blocked} انحظر",
                        color = TextLo, style = MaterialTheme.typography.bodySmall)
                }
                if (r.trackersEarly.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Danger.copy(alpha = 0.08f))
                        .border(1.dp, Danger.copy(alpha = 0.3f), RoundedCornerShape(16.dp)).padding(12.dp)) {
                        Text("اتصل بـ ${r.trackersEarly.size} متتبع خلال أول 10 ثواني", color = Danger, fontWeight = FontWeight.Bold)
                        Text("قبل ما تلحگ تستخدم التطبيق: " + r.trackersEarly.joinToString("، "), color = TextHi, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (r.trackers.isNotEmpty()) {
                    SectionTitle("جهات التتبع")
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        r.trackers.forEach { Tag(it, Warn) }
                    }
                }
                if (r.countries.isNotEmpty()) {
                    SectionTitle("الدول")
                    val mx = r.countries.maxOf { it.second }.coerceAtLeast(1)
                    r.countries.forEach { (cc, n) ->
                        MeterRow(Geo.countryName(cc), "$n", n.toFloat() / mx, Cyan) { Box(Modifier.width(34.dp), contentAlignment = Alignment.Center) { CountryBadge(cc) } }
                    }
                }
                if (r.flags.isNotEmpty()) {
                    SectionTitle("مؤشرات مشبوهة")
                    r.flags.forEach { (f, n) ->
                        Text("$f  ($n)", color = Pink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
                SectionTitle("الخط الزمني")
            }
        }
        items(r.events.size) { i ->
            val e = r.events[i]
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("%.1f ث".format(e.t / 1000.0), color = TextLo, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(52.dp))
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(when { e.blocked -> Danger; e.tracker -> Warn; e.flags.isNotEmpty() -> Pink; else -> Cyan }))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.target, color = TextHi, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(e.proto, e.company, e.cc?.let { Geo.countryName(it) }).joinToString("  •  "),
                        color = TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        item {
            OutlinedButton(onClick = { openApp(r.uid) }, Modifier.padding(16.dp).fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("تفاصيل التطبيق") }
        }
    }
}

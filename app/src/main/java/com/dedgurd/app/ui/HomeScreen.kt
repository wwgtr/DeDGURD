package com.dedgurd.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.data.Usage
import com.dedgurd.app.vpn.FirewallVpnService
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(openApp: (Int) -> Unit, goTo: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val power = LocalPower.current
    val running by FirewallVpnService.running.collectAsState()
    val totals by ConnLog.totals.collectAsState()
    val stats by ConnLog.apps.collectAsState()
    val speed by ConnLog.speed.collectAsState()
    val version by Prefs.version.collectAsState()
    val kill = remember(version) { Prefs.killAll }
    val lock = remember(version) { Prefs.lockdown }
    val accent = when { !running -> TextLo; kill -> Danger; lock -> Warn; else -> Mint }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        // ---------- الرأس
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(Mint, Cyan))), contentAlignment = Alignment.Center) {
                Text("D", color = Bg, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("DeDGURD", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = TextHi)
                Text("جدار حماية بدون روت", color = TextLo, style = MaterialTheme.typography.labelSmall)
            }
            StatusPill(running, kill, lock)
        }

        // ---------- البطاقة الرئيسية
        val hero = RoundedCornerShape(28.dp)
        Column(
            Modifier.fillMaxWidth().clip(hero)
                .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.13f), Surface1)))
                .border(1.dp, accent.copy(alpha = 0.25f), hero).padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PowerButton(running, accent) { power.toggle(!running) }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when { !running -> "الحماية متوقفة"; kill -> "الإنترنت مقطوع"; lock -> "وضع الإغلاق"; else -> "الجهاز محمي" },
                        color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        when {
                            !running -> "اضغط الزر حتى تبدي المراقبة"
                            kill -> "كل التطبيقات مفصولة"
                            lock -> "فقط المسموح يتصل"
                            else -> "كل اتصال يمر من خلالنا"
                        },
                        color = TextLo, style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(10.dp))
                    val cur = speed.lastOrNull() ?: (0L to 0L)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        SpeedLabel(Icons.Rounded.ArrowDownward, Mint, Fmt.bytes(cur.second) + "/ث")
                        SpeedLabel(Icons.Rounded.ArrowUpward, Warn, Fmt.bytes(cur.first) + "/ث")
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            SpeedChart(speed, Modifier.fillMaxWidth().height(70.dp))
            Spacer(Modifier.height(8.dp))
            Row {
                Text("آخر دقيقة", color = TextLo, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Text("الجلسة: ↓ ${Fmt.bytes(totals.down)}   ↑ ${Fmt.bytes(totals.up)}", color = TextLo, style = MaterialTheme.typography.labelSmall)
            }
        }

        // ---------- هل جهازي مراقب؟
        Spacer(Modifier.height(12.dp))
        val verdict by com.dedgurd.app.data.Surveillance.verdict.collectAsState()
        val vc = verdict?.let { levelColor(when (it.level) { 3 -> 4; 2 -> 3; 1 -> 2; else -> 0 }) } ?: Violet
        val vs = RoundedCornerShape(22.dp)
        Row(Modifier.fillMaxWidth().clip(vs).background(Brush.horizontalGradient(listOf(vc.copy(alpha = 0.18f), Surface1)))
            .border(1.dp, vc.copy(alpha = 0.35f), vs).clickable {
                MainActivity.scanSection.value = 0; goTo(3)
                scope.launch { com.dedgurd.app.data.Surveillance.analyze(ctx) }
            }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconCircle(Icons.Rounded.Policy, vc, 46.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("هل جهازي مراقَب؟", color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(verdict?.title ?: "فحص شامل: صلاحيات + سلوك الشبكة + إعدادات الجهاز", color = if (verdict != null) vc else TextLo,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
            Icon(Icons.Rounded.ChevronLeft, null, tint = TextLo)
        }

        // ---------- تحكم فوري
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickToggle("قطع الكل", "فصل كل التطبيقات", Icons.Rounded.WifiOff, Danger, kill, Modifier.weight(1f)) { Prefs.killAll = !kill }
            QuickToggle("وضع الإغلاق", "المسموح فقط", Icons.Rounded.Lock, Warn, lock, Modifier.weight(1f)) { Prefs.lockdown = !lock }
        }

        // ---------- الأرقام
        SectionTitle("هذه الجلسة")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("نشطة الآن", totals.active.toString(), Cyan, Icons.Rounded.SwapVert, Modifier.weight(1f)) { goTo(2) }
            StatTile("محظورة", totals.blocked.toString(), Danger, Icons.Rounded.Block, Modifier.weight(1f)) { goTo(2) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("خفية", totals.hidden.toString(), Violet, Icons.Rounded.VisibilityOff, Modifier.weight(1f)) { goTo(2) }
            StatTile("متتبعات", totals.trackers.toString(), Warn, Icons.Rounded.TrackChanges, Modifier.weight(1f)) { goTo(4) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("غير مشفرة", totals.plain.toString(), Color(0xFFFF8A3D), Icons.Rounded.LockOpen, Modifier.weight(1f)) { goTo(2) }
            StatTile("إعلانات محجوبة", totals.ads.toString(), Mint, Icons.Rounded.Flag, Modifier.weight(1f)) { goTo(2) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("سلوك مشبوه", totals.suspicious.toString(), Danger, Icons.Rounded.Report, Modifier.weight(1f)) { goTo(2) }
            StatTile("فحص الجهاز", "افتح", Cyan, Icons.Rounded.Security, Modifier.weight(1f)) { goTo(3) }
        }

        UsagePermissionCard()

        // ---------- الأخطر
        val risky = stats.filter { it.uid >= 10000 && (it.hidden > 0 || it.trackers.isNotEmpty() || it.plain > 0 || it.suspicious > 0) }
            .sortedByDescending { it.suspicious * 6 + it.hidden * 3 + it.trackers.size * 5 + it.plain * 4 + (it.hiddenUp / 1048576).toInt() * 6 }
            .take(6)
        if (risky.isNotEmpty()) {
            SectionTitle("تحت المراقبة")
            Panel(Modifier.fillMaxWidth()) {
                risky.forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider(color = Line)
                    val pkg = remember(s.uid) { Apps.packagesForUid(ctx, s.uid).firstOrNull() }
                    val score = rememberScore(pkg, s)
                    Row(Modifier.fillMaxWidth().clickable { openApp(s.uid) }.padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(pkg, 38.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.app, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(buildString {
                                if (s.suspicious > 0) append("${s.suspicious} مشبوه")
                                if (s.hidden > 0) { if (isNotEmpty()) append("  •  "); append("${s.hidden} خفي") }
                                if (s.trackers.isNotEmpty()) { if (isNotEmpty()) append("  •  "); append("${s.trackers.size} متتبع") }
                                if (s.hiddenUp > 0) { if (isNotEmpty()) append("  •  "); append("رفع خفي ${Fmt.bytes(s.hiddenUp)}") }
                            }, color = TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        score?.let { GradeBadge(it.grade) }
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun StatusPill(running: Boolean, kill: Boolean, lock: Boolean) {
    val c = when { !running -> Danger; kill -> Danger; lock -> Warn; else -> Mint }
    val pulse = rememberInfiniteTransition(label = "p")
    val a by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pa")
    Row(Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(c.copy(alpha = if (running) a else 1f)))
        Spacer(Modifier.width(6.dp))
        Text(if (running) "يعمل" else "متوقف", color = c, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SpeedLabel(icon: ImageVector, c: Color, t: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = c, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(3.dp))
        Text(t, color = TextHi, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QuickToggle(title: String, sub: String, icon: ImageVector, color: Color, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val bg by animateColorAsState(if (on) color.copy(alpha = 0.18f) else Surface1, label = "qt")
    val br by animateColorAsState(if (on) color.copy(alpha = 0.6f) else Line, label = "qb")
    Column(modifier.clip(shape).background(bg).border(1.dp, br, shape).clickable(onClick = onClick).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconCircle(icon, color)
            Spacer(Modifier.weight(1f))
            Switch(on, { onClick() }, colors = SwitchDefaults.colors(checkedTrackColor = color, checkedThumbColor = Color.White))
        }
        Spacer(Modifier.height(8.dp))
        Text(title, color = TextHi, fontWeight = FontWeight.Bold)
        Text(sub, color = TextLo, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PowerButton(on: Boolean, color: Color, onClick: () -> Unit) {
    val spin = rememberInfiniteTransition(label = "s")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(5000, easing = LinearEasing)), label = "a")
    Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().rotate(if (on) angle else 0f).clip(CircleShape)
            .border(3.dp, Brush.sweepGradient(listOf(color, color.copy(alpha = 0.04f), Cyan.copy(alpha = if (on) 0.8f else 0.1f), color)), CircleShape))
        Box(
            Modifier.size(96.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(color.copy(alpha = 0.28f), Surface1)))
                .border(1.dp, color.copy(alpha = 0.4f), CircleShape).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.PowerSettingsNew, null, tint = color, modifier = Modifier.size(44.dp)) }
    }
}

/** يشرح صلاحية الاستخدام وكيف تنفتح إذا أندرويد قفلها كـ "إعداد مقيد". */
@Composable
fun UsagePermissionCard() {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Usage.hasPermission(ctx)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) granted = Usage.hasPermission(ctx) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (granted) return
    SectionTitle("خطوة مهمة")
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Violet.copy(alpha = 0.08f)).border(1.dp, Violet.copy(alpha = 0.3f), shape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconCircle(Icons.Rounded.Visibility, Violet)
            Spacer(Modifier.width(10.dp))
            Column {
                Text("فعّل كشف الاتصالات الخفية", color = TextHi, fontWeight = FontWeight.SemiBold)
                Text("صلاحية الوصول للاستخدام", color = TextLo, style = MaterialTheme.typography.labelSmall)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("حتى نعرف أي تطبيق بالشاشة وقت كل اتصال ونكشف اللي يشتغل بالخفاء، ونعرض الاستهلاك.",
            color = TextLo, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        Text("إذا ظهرت \"إعداد مقيد\":", color = Warn, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Text("١. افتح معلومات التطبيق\n٢. النقاط الثلاث فوق ← السماح بالإعدادات المقيدة\n٣. ارجع واضغط امنح الصلاحية",
            color = TextLo, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                runCatching {
                    ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }, colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Color.Black),
                shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) { Text("امنح الصلاحية") }
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) { Text("معلومات التطبيق") }
        }
    }
}

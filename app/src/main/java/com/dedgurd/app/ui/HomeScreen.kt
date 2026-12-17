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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

@Composable
fun HomeScreen(openApp: (Int) -> Unit, goTo: (Int) -> Unit) {
    val ctx = LocalContext.current
    val power = LocalPower.current
    val running by FirewallVpnService.running.collectAsState()
    val totals by ConnLog.totals.collectAsState()
    val stats by ConnLog.apps.collectAsState()
    val version by Prefs.version.collectAsState()
    val kill = remember(version) { Prefs.killAll }
    val lock = remember(version) { Prefs.lockdown }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("DeDGURD", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = TextHi)
            Spacer(Modifier.weight(1f))
            Tag(if (running) "يعمل" else "متوقف", if (running) Mint else Danger)
        }

        PowerButton(running, kill) { power.toggle(!running) }

        Text(
            when {
                !running -> "الحماية متوقفة"
                kill -> "الإنترنت مقطوع عن كل التطبيقات"
                lock -> "وضع الإغلاق: فقط التطبيقات المسموحة تتصل"
                else -> "كل اتصال بالجهاز يمر عبر DeDGURD"
            },
            color = if (kill && running) Danger else TextLo, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("اتصالات نشطة", totals.active.toString(), Cyan, Icons.Rounded.SwapVert, Modifier.weight(1f)) { goTo(2) }
            StatTile("تم حظرها", totals.blocked.toString(), Danger, Icons.Rounded.Block, Modifier.weight(1f)) { goTo(2) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("اتصالات خفية", totals.hidden.toString(), Violet, Icons.Rounded.VisibilityOff, Modifier.weight(1f)) { goTo(2) }
            StatTile("إعلانات وتتبع", totals.ads.toString(), Warn, Icons.Rounded.Flag, Modifier.weight(1f)) { goTo(2) }
        }

        SectionTitle("تحكم فوري")
        Panel {
            SettingSwitch("قطع الإنترنت عن الكل", "يفصل كل التطبيقات فوراً، والاتصالات المفتوحة تنقطع بنفس اللحظة", kill, danger = true) {
                Prefs.killAll = it
            }
            HorizontalDivider(color = Line)
            SettingSwitch("وضع الإغلاق", "كل تطبيق محظور تلقائياً، حتى الجديد، إلا اللي تسمحله بنفسك", lock, danger = true) {
                Prefs.lockdown = it
            }
        }

        UsagePermissionCard()

        val hidden = stats.filter { it.hidden > 0 }.sortedByDescending { it.hidden }.take(6)
        if (hidden.isNotEmpty()) {
            SectionTitle("تطبيقات تتصل بالخفاء")
            Panel(Modifier.fillMaxWidth()) {
                hidden.forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider(color = Line)
                    Row(Modifier.fillMaxWidth().clickable { openApp(s.uid) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(Apps.packagesForUid(ctx, s.uid).firstOrNull(), 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.app, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${s.hidden} اتصال خفي من ${s.conns}  •  ${Fmt.ago(s.lastSeen)}",
                                color = TextLo, style = MaterialTheme.typography.labelSmall)
                        }
                        Tag("${s.domains.size} نطاق", Violet)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PowerButton(on: Boolean, kill: Boolean, onClick: () -> Unit) {
    val main by animateColorAsState(if (!on) TextLo else if (kill) Danger else Mint, label = "c")
    val spin = rememberInfiniteTransition(label = "s")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "a")
    Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(196.dp).rotate(if (on) angle else 0f).clip(CircleShape)
                .border(3.dp, Brush.sweepGradient(listOf(main, main.copy(alpha = 0.05f), Cyan.copy(alpha = if (on) 0.7f else 0.1f), main)), CircleShape)
        )
        Box(
            Modifier.size(170.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(main.copy(alpha = 0.22f), Surface1)))
                .border(1.dp, main.copy(alpha = 0.35f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.PowerSettingsNew, null, tint = main, modifier = Modifier.size(64.dp))
                Spacer(Modifier.height(6.dp))
                Text(if (on) "محمي" else "اضغط للتشغيل", color = main, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** يشرح صلاحية الاستخدام وكيف تنفتح إذا أندرويد قفلها كـ "إعداد مقيد". */
@Composable
fun UsagePermissionCard(compactTitle: Boolean = false) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Usage.hasPermission(ctx)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) granted = Usage.hasPermission(ctx) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (granted) return
    if (!compactTitle) SectionTitle("كشف الاتصالات الخفية")
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Visibility, null, tint = Violet)
            Spacer(Modifier.width(8.dp))
            Text("صلاحية الوصول للاستخدام", color = TextHi, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text("حتى نعرف أي تطبيق كان بالشاشة وقت كل اتصال، ونكشف اللي يتصل بالخلفية، ونعرض استهلاك البيانات.",
            color = TextLo, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        Text("إذا ظهرت رسالة \"إعداد مقيد\":", color = Warn, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Text("1. اضغط \"افتح معلومات التطبيق\" تحت\n2. اضغط النقاط الثلاث فوق ← \"السماح بالإعدادات المقيدة\"\n3. ارجع واضغط \"امنح الصلاحية\"",
            color = TextLo, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val i = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { ctx.startActivity(i) }.onFailure {
                    ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = Violet, contentColor = Color.Black)) { Text("امنح الصلاحية") }
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("افتح معلومات التطبيق") }
        }
    }
}

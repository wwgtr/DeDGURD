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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun hm(t: Long) = SimpleDateFormat("MM/dd HH:mm", Locale.US).format(Date(t))

/** نافذة سفلية للقوائم التفصيلية بشاشة الصلاحيات. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerSheet(kind: String, onDismiss: () -> Unit, openApp: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf<String?>(null) }
    val title = when (kind) {
        "ops" -> "سجل الحساسات"; "wifi" -> "شبكات الواي فاي"; "lan" -> "أجهزة الشبكة"; "tunnels" -> "أنفاق وبروكسيات"
        "logs" -> "تسريبات بسجلات النظام"; "kernel" -> "جدول اتصالات النواة"; "bloat" -> "تطبيقات النظام المتصلة"; else -> "شهادات المستخدم"
    }
    val data by produceState<List<Pair<String, String>>?>(null, kind, reload) {
        value = runCatching { load(ctx, kind) }.getOrElse { listOf("فشل" to (it.message ?: "")) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Surface1) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(max = 640.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = TextHi, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { reload++ }) { Icon(Icons.Rounded.Refresh, null, tint = TextLo) }
            }
            msg?.let { Text(it, color = Mint, style = MaterialTheme.typography.bodySmall) }
            val d = data
            when {
                d == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                d.isEmpty() -> Text("ما لگيت شي. هذا زين.", color = Mint, modifier = Modifier.padding(24.dp))
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(d) { (a, b) ->
                        val alarm = a.startsWith("!")
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (alarm) Danger.copy(alpha = 0.1f) else Surface2)
                            .clickable(enabled = kind == "bloat" || kind == "usercas" || kind == "ops") {
                                val key = b.substringAfterLast("•").trim()
                                when (kind) {
                                    "bloat" -> scope.launch { msg = Powers.removeForUser(key); reload++ }
                                    "usercas" -> scope.launch { msg = RootPowers.removeUserCa(key); reload++ }
                                    "ops" -> runCatching { ctx.packageManager.getApplicationInfo(key, 0).uid }.getOrNull()?.let(openApp)
                                }
                            }.padding(10.dp)) {
                            Text(a.removePrefix("!"), color = if (alarm) Danger else TextHi, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(b, color = TextLo, style = MaterialTheme.typography.bodySmall, fontFamily = if (kind == "kernel") FontFamily.Monospace else null)
                        }
                    }
                }
            }
            when (kind) {
                "bloat" -> Text("اضغط على أي تطبيق حتى ينشال للمستخدم الحالي (يرجع من صفحة التطبيق). ما ينحذف من النظام.", color = Warn, style = MaterialTheme.typography.labelSmall)
                "usercas" -> Text("اضغط على الشهادة حتى تنحذف.", color = Warn, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private suspend fun load(ctx: android.content.Context, kind: String): List<Pair<String, String>> = when (kind) {
    "ops" -> {
        Powers.pollOps()
        val corr = Powers.correlate(ctx).associateBy { it.pkg + it.op + it.time }
        Powers.ops.value.sortedByDescending { it.time }.take(200).map { e ->
            val c = corr[e.pkg + e.op + e.time]
            val name = Apps.list.value?.firstOrNull { it.pkg == e.pkg }?.label ?: e.pkg
            val head = (if (c != null && c.upload > 0) "!" else "") + "$name: ${opName(e.op)}"
            head to buildString {
                append(hm(e.time)); if (e.durationMs > 0) append("  •  ${e.durationMs / 1000} ثانية")
                if (c != null && c.upload > 0) append("  •  رفع ${c.upload / 1024} KB" + if (c.hidden) " بالخفاء" else "")
                append("  •  ${e.pkg}")
            }
        }
    }
    "wifi" -> {
        val twins = Powers.evilTwins().map { "!شبكة مزيفة محتملة: ${it.ssid}" to it.detail }
        twins + Powers.savedNetworks().map {
            (if (it.open) "!" else "") + it.ssid to listOfNotNull(it.security, if (it.open) "مفتوحة: أي أحد يگدر يتجسس" else null, if (it.hidden) "مخفية: الهاتف ينادي عليها بكل مكان ويكشف وين كنت" else null).joinToString("  •  ")
        }
    }
    "lan" -> Powers.neighbors().map { n -> n.ip to "${n.mac}  •  ${n.dev}  •  ${n.state}" }
    "tunnels" -> Powers.otherTunnels().map { "!$it" to "واجهة أو بروكسي غير DeDGURD" }
    "logs" -> Powers.scanLogs(ctx).map { l -> "!${l.pkg}: ${l.kinds.joinToString("، ")}" to l.sample }
    "kernel" -> {
        val k = RootPowers.kernelConnections()
        val procs = RootPowers.processesFor(k.map { it.inode })
        k.sortedBy { it.uid }.map { c ->
            val who = Apps.packagesForUid(ctx, c.uid).firstOrNull() ?: "uid ${c.uid}"
            (if (c.proto == "raw") "!" else "") + "$who  ${c.proto}" to "${c.local}:${c.lport} → ${c.remote}:${c.rport}  ${c.state}  •  ${procs[c.inode] ?: "-"}"
        }
    }
    "bloat" -> {
        val pm = ctx.packageManager
        val hist = History.behaviorSummary(7)
        Apps.list.value.orEmpty().filter { it.system && it.pkg != ctx.packageName }
            .map { it to (hist[it.uid]?.conns ?: 0) }.filter { it.second > 0 }.sortedByDescending { it.second }
            .map { (a, n) -> a.label to "$n اتصال بالأسبوع  •  ${a.pkg}" }
    }
    else -> RootPowers.userCaFiles().map { "!شهادة مثبتة" to it }
}

private fun opName(op: String) = when {
    "AUDIO" in op -> "المايك"; "CAMERA" in op -> "الكاميرا"; "LOCATION" in op -> "الموقع"; "CLIPBOARD" in op -> "الحافظة"; else -> op
}

/** أدوات صفحة التطبيق اللي تحتاج شيزوكو أو روت. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrivAppPanel(uid: Int, pkgs: List<String>) {
    val mode by Priv.mode.collectAsState()
    val version by Prefs.version.collectAsState()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var msg by remember { mutableStateOf<String?>(null) }
    val pkg = pkgs.firstOrNull() ?: return
    SectionTitle("تحكم النظام (شيزوكو / روت)")
    Panel(Modifier.fillMaxWidth()) {
        if (mode == Priv.Mode.NONE) {
            Text("فعّل شيزوكو أو الروت من الإعدادات > الصلاحيات المتقدمة حتى تفتح هالأدوات.", color = TextLo, style = MaterialTheme.typography.bodySmall)
            return@Panel
        }
        fun go(b: suspend () -> String) { scope.launch { msg = runCatching { b() }.getOrElse { "فشل: ${it.message}" } } }
        @Composable
        fun T(icon: androidx.compose.ui.graphics.vector.ImageVector, c: Color, t: String, sub: String, key: String, root: Boolean = false, act: suspend (Boolean) -> String) {
            val on = remember(version) { pkgs.any { Prefs.has(key, it) } }
            val en = !root || Priv.isRoot
            SettingRow(icon, c, t, sub, onClick = { if (en) { Prefs.edit(key, pkgs, !on); go { act(!on) } } }) {
                Switch(on, { if (en) { Prefs.edit(key, pkgs, it); go { act(it) } } }, enabled = en,
                    colors = SwitchDefaults.colors(checkedTrackColor = c, checkedThumbColor = Color.White))
            }
        }
        T(Icons.Rounded.Shield, Mint, "حظر بجدار النظام", "يشتغل بدون VPN وما ينلف عليه", Prefs.K_SYS_FW) { Powers.syncSystemFirewall() }
        T(Icons.Rounded.DataUsage, Cyan, "منع بيانات الخلفية (النظام)", "الأندرويد نفسه يمنعه بالخلفية", Prefs.K_BG_DATA) { Powers.setBackgroundData(uid, it) }
        T(Icons.Rounded.BedtimeOff, Violet, "منع التشغيل بالخلفية", "ما يگدر يصحى ويتصل وانت ما فاتحه", Prefs.K_BG_RUN) { Powers.setBackgroundRun(pkg, it) }
        T(Icons.Rounded.AcUnit, Warn, "تجميد التطبيق", "يتوقف بالكامل لحد ما ترجعه", Prefs.K_SUSPENDED) { Powers.suspend(pkg, it) }
        T(Icons.Rounded.Speed, Cyan, "تحديد السرعة 1 ميگا (روت)", "يبطّئه بدل ما يقطعه", Prefs.K_SPEED, root = true) { PrivMonitor.requestSync(ctx); "انطلب التحديث" }
        T(Icons.Rounded.Hub, Violet, "مرّره عبر Tor (روت + Orbot)", "كل اتصالاته تطلع مجهولة", Prefs.K_TOR_ROUTE, root = true) { PrivMonitor.requestSync(ctx); "انطلب التحويل" }
        T(Icons.Rounded.FlightTakeoff, Warn, "احظره بالتجوال", "يتقطع لما تكون خارج شبكة بلدك", Prefs.K_ROAM) { "تم" }
        val ssid = remember(version) { Prefs.pstr("cur_ssid") }
        if (ssid.isNotEmpty()) {
            val on = remember(version) { pkgs.any { Prefs.has(Prefs.K_SSID, "$it|$ssid") } }
            SettingRow(Icons.Rounded.WifiLock, Mint, "احظره على شبكة \"$ssid\"", "حظر حسب اسم الشبكة", onClick = { pkgs.forEach { Prefs.toggle(Prefs.K_SSID, "$it|$ssid", !on) } }) {
                Switch(on, { v -> pkgs.forEach { Prefs.toggle(Prefs.K_SSID, "$it|$ssid", v) } })
            }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip({ go { Powers.forceStop(pkg) } }, label = { Text("إيقاف إجباري") }, leadingIcon = { Icon(Icons.Rounded.StopCircle, null, tint = Danger) })
            AssistChip({ go { Powers.revokeAccessibility(pkg) } }, label = { Text("اسحب إمكانية الوصول") }, leadingIcon = { Icon(Icons.Rounded.Accessibility, null, tint = Warn) })
            AssistChip({ go { Powers.revokeNotificationListener(ctx, pkg) } }, label = { Text("اسحب قراءة الإشعارات") }, leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null, tint = Warn) })
            AssistChip({ go { Powers.runningServices(pkg).let { if (it.isEmpty()) "ما عنده خدمات شغالة" else "خدمات شغالة:\n" + it.joinToString("\n") } } },
                label = { Text("خدماته الشغالة") }, leadingIcon = { Icon(Icons.Rounded.Memory, null, tint = Cyan) })
            AssistChip({ go { Powers.restoreForUser(pkg) } }, label = { Text("رجّعه إذا منشال") }, leadingIcon = { Icon(Icons.Rounded.Restore, null, tint = Mint) })
        }
        msg?.let { Text(it, color = if (it.startsWith("فشل")) Danger else Mint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
    }
}

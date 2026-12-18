package com.dedgurd.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.Blocklist
import com.dedgurd.app.data.Geo
import com.dedgurd.app.data.History
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.vpn.Pcap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(openPowers: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by Prefs.version.collectAsState()
    val count by Blocklist.count.collectAsState()
    val updated by Blocklist.updated.collectAsState()
    var downloading by remember { mutableStateOf(false) }
    var dns by remember { mutableStateOf(Prefs.upstreamDns) }
    var input by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var setPin by remember { mutableStateOf(false) }
    var removePin by remember { mutableStateOf(false) }
    var confirmChange by remember { mutableStateOf(false) }
    val custom = remember(version) { Prefs.set(Prefs.K_DOMAINS).sorted() }
    val allow = remember(version) { Prefs.set(Prefs.K_ALLOW_DOMAINS).sorted() }
    val ips = remember(version) { Prefs.set(Prefs.K_IPS).sorted() }
    val adBlock = remember(version) { Prefs.adBlock }
    val blockDoh = remember(version) { Prefs.blockDoh }
    val blockQuic = remember(version) { Prefs.blockQuic }
    val blockIpv6 = remember(version) { Prefs.blockIpv6 }
    val notifyNew = remember(version) { Prefs.notifyNew }
    val notifyHidden = remember(version) { Prefs.notifyHidden }
    val alertUpload = remember(version) { Prefs.alertUpload }
    val alertCountry = remember(version) { Prefs.alertCountry }
    val alertSusp = remember(version) { Prefs.alertSuspicious }
    val crashes by com.dedgurd.app.data.Crash.reports.collectAsState()
    val uploadMb = remember(version) { Prefs.uploadMb }
    val historyDays = remember(version) { Prefs.historyDays }
    val pcap = remember(version) { Prefs.pcap }
    val startOnBoot = remember(version) { Prefs.startOnBoot }
    val hasPin = remember(version) { Prefs.pinSet() }
    val lockLaunch = remember(version) { Prefs.lockOnLaunch }
    val bio = remember(version) { Prefs.biometric }
    val histCount by produceState(0L, version) { value = withContext(Dispatchers.IO) { History.count() } }
    val pcapSize = remember(version) { Pcap.file(ctx).let { if (it.exists()) it.length() else 0L } }

    @Composable
    fun Toggle(icon: androidx.compose.ui.graphics.vector.ImageVector, c: Color, t: String, sub: String?, v: Boolean, on: (Boolean) -> Unit) =
        SettingRow(icon, c, t, sub, onClick = { on(!v) }) {
            Switch(v, on, colors = SwitchDefaults.colors(checkedTrackColor = c, checkedThumbColor = Color.White))
        }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Text("الإعدادات", color = TextHi, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 14.dp))
        }
        item {
            val pmode by com.dedgurd.app.data.Priv.mode.collectAsState()
            SectionTitle("الصلاحيات المتقدمة")
            Panel(Modifier.fillMaxWidth()) {
                SettingRow(Icons.Rounded.AdminPanelSettings, if (pmode == com.dedgurd.app.data.Priv.Mode.NONE) TextLo else Danger,
                    "شيزوكو / روت", when (pmode) {
                        com.dedgurd.app.data.Priv.Mode.ROOT -> "روت مفعّل: جدار نواة، شهادة نظام، كشف أعمق"
                        com.dedgurd.app.data.Priv.Mode.SHIZUKU -> "شيزوكو مفعّل: جدار نظام وتحكم أوسع"
                        else -> "فعّلها حتى تفتح جدار النظام والكشف الأعمق"
                    }, onClick = openPowers) { Icon(Icons.Rounded.ChevronLeft, null, tint = TextLo) }
            }
        }
        item {
            SectionTitle("القفل")
            Panel(Modifier.fillMaxWidth()) {
                SettingRow(Icons.Rounded.Lock, Mint, if (hasPin) "الرمز مفعّل" else "قفل التطبيق برمز",
                    if (hasPin) "إيقاف الحماية وفتح التطبيق يحتاجون الرمز" else "حتى محد يطفي الحماية أو يغيّر القواعد بدونك",
                    onClick = { if (hasPin) confirmChange = true else setPin = true }) { Text(if (hasPin) "تغيير" else "تعيين", color = Mint) }
                if (hasPin) {
                    HorizontalDivider(color = Line)
                    Toggle(Icons.Rounded.PhonelinkLock, Cyan, "اقفل عند الفتح", "يطلب الرمز كل ما تفتح التطبيق بعد 30 ثانية", lockLaunch) { Prefs.lockOnLaunch = it }
                    if (biometricAvailable(ctx)) {
                        HorizontalDivider(color = Line)
                        Toggle(Icons.Rounded.Fingerprint, Violet, "البصمة", "افتح بالبصمة بدل الرمز", bio) { Prefs.biometric = it }
                    }
                    HorizontalDivider(color = Line)
                    SettingRow(Icons.Rounded.LockOpen, Danger, "إزالة الرمز", null, onClick = { removePin = true })
                }
            }
        }
        item {
            SectionTitle("قوة الحظر")
            Panel(Modifier.fillMaxWidth()) {
                Toggle(Icons.Rounded.Flag, Mint, "حظر الإعلانات والتتبع", "مع كشف CNAME المخفي", adBlock) { Prefs.adBlock = it }
                HorizontalDivider(color = Line)
                Toggle(Icons.Rounded.Dns, Cyan, "منع تجاوز DNS", "يحظر DoH و DoT ويجبر كل استعلام على الفلترة", blockDoh) { Prefs.blockDoh = it }
                HorizontalDivider(color = Line)
                Toggle(Icons.Rounded.Speed, Warn, "حظر QUIC", "يكشف اسم كل موقع عبر TLS. التصفح طبيعي", blockQuic) { Prefs.blockQuic = it }
                HorizontalDivider(color = Line)
                Toggle(Icons.Rounded.Language, Violet, "حظر IPv6", "يمنع أي تسرب ويجبر الكل على IPv4", blockIpv6) { Prefs.blockIpv6 = it }
            }
        }
        item {
            SectionTitle("التنبيهات")
            Panel(Modifier.fillMaxWidth()) {
                Toggle(Icons.Rounded.NotificationsActive, Mint, "تطبيق يتصل لأول مرة", "مع زر حظر وسماح", notifyNew) { Prefs.notifyNew = it }
                HorizontalDivider(color = Line)
                Toggle(Icons.Rounded.VisibilityOff, Violet, "الاتصالات الخفية", "مرة كل 10 دقايق لكل تطبيق", notifyHidden) { Prefs.notifyHidden = it }
                HorizontalDivider(color = Line)
                Toggle(Icons.Rounded.CloudUpload, Danger, "رفع مشبوه بالخلفية", "لما تطبيق يرفع أكثر من $uploadMb ميگا خلال 10 دقايق بالخفاء", alertUpload) { Prefs.alertUpload = it }
                if (alertUpload) {
                    Slider(uploadMb.toFloat(), { Prefs.uploadMb = it.toInt() }, valueRange = 1f..50f, steps = 48,
                        colors = SliderDefaults.colors(thumbColor = Danger, activeTrackColor = Danger))
                }
                HorizontalDivider(color = Line)
                Toggle(Icons.Rounded.Public, Cyan, "دولة جديدة", "لما تطبيق يتصل بدولة ما اتصل بيها قبل", alertCountry) { Prefs.alertCountry = it }
                HorizontalDivider(color = Line)
                Toggle(Icons.Rounded.Report, Color(0xFFFF5FA2), "سلوك مشبوه", "نبض دوري، نفق DNS، نطاقات عشوائية، بروتوكول مموّه", alertSusp) { Prefs.alertSuspicious = it }
            }
        }
        item { SectionTitle("قائمة الإعلانات والتتبع"); BlocklistPanel() }
        item { SectionTitle("الحماية من التهديدات"); ThreatPanel() }
        item { SectionTitle("حظر الدول والشبكات"); GeoBlockPanel() }
        item { SectionTitle("فحص HTTPS"); MitmPanel() }
        item {
            SectionTitle("قواعد يدوية")
            Panel(Modifier.fillMaxWidth()) {
                OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("نطاق أو عنوان IP") },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(14.dp))
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val t = input.trim()
                        if (t.isNotEmpty()) {
                            if (t.all { it.isDigit() || it == '.' || it == ':' }) Prefs.toggle(Prefs.K_IPS, t, true) else Prefs.blockDomain(t)
                            input = ""
                        }
                    }, colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("احظر") }
                    OutlinedButton(onClick = { if (input.isNotBlank()) { Prefs.allowDomain(input); input = "" } },
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("اسمح دائماً") }
                }
                if (custom.isEmpty() && ips.isEmpty() && allow.isEmpty())
                    Text("ما في قواعد يدوية بعد.", color = TextLo, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
            }
        }
        items(custom, key = { "cd$it" }) { d -> RuleRow(d, Danger, "نطاق محظور") { Prefs.toggle(Prefs.K_DOMAINS, d, false) } }
        items(ips, key = { "ip$it" }) { d -> RuleRow(d, Danger, "IP محظور") { Prefs.toggle(Prefs.K_IPS, d, false) } }
        items(allow, key = { "al$it" }) { d -> RuleRow(d, Mint, "مسموح دائماً") { Prefs.toggle(Prefs.K_ALLOW_DOMAINS, d, false) } }
        item {
            SectionTitle("DNS")
            Panel(Modifier.fillMaxWidth()) {
                OutlinedTextField(dns, { dns = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("خوادم DNS") }, shape = RoundedCornerShape(14.dp),
                    supportingText = { Text("مثلاً 1.1.1.1, 9.9.9.9 أو 94.140.14.14") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("كل استعلام DNS بالجهاز يتحول إجبارياً على هذي الخوادم.", color = TextLo,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { Prefs.upstreamDns = dns; toast(ctx, "انحفظ") }) { Text("حفظ") }
                }
                Text("إذا \"DNS الخاص\" بالهاتف على اسم خادم يدوي، خليه تلقائي أو مطفأ.", color = Warn, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            SectionTitle("السجل والتصدير")
            Panel(Modifier.fillMaxWidth()) {
                SettingRow(Icons.Rounded.History, Cyan, "السجل الدائم", "$histCount اتصال محفوظ  •  ${Fmt.bytes(History.sizeBytes(ctx))}")
                Text("الاحتفاظ بالسجل: $historyDays يوم", color = TextLo, style = MaterialTheme.typography.bodySmall)
                Slider(historyDays.toFloat(), { Prefs.historyDays = it.toInt() }, valueRange = 3f..90f,
                    onValueChangeFinished = { scope.launch(Dispatchers.IO) { History.prune(Prefs.historyDays) } })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            val f = withContext(Dispatchers.IO) { History.exportCsv(ctx, Prefs.historyDays) }
                            shareFile(ctx, f, "text/csv", "تصدير السجل")
                        }
                    }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("تصدير CSV") }
                    OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger)) { Text("مسح السجل") }
                }
                HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 10.dp))
                Toggle(Icons.Rounded.NetworkCheck, Warn, "تسجيل الحزم (PCAP)",
                    "يسجل كل الحزم بملف يفتح بـ Wireshark. يتفعل من التشغيل الجاي للحماية", pcap) { Prefs.pcap = it }
                if (pcapSize > 24) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("الملف الحالي: ${Fmt.bytes(pcapSize)}", color = TextLo, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { shareFile(ctx, Pcap.file(ctx), "application/vnd.tcpdump.pcap", "مشاركة PCAP") }) { Text("مشاركة") }
                    }
                }
            }
        }
        item {
            SectionTitle("سجل الأعطال")
            Panel(Modifier.fillMaxWidth()) {
                SettingRow(Icons.Rounded.BugReport, Danger, if (crashes.isEmpty()) "ما في أعطال مسجلة" else "${crashes.size} تقرير",
                    "أي تعطل ينحفظ تلقائياً بـ Download/DeDGURD")
                crashes.take(5).forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Fmt.full(r.time), color = TextHi, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { shareFile(ctx, r.file, "text/plain", "مشاركة تقرير") }) { Text("مشاركة") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            val rep = withContext(Dispatchers.IO) { com.dedgurd.app.data.Crash.manualReport() }
                            val path = withContext(Dispatchers.IO) { runCatching { com.dedgurd.app.data.Crash.saveToDownloads(rep.name, rep.text) }.getOrNull() }
                            toast(ctx, if (path != null) "انحفظ: $path" else "تعذر الحفظ بالتنزيلات")
                            shareFile(ctx, rep.file, "text/plain", "تقرير التشخيص")
                        }
                    }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("تقرير تشخيص") }
                    if (crashes.isNotEmpty()) OutlinedButton(onClick = { com.dedgurd.app.data.Crash.clearAll() },
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger)) { Text("مسح التقارير") }
                }
            }
        }
        item {
            SectionTitle("عام")
            Panel(Modifier.fillMaxWidth()) {
                Toggle(Icons.Rounded.PowerSettingsNew, Mint, "تشغيل تلقائي مع الجهاز", null, startOnBoot) { Prefs.startOnBoot = it }
                HorizontalDivider(color = Line)
                SettingRow(Icons.Rounded.VpnLock, Cyan, "VPN دائم + حظر بدونه", "أقصى حماية: ما يطلع ولا اتصال حتى لو انطفى التطبيق", onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Icon(Icons.Rounded.ChevronLeft, null, tint = TextLo) }
                HorizontalDivider(color = Line)
                SettingRow(Icons.Rounded.Code, Violet, "المشروع على GitHub", "wwgtr/DeDGURD", onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/wwgtr/DeDGURD")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Icon(Icons.Rounded.ChevronLeft, null, tint = TextLo) }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "قاعدة الدول ومالكي الخوادم: " + (if (Geo.ready) "محملة" else "غير متوفرة") + " (iptoasn.com، ملكية عامة)",
                color = TextLo, style = MaterialTheme.typography.labelSmall
            )
            Spacer(Modifier.height(32.dp))
        }
    }

    if (setPin) PinSetupDialog { p -> setPin = false; if (p != null) { Prefs.setPin(p); AppLock.unlocked = true; toast(ctx, "انحفظ الرمز") } }
    if (confirmChange) PinConfirmDialog("تغيير الرمز") { ok -> confirmChange = false; if (ok) setPin = true }
    if (removePin) PinConfirmDialog("إزالة الرمز") { ok -> removePin = false; if (ok) { Prefs.setPin(null); toast(ctx, "انشال الرمز") } }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false }, containerColor = Surface1, shape = RoundedCornerShape(24.dp),
        title = { Text("مسح السجل الدائم؟", color = TextHi, fontWeight = FontWeight.Bold) },
        text = { Text("راح ينمسح $histCount اتصال محفوظ نهائياً، وما يرجع.", color = TextLo) },
        confirmButton = {
            Button(onClick = {
                confirmClear = false
                scope.launch(Dispatchers.IO) { History.clear(); withContext(Dispatchers.Main) { Prefs.historyDays = Prefs.historyDays } }
            }, colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White)) { Text("امسح") }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("إلغاء") } }
    )
}

@Composable
private fun RuleRow(text: String, color: Color, kind: String, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(text, color = TextHi, style = MaterialTheme.typography.bodyMedium)
            Text(kind, color = TextLo, style = MaterialTheme.typography.labelSmall)
        }
        IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, null, tint = TextLo) }
    }
}

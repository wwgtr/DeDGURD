package com.dedgurd.app.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.*
import kotlinx.coroutines.launch

/** شاشة الصلاحيات المتقدمة (شيزوكو / روت). */
@Composable
fun PowersScreen(onBack: () -> Unit, openApp: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val mode by Priv.mode.collectAsState()
    val version by Prefs.version.collectAsState()
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var sysFw by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(mode) { if (Priv.available) sysFw = Powers.systemFirewallSupported() }

    fun run(label: String, block: suspend () -> String) {
        if (!Priv.available) { result = "فعّل شيزوكو أو الروت أولاً"; return }
        busy = label
        scope.launch { val r = runCatching { block() }.getOrElse { "فشل: ${it.message}" }; busy = null; result = r }
    }
    fun rootRun(label: String, block: suspend () -> String) {
        if (!Priv.isRoot) { result = "هذي الميزة تحتاج روت"; return }
        run(label, block)
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) result = runCatching { Backup.import(ctx, uri) }.getOrElse { "فشل: ${it.message}" }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(top = 8.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowForward, null, tint = TextHi) }
                Text("الصلاحيات المتقدمة", color = TextHi, style = MaterialTheme.typography.titleLarge)
            }
        }
        // ---------------- الحالة
        item {
            val c = when (mode) { Priv.Mode.ROOT -> Danger; Priv.Mode.SHIZUKU -> Mint; else -> TextLo }
            val shape = RoundedCornerShape(24.dp)
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(shape)
                .background(Brush.verticalGradient(listOf(c.copy(alpha = 0.15f), Surface1))).border(1.dp, c.copy(alpha = 0.35f), shape).padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconCircle(if (mode == Priv.Mode.NONE) Icons.Rounded.LockOpen else Icons.Rounded.AdminPanelSettings, c, 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(when (mode) { Priv.Mode.ROOT -> "روت مفعّل"; Priv.Mode.SHIZUKU -> if (Priv.isRoot) "شيزوكو (بصلاحيات روت)" else "شيزوكو مفعّل"; else -> "ما في صلاحيات متقدمة" },
                            color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text(when {
                            mode != Priv.Mode.NONE -> "كل الميزات اللي تحت متاحة" + if (!Priv.isRoot) " عدا ميزات الروت" else ""
                            !Priv.shizukuInstalled -> "نصّب Shizuku من المتجر، أو فعّل الروت"
                            !Priv.shizukuRunning() -> "شغّل Shizuku من تطبيقه (تصحيح لاسلكي أو روت)"
                            else -> "اسمح لـ DeDGURD داخل Shizuku"
                        }, color = TextLo, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (Priv.shizukuRunning()) Priv.requestShizuku()
                        else runCatching { ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { result = "نصّب Shizuku أولاً" }
                    }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("شيزوكو") }
                    OutlinedButton(onClick = { scope.launch { busy = "root"; val ok = Priv.requestRoot(); busy = null; result = if (ok) "الروت مفعّل" else "ما انمنح الروت" } },
                        shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("الروت") }
                }
            }
        }
        item {
            AnimatedResult(busy, result) { result = null }
        }
        // ---------------- إعداد بضغطة
        item {
            PSection("إعداد بضغطة") {
                PAction(Icons.Rounded.Verified, Mint, "امنح DeDGURD كل صلاحياته", "الوصول للاستخدام، قراءة السجلات، الإعدادات الآمنة، واستثناء البطارية") { run("grant") { Powers.selfGrant() } }
                PAction(Icons.Rounded.VpnLock, Cyan, "VPN دائم + حظر بدونه", "ما يطلع ولا اتصال إذا DeDGURD طفى") { run("aov") { Powers.alwaysOnVpn(true) } }
                PAction(Icons.Rounded.Dns, Violet, "DNS الخاص: تلقائي", "حتى فلترة DeDGURD تشتغل صح") { run("pdns") { Powers.privateDns("auto") } }
                PChoice("فحص الاتصال بالشبكة", "الهاتف يتصل بـ Google كل ما يتصل بشبكة", listOf("Google" to "google", "GrapheneOS" to "graphene", "مطفأ" to "off")) { m -> run("cp") { Powers.connectivityCheck(m) } }
                PChoice("خادم الوقت", "الهاتف يسأل Google عن الوقت", listOf("Google" to "", "Cloudflare" to "time.cloudflare.com", "pool.ntp.org" to "pool.ntp.org")) { s -> run("ntp") { Powers.ntp(s.ifEmpty { null }) } }
            }
        }
        // ---------------- جدران الحماية
        item {
            PSection("جدران الحماية") {
                PInfo(Icons.Rounded.Shield, Mint, "جدار النظام (بدون VPN)",
                    when (sysFw) { true -> "مدعوم. فعّله لأي تطبيق من صفحته، ويشتغل حتى لو شغّلت VPN ثاني"; false -> "نظامك ما يدعمه (يحتاج أندرويد 13+)"; null -> "يحتاج شيزوكو أو روت" })
                PToggle(Icons.Rounded.Security, Danger, "جدار النواة (روت)", "قواعد iptables ما ينلف عليها، تشمل عمليات النظام، وتشتغل بدون VPN", "kernel_fw", rootOnly = true) {
                    scope.launch { result = if (it) RootPowers.applyFirewall(ctx) else RootPowers.removeFirewall() }
                }
                PToggle(Icons.Rounded.PowerOff, Danger, "قاطع اتصال بالنواة (روت)", "إذا انطفى الـ VPN ينقطع كل شي فوراً قبل ما يطلع بايت", "kernel_kill", rootOnly = true) { PrivMonitor.requestSync(ctx) }
                PToggle(Icons.Rounded.WifiTethering, Warn, "حظر مشاركة النت (روت)", "الأجهزة المتصلة بنقطة الاتصال مالتك ما توصل للإنترنت", "block_tether", rootOnly = true) { PrivMonitor.requestSync(ctx) }
                SysUids()
                PToggle(Icons.Rounded.Description, Cyan, "ملف hosts للنظام (روت)", "قائمة الإعلانات تشتغل على مستوى النظام حتى بدون VPN", "hosts_mounted", rootOnly = true) {
                    scope.launch { result = RootPowers.mountHosts(ctx, it) }
                }
                PAction(Icons.Rounded.VerifiedUser, Warn, "اجعل شهادة الفحص شهادة نظام (روت)", "فحص HTTPS يشتغل على أغلب التطبيقات مو بس المتصفحات") { rootRun("ca") { RootPowers.injectSystemCa(ctx) } }
            }
        }
        // ---------------- الكشف
        item {
            PSection("الكشف") {
                PToggle(Icons.Rounded.Mic, Danger, "مراقبة المايك والكاميرا والموقع والحافظة", "يسجل كل استخدام ويربطه بالرفع على الشبكة", "sensors", def = true) {}
                PAction(Icons.Rounded.Sensors, Danger, "سجل الحساسات", "مين استخدم المايك والكاميرا والموقع وگديش رفع وقتها") { sheet = "ops" }
                PAction(Icons.Rounded.Wifi, Cyan, "شبكات الواي فاي والشبكات المزيفة", "المحفوظة، المفتوحة، المخفية، وشبكة تقلد شبكتك") { sheet = "wifi" }
                PAction(Icons.Rounded.Devices, Violet, "أجهزة شبكة البيت", "كل جهاز متصل وياك على نفس الشبكة") { sheet = "lan" }
                PAction(Icons.Rounded.VpnKey, Warn, "VPN أو بروكسي مخفي", "يكشف أي تطبيق ثاني فاتح نفق") { sheet = "tunnels" }
                PAction(Icons.Rounded.Article, Pinkish, "فحص سجلات النظام", "تطبيقات تكتب بريد أو رموز دخول أو كلمات سر بالسجل") { sheet = "logs" }
                PAction(Icons.Rounded.TableRows, Danger, "جدول اتصالات النواة (روت)", "كل اتصال بالجهاز مع العملية اللي فتحته، حتى اللي ما يمر بالـ VPN") { if (Priv.isRoot) sheet = "kernel" else result = "يحتاج روت" }
                PToggle(Icons.Rounded.Radar, Warn, "كشف هجمات الشبكة", "تغير عنوان الراوتر، هجوم ARP، وتعديل ملف hosts", "net_watch", def = true) {}
                val alerts by PrivMonitor.alerts.collectAsState()
                alerts.take(5).forEach { a -> Text("• ${a.title}: ${a.detail}", color = Danger, style = MaterialTheme.typography.bodySmall) }
            }
        }
        // ---------------- خصوصية الشبكة
        item {
            PSection("خصوصية الشبكة") {
                PToggle(Icons.Rounded.Shuffle, Cyan, "عنوان MAC جديد بكل اتصال", "صعب يتتبعونك بين الشبكات والأماكن", "mac_random") { on -> scope.launch { result = Powers.macRandomEachConnect(on) } }
                PToggle(Icons.Rounded.Badge, Violet, "اسم جهاز عام", "الراوتر والشبكات يشوفون \"Android\" بدل اسمك", "generic_name") { on -> scope.launch { result = Powers.genericDeviceName(on) } }
                PToggle(Icons.Rounded.LocationOff, Warn, "إطفاء البحث الدائم", "الواي فاي والبلوتوث ما يبحثون بالخلفية (يكشفون موقعك لـ Google)", "scan_off") { on -> scope.launch { result = Powers.scanAlwaysOff(on) } }
                PToggle(Icons.Rounded.DataSaverOn, Mint, "توفير البيانات للنظام", "يمنع بيانات الخلفية لكل التطبيقات عدا المسموحة", "data_saver") { on -> scope.launch { result = Powers.setDataSaver(on) } }
                PAction(Icons.Rounded.DeleteForever, Danger, "تطبيقات النظام المتصلة", "احذف تطبيقات الشركة والمصنع اللي ترسل بيانات") { sheet = "bloat" }
                if (Priv.isRoot) PAction(Icons.Rounded.GppBad, Danger, "شهادات المستخدم (روت)", "احذف أي شهادة أمان مشبوهة من الجذر") { sheet = "usercas" }
            }
        }
        // ---------------- طوارئ وأتمتة
        item {
            PSection("طوارئ وأتمتة") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { run("panic") { Powers.panic(true) } }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White)) { Text("طوارئ: اقطع كل الشبكات") }
                    OutlinedButton(onClick = { run("unpanic") { Powers.panic(false) } }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("رجّعها") }
                }
                Spacer(Modifier.height(8.dp))
                val clean = remember(version) { CleanMode.active() || Prefs.killAll }
                PInfo(Icons.Rounded.CleaningServices, Warn, "وضع الجهاز النظيف", if (clean) "مفعّل: النت مقطوع والتطبيقات مجمّدة" else "يقطع النت ويجمّد كل التطبيقات عدا المسموحة بوضع الإغلاق")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { result = CleanMode.enable(ctx) } }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("فعّله") }
                    OutlinedButton(onClick = { scope.launch { result = CleanMode.disable() } }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("أطفيه") }
                }
                PToggle(Icons.Rounded.AppBlocking, Danger, "احظر التطبيقات الجديدة فوراً", "أي تطبيق تنصبه ينقطع نته لحد ما تسمحله", "block_new_apps") {}
                PToggle(Icons.Rounded.StopCircle, Danger, "إيقاف إجباري تلقائي", "أي تطبيق يسوي نبض دوري أو رفع خفي يتوقف فوراً", "auto_kill") {}
                PToggle(Icons.Rounded.Summarize, Cyan, "تقرير يومي", "إشعار كل ليلة بأكثر التطبيقات تجسساً ورفعاً", "daily_report", def = true) {}
                PAction(Icons.Rounded.AdminPanelSettings, Violet, "حماية من الحذف", "مدير جهاز: لازم تشيل الصلاحية قبل ما ينحذف DeDGURD") {
                    val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(ctx, AdminReceiver::class.java))
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "حتى محد يحذف DeDGURD بسهولة")
                    runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }
        // ---------------- نسخ احتياطي
        item {
            PSection("نسخ احتياطي") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { result = runCatching { "انحفظت: " + Backup.export(ctx) }.getOrElse { "فشل: ${it.message}" } },
                        Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("صدّر القواعد") }
                    OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "*/*")) }, Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("استورد") }
                }
                Text("الرمز السري ما ينحفظ بالنسخة لأمانك.", color = TextLo, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    sheet?.let { s -> PowerSheet(s, onDismiss = { sheet = null }, openApp = { sheet = null; openApp(it) }) }
}

private val Pinkish = Color(0xFFFF5FA2)

@Composable
private fun AnimatedResult(busy: String?, result: String?, clear: () -> Unit) {
    if (busy == null && result == null) return
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (busy != null) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("جاري التنفيذ…", color = TextHi) }
        else {
            Text(result ?: "", color = if (result?.startsWith("فشل") == true) Danger else Mint, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            IconButton(onClick = clear) { Icon(Icons.Rounded.Close, null, tint = TextLo) }
        }
    }
}

@Composable
private fun PSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        SectionTitle(title)
        Panel(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun PAction(icon: ImageVector, c: Color, title: String, sub: String, onClick: () -> Unit) =
    SettingRow(icon, c, title, sub, onClick = onClick) { Icon(Icons.Rounded.ChevronLeft, null, tint = TextLo) }

@Composable
private fun PInfo(icon: ImageVector, c: Color, title: String, sub: String) = SettingRow(icon, c, title, sub)

@Composable
private fun PToggle(icon: ImageVector, c: Color, title: String, sub: String, key: String, def: Boolean = false, rootOnly: Boolean = false, onChange: (Boolean) -> Unit) {
    val version by Prefs.version.collectAsState()
    val v = remember(version) { Prefs.pflag(key, def) }
    val enabled = if (rootOnly) Priv.isRoot else Priv.available
    SettingRow(icon, c, title, sub, onClick = { if (enabled) { Prefs.setPflag(key, !v); onChange(!v) } }) {
        Switch(v, { if (enabled) { Prefs.setPflag(key, it); onChange(it) } }, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = c, checkedThumbColor = Color.White))
    }
}

@Composable
private fun PChoice(title: String, sub: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var sel by remember { mutableIntStateOf(-1) }
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(title, color = TextHi); Text(sub, color = TextLo, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        Segmented(options.map { it.first }, sel, Modifier.fillMaxWidth()) { sel = it; onPick(options[it].second) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SysUids() {
    val version by Prefs.version.collectAsState()
    val set = remember(version) { Prefs.set(Prefs.K_SYS_UIDS) }
    val uids = listOf("0" to "Root", "1000" to "النظام", "1013" to "الوسائط", "1021" to "GPS", "1051" to "DNS النظام", "1073" to "مكدس الشبكة")
    Column(Modifier.padding(vertical = 6.dp)) {
        Text("حظر عمليات النظام (روت)", color = TextHi)
        Text("انتبه: حظر \"النظام\" أو \"DNS\" ممكن يقطع النت كله", color = Warn, style = MaterialTheme.typography.labelSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            uids.forEach { (u, n) ->
                FilterChip(u in set, { if (Priv.isRoot) Prefs.toggle(Prefs.K_SYS_UIDS, u, u !in set) }, label = { Text(n) }, enabled = Priv.isRoot,
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Danger.copy(alpha = 0.18f), selectedLabelColor = Danger))
            }
        }
    }
}

package com.dedgurd.app.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dedgurd.app.data.*
import com.dedgurd.app.vpn.FirewallVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ======================= التطبيقات =======================
@Composable
fun AppsScreen() {
    val ctx = LocalContext.current
    val version by Prefs.version.collectAsState()
    var apps by remember { mutableStateOf<List<AppItem>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var onlyBlocked by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { Apps.load(ctx) } }

    val wifi = remember(version) { Prefs.blockedWifi() }
    val data = remember(version) { Prefs.blockedData() }
    val screen = remember(version) { Prefs.blockedScreenOff() }

    val list = apps
    if (list == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val filtered = remember(list, query, showSystem, onlyBlocked, version) {
        list.filter { a ->
            (showSystem || !a.system) && a.hasInternet &&
                (query.isBlank() || a.label.contains(query, true) || a.pkg.contains(query, true)) &&
                (!onlyBlocked || a.pkg in wifi || a.pkg in data || a.pkg in screen)
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text("ابحث عن تطبيق…") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
        )
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(showSystem, { showSystem = !showSystem }, label = { Text("تطبيقات النظام") })
            FilterChip(onlyBlocked, { onlyBlocked = !onlyBlocked }, label = { Text("المحظورة فقط") })
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                Prefs.setBlockBoth(filtered.map { it.pkg }, true); FirewallVpnService.reload(ctx)
            }) { Text("حظر الكل") }
        }
        Text(
            "  📶 واي فاي   📱 بيانات   🌙 عند قفل الشاشة",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
        LazyColumn(Modifier.fillMaxSize()) {
            items(filtered, key = { it.pkg }) { a ->
                AppRow(a,
                    a.pkg in wifi, a.pkg in data, a.pkg in screen,
                    onWifi = { Prefs.setBlockWifi(a.pkg, it); FirewallVpnService.reload(ctx) },
                    onData = { Prefs.setBlockData(a.pkg, it); FirewallVpnService.reload(ctx) },
                    onScreen = { Prefs.setBlockScreenOff(a.pkg, it); FirewallVpnService.reload(ctx) })
            }
        }
    }
}

@Composable
private fun AppIcon(pkg: String, size: Int = 40) {
    val ctx = LocalContext.current
    val bmp = remember(pkg) {
        runCatching { Apps.icon(ctx, pkg)?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
    }
    if (bmp != null) Image(bmp, null, Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)))
    else Box(Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
}

@Composable
private fun AppRow(
    a: AppItem, w: Boolean, d: Boolean, s: Boolean,
    onWifi: (Boolean) -> Unit, onData: (Boolean) -> Unit, onScreen: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(a.pkg)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(a.pkg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        RuleToggle(w, Icons.Filled.Wifi, Icons.Filled.WifiOff, onWifi)
        RuleToggle(d, Icons.Filled.SignalCellularAlt, Icons.Filled.SignalCellularOff, onData)
        RuleToggle(s, Icons.Filled.Bedtime, Icons.Filled.Bedtime, onScreen, dim = true)
    }
}

@Composable
private fun RuleToggle(blocked: Boolean, onIcon: androidx.compose.ui.graphics.vector.ImageVector,
                       offIcon: androidx.compose.ui.graphics.vector.ImageVector,
                       onChange: (Boolean) -> Unit, dim: Boolean = false) {
    IconButton(onClick = { onChange(!blocked) }) {
        Icon(
            if (blocked) offIcon else onIcon, null,
            tint = when {
                blocked -> RedBlock
                dim -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                else -> Green
            }
        )
    }
}

// ======================= السجل =======================
@Composable
fun LogScreen() {
    val ctx = LocalContext.current
    val entries by ConnLog.entries.collectAsState()
    val queries by ConnLog.queryCount.collectAsState()
    val blocked by ConnLog.blockedCount.collectAsState()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<LogEntry?>(null) }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val shown = when (filter) {
        1 -> entries.filter { it.verdict != Verdict.ALLOWED }
        2 -> entries.filter { it.verdict == Verdict.ALLOWED }
        else -> entries
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("الطلبات", queries.toString(), MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
            Stat("المحظورة", blocked.toString(), RedBlock, Modifier.weight(1f))
            val pct = if (queries > 0) (blocked * 100 / queries) else 0
            Stat("النسبة", "$pct%", Amber, Modifier.weight(1f))
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            FilterChip(filter == 0, { filter = 0 }, label = { Text("الكل") })
            FilterChip(filter == 1, { filter = 1 }, label = { Text("المحظور") })
            FilterChip(filter == 2, { filter = 2 }, label = { Text("المسموح") })
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { ConnLog.clear() }) { Icon(Icons.Filled.DeleteSweep, null) }
        }
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("ماكو اتصالات بعد.\nشغّل الحماية وافتح أي تطبيق.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else LazyColumn(Modifier.fillMaxSize()) {
            items(shown) { e ->
                Row(
                    Modifier.fillMaxWidth().clickable { selected = e }.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val c = when (e.verdict) { Verdict.ALLOWED -> Green; Verdict.BLOCKED_AD -> Amber; Verdict.BLOCKED_APP -> RedBlock }
                    Box(Modifier.size(8.dp).clip(CircleShape).background(c))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.target, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium)
                        Text("${e.app} • ${e.detail}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(fmt.format(Date(e.time)), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    selected?.let { e ->
        val isDomain = e.target.any { it.isLetter() }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(e.target, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Text("التطبيق: ${e.app}\nالنوع: ${e.detail}\nالحالة: " + when (e.verdict) {
                    Verdict.ALLOWED -> "مسموح"; Verdict.BLOCKED_AD -> "محظور (إعلان/تتبع)"; Verdict.BLOCKED_APP -> "محظور (التطبيق)"
                })
            },
            confirmButton = {
                if (isDomain) TextButton(onClick = {
                    if (e.verdict == Verdict.BLOCKED_AD) Prefs.addAllowDomain(e.target) else Prefs.addCustomDomain(e.target)
                    Toast.makeText(ctx, "تم", Toast.LENGTH_SHORT).show(); selected = null
                }) { Text(if (e.verdict == Verdict.BLOCKED_AD) "اسمح بهذا النطاق" else "احظر هذا النطاق") }
            },
            dismissButton = {
                if (e.uid >= 0) TextButton(onClick = {
                    val pkgs = Apps.packagesForUid(ctx, e.uid).toList()
                    Prefs.setBlockBoth(pkgs, true); FirewallVpnService.reload(ctx)
                    Toast.makeText(ctx, "انحظر ${e.app}", Toast.LENGTH_SHORT).show(); selected = null
                }) { Text("احظر التطبيق") }
            }
        )
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Text(value, color = color, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ======================= البيانات =======================
@Composable
fun UsageScreen() {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Usage.hasPermission(ctx)) }
    var period by rememberSaveable { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<UsageRow>?>(null) }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_RESUME) granted = Usage.hasPermission(ctx) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    if (!granted) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.DataUsage, null, Modifier.size(64.dp), tint = Green)
            Spacer(Modifier.height(12.dp))
            Text("حتى نعرض استهلاك كل تطبيق نحتاج صلاحية «الوصول لبيانات الاستخدام».")
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("امنح الصلاحية") }
        }
        return
    }

    LaunchedEffect(period, granted) {
        rows = null
        rows = withContext(Dispatchers.IO) { runCatching { Usage.query(ctx, Usage.startOf(period)) }.getOrDefault(emptyList()) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("اليوم", "7 أيام", "هذا الشهر").forEachIndexed { i, t ->
                FilterChip(period == i, { period = i }, label = { Text(t) })
            }
        }
        val r = rows
        if (r == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
        val totW = r.sumOf { it.wifi }; val totM = r.sumOf { it.mobile }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("واي فاي", Usage.fmt(totW), MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
            Stat("بيانات الهاتف", Usage.fmt(totM), Amber, Modifier.weight(1f))
        }
        val max = (r.firstOrNull()?.total ?: 1L).coerceAtLeast(1L)
        LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
            items(r, key = { it.uid }) { u ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val pkg = Apps.packagesForUid(ctx, u.uid).firstOrNull()
                        if (pkg != null) AppIcon(pkg, 32) else Spacer(Modifier.size(32.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(u.app, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Usage.fmt(u.total), fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)) {
                        val fw = u.wifi.toFloat() / max; val fm = u.mobile.toFloat() / max
                        if (fw > 0f) Box(Modifier.fillMaxHeight().weight(fw).background(MaterialTheme.colorScheme.secondary))
                        if (fm > 0f) Box(Modifier.fillMaxHeight().weight(fm).background(Amber))
                        val rest = 1f - fw - fm
                        if (rest > 0.001f) Spacer(Modifier.weight(rest))
                    }
                    Text("📶 ${Usage.fmt(u.wifi)}   📱 ${Usage.fmt(u.mobile)}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ======================= الإعدادات =======================
@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by Prefs.version.collectAsState()
    val count by Blocklist.count.collectAsState()
    val updated by Blocklist.updated.collectAsState()
    var downloading by remember { mutableStateOf(false) }
    var dns by remember { mutableStateOf(Prefs.upstreamDns) }
    var newDomain by remember { mutableStateOf("") }
    val custom = remember(version) { Prefs.customDomains().sorted() }
    val allow = remember(version) { Prefs.allowDomains().sorted() }
    val mode = remember(version) { Prefs.mode }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item { Section("وضع الحماية") }
        item {
            ModeCard(mode == Mode.FILTER, "فلترة ذكية (مستحسن)",
                "حظر الإعلانات والتتبع + سجل بكل نطاق يتصل بيه كل تطبيق + حظر التطبيقات عن طريق DNS. ما يبطّئ النت.") {
                Prefs.mode = Mode.FILTER; FirewallVpnService.reload(ctx)
            }
            Spacer(Modifier.height(8.dp))
            ModeCard(mode == Mode.STRICT, "حظر صارم",
                "التطبيقات المحظورة تنقطع عنها كل الشبكة على مستوى IP، حتى لو تستخدم عناوين ثابتة أو DNS خاص. ما بيه حظر إعلانات.") {
                Prefs.mode = Mode.STRICT; FirewallVpnService.reload(ctx)
            }
        }

        item { Section("حظر الإعلانات") }
        item {
            SwitchRow("حظر الإعلانات والتتبع", Prefs.adBlock) { Prefs.adBlock = it }
            Text("$count نطاق محظور" + if (updated > 0) " • آخر تحديث ${SimpleDateFormat("yyyy/MM/dd", Locale.US).format(Date(updated))}" else "",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Button(enabled = !downloading, onClick = {
                downloading = true
                scope.launch {
                    val r = runCatching { Blocklist.download() }
                    downloading = false
                    Toast.makeText(ctx, r.fold({ "تم تحميل $it نطاق" }, { "فشل: ${it.message}" }), Toast.LENGTH_LONG).show()
                }
            }) {
                if (downloading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text("تحديث قائمة الحظر")
            }
        }

        item { Section("نطاقات مخصصة") }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newDomain, { newDomain = it }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("example.com") },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                IconButton(onClick = { Prefs.addCustomDomain(newDomain); newDomain = "" }) { Icon(Icons.Filled.Block, null, tint = RedBlock) }
                IconButton(onClick = { Prefs.addAllowDomain(newDomain); newDomain = "" }) { Icon(Icons.Filled.CheckCircle, null, tint = Green) }
            }
        }
        items(custom) { d -> DomainRow(d, RedBlock) { Prefs.removeCustomDomain(d) } }
        items(allow) { d -> DomainRow(d, Green) { Prefs.removeAllowDomain(d) } }

        item { Section("DNS") }
        item {
            OutlinedTextField(dns, { dns = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("خادم DNS (فلترة ذكية)") },
                supportingText = { Text("مثلاً 1.1.1.1 أو 9.9.9.9 أو 94.140.14.14 (AdGuard)") })
            TextButton(onClick = { Prefs.upstreamDns = dns; Toast.makeText(ctx, "انحفظ", Toast.LENGTH_SHORT).show() }) { Text("حفظ") }
            Text("ملاحظة: إذا مفعّل «DNS الخاص» بإعدادات الهاتف على وضع يدوي (Private DNS)، خليه «تلقائي» أو «مطفأ» حتى تشتغل الفلترة.",
                style = MaterialTheme.typography.labelSmall, color = Amber)
        }

        item { Section("عام") }
        item {
            SwitchRow("تشغيل تلقائي بعد إعادة التشغيل", Prefs.startOnBoot) { Prefs.startOnBoot = it }
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, Modifier.fillMaxWidth()) { Text("فعّل «VPN دائم التشغيل» من إعدادات النظام") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/wwgtr/DeDGURD"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, Modifier.fillMaxWidth()) { Text("GitHub — wwgtr/DeDGURD") }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable private fun Section(t: String) {
    Text(t, color = Green, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

@Composable private fun SwitchRow(t: String, v: Boolean, on: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t, Modifier.weight(1f)); Switch(v, on)
    }
}

@Composable private fun ModeCard(sel: Boolean, title: String, desc: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (sel) Green.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(sel, onClick)
            Column {
                Text(title, fontWeight = FontWeight.Bold)
                Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable private fun DomainRow(d: String, c: Color, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(c)); Spacer(Modifier.width(8.dp))
        Text(d, Modifier.weight(1f)); IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, null) }
    }
}

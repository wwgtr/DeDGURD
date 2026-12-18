package com.dedgurd.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dedgurd.app.data.Blocklist
import com.dedgurd.app.data.Geo
import com.dedgurd.app.data.History
import com.dedgurd.app.data.Lists
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.vpn.Mitm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** مستوى قائمة الإعلانات مع التحديث. */
@Composable
fun BlocklistPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by Prefs.version.collectAsState()
    val level = remember(version) { Prefs.blockLevel }
    val count by Blocklist.count.collectAsState()
    val updated by Blocklist.updated.collectAsState()
    var busy by remember { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth()) {
        Blocklist.levels.forEachIndexed { i, l ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { Prefs.blockLevel = i }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(level == i, { Prefs.blockLevel = i })
                Column(Modifier.weight(1f)) {
                    Text(l.name, color = TextHi, fontWeight = FontWeight.SemiBold)
                    Text(l.desc, color = TextLo, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("$count نطاق محظور" + if (updated > 0) "  •  آخر تحديث ${Fmt.full(updated)}" else "", color = TextLo, style = MaterialTheme.typography.labelSmall)
        Text("تتحدث تلقائياً كل أسبوع.", color = TextLo, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(8.dp))
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                val r = runCatching { Blocklist.download() }
                busy = false
                toast(ctx, r.fold({ "تم: $it نطاق" }, { "فشل التحميل: ${it.message}" }))
            }
        }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Bg) else Text("طبّق المستوى وحمّل القائمة")
        }
    }
}

/** الحماية من التهديدات والحظر التلقائي. */
@Composable
fun ThreatPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by Prefs.version.collectAsState()
    val info by Lists.info.collectAsState()
    val threats = remember(version) { Prefs.blockThreats }
    val tor = remember(version) { Prefs.blockTor }
    val auto = remember(version) { Prefs.autoBlockSuspicious }
    val hidden = remember(version) { Prefs.blockHiddenName }
    val leaks = remember(version) { Prefs.detectLeaks }
    var busy by remember { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth()) {
        SwitchRowIcon(Icons.Rounded.Report, Danger, "حظر التهديدات المعروفة", "خوادم برمجيات خبيثة وتحكم عن بعد وتصيّد (HaGeZi TIF و abuse.ch)", threats) { Prefs.blockThreats = it }
        if (info.isNotEmpty()) Text(info, color = TextLo, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 46.dp))
        HorizontalDivider(color = Line)
        SwitchRowIcon(Icons.Rounded.FlashOn, Color(0xFFFF5FA2), "حظر تلقائي للسلوك المشبوه", "يقطع فوراً النبض الدوري والنطاقات العشوائية وأنفاق DNS والبروتوكول المموّه", auto) { Prefs.autoBlockSuspicious = it }
        HorizontalDivider(color = Line)
        SwitchRowIcon(Icons.Rounded.VisibilityOff, Violet, "حظر الاتصالات اللي تخفي اسمها", "TLS بدون اسم موقع أو باسم مشفر (ECH). قوي، ممكن يأثر على بعض المتصفحات", hidden) { Prefs.blockHiddenName = it }
        HorizontalDivider(color = Line)
        SwitchRowIcon(Icons.Rounded.DeviceHub, Warn, "حظر شبكة Tor", "يمنع أي تطبيق يتصل بعقد Tor حتى يخفي وجهته", tor) { Prefs.blockTor = it }
        HorizontalDivider(color = Line)
        SwitchRowIcon(Icons.Rounded.Contacts, Cyan, "كشف تسريب البيانات الشخصية", "بريد، هاتف، موقع، كلمات سر، IMEI بالاتصالات المكشوفة والمفكوكة", leaks) { Prefs.detectLeaks = it }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(enabled = !busy, onClick = {
            busy = true
            scope.launch { val r = runCatching { Lists.update() }; busy = false; toast(ctx, r.fold({ "تم تحديث $it تهديد" }, { "فشل: ${it.message}" })) }
        }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("حدّث قوائم التهديدات الآن")
        }
    }
}

@Composable
fun SwitchRowIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, c: Color, t: String, sub: String?, v: Boolean, on: (Boolean) -> Unit) =
    SettingRow(icon, c, t, sub, onClick = { on(!v) }) {
        Switch(v, on, colors = SwitchDefaults.colors(checkedTrackColor = c, checkedThumbColor = Color.White))
    }

/** حظر الدول والشبكات للكل. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GeoBlockPanel() {
    val version by Prefs.version.collectAsState()
    val blocked = remember(version) { Prefs.set(Prefs.K_CC).sorted() }
    val asns = remember(version) { Prefs.set(Prefs.K_ASN).sorted() }
    val seen by produceState(emptyList<History.Group>()) { value = withContext(Dispatchers.IO) { History.countries(30) } }
    var code by remember { mutableStateOf("") }
    Panel(Modifier.fillMaxWidth()) {
        Text("اضغط على دولة حتى تحظرها لكل التطبيقات. ينحظر حتى الاتصال المباشر بعنوان IP.", color = TextLo, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        val all = (blocked + seen.map { it.key }).distinct()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            all.forEach { cc ->
                val on = cc in blocked
                FilterChip(on, { Prefs.toggle(Prefs.K_CC, cc, !on) }, label = { Text(Geo.countryName(cc) + " " + cc) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Danger.copy(alpha = 0.18f), selectedLabelColor = Danger))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(code, { code = it.uppercase().take(10) }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("رمز دولة (CN) أو رقم شبكة (13414)") }, shape = RoundedCornerShape(14.dp))
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                val c = code.trim().removePrefix("AS")
                if (c.length == 2 && c.all { it.isLetter() }) Prefs.toggle(Prefs.K_CC, c, true)
                else if (c.isNotEmpty() && c.all { it.isDigit() }) Prefs.toggle(Prefs.K_ASN, c, true)
                code = ""
            }, colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White), shape = RoundedCornerShape(12.dp)) { Text("احظر") }
        }
        asns.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("شبكة AS$a", color = TextHi, modifier = Modifier.weight(1f))
                IconButton(onClick = { Prefs.toggle(Prefs.K_ASN, a, false) }) { Icon(Icons.Rounded.Close, null, tint = TextLo) }
            }
        }
    }
}

/** فحص HTTPS: الشهادة وحالتها. */
@Composable
fun MitmPanel() {
    val ctx = LocalContext.current
    val version by Prefs.version.collectAsState()
    val enabled = remember(version) { Prefs.mitmEnabled }
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { Mitm.refreshInstalled(); tick++ } }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val hasCa = remember(tick, version) { Mitm.ca != null }
    val installed = remember(tick, version) { Mitm.installedCache }
    var confirmDelete by remember { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth()) {
        SwitchRowIcon(Icons.Rounded.LockOpen, Warn, "فحص HTTPS", "يفك تشفير اتصالات التطبيقات اللي تختارها حتى تشوف كل طلب بالتفصيل", enabled) { Prefs.mitmEnabled = it }
        Spacer(Modifier.height(6.dp))
        val st = when { !hasCa -> "ما تولدت شهادة بعد" to TextLo; !installed -> "الشهادة جاهزة بس مو منصّبة" to Warn; else -> "الشهادة منصّبة وجاهزة" to Mint }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(st.second)); Spacer(Modifier.width(8.dp))
            Text(st.first, color = st.second, fontWeight = FontWeight.SemiBold)
        }
        if (hasCa) Text("البصمة: " + Mitm.fingerprint(), color = TextLo, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(10.dp))
        Text("شلون تنصبها (مرة وحدة):", color = TextHi, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
        Text("١. اضغط \"احفظ الشهادة\" (تنحفظ بالتنزيلات)\n٢. اضغط \"افتح الإعدادات\" ← التشفير وبيانات الاعتماد ← تثبيت شهادة ← شهادة CA\n٣. اختار ملف DeDGURD-CA.crt من مجلد DeDGURD\n٤. ارجع هنا وفعّل الفحص لكل تطبيق من صفحته",
            color = TextLo, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val r = runCatching { Mitm.exportToDownloads(ctx) }
                tick++
                toast(ctx, r.fold({ "انحفظت: $it" }, { "فشل: ${it.message}" }))
            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("احفظ الشهادة") }
            OutlinedButton(onClick = {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("افتح الإعدادات") }
        }
        Spacer(Modifier.height(10.dp))
        Text("الأمان: مفتاح الشهادة يتولد داخل شريحة الأمان بجهازك وما يطلع منها، فمحد غيرك يگدر يستخدمه. الاتصال بالمواقع يتحقق من شهاداتها بشكل كامل.\nالحدود: أغلب التطبيقات الحديثة ما تثق بالشهادات المضافة، وهذي تمر تلقائياً بدون فحص (تنعلم \"يرفض الفحص\"). المتصفحات مثل Chrome تقبلها.",
            color = TextLo, style = MaterialTheme.typography.labelSmall)
        if (hasCa) TextButton(onClick = { confirmDelete = true }) { Text("احذف الشهادة نهائياً", color = Danger) }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false }, containerColor = Surface1, shape = RoundedCornerShape(24.dp),
        title = { Text("حذف شهادة الفحص؟", color = TextHi) },
        text = { Text("المفتاح ينمسح من شريحة الأمان. احذف الشهادة كمان من إعدادات النظام (بيانات الاعتماد الموثوقة ← المستخدم).", color = TextLo) },
        confirmButton = { Button(onClick = { Mitm.reset(); Prefs.mitmEnabled = false; confirmDelete = false; tick++ },
            colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White)) { Text("احذف") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("إلغاء") } }
    )
}

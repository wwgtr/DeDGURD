package com.dedgurd.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.Blocklist
import com.dedgurd.app.data.Prefs
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val version by Prefs.version.collectAsState()
    val count by Blocklist.count.collectAsState()
    val updated by Blocklist.updated.collectAsState()
    var downloading by remember { mutableStateOf(false) }
    var dns by remember { mutableStateOf(Prefs.upstreamDns) }
    var input by remember { mutableStateOf("") }
    val custom = remember(version) { Prefs.set(Prefs.K_DOMAINS).sorted() }
    val allow = remember(version) { Prefs.set(Prefs.K_ALLOW_DOMAINS).sorted() }
    val ips = remember(version) { Prefs.set(Prefs.K_IPS).sorted() }

    val adBlock = remember(version) { Prefs.adBlock }
    val blockDoh = remember(version) { Prefs.blockDoh }
    val blockQuic = remember(version) { Prefs.blockQuic }
    val blockIpv6 = remember(version) { Prefs.blockIpv6 }
    val notifyNew = remember(version) { Prefs.notifyNew }
    val notifyHidden = remember(version) { Prefs.notifyHidden }
    val startOnBoot = remember(version) { Prefs.startOnBoot }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            SectionTitle("قوة الحظر")
            Panel(Modifier.fillMaxWidth()) {
                SettingSwitch("حظر الإعلانات والتتبع", "مع كشف CNAME المخفي (نطاق بريء يحوّل على متتبع)", adBlock) { Prefs.adBlock = it }
                HorizontalDivider(color = Line)
                SettingSwitch("منع تجاوز DNS", "يحظر DoH و DoT وخوادم DNS المعروفة، فما يگدر تطبيق يلف على الفلترة", blockDoh) { Prefs.blockDoh = it }
                HorizontalDivider(color = Line)
                SettingSwitch("حظر QUIC", "يجبر التطبيقات تستخدم TCP حتى نشوف اسم كل موقع (SNI). التصفح يبقى طبيعي", blockQuic) { Prefs.blockQuic = it }
                HorizontalDivider(color = Line)
                SettingSwitch("حظر IPv6", "يمنع أي تسرب عبر IPv6 ويجبر كل شي على IPv4", blockIpv6) { Prefs.blockIpv6 = it }
            }
        }
        item {
            SectionTitle("التنبيهات")
            Panel(Modifier.fillMaxWidth()) {
                SettingSwitch("تطبيق يتصل لأول مرة", "تنبيه مع زر حظر وسماح مباشر", notifyNew) { Prefs.notifyNew = it }
                HorizontalDivider(color = Line)
                SettingSwitch("الاتصالات الخفية", "تنبيه لما تطبيق يتصل بالخلفية أو والشاشة مقفولة (مرة كل 10 دقايق لكل تطبيق)", notifyHidden) { Prefs.notifyHidden = it }
            }
        }
        item {
            SectionTitle("قائمة الإعلانات")
            Panel(Modifier.fillMaxWidth()) {
                Text("$count نطاق" + if (updated > 0) "  •  آخر تحديث ${Fmt.full(updated)}" else "  •  القائمة الأساسية فقط",
                    color = TextLo, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Button(enabled = !downloading, onClick = {
                    downloading = true
                    scope.launch {
                        val r = runCatching { Blocklist.download() }
                        downloading = false
                        Toast.makeText(ctx, r.fold({ "تم تحميل $it نطاق" }, { "فشل التحميل: ${it.message}" }), Toast.LENGTH_LONG).show()
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    if (downloading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.Black)
                    else Text("تحديث القائمة الآن")
                }
            }
        }
        item {
            SectionTitle("قواعد يدوية")
            Panel(Modifier.fillMaxWidth()) {
                OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("نطاق مثل ads.example.com أو IP") },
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
                        modifier = Modifier.weight(1f)) { Text("احظر") }
                    OutlinedButton(onClick = { if (input.isNotBlank()) { Prefs.allowDomain(input); input = "" } },
                        modifier = Modifier.weight(1f)) { Text("اسمح دائماً") }
                }
            }
        }
        items(custom) { d -> RuleRow(d, Danger, "نطاق محظور") { Prefs.toggle(Prefs.K_DOMAINS, d, false) } }
        items(ips) { d -> RuleRow(d, Danger, "IP محظور") { Prefs.toggle(Prefs.K_IPS, d, false) } }
        items(allow) { d -> RuleRow(d, Mint, "مسموح دائماً") { Prefs.toggle(Prefs.K_ALLOW_DOMAINS, d, false) } }
        item {
            SectionTitle("DNS")
            Panel(Modifier.fillMaxWidth()) {
                OutlinedTextField(dns, { dns = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("خوادم DNS") }, shape = RoundedCornerShape(14.dp),
                    supportingText = { Text("افصل بينهم بفاصلة. مثلاً 1.1.1.1, 9.9.9.9 أو 94.140.14.14 (AdGuard)") })
                TextButton(onClick = { Prefs.upstreamDns = dns; Toast.makeText(ctx, "انحفظ", Toast.LENGTH_SHORT).show() }) { Text("حفظ") }
                Text("كل استعلامات DNS بالجهاز، حتى اللي التطبيقات توجهها لخادم ثاني، تنحول إجبارياً على هذي الخوادم وتنفلتر.",
                    color = TextLo, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                Text("إذا مفعّل \"DNS الخاص\" بإعدادات الهاتف على اسم خادم يدوي، خليه \"تلقائي\" أو \"مطفأ\".",
                    color = Warn, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            SectionTitle("عام")
            Panel(Modifier.fillMaxWidth()) {
                SettingSwitch("تشغيل تلقائي مع الجهاز", null, startOnBoot) { Prefs.startOnBoot = it }
                HorizontalDivider(color = Line)
                Text("للحماية القصوى فعّل من إعدادات النظام: \"VPN دائم التشغيل\" و\"حظر الاتصالات بدون VPN\". هيچ حتى لو انطفى التطبيق ما يطلع ولا اتصال.",
                    color = TextLo, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }, modifier = Modifier.fillMaxWidth()) { Text("افتح إعدادات VPN بالنظام") }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/wwgtr/DeDGURD"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }, modifier = Modifier.fillMaxWidth()) { Text("المشروع على GitHub") }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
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

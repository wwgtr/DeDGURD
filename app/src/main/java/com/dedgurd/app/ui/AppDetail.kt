package com.dedgurd.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.ConnView
import com.dedgurd.app.data.Prefs

@Composable
fun AppDetail(uid: Int, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val version by Prefs.version.collectAsState()
    val entries by ConnLog.entries.collectAsState()
    val stats by ConnLog.apps.collectAsState()
    val pkgs = remember(uid) { Apps.packagesForUid(ctx, uid).toList() }
    val name = remember(uid) { Apps.labelForUid(ctx, uid) }
    val st = stats.firstOrNull { it.uid == uid }
    val mine = remember(entries, uid) { entries.filter { it.uid == uid }.take(300) }
    var selected by remember { mutableStateOf<ConnView?>(null) }

    val w = remember(version) { pkgs.any { Prefs.has(Prefs.K_WIFI, it) } }
    val d = remember(version) { pkgs.any { Prefs.has(Prefs.K_DATA, it) } }
    val s = remember(version) { pkgs.any { Prefs.has(Prefs.K_SCREEN, it) } }
    val allowed = remember(version) { pkgs.any { Prefs.has(Prefs.K_LOCK_ALLOW, it) } }
    val lock = remember(version) { Prefs.lockdown }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowForward, null, tint = TextHi) }
                Text("تفاصيل التطبيق", color = TextHi, style = MaterialTheme.typography.titleMedium)
            }
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkgs.firstOrNull(), 58.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = TextHi, style = MaterialTheme.typography.titleLarge, maxLines = 2)
                    Text(pkgs.joinToString("\n").ifEmpty { "UID $uid" }, color = TextLo, style = MaterialTheme.typography.labelSmall)
                    Text("UID $uid", color = TextLo, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (pkgs.isNotEmpty()) item {
            Panel(Modifier.fillMaxWidth()) {
                if (lock) {
                    SettingSwitch("مسموح بوضع الإغلاق", null, allowed) { on -> Prefs.edit(Prefs.K_LOCK_ALLOW, pkgs, on) }
                } else {
                    SettingSwitch("حظر على الواي فاي", null, w, danger = true) { on -> Prefs.edit(Prefs.K_WIFI, pkgs, on) }
                    HorizontalDivider(color = Line)
                    SettingSwitch("حظر على البيانات", null, d, danger = true) { on -> Prefs.edit(Prefs.K_DATA, pkgs, on) }
                    HorizontalDivider(color = Line)
                    SettingSwitch("حظر عند قفل الشاشة", "يمنع التطبيق يتصل وإنت مو شايفه", s, danger = true) { on -> Prefs.edit(Prefs.K_SCREEN, pkgs, on) }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { Prefs.blockApp(pkgs, true) },
                        colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                        modifier = Modifier.weight(1f)) { Text("فصل كامل") }
                    OutlinedButton(onClick = { Prefs.blockApp(pkgs, false) }, modifier = Modifier.weight(1f)) { Text("سماح كامل") }
                }
                TextButton(onClick = {
                    runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkgs.first()))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }) { Text("إعدادات التطبيق بالنظام") }
            }
        }
        item {
            SectionTitle("خلال هذه الجلسة")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("اتصال", (st?.conns ?: 0).toString(), Cyan, Icons.Rounded.SwapVert, Modifier.weight(1f))
                StatTile("محظور", (st?.blocked ?: 0).toString(), Danger, Icons.Rounded.Block, Modifier.weight(1f))
                StatTile("خفي", (st?.hidden ?: 0).toString(), Violet, Icons.Rounded.VisibilityOff, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("رفع", Fmt.bytes(st?.up ?: 0), Warn, Icons.Rounded.ArrowUpward, Modifier.weight(1f))
                StatTile("تنزيل", Fmt.bytes(st?.down ?: 0), Mint, Icons.Rounded.ArrowDownward, Modifier.weight(1f))
            }
        }
        val doms = st?.domains.orEmpty()
        if (doms.isNotEmpty()) {
            item { SectionTitle("النطاقات اللي اتصل بيها (${doms.size})") }
            items(doms.take(60)) { dm ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Public, null, tint = TextLo, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(dm, color = TextHi, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = {
                        Prefs.blockDomain(dm); Toast.makeText(ctx, "انحظر $dm", Toast.LENGTH_SHORT).show()
                    }) { Text("احظر", color = Danger) }
                }
            }
        }
        if (mine.isNotEmpty()) {
            item { SectionTitle("آخر الاتصالات") }
            items(mine, key = { it.id }) { c -> ConnRow(c, showApp = false) { selected = c } }
        } else item {
            Text("ما سجلنا أي اتصال لهذا التطبيق بهذه الجلسة.", color = TextLo,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 16.dp))
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    selected?.let { c -> ConnSheet(c, onDismiss = { selected = null }, openApp = null) }
}

package com.dedgurd.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
fun ConnScreen(openApp: (Int) -> Unit) {
    val entries by ConnLog.entries.collectAsState()
    val totals by ConnLog.totals.collectAsState()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<ConnView?>(null) }

    val shown = remember(entries, filter, query) {
        entries.filter { c ->
            when (filter) {
                1 -> c.active
                2 -> c.blocked
                3 -> c.hidden
                4 -> c.proto != "DNS"
                5 -> c.proto == "DNS"
                else -> true
            } && (query.isBlank() || c.app.contains(query, true) || (c.domain?.contains(query, true) == true) ||
                c.ip.contains(query))
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.weight(1f),
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextLo) },
                placeholder = { Text("تطبيق، نطاق، أو IP") }, shape = RoundedCornerShape(16.dp))
            IconButton(onClick = { ConnLog.clear() }) { Icon(Icons.Rounded.DeleteSweep, null, tint = TextLo) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chips = listOf("الكل ${totals.total}", "نشطة ${totals.active}", "محظورة ${totals.blocked}",
                "خفية ${totals.hidden}", "اتصالات", "DNS ${totals.dns}")
            chips.forEachIndexed { i, t -> FilterChip(filter == i, { filter = i }, label = { Text(t) }) }
        }
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("ماكو اتصالات هنا بعد.\nشغّل الحماية واستخدم أي تطبيق.", color = TextLo)
            }
        } else LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.id }) { c -> ConnRow(c, showApp = true) { selected = c } }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    selected?.let { c ->
        val fresh = entries.firstOrNull { it.id == c.id } ?: c
        ConnSheet(fresh, onDismiss = { selected = null }, openApp = { selected = null; openApp(it) })
    }
}

fun statusColor(c: ConnView): Color = when {
    c.blocked -> if (c.reason?.startsWith("إعلانات") == true || c.reason?.contains("CNAME") == true) Warn else Danger
    c.hidden -> Violet
    c.active -> Mint
    else -> TextLo
}

@Composable
fun ConnRow(c: ConnView, showApp: Boolean, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val col = statusColor(c)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).height(38.dp).clip(RoundedCornerShape(2.dp)).background(col))
        Spacer(Modifier.width(10.dp))
        if (showApp) {
            AppIcon(Apps.packagesForUid(ctx, c.uid).firstOrNull(), 32.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(c.target, color = TextHi, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val sub = buildString {
                    if (showApp) append(c.app).append("  •  ")
                    append(c.proto)
                    if (c.proto != "DNS") append(":").append(c.port)
                    if (c.up + c.down > 0 && c.proto != "DNS") append("  •  ").append(Fmt.bytes(c.up + c.down))
                    if (c.count > 1) append("  •  ×").append(c.count)
                }
                Text(sub, color = TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
        }
        Spacer(Modifier.width(6.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.time(c.start), color = TextLo, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(2.dp))
            when {
                c.blocked -> Tag("محظور", col)
                c.hidden -> Tag(if (c.screenOff) "شاشة مقفولة" else "خفي", Violet)
                c.active -> Tag("نشط", Mint)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnSheet(c: ConnView, onDismiss: () -> Unit, openApp: ((Int) -> Unit)?) {
    val ctx = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Surface1) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(Apps.packagesForUid(ctx, c.uid).firstOrNull(), 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.app, color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(c.target, color = TextLo, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    c.blocked -> Tag("محظور", statusColor(c))
                    c.active -> Tag("نشط الآن", Mint)
                    else -> Tag("منتهي", TextLo)
                }
                if (c.hidden) Tag(if (c.screenOff) "والشاشة مقفولة" else "بالخلفية", Violet)
                if (c.domainSource.isNotEmpty()) Tag("الاسم من ${c.domainSource}", Cyan)
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = Line)
            Spacer(Modifier.height(6.dp))
            c.reason?.let { KV("سبب الحظر", it) }
            KV("النطاق", c.domain ?: "غير معروف")
            KV("العنوان", if (c.proto == "DNS") "${c.ip} (خادم DNS)" else c.ip)
            KV("المنفذ", if (c.proto == "DNS") "53" else "${c.port}  ${portName(c.port)}")
            KV("البروتوكول", c.proto)
            c.extra?.let { KV(if (c.proto == "DNS") "الاستعلام والرد" else "تفاصيل", it) }
            KV("البداية", Fmt.full(c.start))
            KV("المدة", if (c.end > 0) Fmt.duration(c.end - c.start) else if (c.blocked) "انرفض فوراً" else "مستمر")
            if (c.up + c.down > 0) KV("البيانات", "رفع ${Fmt.bytes(c.up)}  •  تنزيل ${Fmt.bytes(c.down)}")
            if (c.count > 1) KV("التكرار", "${c.count} مرة")
            KV("بالواجهة وقتها", c.foreground ?: if (c.screenOff) "الشاشة مقفولة" else "غير معروف")
            KV("UID", c.uid.toString())
            c.note?.let { KV("ملاحظة", it) }
            Spacer(Modifier.height(14.dp))

            val dom = c.domain
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (dom != null) {
                    val r = c.reason.orEmpty()
                    val byDomain = c.blocked && (r.startsWith("إعلانات") || r.contains("CNAME") || r.contains("DoH") || r.contains("نطاق"))
                    if (byDomain)
                        OutlinedButton(onClick = { Prefs.allowDomain(dom); toast(ctx, "تم السماح لـ $dom"); onDismiss() },
                            modifier = Modifier.weight(1f)) { Text("اسمح للنطاق") }
                    else
                        Button(onClick = { Prefs.blockDomain(dom); toast(ctx, "انحظر $dom"); onDismiss() },
                            colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                            modifier = Modifier.weight(1f)) { Text("احظر النطاق") }
                }
                if (c.proto != "DNS") OutlinedButton(onClick = {
                    Prefs.toggle(Prefs.K_IPS, c.ip, true); toast(ctx, "انحظر ${c.ip}"); onDismiss()
                }, modifier = Modifier.weight(1f)) { Text("احظر الـ IP") }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val pkgs = Apps.packagesForUid(ctx, c.uid).toList()
                if (pkgs.isNotEmpty()) Button(onClick = {
                    Prefs.blockApp(pkgs, true); toast(ctx, "انفصل ${c.app} عن الإنترنت"); onDismiss()
                }, colors = ButtonDefaults.buttonColors(containerColor = Danger.copy(alpha = 0.18f), contentColor = Danger),
                    modifier = Modifier.weight(1f)) { Text("افصل التطبيق") }
                if (openApp != null && c.uid >= 0) OutlinedButton(onClick = { openApp(c.uid) }, modifier = Modifier.weight(1f)) {
                    Text("كل اتصالاته")
                }
            }
            TextButton(onClick = {
                val txt = buildString {
                    appendLine("${c.app} (UID ${c.uid})")
                    appendLine("${c.proto} ${c.domain ?: ""} ${c.ip}:${c.port}")
                    appendLine(Fmt.full(c.start))
                    c.reason?.let { appendLine("محظور: $it") }
                    c.extra?.let { appendLine(it) }
                }
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("DeDGURD", txt))
                toast(ctx, "انسخ")
            }) { Icon(Icons.Rounded.ContentCopy, null); Spacer(Modifier.width(6.dp)); Text("نسخ التفاصيل") }
        }
    }
}

private fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

fun portName(p: Int) = when (p) {
    443 -> "(HTTPS)"; 80 -> "(HTTP)"; 53 -> "(DNS)"; 853 -> "(DNS over TLS)"; 123 -> "(وقت NTP)"
    5228, 5229, 5230 -> "(إشعارات Google)"; 3478, 3479 -> "(STUN مكالمات)"; 5222, 5223 -> "(دردشة XMPP)"
    1935 -> "(بث RTMP)"; 8080, 8443 -> "(ويب بديل)"; 993 -> "(بريد IMAP)"; 587, 465 -> "(إرسال بريد)"
    19302 -> "(مكالمات Google)"; 4244, 5242 -> "(واتساب)"; else -> ""
}

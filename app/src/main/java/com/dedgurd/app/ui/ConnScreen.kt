package com.dedgurd.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.ConnView
import com.dedgurd.app.data.Geo
import com.dedgurd.app.data.Prefs

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ConnScreen(openApp: (Int) -> Unit) {
    val ctx = LocalContext.current
    val entries by ConnLog.entries.collectAsState()
    val totals by ConnLog.totals.collectAsState()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<ConnView?>(null) }

    val shown = remember(entries, filter, query) {
        entries.filter { c ->
            when (filter) {
                1 -> c.active; 2 -> c.blocked; 3 -> c.hidden; 4 -> c.suspicious; 5 -> c.tracker; 6 -> c.plain
                7 -> c.proto == "DNS"; else -> true
            } && (query.isBlank() || c.app.contains(query, true) || (c.domain?.contains(query, true) == true) ||
                c.ip.contains(query) || (c.company?.contains(query, true) == true) || (c.org?.contains(query, true) == true))
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("الاتصالات", color = TextHi, style = MaterialTheme.typography.titleLarge)
                Text("${totals.total} اتصال  •  ${totals.active} نشط الآن", color = TextLo, style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = { ConnLog.clear() }) { Icon(Icons.Rounded.DeleteSweep, null, tint = TextLo) }
        }
        OutlinedTextField(query, { query = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextLo) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, null) } },
            placeholder = { Text("تطبيق، نطاق، IP، أو شركة") }, shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Line, unfocusedContainerColor = Surface1, focusedContainerColor = Surface1))
        Segmented(listOf("حسب الوقت", "حسب التطبيق", "حسب الوجهة"), mode, Modifier.padding(horizontal = 14.dp).fillMaxWidth()) { mode = it }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val chips = listOf("الكل" to TextHi, "نشطة" to Mint, "محظورة" to Danger, "خفية" to Violet,
                "مشبوهة" to Color(0xFFFF5FA2), "متتبعات" to Warn, "غير مشفرة" to Color(0xFFFF8A3D), "DNS" to Cyan)
            chips.forEachIndexed { i, (t, c) ->
                FilterChip(filter == i, { filter = i }, label = { Text(t) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.copy(alpha = 0.16f), selectedLabelColor = c),
                    border = FilterChipDefaults.filterChipBorder(true, filter == i, borderColor = Line, selectedBorderColor = c.copy(alpha = 0.5f)))
            }
        }

        if (shown.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                IconCircle(Icons.Rounded.SwapVert, TextLo, 56.dp)
                Spacer(Modifier.height(12.dp))
                Text("ماكو اتصالات هنا بعد", color = TextHi)
                Text("شغّل الحماية واستخدم أي تطبيق", color = TextLo, style = MaterialTheme.typography.bodySmall)
            }
            return
        }
        when (mode) {
            1 -> {
                val groups = remember(shown) { shown.groupBy { it.uid }.entries.sortedByDescending { it.value.first().start } }
                LazyColumn(Modifier.fillMaxSize()) {
                    groups.forEach { (uid, list) ->
                        stickyHeader(key = "h$uid") {
                            Row(Modifier.fillMaxWidth().background(Bg).clickable { if (uid >= 0) openApp(uid) }
                                .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(Apps.packagesForUid(ctx, uid).firstOrNull(), 28.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(list.first().app, color = TextHi, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                                Tag("${list.size}", Cyan)
                                val b = list.count { it.blocked }
                                if (b > 0) { Spacer(Modifier.width(4.dp)); Tag("$b محظور", Danger) }
                            }
                        }
                        items(list.take(50), key = { it.id }) { c -> ConnRow(c, showApp = false) { selected = c } }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
            2 -> {
                val dests = remember(shown) {
                    shown.groupBy { it.target }.map { (k, v) -> k to v }.sortedByDescending { it.second.size }
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(dests, key = { it.first }) { (target, list) ->
                        val f = list.first()
                        Row(Modifier.fillMaxWidth().clickable { query = target; mode = 0 }
                            .padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconCircle(if (f.tracker) Icons.Rounded.TrackChanges else Icons.Rounded.Public,
                                if (list.any { it.blocked }) Danger else if (f.tracker) Warn else Cyan)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(target, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val apps = list.map { it.app }.distinct()
                                Text(listOfNotNull(f.company ?: f.org, "${apps.size} تطبيق: " + apps.take(3).joinToString("، ")).joinToString("  •  "),
                                    color = TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            CountryBadge(f.cc)
                            Spacer(Modifier.width(6.dp))
                            Tag("${list.size}", Cyan)
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { c -> ConnRow(c, showApp = true) { selected = c } }
                item { Spacer(Modifier.height(16.dp)) }
            }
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
        Box(Modifier.width(3.dp).height(40.dp).clip(RoundedCornerShape(2.dp)).background(col))
        Spacer(Modifier.width(10.dp))
        if (showApp) {
            AppIcon(Apps.packagesForUid(ctx, c.uid).firstOrNull(), 34.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.target, color = TextHi, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (c.cc != null) { Spacer(Modifier.width(5.dp)); CountryBadge(c.cc) }
            }
            Text(buildString {
                if (showApp) append(c.app).append("  •  ")
                append(c.company ?: c.org ?: c.proto)
                if (c.proto != "DNS") append("  •  ").append(c.proto).append(":").append(c.port)
                if (c.up + c.down > 0 && c.proto != "DNS") append("  •  ").append(Fmt.bytes(c.up + c.down))
                if (c.count > 1) append("  •  ×").append(c.count)
            }, color = TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.time(c.start), color = TextLo, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(3.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (c.suspicious) Tag("مشبوه", Color(0xFFFF5FA2))
                if (c.tracker && !c.blocked) Tag("متتبع", Warn)
                if (c.plain) Tag("مكشوف", Color(0xFFFF8A3D))
                when {
                    c.blocked -> Tag("محظور", col)
                    c.hidden -> Tag(if (c.screenOff) "مقفولة" else "خفي", Violet)
                    c.active -> Tag("نشط", Mint)
                }
            }
        }
    }
}

@Composable
private fun SheetSection(title: String, icon: ImageVector, color: Color, content: @Composable ColumnScope.() -> Unit) {
    Spacer(Modifier.height(12.dp))
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Surface2.copy(alpha = 0.6f)).border(1.dp, Line, shape).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnSheet(c: ConnView, onDismiss: () -> Unit, openApp: ((Int) -> Unit)?) {
    val ctx = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Surface1) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(Apps.packagesForUid(ctx, c.uid).firstOrNull(), 48.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.app, color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(c.target, color = TextLo, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    c.blocked -> Tag("محظور", statusColor(c))
                    c.active -> Tag("نشط الآن", Mint)
                    else -> Tag("منتهي", TextLo)
                }
                if (c.hidden) Tag(if (c.screenOff) "والشاشة مقفولة" else "بالخلفية", Violet)
                if (c.tracker) Tag("متتبع", Warn)
                if (c.plain) Tag("غير مشفر", Color(0xFFFF8A3D))
                if (c.mitm) Tag("مفكوك", Warn)
                if (c.tls?.contains("ضعيف") == true) Tag("تشفير ضعيف", Danger)
                Tag(c.net, Cyan)
            }
            c.reason?.let {
                Spacer(Modifier.height(10.dp))
                Text("سبب الحظر: $it", color = statusColor(c), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            }
            if (c.flags.isNotEmpty()) SheetSection("مؤشرات مشبوهة", Icons.Rounded.Report, Color(0xFFFF5FA2)) {
                c.flags.forEach { f ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text(f, color = TextHi, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        com.dedgurd.app.data.Behavior.explain[f]?.let { Text(it, color = TextLo, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }

            SheetSection("الوجهة", Icons.Rounded.Public, Cyan) {
                KV("النطاق", c.domain ?: "غير معروف" + if (c.proto != "DNS") " (اتصال مباشر بـ IP)" else "")
                if (c.domainSource.isNotEmpty()) KV("عرفناه من", when (c.domainSource) {
                    "SNI" -> "TLS SNI (من الاتصال نفسه)"; "HTTP" -> "ترويسة Host"; "ECH" -> "مشفر (ECH)، من DNS فقط"; else -> "استعلام DNS سابق" })
                c.company?.let { KV("الجهة", it + (c.category?.let { k -> "  •  $k" } ?: "")) }
                KV("العنوان", if (c.proto == "DNS") "${c.ip} (خادم DNS)" else c.ip)
                if (c.org != null) KV("مالك الخادم", c.org + if (c.asn > 0) "  (AS${c.asn})" else "")
                if (c.cc != null) KV("الدولة", Geo.countryName(c.cc) + "  (${c.cc})")
                KV("المنفذ", if (c.proto == "DNS") "53 (DNS)" else "${c.port}  ${portName(c.port)}")
                KV("البروتوكول", c.proto)
            }
            if (c.leaks.isNotEmpty()) SheetSection("بيانات شخصية انرسلت", Icons.Rounded.Contacts, Danger) {
                c.leaks.forEach { Text(it, color = TextHi, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium) }
                Text("لگيناها بمحتوى الاتصال نفسه" + if (c.mitm) " (بعد فك التشفير)" else " (مرسلة بدون تشفير)", color = TextLo, style = MaterialTheme.typography.bodySmall)
            }
            if (c.mitmLog.isNotEmpty()) SheetSection("الطلبات المفكوكة (HTTPS)", Icons.Rounded.LockOpen, Warn) {
                c.mitmLog.forEach { l ->
                    Text(l, color = if (l.startsWith("←")) TextHi else TextLo, style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                        modifier = Modifier.padding(vertical = 2.dp))
                }
            }
            if (c.tls != null || c.alpn != null || c.ja3 != null || c.http != null || c.extra != null || c.cert != null) {
                SheetSection(if (c.proto == "DNS") "الاستعلام" else "التشفير والطلب", Icons.Rounded.Lock,
                    if (c.plain) Color(0xFFFF8A3D) else Mint) {
                    c.tls?.let { KV("التشفير", it) }
                    c.alpn?.let { KV("البروتوكول", it) }
                    c.http?.let { KV("الطلب (مكشوف)", it, mono = true) }
                    c.ua?.let { KV("User-Agent", it, mono = true) }
                    c.ja3?.let { KV("بصمة JA3", it, mono = true) }
                    c.cert?.let { KV("الشهادة", it) }
                    c.extra?.let { KV(if (c.proto == "DNS") "النوع والرد" else "تفاصيل", it) }
                }
            }
            SheetSection("السياق", Icons.Rounded.Visibility, Violet) {
                KV("الوقت", Fmt.full(c.start))
                KV("بالواجهة وقتها", c.foreground ?: if (c.screenOff) "الشاشة مقفولة" else "غير معروف")
                KV("الشبكة", c.net)
                KV("UID", c.uid.toString())
                c.note?.let { KV("ملاحظة", it) }
            }
            SheetSection("الأداء", Icons.Rounded.Speed, Warn) {
                if (c.connectMs >= 0) KV("زمن الوصول", "${c.connectMs} ms")
                KV("المدة", if (c.end > 0) Fmt.duration(c.end - c.start) else if (c.blocked) "انرفض فوراً" else "مستمر")
                KV("رفع", Fmt.bytes(c.up))
                KV("تنزيل", Fmt.bytes(c.down))
                if (c.pktUp + c.pktDown > 0) KV("الحزم", "${c.pktUp} صادرة  •  ${c.pktDown} واردة")
                if (c.end > c.start && c.down > 0) KV("متوسط السرعة", Fmt.bytes(c.down * 1000 / (c.end - c.start).coerceAtLeast(1)) + "/ث")
                if (c.count > 1) KV("التكرار", "${c.count} مرة")
            }

            Spacer(Modifier.height(16.dp))
            val dom = c.domain
            val r = c.reason.orEmpty()
            val byDomain = c.blocked && (r.startsWith("إعلانات") || r.contains("CNAME") || r.contains("DoH") || r.contains("نطاق"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (dom != null) {
                    if (byDomain) OutlinedButton(onClick = { Prefs.allowDomain(dom); toast(ctx, "تم السماح لـ $dom"); onDismiss() },
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("اسمح للنطاق") }
                    else Button(onClick = { Prefs.blockDomain(dom); toast(ctx, "انحظر $dom"); onDismiss() },
                        colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.White),
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("احظر النطاق") }
                }
                if (c.proto != "DNS") OutlinedButton(onClick = {
                    Prefs.toggle(Prefs.K_IPS, c.ip, true); toast(ctx, "انحظر ${c.ip}"); onDismiss()
                }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("احظر الـ IP") }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val pkgs = Apps.packagesForUid(ctx, c.uid).toList()
                if (pkgs.isNotEmpty()) Button(onClick = {
                    Prefs.blockApp(pkgs, true); toast(ctx, "انفصل ${c.app} عن الإنترنت"); onDismiss()
                }, colors = ButtonDefaults.buttonColors(containerColor = Danger.copy(alpha = 0.16f), contentColor = Danger),
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("افصل التطبيق") }
                if (openApp != null && c.uid >= 0) OutlinedButton(onClick = { openApp(c.uid) },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("تفاصيل التطبيق") }
            }
            TextButton(onClick = {
                val txt = buildString {
                    appendLine("${c.app} (UID ${c.uid})")
                    appendLine("${c.proto} ${c.domain ?: ""} ${c.ip}:${c.port}")
                    c.company?.let { appendLine("الجهة: $it") }
                    c.org?.let { appendLine("مالك الخادم: $it AS${c.asn}") }
                    c.cc?.let { appendLine("الدولة: ${Geo.countryName(it)}") }
                    c.tls?.let { appendLine(it) }
                    c.http?.let { appendLine(it) }
                    appendLine(Fmt.full(c.start))
                    c.reason?.let { appendLine("محظور: $it") }
                    c.extra?.let { appendLine(it) }
                }
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("DeDGURD", txt))
                toast(ctx, "انسخت التفاصيل")
            }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.ContentCopy, null); Spacer(Modifier.width(6.dp)); Text("نسخ كل التفاصيل") }
        }
    }
}

fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

fun portName(p: Int) = when (p) {
    443 -> "(HTTPS)"; 80 -> "(HTTP غير مشفر)"; 53 -> "(DNS)"; 853 -> "(DNS over TLS)"; 123 -> "(وقت NTP)"
    5228, 5229, 5230 -> "(إشعارات Google)"; 3478, 3479 -> "(STUN مكالمات)"; 5222, 5223 -> "(دردشة XMPP)"
    1935 -> "(بث RTMP)"; 8080, 8443 -> "(ويب بديل)"; 993 -> "(بريد IMAP)"; 587, 465 -> "(إرسال بريد)"
    19302 -> "(مكالمات Google)"; 4244, 5242 -> "(واتساب)"; 22 -> "(SSH)"; 21 -> "(FTP)"; 25 -> "(SMTP)"
    1883, 8883 -> "(MQTT إنترنت الأشياء)"; 3389 -> "(سطح مكتب بعيد)"; else -> ""
}

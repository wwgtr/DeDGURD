package com.dedgurd.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.AppScan
import com.dedgurd.app.data.DeviceCheck
import com.dedgurd.app.data.Finding
import com.dedgurd.app.data.Scanner
import kotlinx.coroutines.launch

fun levelColor(l: Int): Color = when (l) { 0 -> Mint; 1 -> Cyan; 2 -> Warn; 3 -> Color(0xFFFF8A3D); else -> Danger }

@Composable
fun ScanScreen(openApp: (Int) -> Unit, openXray: (Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val result by Scanner.result.collectAsState()
    val progress by Scanner.progress.collectAsState()
    val section by com.dedgurd.app.ui.MainActivity.scanSection.collectAsState()
    val view = (section - 1).coerceAtLeast(0)
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (Scanner.result.value == null && Scanner.progress.value < 0) Scanner.run(ctx) }

    val r = result
    val device = r?.device.orEmpty()
    val apps = r?.apps.orEmpty().filter { showSystem || !it.system }
    val dangerApps = apps.count { it.findings.any { f -> f.level >= 3 } }
    val badDevice = device.count { it.level >= 3 }
    val overall = when {
        r == null -> TextLo
        badDevice > 0 || apps.any { it.findings.any { f -> f.level >= 4 } } -> Danger
        dangerApps > 0 || device.any { it.level == 2 } -> Warn
        else -> Mint
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp)) {
                Text("مركز الأمان", color = TextHi, style = MaterialTheme.typography.titleLarge)
                Text("يكشف كل شي مخفي بالجهاز والتطبيقات", color = TextLo, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(12.dp))
                Segmented(listOf("هل أنا مراقَب؟", "الجهاز", "التطبيقات", "الأشعة"), section, Modifier.fillMaxWidth(), scroll = true) {
                    com.dedgurd.app.ui.MainActivity.scanSection.value = it
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        if (section == 0) { surveillanceItems(openApp); item { Spacer(Modifier.height(24.dp)) }; return@LazyColumn }
        if (section == 3) { xrayItems(openXray); item { Spacer(Modifier.height(24.dp)) }; return@LazyColumn }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                val shape = RoundedCornerShape(26.dp)
                Column(Modifier.fillMaxWidth().clip(shape).background(Brush.verticalGradient(listOf(overall.copy(alpha = 0.14f), Surface1)))
                    .border(1.dp, overall.copy(alpha = 0.3f), shape).padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconCircle(if (overall == Mint) Icons.Rounded.VerifiedUser else Icons.Rounded.Report, overall, 52.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(when {
                                progress >= 0 -> "جاري الفحص..."
                                r == null -> "ما انفحص بعد"
                                overall == Danger -> "لگينا أشياء خطيرة"
                                overall == Warn -> "أكو أشياء تحتاج انتباه"
                                else -> "ما لگينا شي مقلق"
                            }, color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            if (r != null) Text("آخر فحص ${Fmt.ago(r.time)}  •  ${r.apps.size} تطبيق", color = TextLo, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (progress >= 0) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)), color = Mint, trackColor = Surface2)
                    } else {
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { scope.launch { Scanner.run(ctx) } }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("افحص الآن")
                        }
                    }
                    if (r != null) {
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MiniStat("مشاكل بالجهاز", badDevice.toString(), if (badDevice > 0) Danger else Mint, Modifier.weight(1f))
                            MiniStat("تطبيقات خطرة", dangerApps.toString(), if (dangerApps > 0) Danger else Mint, Modifier.weight(1f))
                            MiniStat("مخفية", apps.count { it.findings.any { f -> f.text.startsWith("ما عنده أيقونة") } }.toString(), Violet, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (r != null) {
            if (view == 0) {
                items(device, key = { "d" + it.title }) { d -> DeviceRow(d) }
            } else {
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("مرتبة من الأخطر", color = TextLo, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        FilterChip(showSystem, { showSystem = !showSystem }, label = { Text("تطبيقات النظام") })
                    }
                }
                items(apps.filter { it.findings.isNotEmpty() }, key = { "a" + it.pkg }) { a ->
                    AppScanRow(a, expanded == a.pkg, { expanded = if (expanded == a.pkg) null else a.pkg }) { openApp(a.uid) }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun MiniStat(label: String, value: String, c: Color, m: Modifier) {
    Column(m.clip(RoundedCornerShape(14.dp)).background(Surface2.copy(alpha = 0.7f)).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = c, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
        Text(label, color = TextLo, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun DeviceRow(d: DeviceCheck) {
    val c = levelColor(d.level)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(RoundedCornerShape(16.dp)).background(Surface1)
        .border(1.dp, if (d.level >= 3) c.copy(alpha = 0.4f) else Line, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalAlignment = Alignment.Top) {
        IconCircle(when { d.level >= 3 -> Icons.Rounded.Report; d.level == 2 -> Icons.Rounded.Warning; d.level == 0 -> Icons.Rounded.CheckCircle; else -> Icons.Rounded.Info }, c, 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(d.title, color = TextHi, fontWeight = FontWeight.SemiBold)
            Text(d.value, color = c, style = MaterialTheme.typography.bodySmall)
            d.detail?.let { Text(it, color = TextLo, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun AppScanRow(a: AppScan, open: Boolean, toggle: () -> Unit, openApp: () -> Unit) {
    val top = a.findings.maxOfOrNull { it.level } ?: 0
    val c = levelColor(top)
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(shape).background(Surface1)
        .border(1.dp, if (top >= 3) c.copy(alpha = 0.4f) else Line, shape).clickable(onClick = toggle).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(a.pkg, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.label, color = TextHi, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(a.findings.first().text, color = c, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Tag("${a.findings.size}", c)
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = TextLo)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(top = 10.dp)) {
                a.findings.forEach { f -> FindingRow(f) }
                if (a.sdks.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("مكتبات مدمجة:", color = TextLo, style = MaterialTheme.typography.labelSmall)
                    Text(a.sdks.joinToString("، ") { it.name }, color = TextHi, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = openApp, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) { Text("تفاصيل التطبيق") }
            }
        }
    }
}

@Composable
fun FindingRow(f: Finding) {
    val c = levelColor(f.level)
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 6.dp).size(7.dp).clip(RoundedCornerShape(50)).background(c))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(f.text, color = TextHi, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            f.detail?.let { Text(it, color = TextLo, style = MaterialTheme.typography.labelSmall) }
        }
    }
}

package com.dedgurd.app.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.Budgets
import com.dedgurd.app.data.Policy
import com.dedgurd.app.data.Schedule

private val steps = listOf(0, 25, 50, 100, 200, 300, 500, 750, 1000, 1500, 2000, 3000, 5000, 10000)
private fun stepLabel(mb: Int) = when { mb == 0 -> "بدون حد"; mb >= 1000 -> "%.1f GB".format(mb / 1000.0); else -> "$mb MB" }

/** محرر ميزانية البيانات اليومية. */
@Composable
fun BudgetDialog(pkg: String, uid: Int, onDismiss: () -> Unit) {
    val cur = remember { Policy.budgets()[pkg] }
    var mob by remember { mutableIntStateOf(steps.indexOfFirst { it >= (cur?.mobileMb ?: 0) }.coerceAtLeast(0)) }
    var wifi by remember { mutableIntStateOf(steps.indexOfFirst { it >= (cur?.wifiMb ?: 0) }.coerceAtLeast(0)) }
    val usedM = remember { Budgets.used(uid, false) }
    val usedW = remember { Budgets.used(uid, true) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface1, shape = RoundedCornerShape(24.dp),
        title = { Text("ميزانية البيانات اليومية", color = TextHi, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("لما يوصل الحد، التطبيق ينقطع عن هذي الشبكة لحد نص الليل. العد يصير داخل DeDGURD بايت ببايت.",
                    color = TextLo, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(14.dp))
                Text("بيانات الهاتف: ${stepLabel(steps[mob])}", color = Warn, fontWeight = FontWeight.SemiBold)
                Text("استهلك اليوم ${Fmt.bytes(usedM)}", color = TextLo, style = MaterialTheme.typography.labelSmall)
                Slider(mob.toFloat(), { mob = it.toInt() }, valueRange = 0f..(steps.size - 1).toFloat(), steps = steps.size - 2,
                    colors = SliderDefaults.colors(thumbColor = Warn, activeTrackColor = Warn))
                Spacer(Modifier.height(6.dp))
                Text("الواي فاي: ${stepLabel(steps[wifi])}", color = Cyan, fontWeight = FontWeight.SemiBold)
                Text("استهلك اليوم ${Fmt.bytes(usedW)}", color = TextLo, style = MaterialTheme.typography.labelSmall)
                Slider(wifi.toFloat(), { wifi = it.toInt() }, valueRange = 0f..(steps.size - 1).toFloat(), steps = steps.size - 2,
                    colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan))
                if (usedM + usedW > 0) TextButton(onClick = { Budgets.reset(uid) }) { Text("صفّر عداد اليوم") }
            }
        },
        confirmButton = { Button(onClick = { Policy.setBudget(pkg, steps[mob], steps[wifi]); onDismiss() }, shape = RoundedCornerShape(12.dp)) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء", color = TextLo) } }
    )
}

/** إضافة فترة حظر مجدولة. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleDialog(pkg: String, onDismiss: () -> Unit) {
    var days by remember { mutableIntStateOf(0x7F) }
    var start by remember { mutableIntStateOf(23 * 60) }
    var end by remember { mutableIntStateOf(7 * 60) }
    val names = listOf("ح", "ن", "ث", "ر", "خ", "ج", "س")
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface1, shape = RoundedCornerShape(24.dp),
        title = { Text("فترة حظر مجدولة", color = TextHi, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("الأيام", color = TextLo, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    names.forEachIndexed { i, n ->
                        val on = days and (1 shl i) != 0
                        Box(Modifier.size(34.dp).clip(CircleShape).background(if (on) Mint.copy(alpha = 0.2f) else Surface2)
                            .border(1.dp, if (on) Mint else Line, CircleShape).clickable { days = days xor (1 shl i) },
                            contentAlignment = Alignment.Center) { Text(n, color = if (on) Mint else TextLo, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.height(14.dp))
                TimeRow("من", start) { start = it }
                TimeRow("لحد", end) { end = it }
                Spacer(Modifier.height(6.dp))
                Text(if (end <= start) "الفترة تعبر نص الليل" else "", color = TextLo, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Triple("الليل", 23 * 60, 7 * 60), Triple("الدوام", 8 * 60, 14 * 60), Triple("المذاكرة", 16 * 60, 21 * 60), Triple("طول اليوم", 0, 0))
                        .forEach { (t, s, e) -> AssistChip(onClick = { start = s; end = e }, label = { Text(t) }) }
                }
            }
        },
        confirmButton = {
            Button(onClick = { if (days != 0) Policy.addSchedule(Schedule(pkg, days, start, end)); onDismiss() },
                enabled = days != 0, shape = RoundedCornerShape(12.dp)) { Text("إضافة") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء", color = TextLo) } }
    )
}

@Composable
private fun TimeRow(label: String, v: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label, color = TextLo, modifier = Modifier.width(44.dp))
        IconButton(onClick = { onChange((v - 30 + 1440) % 1440) }) { Icon(Icons.Rounded.Remove, null, tint = TextHi) }
        Text(Schedule.hm(v), color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.width(72.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onClick = { onChange((v + 30) % 1440) }) { Icon(Icons.Rounded.Add, null, tint = TextHi) }
    }
}

/** إدارة سياج النطاقات لتطبيق. */
@Composable
fun FenceDialog(pkg: String, e: com.dedgurd.app.data.Fence.Entry, onDismiss: () -> Unit) {
    var add by remember { mutableStateOf("") }
    val list = remember(e.domains.size) { synchronized(com.dedgurd.app.data.Fence) { e.domains.toList() }.sorted() }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface1, shape = RoundedCornerShape(24.dp),
        title = { Text(if (e.locked) "السياج مقفول" else "السياج يتعلم", color = TextHi, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("الجهات المسموحة (${list.size}):", color = TextLo, style = MaterialTheme.typography.bodySmall)
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(list.size) { i ->
                        val d = list[i]
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d, color = TextHi, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = { com.dedgurd.app.data.Fence.remove(pkg, d) }) { Icon(Icons.Rounded.Close, null, tint = TextLo) }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(add, { add = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("أضف جهة") }, shape = RoundedCornerShape(12.dp))
                    IconButton(onClick = { if (add.isNotBlank()) { com.dedgurd.app.data.Fence.allow(pkg, add.trim()); add = "" } }) { Icon(Icons.Rounded.Add, null, tint = Mint) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!e.locked) TextButton(onClick = { com.dedgurd.app.data.Fence.lockNow(pkg); onDismiss() }) { Text("اقفل الآن") }
                    TextButton(onClick = { com.dedgurd.app.data.Fence.relearn(pkg); onDismiss() }) { Text("أعد التعلم") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("تم") } }
    )
}

package com.dedgurd.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.Crash
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.vpn.FirewallVpnService
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Apps.ensure(this)
        handle(intent)
        setContent { DeDTheme { Root(onExit = { finish() }) } }
    }

    override fun onStart() { super.onStart(); AppLock.onStart() }
    override fun onStop() { super.onStop(); AppLock.onStop() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        val uid = i?.getIntExtra("uid", -1) ?: -1
        if (uid >= 0) openUid.value = uid
        val x = i?.getLongExtra("xray", -1L) ?: -1L
        if (x >= 0) openXray.value = x
        if (i?.getBooleanExtra("xray_live", false) == true) openTab.value = 3
    }

    companion object {
        val openUid = MutableStateFlow(-1)
        val openXray = MutableStateFlow(-1L)
        val openTab = MutableStateFlow(-1)
        /** القسم داخل مركز الأمان (0 هل مراقب، 1 الجهاز، 2 التطبيقات، 3 الأشعة). */
        val scanSection = MutableStateFlow(0)
    }
}

class Power(val toggle: (Boolean) -> Unit)
val LocalPower = staticCompositionLocalOf { Power {} }

private data class NavItem(val label: String, val icon: ImageVector)

private val navItems = listOf(
    NavItem("الرئيسية", Icons.Rounded.Shield),
    NavItem("التطبيقات", Icons.Rounded.Apps),
    NavItem("الاتصالات", Icons.Rounded.SwapVert),
    NavItem("الفحص", Icons.Rounded.Security),
    NavItem("التحليل", Icons.Rounded.Insights),
    NavItem("الإعدادات", Icons.Rounded.Tune)
)

@Composable
private fun Root(onExit: () -> Unit) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detailUid by rememberSaveable { mutableIntStateOf(-1) }
    var askExit by remember { mutableStateOf(false) }
    var xrayId by rememberSaveable { mutableLongStateOf(-1L) }
    var askStop by remember { mutableStateOf(false) }
    var showPowers by rememberSaveable { mutableStateOf(false) }
    val open by MainActivity.openUid.collectAsState()
    LaunchedEffect(open) { if (open >= 0) { detailUid = open; MainActivity.openUid.value = -1 } }
    val openX by MainActivity.openXray.collectAsState()
    LaunchedEffect(openX) { if (openX >= 0) { xrayId = openX; MainActivity.openXray.value = -1 } }
    val openT by MainActivity.openTab.collectAsState()
    LaunchedEffect(openT) { if (openT >= 0) { tab = openT; detailUid = -1; xrayId = -1; MainActivity.scanSection.value = 3; MainActivity.openTab.value = -1 } }

    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) FirewallVpnService.start(ctx)
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val running by FirewallVpnService.running.collectAsState()
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (Prefs.enabled && !running && VpnService.prepare(ctx) == null) FirewallVpnService.start(ctx)
    }
    val power = remember {
        Power { on ->
            if (on) {
                val i = VpnService.prepare(ctx)
                if (i != null) vpnLauncher.launch(i) else FirewallVpnService.start(ctx)
            } else if (Prefs.pinSet()) askStop = true else FirewallVpnService.stop(ctx)
        }
    }

    BackHandler(enabled = showPowers) { showPowers = false }
    BackHandler(enabled = xrayId >= 0 && !showPowers) { xrayId = -1 }
    BackHandler(enabled = detailUid >= 0 && xrayId < 0) { detailUid = -1 }
    BackHandler(enabled = detailUid < 0 && xrayId < 0 && tab != 0) { tab = 0 }
    BackHandler(enabled = detailUid < 0 && xrayId < 0 && tab == 0) { askExit = true }

    if (AppLock.needed()) { LockScreen(); return }

    CompositionLocalProvider(LocalPower provides power) {
        Box(Modifier.fillMaxSize().background(Bg)) {
            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                AnimatedContent(
                    targetState = if (showPowers) -3 else if (xrayId >= 0) -2 else if (detailUid >= 0) 100 + detailUid else tab,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                    label = "screen"
                ) { key ->
                    Box(Modifier.fillMaxSize().padding(bottom = if (key >= 100 || key == -2 || key == -3) 0.dp else 84.dp)) {
                        if (key == -3) PowersScreen(onBack = { showPowers = false }, openApp = { showPowers = false; detailUid = it })
                        else if (key == -2) XRayReportScreen(xrayId, onBack = { xrayId = -1 }, openApp = { xrayId = -1; detailUid = it })
                        else if (key >= 100) AppDetail(key - 100, openXray = { xrayId = it }) { detailUid = -1 }
                        else when (key) {
                            0 -> HomeScreen(openApp = { detailUid = it }, goTo = { tab = it })
                            1 -> AppsScreen(openApp = { detailUid = it })
                            2 -> ConnScreen(openApp = { detailUid = it })
                            3 -> ScanScreen(openApp = { detailUid = it }, openXray = { xrayId = it })
                            4 -> InsightsScreen(openApp = { detailUid = it })
                            else -> SettingsScreen(openPowers = { showPowers = true })
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = detailUid < 0 && xrayId < 0 && !showPowers,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) { BottomNav(tab) { tab = it } }
        }
        val crash by Crash.pending.collectAsState()
        crash?.let { rep -> CrashDialog(rep) { Crash.markSeen() } }
        if (askStop) PinConfirmDialog("إيقاف الحماية") { ok -> askStop = false; if (ok) FirewallVpnService.stop(ctx) }
        if (askExit) ExitDialog(
            running = running,
            onDismiss = { askExit = false },
            onExit = { askExit = false; onExit() },
            onStopAndExit = { askExit = false; if (Prefs.pinSet()) askStop = true else { FirewallVpnService.stop(ctx); onExit() } }
        )
    }
}

@Composable
private fun BottomNav(selected: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().height(64.dp)
            .clip(shape).background(Surface1).border(1.dp, Line, shape).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        navItems.forEachIndexed { i, item ->
            val sel = i == selected
            val bg by animateColorAsState(if (sel) Mint.copy(alpha = 0.14f) else Color.Transparent, label = "nb")
            val fg by animateColorAsState(if (sel) Mint else TextLo, label = "nf")
            Box(
                Modifier.weight(if (sel) 1.7f else 1f).height(48.dp).clip(RoundedCornerShape(18.dp)).background(bg)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(item.icon, null, tint = fg, modifier = Modifier.size(22.dp))
                    AnimatedVisibility(sel, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                        Text(item.label, color = fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 6.dp), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExitDialog(running: Boolean, onDismiss: () -> Unit, onExit: () -> Unit, onStopAndExit: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        shape = RoundedCornerShape(24.dp),
        icon = { IconCircle(Icons.Rounded.Logout, Warn, 48.dp) },
        title = { Text("تطلع من DeDGURD؟", color = TextHi, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                if (running) "الحماية راح تضل شغالة بالخلفية وتراقب كل الاتصالات حتى لو طلعت."
                else "الحماية متوقفة حالياً. أي تطبيق يگدر يتصل بدون رقابة.",
                color = TextLo
            )
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onExit, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Text(if (running) "خروج (الحماية تضل شغالة)" else "خروج")
                }
                if (running) OutlinedButton(onClick = onStopAndExit, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger)) { Text("إيقاف الحماية والخروج") }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("إلغاء", color = TextLo) }
            }
        }
    )
}

@Composable
private fun CrashDialog(r: Crash.Report, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val firstLine = remember(r) {
        r.text.lineSequence().dropWhile { !it.startsWith("-") }.drop(1).firstOrNull { it.isNotBlank() }?.take(160) ?: ""
    }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = Surface1,
        shape = RoundedCornerShape(24.dp),
        icon = { IconCircle(Icons.Rounded.BugReport, Danger, 48.dp) },
        title = { Text("التطبيق تعطل المرة الماضية", color = TextHi, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("انحفظ تقرير كامل بمجلد التنزيلات:", color = TextLo)
                Text("Download/DeDGURD/DeDGURD-${r.name}", color = Cyan, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Text(firstLine, color = Danger, style = MaterialTheme.typography.bodySmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                Spacer(Modifier.height(8.dp))
                Text("ارسله حتى ينصلح السبب.", color = TextLo, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = { shareFile(ctx, r.file, "text/plain", "مشاركة تقرير التعطل"); onDone() }, shape = RoundedCornerShape(14.dp)) {
                Text("مشاركة التقرير")
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("لاحقاً", color = TextLo) } }
    )
}

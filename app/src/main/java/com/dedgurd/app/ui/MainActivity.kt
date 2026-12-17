package com.dedgurd.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.ConnLog
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.vpn.FirewallVpnService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DeDTheme { Root() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Root() {
    val ctx = LocalContext.current
    val running by FirewallVpnService.running.collectAsState()
    val blocked by ConnLog.blockedCount.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) FirewallVpnService.start(ctx)
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (Prefs.enabled && !running && VpnService.prepare(ctx) == null) FirewallVpnService.start(ctx)
    }

    fun toggle(on: Boolean) {
        if (on) {
            val i: Intent? = VpnService.prepare(ctx)
            if (i != null) vpnLauncher.launch(i) else FirewallVpnService.start(ctx)
        } else FirewallVpnService.stop(ctx)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text("DeDGURD", fontWeight = FontWeight.Black)
                        Text(
                            if (running) "محمي • $blocked عملية حظر" else "متوقف",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (running) Green else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    Icon(
                        if (running) Icons.Filled.Shield else Icons.Filled.RemoveModerator, null,
                        tint = if (running) Green else RedBlock
                    )
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = running, onCheckedChange = { toggle(it) })
                    Spacer(Modifier.width(12.dp))
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                val items = listOf(
                    "التطبيقات" to Icons.Filled.Apps,
                    "السجل" to Icons.Filled.ReceiptLong,
                    "البيانات" to Icons.Filled.DataUsage,
                    "الإعدادات" to Icons.Filled.Tune
                )
                items.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Icon(icon, null) }, label = { Text(label) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> AppsScreen()
                1 -> LogScreen()
                2 -> UsageScreen()
                else -> SettingsScreen()
            }
        }
    }
}

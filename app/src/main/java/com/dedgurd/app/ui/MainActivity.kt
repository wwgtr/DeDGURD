package com.dedgurd.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dedgurd.app.data.Apps
import com.dedgurd.app.data.Prefs
import com.dedgurd.app.vpn.FirewallVpnService
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Apps.ensure(this)
        handle(intent)
        setContent { DeDTheme { Root() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        val uid = i?.getIntExtra("uid", -1) ?: -1
        if (uid >= 0) openUid.value = uid
    }

    companion object { val openUid = MutableStateFlow(-1) }
}

/** يشغّل/يطفي الحماية مع طلب صلاحية الـ VPN أول مرة. */
class Power(val toggle: (Boolean) -> Unit)

val LocalPower = staticCompositionLocalOf { Power {} }

@Composable
private fun Root() {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var detailUid by rememberSaveable { mutableIntStateOf(-1) }
    val open by MainActivity.openUid.collectAsState()
    LaunchedEffect(open) { if (open >= 0) { detailUid = open; MainActivity.openUid.value = -1 } }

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
            } else FirewallVpnService.stop(ctx)
        }
    }

    BackHandler(enabled = detailUid >= 0) { detailUid = -1 }

    CompositionLocalProvider(LocalPower provides power) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                if (detailUid < 0) NavigationBar(containerColor = Surface1, tonalElevation = 0.dp) {
                    val items = listOf(
                        "الرئيسية" to Icons.Rounded.Shield,
                        "التطبيقات" to Icons.Rounded.Apps,
                        "الاتصالات" to Icons.Rounded.SwapVert,
                        "الاستهلاك" to Icons.Rounded.DataUsage,
                        "الإعدادات" to Icons.Rounded.Tune
                    )
                    items.forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { tab = i },
                            icon = { Icon(icon, null) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Mint, selectedTextColor = Mint,
                                indicatorColor = Mint.copy(alpha = 0.12f),
                                unselectedIconColor = TextLo, unselectedTextColor = TextLo
                            )
                        )
                    }
                }
            }
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (detailUid >= 0) AppDetail(detailUid) { detailUid = -1 }
                else when (tab) {
                    0 -> HomeScreen(openApp = { detailUid = it }, goTo = { tab = it })
                    1 -> AppsScreen(openApp = { detailUid = it })
                    2 -> ConnScreen(openApp = { detailUid = it })
                    3 -> UsageScreen(openApp = { detailUid = it })
                    else -> SettingsScreen()
                }
            }
        }
    }
}


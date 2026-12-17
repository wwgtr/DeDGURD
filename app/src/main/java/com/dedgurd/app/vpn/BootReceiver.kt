package com.dedgurd.app.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.dedgurd.app.data.Prefs

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (!Prefs.enabled) return
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && !Prefs.startOnBoot) return
        if (VpnService.prepare(ctx) != null) return   // الصلاحية مسحوبة
        runCatching { FirewallVpnService.start(ctx) }
    }
}

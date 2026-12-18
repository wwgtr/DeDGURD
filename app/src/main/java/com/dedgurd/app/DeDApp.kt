package com.dedgurd.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.dedgurd.app.data.Blocklist
import com.dedgurd.app.data.Budgets
import com.dedgurd.app.data.Crash
import com.dedgurd.app.data.Geo
import com.dedgurd.app.data.History
import com.dedgurd.app.data.Prefs

class DeDApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Crash.install(this)
        Prefs.init(this)
        Blocklist.init(this)
        runCatching { Budgets.init(this) }.onFailure { Crash.error("budgets-init", it) }
        runCatching { com.dedgurd.app.data.XRay.init(this) }.onFailure { Crash.error("xray-init", it) }
        runCatching { com.dedgurd.app.data.Fence.init(this) }.onFailure { Crash.error("fence-init", it) }
        runCatching { com.dedgurd.app.vpn.Mitm.init(this) }.onFailure { Crash.error("mitm-init", it) }
        runCatching { com.dedgurd.app.data.Priv.init(this) }.onFailure { Crash.error("priv-init", it) }
        Thread({ runCatching { com.dedgurd.app.data.Lists.load(this) }.onFailure { Crash.error("lists", it) } }, "dedgurd-lists").apply { isDaemon = true; start() }
        runCatching { History.init(this) }.onFailure { Crash.error("history-init", it) }
        Thread({ runCatching { Geo.load(this) }.onFailure { Crash.error("geo", it) } }, "dedgurd-geo").apply { isDaemon = true; start() }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_VPN, "حالة الحماية", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "تنبيهات الاتصالات", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    companion object {
        const val CHANNEL_VPN = "vpn"
        const val CHANNEL_ALERTS = "alerts"
    }
}

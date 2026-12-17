package com.dedgurd.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.dedgurd.app.data.Blocklist
import com.dedgurd.app.data.Prefs

class DeDApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Blocklist.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_VPN, "جدار الحماية", NotificationManager.IMPORTANCE_LOW)
        )
    }

    companion object {
        const val CHANNEL_VPN = "vpn"
    }
}

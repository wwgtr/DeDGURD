package com.dedgurd.app.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.PowerManager

/** يراقب نوع الشبكة (واي فاي/بيانات) وحالة الشاشة ويبلغ الخدمة عند التغيير. */
class NetState(private val ctx: Context, private val onChange: () -> Unit) {
    @Volatile var onWifi = false; private set
    @Volatile var screenOn = true; private set
    @Volatile var roaming = false; private set
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)

    private val cb = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { update(caps) }
        override fun onLost(network: Network) { refresh() }
    }

    private val screenRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val on = i.action == Intent.ACTION_SCREEN_ON
            if (on != screenOn) { screenOn = on; onChange() }
        }
    }

    fun start() {
        screenOn = ctx.getSystemService(PowerManager::class.java).isInteractive
        refresh()
        runCatching { cm.registerDefaultNetworkCallback(cb) }
        ctx.registerReceiver(screenRx, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
        })
    }

    fun stop() {
        runCatching { cm.unregisterNetworkCallback(cb) }
        runCatching { ctx.unregisterReceiver(screenRx) }
    }

    private fun refresh() {
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            // نبحث عن الشبكة الحقيقية تحت الـ VPN
            @Suppress("DEPRECATION")
            val real = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
                .firstOrNull { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
            if (real != null) update(real)
        } else update(caps)
    }

    private fun update(caps: NetworkCapabilities) {
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val roam = !wifi && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
        if (wifi != onWifi || roam != roaming) { onWifi = wifi; roaming = roam; onChange() }
    }
}

package com.dedgurd.app.data

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import java.util.Calendar

data class UsageRow(val uid: Int, val app: String, val wifi: Long, val mobile: Long) {
    val total get() = wifi + mobile
}

/** استهلاك البيانات لكل تطبيق من إحصائيات النظام (يحتاج صلاحية الوصول للاستخدام). */
object Usage {
    fun hasPermission(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun startOf(period: Int): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        when (period) {
            1 -> c.add(Calendar.DAY_OF_YEAR, -6)        // آخر 7 أيام
            2 -> c.set(Calendar.DAY_OF_MONTH, 1)        // هذا الشهر
        }
        return c.timeInMillis
    }

    @Suppress("DEPRECATION")
    fun query(ctx: Context, start: Long): List<UsageRow> {
        val nsm = ctx.getSystemService(NetworkStatsManager::class.java)
        val end = System.currentTimeMillis() + 60_000
        val wifi = collect(nsm, ConnectivityManager.TYPE_WIFI, start, end)
        val mob = collect(nsm, ConnectivityManager.TYPE_MOBILE, start, end)
        return (wifi.keys + mob.keys).map { uid ->
            UsageRow(uid, Apps.labelForUid(ctx, uid), wifi[uid] ?: 0, mob[uid] ?: 0)
        }.filter { it.total > 0 }.sortedByDescending { it.total }
    }

    private fun collect(nsm: NetworkStatsManager, type: Int, start: Long, end: Long): Map<Int, Long> {
        val out = HashMap<Int, Long>()
        val stats: NetworkStats = runCatching { nsm.querySummary(type, null, start, end) }.getOrNull() ?: return out
        val b = NetworkStats.Bucket()
        while (stats.hasNextBucket()) {
            stats.getNextBucket(b)
            out[b.uid] = (out[b.uid] ?: 0) + b.rxBytes + b.txBytes
        }
        stats.close()
        return out
    }

    fun fmt(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return "%.0f KB".format(kb)
        val mb = kb / 1024
        if (mb < 1024) return "%.1f MB".format(mb)
        return "%.2f GB".format(mb / 1024)
    }
}

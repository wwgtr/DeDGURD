package com.dedgurd.app.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Process
import java.util.concurrent.ConcurrentHashMap

data class AppItem(
    val pkg: String,
    val label: String,
    val uid: Int,
    val system: Boolean,
    val hasInternet: Boolean
)

object Apps {
    private val labelCache = ConcurrentHashMap<Int, String>()
    private val iconCache = ConcurrentHashMap<String, Drawable>()

    fun load(ctx: Context): List<AppItem> {
        val pm = ctx.packageManager
        val pkgs = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        return pkgs.mapNotNull { pi ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            if (pi.packageName == ctx.packageName) return@mapNotNull null
            AppItem(
                pkg = pi.packageName,
                label = ai.loadLabel(pm).toString(),
                uid = ai.uid,
                system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                hasInternet = pi.requestedPermissions?.contains("android.permission.INTERNET") == true
            )
        }.sortedBy { it.label.lowercase() }
    }

    fun icon(ctx: Context, pkg: String): Drawable? =
        iconCache[pkg] ?: runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()
            ?.also { iconCache[pkg] = it }

    fun labelForUid(ctx: Context, uid: Int): String {
        if (uid < 0) return when (uid) {
            -4 -> "تطبيقات محذوفة"; -5 -> "مشاركة الإنترنت (Hotspot)"; else -> "غير معروف"
        }
        labelCache[uid]?.let { return it }
        val pm = ctx.packageManager
        val label = when (uid) {
            Process.ROOT_UID -> "Root"
            Process.SYSTEM_UID -> "نظام أندرويد"
            else -> {
                val pkgs = pm.getPackagesForUid(uid)
                if (pkgs.isNullOrEmpty()) "UID $uid"
                else runCatching {
                    pm.getApplicationInfo(pkgs[0], 0).loadLabel(pm).toString() +
                        if (pkgs.size > 1) " (+${pkgs.size - 1})" else ""
                }.getOrDefault(pkgs[0])
            }
        }
        labelCache[uid] = label
        return label
    }

    fun packagesForUid(ctx: Context, uid: Int): Array<String> =
        ctx.packageManager.getPackagesForUid(uid) ?: emptyArray()
}

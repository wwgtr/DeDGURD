package com.dedgurd.app.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class AppItem(
    val pkg: String,
    val label: String,
    val uid: Int,
    val system: Boolean,
    val hasInternet: Boolean
)

/**
 * قائمة التطبيقات: تنعرض فوراً من نسخة محفوظة على القرص، وتتحدث بالخلفية.
 * الأيقونات تتحمل بشكل غير متزامن وتنحفظ بالذاكرة.
 */
object Apps {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _list = MutableStateFlow<List<AppItem>?>(null)
    val list: StateFlow<List<AppItem>?> = _list
    @Volatile private var refreshing = false
    private val labelCache = ConcurrentHashMap<Int, String>()
    private val icons = LruCache<String, ImageBitmap>(400)

    fun ensure(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        if (refreshing) return
        if (_list.value != null && !force) return
        refreshing = true
        scope.launch {
            try {
                val cache = File(app.cacheDir, "apps.tsv")
                if (_list.value == null && cache.exists()) {
                    runCatching { _list.value = readCache(cache) }
                }
                val fresh = query(app)
                _list.value = fresh
                runCatching { writeCache(cache, fresh) }
            } finally { refreshing = false }
        }
    }

    private fun query(ctx: Context): List<AppItem> {
        val pm = ctx.packageManager
        val me = ctx.packageName
        return pm.getInstalledApplications(0).asSequence()
            .filter { it.packageName != me }
            .map { ai ->
                AppItem(
                    pkg = ai.packageName,
                    label = ai.loadLabel(pm).toString(),
                    uid = ai.uid,
                    system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0,
                    hasInternet = pm.checkPermission("android.permission.INTERNET", ai.packageName) ==
                        PackageManager.PERMISSION_GRANTED
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    private fun readCache(f: File): List<AppItem> = f.readLines().mapNotNull {
        val p = it.split('\t')
        if (p.size < 5) null
        else AppItem(p[0], p[4], p[1].toInt(), p[2] == "1", p[3] == "1")
    }

    private fun writeCache(f: File, l: List<AppItem>) {
        f.writeText(l.joinToString("\n") {
            "${it.pkg}\t${it.uid}\t${if (it.system) 1 else 0}\t${if (it.hasInternet) 1 else 0}\t${it.label.replace('\t', ' ').replace('\n', ' ')}"
        })
    }

    fun cachedIcon(pkg: String): ImageBitmap? = icons.get(pkg)

    suspend fun icon(ctx: Context, pkg: String): ImageBitmap? {
        icons.get(pkg)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                ctx.packageManager.getApplicationIcon(pkg).toBitmap(88, 88).asImageBitmap()
            }.getOrNull()?.also { icons.put(pkg, it) }
        }
    }

    fun labelForUid(ctx: Context, uid: Int): String {
        labelCache[uid]?.let { return it }
        val pm = ctx.packageManager
        val label = when {
            uid == -1 -> "غير معروف"
            uid == Process.ROOT_UID -> "Root (نظام)"
            uid == Process.SYSTEM_UID -> "نظام أندرويد"
            uid == 1051 -> "خادم DNS للنظام"
            uid == 1073 -> "مكدس الشبكة"
            uid == 1013 -> "خادم الوسائط"
            uid == 1021 -> "خدمة الموقع (GPS)"
            uid == 9999 -> "النظام (nobody)"
            uid == -4 -> "تطبيقات محذوفة"
            uid == -5 -> "نقطة الاتصال (Hotspot)"
            uid < 0 -> "غير معروف"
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
        if (uid < 0) emptyArray() else ctx.packageManager.getPackagesForUid(uid) ?: emptyArray()

    fun invalidate(ctx: Context) {
        labelCache.clear()
        ensure(ctx, force = true)
    }
}

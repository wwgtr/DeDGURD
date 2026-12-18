package com.dedgurd.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest

/** صلاحية حساسة يملكها التطبيق. */
data class SensitivePerm(val key: String, val label: String, val weight: Int)

data class AppReport(
    val pkg: String,
    val version: String,
    val targetSdk: Int,
    val installer: String,
    val sideloaded: Boolean,
    val installed: Long,
    val updated: Long,
    val signature: String,
    val perms: List<SensitivePerm>,
    val special: List<String>,    // إمكانية الوصول، مستمع الإشعارات، مدير الجهاز...
    val totalPerms: Int
)

data class Score(val value: Int, val grade: String, val reasons: List<String>)

object AppInfo {
    private val sensitive = linkedMapOf(
        Manifest.permission.RECORD_AUDIO to SensitivePerm("mic", "المايكروفون", 14),
        Manifest.permission.CAMERA to SensitivePerm("cam", "الكاميرا", 12),
        Manifest.permission.ACCESS_FINE_LOCATION to SensitivePerm("loc", "الموقع الدقيق", 12),
        Manifest.permission.ACCESS_BACKGROUND_LOCATION to SensitivePerm("bgloc", "الموقع بالخلفية", 16),
        Manifest.permission.ACCESS_COARSE_LOCATION to SensitivePerm("cloc", "الموقع التقريبي", 6),
        Manifest.permission.READ_CONTACTS to SensitivePerm("contacts", "جهات الاتصال", 12),
        Manifest.permission.READ_SMS to SensitivePerm("sms", "قراءة الرسائل", 16),
        Manifest.permission.RECEIVE_SMS to SensitivePerm("rsms", "استلام الرسائل", 10),
        Manifest.permission.READ_CALL_LOG to SensitivePerm("calllog", "سجل المكالمات", 14),
        Manifest.permission.READ_PHONE_STATE to SensitivePerm("phone", "معلومات الهاتف", 5),
        Manifest.permission.READ_PHONE_NUMBERS to SensitivePerm("number", "رقم الهاتف", 8),
        Manifest.permission.READ_CALENDAR to SensitivePerm("cal", "التقويم", 6),
        Manifest.permission.BODY_SENSORS to SensitivePerm("body", "حساسات الجسم", 8),
        Manifest.permission.ACTIVITY_RECOGNITION to SensitivePerm("activity", "النشاط البدني", 4),
        "android.permission.READ_MEDIA_IMAGES" to SensitivePerm("img", "الصور", 8),
        "android.permission.READ_MEDIA_VIDEO" to SensitivePerm("vid", "الفيديوهات", 6),
        Manifest.permission.READ_EXTERNAL_STORAGE to SensitivePerm("storage", "الملفات والصور", 8),
        "android.permission.MANAGE_EXTERNAL_STORAGE" to SensitivePerm("allfiles", "كل الملفات", 14),
        "android.permission.QUERY_ALL_PACKAGES" to SensitivePerm("pkgs", "قائمة تطبيقاتك", 5),
        "android.permission.SYSTEM_ALERT_WINDOW" to SensitivePerm("overlay", "الظهور فوق التطبيقات", 6),
        "android.permission.PACKAGE_USAGE_STATS" to SensitivePerm("usage", "إحصائيات الاستخدام", 6)
    )

    fun report(ctx: Context, pkg: String): AppReport? = try { reportUnsafe(ctx, pkg) } catch (t: Throwable) {
        Crash.error("report:$pkg", t); null
    }

    private fun reportUnsafe(ctx: Context, pkg: String): AppReport? {
        val pm = ctx.packageManager
        val pi: PackageInfo = try {
            if (Build.VERSION.SDK_INT >= 33)
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of((PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES).toLong()))
            else @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES)
        } catch (_: Exception) { return null }

        val req = pi.requestedPermissions ?: emptyArray()
        val flags = pi.requestedPermissionsFlags ?: IntArray(0)
        val granted = ArrayList<SensitivePerm>()
        for (i in req.indices) {
            val sp = sensitive[req[i]] ?: continue
            val isGranted = i < flags.size && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            val special = req[i] == "android.permission.MANAGE_EXTERNAL_STORAGE" || req[i] == "android.permission.SYSTEM_ALERT_WINDOW" ||
                req[i] == "android.permission.QUERY_ALL_PACKAGES" || req[i] == "android.permission.PACKAGE_USAGE_STATS"
            if (isGranted || (special && req[i] == "android.permission.QUERY_ALL_PACKAGES")) granted += sp
        }

        // ملاحظة: من أندرويد 12، قراءة إعدادات النظام المخفية ترمي SecurityException وتطفي التطبيق،
        // فنستخدم الواجهات العامة فقط، وكل قراءة محمية.
        val special = ArrayList<String>()
        if (SystemState.accessibilityPkgs(ctx).contains(pkg)) special += "خدمة إمكانية الوصول (تقرأ الشاشة وتتحكم بيها)"
        if (SystemState.notificationListenerPkgs(ctx).contains(pkg)) special += "قراءة كل الإشعارات"
        if (SystemState.adminPkgs(ctx).contains(pkg)) special += "مدير الجهاز"
        if (SystemState.keyboardPkg(ctx) == pkg) special += "لوحة المفاتيح الافتراضية (تشوف كل شي تكتبه)"
        if (SystemState.smsPkg(ctx) == pkg) special += "تطبيق الرسائل الافتراضي (يقرأ كل الرسائل)"

        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName
            else @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg)
        }.getOrNull()
        val installerLabel = when (installer) {
            null -> "غير معروف (منصّب يدوياً)"
            "com.android.vending" -> "Google Play"
            "com.huawei.appmarket" -> "Huawei AppGallery"
            "com.sec.android.app.samsungapps" -> "Galaxy Store"
            "com.xiaomi.market", "com.xiaomi.mipicks" -> "Xiaomi GetApps"
            "org.fdroid.fdroid" -> "F-Droid"
            "com.google.android.packageinstaller", "com.android.packageinstaller" -> "منصّب من ملف APK"
            else -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(installer, 0)).toString() }.getOrDefault(installer)
        }
        val sideloaded = installer == null || installer.contains("packageinstaller")

        val sig = runCatching {
            val signers = pi.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
            val first = signers?.firstOrNull()?.toByteArray() ?: return@runCatching ""
            MessageDigest.getInstance("SHA-256").digest(first).joinToString(":") { "%02X".format(it) }.take(47)
        }.getOrDefault("")

        return AppReport(
            pkg = pkg,
            version = (pi.versionName ?: "?") + " (" + (if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else 0L) + ")",
            targetSdk = pi.applicationInfo?.targetSdkVersion ?: 0,
            installer = installerLabel,
            sideloaded = sideloaded,
            installed = pi.firstInstallTime,
            updated = pi.lastUpdateTime,
            signature = sig,
            perms = granted.distinctBy { it.key },
            special = special,
            totalPerms = req.size
        )
    }

    /** تقييم خصوصية من 100: يجمع الصلاحيات، المتتبعات، الاتصالات الخفية، والرفع بالخلفية. */
    fun score(r: AppReport?, s: AppStat?): Score {
        var v = 100
        val why = ArrayList<String>()
        val trackers = s?.trackers?.size ?: 0
        if (trackers > 0) { val p = minOf(trackers * 6, 30); v -= p; why += "$trackers جهة تتبع" }
        if (s != null && s.conns >= 5) {
            val ratio = s.hidden.toFloat() / s.conns
            if (ratio > 0.25f) { val p = (ratio * 25).toInt(); v -= p; why += "${(ratio * 100).toInt()}% من اتصالاته خفية" }
        }
        val bgMb = (s?.hiddenUp ?: 0) / 1048576.0
        if (bgMb >= 1) { val p = minOf((bgMb * 3).toInt(), 20); v -= p; why += "رفع %.1f ميگا بالخلفية".format(bgMb) }
        if ((s?.plain ?: 0) > 0) { v -= 8; why += "يرسل بيانات بدون تشفير" }
        if (r != null) {
            val pw = r.perms.sumOf { it.weight }
            val p = minOf(pw / 4, 20)
            if (p > 0) { v -= p; why += "صلاحيات حساسة: " + r.perms.take(4).joinToString("، ") { it.label } }
            if (r.special.isNotEmpty()) { v -= 15; why += r.special.first() }
            if (r.sideloaded) { v -= 3; why += "مو من متجر رسمي" }
            if (r.targetSdk in 1..27) { v -= 5; why += "مبني لأندرويد قديم" }
        }
        v = v.coerceIn(0, 100)
        val g = when { v >= 85 -> "A"; v >= 70 -> "B"; v >= 55 -> "C"; v >= 40 -> "D"; else -> "F" }
        return Score(v, g, why)
    }
}

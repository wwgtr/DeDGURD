package com.dedgurd.app.data

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale

/** 0 سليم، 1 معلومة، 2 تحذير، 3 خطر، 4 خطر شديد */
data class Finding(val text: String, val level: Int, val detail: String? = null)

data class DeviceCheck(val title: String, val value: String, val level: Int, val detail: String? = null)

data class AppScan(
    val pkg: String, val uid: Int, val label: String, val system: Boolean,
    val risk: Int, val findings: List<Finding>, val sdks: List<Sdks.Sdk>
)

data class ScanResult(val time: Long, val device: List<DeviceCheck>, val apps: List<AppScan>)

/** فحص الجهاز وكل التطبيقات بحثاً عن أي شي مخفي أو خطر. */
object Scanner {
    private val _result = MutableStateFlow<ScanResult?>(null)
    val result: StateFlow<ScanResult?> = _result
    private val _progress = MutableStateFlow(-1f)
    val progress: StateFlow<Float> = _progress

    private class Context2(
        val boot: Set<String>, val accDeclared: Set<String>, val nlDeclared: Set<String>,
        val vpnDeclared: Set<String>, val adminDeclared: Set<String>, val imeDeclared: Set<String>,
        val smsReceivers: Set<String>, val accOn: Set<String>, val nlOn: Set<String>, val adminOn: Set<String>,
        val keyboard: String?, val sms: String?, val dialer: String?
    )

    private fun gather(ctx: Context): Context2 {
        val pm = ctx.packageManager
        fun svc(a: String) = runCatching { pm.queryIntentServices(Intent(a), PackageManager.GET_META_DATA).map { it.serviceInfo.packageName }.toSet() }.getOrDefault(emptySet())
        fun rcv(a: String) = runCatching { pm.queryBroadcastReceivers(Intent(a), 0).map { it.activityInfo.packageName }.toSet() }.getOrDefault(emptySet())
        return Context2(
            boot = rcv(Intent.ACTION_BOOT_COMPLETED) + rcv("android.intent.action.LOCKED_BOOT_COMPLETED"),
            accDeclared = svc("android.accessibilityservice.AccessibilityService"),
            nlDeclared = svc("android.service.notification.NotificationListenerService"),
            vpnDeclared = svc("android.net.VpnService"),
            adminDeclared = rcv("android.app.action.DEVICE_ADMIN_ENABLED"),
            imeDeclared = svc("android.view.InputMethod"),
            smsReceivers = rcv("android.provider.Telephony.SMS_RECEIVED"),
            accOn = SystemState.accessibilityPkgs(ctx),
            nlOn = SystemState.notificationListenerPkgs(ctx),
            adminOn = SystemState.adminPkgs(ctx),
            keyboard = SystemState.keyboardPkg(ctx),
            sms = SystemState.smsPkg(ctx),
            dialer = SystemState.dialerPkg(ctx)
        )
    }

    private val known = setOf(
        // تطبيقات روت معروفة
        "com.topjohnwu.magisk", "eu.chainfire.supersu", "com.koushikdutta.superuser", "me.weishu.kernelsu",
        "io.github.huskydg.magisk", "com.noshufou.android.su", "com.kingroot.kinguser", "com.kingo.root"
    )

    suspend fun run(ctx: Context) = withContext(Dispatchers.IO) {
        try {
            _progress.value = 0f
            val g = gather(ctx)
            val device = device(ctx, g)
            val pm = ctx.packageManager
            val apps = pm.getInstalledApplications(0).filter { it.packageName != ctx.packageName }
            val out = ArrayList<AppScan>(apps.size)
            apps.forEachIndexed { i, ai ->
                runCatching { scanApp(ctx, ai, g) }.getOrNull()?.let { out += it }
                if (i % 8 == 0) _progress.value = (i + 1f) / apps.size
            }
            _result.value = ScanResult(System.currentTimeMillis(), device, out.sortedByDescending { it.risk })
        } catch (t: Throwable) {
            Crash.error("scan", t)
        } finally { _progress.value = -1f }
    }

    /** فحص تطبيق واحد (لصفحة التفاصيل). */
    suspend fun scanOne(ctx: Context, pkg: String): AppScan? = withContext(Dispatchers.IO) {
        runCatching {
            val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
            scanApp(ctx, ai, gather(ctx))
        }.onFailure { Crash.error("scanOne", it) }.getOrNull()
    }

    private fun pkgInfo(pm: PackageManager, pkg: String): PackageInfo? {
        val f = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or
            PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS
        return try {
            if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(f.toLong()))
            else @Suppress("DEPRECATION") pm.getPackageInfo(pkg, f)
        } catch (_: Throwable) {
            // تطبيقات ضخمة ممكن تتجاوز حد الـ Binder: نجرب بدون المكونات
            runCatching {
                if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
                else @Suppress("DEPRECATION") pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
            }.getOrNull()
        }
    }

    private fun granted(pi: PackageInfo, perm: String): Boolean {
        val req = pi.requestedPermissions ?: return false
        val fl = pi.requestedPermissionsFlags ?: return false
        val i = req.indexOf(perm)
        return i >= 0 && i < fl.size && (fl[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
    }

    private fun requested(pi: PackageInfo, perm: String) = pi.requestedPermissions?.contains(perm) == true

    private fun scanApp(ctx: Context, ai: ApplicationInfo, g: Context2): AppScan {
        val pm = ctx.packageManager
        val pkg = ai.packageName
        val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
        val pi = pkgInfo(pm, pkg)
        val f = ArrayList<Finding>()
        val internet = pi?.let { requested(it, "android.permission.INTERNET") } == true

        if (pkg in g.accOn) f += Finding("خدمة إمكانية الوصول مفعّلة", 4, "يگدر يقرأ كل شي بالشاشة، ويضغط ويكتب بدالك")
        else if (pkg in g.accDeclared && !system) f += Finding("يحتوي خدمة إمكانية وصول (غير مفعّلة)", 2)
        if (pkg in g.nlOn) f += Finding("يقرأ كل الإشعارات", 3, "يشوف رسائلك ورموز التحقق اللي توصل بالإشعارات")
        else if (pkg in g.nlDeclared && !system) f += Finding("يحتوي مستمع إشعارات (غير مفعّل)", 1)
        if (pkg in g.adminOn) f += Finding("مدير جهاز مفعّل", 4, "يگدر يقفل الجهاز أو يمسحه، وصعب حذفه")
        else if (pkg in g.adminDeclared && !system) f += Finding("يطلب صلاحية مدير الجهاز", 2)
        if (g.keyboard == pkg && !system) f += Finding("لوحة المفاتيح الحالية", 3, "يشوف كل حرف تكتبه، بضمنها كلمات السر")
        else if (pkg in g.imeDeclared && !system) f += Finding("لوحة مفاتيح بديلة", 1)
        if (g.sms == pkg && !system) f += Finding("تطبيق الرسائل الافتراضي", 2)
        if (pkg in g.smsReceivers && !system && g.sms != pkg) f += Finding("يستلم الرسائل النصية بالخفاء", 3, "يگدر يقرأ رموز التحقق (OTP)")
        if (pkg in g.vpnDeclared && !system) f += Finding("يحتوي خدمة VPN", 1, "يگدر يمرر كل إنترنت الجهاز من خلاله إذا وافقت")
        if (pkg in g.boot && !system) f += Finding("يشتغل تلقائياً مع إقلاع الجهاز", 1)

        val launcher = runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()
        if (launcher == null && !system) f += Finding("ما عنده أيقونة بالشاشة الرئيسية", 3, "تطبيق مخفي: يشتغل بدون ما تشوفه بقائمة التطبيقات")

        if (pi != null) {
            val mic = granted(pi, "android.permission.RECORD_AUDIO")
            val cam = granted(pi, "android.permission.CAMERA")
            val bgLoc = granted(pi, "android.permission.ACCESS_BACKGROUND_LOCATION")
            val sms = granted(pi, "android.permission.READ_SMS")
            val calls = granted(pi, "android.permission.READ_CALL_LOG")
            val contacts = granted(pi, "android.permission.READ_CONTACTS")
            if (internet && sms && !system) f += Finding("يقرأ الرسائل وعنده إنترنت", 3)
            if (internet && calls && !system) f += Finding("يقرأ سجل المكالمات وعنده إنترنت", 3)
            if (internet && bgLoc && !system) f += Finding("موقعك بالخلفية + إنترنت", 3)
            if (mic && pkg in g.boot && !system) f += Finding("مايكروفون + يشتغل مع الإقلاع", 3)
            if (cam && pkg in g.boot && !system) f += Finding("كاميرا + يشتغل مع الإقلاع", 2)
            if (contacts && internet && !system) f += Finding("جهات الاتصال + إنترنت", 1)
            if (requested(pi, "android.permission.REQUEST_INSTALL_PACKAGES") && !system) f += Finding("يگدر ينصب تطبيقات ثانية", 2)
            if (requested(pi, "android.permission.SYSTEM_ALERT_WINDOW") && !system) f += Finding("يطلب الظهور فوق التطبيقات", 1)
            if (requested(pi, "android.permission.QUERY_ALL_PACKAGES") && !system) f += Finding("يشوف قائمة كل تطبيقاتك", 1)
            if (requested(pi, "android.permission.PACKAGE_USAGE_STATS") && !system) f += Finding("يطلب إحصائيات استخدامك للتطبيقات", 1)
            if (requested(pi, "android.permission.BIND_DEVICE_ADMIN") && !system) f += Finding("مكون إدارة جهاز", 1)
            val days = (System.currentTimeMillis() - pi.firstInstallTime) / 86400_000L
            if (days < 7 && !system) f += Finding("منصّب قبل $days يوم", 1)
        }
        if ((ai.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) f += Finding("نسخة تطوير قابلة للتصحيح", 2)
        if ((ai.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0 && internet && !system)
            f += Finding("مسموحله يرسل بيانات بدون تشفير", 1)
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName
            else @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg)
        }.getOrNull()
        if (!system && (installer == null || installer.contains("packageinstaller"))) f += Finding("منصّب من خارج المتجر", 1)
        if (pkg in known) f += Finding("أداة روت", 3)

        val comps = ArrayList<String>()
        pi?.activities?.forEach { comps += it.name }
        pi?.services?.forEach { comps += it.name }
        pi?.receivers?.forEach { comps += it.name }
        pi?.providers?.forEach { comps += it.name }
        val sdks = Sdks.detect(comps)
        val trackers = sdks.count { it.tracker }
        if (trackers > 0) f += Finding("$trackers مكتبة تتبع/إعلانات مدمجة", if (trackers >= 6) 2 else 1, sdks.filter { it.tracker }.joinToString("، ") { it.name })

        val risk: Int = f.sumOf { fi -> val w: Int = when (fi.level) { 4 -> 40; 3 -> 18; 2 -> 7; 1 -> 2; else -> 0 }; w }
        return AppScan(pkg, ai.uid, ai.loadLabel(pm).toString(), system, risk, f.sortedByDescending { it.level }, sdks)
    }

    // ------------------------------------------------------------------ الجهاز

    private fun device(ctx: Context, g: Context2): List<DeviceCheck> {
        val out = ArrayList<DeviceCheck>()
        val pm = ctx.packageManager
        fun label(p: String) = runCatching { pm.getApplicationInfo(p, 0).loadLabel(pm).toString() }.getOrDefault(p)

        runCatching {
            val secure = ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure
            out += DeviceCheck("قفل الشاشة", if (secure) "مفعّل" else "غير مفعّل", if (secure) 0 else 3,
                if (secure) null else "أي واحد يمسك الجهاز يفتحه")
        }
        runCatching {
            val st = ctx.getSystemService(DevicePolicyManager::class.java).storageEncryptionStatus
            val ok = st == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE || st == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER
            out += DeviceCheck("تشفير التخزين", if (ok) "مفعّل" else "غير مفعّل", if (ok) 0 else 3)
        }
        runCatching {
            val patch = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(Build.VERSION.SECURITY_PATCH)
            val days = ((System.currentTimeMillis() - (patch?.time ?: 0)) / 86400_000L).toInt()
            out += DeviceCheck("تحديث الأمان", Build.VERSION.SECURITY_PATCH + "  (قبل $days يوم)",
                when { days > 365 -> 3; days > 180 -> 2; else -> 0 },
                if (days > 180) "الجهاز ناقصه تحديثات أمنية، ثغرات معروفة ممكن تنستغل" else null)
        }
        runCatching {
            val dev = Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
            out += DeviceCheck("خيارات المطور", if (dev) "مفعّلة" else "مطفأة", if (dev) 1 else 0)
        }
        runCatching {
            val adb = Settings.Global.getInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
            out += DeviceCheck("تصحيح USB (ADB)", if (adb) "مفعّل" else "مطفأ", if (adb) 2 else 0,
                if (adb) "أي حاسبة توصلها وتوافق عليها تگدر تتحكم بالجهاز" else null)
        }
        runCatching {
            val ks = KeyStore.getInstance("AndroidCAStore"); ks.load(null)
            val certs = ks.aliases().toList().filter { it.startsWith("user:") }.mapNotNull { ks.getCertificate(it) as? X509Certificate }
            val ours = certs.any { com.dedgurd.app.vpn.Mitm.isOurs(it) }
            if (ours) out += DeviceCheck("شهادة فحص DeDGURD", "منصّبة", 1, "شهادتك الخاصة لفحص HTTPS. مفتاحها داخل شريحة الأمان بجهازك فقط")
            val user = certs.filterNot { com.dedgurd.app.vpn.Mitm.isOurs(it) }.map {
                it.subjectX500Principal.name.split(",").firstOrNull { p -> p.trim().startsWith("CN=") }?.substringAfter("CN=") ?: it.subjectX500Principal.name
            }
            out += DeviceCheck("شهادات أمان مضافة يدوياً", if (user.isEmpty()) "لا يوجد" else "${user.size} شهادة",
                if (user.isEmpty()) 0 else 4,
                if (user.isEmpty()) null else "شهادة مضافة تسمح لجهة تفك تشفير اتصالاتك (HTTPS): " + user.joinToString("، "))
        }
        runCatching {
            val host = System.getProperty("http.proxyHost")
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            val p = cm.defaultProxy
            val proxy = p?.host ?: host
            out += DeviceCheck("بروكسي", proxy ?: "لا يوجد", if (proxy.isNullOrEmpty()) 0 else 3,
                if (proxy.isNullOrEmpty()) null else "اتصالاتك تمر عبر جهاز ثاني: $proxy:${p?.port ?: System.getProperty("http.proxyPort")}")
        }
        runCatching {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            @Suppress("DEPRECATION")
            val lp = cm.allNetworks.firstOrNull { n ->
                cm.getNetworkCapabilities(n)?.let { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } == true
            }?.let { cm.getLinkProperties(it) }
            if (lp != null) {
                val active = lp.isPrivateDnsActive
                val name = lp.privateDnsServerName
                out += DeviceCheck("DNS الخاص", if (!active) "مطفأ" else name ?: "تلقائي",
                    if (name != null) 2 else 0, if (name != null) "مضبوط على خادم يدوي، هذا يعطل فلترة DeDGURD" else null)
                val dns = lp.dnsServers.joinToString("، ") { it.hostAddress ?: "" }
                if (dns.isNotEmpty()) out += DeviceCheck("خوادم DNS للشبكة", dns, 1)
            }
        }
        // روت
        runCatching {
            val paths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/data/local/xbin/su", "/data/local/bin/su",
                "/system/sd/xbin/su", "/system/app/Superuser.apk", "/data/adb/magisk", "/data/adb/ksu")
            val su = paths.filter { runCatching { File(it).exists() }.getOrDefault(false) }
            val tools = known.filter { p -> runCatching { pm.getApplicationInfo(p, 0); true }.getOrDefault(false) }
            val testKeys = Build.TAGS?.contains("test-keys") == true
            val rooted = su.isNotEmpty() || tools.isNotEmpty() || testKeys
            out += DeviceCheck("الروت", if (rooted) "مكتشف" else "غير مكتشف", if (rooted) 3 else 0,
                if (rooted) (su + tools.map { label(it) } + if (testKeys) listOf("test-keys") else emptyList()).joinToString("، ") else null)
        }
        runCatching {
            val st = prop("ro.boot.verifiedbootstate")
            val locked = prop("ro.boot.flash.locked")
            if (st.isNotEmpty() || locked.isNotEmpty()) {
                val unlocked = st == "orange" || locked == "0"
                out += DeviceCheck("قفل البوتلودر", if (unlocked) "مفتوح" else "مقفول", if (unlocked) 3 else 0,
                    "verifiedbootstate=$st" + if (locked.isNotEmpty()) "  flash.locked=$locked" else "")
            }
        }
        // خدمات حساسة مفعّلة
        val acc = g.accOn.filter { it != ctx.packageName }
        out += DeviceCheck("خدمات إمكانية الوصول المفعّلة", if (acc.isEmpty()) "لا يوجد" else acc.joinToString("، ") { label(it) },
            if (acc.isEmpty()) 0 else 3, if (acc.isEmpty()) null else "هذي التطبيقات تگدر تقرأ الشاشة وتتحكم بالجهاز")
        out += DeviceCheck("قراءة الإشعارات", if (g.nlOn.isEmpty()) "لا يوجد" else g.nlOn.joinToString("، ") { label(it) },
            if (g.nlOn.isEmpty()) 0 else 2)
        out += DeviceCheck("مديرو الجهاز", if (g.adminOn.isEmpty()) "لا يوجد" else g.adminOn.joinToString("، ") { label(it) },
            if (g.adminOn.any { !isSystem(pm, it) }) 3 else 0)
        g.keyboard?.let { out += DeviceCheck("لوحة المفاتيح", label(it), if (isSystem(pm, it)) 0 else 1) }
        g.sms?.let { out += DeviceCheck("تطبيق الرسائل", label(it), if (isSystem(pm, it)) 0 else 1) }
        g.dialer?.let { out += DeviceCheck("تطبيق الاتصال", label(it), if (isSystem(pm, it)) 0 else 1) }
        out += DeviceCheck("الجهاز", Build.MANUFACTURER + " " + Build.MODEL + "  •  أندرويد " + Build.VERSION.RELEASE, 1)
        return out
    }

    private fun isSystem(pm: PackageManager, p: String) = runCatching {
        (pm.getApplicationInfo(p, 0).flags and ApplicationInfo.FLAG_SYSTEM) != 0
    }.getOrDefault(false)

    private fun prop(name: String): String = runCatching {
        val p = ProcessBuilder("getprop", name).redirectErrorStream(true).start()
        val v = p.inputStream.bufferedReader().readText().trim()
        p.waitFor(); v
    }.getOrDefault("")
}

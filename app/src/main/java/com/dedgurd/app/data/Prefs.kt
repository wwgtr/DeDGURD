package com.dedgurd.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** الإعدادات وقواعد الحظر. أي تغيير يرفع [version] فالخدمة والواجهة يتحدثون فوراً. */
object Prefs {
    private lateinit var sp: SharedPreferences
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    const val K_WIFI = "block_wifi"
    const val K_DATA = "block_data"
    const val K_SCREEN = "block_screen_off"
    const val K_LOCK_ALLOW = "lockdown_allow"
    const val K_DOMAINS = "custom_domains"
    const val K_ALLOW_DOMAINS = "allow_domains"
    const val K_IPS = "blocked_ips"
    /** حظر التطبيق لما يكون بالخلفية (مو ظاهر على الشاشة). */
    const val K_BG = "block_background"
    /** حظر نطاقات التتبع داخل هذا التطبيق فقط. */
    const val K_TRACKERS = "block_trackers_in_app"
    /** ميزانيات البيانات: "pkg|mobileMB|wifiMB". */
    const val K_BUDGETS = "budgets"
    /** الجداول: "pkg|days(bitmask 0=الأحد)|startMin|endMin". */
    const val K_SCHED = "schedules"
    /** سياج النطاقات: التطبيق يتعلم جهاته وبعدين ينقفل عليها. */
    const val K_FENCE = "fence"
    /** منع الوصول للشبكة المحلية (الراوتر وأجهزة البيت). */
    const val K_NOLAN = "no_lan"
    /** فك تشفير HTTPS لهذا التطبيق. */
    const val K_MITM = "mitm_apps"
    /** دول محظورة للكل (رموز). */
    const val K_CC = "blocked_cc"
    /** دول محظورة لتطبيق: "pkg|CC". */
    const val K_APP_CC = "app_blocked_cc"
    /** شبكات (ASN) محظورة للكل. */
    const val K_ASN = "blocked_asn"
    private const val K_SEEN = "seen_uids"

    fun init(ctx: Context) { sp = ctx.getSharedPreferences("dedgurd", Context.MODE_PRIVATE) }
    fun bump() { _version.value = _version.value + 1 }

    fun set(key: String): Set<String> = sp.getStringSet(key, emptySet())!!.toSet()
    fun has(key: String, v: String) = v in set(key)

    fun toggle(key: String, v: String, on: Boolean) = edit(key, listOf(v), on)

    fun edit(key: String, values: Collection<String>, on: Boolean) {
        val s = set(key).toMutableSet()
        if (on) s.addAll(values) else s.removeAll(values.toSet())
        sp.edit().putStringSet(key, s).apply(); bump()
    }

    /** حظر/سماح كامل لتطبيق (واي فاي + بيانات، وبوضع الإغلاق يشيله من قائمة السماح). */
    fun blockApp(pkgs: Collection<String>, block: Boolean) {
        val w = set(K_WIFI).toMutableSet(); val d = set(K_DATA).toMutableSet(); val l = set(K_LOCK_ALLOW).toMutableSet()
        if (block) { w.addAll(pkgs); d.addAll(pkgs); l.removeAll(pkgs.toSet()) }
        else { w.removeAll(pkgs.toSet()); d.removeAll(pkgs.toSet()); l.addAll(pkgs) }
        sp.edit().putStringSet(K_WIFI, w).putStringSet(K_DATA, d).putStringSet(K_LOCK_ALLOW, l).apply(); bump()
    }

    private fun b(k: String, def: Boolean) = sp.getBoolean(k, def)
    private fun put(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply(); bump() }

    var enabled: Boolean get() = b("enabled", false); set(v) = put("enabled", v)
    var adBlock: Boolean get() = b("adblock", true); set(v) = put("adblock", v)
    var startOnBoot: Boolean get() = b("boot", true); set(v) = put("boot", v)
    /** وضع الإغلاق: كل التطبيقات محظورة عدا المسموح بيها صراحة. */
    var lockdown: Boolean get() = b("lockdown", false); set(v) = put("lockdown", v)
    /** قطع الإنترنت عن الجهاز كله. */
    var killAll: Boolean get() = b("kill_all", false); set(v) = put("kill_all", v)
    var blockQuic: Boolean get() = b("block_quic", true); set(v) = put("block_quic", v)
    var blockDoh: Boolean get() = b("block_doh", true); set(v) = put("block_doh", v)
    var blockIpv6: Boolean get() = b("block_ipv6", false); set(v) = put("block_ipv6", v)
    var notifyNew: Boolean get() = b("notify_new", true); set(v) = put("notify_new", v)
    var notifyHidden: Boolean get() = b("notify_hidden", false); set(v) = put("notify_hidden", v)

    var pcap: Boolean get() = b("pcap", false); set(v) = put("pcap", v)
    var alertUpload: Boolean get() = b("alert_upload", true); set(v) = put("alert_upload", v)
    var alertCountry: Boolean get() = b("alert_country", true); set(v) = put("alert_country", v)
    var alertSuspicious: Boolean get() = b("alert_susp", true); set(v) = put("alert_susp", v)

    var xrayDuration: Int get() = i("xray_sec", 60); set(v) = putI("xray_sec", v)
    /** مستوى قائمة الإعلانات (0 أساسي ... 4 أقصى). */
    var blockLevel: Int get() = i("block_level", 1); set(v) = putI("block_level", v)
    var blockThreats: Boolean get() = b("block_threats", true); set(v) = put("block_threats", v)
    var autoBlockSuspicious: Boolean get() = b("auto_block_susp", false); set(v) = put("auto_block_susp", v)
    var blockHiddenName: Boolean get() = b("block_hidden_name", false); set(v) = put("block_hidden_name", v)
    var blockTor: Boolean get() = b("block_tor", false); set(v) = put("block_tor", v)
    var detectLeaks: Boolean get() = b("detect_leaks", true); set(v) = put("detect_leaks", v)
    var mitmEnabled: Boolean get() = b("mitm", false); set(v) = put("mitm", v)
    var fenceDays: Int get() = i("fence_days", 3); set(v) = putI("fence_days", v)
    var rootGranted: Boolean get() = b("root_granted", false); set(v) = put("root_granted", v)
    /** إعدادات الصلاحيات المتقدمة (مفتاح -> قيمة) */
    fun pflag(k: String, def: Boolean = false) = b("p_$k", def)
    fun setPflag(k: String, v: Boolean) = put("p_$k", v)
    fun pstr(k: String, def: String = "") = sp.getString("p_$k", def) ?: def
    fun setPstr(k: String, v: String) { sp.edit().putString("p_$k", v).apply(); bump() }
    const val K_SYS_FW = "sys_fw_apps"        // جدار النظام (شيزوكو)
    const val K_BG_DATA = "bg_data_restrict"   // منع بيانات الخلفية
    const val K_BG_RUN = "bg_run_block"        // منع العمل بالخلفية
    const val K_SUSPENDED = "suspended_apps"
    const val K_ROAM = "block_roaming"
    const val K_TETHER = "block_tether"
    const val K_SSID = "block_ssid"            // "pkg|ssid"
    const val K_SPEED = "speed_limit"          // "pkg|kbps"
    const val K_TOR_ROUTE = "tor_route"
    const val K_SYS_UIDS = "block_sys_uids"    // uid أرقام لعمليات النظام
    var lastAutoUpdate: Long
        get() = sp.getLong("last_auto_update", 0L)
        set(v) { sp.edit().putLong("last_auto_update", v).apply() }
    var lockOnLaunch: Boolean get() = b("lock_launch", true); set(v) = put("lock_launch", v)
    var biometric: Boolean get() = b("biometric", true); set(v) = put("biometric", v)

    /** يستبدل كل قيم مفتاح معيّن تبدأ بـ "pkg|" بقيمة جديدة (أو يحذفها إذا null). */
    fun replacePkgEntry(key: String, pkg: String, value: String?) {
        val s = set(key).filterNot { it.startsWith("$pkg|") }.toMutableSet()
        if (value != null) s.add(value)
        sp.edit().putStringSet(key, s).apply(); bump()
    }

    fun putEntry(key: String, value: String) { val s = set(key).toMutableSet(); s.add(value); sp.edit().putStringSet(key, s).apply(); bump() }
    fun removeEntry(key: String, value: String) { val s = set(key).toMutableSet(); s.remove(value); sp.edit().putStringSet(key, s).apply(); bump() }

    // ---------------- القفل (الرمز ينحفظ مملّح ومشفّر، مو كنص)
    fun pinSet() = sp.getString("pin_hash", null) != null

    fun setPin(pin: String?) {
        if (pin == null) { sp.edit().remove("pin_hash").remove("pin_salt").apply(); bump(); return }
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        sp.edit().putString("pin_salt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
            .putString("pin_hash", hashPin(pin, salt)).putInt("pin_fail", 0).putLong("pin_until", 0).apply(); bump()
    }

    private fun hashPin(pin: String, salt: ByteArray): String {
        val spec = javax.crypto.spec.PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)
        val k = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return android.util.Base64.encodeToString(k, android.util.Base64.NO_WRAP)
    }

    /** وقت انتهاء القفل المؤقت بعد محاولات خاطئة (0 = مو مقفول). */
    fun pinLockedUntil(): Long = sp.getLong("pin_until", 0).let { if (it > System.currentTimeMillis()) it else 0L }

    /** يتحقق من الرمز. بعد 5 محاولات خاطئة يقفل 30 ثانية، وتتضاعف المدة. */
    fun checkPin(pin: String): Boolean {
        if (pinLockedUntil() > 0) return false
        val salt = android.util.Base64.decode(sp.getString("pin_salt", "") ?: "", android.util.Base64.NO_WRAP)
        val ok = java.security.MessageDigest.isEqual(
            hashPin(pin, salt).toByteArray(), (sp.getString("pin_hash", "") ?: "").toByteArray())
        if (ok) { sp.edit().putInt("pin_fail", 0).apply(); return true }
        val f = sp.getInt("pin_fail", 0) + 1
        val e = sp.edit().putInt("pin_fail", f)
        if (f >= 5) e.putLong("pin_until", System.currentTimeMillis() + 30_000L * (1L shl minOf(f - 5, 6)))
        e.apply()
        return false
    }

    fun pinFails() = sp.getInt("pin_fail", 0)

    private fun i(k: String, def: Int) = sp.getInt(k, def)
    private fun putI(k: String, v: Int) { sp.edit().putInt(k, v).apply(); bump() }
    var uploadMb: Int get() = i("upload_mb", 5); set(v) = putI("upload_mb", v)
    var historyDays: Int get() = i("history_days", 30); set(v) = putI("history_days", v)

    var upstreamDns: String
        get() = sp.getString("upstream", "1.1.1.1, 1.0.0.1")!!
        set(v) { sp.edit().putString("upstream", v.trim()).apply(); bump() }

    var hostsUrl: String
        get() = sp.getString("hosts_url", "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts")!!
        set(v) { sp.edit().putString("hosts_url", v.trim()).apply(); bump() }

    fun cleanDomain(d: String) = d.trim().lowercase().removePrefix("*.").removePrefix("http://")
        .removePrefix("https://").substringBefore('/').trimEnd('.')

    fun blockDomain(d: String) {
        val c = cleanDomain(d); if (c.isEmpty()) return
        val s = set(K_DOMAINS).toMutableSet().apply { add(c) }
        val a = set(K_ALLOW_DOMAINS).toMutableSet().apply { remove(c) }
        sp.edit().putStringSet(K_DOMAINS, s).putStringSet(K_ALLOW_DOMAINS, a).apply(); bump()
    }

    fun allowDomain(d: String) {
        val c = cleanDomain(d); if (c.isEmpty()) return
        val a = set(K_ALLOW_DOMAINS).toMutableSet().apply { add(c) }
        val s = set(K_DOMAINS).toMutableSet().apply { remove(c) }
        sp.edit().putStringSet(K_ALLOW_DOMAINS, a).putStringSet(K_DOMAINS, s).apply(); bump()
    }

    /** يرجع true أول مرة يشوف بيها هذا الـ UID. */
    fun markSeen(uid: Int): Boolean {
        val s = set(K_SEEN)
        if (uid.toString() in s) return false
        sp.edit().putStringSet(K_SEEN, s + uid.toString()).apply()
        return true
    }

    fun seenCount() = set(K_SEEN).size

    /** وقت أول تشغيل للحماية. */
    val firstRun: Long
        get() {
            val v = sp.getLong("first_run", 0L)
            if (v != 0L) return v
            val now = System.currentTimeMillis()
            sp.edit().putLong("first_run", now).apply()
            return now
        }
}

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
    private const val K_SEEN = "seen_uids"

    fun init(ctx: Context) { sp = ctx.getSharedPreferences("dedgurd", Context.MODE_PRIVATE) }
    private fun bump() { _version.value = _version.value + 1 }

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

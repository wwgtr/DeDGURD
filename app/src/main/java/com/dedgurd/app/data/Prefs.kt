package com.dedgurd.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Mode { STRICT, FILTER }

/** كل إعدادات التطبيق وقواعد الحظر. أي تغيير يرفع [version] حتى الواجهة والخدمة يتحدثون. */
object Prefs {
    private lateinit var sp: SharedPreferences
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    private const val K_WIFI = "block_wifi"
    private const val K_DATA = "block_data"
    private const val K_SCREEN = "block_screen_off"
    private const val K_DOMAINS = "custom_domains"
    private const val K_ALLOW_DOMAINS = "allow_domains"

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("dedgurd", Context.MODE_PRIVATE)
    }

    private fun bump() { _version.value = _version.value + 1 }

    private fun set(key: String): Set<String> = sp.getStringSet(key, emptySet())!!.toSet()
    private fun toggle(key: String, pkg: String, on: Boolean) {
        val s = set(key).toMutableSet()
        if (on) s.add(pkg) else s.remove(pkg)
        sp.edit().putStringSet(key, s).apply()
        bump()
    }

    fun blockedWifi(): Set<String> = set(K_WIFI)
    fun blockedData(): Set<String> = set(K_DATA)
    fun blockedScreenOff(): Set<String> = set(K_SCREEN)
    fun setBlockWifi(pkg: String, on: Boolean) = toggle(K_WIFI, pkg, on)
    fun setBlockData(pkg: String, on: Boolean) = toggle(K_DATA, pkg, on)
    fun setBlockScreenOff(pkg: String, on: Boolean) = toggle(K_SCREEN, pkg, on)

    fun setBlockBoth(pkgs: Collection<String>, on: Boolean) {
        val w = set(K_WIFI).toMutableSet(); val d = set(K_DATA).toMutableSet()
        if (on) { w.addAll(pkgs); d.addAll(pkgs) } else { w.removeAll(pkgs.toSet()); d.removeAll(pkgs.toSet()) }
        sp.edit().putStringSet(K_WIFI, w).putStringSet(K_DATA, d).apply()
        bump()
    }

    /** الحزم المحظورة حسب الشبكة الحالية وحالة الشاشة. */
    fun blockedNow(onWifi: Boolean, screenOn: Boolean): Set<String> {
        val out = HashSet<String>()
        out.addAll(if (onWifi) blockedWifi() else blockedData())
        if (!screenOn) out.addAll(blockedScreenOff())
        return out
    }

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) { sp.edit().putBoolean("enabled", v).apply(); bump() }

    var mode: Mode
        get() = runCatching { Mode.valueOf(sp.getString("mode", Mode.FILTER.name)!!) }.getOrDefault(Mode.FILTER)
        set(v) { sp.edit().putString("mode", v.name).apply(); bump() }

    var adBlock: Boolean
        get() = sp.getBoolean("adblock", true)
        set(v) { sp.edit().putBoolean("adblock", v).apply(); bump() }

    var startOnBoot: Boolean
        get() = sp.getBoolean("boot", true)
        set(v) { sp.edit().putBoolean("boot", v).apply(); bump() }

    var upstreamDns: String
        get() = sp.getString("upstream", "1.1.1.1")!!
        set(v) { sp.edit().putString("upstream", v.trim()).apply(); bump() }

    var hostsUrl: String
        get() = sp.getString("hosts_url",
            "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts")!!
        set(v) { sp.edit().putString("hosts_url", v.trim()).apply(); bump() }

    fun customDomains(): Set<String> = set(K_DOMAINS)
    fun allowDomains(): Set<String> = set(K_ALLOW_DOMAINS)

    fun addCustomDomain(d: String) {
        val clean = d.trim().lowercase().removePrefix("*.").trimEnd('.')
        if (clean.isEmpty()) return
        val s = set(K_DOMAINS).toMutableSet(); s.add(clean)
        val a = set(K_ALLOW_DOMAINS).toMutableSet(); a.remove(clean)
        sp.edit().putStringSet(K_DOMAINS, s).putStringSet(K_ALLOW_DOMAINS, a).apply(); bump()
    }
    fun removeCustomDomain(d: String) {
        val s = set(K_DOMAINS).toMutableSet(); s.remove(d)
        sp.edit().putStringSet(K_DOMAINS, s).apply(); bump()
    }
    fun addAllowDomain(d: String) {
        val clean = d.trim().lowercase().trimEnd('.')
        if (clean.isEmpty()) return
        val a = set(K_ALLOW_DOMAINS).toMutableSet(); a.add(clean)
        val s = set(K_DOMAINS).toMutableSet(); s.remove(clean)
        sp.edit().putStringSet(K_ALLOW_DOMAINS, a).putStringSet(K_DOMAINS, s).apply(); bump()
    }
    fun removeAllowDomain(d: String) {
        val a = set(K_ALLOW_DOMAINS).toMutableSet(); a.remove(d)
        sp.edit().putStringSet(K_ALLOW_DOMAINS, a).apply(); bump()
    }
}

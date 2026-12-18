package com.dedgurd.app.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * ميزات تحتاج شيزوكو أو روت (مستوى shell). كل دالة ترجع رسالة واضحة بالنتيجة،
 * وكل اسم حزمة يتفحص قبل ما يدخل بأمر حتى ما يصير حقن أوامر.
 */
object Powers {
    private val myPkg get() = "com.dedgurd.app"

    private fun msg(r: Priv.Result, ok: String) = if (r.ok) ok else "فشل: " + (r.err.ifBlank { r.out }).trim().take(200)

    // ------------------------------------------------------------ 1-2 جدار النظام بدون VPN
    private var chainSupport: Boolean? = null

    suspend fun systemFirewallSupported(): Boolean {
        chainSupport?.let { return it }
        if (Build.VERSION.SDK_INT < 33) return false.also { chainSupport = it }
        val r = Priv.sh("cmd connectivity help 2>&1 | grep -c set-package-networking-enabled")
        return (r.out.trim().toIntOrNull() ?: 0 > 0).also { chainSupport = it }
    }

    /** يطبّق جدار النظام: التطبيقات المحددة ينقطع عنها النت من النظام نفسه. */
    suspend fun syncSystemFirewall(): String {
        if (!systemFirewallSupported()) return "نظامك ما يدعم جدار النظام (يحتاج أندرويد 13+)"
        val want = Prefs.set(Prefs.K_SYS_FW).filter(Priv::safePkg)
        val sb = StringBuilder("cmd connectivity set-chain3-enabled ${want.isNotEmpty()};")
        val prev = Prefs.pstr("sys_fw_applied").split(',').filter { it.isNotBlank() && Priv.safePkg(it) }
        for (p in prev - want.toSet()) sb.append("cmd connectivity set-package-networking-enabled true $p;")
        for (p in want) sb.append("cmd connectivity set-package-networking-enabled false $p;")
        val r = Priv.sh(sb.toString())
        if (r.ok) Prefs.setPstr("sys_fw_applied", want.joinToString(","))
        return msg(r, "جدار النظام: ${want.size} تطبيق مقطوع")
    }

    // ------------------------------------------------------------ 3 بيانات الخلفية
    suspend fun setBackgroundData(uid: Int, restrict: Boolean): String {
        val r = Priv.sh("cmd netpolicy ${if (restrict) "add" else "remove"} restrict-background-blacklist $uid")
        return msg(r, if (restrict) "انمنعت بيانات الخلفية" else "رجعت بيانات الخلفية")
    }

    suspend fun setDataSaver(on: Boolean) = msg(Priv.sh("cmd netpolicy set restrict-background $on"), if (on) "توفير البيانات مفعّل" else "توفير البيانات مطفأ")

    // ------------------------------------------------------------ 4 العمل بالخلفية
    suspend fun setBackgroundRun(pkg: String, block: Boolean): String {
        if (!Priv.safePkg(pkg)) return "اسم غير صالح"
        val m = if (block) "ignore" else "allow"
        val r = Priv.sh("cmd appops set $pkg RUN_ANY_IN_BACKGROUND $m; cmd appops set $pkg RUN_IN_BACKGROUND $m")
        return msg(r, if (block) "انمنع من العمل بالخلفية" else "رجع يشتغل بالخلفية")
    }

    // ------------------------------------------------------------ 5 تجميد
    suspend fun suspend(pkg: String, on: Boolean): String {
        if (!Priv.safePkg(pkg) || pkg == myPkg) return "اسم غير صالح"
        val r = Priv.sh("pm ${if (on) "suspend" else "unsuspend"} $pkg")
        if (r.ok) Prefs.toggle(Prefs.K_SUSPENDED, pkg, on)
        return msg(r, if (on) "انجمد التطبيق" else "رجع التطبيق")
    }

    // ------------------------------------------------------------ 6 إيقاف إجباري
    suspend fun forceStop(pkg: String): String {
        if (!Priv.safePkg(pkg) || pkg == myPkg) return "اسم غير صالح"
        return msg(Priv.sh("am force-stop $pkg"), "انوقف إجبارياً")
    }

    // ------------------------------------------------------------ 7 حذف تطبيقات النظام
    suspend fun removeForUser(pkg: String): String {
        if (!Priv.safePkg(pkg) || pkg == myPkg) return "اسم غير صالح"
        return msg(Priv.sh("pm uninstall -k --user 0 $pkg"), "انحذف للمستخدم (يرجع بإعادة ضبط المصنع أو زر الاستعادة)")
    }

    suspend fun restoreForUser(pkg: String): String {
        if (!Priv.safePkg(pkg)) return "اسم غير صالح"
        return msg(Priv.sh("cmd package install-existing $pkg"), "رجع التطبيق")
    }

    // ------------------------------------------------------------ 8 زر الطوارئ
    suspend fun panic(on: Boolean): String {
        val r = if (on) Priv.sh("svc wifi disable; svc data disable; svc bluetooth disable 2>/dev/null; cmd connectivity airplane-mode enable 2>/dev/null; true")
        else Priv.sh("cmd connectivity airplane-mode disable 2>/dev/null; svc wifi enable; svc data enable; true")
        return msg(r, if (on) "انقطعت كل الشبكات" else "رجعت الشبكات")
    }

    // ------------------------------------------------------------ 9-12 إعدادات النظام
    suspend fun alwaysOnVpn(on: Boolean): String {
        val r = if (on) Priv.sh("settings put secure always_on_vpn_app $myPkg; settings put secure always_on_vpn_lockdown 1")
        else Priv.sh("settings delete secure always_on_vpn_app; settings put secure always_on_vpn_lockdown 0")
        return msg(r, if (on) "VPN دائم + حظر بدونه مفعّل" else "انطفى VPN الدائم")
    }

    suspend fun privateDns(mode: String, host: String = ""): String {
        val cmd = when (mode) {
            "off" -> "settings put global private_dns_mode off"
            "auto" -> "settings put global private_dns_mode opportunistic"
            else -> if (!host.matches(Regex("[A-Za-z0-9.-]+"))) return "اسم خادم غير صالح"
            else "settings put global private_dns_specifier $host; settings put global private_dns_mode hostname"
        }
        return msg(Priv.sh(cmd), "انضبط DNS الخاص")
    }

    /** فحص الاتصال (Captive portal): google / grapheneos / off */
    suspend fun connectivityCheck(mode: String): String {
        val cmd = when (mode) {
            "off" -> "settings put global captive_portal_mode 0"
            "graphene" -> "settings put global captive_portal_mode 1; " +
                "settings put global captive_portal_http_url http://connectivitycheck.grapheneos.network/generate_204; " +
                "settings put global captive_portal_https_url https://connectivitycheck.grapheneos.network/generate_204; " +
                "settings put global captive_portal_fallback_url http://grapheneos.online/gen_204; " +
                "settings put global captive_portal_other_fallback_urls http://grapheneos.online/generate_204"
            else -> "settings put global captive_portal_mode 1; settings delete global captive_portal_http_url; " +
                "settings delete global captive_portal_https_url; settings delete global captive_portal_fallback_url; " +
                "settings delete global captive_portal_other_fallback_urls"
        }
        return msg(Priv.sh(cmd), "انضبط فحص الاتصال")
    }

    suspend fun ntp(server: String?): String {
        val r = if (server == null) Priv.sh("settings delete global ntp_server")
        else if (!server.matches(Regex("[A-Za-z0-9.-]+"))) return "اسم غير صالح"
        else Priv.sh("settings put global ntp_server $server")
        return msg(r, "انضبط خادم الوقت")
    }

    // ------------------------------------------------------------ 13 منح صلاحيات DeDGURD
    suspend fun selfGrant(): String {
        val r = Priv.sh("appops set $myPkg GET_USAGE_STATS allow; pm grant $myPkg android.permission.READ_LOGS; " +
            "pm grant $myPkg android.permission.WRITE_SECURE_SETTINGS; pm grant $myPkg android.permission.POST_NOTIFICATIONS 2>/dev/null; " +
            "cmd deviceidle whitelist +$myPkg; true")
        return msg(r, "انمنحت الصلاحيات: الاستخدام، السجلات، الإعدادات الآمنة، واستثناء توفير البطارية")
    }

    // ------------------------------------------------------------ 14 سحب إمكانية الوصول / الإشعارات
    suspend fun revokeAccessibility(pkg: String): String {
        if (!Priv.safePkg(pkg)) return "اسم غير صالح"
        val cur = Priv.sh("settings get secure enabled_accessibility_services").out.trim()
        val kept = cur.split(':').filter { it.isNotBlank() && it != "null" && !it.startsWith("$pkg/") }
        val v = kept.joinToString(":")
        val r = if (v.isEmpty()) Priv.sh("settings delete secure enabled_accessibility_services")
        else Priv.sh("settings put secure enabled_accessibility_services " + Priv.q(v))
        return msg(r, "انسحبت إمكانية الوصول")
    }

    suspend fun revokeNotificationListener(ctx: Context, pkg: String): String {
        if (!Priv.safePkg(pkg)) return "اسم غير صالح"
        val comps = runCatching {
            ctx.packageManager.queryIntentServices(android.content.Intent("android.service.notification.NotificationListenerService"), 0)
                .filter { it.serviceInfo.packageName == pkg }.map { "$pkg/${it.serviceInfo.name}" }
        }.getOrDefault(emptyList())
        if (comps.isEmpty()) return "ما عنده مستمع إشعارات"
        val r = Priv.sh(comps.joinToString("; ") { "cmd notification disallow_listener " + Priv.q(it) })
        return msg(r, "انسحبت قراءة الإشعارات")
    }

    // ------------------------------------------------------------ 15-16 سجل الحساسات
    data class OpEvent(val pkg: String, val op: String, val time: Long, val durationMs: Long)

    val opNames = mapOf("RECORD_AUDIO" to "المايكروفون", "CAMERA" to "الكاميرا", "FINE_LOCATION" to "الموقع الدقيق",
        "COARSE_LOCATION" to "الموقع التقريبي", "READ_CLIPBOARD" to "الحافظة", "READ_CONTACTS" to "جهات الاتصال",
        "READ_SMS" to "الرسائل", "READ_CALL_LOG" to "سجل المكالمات", "PHONE_CALL_MICROPHONE" to "مايك المكالمات")

    private val _ops = MutableStateFlow<List<OpEvent>>(emptyList())
    val ops: StateFlow<List<OpEvent>> = _ops

    /** يحول "+1h2m3s400ms" أو "-1h2m3s" لملي ثانية. */
    fun parseDur(s: String): Long {
        var total = 0L
        Regex("(\\d+)(d|h|ms|m|s)").findAll(s).forEach { m ->
            val v = m.groupValues[1].toLong()
            total += when (m.groupValues[2]) { "d" -> v * 86400_000; "h" -> v * 3600_000; "m" -> v * 60_000; "s" -> v * 1000; else -> v }
        }
        return total
    }

    /** يقرأ آخر استخدام للحساسات لكل التطبيقات. يدعم صيغ مختلفة حسب نسخة أندرويد. */
    suspend fun pollOps(): List<OpEvent> {
        val now = System.currentTimeMillis()
        val out = ArrayList<OpEvent>()
        for (op in listOf("RECORD_AUDIO", "CAMERA", "FINE_LOCATION", "READ_CLIPBOARD")) {
            val r = Priv.sh("dumpsys appops --op $op", 25)
            if (!r.ok) continue
            var pkg: String? = null
            for (line in r.out.lineSequence()) {
                val t = line.trim()
                Regex("^Package ([A-Za-z0-9_.]+):").find(t)?.let { pkg = it.groupValues[1] }
                val p = pkg ?: continue
                // صيغة حديثة: "Access: [fg-s] 2024-01-01 10:00:00.000 (-1h2m3s4ms) duration=+5s"
                Regex("\\(-([0-9dhms]+)\\)").find(t)?.let { m ->
                    if (t.contains("Access") || t.contains("time=")) {
                        val ago = parseDur(m.groupValues[1])
                        val dur = Regex("duration=\\+?([0-9dhms]+)").find(t)?.let { parseDur(it.groupValues[1]) } ?: 0L
                        if (ago in 1..(7 * 86400_000L)) out += OpEvent(p, op, now - ago, dur)
                    }
                }
                // صيغة قديمة: "time=+1h2m ago"
                Regex("time=\\+([0-9dhms]+) ago").find(t)?.let { m ->
                    val ago = parseDur(m.groupValues[1])
                    val dur = Regex("duration=\\+([0-9dhms]+)").find(t)?.let { parseDur(it.groupValues[1]) } ?: 0L
                    if (ago in 1..(7 * 86400_000L)) out += OpEvent(p, op, now - ago, dur)
                }
            }
        }
        val merged = (out + _ops.value).distinctBy { it.pkg + it.op + (it.time / 60_000) }
            .filter { now - it.time < 7 * 86400_000L }.sortedByDescending { it.time }.take(800)
        _ops.value = merged
        return merged
    }

    /** يربط استخدام الحساسات بالرفع: نفس التطبيق رفع بيانات خلال دقيقتين من استخدام المايك أو الكاميرا. */
    data class Correlation(val pkg: String, val op: String, val time: Long, val upload: Long, val hidden: Boolean)

    fun correlate(ctx: Context): List<Correlation> {
        val entries = ConnLog.entries.value
        val out = ArrayList<Correlation>()
        for (e in _ops.value) {
            if (e.op != "RECORD_AUDIO" && e.op != "CAMERA" && e.op != "FINE_LOCATION") continue
            val uid = runCatching { ctx.packageManager.getApplicationInfo(e.pkg, 0).uid }.getOrNull() ?: continue
            val near = entries.filter { it.uid == uid && it.proto != "DNS" && kotlin.math.abs(it.start - e.time) < 120_000 }
            val up = near.sumOf { it.up }
            if (up > 50 * 1024) out += Correlation(e.pkg, e.op, e.time, up, near.any { it.hidden })
        }
        return out.distinctBy { it.pkg + it.op + it.time / 60_000 }
    }

    // ------------------------------------------------------------ 18 الخدمات الشغالة
    suspend fun runningServices(pkg: String): List<String> {
        if (!Priv.safePkg(pkg)) return emptyList()
        val r = Priv.sh("dumpsys activity services $pkg", 20)
        return Regex("ServiceRecord\\{[0-9a-f]+ u\\d+ ([A-Za-z0-9_.$/]+)\\}").findAll(r.out).map { it.groupValues[1] }.distinct().toList()
    }

    // ------------------------------------------------------------ 20-21 شبكات الواي فاي
    data class WifiNet(val ssid: String, val security: String, val open: Boolean, val hidden: Boolean)
    data class Twin(val ssid: String, val detail: String)

    suspend fun savedNetworks(): List<WifiNet> {
        val r = Priv.sh("cmd wifi list-networks", 20)
        return r.out.lines().drop(1).mapNotNull { l ->
            val parts = l.trim().split(Regex("\\s{2,}"))
            if (parts.size < 3) null else {
                val sec = parts.last()
                WifiNet(parts[1], sec, sec.contains("open", true) || sec.contains("NONE", true), l.contains("hidden", true))
            }
        }
    }

    /** يكشف شبكة مزيفة: نفس اسم شبكة محفوظة بس مفتوحة وهي أصلاً مشفرة، أو أمان مختلف. */
    suspend fun evilTwins(): List<Twin> {
        val saved = savedNetworks().associateBy { it.ssid }
        val r = Priv.sh("cmd wifi list-scan-results", 25)
        val out = ArrayList<Twin>()
        for (l in r.out.lines().drop(1)) {
            val t = l.trim(); if (t.isEmpty()) continue
            val ssid = saved.keys.firstOrNull { t.contains(" $it ") || t.endsWith(" $it") || t.contains("\"$it\"") } ?: continue
            val s = saved[ssid] ?: continue
            val scanOpen = !t.contains("WPA", true) && !t.contains("SAE", true) && !t.contains("PSK", true) && !t.contains("EAP", true)
            if (scanOpen && !s.open) out += Twin(ssid, "نفس اسم شبكتك بس مفتوحة بدون كلمة سر: " + t.split(Regex("\\s+")).firstOrNull())
        }
        return out.distinctBy { it.detail }
    }

    // ------------------------------------------------------------ 22 VPN أو بروكسي ثاني
    suspend fun otherTunnels(): List<String> {
        val out = ArrayList<String>()
        val proxy = Priv.sh("settings get global http_proxy").out.trim()
        if (proxy.isNotEmpty() && proxy != "null" && proxy != ":0") out += "بروكسي عام للنظام: $proxy"
        val c = Priv.sh("dumpsys connectivity", 25).out
        Regex("VPN.*?OwnerUid: (\\d+)").findAll(c).map { it.groupValues[1] }.distinct().forEach { out += "شبكة VPN يملكها UID $it" }
        val aov = Priv.sh("settings get secure always_on_vpn_app").out.trim()
        if (aov.isNotEmpty() && aov != "null" && aov != myPkg) out += "VPN دائم مضبوط لتطبيق ثاني: $aov"
        return out
    }

    // ------------------------------------------------------------ 23 فحص السجلات
    data class LogLeak(val pkg: String, val kinds: List<String>, val sample: String)

    suspend fun scanLogs(ctx: Context): List<LogLeak> {
        val ps = Priv.sh("ps -A -o PID,NAME", 15).out.lines().mapNotNull { l ->
            val p = l.trim().split(Regex("\\s+")); p.getOrNull(0)?.toIntOrNull()?.let { it to (p.getOrNull(1) ?: "") }
        }.toMap()
        val r = Priv.sh("logcat -d -v threadtime -t 6000", 30)
        val byPkg = HashMap<String, Pair<MutableSet<String>, String>>()
        for (l in r.out.lineSequence()) {
            val kinds = Leaks.scan(l)
            if (kinds.isEmpty() || kinds == listOf("موديل جهازك")) continue
            val pid = l.trim().split(Regex("\\s+")).getOrNull(2)?.toIntOrNull() ?: continue
            val name = ps[pid]?.substringBefore(':') ?: "PID $pid"
            val e = byPkg.getOrPut(name) { mutableSetOf<String>() to l.take(160) }
            e.first.addAll(kinds.filter { it != "موديل جهازك" })
        }
        return byPkg.map { LogLeak(it.key, it.value.first.toList(), it.value.second) }.filter { it.kinds.isNotEmpty() }
    }

    // ------------------------------------------------------------ 24 أجهزة الشبكة المحلية
    data class Neighbor(val ip: String, val mac: String, val dev: String, val state: String)

    suspend fun neighbors(): List<Neighbor> {
        val r = Priv.sh("ip neigh show 2>/dev/null || cat /proc/net/arp", 15)
        return r.out.lines().mapNotNull { l ->
            val p = l.trim().split(Regex("\\s+"))
            if (p.isEmpty() || p[0].isEmpty()) return@mapNotNull null
            if (p.contains("lladdr")) {
                Neighbor(p[0], p[p.indexOf("lladdr") + 1], p.getOrNull(p.indexOf("dev") + 1) ?: "", p.last())
            } else if (p.size >= 6 && p[0].count { it == '.' } == 3) Neighbor(p[0], p[3], p[5], "")
            else null
        }.filter { it.mac != "00:00:00:00:00:00" }.distinctBy { it.ip + it.mac }
    }

    // ------------------------------------------------------------ 53-56 خصوصية الواي فاي
    suspend fun macRandomEachConnect(on: Boolean) =
        msg(Priv.sh("settings put global wifi_non_persistent_mac_randomization_force_enabled ${if (on) 1 else 0}"),
            if (on) "عنوان MAC يتغير بكل اتصال" else "رجع العنوان العادي")

    suspend fun genericDeviceName(on: Boolean): String {
        if (on) {
            val cur = Priv.sh("settings get global device_name").out.trim()
            if (cur.isNotEmpty() && cur != "null" && cur != "Android") Prefs.setPstr("orig_device_name", cur)
            return msg(Priv.sh("settings put global device_name Android"), "اسم الجهاز صار عام (Android)")
        }
        val orig = Prefs.pstr("orig_device_name")
        return msg(if (orig.isNotEmpty()) Priv.sh("settings put global device_name " + Priv.q(orig)) else Priv.sh("true"), "رجع اسم الجهاز")
    }

    suspend fun scanAlwaysOff(on: Boolean) =
        msg(Priv.sh("settings put global wifi_scan_always_enabled ${if (on) 0 else 1}; settings put global ble_scan_always_enabled ${if (on) 0 else 1}"),
            if (on) "انطفى بحث الواي فاي والبلوتوث الدائم (اللي يكشف موقعك)" else "رجع البحث الدائم")
}

package com.dedgurd.app.data

import android.content.Context
import android.os.Process
import android.util.Base64
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.cert.X509Certificate

/**
 * ميزات الروت: جدار حماية بالنواة (iptables) ما ينلف عليه، شهادة نظام، جدول اتصالات النواة،
 * وكشف هجمات الشبكة. كل القواعد بسلاسل خاصة (dedgurd_*) حتى ما نخرب قواعد النظام، وتنشال بأمر واحد.
 */
object RootPowers {
    private val mobileIf = listOf("rmnet+", "rmnet_data+", "ccmni+", "v4-rmnet+", "seth+", "pdp+", "clat4+", "r_rmnet+", "rmnet_ipa+")

    // ------------------------------------------------------------ جدار النواة
    /** يبني كل القواعد من الحالة الحالية ويطبقها مرة وحدة (ذري قدر الإمكان). */
    suspend fun applyFirewall(ctx: Context): String {
        if (!Priv.isRoot) return "يحتاج روت"
        val s = Rules.snap
        val me = Process.myUid()
        val blocked = HashSet<Int>()
        blocked.addAll(s.blocked.keys)
        if (s.lockdown) {
            Apps.list.value?.filter { it.uid >= Process.FIRST_APPLICATION_UID && it.pkg !in Prefs.set(Prefs.K_LOCK_ALLOW) }?.forEach { blocked += it.uid }
        }
        Prefs.set(Prefs.K_SYS_UIDS).mapNotNull { it.toIntOrNull() }.forEach { blocked += it }
        blocked.remove(me)
        val kill = Prefs.pflag("kernel_kill")
        val sb = StringBuilder()
        for (ipt in listOf("iptables", "ip6tables")) {
            val w = "$ipt -w"
            sb.append("$w -N dedgurd_out 2>/dev/null; $w -F dedgurd_out; ")
            sb.append("$w -C OUTPUT -j dedgurd_out 2>/dev/null || $w -I OUTPUT 1 -j dedgurd_out; ")
            sb.append("$w -N dedgurd_in 2>/dev/null; $w -F dedgurd_in; ")
            sb.append("$w -C INPUT -j dedgurd_in 2>/dev/null || $w -I INPUT 1 -j dedgurd_in; ")
            sb.append("$w -N dedgurd_fwd 2>/dev/null; $w -F dedgurd_fwd; ")
            sb.append("$w -C FORWARD -j dedgurd_fwd 2>/dev/null || $w -I FORWARD 1 -j dedgurd_fwd; ")
            sb.append("$w -t mangle -N dedgurd_mark 2>/dev/null; $w -t mangle -F dedgurd_mark; ")
            sb.append("$w -t mangle -C OUTPUT -j dedgurd_mark 2>/dev/null || $w -t mangle -I OUTPUT 1 -j dedgurd_mark; ")
            sb.append("$w -A dedgurd_out -o lo -j RETURN; ")
            sb.append("$w -A dedgurd_out -m owner --uid-owner $me -j RETURN; ")
            if (s.killAll) sb.append("$w -A dedgurd_out -j REJECT; ")
            for (u in blocked) sb.append("$w -A dedgurd_out -m owner --uid-owner $u -j REJECT; ")
            if (s.blockDoh) sb.append("$w -A dedgurd_out -p tcp --dport 853 -j REJECT; ")
            if (ipt == "ip6tables" && s.blockIpv6) sb.append("$w -A dedgurd_out -j REJECT; ")
            if (Prefs.pflag("block_tether")) sb.append("$w -A dedgurd_fwd -j REJECT; ")
            if (kill) sb.append("$w -A dedgurd_out ! -o tun+ -j REJECT; ")
            // تحديد السرعة: رفع بالـ OUTPUT، تنزيل بالـ INPUT عن طريق علامة الاتصال
            for (e in Prefs.set(Prefs.K_SPEED)) {
                val p = e.split('|'); if (p.size != 2) continue
                val uid = runCatching { ctx.packageManager.getApplicationInfo(p[0], 0).uid }.getOrNull() ?: continue
                val kb = p[1].toIntOrNull()?.takeIf { it in 16..1_000_000 } ?: continue
                sb.append("$w -t mangle -A dedgurd_mark -m owner --uid-owner $uid -j CONNMARK --set-mark $uid; ")
                sb.append("$w -A dedgurd_out -m owner --uid-owner $uid -m hashlimit --hashlimit-above ${kb}kb/s --hashlimit-burst ${kb * 2}kb --hashlimit-name dgu$uid -j DROP; ")
                sb.append("$w -A dedgurd_in -m connmark --mark $uid -m hashlimit --hashlimit-above ${kb}kb/s --hashlimit-burst ${kb * 2}kb --hashlimit-name dgd$uid -j DROP; ")
            }
        }
        // توجيه تطبيقات عبر Orbot (منفذ Tor الشفاف 9040 و DNS 5400)
        sb.append("iptables -w -t nat -N dedgurd_nat 2>/dev/null; iptables -w -t nat -F dedgurd_nat; ")
        sb.append("iptables -w -t nat -C OUTPUT -j dedgurd_nat 2>/dev/null || iptables -w -t nat -I OUTPUT 1 -j dedgurd_nat; ")
        for (pkg in Prefs.set(Prefs.K_TOR_ROUTE)) {
            val uid = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).uid }.getOrNull() ?: continue
            sb.append("iptables -w -t nat -A dedgurd_nat -m owner --uid-owner $uid -p udp --dport 53 -j REDIRECT --to-ports 5400; ")
            sb.append("iptables -w -t nat -A dedgurd_nat -m owner --uid-owner $uid -p tcp -j REDIRECT --to-ports 9040; ")
        }
        sb.append("true")
        val r = Priv.sh(sb.toString(), 40)
        return if (r.ok) "جدار النواة: ${blocked.size} مقطوع" + (if (kill) "، قاطع الاتصال مفعّل" else "")
        else "فشل: " + r.err.lines().filter { it.isNotBlank() }.take(3).joinToString(" | ")
    }

    /** يشيل كل قواعدنا ويرجع النظام مثل ما جان. */
    suspend fun removeFirewall(): String {
        val sb = StringBuilder()
        for (ipt in listOf("iptables", "ip6tables")) {
            val w = "$ipt -w"
            sb.append("$w -D OUTPUT -j dedgurd_out 2>/dev/null; $w -F dedgurd_out 2>/dev/null; $w -X dedgurd_out 2>/dev/null; ")
            sb.append("$w -D INPUT -j dedgurd_in 2>/dev/null; $w -F dedgurd_in 2>/dev/null; $w -X dedgurd_in 2>/dev/null; ")
            sb.append("$w -D FORWARD -j dedgurd_fwd 2>/dev/null; $w -F dedgurd_fwd 2>/dev/null; $w -X dedgurd_fwd 2>/dev/null; ")
            sb.append("$w -t mangle -D OUTPUT -j dedgurd_mark 2>/dev/null; $w -t mangle -F dedgurd_mark 2>/dev/null; $w -t mangle -X dedgurd_mark 2>/dev/null; ")
        }
        sb.append("iptables -w -t nat -D OUTPUT -j dedgurd_nat 2>/dev/null; iptables -w -t nat -F dedgurd_nat 2>/dev/null; iptables -w -t nat -X dedgurd_nat 2>/dev/null; true")
        return if (Priv.sh(sb.toString(), 30).ok) "انشالت قواعد النواة" else "فشل"
    }

    // ------------------------------------------------------------ شهادة النظام
    /** subject_hash_old بنفس طريقة OpenSSL: MD5 للاسم بصيغة DER، أول 4 بايت little-endian. */
    fun subjectHashOld(c: X509Certificate): String {
        val md = MessageDigest.getInstance("MD5").digest(c.subjectX500Principal.encoded)
        val v = (md[0].toLong() and 0xFF) or ((md[1].toLong() and 0xFF) shl 8) or ((md[2].toLong() and 0xFF) shl 16) or ((md[3].toLong() and 0xFF) shl 24)
        return "%08x".format(v)
    }

    /** يضيف شهادة DeDGURD لشهادات النظام (لحد إعادة التشغيل؛ تنعاد تلقائياً بالإقلاع). يدعم أندرويد 14+ (APEX). */
    suspend fun injectSystemCa(ctx: Context): String {
        if (!Priv.isRoot) return "يحتاج روت"
        val ca = com.dedgurd.app.vpn.Mitm.ensureCa()
        val pem = "-----BEGIN CERTIFICATE-----\n" + Base64.encodeToString(ca.encoded, Base64.DEFAULT) + "-----END CERTIFICATE-----\n"
        val f = File(ctx.cacheDir, "dg-ca.pem").apply { writeText(pem) }
        val h = subjectHashOld(ca)
        val script = """
            set -e
            T=/data/local/tmp/dg-ca
            rm -rf ${'$'}T; mkdir -p -m 700 ${'$'}T
            if [ -d /apex/com.android.conscrypt/cacerts ]; then cp /apex/com.android.conscrypt/cacerts/* ${'$'}T/; else cp /system/etc/security/cacerts/* ${'$'}T/; fi
            cp ${f.absolutePath} ${'$'}T/$h.0
            mount -t tmpfs tmpfs /system/etc/security/cacerts
            cp ${'$'}T/* /system/etc/security/cacerts/
            chown root:root /system/etc/security/cacerts/*
            chmod 644 /system/etc/security/cacerts/*
            chcon u:object_r:system_file:s0 /system/etc/security/cacerts/* 2>/dev/null || true
            if [ -d /apex/com.android.conscrypt/cacerts ]; then
              for Z in ${'$'}(pidof zygote) ${'$'}(pidof zygote64); do
                nsenter --mount=/proc/${'$'}Z/ns/mnt -- /bin/mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts || true
              done
              for P in ${'$'}(ps -A -o PID,PPID | awk -v z="${'$'}(pidof zygote) ${'$'}(pidof zygote64)" 'BEGIN{split(z,a," ");for(i in a)s[a[i]]=1} s[${'$'}2]{print ${'$'}1}'); do
                nsenter --mount=/proc/${'$'}P/ns/mnt -- /bin/mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts 2>/dev/null &
              done
              wait
            fi
            rm -rf ${'$'}T
            echo ok
        """.trimIndent()
        val r = Priv.sh(script, 60, global = true)
        if (r.ok) Prefs.setPflag("system_ca", true)
        return if (r.ok) "شهادة DeDGURD صارت شهادة نظام. التطبيقات المفتوحة تحتاج إعادة فتح" else "فشل: " + r.err.take(200)
    }

    // ------------------------------------------------------------ ملف hosts للنظام
    suspend fun mountHosts(ctx: Context, on: Boolean): String {
        if (!Priv.isRoot) return "يحتاج روت"
        if (!on) return if (Priv.sh("umount /system/etc/hosts 2>/dev/null; true", 20, global = true).ok) "رجع ملف hosts الأصلي" else "فشل"
        val src = File(ctx.filesDir, "hosts.txt")
        if (!src.exists()) return "حمّل قائمة الإعلانات أولاً"
        val out = File(ctx.filesDir, "system_hosts")
        out.bufferedWriter().use { w ->
            w.write("127.0.0.1 localhost\n::1 localhost\n")
            src.forEachLine { raw ->
                val l = raw.substringBefore('#').trim()
                if (l.isEmpty()) return@forEachLine
                val p = l.split(Regex("\\s+"))
                val host = if (p.size >= 2) p[1] else p[0]
                if ('.' in host && host != "localhost" && host.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }) w.write("0.0.0.0 $host\n")
            }
        }
        val r = Priv.sh("chmod 644 ${out.absolutePath}; chcon u:object_r:system_file:s0 ${out.absolutePath} 2>/dev/null; " +
            "umount /system/etc/hosts 2>/dev/null; mount -o bind ${out.absolutePath} /system/etc/hosts && echo ok", 30, global = true)
        return if (r.ok) "ملف hosts للنظام مفعّل (يشتغل حتى بدون VPN)" else "فشل: " + r.err.take(160)
    }

    // ------------------------------------------------------------ شهادات المستخدم
    suspend fun userCaFiles(): List<String> = Priv.sh("ls /data/misc/user/0/cacerts-added/ 2>/dev/null").out.lines().filter { it.endsWith(".0") || it.matches(Regex("[0-9a-f]{8}\\.\\d+")) }

    suspend fun removeUserCa(name: String): String {
        if (!name.matches(Regex("[0-9a-f]{8}\\.\\d+"))) return "اسم غير صالح"
        return if (Priv.sh("rm -f /data/misc/user/0/cacerts-added/$name").ok) "انحذفت. أعد تشغيل الجهاز حتى ينحدث مخزن الشهادات" else "فشل"
    }

    // ------------------------------------------------------------ جدول اتصالات النواة
    data class KConn(val proto: String, val local: String, val lport: Int, val remote: String, val rport: Int,
                     val state: String, val uid: Int, val inode: Long)

    private val tcpStates = mapOf("01" to "متصل", "02" to "يرسل طلب", "03" to "يستلم طلب", "04" to "ينهي", "05" to "ينهي",
        "06" to "انتظار", "07" to "مغلق", "08" to "ينهي", "09" to "ينهي", "0A" to "يستمع", "0B" to "يغلق")

    private fun hexIp(h: String): String = runCatching {
        if (h.length == 8) {
            val b = ByteArray(4) { i -> h.substring(6 - i * 2, 8 - i * 2).toInt(16).toByte() }
            (InetAddress.getByAddress(b) as Inet4Address).hostAddress ?: h
        } else {
            val b = ByteArray(16)
            for (w in 0 until 4) for (i in 0 until 4) b[w * 4 + i] = h.substring(w * 8 + (3 - i) * 2, w * 8 + (3 - i) * 2 + 2).toInt(16).toByte()
            InetAddress.getByAddress(b).hostAddress?.removePrefix("::ffff:") ?: h
        }
    }.getOrDefault(h)

    suspend fun kernelConnections(): List<KConn> {
        val r = Priv.sh("for f in tcp tcp6 udp udp6 raw raw6; do echo \"#\$f\"; cat /proc/net/\$f 2>/dev/null; done", 20)
        val out = ArrayList<KConn>()
        var proto = ""
        for (l in r.out.lineSequence()) {
            if (l.startsWith("#")) { proto = l.substring(1); continue }
            val p = l.trim().split(Regex("\\s+"))
            if (p.size < 10 || !p[0].endsWith(":")) continue
            val (la, lp) = p[1].split(':').let { it[0] to it[1].toInt(16) }
            val (ra, rp) = p[2].split(':').let { it[0] to it[1].toInt(16) }
            val remote = hexIp(ra)
            val isListen = p[3] == "0A" || (remote == "0.0.0.0" || remote == "::")
            if (isListen && !proto.startsWith("raw")) continue
            out += KConn(proto.uppercase(), hexIp(la), lp, remote, rp, if (proto.startsWith("tcp")) tcpStates[p[3]] ?: p[3] else "", p[7].toIntOrNull() ?: -1, p[9].toLongOrNull() ?: 0)
        }
        return out
    }

    /** يربط كل socket بالعملية اللي فتحته (PID + سطر الأوامر). */
    suspend fun processesFor(inodes: Collection<Long>): Map<Long, String> {
        if (inodes.isEmpty()) return emptyMap()
        val script = "for p in /proc/[0-9]*; do for f in \$p/fd/*; do l=\$(readlink \$f 2>/dev/null); case \"\$l\" in socket:*) echo \"\${p#/proc/} \$l\";; esac; done; done"
        val r = Priv.sh(script, 40)
        val want = inodes.toHashSet()
        val pidOf = HashMap<Long, Int>()
        for (l in r.out.lineSequence()) {
            val p = l.trim().split(' ')
            if (p.size != 2) continue
            val ino = p[1].removePrefix("socket:[").removeSuffix("]").toLongOrNull() ?: continue
            if (ino in want) pidOf[ino] = p[0].toIntOrNull() ?: continue
        }
        if (pidOf.isEmpty()) return emptyMap()
        val pids = pidOf.values.toSet()
        val c = Priv.sh(pids.joinToString("; ") { "echo \"$it \$(tr '\\0' ' ' < /proc/$it/cmdline 2>/dev/null)\"" }, 20)
        val cmd = c.out.lines().mapNotNull { l -> l.trim().split(' ', limit = 2).let { if (it.size == 2) it[0].toIntOrNull()?.let { pid -> pid to it[1].trim() } else null } }.toMap()
        return pidOf.mapValues { (_, pid) -> "PID $pid  •  " + (cmd[pid] ?: "?") }
    }

    // ------------------------------------------------------------ مراقبة الشبكة (ARP / hosts)
    data class NetAlert(val title: String, val detail: String)

    /** يكشف تغير عنوان الراوتر أو تكرار عنوانه (ARP Spoofing) وأي تعديل بملف hosts. */
    suspend fun watch(ctx: Context): List<NetAlert> {
        val alerts = ArrayList<NetAlert>()
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val net = cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.let { it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) } == true
        }
        val gw = net?.let { cm.getLinkProperties(it) }?.routes?.firstOrNull { it.isDefaultRoute && it.gateway != null }?.gateway?.hostAddress
        if (gw != null) {
            val neigh = Powers.neighbors()
            val gmac = neigh.firstOrNull { it.ip == gw }?.mac
            if (gmac != null) {
                val key = "gw_" + gw
                val prev = Prefs.pstr(key)
                if (prev.isEmpty()) Prefs.setPstr(key, gmac)
                else if (!prev.equals(gmac, true)) alerts += NetAlert("عنوان الراوتر تغيّر", "$gw كان $prev وصار $gmac. ممكن أحد بالشبكة يعترض اتصالاتك")
                val dup = neigh.filter { it.mac.equals(gmac, true) && it.ip != gw && !it.ip.contains(':') }
                if (dup.isNotEmpty()) alerts += NetAlert("هجوم ARP محتمل", "جهاز ${dup.first().ip} يستخدم نفس عنوان الراوتر $gmac")
            }
        }
        val h = Priv.sh("md5sum /system/etc/hosts 2>/dev/null | cut -d' ' -f1").out.trim()
        if (h.isNotEmpty() && !Prefs.pflag("hosts_mounted")) {
            val prev = Prefs.pstr("hosts_md5")
            if (prev.isEmpty()) Prefs.setPstr("hosts_md5", h)
            else if (prev != h) { alerts += NetAlert("ملف hosts للنظام تغيّر", "تطبيق أو أداة عدّلت توجيه المواقع بالنظام"); Prefs.setPstr("hosts_md5", h) }
        }
        return alerts
    }
}

package com.dedgurd.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * "هل جهازي مراقَب؟"
 * يربط ثلاث طبقات أدلة، وما يحكم على تطبيق إلا إذا اجتمعت القدرة + السلوك:
 *  1. القدرة: صلاحيات وامتيازات تسمح بالمراقبة (إمكانية الوصول، الإشعارات، الرسائل، مخفي...)
 *  2. السلوك: أدلة فعلية من الشبكة (نبض دوري، رفع بالخفاء، نشاط فجراً، أنفاق DNS...)
 *  3. الجهاز: أشياء تكشف اتصالاتك كلها (شهادة مضافة، بروكسي، روت، بوتلودر مفتوح)
 */
object Surveillance {
    /** 0 نظيف، 1 انتباه، 2 خطر محتمل، 3 مرجّح مراقبة */
    data class Evidence(val text: String, val weight: Int, val behavioral: Boolean)

    data class Suspect(
        val uid: Int, val pkg: String, val label: String, val level: Int,
        val capability: Int, val behavior: Int, val evidence: List<Evidence>, val headline: String
    )

    data class Verdict(
        val time: Long, val level: Int, val title: String, val summary: String,
        val device: List<DeviceCheck>, val suspects: List<Suspect>,
        val dataDays: Double, val foregroundAware: Boolean, val apps: Int
    )

    private val _verdict = MutableStateFlow<Verdict?>(null)
    val verdict: StateFlow<Verdict?> = _verdict
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private fun cap(f: Finding): Int = when {
        f.text.startsWith("خدمة إمكانية الوصول مفعّلة") -> 40
        f.text.startsWith("مدير جهاز مفعّل") -> 35
        f.text.startsWith("يستلم الرسائل النصية بالخفاء") -> 30
        f.text.startsWith("ما عنده أيقونة") -> 30
        f.text.startsWith("يقرأ كل الإشعارات") -> 25
        f.text.startsWith("لوحة المفاتيح الحالية") -> 25
        f.text.startsWith("يقرأ الرسائل وعنده إنترنت") -> 20
        f.text.startsWith("يقرأ سجل المكالمات") -> 15
        f.text.startsWith("موقعك بالخلفية") -> 15
        f.text.startsWith("مايكروفون + يشتغل") -> 15
        f.text.startsWith("كاميرا + يشتغل") -> 10
        f.text.startsWith("أداة روت") -> 15
        f.text.startsWith("يگدر ينصب تطبيقات") -> 5
        f.text.startsWith("منصّب من خارج المتجر") -> 5
        f.text.startsWith("منصّب قبل") -> 5
        f.text.startsWith("يطلب صلاحية مدير الجهاز") -> 8
        f.text.startsWith("يحتوي خدمة إمكانية وصول") -> 6
        else -> 0
    }

    suspend fun analyze(ctx: Context): Verdict = withContext(Dispatchers.IO) {
        _busy.value = true
        try {
            val scan = Scanner.result.value?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000L }
                ?: run { Scanner.run(ctx); Scanner.result.value }
            val beh = runCatching { History.behaviorSummary(7) }.getOrDefault(emptyMap())
            val oldest = runCatching { History.oldest() }.getOrDefault(0L)
            val dataDays = if (oldest == 0L) 0.0 else (System.currentTimeMillis() - oldest) / 86400_000.0

            val suspects = ArrayList<Suspect>()
            for (a in scan?.apps.orEmpty()) {
                if (a.pkg == ctx.packageName) continue
                val ev = ArrayList<Evidence>()
                var c = 0
                for (f in a.findings) { val w = cap(f); if (w > 0) { c += w; ev += Evidence(f.text, w, false) } }
                var b = 0
                beh[a.uid]?.let { h ->
                    if (h.beacon >= 3) {
                        val w = if (h.hidden > 0) 30 else 15; b += w
                        ev += Evidence("يتصل بشكل دوري منتظم (${h.beacon} مرة) بـ " + h.beaconTargets.take(2).joinToString("، "), w, true)
                    }
                    val mb = h.hiddenUp / 1048576.0
                    if (mb >= 5) { b += 25; ev += Evidence("رفع %.1f ميگا وهو مخفي".format(mb), 25, true) }
                    else if (mb >= 1) { b += 12; ev += Evidence("رفع %.1f ميگا وهو مخفي".format(mb), 12, true) }
                    val offMb = h.screenOffUp / 1048576.0
                    if (offMb >= 1) { b += 15; ev += Evidence("رفع %.1f ميگا والشاشة مقفولة".format(offMb), 15, true) }
                    if (h.night >= 10) { b += 10; ev += Evidence("${h.night} اتصال بين 12 و 6 الفجر والشاشة مقفولة", 10, true) }
                    if (h.dga + h.tunnel > 0) { b += 25; ev += Evidence("نطاقات مولّدة أو أنفاق DNS (${h.dga + h.tunnel} مرة)", 25, true) }
                    if (h.notTls > 0) { b += 10; ev += Evidence("بروتوكول مموّه على منفذ HTTPS (${h.notTls} مرة)", 10, true) }
                    if (h.directIp >= 3) { b += 8; ev += Evidence("${h.directIp} اتصال مباشر بـ IP وهو مخفي", 8, true) }
                    if (h.upload >= 3) { b += 8; ev += Evidence("رفع أكثر من التنزيل بـ ${h.upload} اتصال", 8, true) }
                    if (h.threat > 0) { b += 45; ev += Evidence("اتصل بخوادم برمجيات خبيثة معروفة (${h.threat} مرة)", 45, true) }
                    if (h.leak > 0) { b += 20; ev += Evidence("أرسل بيانات شخصية مكشوفة (${h.leak} مرة)", 20, true) }
                    if (h.lan > 0) { b += 20; ev += Evidence("مسح أجهزة شبكة البيت (${h.lan} مرة)", 20, true) }
                    if (h.tor > 0) { b += 20; ev += Evidence("اتصل بشبكة Tor (${h.tor} مرة)", 20, true) }
                    if (h.vpn > 0 && h.hidden > 0) { b += 10; ev += Evidence("فتح نفق VPN أو بروكسي خاص (${h.vpn} مرة)", 10, true) }
                }
                val level = when {
                    c >= 40 && b >= 25 -> 3
                    c >= 40 -> 2
                    b >= 30 -> 2
                    c >= 20 || b >= 15 -> 1
                    else -> 0
                }
                if (level == 0) continue
                val headline = when (level) {
                    3 -> "عنده قدرة على المراقبة ويتصرف مثل برنامج تجسس"
                    2 -> if (c >= 40) "عنده صلاحيات تكفي يراقبك" else "سلوك شبكة مشبوه"
                    else -> "يستاهل انتباه"
                }
                suspects += Suspect(a.uid, a.pkg, a.label, level, c, b, ev.sortedByDescending { it.weight }, headline)
            }
            suspects.sortWith(compareByDescending<Suspect> { it.level }.thenByDescending { it.capability + it.behavior })

            val device = scan?.device.orEmpty().filter { it.level >= 2 }
            val mitm = device.any { it.level >= 4 } || device.any { it.title == "بروكسي" && it.level >= 3 }
            val level = maxOf(suspects.maxOfOrNull { it.level } ?: 0, if (mitm) 3 else if (device.any { it.level >= 3 }) 2 else if (device.isNotEmpty()) 1 else 0)
            val title = when (level) {
                3 -> if (suspects.any { it.level == 3 }) "مرجّح إن جهازك مراقَب" else "اتصالاتك ممكن تنكشف"
                2 -> "أكو خطر مراقبة محتمل"
                1 -> "ما لگينا مراقبة، بس أكو أشياء تحتاج انتباه"
                else -> "ما لگينا أي علامة مراقبة"
            }
            val summary = buildString {
                val s3 = suspects.count { it.level == 3 }; val s2 = suspects.count { it.level == 2 }
                if (s3 > 0) append("$s3 تطبيق يجمع بين قدرة المراقبة والسلوك المشبوه. ")
                if (s2 > 0) append("$s2 تطبيق عنده صلاحيات أو سلوك خطر. ")
                if (mitm) append("بالجهاز إعداد يسمح بقراءة اتصالاتك المشفرة. ")
                if (isEmpty()) append("فحصنا ${scan?.apps?.size ?: 0} تطبيق وسلوك الشبكة لآخر ${"%.1f".format(minOf(dataDays, 7.0))} يوم.")
            }
            Verdict(System.currentTimeMillis(), level, title, summary.trim(), device, suspects, dataDays,
                Foreground.available, scan?.apps?.size ?: 0).also { _verdict.value = it }
        } catch (t: Throwable) {
            Crash.error("surveillance", t)
            Verdict(System.currentTimeMillis(), 0, "تعذر الفحص", t.message ?: "", emptyList(), emptyList(), 0.0, false, 0)
        } finally { _busy.value = false }
    }
}

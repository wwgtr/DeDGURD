package com.dedgurd.app.data

import android.os.Build

/**
 * كشف تسريب البيانات الشخصية بالنص المكشوف (HTTP غير مشفر، استعلامات DNS، أو HTTPS المفكوك).
 * كل نمط مضبوط حتى يقلل الإنذارات الكاذبة (مثلاً أرقام IMEI تنفحص بخوارزمية Luhn).
 */
object Leaks {
    private val email = Regex("""[A-Za-z0-9._%+-]{2,64}@[A-Za-z0-9.-]{2,}\.[A-Za-z]{2,10}""")
    private val phone = Regex("""(?:(?:\+|00)964|0)7[3-9]\d{8}|\+\d{11,14}""")
    private val coords = Regex("""(?i)(?:lat(?:itude)?["'=:\s]+)(-?\d{1,2}\.\d{4,})[^0-9-]{1,40}(?:lo?ng?(?:itude)?["'=:\s]+)(-?\d{1,3}\.\d{4,})""")
    private val coordPair = Regex("""(-?\d{1,2}\.\d{5,}),\s?(-?\d{1,3}\.\d{5,})""")
    private val imei = Regex("""(?<!\d)\d{15}(?!\d)""")
    private val mac = Regex("""(?i)(?<![0-9a-f:])(?:[0-9a-f]{2}:){5}[0-9a-f]{2}(?![0-9a-f:])""")
    private val password = Regex("""(?i)(?:password|passwd|pwd|pass|kalimat_sir)["']?\s*[=:]\s*["']?[^&"'\s]{3,}""")
    private val token = Regex("""(?i)(?:authorization:\s*bearer\s+|access_token=|api_key=|apikey=|token=)[A-Za-z0-9._\-]{16,}""")

    private fun luhn(s: String): Boolean {
        var sum = 0
        s.reversed().forEachIndexed { i, ch ->
            var d = ch - '0'
            if (i % 2 == 1) { d *= 2; if (d > 9) d -= 9 }
            sum += d
        }
        return sum % 10 == 0
    }

    /** يرجع أنواع التسريب اللي انلگت (بدون القيم نفسها حتى ما نخزن بياناتك). */
    fun scan(text: String): List<String> {
        if (text.length < 6) return emptyList()
        val t = if (text.length > 16_000) text.substring(0, 16_000) else text
        val out = LinkedHashSet<String>()
        if (password.containsMatchIn(t)) out += "كلمة سر"
        if (token.containsMatchIn(t)) out += "رمز دخول (Token)"
        if (email.containsMatchIn(t)) out += "بريد إلكتروني"
        if (phone.containsMatchIn(t)) out += "رقم هاتف"
        if (coords.containsMatchIn(t)) out += "موقعك الجغرافي"
        else coordPair.find(t)?.let { m ->
            val la = m.groupValues[1].toDoubleOrNull(); val lo = m.groupValues[2].toDoubleOrNull()
            if (la != null && lo != null && la in -90.0..90.0 && lo in -180.0..180.0 && (la != 0.0 || lo != 0.0)) out += "موقعك الجغرافي"
        }
        if (imei.findAll(t).any { luhn(it.value) && !it.value.startsWith("0000") }) out += "رقم IMEI"
        if (mac.containsMatchIn(t)) out += "عنوان MAC"
        val model = Build.MODEL
        if (model.length >= 4 && t.contains(model, ignoreCase = true)) out += "موديل جهازك"
        return out.toList()
    }
}

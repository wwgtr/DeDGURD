package com.dedgurd.app.data

import java.util.Calendar

/** ميزانية بيانات يومية لتطبيق (بالميگا، 0 = بدون حد). */
data class Budget(val pkg: String, val mobileMb: Int, val wifiMb: Int) {
    fun encode() = "$pkg|$mobileMb|$wifiMb"
    fun limitBytes(onWifi: Boolean): Long = (if (onWifi) wifiMb else mobileMb).toLong() * 1048576L
}

/** فترة حظر مجدولة لتطبيق. days: بت لكل يوم (0 = الأحد ... 6 = السبت). الدقائق من بداية اليوم. */
data class Schedule(val pkg: String, val days: Int, val startMin: Int, val endMin: Int) {
    fun encode() = "$pkg|$days|$startMin|$endMin"

    /** هل الفترة فعالة بهذه اللحظة؟ تدعم الفترات اللي تعبر نص الليل (مثلاً 23:00 لـ 07:00). */
    fun activeAt(c: Calendar): Boolean {
        val dow = c.get(Calendar.DAY_OF_WEEK) - 1
        val now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        if (startMin == endMin) return days and (1 shl dow) != 0
        return if (startMin < endMin) {
            days and (1 shl dow) != 0 && now in startMin until endMin
        } else {
            // يعبر نص الليل: الجزء الأول اليوم من البداية، والثاني باچر لحد النهاية
            val yesterday = (dow + 6) % 7
            (days and (1 shl dow) != 0 && now >= startMin) || (days and (1 shl yesterday) != 0 && now < endMin)
        }
    }

    fun label(): String {
        val names = listOf("أحد", "اثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت")
        val d = if (days == 0x7F) "كل يوم" else (0..6).filter { days and (1 shl it) != 0 }.joinToString("، ") { names[it] }
        return "$d  ${hm(startMin)} - ${hm(endMin)}"
    }

    companion object {
        fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)
    }
}

object Policy {
    fun budgets(): Map<String, Budget> = Prefs.set(Prefs.K_BUDGETS).mapNotNull { e ->
        val p = e.split('|'); if (p.size != 3) null
        else runCatching { Budget(p[0], p[1].toInt(), p[2].toInt()) }.getOrNull()
    }.associateBy { it.pkg }

    fun schedules(): List<Schedule> = Prefs.set(Prefs.K_SCHED).mapNotNull { e ->
        val p = e.split('|'); if (p.size != 4) null
        else runCatching { Schedule(p[0], p[1].toInt(), p[2].toInt(), p[3].toInt()) }.getOrNull()
    }

    fun schedulesFor(pkg: String) = schedules().filter { it.pkg == pkg }

    fun setBudget(pkg: String, mobileMb: Int, wifiMb: Int) =
        Prefs.replacePkgEntry(Prefs.K_BUDGETS, pkg, if (mobileMb <= 0 && wifiMb <= 0) null else Budget(pkg, mobileMb, wifiMb).encode())

    fun addSchedule(s: Schedule) = Prefs.putEntry(Prefs.K_SCHED, s.encode())
    fun removeSchedule(s: Schedule) = Prefs.removeEntry(Prefs.K_SCHED, s.encode())

    /** الحزم المحظورة حالياً بسبب الجدول. */
    fun scheduledNow(): Set<String> {
        val c = Calendar.getInstance()
        return schedules().filter { it.activeAt(c) }.map { it.pkg }.toSet()
    }
}

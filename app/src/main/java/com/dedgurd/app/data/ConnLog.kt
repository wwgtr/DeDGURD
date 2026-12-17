package com.dedgurd.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Verdict { ALLOWED, BLOCKED_APP, BLOCKED_AD }

data class LogEntry(
    val time: Long,
    val uid: Int,
    val app: String,
    val target: String,   // نطاق أو IP
    val detail: String,   // بروتوكول/منفذ أو نوع الاستعلام
    val verdict: Verdict
)

/** سجل الاتصالات بالذاكرة (آخر 1000) مع إحصائيات سريعة. */
object ConnLog {
    private const val MAX = 1000
    private val buf = ArrayDeque<LogEntry>()
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries

    private val _blockedCount = MutableStateFlow(0L)
    val blockedCount: StateFlow<Long> = _blockedCount
    private val _queryCount = MutableStateFlow(0L)
    val queryCount: StateFlow<Long> = _queryCount

    private val recent = HashMap<String, Long>()
    private var lastPublish = 0L

    @Synchronized
    fun add(e: LogEntry, dedupeMs: Long = 0) {
        _queryCount.value++
        if (e.verdict != Verdict.ALLOWED) _blockedCount.value++
        if (dedupeMs > 0) {
            val key = "${e.uid}|${e.target}|${e.verdict}"
            val prev = recent[key]
            if (prev != null && e.time - prev < dedupeMs) return
            recent[key] = e.time
            if (recent.size > 4000) recent.clear()
        }
        buf.addFirst(e)
        while (buf.size > MAX) buf.removeLast()
        val now = System.currentTimeMillis()
        if (now - lastPublish > 300) { lastPublish = now; _entries.value = buf.toList() }
        else _entries.value = buf.toList()
    }

    @Synchronized
    fun clear() {
        buf.clear(); recent.clear(); _entries.value = emptyList()
    }
}

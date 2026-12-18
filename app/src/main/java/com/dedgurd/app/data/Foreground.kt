package com.dedgurd.app.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context

/** يعرف أي تطبيق بالواجهة حالياً (يحتاج صلاحية الوصول للاستخدام). */
object Foreground {
    @Volatile var pkg: String? = null; private set
    @Volatile var uid: Int = -1; private set
    @Volatile var available = false; private set
    /** يستدعى لما يتغير التطبيق الظاهر (حتى نقطع اتصالات التطبيقات اللي صارت بالخلفية). */
    @Volatile var onChange: (() -> Unit)? = null
    @Volatile private var running = false
    private var thread: Thread? = null

    fun start(ctx: Context) {
        if (running) return
        running = true
        val app = ctx.applicationContext
        thread = Thread({ loop(app) }, "dedgurd-fg").apply { isDaemon = true; start() }
    }

    fun stop() { running = false; thread?.interrupt(); thread = null }

    private fun loop(ctx: Context) {
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        var since = System.currentTimeMillis() - 6 * 3600_000L
        val ev = UsageEvents.Event()
        while (running) {
            try {
                available = Usage.hasPermission(ctx)
                if (available) {
                    val now = System.currentTimeMillis()
                    val events = usm.queryEvents(since, now)
                    var last: String? = pkg
                    var lastType = if (pkg != null) UsageEvents.Event.ACTIVITY_RESUMED else 0
                    while (events.hasNextEvent()) {
                        events.getNextEvent(ev)
                        val t = ev.eventType
                        if (t == UsageEvents.Event.ACTIVITY_RESUMED || t == UsageEvents.Event.ACTIVITY_PAUSED) {
                            if (t == UsageEvents.Event.ACTIVITY_RESUMED || ev.packageName == last) {
                                last = ev.packageName; lastType = t
                            }
                        }
                    }
                    if (last != null) {
                        if (lastType == UsageEvents.Event.ACTIVITY_RESUMED) {
                            if (last != pkg) {
                                pkg = last
                                uid = runCatching { ctx.packageManager.getApplicationInfo(last, 0).uid }.getOrDefault(-1)
                                onChange?.invoke()
                            }
                        } else if (last == pkg) { pkg = null; uid = -1; onChange?.invoke() }
                    }
                    since = now - 2000
                }
                Thread.sleep(1200)
            } catch (_: InterruptedException) {
                return
            } catch (_: Exception) {
                try { Thread.sleep(3000) } catch (_: InterruptedException) { return }
            }
        }
    }
}

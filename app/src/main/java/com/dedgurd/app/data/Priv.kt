package com.dedgurd.app.data

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

/**
 * طبقة الصلاحيات: تنفّذ أوامر النظام عن طريق شيزوكو (صلاحيات ADB أو روت)
 * أو عن طريق الروت مباشرة (su). كل أمر له مهلة، والنتيجة ترجع كاملة.
 */
object Priv {
    enum class Mode { NONE, SHIZUKU, ROOT }
    data class Result(val code: Int, val out: String, val err: String) {
        val ok get() = code == 0
    }

    private val _mode = MutableStateFlow(Mode.NONE)
    val mode: StateFlow<Mode> = _mode
    /** هل عندنا صلاحيات روت (عن طريق su أو شيزوكو شغال كروت). */
    @Volatile var isRoot = false; private set
    @Volatile var shizukuInstalled = false; private set
    private const val REQ = 4721

    private val permListener = Shizuku.OnRequestPermissionResultListener { code, res ->
        if (code == REQ && res == PackageManager.PERMISSION_GRANTED) refresh()
    }
    private val binderListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val deadListener = Shizuku.OnBinderDeadListener { refresh() }

    fun init(ctx: Context) {
        shizukuInstalled = runCatching { ctx.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0); true }.getOrDefault(false)
        runCatching {
            Shizuku.addRequestPermissionResultListener(permListener)
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addBinderDeadListener(deadListener)
        }
        refresh()
    }

    fun shizukuRunning() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun shizukuGranted() = shizukuRunning() && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    fun requestShizuku() {
        if (!shizukuRunning()) return
        runCatching { if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) Shizuku.requestPermission(REQ) else refresh() }
    }

    /** يقيّم أفضل طريقة متاحة: روت مباشر (إذا وافق المستخدم سابقاً)، وإلا شيزوكو. */
    fun refresh() {
        val rootOk = Prefs.rootGranted
        _mode.value = when {
            rootOk -> Mode.ROOT
            shizukuGranted() -> Mode.SHIZUKU
            else -> Mode.NONE
        }
        isRoot = rootOk || (shizukuGranted() && runCatching { Shizuku.getUid() == 0 }.getOrDefault(false))
    }

    /** يطلب الروت (يطلع طلب Magisk/KernelSU). */
    suspend fun requestRoot(): Boolean = withContext(Dispatchers.IO) {
        val r = runSu("id", 20)
        val ok = r.ok && r.out.contains("uid=0")
        Prefs.rootGranted = ok
        refresh()
        ok
    }

    val available get() = _mode.value != Mode.NONE

    /** ينفّذ أمر shell بالطريقة المتاحة. global = يشتغل بمساحة التركيب العامة (للروت). */
    suspend fun sh(cmd: String, timeoutSec: Long = 20, global: Boolean = false): Result = withContext(Dispatchers.IO) {
        try {
            when (_mode.value) {
                Mode.ROOT -> runSu(cmd, timeoutSec, global)
                Mode.SHIZUKU -> runShizuku(cmd, timeoutSec)
                Mode.NONE -> Result(-1, "", "لا توجد صلاحيات")
            }
        } catch (t: Throwable) {
            Crash.error("priv-sh", t)
            Result(-1, "", t.message ?: t.javaClass.simpleName)
        }
    }

    private fun collect(p: Process, timeoutSec: Long): Result {
        val out = StringBuilder(); val err = StringBuilder()
        val t1 = Thread { runCatching { p.inputStream.bufferedReader().forEachLine { if (out.length < 4_000_000) out.append(it).append('\n') } } }
        val t2 = Thread { runCatching { p.errorStream.bufferedReader().forEachLine { if (err.length < 200_000) err.append(it).append('\n') } } }
        t1.start(); t2.start()
        val done = p.waitFor(timeoutSec, TimeUnit.SECONDS)
        if (!done) { p.destroy(); return Result(-2, out.toString(), "انتهت المهلة") }
        t1.join(2000); t2.join(2000)
        return Result(p.exitValue(), out.toString(), err.toString())
    }

    private fun runSu(cmd: String, timeoutSec: Long, global: Boolean = false): Result {
        val args = if (global) arrayOf("su", "-mm", "-c", cmd) else arrayOf("su", "-c", cmd)
        val p = try { Runtime.getRuntime().exec(args) } catch (e: Exception) {
            // بعض حلول الروت ما تدعم -mm
            if (global) Runtime.getRuntime().exec(arrayOf("su", "-c", cmd)) else return Result(-1, "", "su غير موجود")
        }
        return collect(p, timeoutSec)
    }

    private fun runShizuku(cmd: String, timeoutSec: Long): Result {
        val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        return collect(p, timeoutSec)
    }

    /** يقتبس نص بأمان لاستخدامه داخل أمر shell. */
    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** اسم حزمة آمن (يمنع حقن أوامر). */
    fun safePkg(p: String) = p.matches(Regex("[A-Za-z0-9_.]+"))
}

package com.dedgurd.app.data

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * سجل الأعطال: أي تعطل ينكتب تقرير كامل عنه بمجلد التنزيلات (Download/DeDGURD)
 * ونسخة داخلية، وبالتشغيل الجاي التطبيق يبلغك ويخليك تشاركه.
 * الأخطاء غير القاتلة (اللي انمسكت) تنحفظ أيضاً حتى تبين بالتقرير.
 */
object Crash {
    private lateinit var app: Context
    private val errors = ArrayDeque<String>()
    private val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)
    private val human = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    data class Report(val name: String, val time: Long, val text: String, val file: File)

    private val _reports = MutableStateFlow<List<Report>>(emptyList())
    val reports: StateFlow<List<Report>> = _reports

    /** تقرير تعطل جديد ما شافه المستخدم بعد. */
    private val _pending = MutableStateFlow<Report?>(null)
    val pending: StateFlow<Report?> = _pending

    val coroutineHandler = CoroutineExceptionHandler { _, t -> error("coroutine", t) }

    private fun dir() = File(app.filesDir, "crashes").apply { mkdirs() }

    fun install(ctx: Context) {
        app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { write(t, e) } catch (_: Throwable) { }
            if (prev != null) prev.uncaughtException(t, e) else { Process.killProcess(Process.myPid()); System.exit(10) }
        }
        load()
    }

    /** خطأ انمسك بس لازم ينسجل. */
    private var lastSig = ""
    private var lastSigTime = 0L

    @Synchronized
    fun error(where: String, t: Throwable) {
        Log.w("DeDGURD", where, t)
        if (!::app.isInitialized) return
        // نفس الخطأ يتكرر بسرعة (مثلاً لكل حزمة): نسجله مرة كل 30 ثانية
        val sig = where + t.javaClass.name + t.message
        val now = System.currentTimeMillis()
        if (sig == lastSig && now - lastSigTime < 30_000) return
        lastSig = sig; lastSigTime = now
        val line = human.format(Date()) + "  [" + where + "]  " + t.javaClass.simpleName + ": " + t.message +
            "\n" + t.stackTrace.take(6).joinToString("\n") { "      at $it" }
        errors.addFirst(line)
        while (errors.size > 40) errors.removeLast()
        runCatching { File(dir(), "errors.log").appendText(line + "\n\n") }
        runCatching { val f = File(dir(), "errors.log"); if (f.length() > 512 * 1024) f.writeText("") }
    }

    private fun load() {
        val files = dir().listFiles { f -> f.name.startsWith("crash-") }?.sortedByDescending { it.lastModified() } ?: emptyList()
        files.drop(30).forEach { it.delete() }
        _reports.value = files.take(30).map { Report(it.name, it.lastModified(), runCatching { it.readText() }.getOrDefault(""), it) }
        val sp = app.getSharedPreferences("crash", Context.MODE_PRIVATE)
        val last = sp.getString("unseen", null)
        if (last != null) _pending.value = _reports.value.firstOrNull { it.name == last }
    }

    fun markSeen() {
        app.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().remove("unseen").apply()
        _pending.value = null
    }

    fun clearAll() {
        dir().listFiles()?.forEach { it.delete() }
        markSeen()
        _reports.value = emptyList()
    }

    private fun write(thread: Thread, e: Throwable) {
        val now = System.currentTimeMillis()
        val name = "crash-" + stamp.format(Date(now)) + ".txt"
        val text = build(thread, e, now)
        File(dir(), name).writeText(text)
        app.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().putString("unseen", name).commit()
        runCatching { saveToDownloads(name, text) }
    }

    /** يحفظ نسخة بمجلد التنزيلات (بدون أي صلاحية على أندرويد 10+). يرجع اسم المسار. */
    fun saveToDownloads(name: String, text: String): String {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "DeDGURD-$name")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DeDGURD")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val r = app.contentResolver
        val uri: Uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("insert failed")
        r.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
        values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
        r.update(uri, values, null, null)
        return "Download/DeDGURD/DeDGURD-$name"
    }

    private fun build(thread: Thread, e: Throwable, now: Long): String {
        val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
        val pi = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
        val am = runCatching { app.getSystemService(ActivityManager::class.java) }.getOrNull()
        val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val rt = Runtime.getRuntime()
        return buildString {
            appendLine("DeDGURD — تقرير تعطل")
            appendLine("=".repeat(48))
            appendLine("الوقت:        " + human.format(Date(now)))
            appendLine("النسخة:       " + (pi?.versionName ?: "?") + " (" + (pi?.longVersionCode ?: 0) + ")")
            appendLine("الجهاز:       " + Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")")
            appendLine("أندرويد:      " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")  patch " + Build.VERSION.SECURITY_PATCH)
            appendLine("البناء:       " + Build.DISPLAY)
            appendLine("الخيط:        " + thread.name)
            appendLine("الذاكرة:      app " + (rt.totalMemory() - rt.freeMemory()) / 1048576 + "/" + rt.maxMemory() / 1048576 +
                " MB  •  device free " + mem.availMem / 1048576 + " MB" + if (mem.lowMemory) " (LOW)" else "")
            appendLine("الحماية:      " + if (runCatching { Prefs.enabled }.getOrDefault(false)) "مفعلة" else "متوقفة")
            appendLine()
            appendLine("الخطأ")
            appendLine("-".repeat(48))
            append(sw.toString())
            var c = e.cause; var depth = 0
            while (c != null && depth++ < 5) { appendLine("سببه: " + c); c = c.cause }
            appendLine()
            appendLine("أخطاء سابقة انمسكت (الأحدث أولاً)")
            appendLine("-".repeat(48))
            synchronized(this@Crash) { if (errors.isEmpty()) appendLine("لا يوجد") else errors.forEach { appendLine(it); appendLine() } }
            appendLine()
            appendLine("آخر سطور logcat للتطبيق")
            appendLine("-".repeat(48))
            append(logcat())
        }
    }

    private fun logcat(): String = try {
        val p = ProcessBuilder("logcat", "-d", "-t", "400", "--pid=" + Process.myPid(), "-v", "time")
            .redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out.takeLast(60_000)
    } catch (e: Exception) { "تعذر قراءة logcat: ${e.message}\n" }

    /** تقرير يدوي (من الإعدادات) حتى لو ما صار تعطل. */
    fun manualReport(): Report {
        val now = System.currentTimeMillis()
        val name = "report-" + stamp.format(Date(now)) + ".txt"
        val text = build(Thread.currentThread(), Exception("تقرير يدوي (مو تعطل)"), now)
        val f = File(dir(), name).apply { writeText(text) }
        return Report(name, now, text, f)
    }
}

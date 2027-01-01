package space.vvvion.app

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/**
 * When the app falls, the place in the code is written down and told to VVVion at the next start, so that it can be repaired.
 * Only names of the code, the version and the model of the phone: no texts of errors, for they may hold the words of a person.
 */
internal object Crashes {
    private const val PREF = "crashReports"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun prefs(context: Context) = context.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun on(context: Context) = prefs(context).getBoolean(PREF, true)
    fun turn(context: Context, on: Boolean) { prefs(context).edit().putBoolean(PREF, on).apply(); if (!on) home(context).listFiles()?.forEach(File::delete) }
    private fun home(context: Context) = File(context.noBackupFilesDir, "crashes").apply { mkdirs() }

    fun watch(app: Application) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try { if (on(app)) File(home(app), "${System.currentTimeMillis()}.json").writeText(report(app, "crash", traceOf(error)).toString()) } catch (_: Throwable) { }
            before?.uncaughtException(thread, error)
        }
    }
    private fun version(context: Context) = try { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() } catch (_: android.content.pm.PackageManager.NameNotFoundException) { "" }
    private fun report(context: Context, kind: String, trace: String) = JSONObject().put("version", version(context)).put("kind", kind).put("trace", trace).put("device", Build.MANUFACTURER + " " + Build.MODEL).put("system", "Android " + Build.VERSION.RELEASE)

    fun send(context: Context, wire: ChatWire) {
        val app = context.applicationContext
        scope.launch {
            if (!on(app)) return@launch
            try { ended(app) } catch (_: RuntimeException) { }
            val files = home(app).listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
            files.drop(5).forEach(File::delete)
            for (file in files.take(5)) {
                val row = try { JSONObject(file.readText()) } catch (_: JSONException) { file.delete(); continue } catch (_: java.io.IOException) { continue }
                try { wire.post("/crash", row); file.delete() } catch (error: WireError) { if (error.passing || error.status == 404) return@launch; file.delete() }
            }
        }
    }
    /** What the app cannot write down itself: it did not answer for too long, or fell inside a library. Android remembers it. */
    private fun ended(app: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val seen = prefs(app).getLong("exitSeen", 0)
        val all = app.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(null, 0, 10).orEmpty()
        prefs(app).edit().putLong("exitSeen", all.maxOfOrNull { it.timestamp } ?: seen).apply()
        // At the first start of this version the past is not ours to tell.
        if (seen == 0L) return
        for (one in all) {
            if (one.timestamp <= seen) continue
            val kind = when (one.reason) { ApplicationExitInfo.REASON_ANR -> "anr"; ApplicationExitInfo.REASON_CRASH_NATIVE -> "native"; else -> continue }
            val trace = if (kind == "anr") one.traceInputStream?.bufferedReader()?.use { mainFrames(it.lineSequence()) }.orEmpty() else ""
            File(home(app), "${one.timestamp}-$kind.json").writeText(report(app, kind, trace.ifEmpty { if (kind == "anr") "main thread is busy" else "native " + one.processName.substringAfter(':', "main") + " " + one.status }).toString())
        }
    }
}
/** The names of the error and of the code it went through, with its causes. The messages stay on the phone. */
internal fun traceOf(error: Throwable): String {
    val out = ArrayList<String>()
    var now: Throwable? = error
    var deep = 0
    while (now != null && deep++ < 4) {
        out += (if (deep > 1) "Caused by: " else "") + now.javaClass.name
        now.stackTrace.take(if (deep == 1) 30 else 14).forEach { out += "at ${it.className}.${it.methodName}(${it.fileName ?: "?"}:${it.lineNumber})" }
        now = now.cause.takeIf { it !== now }
    }
    return out.take(80).joinToString("\n")
}
/** The frames of the main thread out of the long record of Android. */
internal fun mainFrames(lines: Sequence<String>): String {
    val out = ArrayList<String>()
    var inside = false
    for (line in lines) {
        if (line.startsWith("\"main\"")) { inside = true; continue }
        if (!inside) continue
        if (line.isBlank()) break
        val text = line.trim()
        if (text.startsWith("at ") || text.startsWith("native:")) out += if (text.startsWith("native:")) text.substringAfterLast('/').take(160) else text
        if (out.size >= 40) break
    }
    return out.joinToString("\n")
}

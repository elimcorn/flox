package com.flox.tv

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CrashRecoveryInfo(
    val logFileName: String,
    val logContent: String,
    val lastRouteKey: String?,
    val lastRouteArg: String?
)

/**
 * Uncaught exception handler & crash recovery manager.
 * Captures crash stack traces to private storage without losing accounts,
 * records the last safe route, and prompts the user on next launch to view/export logs or restore.
 */
class FloxCrashHandler(private val context: Context) {

    private val prefs = context.getSharedPreferences("flox_crash_recovery", Context.MODE_PRIVATE)
    private val crashDir = File(context.filesDir, "crash_logs").apply { mkdirs() }
    private var defaultHandler: Thread.UncaughtExceptionHandler? = null

    fun install() {
        defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { persistCrash(thread, throwable) }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    fun recordLastRoute(routeKey: String, routeArg: String? = null) {
        prefs.edit()
            .putString(KEY_LAST_ROUTE, routeKey)
            .putString(KEY_LAST_ROUTE_ARG, routeArg)
            .apply()
    }

    fun getPendingCrash(): CrashRecoveryInfo? {
        if (!prefs.getBoolean(KEY_PENDING_CRASH, false)) return null
        val fileName = prefs.getString(KEY_LAST_LOG_FILE, null) ?: return null
        val file = File(crashDir, fileName)
        if (!file.exists()) return null
        val content = runCatching { file.readText().take(8_000) }.getOrDefault("")
        return CrashRecoveryInfo(
            logFileName = fileName,
            logContent = content,
            lastRouteKey = prefs.getString(KEY_LAST_ROUTE, null),
            lastRouteArg = prefs.getString(KEY_LAST_ROUTE_ARG, null)
        )
    }

    fun acknowledgeCrash() {
        prefs.edit().putBoolean(KEY_PENDING_CRASH, false).apply()
    }

    fun getSummary(): String {
        val logs = crashDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        return if (logs.isEmpty()) {
            "运行正常，暂无崩溃日志"
        } else {
            "本地共有 ${logs.size} 条崩溃日志，最近一条：${logs.first().name}"
        }
    }

    fun exportLatestLog(): String {
        val logs = crashDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        if (logs.isEmpty()) return "当前没有可导出的崩溃日志"
        val outDir = (context.getExternalFilesDir(null) ?: File(context.filesDir, "exports")).apply { mkdirs() }
        val outFile = File(outDir, "flox-crash-report.txt")
        val combined = buildString {
            appendLine("=== Flox v${BuildConfig.VERSION_NAME} Crash Report ===")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine()
            logs.take(3).forEach { f ->
                appendLine("--- ${f.name} ---")
                appendLine(runCatching { f.readText() }.getOrDefault(""))
                appendLine()
            }
        }
        outFile.writeText(combined)
        return "已导出日志到：${outFile.absolutePath}"
    }

    private fun persistCrash(thread: Thread, throwable: Throwable) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val report = buildString {
            appendLine("Timestamp: $stamp")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} / API ${Build.VERSION.SDK_INT}")
            appendLine("Thread: ${thread.name}")
            appendLine("LastRoute: ${prefs.getString(KEY_LAST_ROUTE, "-")}/${prefs.getString(KEY_LAST_ROUTE_ARG, "-")}")
            appendLine()
            appendLine(sw.toString())
        }
        val fileName = "crash_$stamp.log"
        File(crashDir, fileName).writeText(report)

        // Retain only latest 10 crash files
        crashDir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(10)
            ?.forEach { it.delete() }

        prefs.edit()
            .putBoolean(KEY_PENDING_CRASH, true)
            .putString(KEY_LAST_LOG_FILE, fileName)
            .commit()
    }

    companion object {
        private const val KEY_PENDING_CRASH = "has_pending_crash"
        private const val KEY_LAST_LOG_FILE = "last_log_file"
        private const val KEY_LAST_ROUTE = "last_route"
        private const val KEY_LAST_ROUTE_ARG = "last_route_arg"
    }
}

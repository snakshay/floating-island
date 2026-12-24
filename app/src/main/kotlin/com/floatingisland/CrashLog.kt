package com.floatingisland

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes uncaught exceptions to `Download/FloatingIsland/crash-<time>.txt` so a crash can be
 * reported without adb. Nothing is uploaded. Falls back to app-private storage when the
 * Downloads collection cannot be written.
 */
object CrashLog {
    private const val TAG = "FloatingIsland"

    @Volatile
    private var installed = false

    @Synchronized
    fun install(app: Application) {
        if (installed) return
        installed = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { write(app, report(thread, throwable)) }
                .onFailure { Log.e(TAG, "Could not write crash log", it) }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    private fun report(thread: Thread, t: Throwable): String = buildString {
        appendLine("Floating Island crash")
        appendLine("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())}")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("Thread: ${thread.name}")
        appendLine()
        append(StringWriter().also { t.printStackTrace(PrintWriter(it)) }.toString())
    }

    private fun write(app: Application, text: String) {
        val name = "crash-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/FloatingIsland")
        }
        val uri = runCatching {
            app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull()
        val wrote = uri != null && runCatching {
            app.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } != null
        }.getOrDefault(false)
        if (!wrote) {
            val dir = File(app.filesDir, "crash").apply { mkdirs() }
            File(dir, name).writeText(text)
        }
    }
}

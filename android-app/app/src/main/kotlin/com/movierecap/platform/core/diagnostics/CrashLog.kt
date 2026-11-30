package com.movierecap.platform.core.diagnostics

import android.content.Context
import android.os.Build
import android.util.Log
import com.movierecap.platform.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Last-resort crash capture. A process that dies before any UI exists leaves no
 * trace on the phone, so the uncaught handler writes one small text file and
 * then lets the default handler finish the crash. Settings → About offers to
 * share that file, which is what makes a device-only crash diagnosable.
 */
object CrashLog {

    private const val DIR = "diagnostics"
    private const val FILE_NAME = "last_crash.txt"

    fun file(context: Context): File = File(File(context.filesDir, DIR), FILE_NAME)

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            write(appContext, "crash", thread.name, error)
            previous?.uncaughtException(thread, error)
        }
    }

    /** Records a handled failure (e.g. startup) so it can still be shared. */
    fun record(context: Context, error: Throwable, source: String = "startup") {
        write(context.applicationContext, source, Thread.currentThread().name, error)
    }

    private fun write(context: Context, source: String, threadName: String, error: Throwable) {
        runCatching {
            val target = file(context)
            target.parentFile?.mkdirs()
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            target.writeText(
                buildString {
                    appendLine("time=$stamp")
                    appendLine("source=$source")
                    appendLine("thread=$threadName")
                    appendLine("device=${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
                    appendLine("app=${BuildConfig.VERSION_NAME}")
                    appendLine()
                    append(Log.getStackTraceString(error))
                },
            )
        }
    }

    fun lastCrash(context: Context): String? =
        runCatching { file(context).takeIf { it.isFile }?.readText() }.getOrNull()

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }
}

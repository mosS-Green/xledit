package com.xledit.app.core.crash

import android.content.Context
import android.os.Build
import com.xledit.app.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant

object CrashLog {
    private const val DIR_NAME = "crash"
    private const val FILE_NAME = "last.txt"

    private fun crashFile(context: Context): File {
        val dir = File(context.filesDir, DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return File(dir, FILE_NAME)
    }

    fun write(context: Context, threadName: String, throwable: Throwable) {
        runCatching {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            val content = buildString {
                appendLine("Timestamp: ${Instant.now()}")
                appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
                appendLine("Thread: $threadName")
                appendLine()
                append(sw.toString())
            }
            val file = crashFile(context)
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(content)
            if (!tmp.renameTo(file)) {
                file.writeText(content)
                tmp.delete()
            }
        }
    }

    fun read(context: Context): String? = runCatching {
        val file = crashFile(context)
        if (file.exists() && file.length() > 0L) file.readText() else null
    }.getOrNull()

    fun hasCrashLog(context: Context): Boolean = runCatching {
        val file = crashFile(context)
        file.exists() && file.length() > 0L
    }.getOrDefault(false)

    fun clear(context: Context) {
        runCatching {
            crashFile(context).delete()
        }
    }
}

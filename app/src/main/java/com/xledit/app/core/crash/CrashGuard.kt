package com.xledit.app.core.crash

import android.content.Context

object CrashGuard {
    @Volatile
    private var installed = false

    @Volatile
    private var onCrashFlush: (() -> Unit)? = null

    fun setFlushCallback(callback: () -> Unit) {
        onCrashFlush = callback
    }

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                CrashLog.write(appContext, thread.name, throwable)
                runCatching { onCrashFlush?.invoke() }
            } catch (_: Throwable) {
                // Never mask the original exception
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }
}

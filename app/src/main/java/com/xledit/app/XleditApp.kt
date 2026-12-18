package com.xledit.app

import android.app.Application
import com.xledit.app.core.crash.CrashGuard
import com.xledit.app.data.storage.SafAccess
import com.xledit.app.di.appModule
import com.xledit.app.domain.engine.WorkbookSession
import org.koin.android.ext.android.getKoin
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class XleditApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)

        startKoin {
            androidContext(this@XleditApp)
            modules(appModule)
        }

        val session: WorkbookSession = getKoin().get()
        CrashGuard.setFlushCallback {
            session.flushAutosaveSync()
        }

        val safAccess: SafAccess = getKoin().get()
        safAccess.purgeOldExportCache()
    }
}

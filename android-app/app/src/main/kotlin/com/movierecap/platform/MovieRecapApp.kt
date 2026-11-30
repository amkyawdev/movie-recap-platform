package com.movierecap.platform

import android.app.Application
import com.movierecap.platform.core.diagnostics.CrashLog
import com.movierecap.platform.di.AppContainer

class MovieRecapApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
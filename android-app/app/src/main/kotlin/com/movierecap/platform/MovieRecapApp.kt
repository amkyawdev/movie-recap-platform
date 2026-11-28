package com.movierecap.platform

import android.app.Application
import com.movierecap.platform.di.AppContainer

class MovieRecapApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
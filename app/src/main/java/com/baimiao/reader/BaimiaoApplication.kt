package com.baimiao.reader

import android.app.Application
import coil3.SingletonImageLoader

class BaimiaoApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        SingletonImageLoader.setSafe { container.imageLoader }
    }
}

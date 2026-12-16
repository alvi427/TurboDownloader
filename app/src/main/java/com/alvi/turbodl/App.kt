package com.alvi.turbodl

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        DM.init(this)
    }
}

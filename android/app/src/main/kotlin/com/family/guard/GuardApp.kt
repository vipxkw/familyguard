package com.family.guard

import android.app.Application
import com.family.guard.di.ServiceLocator

class GuardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
    }
}

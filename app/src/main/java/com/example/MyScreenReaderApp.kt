package com.example

import android.app.Application
import com.example.core.SafeErrorHandler
import com.example.di.AppContainer
import com.example.service.KeepAliveForegroundService

class MyScreenReaderApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        SafeErrorHandler.install(this)
        try {
            container = AppContainer(this)
            if (KeepAliveForegroundService.isAccessibilityServiceEnabled(this)) {
                KeepAliveForegroundService.start(this)
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(
                this,
                "app startup",
                t,
                "MyScreenReader had a startup problem, trying to continue.",
                speak = false
            )
            if (!::container.isInitialized) {
                container = AppContainer(this)
            }
        }
    }
}

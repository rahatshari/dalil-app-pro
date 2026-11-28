package com.rahatsharif.dalilapp

import android.app.Application
import android.webkit.WebSettings
import androidx.appcompat.app.AppCompatDelegate
import java.util.concurrent.Executors

class DalilApplication : Application() {

    override fun onCreate() {
        // Set light mode once at process start so MainActivity never recreates on Dark Mode phones
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
        super.onCreate()

        // Pre-warm Chromium WebView provider in background during app startup for instant launch
        Executors.newSingleThreadExecutor().execute {
            try {
                WebSettings.getDefaultUserAgent(applicationContext)
            } catch (_: Throwable) {
            }
        }
    }
}

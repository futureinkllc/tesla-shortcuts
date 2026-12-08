package com.futureink.teslashortcuts

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.futureink.teslashortcuts.data.AppSettings
import com.futureink.teslashortcuts.data.ShortcutRepository
import com.futureink.teslashortcuts.tesla.TeslaClient

class App : Application() {
    lateinit var settings: AppSettings
        private set
    lateinit var shortcuts: ShortcutRepository
        private set
    lateinit var tesla: TeslaClient
        private set

    override fun onCreate() {
        super.onCreate()
        settings = AppSettings(this)
        shortcuts = ShortcutRepository(this)
        tesla = TeslaClient(settings)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, "Running shortcuts", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULT, "Shortcut results", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    companion object {
        const val CHANNEL_PROGRESS = "progress"
        const val CHANNEL_RESULT = "result"
    }
}

val android.content.Context.app: App get() = applicationContext as App

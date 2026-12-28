package io.github.bxiidn.andwindow

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import io.github.bxiidn.andwindow.download.Downloads
import io.github.bxiidn.andwindow.vm.VmEngine

class App : Application() {
    lateinit var settings: Settings private set
    lateinit var engine: VmEngine private set
    lateinit var downloads: Downloads private set

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        engine = VmEngine(this, settings)
        downloads = Downloads(this)
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(CHANNEL_VM, getString(R.string.channel_vm), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(CHANNEL_READY, getString(R.string.channel_ready), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CHANNEL_DOWNLOAD, getString(R.string.channel_download), NotificationManager.IMPORTANCE_LOW),
        ))
    }

    companion object {
        const val CHANNEL_VM = "vm"
        const val CHANNEL_READY = "ready"
        const val CHANNEL_DOWNLOAD = "download"
    }
}

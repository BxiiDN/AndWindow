package io.github.bxiidn.andwindow.vm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import io.github.bxiidn.andwindow.App
import io.github.bxiidn.andwindow.MainActivity
import io.github.bxiidn.andwindow.R
import kotlin.concurrent.thread

/** Keeps the process in the foreground, and the CPU awake, for as long as the VM runs. */
class VmService : Service() {
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = (application as App).engine
        if (intent?.action == ACTION_POWER) { engine.powerButton(); return START_NOT_STICKY }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        startForeground(NOTIFICATION, notification(), type)
        if (running) return START_NOT_STICKY
        running = true
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "andwindow:vm")
        thread(name = "vm-process") {
            @Suppress("WakelockTimeout") // released when the VM ends, however long that takes
            lock.acquire()
            try {
                engine.runToCompletion()
            } finally {
                lock.release()
                running = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val power = PendingIntent.getService(this, 1, Intent(this, VmService::class.java).setAction(ACTION_POWER), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, App.CHANNEL_VM)
            .setSmallIcon(R.drawable.ic_window)
            .setContentTitle(getString(R.string.notification_running))
            .setContentText(getString(R.string.notification_open))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.shut_down), power).build())
            .build()
    }

    companion object {
        private const val NOTIFICATION = 1
        private const val ACTION_POWER = "power"
        fun start(context: Context) { context.startForegroundService(Intent(context, VmService::class.java)) }
    }
}

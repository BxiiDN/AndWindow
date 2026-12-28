package io.github.bxiidn.andwindow.vm

import android.app.Notification
import android.app.NotificationManager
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** Keeps the process in the foreground, and the CPU awake, for as long as the VM runs. */
class VmService : Service() {
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = (application as App).engine
        if (intent?.action == ACTION_SAVE) { engine.saveAndClose(); return START_NOT_STICKY }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        startForeground(NOTIFICATION, notification(), type)
        if (running) return START_NOT_STICKY
        running = true
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.cancel(READY)
        val watch = CoroutineScope(Dispatchers.Default).launch {
            launch { engine.install.map { it?.percent }.distinctUntilChanged().drop(1).collect { notifications.notify(NOTIFICATION, notification(it)) } }
            engine.ready.collectLatest { ready ->
                // An open launcher switches to Windows by itself and says so there.
                if (ready) { delay(1500); notifications.notify(READY, readyNotification()) } else notifications.cancel(READY)
            }
        }
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "andwindow:vm")
        thread(name = "vm-process") {
            @Suppress("WakelockTimeout") // released when the VM ends, however long that takes
            lock.acquire()
            try {
                engine.runToCompletion()
            } finally {
                lock.release()
                // A late update would leave a notification nobody takes away.
                runBlocking { watch.cancelAndJoin() }
                notifications.cancel(READY)
                running = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun open() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun readyNotification() = Notification.Builder(this, App.CHANNEL_READY)
        .setSmallIcon(R.drawable.ic_window)
        .setContentTitle(getString(R.string.notification_ready))
        .setContentText(getString(R.string.notification_ready_text))
        .setContentIntent(open())
        .setAutoCancel(true)
        .build()

    /** @param installing percent done, while Windows installs. */
    private fun notification(installing: Int? = null): Notification {
        val save = PendingIntent.getService(this, 1, Intent(this, VmService::class.java).setAction(ACTION_SAVE), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, App.CHANNEL_VM)
            .setSmallIcon(R.drawable.ic_window)
            .setContentTitle(if (installing != null) getString(R.string.notification_installing, installing) else getString(R.string.notification_running))
            .setContentText(getString(if (installing != null) R.string.notification_installing_text else R.string.notification_open))
            .setContentIntent(open())
            .setOnlyAlertOnce(true)
            .apply { if (installing != null) setProgress(100, installing, false) }
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.action_save), save).build())
            .build()
    }

    companion object {
        private const val NOTIFICATION = 1
        private const val READY = 3
        private const val ACTION_SAVE = "save"
        fun start(context: Context) { context.startForegroundService(Intent(context, VmService::class.java)) }
    }
}

package io.github.bxiidn.andwindow.download

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.text.format.Formatter
import io.github.bxiidn.andwindow.App
import io.github.bxiidn.andwindow.MainActivity
import io.github.bxiidn.andwindow.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Shows progress and keeps the transfer alive in the background. The work itself is in [Downloads]. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var lock: PowerManager.WakeLock

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "andwindow:download")
        @Suppress("WakelockTimeout") // released in onDestroy
        lock.acquire()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION, notification(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val downloads = (application as App).downloads
        scope.launch {
            while (downloads.busy) {
                val active = downloads.states.value.values.firstOrNull { it.phase == DownloadState.Phase.RUNNING || it.phase == DownloadState.Phase.VERIFYING }
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(active))
                delay(1000)
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Android 15 ends data transfers after six hours a day; the partial file stays for later. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        (application as App).downloads.pause()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        lock.release()
        super.onDestroy()
    }

    private fun notification(state: DownloadState?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, App.CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_window)
            .setContentTitle(state?.job?.name ?: getString(R.string.downloading))
            .setContentText(state?.let { "${Formatter.formatFileSize(this, it.done)} / ${Formatter.formatFileSize(this, it.total)}" })
            .setProgress(1000, ((state?.fraction ?: 0f) * 1000).toInt(), state == null || state.total <= 0)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val NOTIFICATION = 2
        fun start(context: Context) { context.startForegroundService(Intent(context, DownloadService::class.java)) }
    }
}

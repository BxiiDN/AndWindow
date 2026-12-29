package io.github.bxiidn.andwindow.vm

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

/** Why Windows was gone although nobody had shut it down. */
enum class Ending { MEMORY, SYSTEM, UNKNOWN }

/** What Android noted about the end of an app; the numbers are those of [ApplicationExitInfo]. */
data class ExitNote(val at: Long, val reason: Int, val status: Int, val description: String)

object Endings {
    private const val SIGKILL = 9

    /** @param since when the machine was started: an older note belongs to an earlier life of the app. */
    fun of(note: ExitNote?, since: Long): Ending = when {
        note == null || note.at < since -> Ending.UNKNOWN // the phone was restarted or lost power, or is too old to tell
        note.reason == ApplicationExitInfo.REASON_LOW_MEMORY -> Ending.MEMORY
        // Phones that cannot tell the two apart report being out of memory like this.
        note.reason == ApplicationExitInfo.REASON_SIGNALED && note.status == SIGKILL -> Ending.MEMORY
        note.reason in listOf(
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_OTHER,
            ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_FREEZER,
        ) -> Ending.SYSTEM
        else -> Ending.UNKNOWN
    }

    /** The last note about this app's main process, if this version of Android keeps any. */
    fun last(context: Context): ExitNote? {
        if (Build.VERSION.SDK_INT < 30) return null
        return runCatching {
            context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 8)
                .firstOrNull { it.processName == context.packageName }
                ?.let { ExitNote(it.timestamp, it.reason, it.status, it.description.orEmpty()) }
        }.getOrNull()
    }
}

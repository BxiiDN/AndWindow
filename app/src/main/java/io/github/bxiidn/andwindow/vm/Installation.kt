package io.github.bxiidn.andwindow.vm

import kotlinx.serialization.Serializable

/** Where the automatic installation is. Kept in the settings: it outlives the app being closed. */
@Serializable enum class Setup {
    /** Not begun, or done with everything that needs nobody at the screen. */
    NONE,
    /** Started from the disc: Setup copies Windows to the virtual disk. */
    COPYING,
    /** Started from the disk for the first time: Windows sets up its devices. */
    PREPARING,
}

/** What the launcher shows while Windows installs without a screen. */
data class InstallProgress(val stage: Setup, val percent: Int, val minutes: Int = 0, /** Since the disk was last busy. */ val quietMinutes: Int = 0) {
    /** Setup may have run into something and be asking about it. */
    val stuck get() = quietMinutes >= QUIET_LIMIT
    companion object { const val QUIET_LIMIT = 30 }
}

/** Follows an installation from outside: Windows tells nobody how far it is, but its restarts and its writing show. */
object Installation {
    /** Each stage ends with a restart from the virtual disk; after the second one Windows wants its user. */
    fun after(setup: Setup, boot: BootWatcher.Source): Setup = when {
        boot != BootWatcher.Source.DISK -> setup
        setup == Setup.COPYING -> Setup.PREPARING
        else -> Setup.NONE
    }

    /** @param written bytes this stage has written to the virtual disk. */
    fun percent(stage: Setup, written: Long): Int {
        val (from, to, usual) = when (stage) {
            Setup.NONE -> return 100
            Setup.COPYING -> Triple(0, COPIED, COPY_BYTES)
            Setup.PREPARING -> Triple(COPIED, 100, PREPARE_BYTES)
        }
        // The next stage begins when Windows restarts, not when an estimate says so.
        return (from + (to - from) * written / usual).toInt().coerceIn(from, to - 1)
    }

    // Measured on a complete installation of Windows 11 25H2; see docs/AUDIT.md.
    private const val COPIED = 70
    private const val COPY_BYTES = 18L shl 30
    private const val PREPARE_BYTES = 3L shl 30
}

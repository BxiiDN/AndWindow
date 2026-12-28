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
data class InstallProgress(val stage: Setup, val percent: Int, val minutes: Int = 0, /** Since a drive was last busy. */ val quietMinutes: Int = 0) {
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

    /** @param moved bytes this stage has read from and written to all drives. */
    fun percent(stage: Setup, moved: Long): Int = when (stage) {
        Setup.NONE -> 100
        Setup.COPYING -> along(COPYING, 0, COPIED, moved)
        Setup.PREPARING -> along(PREPARING, COPIED, 100, moved)
    }

    /** The next stage begins when Windows restarts, not when an estimate says so: stop one short of [to]. */
    private fun along(curve: List<Pair<Int, Int>>, from: Int, to: Int, moved: Long): Int {
        val mb = moved shr 20
        val next = curve.indexOfFirst { it.first > mb }
        if (next < 0) return to - 1
        val (x0, y0) = if (next == 0) 0 to from else curve[next - 1]
        val (x1, y1) = curve[next]
        return (y0 + (y1 - y0) * (mb - x0) / (x1 - x0)).toInt().coerceIn(from, to - 1)
    }

    // MiB moved to percent of the time it took, from a complete installation of Windows 11 25H2; see docs/AUDIT.md.
    // Windows copies in bursts and then works for long stretches, so bytes alone would leap ahead and stall.
    private const val COPIED = 70
    private val COPYING = listOf(18000 to 69)
    private val PREPARING = listOf(3000 to 99)
}

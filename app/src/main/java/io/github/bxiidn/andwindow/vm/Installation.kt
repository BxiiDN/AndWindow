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
    /** Started from the disk again: a last stretch of "Installing" before Windows turns to its user. */
    FINISHING,
}

/** What the launcher shows while Windows installs without a screen. */
data class InstallProgress(val stage: Setup, val percent: Int, val minutes: Int = 0, /** Since a drive was last busy. */ val quietMinutes: Int = 0) {
    /** Setup may have run into something and be asking about it. */
    val stuck get() = quietMinutes >= QUIET_LIMIT
    companion object { const val QUIET_LIMIT = 30 }
}

/** Follows an installation from outside: Windows tells nobody how far it is, but its restarts and its reading and writing show. */
object Installation {
    fun after(setup: Setup, boot: BootWatcher.Source): Setup = when {
        boot != BootWatcher.Source.DISK -> setup
        setup == Setup.COPYING -> Setup.PREPARING
        setup == Setup.PREPARING -> Setup.FINISHING
        else -> Setup.NONE
    }

    /** Whether Windows has got past "Installing" and wants its user. @param moved as in [percent]. */
    fun through(stage: Setup, moved: Long) = stage == Setup.FINISHING && moved shr 20 >= WELCOME

    /** @param moved bytes this stage has read from and written to all drives. */
    fun percent(stage: Setup, moved: Long): Int = when (stage) {
        Setup.NONE -> 100
        Setup.COPYING -> along(COPYING, 0, 51, moved)
        Setup.PREPARING -> along(PREPARING, 51, 97, moved)
        Setup.FINISHING -> along(FINISHING, 97, 100, moved)
    }

    /** The next stage begins when Windows restarts, not when an estimate says so: stop one short of [to]. */
    private fun along(curve: List<Pair<Int, Int>>, from: Int, to: Int, moved: Long): Int {
        val mb = moved shr 20
        val next = curve.indexOfFirst { it.first > mb }
        if (next < 0) return to - 1
        val (x0, y0) = if (next == 0) 0 to 0 else curve[next - 1]
        val (x1, y1) = curve[next]
        val share = y0 + (y1 - y0) * (mb - x0).toFloat() / (x1 - x0)
        return (from + (to - from) * share / 100).toInt().coerceIn(from, to - 1)
    }

    // MiB moved to percent of the stage's time, recorded from a complete installation of Windows 11 25H2; see
    // docs/AUDIT.md. Windows copies in bursts and then works for long stretches: bytes alone would leap and stall.
    private val COPYING = listOf(
        1817 to 10, 4288 to 20, 6559 to 25, 10353 to 30, 11603 to 35, 15192 to 40, 18142 to 45, 20081 to 55,
        20663 to 60, 20919 to 65, 21381 to 70, 21495 to 75, 21566 to 80, 23006 to 85, 23072 to 90, 23129 to 95, 23250 to 100,
    )
    private val PREPARING = listOf(
        269 to 5, 1395 to 10, 1425 to 15, 2544 to 20, 3229 to 25, 3522 to 30, 3866 to 35, 4004 to 40, 4087 to 45, 4230 to 50, 4343 to 55,
        4421 to 60, 4489 to 65, 4598 to 70, 4679 to 75, 4699 to 80, 4720 to 85, 4790 to 90, 4872 to 95, 5040 to 100,
    )
    // "Installing" stays until some 600 MiB; the first setup screen reads as much again at once.
    private const val WELCOME = 900
    private val FINISHING = listOf(WELCOME to 100)
}

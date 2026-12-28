package io.github.bxiidn.andwindow.vm

/** Reads the firmware's serial console to learn what it boots: `BdsDxe: starting Boot0001 "..." from ...`. */
object BootWatcher {
    enum class Source {
        DISC, DISK,
        /** Nothing would start, so the firmware offers its own command line. */
        SHELL,
    }

    private val line = Regex("""BdsDxe: starting Boot[0-9A-F]{4} "([^"]*)" from ([^\r\n]*)[\r\n]""")

    fun parse(serial: String): List<Source> = line.findAll(serial).mapNotNull {
        val (name, path) = it.destructured
        when {
            // Installed systems register their own entry, addressed by partition: HD(1,GPT,...)
            name.contains("NVMe") || path.startsWith("HD(") || path.contains("/NVMe(") -> Source.DISK
            path.contains("/USB(") -> Source.DISC
            name == "EFI Internal Shell" -> Source.SHELL
            else -> null
        }
    }.toList()
}

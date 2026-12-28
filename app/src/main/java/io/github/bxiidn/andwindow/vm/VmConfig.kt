package io.github.bxiidn.andwindow.vm

import kotlinx.serialization.Serializable

@Serializable enum class TouchMode { DIRECT, TRACKPAD, MULTITOUCH }
@Serializable enum class CpuModel(val qemu: String) { BALANCED("cortex-a76"), SERVER("neoverse-n1"), MAX("max,pauth-impdef=on") }
@Serializable enum class Accel { AUTO, TCG }

/** Where the install medium comes from: a file the app downloaded, or a document the user picked. */
@Serializable
data class Medium(
    val name: String,
    val path: String? = null,
    val uri: String? = null,
    val language: String = "en-US",
    val windows: Boolean = true,
)

@Serializable
data class VmConfig(
    val medium: Medium? = null,
    val ramMb: Int = 4096,
    val cpuCores: Int = 4,
    val diskGb: Int = 64,
    /** Directory that holds the disk; empty means internal storage. */
    val volume: String = "",
    val width: Int = 1280,
    val height: Int = 720,
    val gpuRender: Boolean = true,
    val smoothScaling: Boolean = true,
    val touchMode: TouchMode = TouchMode.DIRECT,
    val audio: Boolean = true,
    val network: Boolean = true,
    val cpuModel: CpuModel = CpuModel.BALANCED,
    val accel: Accel = Accel.AUTO,
    val tbCacheMb: Int = 512,
    val autoInstall: Boolean = true,
    val tuneWindows: Boolean = true,
    val userName: String = "User",
    /** The firmware has started an operating system from the virtual disk at least once. */
    val installed: Boolean = false,
    /** How far the automatic installation has come; the launcher shows it instead of the screen. */
    val setup: Setup = Setup.NONE,
) {
    /** Starting now would install Windows without asking anything. */
    val installsAlone get() = !installed && autoInstall && medium?.windows == true

    /** Clamp everything that reaches the QEMU command line; a hand-edited file must not break the VM. */
    fun sanitized() = copy(
        ramMb = (ramMb / 256 * 256).coerceIn(MIN_RAM_MB, MAX_RAM_MB),
        cpuCores = cpuCores.coerceIn(1, MAX_CORES),
        diskGb = diskGb.coerceIn(MIN_DISK_GB, MAX_DISK_GB),
        width = (width / 8 * 8).coerceIn(640, 3840),
        height = (height / 2 * 2).coerceIn(480, 2400),
        tbCacheMb = tbCacheMb.coerceIn(128, 2048),
        userName = userName.filter { it.isLetterOrDigit() || it in " _-" }.trim().take(20).ifEmpty { "User" },
    )

    companion object {
        const val MIN_RAM_MB = 2048
        const val MAX_RAM_MB = 32768
        const val MAX_CORES = 16
        const val MIN_DISK_GB = 32
        const val MAX_DISK_GB = 2048
    }
}

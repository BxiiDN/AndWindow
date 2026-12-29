package io.github.bxiidn.andwindow.vm

import kotlin.math.roundToInt

/** What the phone told us about itself. */
data class DeviceFacts(
    val name: String,
    val chip: String,
    val android: Int,
    val arm64: Boolean,
    val ramMb: Int,
    val maxRamMb: Int,
    /** Highest clock of every core in kHz; empty where the phone hides it. */
    val coreKhz: List<Int>,
    val cores: Int,
    /** ARMv8.1 atomic instructions: without them the guest's cores wait for each other far more. */
    val atomics: Boolean,
    /** Free bytes where the disk goes. */
    val freeBytes: Long,
    val volume: String = "",
    val gles3: Boolean,
    val kvm: Boolean,
    val screenWidth: Int,
    val screenHeight: Int,
    val lowRam: Boolean = false,
)

enum class Grade { GOOD, FAIR, POOR, BLOCKED }

enum class Topic { PROCESSOR, CORES, MEMORY, STORAGE, GRAPHICS, VIRTUALISATION }

data class Finding(val topic: Topic, val grade: Grade)

data class DeviceReport(val facts: DeviceFacts, val grade: Grade, val findings: List<Finding>, val fastCores: Int, val recommended: VmConfig)

/** Turns [DeviceFacts] into an honest verdict and the settings that start Windows soonest. Pure. */
object DeviceCheck {
    fun assess(f: DeviceFacts, current: VmConfig, hasDisk: Boolean = false, hasMedium: Boolean = false): DeviceReport {
        val fast = fastCores(f)
        val findings = listOf(
            Finding(Topic.PROCESSOR, when {
                !f.arm64 -> Grade.BLOCKED
                f.atomics && (f.coreKhz.maxOrNull() ?: 0) >= 2_800_000 -> Grade.GOOD
                f.atomics -> Grade.FAIR
                else -> Grade.POOR
            }),
            Finding(Topic.CORES, if (fast >= 4) Grade.GOOD else if (fast >= 3) Grade.FAIR else Grade.POOR),
            Finding(Topic.MEMORY, when {
                f.ramMb < 3500 || f.lowRam -> Grade.BLOCKED
                f.ramMb < 5500 -> Grade.POOR
                f.ramMb < ROOMY_MB -> Grade.FAIR
                else -> Grade.GOOD
            }),
            Finding(Topic.STORAGE, needed(hasDisk, hasMedium).let { need ->
                if (f.freeBytes >= need + 15 * GB) Grade.GOOD else if (f.freeBytes >= need) Grade.FAIR else Grade.BLOCKED
            }),
            Finding(Topic.GRAPHICS, if (f.gles3) Grade.GOOD else Grade.FAIR),
            Finding(Topic.VIRTUALISATION, if (f.kvm) Grade.GOOD else Grade.POOR),
        )
        // KVM is so rare that its absence is normal, not a fault of this phone; it caps the verdict instead.
        val worst = findings.filter { it.topic != Topic.VIRTUALISATION }.maxOf { it.grade }
        val grade = if (f.kvm) worst else maxOf(worst, Grade.FAIR)
        return DeviceReport(f, grade, findings, fast, recommend(f, fast, current, hasDisk))
    }

    /**
     * Windows shares locks between its processors, so one virtual processor on a slow core holds up all the others.
     * Only cores that are clearly faster than the slowest group count.
     */
    fun fastCores(f: DeviceFacts): Int {
        val slowest = f.coreKhz.minOrNull()
        val fastest = f.coreKhz.maxOrNull()
        val known = f.coreKhz.size == f.cores && slowest != null && fastest != null && slowest > 0
        val fast = if (known && fastest!! > slowest!! * 1.1) f.coreKhz.count { it > slowest * 1.1 } else f.cores - 1
        return fast.coerceIn(1, 8)
    }

    /** Bytes still to come: the ISO, and what Windows occupies after installing. */
    fun needed(hasDisk: Boolean, hasMedium: Boolean): Long = if (hasDisk) 4 * GB else 20 * GB + if (hasMedium) 0 else 8 * GB

    private fun recommend(f: DeviceFacts, fast: Int, current: VmConfig, hasDisk: Boolean): VmConfig {
        // Half the memory: less makes Windows swap, more makes Android close the machine. An 8 GB phone sits on the edge:
        // with half gone Android closed Windows on one, and Windows still runs well with 512 MB less.
        val ram = (f.ramMb / 2 / 512 * 512 - if (f.ramMb in 7000 until ROOMY_MB) 512 else 0).coerceIn(VmConfig.MIN_RAM_MB, 8192).coerceAtMost(f.maxRamMb)
        val long = maxOf(f.screenWidth, f.screenHeight)
        val short = minOf(f.screenWidth, f.screenHeight).coerceAtLeast(1)
        val width = (720f * long / short / 8).roundToInt() * 8
        return current.copy(
            ramMb = ram,
            cpuCores = fast.coerceIn(2, 8),
            diskGb = if (hasDisk) current.diskGb else 64,
            volume = if (hasDisk) current.volume else f.volume,
            width = width, height = 720,
            gpuRender = f.gles3,
            cpuModel = CpuModel.BALANCED,
            accel = Accel.AUTO,
            tbCacheMb = if (f.ramMb >= ROOMY_MB) 1024 else if (f.ramMb >= 7000) 512 else 256,
            tuneWindows = true, autoInstall = true,
        ).sanitized()
    }

    private const val ROOMY_MB = 10500
    private const val GB = 1_000_000_000L
}

package io.github.bxiidn.andwindow

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import io.github.bxiidn.andwindow.vm.DeviceFacts
import io.github.bxiidn.andwindow.vm.VmEngine
import java.io.File

/** Reads [DeviceFacts] from the phone. Touches files; keep off the main thread. */
object DeviceProbe {
    fun read(context: Context, engine: VmEngine): DeviceFacts {
        val activity = context.getSystemService(ActivityManager::class.java)
        val metrics = context.resources.displayMetrics
        val best = engine.volumes().maxByOrNull { it.second } ?: ("" to 0L)
        val internal = engine.volumes().firstOrNull { it.first.isEmpty() } ?: best
        // Internal storage is far faster than a card; leave it only when Windows does not fit.
        val place = if (internal.second >= 35_000_000_000) internal else best
        val cores = Runtime.getRuntime().availableProcessors()
        return DeviceFacts(
            name = listOf(Build.MANUFACTURER, Build.MODEL).let { (maker, model) -> if (model.startsWith(maker, true)) model else "$maker $model" }.replaceFirstChar(Char::uppercase),
            chip = if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL != Build.UNKNOWN) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE,
            android = Build.VERSION.SDK_INT,
            arm64 = "arm64-v8a" in Build.SUPPORTED_64_BIT_ABIS,
            ramMb = Settings.deviceRamMb(context), maxRamMb = Settings.maxRamMb(context),
            coreKhz = (0 until cores).mapNotNull { n ->
                runCatching { File("/sys/devices/system/cpu/cpu$n/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }.getOrNull()
            },
            cores = cores,
            atomics = runCatching { File("/proc/cpuinfo").useLines { lines -> lines.any { it.startsWith("Features") && " atomics" in it } } }.getOrDefault(false),
            freeBytes = place.second, volume = place.first,
            gles3 = activity.deviceConfigurationInfo.reqGlEsVersion >= 0x30000,
            kvm = VmEngine.kvmUsable(),
            screenWidth = metrics.widthPixels, screenHeight = metrics.heightPixels,
            lowRam = activity.isLowRamDevice,
        )
    }
}

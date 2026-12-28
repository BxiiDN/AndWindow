package io.github.bxiidn.andwindow

import android.app.ActivityManager
import android.content.Context
import android.util.AtomicFile
import io.github.bxiidn.andwindow.vm.VmConfig
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** The VM's configuration, kept as one JSON file. */
class Settings(context: Context) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; prettyPrint = true }
    private val file = AtomicFile(File(context.filesDir, "vm.json"))
    private val state = MutableStateFlow(load(context))
    val config: StateFlow<VmConfig> = state.asStateFlow()

    private fun load(context: Context): VmConfig = runCatching {
        json.decodeFromString<VmConfig>(file.readFully().decodeToString()).sanitized()
    }.getOrElse { defaults(context) }

    @Synchronized
    fun update(change: (VmConfig) -> VmConfig) {
        val next = change(state.value).sanitized()
        if (next == state.value) return
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(VmConfig.serializer(), next).toByteArray())
            file.finishWrite(out)
        } catch (e: java.io.IOException) {
            file.failWrite(out)
        }
        state.value = next
    }

    companion object {
        fun deviceRamMb(context: Context): Int = ActivityManager.MemoryInfo().also {
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
        }.let { (it.totalMem shr 20).toInt() }

        /** Android itself needs room too: beyond this it starts killing apps, ours first. */
        fun maxRamMb(context: Context) = (deviceRamMb(context) * 3 / 4 / 512 * 512).coerceAtLeast(VmConfig.MIN_RAM_MB)

        fun defaults(context: Context) = VmConfig(
            ramMb = (deviceRamMb(context) / 2).coerceIn(2048, 6144),
            // The two slowest cores of a phone rarely help a guest and keep the UI responsive instead.
            cpuCores = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 6),
        ).sanitized()
    }
}

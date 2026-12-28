package io.github.bxiidn.andwindow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.vm.VmConfig
import kotlin.math.roundToInt

typealias Change = ((VmConfig) -> VmConfig) -> Unit

/** What the phone can offer, for the editors' limits and explanations. */
data class Device(
    val ramMb: Int = 16384,
    val maxRamMb: Int = 12288,
    val cores: Int = 8,
    /** Storage locations as (directory, free bytes); the first is internal. */
    val volumes: List<Pair<String, Long>> = listOf("" to 100_000_000_000),
    /** Size of the existing virtual disk in GB, 0 if there is none. */
    val diskGb: Int = 0,
    val screenWidth: Int = 2400,
    val screenHeight: Int = 1080,
    val kvm: Boolean = false,
)

@Composable
fun RamEditor(config: VmConfig, device: Device, change: Change) {
    val max = maxOf(device.maxRamMb, VmConfig.MIN_RAM_MB + 512)
    Dial(
        stringResource(R.string.tile_ram), stringResource(R.string.unit_gb, gb(config.ramMb)), config.ramMb.toFloat(),
        VmConfig.MIN_RAM_MB.toFloat()..max.toFloat(), (max - VmConfig.MIN_RAM_MB) / 512 - 1,
        stringResource(R.string.ram_about, gb((device.ramMb / 1024f).roundToInt() * 1024)),
    ) { v -> change { it.copy(ramMb = (v / 512).roundToInt() * 512) } }
}

@Composable
fun CpuEditor(config: VmConfig, device: Device, change: Change) {
    val max = device.cores.coerceIn(2, VmConfig.MAX_CORES)
    Dial(
        stringResource(R.string.tile_cpu), stringResource(R.string.cores, config.cpuCores), config.cpuCores.toFloat(),
        1f..max.toFloat(), (max - 2).coerceAtLeast(0), stringResource(R.string.cpu_about, device.cores),
    ) { v -> change { it.copy(cpuCores = v.roundToInt()) } }
}

private val DISK_SIZES = listOf(32, 48, 64, 96, 128, 192, 256, 384, 512, 1024)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiskEditor(config: VmConfig, device: Device, change: Change) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val sizes = DISK_SIZES.filter { it >= device.diskGb }.ifEmpty { listOf(device.diskGb) }
        val index = sizes.indexOfFirst { it >= config.diskGb }.let { if (it < 0) sizes.lastIndex else it }
        Dial(
            stringResource(R.string.tile_disk), stringResource(R.string.unit_gb, "${config.diskGb}"), index.toFloat(),
            0f..sizes.lastIndex.coerceAtLeast(1).toFloat(), (sizes.size - 2).coerceAtLeast(0), stringResource(R.string.disk_about),
        ) { v -> change { it.copy(diskGb = sizes[v.roundToInt().coerceIn(sizes.indices)]) } }
        val free = device.volumes.firstOrNull { it.first == config.volume }?.second
        if (device.diskGb == 0 && free != null && free < NEEDED) Notice(stringResource(R.string.disk_low, bytes(free)))
        // The disk stays where it was created.
        if (device.diskGb == 0 && device.volumes.size > 1) {
            Text(stringResource(R.string.disk_where), style = MaterialTheme.typography.titleSmall, color = Room.Cream)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((path, space) in device.volumes) {
                    val label = stringResource(if (path.isEmpty()) R.string.disk_internal else R.string.disk_card, bytes(space))
                    Choice(label, config.volume == path) { change { it.copy(volume = path) } }
                }
            }
        }
    }
}

private const val NEEDED = 25_000_000_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DisplayEditor(config: VmConfig, device: Device, change: Change) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(stringResource(R.string.tile_display), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Room.Cream)
            Text("${config.width}×${config.height}", style = MaterialTheme.typography.headlineSmall, color = Room.Cream)
        }
        // A shape that fills this phone edge to edge, at a height a translated CPU can keep up with.
        val long = maxOf(device.screenWidth, device.screenHeight)
        val short = minOf(device.screenWidth, device.screenHeight)
        val match = (720f * long / short / 8).roundToInt() * 8 to 720
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((size, label) in listOf(
                match to stringResource(R.string.display_match), (1024 to 768) to "1024×768", (1280 to 720) to "1280×720", (1600 to 900) to "1600×900", (1920 to 1080) to "1920×1080",
            )) Choice(label, config.width == size.first && config.height == size.second) { change { it.copy(width = size.first, height = size.second) } }
        }
        Text(stringResource(R.string.display_custom), style = MaterialTheme.typography.titleSmall, color = Room.Cream)
        var width by remember(config.width) { mutableStateOf("${config.width}") }
        var height by remember(config.height) { mutableStateOf("${config.height}") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((label, value, set) in listOf(
                Triple(R.string.width, width) { v: String -> width = v }, Triple(R.string.height, height) { v: String -> height = v },
            )) OutlinedTextField(
                value, { set(it.filter(Char::isDigit).take(4)) }, Modifier.weight(1f), label = { Text(stringResource(label)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = MaterialTheme.shapes.small,
            )
            val valid = (width.toIntOrNull() ?: 0) in 640..3840 && (height.toIntOrNull() ?: 0) in 480..2400
            QuietButton(stringResource(R.string.apply), enabled = valid) { change { it.copy(width = width.toInt(), height = height.toInt()) } }
        }
        Text(stringResource(R.string.display_about), style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
    }
}

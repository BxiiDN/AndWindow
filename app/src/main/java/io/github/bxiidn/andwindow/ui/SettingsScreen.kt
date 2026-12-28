package io.github.bxiidn.andwindow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bxiidn.andwindow.BuildConfig
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.vm.Accel
import io.github.bxiidn.andwindow.vm.CpuModel
import io.github.bxiidn.andwindow.vm.VmConfig
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    config: VmConfig, device: Device, running: Boolean, saved: Boolean, change: Change,
    onDeleteDisk: () -> Unit, onLog: () -> Unit, onCheck: () -> Unit, onSource: () -> Unit, onBack: () -> Unit,
) = Page(stringResource(R.string.settings), onBack) {
    if (running) Notice(stringResource(R.string.restart_note))
    if (!running && saved) Notice(stringResource(R.string.saved_note))
    Section(stringResource(R.string.section_hardware)) {
        QuietButton(stringResource(R.string.check_title), Modifier.fillMaxWidth(), onClick = onCheck)
        RamEditor(config, device, change)
        CpuEditor(config, device, change)
        DiskEditor(config, device, change)
        SwitchRow(stringResource(R.string.network_title), stringResource(R.string.network_about), config.network) { v -> change { it.copy(network = v) } }
        SwitchRow(stringResource(R.string.audio_title), stringResource(R.string.audio_about), config.audio) { v -> change { it.copy(audio = v) } }
    }
    Section(stringResource(R.string.section_picture)) {
        DisplayEditor(config, device, change)
        SwitchRow(stringResource(R.string.gpu_title), stringResource(R.string.gpu_about), config.gpuRender) { v -> change { it.copy(gpuRender = v) } }
        SwitchRow(stringResource(R.string.smooth_title), stringResource(R.string.smooth_about), config.smoothScaling) { v -> change { it.copy(smoothScaling = v) } }
        Text(stringResource(R.string.touch_title), style = MaterialTheme.typography.titleMedium, color = Room.Cream)
        TouchPicker(config.touchMode) { v -> change { it.copy(touchMode = v) } }
    }
    if (!config.installed) Section(stringResource(R.string.section_install)) {
        SwitchRow(stringResource(R.string.auto_title), stringResource(R.string.auto_about), config.autoInstall) { v -> change { it.copy(autoInstall = v) } }
        if (config.autoInstall) {
            SwitchRow(stringResource(R.string.tune_title), stringResource(R.string.tune_about), config.tuneWindows) { v -> change { it.copy(tuneWindows = v) } }
            var name by remember { mutableStateOf(config.userName) }
            OutlinedTextField(
                name, { v -> name = v.take(20); change { it.copy(userName = v) } }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.user_title)) }, singleLine = true, shape = MaterialTheme.shapes.small,
            )
        }
    }
    Section(stringResource(R.string.section_advanced)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.cpu_model), style = MaterialTheme.typography.titleMedium, color = Room.Cream)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((model, label) in listOf(CpuModel.BALANCED to R.string.cpu_balanced, CpuModel.SERVER to R.string.cpu_server, CpuModel.MAX to R.string.cpu_max)) {
                    Choice(stringResource(label), config.cpuModel == model) { change { it.copy(cpuModel = model) } }
                }
            }
            Text(stringResource(R.string.cpu_model_about), style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
        }
        SwitchRow(
            stringResource(R.string.kvm_title), stringResource(if (device.kvm) R.string.kvm_yes else R.string.kvm_no), config.accel == Accel.AUTO && device.kvm, device.kvm,
        ) { v -> change { it.copy(accel = if (v) Accel.AUTO else Accel.TCG) } }
        Dial(
            stringResource(R.string.cache_title), "${config.tbCacheMb} MB", config.tbCacheMb.toFloat(), 256f..1024f, 2, stringResource(R.string.cache_about, config.tbCacheMb),
        ) { v -> change { it.copy(tbCacheMb = (v / 256).roundToInt() * 256) } }
        QuietButton(stringResource(R.string.log), Modifier.fillMaxWidth(), onClick = onLog)
    }
    if (device.diskGb > 0) Section(stringResource(R.string.section_danger)) {
        var asking by remember { mutableStateOf(false) }
        Text(stringResource(R.string.delete_disk_about), style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
        QuietButton(stringResource(R.string.delete_disk), Modifier.fillMaxWidth(), enabled = !running) { asking = true }
        if (asking) Confirm(
            stringResource(R.string.delete_disk_confirm), stringResource(R.string.delete_disk_text), stringResource(R.string.delete), { asking = false },
        ) { asking = false; onDeleteDisk() }
    }
    Section(stringResource(R.string.about)) {
        Text(stringResource(R.string.about_text, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
        QuietButton(stringResource(R.string.source_code), Modifier.fillMaxWidth(), onClick = onSource)
    }
}

package io.github.bxiidn.andwindow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.vm.DeviceReport
import io.github.bxiidn.andwindow.vm.Finding
import io.github.bxiidn.andwindow.vm.Grade
import io.github.bxiidn.andwindow.vm.Topic
import io.github.bxiidn.andwindow.vm.VmConfig

/** The settings the check decides about; anything else the user chose stays out of the comparison. */
fun DeviceReport.applied(config: VmConfig) = config.ramMb == recommended.ramMb && config.cpuCores == recommended.cpuCores &&
    config.width == recommended.width && config.height == recommended.height && config.tbCacheMb == recommended.tbCacheMb &&
    config.volume == recommended.volume && config.gpuRender == recommended.gpuRender && config.cpuModel == recommended.cpuModel

private val Grade.color get() = when (this) {
    Grade.GOOD -> Room.Leaf
    Grade.FAIR -> Room.Sun
    Grade.POOR, Grade.BLOCKED -> Room.Coral
}
private val Grade.bars get() = 3 - ordinal

/** What keeps Android, and Xiaomi's own housekeeping on top of it, from ending the app. */
class KeepRunning(
    val batterySaved: Boolean = false,
    val xiaomi: Boolean = false,
    val battery: () -> Unit = {},
    val autostart: () -> Unit = {},
    val vendorBattery: () -> Unit = {},
)

/** Signal bars: readable without telling colours apart. */
@Composable
private fun Bars(grade: Grade, modifier: Modifier = Modifier) = Canvas(modifier) {
    val gap = size.width * .12f
    val w = (size.width - gap * 2) / 3
    for (i in 0..2) {
        val h = size.height * (i + 1.4f) / 3.4f
        drawRoundRect(if (i < grade.bars) grade.color else Color(0xFF2B5C64), Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(w * .3f))
    }
}

@Composable
private fun verdict(grade: Grade) = stringResource(when (grade) {
    Grade.GOOD -> R.string.check_good
    Grade.FAIR -> R.string.check_fair
    Grade.POOR -> R.string.check_poor
    Grade.BLOCKED -> R.string.check_blocked
})

/** The one-line summary on the home screen. */
@Composable
fun CheckCard(report: DeviceReport, applied: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Room.Panel).clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Bars(report.grade, Modifier.size(34.dp, 30.dp))
        Column(Modifier.weight(1f)) {
            Text(verdict(report.grade), style = MaterialTheme.typography.titleMedium, color = Room.Cream)
            Text(
                if (applied) stringResource(R.string.check_applied)
                else stringResource(R.string.check_suggest, gb(report.recommended.ramMb), report.recommended.cpuCores),
                style = MaterialTheme.typography.bodyMedium, color = Room.Mist,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(24.dp), tint = Room.Mist)
    }
}

@Composable
fun CheckScreen(report: DeviceReport, config: VmConfig, running: Boolean, onApply: () -> Unit, onBack: () -> Unit, keep: KeepRunning = KeepRunning()) =
    Page(stringResource(R.string.check_title), onBack) {
        val r = report.recommended
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xFF1D5E73)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Bars(report.grade, Modifier.size(48.dp, 42.dp))
                Column(Modifier.weight(1f)) {
                    Text(verdict(report.grade), style = MaterialTheme.typography.headlineSmall, color = Room.Cream)
                    Text("${report.facts.name}, ${report.facts.chip}", style = MaterialTheme.typography.bodyMedium, color = Room.Cream)
                }
            }
            Text(
                stringResource(when {
                    report.grade == Grade.BLOCKED -> R.string.check_blocked_about
                    report.facts.kvm -> R.string.check_kvm_about
                    report.grade == Grade.POOR -> R.string.check_poor_about
                    else -> R.string.check_fair_about
                }), style = MaterialTheme.typography.bodyLarge, color = Room.Cream,
            )
        }
        Section(stringResource(R.string.check_recommended)) {
            for ((label, now, next) in listOf(
                Triple(R.string.tile_ram, stringResource(R.string.unit_gb, gb(config.ramMb)), stringResource(R.string.unit_gb, gb(r.ramMb))),
                Triple(R.string.tile_cpu, stringResource(R.string.cores, config.cpuCores), stringResource(R.string.cores, r.cpuCores)),
                Triple(R.string.tile_display, "${config.width}×${config.height}", "${r.width}×${r.height}"),
                Triple(R.string.cache_title, "${config.tbCacheMb} MB", "${r.tbCacheMb} MB"),
            )) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Room.Mist)
                if (now != next) Text(stringResource(R.string.check_now, now), Modifier.padding(end = 14.dp), style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
                Text(next, style = MaterialTheme.typography.titleLarge, color = Room.Cream)
            }
            if (report.applied(config)) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Check, null, Modifier.size(22.dp), tint = Room.Leaf)
                Text(stringResource(R.string.check_applied), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium, color = Room.Leaf)
            } else Cta(stringResource(R.string.check_apply), Modifier.fillMaxWidth(), onClick = onApply)
            if (running) Text(stringResource(R.string.restart_note), style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
        }
        Section(stringResource(R.string.keep_title)) {
            if (keep.batterySaved) Notice(stringResource(R.string.keep_ask), stringResource(R.string.install_battery_allow), keep.battery)
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Check, null, Modifier.size(22.dp), tint = Room.Leaf)
                Text(stringResource(R.string.keep_done), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge, color = Room.Leaf)
            }
            if (keep.xiaomi) {
                Text(stringResource(R.string.keep_xiaomi), style = MaterialTheme.typography.bodyLarge, color = Room.Cream)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuietButton(stringResource(R.string.keep_autostart), Modifier.weight(1f), onClick = keep.autostart)
                    QuietButton(stringResource(R.string.keep_battery), Modifier.weight(1f), onClick = keep.vendorBattery)
                }
            }
            Text(stringResource(R.string.keep_save), style = MaterialTheme.typography.bodyLarge, color = Room.Cream)
        }
        Section(stringResource(R.string.check_found)) { for (f in report.findings) Detail(f, report) }
        Section(stringResource(R.string.check_tips)) {
            for (tip in listOfNotNull(R.string.tip_save, R.string.tip_charge, R.string.tip_cool, R.string.tip_phantom.takeIf { report.facts.android >= 31 })) {
                Text(stringResource(tip), style = MaterialTheme.typography.bodyLarge, color = Room.Cream)
            }
        }
    }

@Composable
private fun Detail(finding: Finding, report: DeviceReport) {
    val f = report.facts
    val (title, about) = when (finding.topic) {
        Topic.PROCESSOR -> stringResource(R.string.tile_cpu) to stringResource(
            if (!f.arm64) R.string.found_no_arm else if (f.atomics) R.string.found_atomics else R.string.found_no_atomics,
        )
        Topic.CORES -> stringResource(R.string.found_cores) to stringResource(R.string.found_cores_about, report.fastCores, f.cores)
        Topic.MEMORY -> stringResource(R.string.tile_ram) to stringResource(R.string.found_memory, gb((f.ramMb + 512) / 1024 * 1024))
        Topic.STORAGE -> stringResource(R.string.tile_disk) to stringResource(R.string.found_storage, bytes(f.freeBytes))
        Topic.GRAPHICS -> stringResource(R.string.gpu_title) to stringResource(if (f.gles3) R.string.found_gpu else R.string.found_no_gpu)
        Topic.VIRTUALISATION -> stringResource(R.string.found_kvm) to stringResource(if (f.kvm) R.string.kvm_yes else R.string.found_no_kvm)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.width(30.dp).padding(top = 3.dp)) { Bars(finding.grade, Modifier.size(28.dp, 24.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Room.Cream)
            Text(about, style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
        }
    }
}

package io.github.bxiidn.andwindow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.download.DownloadState
import io.github.bxiidn.andwindow.vm.DeviceReport
import io.github.bxiidn.andwindow.vm.InstallProgress
import io.github.bxiidn.andwindow.vm.Installation
import io.github.bxiidn.andwindow.vm.Setup
import io.github.bxiidn.andwindow.vm.Ending
import io.github.bxiidn.andwindow.vm.TouchMode
import io.github.bxiidn.andwindow.vm.VmConfig
import io.github.bxiidn.andwindow.vm.VmState

enum class Tile { RAM, CPU, DISK, DISPLAY }

data class HomeState(
    val config: VmConfig,
    val vm: VmState = VmState.Off,
    val download: DownloadState? = null,
    val diskUsed: Long = 0,
    val maxRamMb: Int = 12288,
    val deviceCores: Int = 8,
    val kvm: Boolean = false,
    /** A saved session is waiting. */
    val saved: Boolean = false,
    val report: DeviceReport? = null,
    val install: InstallProgress? = null,
    /** Off for screenshots, and while the VM runs: drawing would take processor time from Windows. */
    val moving: Boolean = true,
    /** Android may still end the app in the background to save power. */
    val batterySaved: Boolean = false,
    /** Set when the app was killed while Windows ran, until the next start. */
    val cut: Ending? = null,
) {
    val guest get() = config.medium?.takeIf { !it.windows }?.name ?: "Windows"
    val downloading get() = download?.phase == DownloadState.Phase.RUNNING || download?.phase == DownloadState.Phase.VERIFYING

    /** Set while Windows installs without needing its screen. */
    val installing get() = if (vm.alive && config.setup != Setup.NONE) install ?: InstallProgress(config.setup, Installation.percent(config.setup, 0)) else null

    val light get() = installing?.let { .1f + .8f * it.percent / 100 } ?: when (vm) {
        VmState.Running -> 1f
        VmState.Booting, is VmState.Preparing -> .52f
        VmState.Paused, VmState.Stopping, VmState.Saving -> .34f
        else -> if (saved) .22f else if (downloading) .12f + .40f * download!!.fraction else 0f
    }
    val openness get() = installing?.let { .3f + .6f * it.percent / 100 } ?: when (vm) {
        VmState.Running -> 1f
        VmState.Booting, is VmState.Preparing -> .72f
        VmState.Paused, VmState.Stopping, VmState.Saving -> .45f
        else -> if (downloading) .25f + .3f * download!!.fraction else if (saved) .5f else if (config.medium != null || config.installed) .32f else .18f
    }
}

class HomeActions(
    val primary: () -> Unit = {},
    /** The button next to the main one: save while running, start afresh while a session waits. */
    val secondary: () -> Unit = {},
    val check: () -> Unit = {},
    val tile: (Tile) -> Unit = {},
    val catalog: () -> Unit = {},
    val settings: () -> Unit = {},
    val log: () -> Unit = {},
    val touch: (TouchMode) -> Unit = {},
    val gpu: (Boolean) -> Unit = {},
    val battery: () -> Unit = {},
)

@Composable
fun HomeScreen(state: HomeState, on: HomeActions) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Room.Wall)) {
        if (maxWidth > maxHeight && maxWidth > 560.dp) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(.92f).fillMaxHeight()) {
                    WindowScene(state.light, state.openness, state.moving, Modifier.fillMaxSize())
                    Header(on, Modifier.statusBarsPadding())
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 8.dp, end = 24.dp, top = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                ) { Controls(state, on) }
            }
        } else {
            val hero = (maxHeight * .47f).coerceIn(260.dp, 560.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(hero)) {
                    WindowScene(state.light, state.openness, state.moving, Modifier.fillMaxSize())
                    Header(on, Modifier.statusBarsPadding())
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(20.dp)) { Controls(state, on) }
            }
        }
    }
}

@Composable
private fun Header(on: HomeActions, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        for ((icon, label, action) in listOf(
            Triple(Icons.Rounded.Download, R.string.catalog, on.catalog), Triple(Icons.Rounded.Settings, R.string.settings, on.settings),
        )) IconButton(action, Modifier.size(48.dp)) { Icon(icon, stringResource(label), Modifier.size(26.dp), tint = Room.Cream) }
    }
}

@Composable
private fun Controls(state: HomeState, on: HomeActions) {
    state.installing?.let { InstallPanel(it, state.vm, headline(state), state.batterySaved, on); return }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(headline(state), Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, color = Room.Cream)
        Text(subline(state), style = MaterialTheme.typography.bodyLarge, color = Room.Mist, maxLines = 4, overflow = TextOverflow.Ellipsis)
        if (state.downloading) LinearProgressIndicator(
            { state.download!!.fraction }, Modifier.fillMaxWidth().padding(top = 10.dp).height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = Room.Sun, trackColor = Room.PanelHigh, gapSize = 0.dp, drawStopIndicator = {},
        )
    }
    if (!state.vm.alive) state.cut?.let {
        Notice(stringResource(when (it) {
            Ending.MEMORY -> R.string.cut_memory
            Ending.SYSTEM -> R.string.cut_system
            Ending.UNKNOWN -> R.string.cut_unknown
        }), stringResource(R.string.cut_action), on.check)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val icon = when {
            state.vm.alive -> Icons.Rounded.Fullscreen
            state.config.medium == null && !state.config.installed -> Icons.Rounded.Download
            state.saved -> Icons.Rounded.PlayArrow
            state.config.installed -> Icons.Rounded.PowerSettingsNew
            else -> Icons.Rounded.PlayArrow
        }
        Cta(primaryLabel(state), Modifier.weight(1f).widthIn(min = 190.dp), icon, onClick = on.primary)
        when {
            state.vm == VmState.Running || state.vm == VmState.Paused -> R.string.action_save
            state.vm == VmState.Stopping -> R.string.vm_force
            !state.vm.alive && state.saved -> R.string.action_fresh
            else -> null
        }?.let { QuietButton(stringResource(it), Modifier.height(60.dp), onClick = on.secondary) }
        if (state.vm is VmState.Failed && !state.saved) QuietButton(stringResource(R.string.action_log), Modifier.height(60.dp), onClick = on.log)
    }
    state.report?.let { CheckCard(it, it.applied(state.config), on.check) }
    Tiles(state, on.tile)
    Panel {
        Text(stringResource(R.string.touch_title), style = MaterialTheme.typography.titleMedium, color = Room.Cream)
        TouchPicker(state.config.touchMode, on.touch)
        SwitchRow(stringResource(R.string.gpu_title), stringResource(R.string.gpu_about), state.config.gpuRender, onChange = on.gpu)
    }
}

@Composable
fun TouchPicker(mode: TouchMode, onChange: (TouchMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Segments(
            listOf(TouchMode.DIRECT to stringResource(R.string.touch_direct), TouchMode.TRACKPAD to stringResource(R.string.touch_trackpad), TouchMode.MULTITOUCH to stringResource(R.string.touch_multi)),
            mode, onSelect = onChange,
        )
        Text(
            stringResource(when (mode) {
                TouchMode.DIRECT -> R.string.touch_direct_about
                TouchMode.TRACKPAD -> R.string.touch_trackpad_about
                TouchMode.MULTITOUCH -> R.string.touch_multi_about
            }), style = MaterialTheme.typography.bodyMedium, color = Room.Mist,
        )
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Room.Panel).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
}

@Composable
private fun headline(s: HomeState): String = when (s.vm) {
    VmState.Running, VmState.Booting, is VmState.Preparing -> stringResource(if (s.installing != null) R.string.home_installing else if (s.vm == VmState.Running) R.string.home_running else R.string.home_starting, s.guest)
    VmState.Paused -> stringResource(R.string.home_paused, s.guest)
    VmState.Stopping -> stringResource(R.string.home_stopping, s.guest)
    VmState.Saving -> stringResource(R.string.home_saving, s.guest)
    is VmState.Failed -> stringResource(R.string.home_failed, s.guest)
    VmState.Off -> when {
        s.saved -> stringResource(R.string.home_saved, s.guest)
        s.config.installed -> stringResource(R.string.home_off, s.guest)
        s.config.medium?.windows == true -> stringResource(R.string.home_ready)
        s.config.medium != null -> stringResource(R.string.home_ready_linux)
        s.downloading -> stringResource(R.string.home_downloading)
        else -> stringResource(R.string.home_none)
    }
}

@Composable
private fun subline(s: HomeState): String = when (val vm = s.vm) {
    VmState.Running, VmState.Paused, VmState.Stopping -> stringResource(
        R.string.home_running_sub, gb(s.config.ramMb), s.config.cpuCores, stringResource(if (s.kvm) R.string.accel_kvm else R.string.accel_tcg),
    )
    is VmState.Preparing -> stringResource(vm.step)
    VmState.Booting -> stringResource(R.string.home_starting_sub)
    VmState.Saving -> stringResource(R.string.home_saving_sub)
    is VmState.Failed -> vm.message
    VmState.Off -> when {
        s.downloading -> downloadLine(s.download!!)
        s.saved -> stringResource(if (s.config.setup != Setup.NONE) R.string.home_saved_install else R.string.home_saved_sub)
        s.config.installed -> stringResource(R.string.home_off_sub, bytes(s.diskUsed), s.config.diskGb)
        s.config.medium != null -> s.config.medium.name
        else -> stringResource(R.string.home_none_sub)
    }
}

@Composable
fun downloadLine(d: DownloadState): String = when (d.phase) {
    DownloadState.Phase.VERIFYING -> stringResource(R.string.verifying)
    DownloadState.Phase.RUNNING -> stringResource(R.string.download_progress, bytes(d.done), bytes(d.total), bytes(d.bytesPerSecond))
    DownloadState.Phase.PAUSED -> stringResource(R.string.paused_at, bytes(d.done))
    DownloadState.Phase.FAILED -> d.error.orEmpty()
    DownloadState.Phase.DONE -> bytes(d.total)
}

@Composable
private fun primaryLabel(s: HomeState): String = when {
    s.vm.alive -> stringResource(R.string.action_open)
    s.saved -> stringResource(R.string.action_continue)
    s.config.installed -> stringResource(R.string.action_start)
    s.config.medium?.windows == true -> stringResource(R.string.action_install)
    s.config.medium != null -> stringResource(R.string.action_start)
    s.downloading -> stringResource(R.string.action_download, (s.download!!.fraction * 100).toInt())
    else -> stringResource(R.string.action_choose)
}

@Composable
private fun Tiles(state: HomeState, onTile: (Tile) -> Unit) {
    val c = state.config
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SpecTile(stringResource(R.string.tile_ram), stringResource(R.string.unit_gb, gb(c.ramMb)), Modifier.weight(1f), { onTile(Tile.RAM) }) { ram(c.ramMb / state.maxRamMb.toFloat()) }
            SpecTile(stringResource(R.string.tile_cpu), stringResource(R.string.cores, c.cpuCores), Modifier.weight(1f), { onTile(Tile.CPU) }) { cores(c.cpuCores, state.deviceCores) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SpecTile(stringResource(R.string.tile_disk), stringResource(R.string.unit_gb, "${c.diskGb}"), Modifier.weight(1f), { onTile(Tile.DISK) }) { disk(state.diskUsed / (c.diskGb * 1073741824f)) }
            SpecTile(stringResource(R.string.tile_display), "${c.width}×${c.height}", Modifier.weight(1f), { onTile(Tile.DISPLAY) }) { display(c.width / c.height.toFloat()) }
        }
    }
}

/** A setting you can read as a picture and change with a tap. */
@Composable
private fun SpecTile(label: String, value: String, modifier: Modifier, onClick: () -> Unit, picture: DrawScope.() -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(Room.Panel).clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(34.dp), picture)
        Column {
            Text(value, style = MaterialTheme.typography.titleLarge, color = Room.Cream, maxLines = 1)
            Text(label, style = MaterialTheme.typography.bodySmall, color = Room.Mist)
        }
    }
}

private fun DrawScope.ram(fraction: Float) {
    val n = 10
    val gap = size.width * .024f
    val w = (size.width - gap * (n - 1)) / n
    for (i in 0 until n) {
        val on = i < fraction * n - .01f
        drawRoundRect(if (on) Room.Coral else Room.PanelHigh, Offset(i * (w + gap), 0f), Size(w, size.height), CornerRadius(w * .28f))
    }
}

private fun DrawScope.cores(used: Int, total: Int) {
    val columns = maxOf(4, (total + 1) / 2)
    val r = minOf(size.height * .21f, size.width / columns * .36f)
    for (i in 0 until maxOf(total, used)) {
        val c = Offset(r + (i / 2) * r * 2.75f, if (i % 2 == 0) r else size.height - r)
        drawCircle(if (i < used) Room.Sky else Room.PanelHigh, r, c)
    }
}

private fun DrawScope.disk(fraction: Float) {
    val r = CornerRadius(size.height * .3f)
    val h = size.height * .62f
    val top = (size.height - h) / 2
    drawRoundRect(Room.PanelHigh, Offset(0f, top), Size(size.width, h), r)
    if (fraction > 0) drawRoundRect(Room.Leaf, Offset(0f, top), Size(maxOf(h, size.width * fraction.coerceAtMost(1f)), h), r)
}

private fun DrawScope.display(aspect: Float) {
    val h = if (aspect >= 1) size.height else size.height
    val w = (h * aspect).coerceAtMost(size.width)
    drawRoundRect(Room.PanelHigh, Offset.Zero, Size(w, h), CornerRadius(h * .16f))
    drawRoundRect(Room.Sun, Offset(h * .04f, h * .04f), Size(w - h * .08f, h * .92f), CornerRadius(h * .14f), style = Stroke(h * .08f))
    // A taskbar and one open window, so the box reads as a desktop.
    drawRoundRect(Room.Sun, Offset(w * .30f, h * .74f), Size(w * .40f, h * .09f), CornerRadius(h * .04f))
    drawRoundRect(Color(0xFF3A6E77), Offset(w * .22f, h * .20f), Size(w * .42f, h * .40f), CornerRadius(h * .06f))
}

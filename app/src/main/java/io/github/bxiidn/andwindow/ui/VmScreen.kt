package io.github.bxiidn.andwindow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.display.Keys
import io.github.bxiidn.andwindow.vm.TouchMode
import io.github.bxiidn.andwindow.vm.VmState

class VmActions(
    val keyboard: () -> Unit = {},
    val chord: (IntArray) -> Unit = {},
    val touch: (TouchMode) -> Unit = {},
    val fit: () -> Unit = {},
    val pause: () -> Unit = {},
    val resume: () -> Unit = {},
    val powerButton: () -> Unit = {},
    val restart: () -> Unit = {},
    val force: () -> Unit = {},
    val save: () -> Unit = {},
    val leave: () -> Unit = {},
    /** Types the command that ends a first-time setup which keeps restarting; null where there is none. */
    val repair: (() -> Unit)? = null,
)

/** [display] is the guest screen itself; everything here floats above it. */
@Composable
fun VmScreen(state: VmState, hasPicture: Boolean, touch: TouchMode, startOpen: Boolean = false, on: VmActions, display: @Composable (Modifier) -> Unit) {
    var open by remember { mutableStateOf(startOpen) }
    Box(Modifier.fillMaxSize().background(Color.Black).imePadding()) {
        display(Modifier.fillMaxSize())
        if (!hasPicture) Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (state is VmState.Preparing) state.step else R.string.vm_waiting), style = MaterialTheme.typography.titleLarge, color = Room.Cream)
            Text(stringResource(R.string.home_starting_sub), style = MaterialTheme.typography.bodyLarge, color = Room.Mist)
        }
        if (state == VmState.Saving) Column(
            Modifier.align(Alignment.Center).clip(RoundedCornerShape(28.dp)).background(Room.Wall.copy(alpha = .94f)).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(stringResource(R.string.home_saving, "Windows"), style = MaterialTheme.typography.titleLarge, color = Room.Cream)
            Text(stringResource(R.string.home_saving_sub), style = MaterialTheme.typography.bodyLarge, color = Room.Mist)
        }
        if (state == VmState.Paused) Box(Modifier.align(Alignment.Center)) { Cta(stringResource(R.string.action_resume), icon = Icons.Rounded.PlayArrow, onClick = on.resume) }
        // Halfway down the right edge: clear of the taskbar, the Start button and window controls.
        if (!open) {
            val label = stringResource(R.string.vm_controls)
            Box(
                Modifier.align(Alignment.CenterEnd).padding(6.dp).size(48.dp).clip(CircleShape).background(Room.Wall.copy(alpha = .72f))
                    .clickable(role = Role.Button) { open = true }.semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_window), null, Modifier.size(24.dp), tint = Room.Sun) }
        }
        AnimatedVisibility(open, Modifier.align(Alignment.CenterEnd)) { ControlSheet(state, touch, on) { open = false } }
    }
}

@Composable
private fun ControlSheet(state: VmState, touch: TouchMode, on: VmActions, close: () -> Unit) {
    var confirmForce by remember { mutableStateOf(false) }
    Column(
        Modifier.padding(8.dp).widthIn(max = 380.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Room.Wall.copy(alpha = .96f)).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.vm_controls), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Room.Cream)
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = close), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, stringResource(R.string.back), tint = Room.Cream) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tool(Icons.Rounded.Keyboard, stringResource(R.string.vm_keyboard), Modifier.weight(1f)) { close(); on.keyboard() }
            Tool(Icons.Rounded.FitScreen, stringResource(R.string.vm_zoom_reset), Modifier.weight(1f), onClick = on.fit)
            if (state == VmState.Paused) Tool(Icons.Rounded.PlayArrow, stringResource(R.string.action_resume), Modifier.weight(1f), onClick = on.resume)
            else Tool(Icons.Rounded.Pause, stringResource(R.string.vm_pause), Modifier.weight(1f), onClick = on.pause)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((label, chord) in listOf(
                stringResource(R.string.vm_start_key) to intArrayOf(Keys.WIN), "Esc" to intArrayOf(Keys.ESC), "Tab" to intArrayOf(Keys.TAB), "Enter" to intArrayOf(Keys.ENTER),
                "Alt+Tab" to intArrayOf(Keys.ALT, Keys.TAB), "Alt+F4" to intArrayOf(Keys.ALT, Keys.F4), stringResource(R.string.vm_cad) to intArrayOf(Keys.CTRL, Keys.ALT, Keys.DELETE),
                "←" to intArrayOf(Keys.LEFT), "↑" to intArrayOf(Keys.UP), "↓" to intArrayOf(Keys.DOWN), "→" to intArrayOf(Keys.RIGHT),
            )) KeyCap(label) { on.chord(chord) }
        }
        TouchPicker(touch, on.touch)
        if (confirmForce) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.vm_force_about), style = MaterialTheme.typography.bodyMedium, color = Room.Cream)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietButton(stringResource(R.string.cancel), Modifier.weight(1f)) { confirmForce = false }
                Cta(stringResource(R.string.vm_force), Modifier.weight(1f), onClick = on.force)
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tool(Icons.Rounded.PowerSettingsNew, stringResource(R.string.shut_down), Modifier.weight(1f), onClick = on.powerButton)
            Tool(Icons.Rounded.RestartAlt, stringResource(R.string.vm_restart), Modifier.weight(1f), onClick = on.restart)
            Tool(Icons.Rounded.Close, stringResource(R.string.vm_force), Modifier.weight(1f)) { confirmForce = true }
        }
        on.repair?.let { repair ->
            var asked by remember { mutableStateOf(false) }
            if (asked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.repair_about), style = MaterialTheme.typography.bodyMedium, color = Room.Cream)
                QuietButton(stringResource(R.string.repair_window), Modifier.fillMaxWidth()) { on.chord(intArrayOf(Keys.SHIFT, Keys.F1 + 9)) }
                QuietButton(stringResource(R.string.repair_run), Modifier.fillMaxWidth()) { close(); repair() }
            } else QuietButton(stringResource(R.string.repair), Modifier.fillMaxWidth()) { asked = true }
        }
        Cta(stringResource(R.string.action_save), Modifier.fillMaxWidth(), Icons.Rounded.Save) { close(); on.save() }
        QuietButton(stringResource(R.string.vm_leave), Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.ExitToApp, onClick = on.leave)
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Room.Panel).clickable(role = Role.Button, onClick = onClick).heightIn(min = 76.dp).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = Room.Sun)
        Text(label, style = MaterialTheme.typography.bodySmall, color = Room.Cream, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** A key that looks like one: light cap, darker foot. */
@Composable
private fun KeyCap(label: String, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFFD8C8A6)).clickable(role = Role.Button, onClick = onClick).padding(bottom = 4.dp)) {
        Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Room.Cream).heightIn(min = 44.dp).widthIn(min = 48.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Room.Wall)
        }
    }
}

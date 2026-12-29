package io.github.bxiidn.andwindow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.vm.InstallProgress
import io.github.bxiidn.andwindow.vm.Setup
import io.github.bxiidn.andwindow.vm.VmState

/** Takes the place of the launcher's controls while Windows installs: nothing here needs an answer. */
@Composable
fun InstallPanel(progress: InstallProgress, vm: VmState, headline: String, batterySaved: Boolean, on: HomeActions) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(headline, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, color = Room.Cream)
        Text("${progress.percent}%", style = MaterialTheme.typography.displaySmall.copy(fontSize = 60.sp, lineHeight = 64.sp, letterSpacing = (-2).sp), color = Room.Sun)
        val done by animateFloatAsState(progress.percent / 100f, tween(900), label = "progress")
        LinearProgressIndicator(
            { done }, Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)),
            color = Room.Sun, trackColor = Room.PanelHigh, gapSize = 0.dp, drawStopIndicator = {},
        )
        if (progress.minutes > 0) Text(elapsed(progress.minutes), style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
    }
    if (progress.stuck && vm == VmState.Running) Notice(stringResource(R.string.install_stuck, progress.quietMinutes), stringResource(R.string.install_look), on.primary)
    if (batterySaved) Notice(stringResource(R.string.install_battery), stringResource(R.string.install_battery_allow), on.battery)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Room.Panel).padding(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        val current = when (progress.stage) { Setup.COPYING -> 0; Setup.FINISHING -> 2; else -> 1 }
        for ((i, step) in listOf(
            R.string.install_copy to R.string.install_copy_about, R.string.install_prepare to R.string.install_prepare_about, R.string.install_enter to R.string.install_enter_about,
        ).withIndex()) Step(stringResource(step.first), stringResource(step.second), done = i < current, active = i == current)
    }
    Text(stringResource(R.string.install_note), style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        QuietButton(stringResource(R.string.install_look), Modifier.weight(1f).height(60.dp), Icons.Rounded.Fullscreen, onClick = on.primary)
        when (vm) {
            VmState.Running, VmState.Paused -> R.string.action_save
            VmState.Stopping -> R.string.vm_force
            else -> null
        }?.let { QuietButton(stringResource(it), Modifier.weight(1f).height(60.dp), onClick = on.secondary) }
    }
}

@Composable
private fun elapsed(minutes: Int) =
    if (minutes < 60) stringResource(R.string.install_minutes, minutes) else stringResource(R.string.install_hours, minutes / 60, minutes % 60)

@Composable
private fun Step(title: String, about: String, done: Boolean, active: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier.size(24.dp).clip(CircleShape)
                .then(if (done) Modifier.background(Room.Leaf) else Modifier.border(2.dp, if (active) Room.Sun else Room.Line, CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(Icons.Rounded.Check, stringResource(R.string.install_step_done), Modifier.size(18.dp), tint = Room.WallDeep)
            else if (active) Box(Modifier.size(10.dp).clip(CircleShape).background(Room.Sun))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (done || active) Room.Cream else Room.Mist)
            if (active) Text(about, style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
        }
    }
}

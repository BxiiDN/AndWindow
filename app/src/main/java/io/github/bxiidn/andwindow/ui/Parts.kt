package io.github.bxiidn.andwindow.ui

import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.bxiidn.andwindow.R

@Composable
fun bytes(n: Long): String = Formatter.formatShortFileSize(LocalContext.current, n)

/** 6144 is "6", 6656 is "6.5". */
fun gb(mb: Int): String = if (mb % 1024 == 0) "${mb / 1024}" else "%.2f".format(mb / 1024f).trimEnd('0').trimEnd('.', ',')

/** A page below the launcher: title, back button, scrolling content no wider than a comfortable line. */
@Composable
fun Page(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(Room.Wall).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = Room.Cream) }
            Text(title, Modifier.padding(start = 8.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall, color = Room.Cream)
        }
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) { content() }
        }
    }
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = Room.Sun)
        content()
    }
}

@Composable
fun Cta(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick, modifier.heightIn(min = 60.dp), enabled, shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Room.Coral, contentColor = Room.CoralInk, disabledContainerColor = Room.PanelHigh, disabledContentColor = Room.Mist),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(24.dp)); Spacer(Modifier.width(10.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick, modifier.heightIn(min = 48.dp), enabled, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.5.dp, Room.Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Room.Cream, disabledContentColor = Room.Mist),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

@Composable
fun SwitchRow(title: String, about: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(checked, enabled, Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Room.Cream)
            if (about != null) Text(about, style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
        }
        Switch(
            checked, null, enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = Room.CoralInk, checkedTrackColor = Room.Sun, uncheckedThumbColor = Room.Mist, uncheckedTrackColor = Room.WallDeep, uncheckedBorderColor = Room.Line),
        )
    }
}

/** One of a few: a row of segments that share a track. */
@Composable
fun <T> Segments(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Room.WallDeep).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((value, label) in options) Segment(label, value == selected) { onSelect(value) }
    }
}

@Composable
private fun RowScope.Segment(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (selected) Room.Sun else Room.WallDeep)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) Room.CoralInk else Room.Cream, textAlign = TextAlign.Center)
    }
}

@Composable
fun Choice(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(14.dp)).background(if (selected) Room.Sun else Room.PanelHigh)
            .selectable(selected, enabled, Role.RadioButton, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) Room.CoralInk else Room.Cream) }
}

/** A slider under its own big number. */
@Composable
fun Dial(title: String, value: String, position: Float, range: ClosedFloatingPointRange<Float>, steps: Int, about: String, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Room.Cream)
            Text(value, style = MaterialTheme.typography.headlineSmall, color = Room.Cream)
        }
        Slider(
            position.coerceIn(range), onChange, Modifier.semantics { contentDescription = title; stateDescription = value }, valueRange = range, steps = steps,
            colors = SliderDefaults.colors(thumbColor = Room.Coral, activeTrackColor = Room.Coral, inactiveTrackColor = Room.PanelHigh, activeTickColor = Room.Coral, inactiveTickColor = Room.PanelHigh),
        )
        Text(about, style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
    }
}

@Composable
fun Notice(text: String, action: String? = null, onClick: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(NoticeGround).then(if (action != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Room.Cream)
        if (action != null) Text(action, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.labelMedium, color = Room.Sun)
    }
}

private val NoticeGround = androidx.compose.ui.graphics.Color(0xFF5A2A20)

@Composable
fun Confirm(title: String, text: String, action: String, onCancel: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onCancel, containerColor = Room.Panel, titleContentColor = Room.Cream, textContentColor = Room.Mist,
    title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton(onConfirm) { Text(action, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel), color = Room.Cream) } },
)

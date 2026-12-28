package io.github.bxiidn.andwindow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.download.CatalogEntry
import io.github.bxiidn.andwindow.download.CatalogFile
import io.github.bxiidn.andwindow.download.DownloadState
import io.github.bxiidn.andwindow.vm.Medium

class CatalogActions(
    val download: (CatalogEntry, CatalogFile) -> Unit = { _, _ -> },
    val page: (CatalogEntry) -> Unit = {},
    val pick: () -> Unit = {},
    val use: (DownloadState) -> Unit = {},
    val resume: (DownloadState) -> Unit = {},
    val pause: () -> Unit = {},
    val delete: (DownloadState) -> Unit = {},
    val back: () -> Unit = {},
)

@Composable
fun CatalogScreen(entries: List<CatalogEntry>, downloads: List<DownloadState>, inUse: Medium?, on: CatalogActions) =
    Page(stringResource(R.string.catalog), on.back) {
        val busy = downloads.any { it.phase == DownloadState.Phase.RUNNING || it.phase == DownloadState.Phase.VERIFYING }
        val picked = inUse?.takeIf { it.uri != null }
        if (downloads.isNotEmpty() || picked != null) Section(stringResource(R.string.catalog_yours)) {
            if (picked != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(picked.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Room.Cream)
                InUse()
            }
            for (d in downloads) Owned(d, inUse?.path?.endsWith("/" + d.job.fileName) == true, busy, on)
        }
        for (entry in entries) Entry(entry, downloads, busy, on)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton(stringResource(R.string.catalog_own), Modifier.fillMaxWidth().height(56.dp), Icons.Rounded.FolderOpen, onClick = on.pick)
            Text(stringResource(R.string.catalog_own_about), style = MaterialTheme.typography.bodyMedium, color = Room.Mist)
        }
    }

@Composable
private fun Entry(entry: CatalogEntry, downloads: List<DownloadState>, busy: Boolean, on: CatalogActions) {
    val locale = LocalConfiguration.current.locales[0]
    var file by remember(entry) { mutableStateOf(entry.bestFile(locale)) }
    // The entry's own patch of sky: day for the ready download, dusk for the page, night for the small test system.
    val ground = when { entry.page != null -> Room.Panel; entry.windows -> androidx.compose.ui.graphics.Color(0xFF1D5E73); else -> Room.WallDeep }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(ground).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.name, style = MaterialTheme.typography.headlineSmall, color = Room.Cream)
            Text(entry.about(locale), style = MaterialTheme.typography.bodyLarge, color = if (entry.windows && entry.page == null) Room.Cream else Room.Mist)
        }
        val chosen = file
        if (chosen != null) {
            if (entry.files.size > 1) Box {
                var open by remember { mutableStateOf(false) }
                QuietButton("${stringResource(R.string.catalog_language)}: ${chosen.label}", icon = Icons.Rounded.ExpandMore) { open = true }
                DropdownMenu(open, { open = false }, containerColor = Room.PanelHigh) {
                    for (f in entry.files) DropdownMenuItem({ Text(f.label, color = Room.Cream) }, { file = f; open = false })
                }
            }
            val owned = downloads.any { it.job.fileName == chosen.fileName }
            if (!owned) Cta(stringResource(R.string.catalog_download, bytes(chosen.size)), Modifier.fillMaxWidth(), Icons.Rounded.Download, enabled = !busy) { on.download(entry, chosen) }
            if (!owned && busy) Text(stringResource(R.string.download_busy), style = MaterialTheme.typography.bodySmall, color = Room.Mist)
        }
        if (entry.page != null) QuietButton(stringResource(R.string.catalog_page), Modifier.fillMaxWidth().height(56.dp), Icons.Rounded.OpenInBrowser, enabled = !busy) { on.page(entry) }
    }
}

@Composable
private fun Owned(d: DownloadState, used: Boolean, busy: Boolean, on: CatalogActions) {
    val active = d.phase == DownloadState.Phase.RUNNING || d.phase == DownloadState.Phase.VERIFYING
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(d.job.name, style = MaterialTheme.typography.titleMedium, color = Room.Cream)
                Text(downloadLine(d), style = MaterialTheme.typography.bodyMedium, color = if (d.phase == DownloadState.Phase.FAILED) MaterialTheme.colorScheme.error else Room.Mist)
            }
            when {
                used && d.phase == DownloadState.Phase.DONE -> InUse()
                d.phase == DownloadState.Phase.DONE -> QuietButton(stringResource(R.string.catalog_use)) { on.use(d) }
                d.phase == DownloadState.Phase.RUNNING -> QuietButton(stringResource(R.string.pause), onClick = on.pause)
                !active -> QuietButton(stringResource(R.string.resume_download), enabled = !busy) { on.resume(d) }
            }
            if (!active && !used) IconButton({ on.delete(d) }, Modifier.size(48.dp)) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.delete), tint = Room.Mist) }
        }
        if (d.phase != DownloadState.Phase.DONE) LinearProgressIndicator(
            { d.fraction }, Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), color = Room.Sun, trackColor = Room.PanelHigh, gapSize = 0.dp, drawStopIndicator = {},
        )
    }
}

@Composable
private fun InUse() = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = Room.Leaf)
    Text(stringResource(R.string.catalog_in_use), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = Room.Leaf)
}

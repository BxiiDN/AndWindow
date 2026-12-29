package io.github.bxiidn.andwindow

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings as AndroidSettings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.bxiidn.andwindow.display.DisplaySession
import io.github.bxiidn.andwindow.display.VmView
import io.github.bxiidn.andwindow.download.Catalog
import io.github.bxiidn.andwindow.download.CatalogEntry
import io.github.bxiidn.andwindow.download.DownloadState
import io.github.bxiidn.andwindow.download.Job
import io.github.bxiidn.andwindow.ui.*
import io.github.bxiidn.andwindow.vm.DeviceCheck
import io.github.bxiidn.andwindow.vm.DeviceFacts
import io.github.bxiidn.andwindow.vm.Medium
import io.github.bxiidn.andwindow.vm.Setup
import io.github.bxiidn.andwindow.vm.Unattend
import io.github.bxiidn.andwindow.vm.VmEngine
import io.github.bxiidn.andwindow.vm.VmService
import io.github.bxiidn.andwindow.vm.VmState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Route { HOME, CATALOG, WEB, SETTINGS, CHECK, LOG, VM }

class MainActivity : ComponentActivity() {
    private val app get() = application as App

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent { AndWindowTheme { Root() } }
    }

    @Composable
    private fun Root() {
        var route by rememberSaveable { mutableStateOf(Route.HOME) }
        val config by app.settings.config.collectAsStateWithLifecycle()
        val vm by app.engine.state.collectAsStateWithLifecycle()
        val downloads by app.downloads.states.collectAsStateWithLifecycle()
        val catalog = remember { Catalog.load(this) }
        val kvm = remember { VmEngine.kvmUsable() }
        val change: Change = { app.settings.update(it) }
        var tile by remember { mutableStateOf<Tile?>(null) }
        val saved by app.engine.saved.collectAsStateWithLifecycle()
        val problem by app.engine.problem.collectAsStateWithLifecycle()
        LaunchedEffect(problem) { problem?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show(); app.engine.problemSeen() } }
        val install by app.engine.install.collectAsStateWithLifecycle()
        val ready by app.engine.ready.collectAsStateWithLifecycle()
        LaunchedEffect(ready) {
            if (ready) {
                app.engine.readySeen()
                route = Route.VM
                Toast.makeText(this@MainActivity, R.string.install_done, Toast.LENGTH_LONG).show()
            }
        }
        // The app was killed in the middle of installing: opening it is reason enough to go on.
        LaunchedEffect(Unit) { if (app.engine.interrupted) VmService.carryOn(this@MainActivity) }
        val power = remember { getSystemService(PowerManager::class.java) }
        var batterySaved by remember { mutableStateOf(!power.isIgnoringBatteryOptimizations(packageName)) }
        val askBattery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { batterySaved = !power.isIgnoringBatteryOptimizations(packageName) }
        fun battery() {
            @SuppressLint("BatteryLife") // hours of work with the screen off are what the exemption is for
            val ask = Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            // Some vendors removed the question but kept the list.
            runCatching { askBattery.launch(ask) }.recoverCatching { askBattery.launch(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        val cut by app.engine.cut.collectAsStateWithLifecycle()
        val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        fun notifications() { if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
        // Setup needs no one to watch it, so the launcher stays and tells how far it is.
        fun begin(fresh: Boolean = false) {
            notifications()
            if (fresh) app.engine.discardSession()
            VmService.start(this)
            route = if (config.installsAlone || config.setup != Setup.NONE) Route.HOME else Route.VM
        }
        var starting by remember { mutableStateOf(false) }
        var forcing by remember { mutableStateOf(false) }
        var webEntry by remember { mutableStateOf<CatalogEntry?>(null) }

        // File sizes change behind our back: look again whenever a screen opens or the VM stops.
        val device by produceState(Device(maxRamMb = Settings.maxRamMb(this), kvm = kvm), route, vm.alive, tile, config.volume) {
            value = withContext(Dispatchers.IO) { device(kvm) }
        }
        // The facts change little; free space is why they are read again with every screen.
        val facts by produceState<DeviceFacts?>(null, route) { value = withContext(Dispatchers.IO) { DeviceProbe.read(this@MainActivity, app.engine) } }
        val report = facts?.let { DeviceCheck.assess(it, config, device.diskGb > 0, config.medium != null) }
        val diskUsed by produceState(0L, route, vm.alive, config) { value = withContext(Dispatchers.IO) { app.engine.diskUsage(config) } }

        // The first finished download is what the user came for.
        LaunchedEffect(downloads) {
            if (config.medium == null && !config.installed) downloads.values.firstOrNull { it.phase == DownloadState.Phase.DONE }?.let { done ->
                app.settings.update { it.copy(medium = app.downloads.medium(done)) }
            }
        }
        fun use(medium: Medium) {
            app.settings.update { it.copy(medium = medium) }
            route = Route.HOME
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) use(document(uri))
        }

        BackHandler(route != Route.HOME) { route = if (route == Route.WEB) Route.CATALOG else if (route == Route.LOG) Route.SETTINGS else Route.HOME }
        when (route) {
            Route.HOME -> HomeScreen(
                HomeState(config, vm, downloads.values.firstOrNull { it.phase == DownloadState.Phase.RUNNING || it.phase == DownloadState.Phase.VERIFYING }, diskUsed, device.maxRamMb, device.cores, kvm, saved, report, install, moving = !vm.alive, batterySaved = batterySaved, cut = cut),
                HomeActions(
                    primary = {
                        when {
                            vm.alive -> route = Route.VM
                            config.medium == null && !config.installed && !saved -> route = Route.CATALOG
                            else -> begin()
                        }
                    },
                    secondary = {
                        when {
                            vm == VmState.Running || vm == VmState.Paused -> app.engine.saveAndClose()
                            vm.alive -> forcing = true
                            else -> starting = true
                        }
                    }, check = { route = Route.CHECK },
                    tile = { tile = it }, catalog = { route = Route.CATALOG }, settings = { route = Route.SETTINGS }, log = { route = Route.LOG },
                    touch = { v -> change { it.copy(touchMode = v) } }, gpu = { v -> change { it.copy(gpuRender = v) } },
                    battery = ::battery,
                ),
            )
            Route.CATALOG -> CatalogScreen(catalog.entries, downloads.values.sortedBy { it.job.name }, config.medium, CatalogActions(
                download = { entry, f -> notifications(); app.downloads.start(Job(f.url, entry.name + if (entry.windows) ", ${f.label}" else "", f.language, entry.windows, f.size, f.sha256)) },
                page = { webEntry = it; route = Route.WEB },
                pick = { picker.launch(arrayOf("*/*")) },
                use = { use(app.downloads.medium(it)) },
                resume = { app.downloads.start(it.job) }, pause = { app.downloads.pause() }, delete = { app.downloads.delete(it.job.fileName) },
                back = { route = Route.HOME },
            ))
            Route.WEB -> webEntry?.page.let { page ->
                if (page == null) route = Route.CATALOG
                else WebDownload(page, onDownload = { url, size ->
                    val job = Job(url, webEntry!!.name, "en-US", true, size.coerceAtLeast(0))
                    val language = Catalog.languageOf(job.fileName)
                    notifications()
                    app.downloads.start(job.copy(name = "${job.name}, $language", language = language))
                    route = Route.CATALOG
                }, onBack = { route = Route.CATALOG })
            }
            Route.CHECK -> report?.let { r -> CheckScreen(r, config, vm.alive, onApply = { change { r.recommended.copy(installed = it.installed, medium = it.medium) } }, onBack = { route = Route.HOME },
                keep = KeepRunning(batterySaved, Build.MANUFACTURER.equals("xiaomi", true), ::battery,
                    autostart = { vendorPage(Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")) },
                    vendorBattery = {
                        vendorPage(Intent().setClassName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                            .putExtra("package_name", packageName).putExtra("package_label", getString(R.string.app_name)))
                    })) }
            Route.SETTINGS -> SettingsScreen(config, device, vm.alive, saved, change,
                onDeleteDisk = { app.engine.deleteDisk(); route = Route.HOME }, onLog = { route = Route.LOG }, onCheck = { route = Route.CHECK },
                onSource = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE))) }, onBack = { route = Route.HOME })
            Route.LOG -> Page(stringResource(R.string.log), { route = Route.SETTINGS }) {
                val text by produceState("") { value = withContext(Dispatchers.IO) { app.engine.log.takeIf { it.exists() }?.readText()?.takeLast(20_000).orEmpty() } }
                Text(text.ifEmpty { stringResource(R.string.log_empty) }, style = MaterialTheme.typography.bodySmall, color = Room.Cream)
                if (text.isNotEmpty()) QuietButton(stringResource(R.string.share)) {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                }
            }
            Route.VM -> Machine(vm) { route = Route.HOME }
        }
        // Asked nicely already, or in no state to listen: offer the plug, but never pull it unasked.
        if (forcing && vm.alive) Confirm(stringResource(R.string.vm_force), stringResource(R.string.vm_force_about), stringResource(R.string.vm_force), { forcing = false }) { forcing = false; app.engine.forceOff() }
        if (starting) Confirm(stringResource(R.string.fresh_title), stringResource(R.string.fresh_text), stringResource(R.string.action_fresh), { starting = false }) {
            starting = false; begin(fresh = true)
        }
        tile?.let { Sheet({ tile = null }) { when (it) {
            Tile.RAM -> RamEditor(config, device, change)
            Tile.CPU -> CpuEditor(config, device, change)
            Tile.DISK -> DiskEditor(config, device, change)
            Tile.DISPLAY -> DisplayEditor(config, device, change)
        } } }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Sheet(onClose: () -> Unit, content: @Composable () -> Unit) =
        ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Room.Panel) {
            Box(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 28.dp).navigationBarsPadding()) { content() }
        }

    @Composable
    private fun Machine(vm: VmState, leave: () -> Unit) {
        val config = remember { app.settings.config.value }
        val session = remember { DisplaySession(app.engine) }
        val framebuffer by session.framebuffer.collectAsStateWithLifecycle()
        var view by remember { mutableStateOf<VmView?>(null) }
        var touch by remember { mutableStateOf(config.touchMode) }
        var seenAlive by remember { mutableStateOf(vm.alive) }
        LaunchedEffect(vm.alive) { if (vm.alive) seenAlive = true else if (seenAlive) leave() }
        DisposableEffect(Unit) {
            val bars = WindowInsetsControllerCompat(window, window.decorView)
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            requestedOrientation = if (config.width >= config.height) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            session.open()
            onDispose {
                session.close()
                bars.show(WindowInsetsCompat.Type.systemBars())
                bars.hide(WindowInsetsCompat.Type.ime())
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        VmScreen(vm, framebuffer != null, touch, on = VmActions(
            keyboard = { view?.toggleKeyboard() }, chord = { session.chord(*it) },
            touch = { touch = it; view?.mode = it; app.settings.update { c -> c.copy(touchMode = it) } }, fit = { view?.resetZoom() },
            pause = app.engine::pause, resume = app.engine::resume, powerButton = app.engine::powerButton, restart = app.engine::reset, force = app.engine::forceOff, save = app.engine::saveAndClose, leave = leave,
            repair = { session.typeSlowly(Unattend.REPAIR); Unit }.takeIf { config.installed && config.medium?.windows == true },
        )) { modifier ->
            AndroidView({ VmView(it, config, session, app.engine::touch).also { v -> view = v } }, modifier, update = { it.setFramebuffer(framebuffer) })
        }
    }

    private fun device(kvm: Boolean): Device {
        val metrics = resources.displayMetrics
        return Device(
            Settings.deviceRamMb(this), Settings.maxRamMb(this), Runtime.getRuntime().availableProcessors(), app.engine.volumes(),
            (app.engine.virtualSize(app.engine.diskFile(app.settings.config.value)) shr 30).toInt(), metrics.widthPixels, metrics.heightPixels, kvm,
        )
    }

    /** Xiaomi documents none of these pages and moves them now and then; the app's own page leads to the same switches. */
    private fun vendorPage(page: Intent) {
        runCatching { startActivity(page) }.recoverCatching { startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
    }

    private fun document(uri: Uri): Medium {
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "ISO"
        // Only Windows gets the answer file and drivers; the name is the best hint there is.
        val windows = Regex("win|a64fre|arm64fre", RegexOption.IGNORE_CASE).containsMatchIn(name)
        return Medium(name, uri = uri.toString(), language = Catalog.languageOf(name), windows = windows)
    }

    private companion object { const val SOURCE = "https://github.com/BxiiDN/AndWindow" }
}

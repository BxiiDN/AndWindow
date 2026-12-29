package io.github.bxiidn.andwindow

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import io.github.bxiidn.andwindow.download.*
import io.github.bxiidn.andwindow.ui.*
import io.github.bxiidn.andwindow.vm.*
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every screen; the pictures land in app/build/screenshots and in the README. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private val medium = Medium("Windows 11 25H2, English (US)", path = "/iso/win.iso")
    private val phone = "w412dp-h915dp-port-xhdpi"
    private val wide = "w915dp-h412dp-land-xhdpi"

    private fun shoot(name: String, qualifiers: String, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        rule.setContent { AndWindowTheme { Box(Modifier.fillMaxSize().background(Color.Black)) { content() } } }
        rule.mainClock.advanceTimeBy(3000)
        rule.waitForIdle()
        // Drawn straight from the view: PixelCopy waits for a frame that never comes without a device.
        val view = (rule.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun home(name: String, q: String, s: HomeState) = shoot(name, q) { HomeScreen(s.copy(moving = false, report = DeviceCheck.assess(facts, s.config)), HomeActions()) }
    private val facts = DeviceFacts("Galaxy S24", "Qualcomm SM8650", 35, true, 11400, 8192, listOf(2265600, 2265600, 3148800, 3148800, 3148800, 2956800, 2956800, 3302400), 8, true, 96_000_000_000, "", true, false, 2340, 1080)
    private val job = Job("https://x.microsoft.com/win.iso", medium.name, "en-US", true, 7_299_147_776)

    @Test fun homeEmpty() = home("home-empty-in", "in-$phone", HomeState(VmConfig()))
    @Test fun homeEmptyEnglish() = home("home-empty", "en-$phone", HomeState(VmConfig()))
    @Test fun homeDownloadingIndonesian() = home("home-downloading-in", "in-$phone", HomeState(VmConfig(), download = DownloadState(job, 4_600_000_000, job.size, DownloadState.Phase.RUNNING, 24_000_000)))
    @Test fun homeDownloading() = home("home-downloading", "en-$phone", HomeState(VmConfig(), download = DownloadState(job, 4_600_000_000, job.size, DownloadState.Phase.RUNNING, 24_000_000)))
    @Test fun homeReady() = home("home-ready", "en-$phone", HomeState(VmConfig(medium = medium, ramMb = 6144)))
    @Test fun homeRunning() = home("home-running", "en-$phone", HomeState(VmConfig(medium = medium, ramMb = 6144, installed = true), VmState.Running, diskUsed = 19_000_000_000))
    @Test fun homeRunningIndonesian() = home("home-running-in", "in-$phone", HomeState(VmConfig(medium = medium, ramMb = 6144, installed = true), VmState.Running, diskUsed = 19_000_000_000))
    @Test fun homeWide() = home("home-wide", "en-$wide", HomeState(VmConfig(medium = medium, installed = true), VmState.Booting, diskUsed = 19_000_000_000))
    @Test fun homeFailed() = home("home-failed-in", "in-w360dp-h700dp-port-xhdpi", HomeState(VmConfig(medium = medium), VmState.Failed("Android menghentikan mesin ini, kemungkinan karena memori habis. Kurangi RAM lalu coba lagi.")))

    @Test fun homeNarrow() = home("home-narrow", "en-w320dp-h640dp-port-xhdpi", HomeState(VmConfig(medium = medium, installed = true), VmState.Running))
    @Test fun homeNarrowSaved() = home("home-narrow-in", "in-w320dp-h640dp-port-xhdpi", HomeState(VmConfig(medium = medium, installed = true), saved = true))
    @Test fun homeSaved() = home("home-saved-in", "in-$phone", HomeState(VmConfig(medium = medium, installed = true), saved = true, diskUsed = 19_000_000_000))
    private fun installing(stage: Setup) = VmConfig(medium = medium, ramMb = 6144, setup = stage, installed = stage == Setup.PREPARING)
    @Test fun homeInstalling() = home("home-installing", "en-$phone", HomeState(installing(Setup.COPYING), VmState.Running, install = InstallProgress(Setup.COPYING, 42, 72)))
    @Test fun homeInstallingIndonesian() = home("home-installing-in", "in-$phone", HomeState(installing(Setup.COPYING), VmState.Running, install = InstallProgress(Setup.COPYING, 42, 72), batterySaved = true))
    @Test fun homeInstallingWide() = home("home-installing-wide", "in-$wide", HomeState(installing(Setup.PREPARING), VmState.Running, install = InstallProgress(Setup.PREPARING, 86, 190)))
    @Test fun homeInstallingStuck() = home("home-installing-stuck", "in-w320dp-h1000dp-port-xhdpi", HomeState(installing(Setup.COPYING), VmState.Running, install = InstallProgress(Setup.COPYING, 12, 60, 34)))
    private val tablet = facts.copy(name = "Xiaomi tablet", chip = "SM8250", ramMb = 7300, maxRamMb = 5120, coreKhz = List(4) { 1804800 } + List(3) { 2419200 } + 3187200, screenWidth = 2880, screenHeight = 1800)
    @Test fun homeCut() = home("home-cut-in", "in-$wide", HomeState(VmConfig(medium = medium, installed = true), diskUsed = 19_000_000_000, cut = Ending.MEMORY))
    @Test fun checkXiaomi() = shoot("check-xiaomi-in", "in-w960dp-h1500dp-land-xhdpi") { CheckScreen(DeviceCheck.assess(tablet, VmConfig()), VmConfig(ramMb = 3584), false, {}, {}, KeepRunning(true, true)) }
    @Test fun checkXiaomiNarrow() = shoot("check-xiaomi", "en-w360dp-h2100dp-port-xhdpi") { CheckScreen(DeviceCheck.assess(tablet, VmConfig()), VmConfig(ramMb = 3584), false, {}, {}, KeepRunning(false, true)) }
    @Test fun check() = shoot("check-in", "in-w412dp-h1750dp-port-xhdpi") { CheckScreen(DeviceCheck.assess(facts, VmConfig()), VmConfig(), false, {}, {}) }
    @Test fun checkEnglish() = shoot("check", "en-$phone") { CheckScreen(DeviceCheck.assess(facts, VmConfig()), VmConfig(), false, {}, {}) }

    @Test fun catalog() = shoot("catalog", "en-$phone") {
        CatalogScreen(Catalog.parse(File("src/main/assets/catalog.json").readText()).entries, listOf(DownloadState(job, job.size, job.size, DownloadState.Phase.DONE)), medium, CatalogActions())
    }
    @Test fun settings() = shoot("settings-in", "in-w412dp-h2600dp-port-xhdpi") { SettingsScreen(VmConfig(medium = medium), Device(diskGb = 64, volumes = listOf("" to 9_000_000_000, "/sd" to 90_000_000_000)), false, true, {}, {}, {}, {}, {}, {}) }
    @Test fun vmControls() = shoot("vm-controls", "en-$wide") {
        VmScreen(VmState.Running, true, TouchMode.DIRECT, startOpen = true, on = VmActions()) { m -> Box(m.background(Color(0xFF1B5FA8))) }
    }
}

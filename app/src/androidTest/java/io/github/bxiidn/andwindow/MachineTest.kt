package io.github.bxiidn.andwindow

import android.content.Intent
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.bxiidn.andwindow.display.DisplaySession
import io.github.bxiidn.andwindow.display.Framebuffer
import io.github.bxiidn.andwindow.vm.BootWatcher
import io.github.bxiidn.andwindow.vm.Ending
import io.github.bxiidn.andwindow.vm.Medium
import io.github.bxiidn.andwindow.vm.QmpClient
import io.github.bxiidn.andwindow.vm.Setup
import io.github.bxiidn.andwindow.vm.TouchMode
import io.github.bxiidn.andwindow.vm.VmConfig
import io.github.bxiidn.andwindow.vm.VmEngine
import io.github.bxiidn.andwindow.vm.VmService
import io.github.bxiidn.andwindow.vm.VmState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the real QEMU inside the real app sandbox: seccomp, SELinux, storage and all.
 * The Linux part needs `adb push alpine.iso /data/local/tmp/test.iso` first.
 */
@RunWith(AndroidJUnit4::class)
class MachineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App
    private val out = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }

    private fun waitFor(what: String, seconds: Int, check: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!check()) {
            if (System.nanoTime() > end) {
                shot("timeout")
                guest?.framebuffer?.value?.let { guestShot(it, "guest-timeout") }
                File(app.engine.home, "serial.log").takeIf { it.exists() }?.copyTo(File(out, "serial.txt"), overwrite = true)
                throw AssertionError("$what: ${app.engine.state.value}\n${app.engine.log.takeIf { it.exists() }?.readText()}")
            }
            Thread.sleep(250)
        }
    }

    private fun open() {
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(4000)
    }

    private fun shot(name: String) {
        instrumentation.uiAutomation.takeScreenshot()?.let { b -> File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Volatile private var guest: DisplaySession? = null

    /** What the guest shows, whatever the app has on screen. */
    private fun guestShot(fb: Framebuffer, name: String) {
        fun c(i: Int) = fb.pixels.get(i).toInt() and 0xff
        val colors = IntArray(fb.width * fb.height) { (0xff shl 24) or (c(it * 4) shl 16) or (c(it * 4 + 1) shl 8) or c(it * 4 + 2) }
        val picture = Bitmap.createBitmap(colors, fb.width, fb.height, Bitmap.Config.ARGB_8888)
        File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun lit(fb: Framebuffer): Int { var n = 0; for (i in 0 until fb.width * fb.height) if (fb.pixels.get(i * 4).toInt() != 0 || fb.pixels.get(i * 4 + 1).toInt() != 0) n++; return n }

    private fun boot(config: VmConfig, check: (DisplaySession) -> Unit) {
        app.settings.update { config }
        open()
        instrumentation.runOnMainSync { VmService.start(app) }
        waitFor("start", 60) { app.engine.state.value == VmState.Running }
        val session = DisplaySession(app.engine).also { guest = it }
        try {
            session.open()
            waitFor("picture of the configured size", 90) { session.framebuffer.value?.let { it.width == config.width && it.height == config.height } == true }
            check(session)
        } finally {
            session.close()
            app.engine.forceOff()
            waitFor("stop", 30) { !app.engine.state.value.alive }
        }
        assertEquals(VmState.Off, app.engine.state.value)
    }

    @Test fun firmwareStartsWithEverythingOn() = boot(VmConfig(ramMb = 2048, cpuCores = 2, diskGb = 32, width = 1360, height = 768, touchMode = TouchMode.MULTITOUCH)) { session ->
        assertEquals(32L shl 30, app.engine.virtualSize(app.engine.diskFile(app.settings.config.value)))
        waitFor("something on the screen", 120) { lit(session.framebuffer.value!!) > 200 }
        app.engine.touch(listOf(QmpClient.Contact(0, QmpClient.Phase.BEGIN, 100, 100)))
        app.engine.touch(listOf(QmpClient.Contact(0, QmpClient.Phase.END, 100, 100)))
        // What the app would find if Android killed it now, and then what it finds after an orderly end.
        val alive = File(app.engine.home, "alive")
        val since = alive.readText()
        assertTrue(since, System.currentTimeMillis() - since.toLong() in 0..600_000)
        app.engine.pause(); waitFor("pause", 10) { app.engine.state.value == VmState.Paused }
        app.engine.resume(); waitFor("resume", 10) { app.engine.state.value == VmState.Running }
        shot("firmware")
    }

    @Test fun linuxBootsAndHearsTheKeyboard() {
        val iso = File("/data/local/tmp/test.iso")
        assumeTrue("no test ISO", iso.exists())
        val own = File(app.filesDir, "test.iso").also { iso.copyTo(it, overwrite = true) }
        boot(VmConfig(ramMb = 2048, cpuCores = 2, diskGb = 32, medium = Medium("Alpine", path = own.path, windows = false))) { session ->
            val serial = File(app.engine.home, "serial.log")
            waitFor("boot loader", 180) { serial.readText().contains("starting Boot") }
            waitFor("login on the serial console", 420) { serial.readText().contains("login:") }
            var last = -1; var still = 0
            waitFor("login on the screen", 120) {
                Thread.sleep(2000)
                val now = lit(session.framebuffer.value!!)
                still = if (kotlin.math.abs(now - last) < CURSOR && now in 400..200_000) still + 1 else 0
                last = now; still >= 4
            }
            guestShot(session.framebuffer.value!!, "linux-login")
            session.type("root\n"); Thread.sleep(8000)
            session.type("uname -a; nproc; free -m\n"); Thread.sleep(6000)
            assertTrue("typing changes the picture", lit(session.framebuffer.value!!) > last + CURSOR)
            guestShot(session.framebuffer.value!!, "linux-shell")
            // Save the session, let the process end, and continue it in a new one.
            val before = lit(session.framebuffer.value!!)
            app.engine.saveAndClose()
            waitFor("saved", 120) { app.engine.state.value == VmState.Off }
            assertTrue(app.engine.saved.value)
            val clock = System.nanoTime()
            instrumentation.runOnMainSync { VmService.start(app) }
            waitFor("continued", 120) { app.engine.state.value == VmState.Running }
            android.util.Log.i("MachineTest", "continued in ${(System.nanoTime() - clock) / 1_000_000} ms")
            assertTrue("the saved session is used once", !app.engine.saved.value)
            waitFor("the same screen", 60) { lit(session.framebuffer.value!!) in before * 9 / 10..before * 11 / 10 + 400 }
            session.type("echo still here\n"); Thread.sleep(5000)
            assertTrue("the guest still listens", lit(session.framebuffer.value!!) > before + CURSOR)
            guestShot(session.framebuffer.value!!, "linux-continued")
        }
    }

    private fun qemuImg(vararg args: String) {
        val p = ProcessBuilder(listOf(File(app.applicationInfo.nativeLibraryDir, "libqemu-img.so").path) + args).redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText()
        assertEquals(said, 0, p.waitFor())
    }

    /** Android's own search by text finds nothing in Compose, so walk through what is there. */
    private fun onScreen(text: Int): Boolean {
        val wanted = app.getString(text)
        fun has(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean = node != null &&
            (node.text?.toString() == wanted || node.contentDescription?.toString() == wanted || (0 until node.childCount).any { has(node.getChild(it)) })
        // Every window of the app: Android puts its own "Viewing full screen" hint in front of the first full screen.
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        return automation.windows.mapNotNull { it.root }.any { it.packageName == app.packageName && has(it) }
    }

    private fun install(medium: File, check: () -> Unit) {
        app.settings.update { VmConfig(ramMb = 2048, cpuCores = 2, diskGb = 32, medium = Medium("Not really Windows", path = medium.path)) }
        open()
        instrumentation.runOnMainSync { VmService.start(app) }
        try { check() } finally {
            app.engine.forceOff()
            waitFor("stop", 30) { !app.engine.state.value.alive }
            app.engine.deleteDisk()
        }
    }

    private fun typed(vararg lines: String) {
        val keys = DisplaySession(app.engine)
        try {
            keys.open()
            waitFor("keyboard", 30) { keys.framebuffer.value != null }
            for (line in lines) { keys.type(line); Thread.sleep(8000) }
        } finally { keys.close() }
    }

    private fun machine(): Int = File("/proc").listFiles().orEmpty().mapNotNull { it.name.toIntOrNull() }
        .firstOrNull { p -> runCatching { File("/proc/$p/cmdline").readText().substringBefore('\u0000').endsWith("libqemu-system.so") }.getOrDefault(false) } ?: 0

    /** Linux on the virtual disk stands in for a Windows that has just been copied there. */
    @Test fun installationStaysInTheLauncherAndEndsInWindows() {
        val iso = File("/data/local/tmp/test.iso")
        assumeTrue("no test ISO", iso.exists())
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val own = File(app.filesDir, "test.iso").also { iso.copyTo(it, overwrite = true) }
        app.engine.deleteDisk()
        val disk = app.engine.diskFile(VmConfig()).also { it.parentFile!!.mkdirs() }
        qemuImg("convert", "-O", "qcow2", own.path, disk.path)
        qemuImg("resize", "-q", "-f", "qcow2", disk.path, "32G")
        val notifications = app.getSystemService(android.app.NotificationManager::class.java)
        fun told(text: Int) = notifications.activeNotifications.any { it.notification.extras.getCharSequence("android.title")?.toString() == app.getString(text) }
        File(disk.path + ".unproven").writeText("")
        // The offer to lift the battery limits would push the steps off the small screen.
        instrumentation.uiAutomation.executeShellCommand("dumpsys deviceidle whitelist +${app.packageName}").close()
        install(own) {
            waitFor("first start from the disk", 240) { app.settings.config.value.setup == Setup.PREPARING }
            assertTrue("a disk that starts is never emptied", !File(disk.path + ".unproven").exists())
            waitFor("a new process that writes with care", 60) { app.engine.log.readText().contains("cache=writeback") && app.engine.state.value == VmState.Running }
            waitFor("progress", 30) { app.engine.install.value?.stage == Setup.PREPARING }
            waitFor("the launcher shows it", 30) { onScreen(R.string.install_prepare) }
            assertTrue("no screen yet", !onScreen(R.string.vm_controls))
            shot("installing")
            waitFor("its own start is not taken for a restart", 240) { BootWatcher.parse(File(app.engine.home, "serial.log").readText()).isNotEmpty() }
            Thread.sleep(3000)
            assertEquals(Setup.PREPARING, app.settings.config.value.setup)
            waitFor("login after the first start", 420) { File(app.engine.home, "serial.log").readText().contains("login:") }
            // Android kills the machine and leaves the disk in ruins: it goes on from the copy that was set aside.
            typed("root\n", "dd if=/dev/zero of=/dev/nvme0n1 bs=1M count=600; sync\n")
            Thread.sleep(15_000)
            val before = machine()
            android.os.Process.sendSignal(before, 9)
            waitFor("a new machine", 90) { machine().let { it > 0 && it != before } }
            waitFor("login from the copy", 420) { File(app.engine.home, "serial.log").readText().contains("login:") }
            assertEquals(Setup.PREPARING, app.settings.config.value.setup)
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            Thread.sleep(2000)
            app.engine.reset()
            waitFor("second start from the disk", 240) { app.settings.config.value.setup == Setup.FINISHING }
            assertTrue("not called too early", !told(R.string.notification_ready))
            waitFor("the later state takes the place of the copy", 60) { File(app.engine.home, "vars.prepared").exists() && !File(app.engine.home, "vars.copied").exists() }
            // Killed again, at the point where Windows would go round in circles from then on.
            val second = machine()
            android.os.Process.sendSignal(second, 9)
            waitFor("one more machine", 90) { machine().let { it > 0 && it != second } }
            assertTrue(app.engine.log.readText().contains("as it was when prepared"))
            waitFor("its start from the disk", 240) { BootWatcher.parse(File(app.engine.home, "serial.log").readText()).isNotEmpty() }
            // Windows' desktop shows by what it reads from the app's disc. Linux reads that disc when it starts: 1.7 MiB, measured.
            waitFor("through", 420) { app.settings.config.value.setup == Setup.NONE }
            waitFor("the kept state is given up", 60) { !File(app.engine.home, "vars.prepared").exists() }
            waitFor("a notification calls the user back", 30) { told(R.string.notification_ready) }
            open()
            waitFor("the machine's screen opens", 30) { onScreen(R.string.vm_controls) }
            waitFor("the notification is gone", 30) { !told(R.string.notification_ready) }
            shot("installed")
        }
    }

    @Test fun aDiscThatDidNotStartIsTriedAgain() {
        val blank = File(app.filesDir, "blank.iso").also { it.writeBytes(ByteArray(1 shl 20)) }
        app.engine.deleteDisk()
        // What an installation leaves behind that was cut short.
        val disk = app.engine.diskFile(VmConfig()).also { it.parentFile!!.mkdirs() }
        qemuImg("create", "-q", "-f", "qcow2", disk.path, "33G")
        File(disk.path + ".unproven").writeText("")
        install(blank) {
            waitFor("it starts over on an empty disk", 240) { app.engine.virtualSize(disk) == 32L shl 30 }
            val serial = File(app.engine.home, "serial.log")
            waitFor("second try", 240) { BootWatcher.parse(serial.readText()).count { it == BootWatcher.Source.SHELL } >= 2 }
            assertEquals(Setup.COPYING, app.settings.config.value.setup)
        }
    }

    @Test fun aKilledAppSaysWhy() {
        val alive = File(app.engine.home.also { it.mkdirs() }, "alive")
        assertFalse("no trace of a machine that ended well", alive.exists())
        assertNull(VmEngine(app, app.settings).cut.value)
        alive.writeText("${System.currentTimeMillis() + 60_000}") // no note of Android's can be younger
        assertEquals(Ending.UNKNOWN, VmEngine(app, app.settings).cut.value)
        assertFalse("told once", alive.exists())
        assertTrue(app.engine.log.readText().contains("The app was ended while the machine ran"))
    }

    private companion object {
        /** More pixels than a blinking text cursor turns on and off. */
        const val CURSOR = 130
    }

    @Test fun theCheckReadsThisDevice() {
        val facts = DeviceProbe.read(app, app.engine)
        assertTrue("$facts", facts.ramMb > 1000 && facts.cores > 0 && facts.freeBytes > 0 && facts.gles3 && facts.screenWidth > 0)
    }
}

package io.github.bxiidn.andwindow

import io.github.bxiidn.andwindow.display.*
import io.github.bxiidn.andwindow.vm.*
import java.io.File
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The app's own command line, RFB client and QMP client against a real QEMU on this computer.
 * Runs when ANDWINDOW_QEMU names a launcher (see docs/TESTING.md); skipped otherwise.
 */
class HostMachineTest {
    private val qemu: String? = System.getenv("ANDWINDOW_QEMU")
    private val iso: String? = System.getenv("ANDWINDOW_TEST_ISO")
    private val seconds = System.getenv("ANDWINDOW_BOOT_SECONDS")?.toInt() ?: 300

    private fun pad(from: String, to: File) = to.also { File(from).copyTo(it, overwrite = true); java.io.RandomAccessFile(it, "rw").use { f -> f.setLength(64L shl 20) } }

    /** Plain Java 16, but Android's class library, which tests compile against, does not have it. */
    private fun unixSocket(path: String): SocketChannel {
        val address = Class.forName("java.net.UnixDomainSocketAddress").getMethod("of", String::class.java).invoke(null, path) as java.net.SocketAddress
        return try {
            SocketChannel::class.java.getMethod("open", java.net.SocketAddress::class.java).invoke(null, address) as SocketChannel
        } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
    }

    @Test fun bootsAndTalks() {
        assumeTrue("ANDWINDOW_QEMU is not set", qemu != null)
        val home = File(System.getProperty("java.io.tmpdir"), "aw-${System.nanoTime()}").apply { mkdirs() }
        File("src/main/assets/keymaps/en-us").copyTo(File(home, "data/keymaps/en-us"), overwrite = true)
        // An empty qcow2 made by hand would test nothing; the launcher's qemu-img makes it.
        assertEquals(0, ProcessBuilder(qemu!!, "img", "create", "-q", "-f", "qcow2", "-o", "lazy_refcounts=on", "$home/disk.qcow2", "32G").inheritIO().start().waitFor())
        val answer = File(home, "answer.iso")
        IsoWriter("ANDWINDOW").apply { add("autounattend.xml", ByteArray(3000)) }.let { w -> answer.outputStream().use(w::write) }
        val config = VmConfig(ramMb = 2048, cpuCores = 2, diskGb = 32, width = 1360, height = 768, tbCacheMb = 256, touchMode = TouchMode.MULTITOUCH,
            medium = iso?.let { Medium("Linux", path = it, windows = false) })
        val argv = QemuCommand.build(config, HostFiles(
            "system", "$home/data", pad("src/main/assets/firmware/code.fd", File(home, "code.fd")).path, pad("src/main/assets/firmware/vars.fd", File(home, "vars.fd")).path,
            "$home/disk.qcow2", iso = iso, answerIso = answer.path, serialLog = "$home/serial.log",
        ))
        val log = File(home, "qemu.log")
        var process = ProcessBuilder(listOf(qemu) + argv).directory(home).redirectErrorStream(true).redirectOutput(log).start()
        val shots = File("build/machine").apply { mkdirs() }
        try {
            fun connect(name: String): SocketChannel {
                val end = System.nanoTime() + 60_000_000_000
                while (true) {
                    try { return unixSocket("$home/$name") } catch (e: java.io.IOException) {
                        if (!process.isAlive || System.nanoTime() > end) throw AssertionError(log.readText(), e)
                        Thread.sleep(200)
                    }
                }
            }
            val events = LinkedBlockingQueue<String>()
            val control = connect(QemuCommand.QMP_SOCKET)
            val qmp = QmpClient(Channels.newInputStream(control), Channels.newOutputStream(control)) { events.put(it) }
            val screen = connect(QemuCommand.VNC_SOCKET)
            var fb: Framebuffer? = null; var audio = false
            val rfb = RfbClient(Channels.newInputStream(screen), Channels.newOutputStream(screen), object : RfbClient.Listener {
                override fun onResize(framebuffer: Framebuffer) { fb = framebuffer }
                override fun onFrame() {}
                override fun onAudio(pcm: ByteArray, length: Int) { audio = true }
            })
            thread(isDaemon = true) { runCatching { rfb.run(audio = true) } }

            fun lit() = fb!!.let { f -> (0 until f.width * f.height).count { f.pixels.get(it * 4).toInt() != 0 || f.pixels.get(it * 4 + 1).toInt() != 0 } }
            fun shot(name: String) = fb!!.let { f ->
                val rgb = ByteArray(f.width * f.height * 3) { f.pixels.get(it / 3 * 4 + it % 3) }
                File(shots, "$name.ppm").outputStream().use { it.write("P6 ${f.width} ${f.height} 255\n".toByteArray()); it.write(rgb) }
            }
            fun waitFor(what: String, limit: Int, check: () -> Boolean) {
                val end = System.nanoTime() + limit * 1_000_000_000L
                while (!check()) { if (!process.isAlive || System.nanoTime() > end) { fb?.let { shot("timeout") }; throw AssertionError("$what\n${log.readText()}") }; Thread.sleep(250) }
            }
            waitFor("picture of the configured size", 120) { fb?.width == 1360 && fb?.height == 768 }
            waitFor("firmware draws", 120) { lit() > 200 }
            shot("firmware")
            qmp.touch(listOf(QmpClient.Contact(0, QmpClient.Phase.BEGIN, 100, 100), QmpClient.Contact(1, QmpClient.Phase.BEGIN, 900, 900)))
            qmp.touch(listOf(QmpClient.Contact(0, QmpClient.Phase.END, 100, 100), QmpClient.Contact(1, QmpClient.Phase.END, 900, 900)))
            fun hear(event: String) { while (true) if ((events.poll(30, TimeUnit.SECONDS) ?: throw AssertionError("no $event")) == event) return }
            qmp.execute("stop"); hear("STOP"); qmp.execute("cont"); hear("RESUME")
            if (iso != null) {
                waitFor("boot from the disc", seconds) { BootWatcher.Source.DISC in BootWatcher.parse(File(home, "serial.log").readText()) }
                var last = -1; var still = 0
                waitFor("login prompt", seconds) { Thread.sleep(1000); val n = lit(); still = if (kotlin.math.abs(n - last) < 130 /* the cursor blinks */ && n in 400..200_000 && File(home, "serial.log").readText().contains("login:")) still + 1 else 0; last = n; still >= 5 }
                shot("login")
                fun type(text: String) = text.forEach { c ->
                    val (code, shift) = Keys.forChar(c)!!
                    if (shift) rfb.key(Keys.SHIFT, true); rfb.key(code, true); rfb.key(code, false); if (shift) rfb.key(Keys.SHIFT, false)
                }
                type("root\n"); Thread.sleep(6000)
                type("uname -m; nproc; ls /dev/nvme*; ip link | grep eth; echo 'A_b|C~{}'\n"); Thread.sleep(6000)
                shot("shell")
                assertTrue("typing changes the picture", lit() > last + 130)
            }
            // Save, end QEMU, start another one and continue: the shell must still be there.
            qmp.execute("stop")
            var clock = System.nanoTime()
            SavedState.save(qmp, "$home/session.bin")
            println("saved in ${(System.nanoTime() - clock) / 1_000_000} ms, ${File(home, "session.bin").length() shr 20} MiB")
            runCatching { qmp.execute("quit") }
            assertTrue(process.waitFor(20, TimeUnit.SECONDS))
            val before = lit()
            listOf(QemuCommand.QMP_SOCKET, QemuCommand.VNC_SOCKET).forEach { File(home, it).delete() }
            // A damaged file must be refused with a reason, never continued.
            val torn = File(home, "torn.bin")
            File(home, "session.bin").inputStream().use { from -> torn.outputStream().use { it.write(from.readNBytes(1 shl 20)) } }
            process = ProcessBuilder(listOf(qemu) + argv + listOf("-incoming", "defer")).directory(home).redirectErrorStream(true).redirectOutput(log).start()
            val control1 = connect(QemuCommand.QMP_SOCKET)
            val refusing = QmpClient(Channels.newInputStream(control1), Channels.newOutputStream(control1)) {}
            val reason = runCatching { SavedState.load(refusing, torn.path) }.exceptionOrNull()
            println("damaged session: $reason")
            assertTrue("$reason", reason is java.io.IOException)
            if (reason is QmpClient.QmpClosed) {
                assertTrue(process.waitFor(20, TimeUnit.SECONDS))
                println("QEMU ended with ${process.exitValue()}: ${log.readText().trim().lines().last()}")
                assertTrue("the log explains it", log.readText().isNotBlank())
            }
            process.destroyForcibly(); process.waitFor(); torn.delete()
            listOf(QemuCommand.QMP_SOCKET, QemuCommand.VNC_SOCKET).forEach { File(home, it).delete() }
            clock = System.nanoTime()
            process = ProcessBuilder(listOf(qemu) + argv + listOf("-incoming", "defer")).directory(home).redirectErrorStream(true).redirectOutput(log).start()
            val control2 = connect(QemuCommand.QMP_SOCKET)
            val qmp2 = QmpClient(Channels.newInputStream(control2), Channels.newOutputStream(control2)) {}
            SavedState.load(qmp2, "$home/session.bin")
            qmp2.execute("cont")
            println("continued in ${(System.nanoTime() - clock) / 1_000_000} ms")
            fb = null
            val screen2 = connect(QemuCommand.VNC_SOCKET)
            val rfb2 = RfbClient(Channels.newInputStream(screen2), Channels.newOutputStream(screen2), object : RfbClient.Listener {
                override fun onResize(framebuffer: Framebuffer) { fb = framebuffer }
                override fun onFrame() {}
                override fun onAudio(pcm: ByteArray, length: Int) {}
            })
            thread(isDaemon = true) { runCatching { rfb2.run(audio = false) } }
            waitFor("the same picture", 60) { fb?.width == 1360 && lit().let { it > before * 9 / 10 && it < before * 11 / 10 + 200 } }
            if (iso != null) {
                for (c in "echo still here\n") { val (code, _) = Keys.forChar(c)!!; rfb2.key(code, true); rfb2.key(code, false) }
                waitFor("the guest still listens", 60) { lit() > before + 130 }
            }
            shot("continued")
            process.destroy()
            assertTrue("QEMU ends when asked", process.waitFor(20, TimeUnit.SECONDS))
            println("audio messages seen: $audio")
        } finally {
            process.destroyForcibly()
            home.deleteRecursively()
        }
    }
}

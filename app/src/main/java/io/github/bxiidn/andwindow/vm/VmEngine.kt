package io.github.bxiidn.andwindow.vm

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.Network
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.system.Os
import android.util.Log
import io.github.bxiidn.andwindow.BuildConfig
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.Settings
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface VmState {
    data object Off : VmState
    data class Preparing(val step: Int) : VmState
    data object Booting : VmState
    data object Running : VmState
    data object Paused : VmState
    data object Stopping : VmState
    data class Failed(val message: String) : VmState

    val alive get() = this !is Off && this !is Failed
}

/** Owns the one virtual machine: its files, the QEMU process and the control socket. */
class VmEngine(private val context: Context, private val settings: Settings) {
    private val mutable = MutableStateFlow<VmState>(VmState.Off)
    val state: StateFlow<VmState> = mutable.asStateFlow()

    val home = File(context.filesDir, "vm")
    val log = File(home, "qemu.log")
    private val serial = File(home, "serial.log")
    private val vars = File(home, "vars.fd")
    val vncSocket = File(home, QemuCommand.VNC_SOCKET)

    @Volatile private var pid = 0
    @Volatile private var qmp: QmpClient? = null

    /** The configuration the machine was started with; edits made while it runs apply next time. */
    @Volatile var active: VmConfig? = null; private set

    fun diskFile(config: VmConfig) = File(if (config.volume.isEmpty()) home else File(config.volume), "disk.qcow2")

    /** Bytes the virtual disk takes up on the phone. */
    fun diskUsage(config: VmConfig): Long =
        runCatching { Os.stat(diskFile(config).path).st_blocks * 512 }.getOrDefault(0L)

    /** Internal storage plus every SD card, as (directory, free bytes). */
    fun volumes(): List<Pair<String, Long>> {
        val external = context.getExternalFilesDirs(null).drop(1).filterNotNull().map { it.path }
        return (listOf("") + external).mapNotNull { v ->
            runCatching { v to StatFs(v.ifEmpty { context.filesDir.path }).availableBytes }.getOrNull()
        }
    }

    /** Blocking part of starting; the service calls it on a worker thread and it returns when the VM is off. */
    fun runToCompletion() {
        synchronized(this) {
            if (mutable.value.alive) return
            mutable.value = VmState.Preparing(R.string.step_files)
        }
        var iso: ParcelFileDescriptor? = null
        var dns: ConnectivityManager.NetworkCallback? = null
        try {
            val config = settings.config.value.also { active = it }
            home.mkdirs()
            log.writeText("")
            serial.writeText("")
            val firmware = extractFirmware()
            val disk = prepareDisk(config)
            iso = config.medium?.let(::openMedium)
            val answer = answerIso(config)
            val resolv = File(home, "resolv.conf")
            dns = followDns(resolv)
            listOf(QemuCommand.QMP_SOCKET, QemuCommand.VNC_SOCKET).forEach { File(home, it).delete() }

            val argv = QemuCommand.build(config, HostFiles(
                qemu = binary("libqemu-system.so"), dataDir = File(context.filesDir, "qemu").path,
                firmwareCode = firmware.path, firmwareVars = vars.path, disk = disk.path,
                iso = iso?.let { "/dev/fdset/1" }, isoFd = iso?.fd, answerIso = answer?.path,
                serialLog = serial.path, kvm = config.accel == Accel.AUTO && kvmUsable(),
            ))
            mutable.value = VmState.Booting
            val code = launch(argv, iso?.fd ?: -1, resolv)
            finish(code)
        } catch (e: Exception) {
            Log.e(TAG, "VM failed", e)
            log.appendText("\n${e.stackTraceToString()}")
            mutable.value = VmState.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            qmp?.close(); qmp = null
            pid = 0
            active = null
            runCatching { iso?.close() }
            dns?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        }
    }

    private fun launch(argv: List<String>, keepFd: Int, resolv: File): Int {
        val env = System.getenv().filterKeys { !it.startsWith("LD_") } +
            mapOf("ANDWINDOW_RESOLV_CONF" to resolv.path, "TMPDIR" to context.cacheDir.path, "HOME" to home.path)
        log.appendText("AndWindow ${BuildConfig.VERSION_NAME}\n${argv.joinToString(" ")}\n\n")
        return FileOutputStream(log, true).use { out ->
            ParcelFileDescriptor.dup(out.fd).use { logFd ->
                val child = Native.spawn(argv.toTypedArray(), env.map { "${it.key}=${it.value}" }.toTypedArray(), home.path, keepFd, logFd.fd)
                if (child <= 0) throw IOException("fork: ${Os.strerror(-child)}")
                pid = child
                val watcher = thread(name = "vm-control", isDaemon = true) { control() }
                Native.waitFor(child).also { watcher.interrupt() }
            }
        }
    }

    /** Connects to QEMU, then follows the firmware's console to help the first boot along. */
    private fun control() {
        try {
            val socket = connect(File(home, QemuCommand.QMP_SOCKET), 30_000)
            qmp = QmpClient(socket.inputStream, socket.outputStream, ::onEvent)
            mutable.compareAndSet(VmState.Booting, VmState.Running)
            followFirmware()
        } catch (_: InterruptedException) {
        } catch (e: IOException) {
            if (pid != 0) Log.w(TAG, "control", e)
        }
    }

    private fun onEvent(event: String) {
        when (event) {
            "STOP" -> mutable.compareAndSet(VmState.Running, VmState.Paused)
            "RESUME" -> mutable.compareAndSet(VmState.Paused, VmState.Running)
            "SHUTDOWN" -> if (mutable.value.alive) mutable.value = VmState.Stopping
        }
    }

    private fun followFirmware() {
        var seen = 0
        while (pid != 0) {
            val text = serial.takeIf { it.exists() }?.readText().orEmpty()
            val starts = BootWatcher.parse(text)
            for (boot in starts.drop(seen)) when (boot) {
                // The disc asks for a key press and gives up after five seconds.
                BootWatcher.Source.DISC -> pressAnyKey()
                BootWatcher.Source.DISK -> settings.update { it.copy(installed = true) }
            }
            seen = starts.size
            Thread.sleep(500)
        }
    }

    private fun pressAnyKey() {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(KEY_PRESS_SECONDS)
        while (System.nanoTime() < end && pid != 0) {
            qmp?.sendKey("spc")
            Thread.sleep(600)
        }
    }

    private fun finish(code: Int) {
        val wanted = mutable.value is VmState.Stopping
        log.appendText("\nQEMU ended with code $code\n")
        mutable.value = if (code == 0 || wanted) VmState.Off else VmState.Failed(describe(code))
    }

    private fun describe(code: Int): String {
        val last = log.readLines().filter { it.isNotBlank() && !it.startsWith("QEMU ended") }.lastOrNull().orEmpty()
        return when (code) {
            128 + Native.SIGKILL -> context.getString(R.string.error_killed)
            else -> last.substringAfter("libqemu-system.so: ").take(300).ifEmpty { "QEMU: $code" }
        }
    }

    // --- control -------------------------------------------------------------------------------

    private fun command(block: (QmpClient) -> Unit) {
        val client = qmp ?: return
        thread(name = "vm-command") { runCatching { block(client) }.onFailure { Log.w(TAG, "command", it) } }
    }

    /** Asks the guest to shut down. Some guests, Windows Setup among them, ignore it. */
    fun powerButton() = command {
        it.execute("system_powerdown")
        val machine = pid
        if (!mutable.compareAndSet(VmState.Running, VmState.Stopping)) return@command
        Thread.sleep(TimeUnit.SECONDS.toMillis(POWER_BUTTON_SECONDS))
        if (pid == machine) mutable.compareAndSet(VmState.Stopping, VmState.Running)
    }
    fun reset() = command { it.execute("system_reset") }
    fun pause() = command { it.execute("stop") }
    fun resume() = command { it.execute("cont") }

    /** Same as pulling the plug; QEMU still flushes the disk image. */
    fun forceOff() {
        if (pid == 0) return
        mutable.value = VmState.Stopping
        Native.signal(pid, Native.SIGTERM)
    }

    private val touchQueue = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "vm-touch").apply { isDaemon = true } }
    fun touch(contacts: List<QmpClient.Contact>) {
        val client = qmp ?: return
        touchQueue.execute { runCatching { client.touch(contacts) } }
    }

    fun connectDisplay(): LocalSocket = connect(vncSocket, 20_000)

    // --- files ---------------------------------------------------------------------------------

    private fun binary(name: String) = File(context.applicationInfo.nativeLibraryDir, name).also {
        if (!it.exists()) throw IOException(context.getString(R.string.error_abi))
    }.path

    private fun extractFirmware(): File {
        val dir = File(context.filesDir, "qemu").apply { mkdirs() }
        val stamp = File(dir, "stamp")
        val version = "${BuildConfig.VERSION_CODE}-${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime}"
        val code = File(dir, "code.fd")
        if (!stamp.exists() || stamp.readText() != version) {
            asset("firmware/code.fd", code)
            RandomAccessFile(code, "rw").use { it.setLength(FLASH_SIZE) } // the board expects 64 MiB; the rest stays a hole
            asset("keymaps/en-us", File(dir, "keymaps/en-us").apply { parentFile!!.mkdirs() })
            stamp.writeText(version)
        }
        if (!vars.exists()) resetFirmwareSettings()
        return code
    }

    private fun resetFirmwareSettings() {
        asset("firmware/vars.fd", vars)
        RandomAccessFile(vars, "rw").use { it.setLength(FLASH_SIZE) }
    }

    private fun asset(name: String, to: File) =
        context.assets.open(name).use { from -> to.outputStream().use { from.copyTo(it) } }

    private fun prepareDisk(config: VmConfig): File {
        val disk = diskFile(config)
        disk.parentFile?.mkdirs()
        if (!disk.exists()) {
            mutable.value = VmState.Preparing(R.string.step_disk)
            if (StatFs(disk.parentFile!!.path).availableBytes < MIN_FREE) throw IOException(context.getString(R.string.error_space))
            // Create under another name: an interrupted qemu-img must not leave a half-made disk behind.
            val fresh = File(disk.path + ".new").apply { delete() }
            qemuImg("create", "-q", "-f", "qcow2", "-o", "lazy_refcounts=on", fresh.path, "${config.diskGb}G")
            if (!fresh.renameTo(disk)) throw IOException("rename ${fresh.name}")
            resetFirmwareSettings()
            settings.update { it.copy(installed = false) }
        } else if (virtualSize(disk) < config.diskGb.toLong() shl 30) {
            qemuImg("resize", "-q", "-f", "qcow2", disk.path, "${config.diskGb}G")
        }
        return disk
    }

    /** The size the guest sees, from the qcow2 header; 0 if there is no disk yet. */
    fun virtualSize(disk: File): Long = runCatching {
        RandomAccessFile(disk, "r").use { it.seek(24); it.readLong() }
    }.getOrDefault(0L)

    private fun qemuImg(vararg args: String) {
        val process = ProcessBuilder(listOf(binary("libqemu-img.so")) + args).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        if (process.waitFor() != 0) throw IOException("qemu-img: ${out.trim()}")
    }

    fun deleteDisk() {
        if (state.value.alive) return
        diskFile(settings.config.value).delete()
        vars.delete()
        settings.update { it.copy(installed = false) }
    }

    private fun openMedium(medium: Medium): ParcelFileDescriptor? = try {
        if (medium.path != null) ParcelFileDescriptor.open(File(medium.path), ParcelFileDescriptor.MODE_READ_ONLY)
        else context.contentResolver.openFileDescriptor(Uri.parse(medium.uri), "r")
    } catch (e: Exception) {
        // Once Windows is on the disk the medium is a leftover; its absence should not stop the VM.
        if (settings.config.value.installed) null
        else throw IOException(context.getString(R.string.error_iso, medium.name), e)
    }

    private fun answerIso(config: VmConfig): File? {
        if (config.medium?.windows != true) return null
        val writer = IsoWriter("ANDWINDOW")
        if (config.autoInstall && !config.installed) {
            val template = context.assets.open("autounattend.xml").use { it.readBytes().decodeToString() }
            writer.add("autounattend.xml", Unattend.build(template, config).toByteArray())
        }
        for (driver in listOf("netkvm", "vioinput")) for (name in context.assets.list("drivers/$driver").orEmpty()) {
            writer.add("drivers/$driver/$name", context.assets.open("drivers/$driver/$name").use { it.readBytes() })
        }
        writer.add("drivers/license.txt", context.assets.open("drivers/LICENSE.txt").use { it.readBytes() })
        return File(home, "answer.iso").also { f -> f.outputStream().buffered().use(writer::write) }
    }

    private val connectivity get() = context.getSystemService(ConnectivityManager::class.java)

    /** Keep the guest's name servers in step with the network the phone is on. */
    private fun followDns(file: File): ConnectivityManager.NetworkCallback {
        fun write(link: LinkProperties?) {
            val servers = link?.dnsServers.orEmpty().sortedBy { it !is Inet4Address }.map { it.hostAddress }
            // libslirp needs an IPv4 server for the guest's IPv4 resolver.
            val v4 = link?.dnsServers.orEmpty().any { it is Inet4Address }
            file.writeText((servers + if (v4) emptyList() else listOf(FALLBACK_DNS)).joinToString("") { "nameserver $it\n" })
        }
        write(connectivity.getLinkProperties(connectivity.activeNetwork))
        return object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) = write(link)
        }.also { connectivity.registerDefaultNetworkCallback(it) }
    }

    private fun connect(path: File, timeoutMs: Long): LocalSocket {
        val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (true) {
            val socket = LocalSocket()
            try {
                socket.connect(LocalSocketAddress(path.path, LocalSocketAddress.Namespace.FILESYSTEM))
                return socket
            } catch (e: IOException) {
                runCatching { socket.close() }
                if (System.nanoTime() > end || pid == 0) throw e
                Thread.sleep(100)
            }
        }
    }

    companion object {
        private const val TAG = "AndWindow"
        private const val FLASH_SIZE = 64L shl 20
        private const val MIN_FREE = 2L shl 30
        private const val KEY_PRESS_SECONDS = 30L
        private const val POWER_BUTTON_SECONDS = 180L
        private const val FALLBACK_DNS = "1.1.1.1"

        /** True only where the vendor or a root solution opened /dev/kvm to apps. */
        fun kvmUsable() = File("/dev/kvm").let { it.canRead() && it.canWrite() }
    }
}

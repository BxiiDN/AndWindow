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
import android.system.OsConstants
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
import kotlinx.serialization.json.Json

sealed interface VmState {
    data object Off : VmState
    data class Preparing(val step: Int) : VmState
    data object Booting : VmState
    data object Running : VmState
    data object Paused : VmState
    data object Stopping : VmState
    /** Writing the session to storage; the machine ends when that is done. */
    data object Saving : VmState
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

    private val sessionFile = File(home, "session.json")
    private val sessionState = File(home, "session.bin")
    private val savedFlow = MutableStateFlow(sessionFile.exists())
    /** A saved session is waiting to be continued. */
    val saved: StateFlow<Boolean> = savedFlow.asStateFlow()
    private val problemFlow = MutableStateFlow<String?>(null)
    /** Something to tell the user that did not end the machine. */
    val problem: StateFlow<String?> = problemFlow.asStateFlow()
    fun problemSeen() { problemFlow.value = null }
    private val installFlow = MutableStateFlow<InstallProgress?>(null)
    /** Set while Windows installs by itself. */
    val install: StateFlow<InstallProgress?> = installFlow.asStateFlow()
    private val readyFlow = MutableStateFlow(false)
    /** The installation is through and the desktop is there, where the user belongs now. */
    val ready: StateFlow<Boolean> = readyFlow.asStateFlow()
    fun readySeen() { readyFlow.value = false }
    /** Bytes read and written by the current stage before this QEMU process, and by this process before the stage. */
    @Volatile private var movedBefore = 0L
    @Volatile private var movedAtStage = QmpClient.Moved(0, 0)
    @Volatile private var resuming: Session? = null
    @Volatile private var continued = false
    @Volatile private var resumeError: String? = null
    @Volatile private var withMedium = false
    /** The disk holds an installation that was cut short; the firmware has yet to show that nothing starts from it. */
    @Volatile private var leftovers = false
    @Volatile private var startOver = false
    /** Go on in a new process: Windows has started from its disk and now needs one that writes with care, or Android killed the last one. */
    @Volatile private var relaunch = false
    @Volatile private var setAside = false
    @Volatile private var unaskedRuns = 0
    private var began = 0L

    /**
     * There while Windows installs, so it is still there after the app was killed in the middle of it. Holds how often
     * the app has carried on by itself: a phone that cannot keep the machine alive must not try forever.
     */
    private val unfinished = File(home, "unfinished")
    private fun retried() = runCatching { unfinished.readText().toInt() }.getOrDefault(0)
    /** An installation was cut off by something other than the user, and may go on without asking. */
    val interrupted get() = !mutable.value.alive && unfinished.exists() && retried() < UNASKED_RETRIES

    /** There while the machine runs, so finding it when the app starts means that the app was killed. Holds since when. */
    private val alive = File(home, "alive")
    private val cutFlow = MutableStateFlow<Ending?>(null)
    /** The app was killed while Windows was in use; null once the machine is started again. */
    val cut: StateFlow<Ending?> = cutFlow.asStateFlow()

    init {
        // Left behind when Android ended the app in the middle of saving.
        if (!sessionFile.exists()) sessionState.delete()
        if (alive.exists()) runCatching {
            val note = Endings.last(context)
            val ending = Endings.of(note, alive.readText().toLong())
            // The log of that run is still here, and the vendor's own words say more than ours.
            log.appendText("\nThe app was ended while the machine ran: $ending, $note\n")
            // An installation goes on by itself and tells the user in its own way.
            if (!unfinished.exists()) cutFlow.value = ending
        }
        alive.delete()
    }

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

    /**
     * Blocking part of starting; the service calls it on a worker thread and it returns when the VM is off.
     * @param unasked the app carries on with an installation that was cut off.
     */
    fun runToCompletion(unasked: Boolean = false) {
        synchronized(this) {
            if (mutable.value.alive) return
            mutable.value = VmState.Preparing(R.string.step_files)
        }
        try {
            home.mkdirs()
            log.writeText("")
            cutFlow.value = null
            alive.writeText("${System.currentTimeMillis()}")
            unaskedRuns = if (unasked) retried() + 1 else 0
            began = System.nanoTime()
            run(session())
            while (startOver || relaunch) {
                if (startOver) {
                    val disk = diskFile(settings.config.value)
                    log.appendText("\nThe last installation was cut short: starting over on an empty disk\n")
                    if (!unproven(disk).exists() || !disk.delete()) throw IOException("delete ${disk.name}")
                }
                run(null)
            }
        } catch (e: Exception) {
            Log.e(TAG, "VM failed", e)
            log.appendText("\n${e.stackTraceToString()}")
            mutable.value = VmState.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            alive.delete()
        }
    }

    /** One life of the QEMU process. */
    private fun run(session: Session?) {
        var iso: ParcelFileDescriptor? = null
        var dns: ConnectivityManager.NetworkCallback? = null
        resuming = session
        continued = session != null
        resumeError = null
        startOver = false
        relaunch = false
        setAside = false
        leftovers = false
        try {
            var config = (session?.config ?: settings.config.value).also { active = it }
            serial.writeText("")
            val firmware = extractFirmware()
            // Setup would find what an interrupted installation left behind, and stop to ask about it.
            leftovers = session == null && config.installsAlone && diskFile(config).let { it.exists() && unproven(it).exists() }
            val disk = if (session != null) diskFile(config) else prepareDisk(config)
            // A half-finished copy starts over; the second stage goes on by itself, whatever is in the drive.
            if (session == null) {
                settings.update { it.copy(setup = if (it.installsAlone) Setup.COPYING else if (it.installed) it.setup else Setup.NONE) }
                config = settings.config.value.also { active = it } // a new disk has no Windows on it
            }
            if (settings.config.value.setup != Setup.NONE) unfinished.writeText("$unaskedRuns")
            if (session == null) when (config.setup) {
                Setup.PREPARING, Setup.FINISHING -> goBack(disk, config.setup)
                Setup.NONE -> for (name in KEPT) if (kept(name).delete()) runCatching { qemuImg("snapshot", "-d", name, disk.path) }
                Setup.COPYING -> {}
            }
            movedBefore = session?.moved ?: 0
            movedAtStage = QmpClient.Moved(0, 0)
            readyFlow.value = false
            // Once Windows starts from its disk the install disc is dead weight.
            iso = config.medium?.takeIf { if (session != null) session.medium else !(config.installed && it.windows) }?.let(::openMedium)
            if (session?.medium == true && iso == null) throw IOException(context.getString(R.string.error_iso, config.medium?.name))
            withMedium = iso != null
            val answer = if (session != null) File(home, ANSWER).takeIf { config.medium?.windows == true } else answerIso(config)
            val resolv = File(home, "resolv.conf")
            dns = followDns(resolv)
            listOf(QemuCommand.QMP_SOCKET, QemuCommand.VNC_SOCKET).forEach { File(home, it).delete() }

            val argv = QemuCommand.build(config, HostFiles(
                qemu = binary("libqemu-system.so"), dataDir = File(context.filesDir, "qemu").path,
                firmwareCode = firmware.path, firmwareVars = vars.path, disk = disk.path,
                iso = iso?.let { "/dev/fdset/1" }, isoFd = iso?.fd, answerIso = answer?.path,
                serialLog = serial.path, kvm = config.accel == Accel.AUTO && kvmUsable(), resume = session != null,
            ))
            mutable.value = if (session != null) VmState.Preparing(R.string.step_resume) else VmState.Booting
            val code = launch(argv, iso?.fd ?: -1, resolv)
            // QEMU writes this itself, so it is right even if the app lost touch with the machine.
            if (BootWatcher.Source.DISK in BootWatcher.parse(serial.readText())) started(disk)
            if (mutable.value is VmState.Stopping) startOver = false
            // Without it the installation still works; it just may not be interrupted.
            if (relaunch && setAside) runCatching { keep(disk) }.onFailure { log.appendText("\n${it.message}\n") }
            if (startOver || relaunch) return
            if (resuming != null && mutable.value !is VmState.Stopping) {
                // Open windows may hold unsaved work: keep the session and let the user try again or start afresh.
                throw IOException(context.getString(R.string.error_continue, resumeError ?: describe(code)))
            }
            if (code == 128 + Native.SIGKILL && mutable.value !is VmState.Stopping && settings.config.value.setup != Setup.NONE && unaskedRuns < UNASKED_RETRIES) {
                log.appendText("\nAndroid killed the machine: carrying on with the installation\n")
                unaskedRuns++
                relaunch = true
                return
            }
            finish(code)
        } finally {
            qmp?.close(); qmp = null
            pid = 0
            active = null
            unfinished.delete() // whatever ended the machine, the app is here to tell
            installFlow.value = null
            readyFlow.value = false
            runCatching { iso?.close() }
            dns?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        }
    }

    // --- saved sessions ------------------------------------------------------------------------

    private fun session(): Session? {
        if (!sessionFile.exists()) return null
        val session = Json { ignoreUnknownKeys = true }.decodeFromString<Session>(sessionFile.readText())
        val kvm = session.config.accel == Accel.AUTO && kvmUsable()
        // QEMU crashes on a file that was cut short, so look first.
        if (session.kvm != kvm || sessionState.length() != session.bytes || !diskFile(session.config).exists()) {
            throw IOException(context.getString(R.string.error_continue, context.getString(R.string.error_changed)))
        }
        return session
    }

    /** Forget the saved session; the next start boots from the disk. */
    fun discardSession() {
        sessionFile.delete()
        sessionState.delete()
        // Must outlast a power cut: old memory on top of a disk that moved on would damage Windows.
        if (home.isDirectory) sync(home)
        savedFlow.value = false
    }

    private fun sync(file: File) {
        val fd = Os.open(file.path, OsConstants.O_RDONLY, 0)
        try { Os.fsync(fd) } finally { Os.close(fd) }
    }

    private fun resume(client: QmpClient) {
        SavedState.load(client, sessionState.path)
        // From here the disk moves on, and the saved memory must never meet it again.
        discardSession()
        resuming = null
        client.execute("cont")
        mutable.value = VmState.Running
    }

    /** Store the session and end the machine; the next start continues where it stopped. */
    fun saveAndClose() = command { client ->
        val config = active ?: return@command
        val before = mutable.value
        if (before != VmState.Running && before != VmState.Paused || !mutable.compareAndSet(before, VmState.Saving)) return@command
        try {
            if (StatFs(home.path).availableBytes < (config.ramMb.toLong() shl 20) + SAVE_MARGIN) throw IOException(context.getString(R.string.error_save_space, config.ramMb / 1024 + 1))
            client.execute("stop")
            SavedState.save(client, sessionState.path)
            // The description comes last, once memory and disk are safely on storage.
            sync(sessionState)
            sync(diskFile(config))
            val moved = movedBefore + client.moved().all - movedAtStage.all
            val next = File(home, "session.new")
            next.writeText(Json.encodeToString(Session.serializer(), Session(config, withMedium, config.accel == Accel.AUTO && kvmUsable(), sessionState.length(), moved)))
            sync(next)
            if (!next.renameTo(sessionFile)) throw IOException("rename ${next.name}")
            sync(home)
            savedFlow.value = true
            runCatching { client.execute("quit") }
        } catch (e: Exception) {
            Log.w(TAG, "save", e)
            runCatching { discardSession() }
            problemFlow.value = context.getString(R.string.error_save, e.message)
            runCatching { client.execute("cont") }
            mutable.compareAndSet(VmState.Saving, VmState.Running)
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
            if (resuming != null) try {
                resume(qmp!!)
            } catch (e: Exception) {
                // If QEMU gave up by itself, the last line of its log is the reason.
                if (e is QmpClient.QmpClosed) return
                resumeError = e.message
                log.appendText("\nThe saved session could not be continued: ${e.message}\n")
                Native.signal(pid, Native.SIGKILL)
                return
            }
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
            "SHUTDOWN" -> if (!relaunch && mutable.value.alive && mutable.value != VmState.Saving) mutable.value = VmState.Stopping
        }
    }

    private fun followFirmware() {
        var seen = 0
        var retries = 0
        val cold = !continued
        val clock = InstallClock()
        while (pid != 0) {
            val text = serial.takeIf { it.exists() }?.readText().orEmpty()
            val starts = BootWatcher.parse(text)
            for (boot in starts.drop(seen)) {
                // The firmware tries the disk first, so a start from anywhere else proves there is nothing to lose on it.
                if (leftovers && boot != BootWatcher.Source.DISK) {
                    startOver = true
                    Native.signal(pid, Native.SIGKILL)
                    return
                }
                when (boot) {
                    // Windows' disc asks for a key press and gives up after five seconds. Linux boot menus stop at any key.
                    BootWatcher.Source.DISC -> if (active?.medium?.windows == true) pressAnyKey()
                    BootWatcher.Source.DISK -> active?.let { config ->
                        started(diskFile(config))
                        if (!config.installed) {
                            // Nothing on the disk could be lost until now, so QEMU ignored every request to save. Windows
                            // depends on those: if Android killed QEMU now, it would come up damaged. The firmware has
                            // only just handed over, so this is the moment to change.
                            advance(boot)
                            setAside = settings.config.value.setup == Setup.PREPARING
                            relaunch = true
                            Native.signal(pid, Native.SIGTERM)
                            return
                        }
                    }
                    // The phone was too busy to press it in time: nobody would notice, so try again.
                    BootWatcher.Source.SHELL -> if (settings.config.value.setup == Setup.COPYING && retries++ < DISC_RETRIES) runCatching { qmp?.execute("system_reset") }
                }
                // The first start of a new process is ours, not a restart by Windows.
                val before = settings.config.value.setup
                val own = cold && boot == BootWatcher.Source.DISK && BootWatcher.Source.DISK !in starts.take(seen) && before in listOf(Setup.PREPARING, Setup.FINISHING)
                if (!own) advance(boot)
                if (before == Setup.PREPARING && settings.config.value.setup == Setup.FINISHING) keepRunning()
                seen++
            }
            seen = starts.size
            clock.look()
            Thread.sleep(500)
        }
    }

    private fun started(disk: File) {
        leftovers = false
        proven(disk)
        settings.update { it.copy(installed = true) }
    }

    /** Null when the machine does not answer; the installation goes on regardless. */
    private fun moved() = runCatching { qmp?.moved() }.getOrNull()

    private fun advance(boot: BootWatcher.Source) = enter(Installation.after(settings.config.value.setup, boot))

    private fun enter(now: Setup) {
        if (now == settings.config.value.setup) return
        movedBefore = 0
        movedAtStage = moved() ?: QmpClient.Moved(0, 0)
        settings.update { it.copy(setup = now) }
        unaskedRuns = 0 // it got further, so carrying on is worth it
        if (now == Setup.NONE) unfinished.delete() else unfinished.writeText("0")
        if (now == Setup.NONE) { installFlow.value = null; readyFlow.value = true; KEPT.forEach(::forget) }
    }

    /** Turns what the disk does into progress for the launcher. */
    private inner class InstallClock {
        private var busy = System.nanoTime()
        private var last = -1L
        private var next = busy

        fun look() {
            val stage = settings.config.value.setup
            val now = System.nanoTime()
            if (stage == Setup.NONE || now < next) return
            next = now + TimeUnit.SECONDS.toNanos(PROGRESS_SECONDS)
            val total = moved() ?: return
            // While paused nothing can happen, and that is no reason to worry anyone.
            if (total.all != last || mutable.value != VmState.Running) busy = now
            last = total.all
            val moved = movedBefore + total.all - movedAtStage.all
            if (Installation.through(stage, moved, total.answers - movedAtStage.answers)) return enter(Setup.NONE)
            installFlow.value = InstallProgress(
                stage, Installation.percent(stage, moved),
                TimeUnit.NANOSECONDS.toMinutes(now - began).toInt(), TimeUnit.NANOSECONDS.toMinutes(now - busy).toInt(),
            )
        }
    }

    private fun pressAnyKey() {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(KEY_PRESS_SECONDS)
        while (System.nanoTime() < end && pid != 0) {
            runCatching { qmp?.sendKey("spc") }
            Thread.sleep(600)
        }
    }

    private fun finish(code: Int) {
        val wanted = mutable.value is VmState.Stopping || mutable.value is VmState.Saving && savedFlow.value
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
        relaunch = false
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

    /** Lies next to a disk the app made until something starts from it. Only such a disk may ever be emptied unasked. */
    private fun unproven(disk: File) = File(disk.path + ".unproven")

    private fun proven(disk: File) {
        if (unproven(disk).delete()) runCatching { sync(disk.parentFile!!) }
    }

    /**
     * Windows Setup does not survive an interruption: while it sets up devices it gives up for good, and later it goes
     * round in circles ("Why did my PC restart?"). So the disk, and the firmware's settings with it, are kept as they
     * were when everything had been copied, and again when the devices were ready.
     */
    private fun kept(name: String) = File(home, "vars.$name")

    private fun keep(disk: File) {
        runCatching { qemuImg("snapshot", "-d", COPIED, disk.path) } // left by an app that was killed right here
        qemuImg("snapshot", "-c", COPIED, disk.path)
        keepVars(COPIED)
    }

    /** Windows has just restarted: everything is written, and the new start has hardly begun. */
    private fun keepRunning() {
        val client = qmp ?: return
        runCatching { client.forgetSnapshot("disk", PREPARED) }
        runCatching { client.keepSnapshot("disk", PREPARED); keepVars(PREPARED) }
            .onSuccess { forget(COPIED) }.onFailure { Log.w(TAG, "snapshot", it) } // the older one still helps
    }

    private fun keepVars(name: String) {
        val fresh = File(home, "vars.new")
        vars.copyTo(fresh, overwrite = true)
        if (!fresh.renameTo(kept(name))) throw IOException("rename ${fresh.name}")
    }

    private fun goBack(disk: File, setup: Setup) {
        val name = listOf(PREPARED, COPIED).firstOrNull { kept(it).exists() && (it == COPIED || setup == Setup.FINISHING) } ?: return // begun by 0.2.1 or older
        log.appendText("Windows starts from the disk as it was when $name\n")
        qemuImg("snapshot", "-a", name, disk.path)
        kept(name).copyTo(vars, overwrite = true)
        settings.update { it.copy(setup = if (name == COPIED) Setup.PREPARING else Setup.FINISHING) }
    }

    /** Gives back the room the kept state takes up; if it fails, the next start tries again. */
    private fun forget(name: String) {
        if (!kept(name).exists()) return
        runCatching { qmp!!.forgetSnapshot("disk", name) }.onSuccess { kept(name).delete() }.onFailure { Log.w(TAG, "snapshot", it) }
    }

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
            KEPT.forEach { kept(it).delete() }
            unproven(disk).writeText("Nothing has started from this disk yet.\n")
            resetFirmwareSettings()
            settings.update { it.copy(installed = false, setup = Setup.NONE) }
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
        discardSession()
        diskFile(settings.config.value).let { it.delete(); unproven(it).delete() }
        vars.delete()
        KEPT.forEach { kept(it).delete() }
        settings.update { it.copy(installed = false, setup = Setup.NONE) }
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
        if (config.autoInstall && (!config.installed || config.setup != Setup.NONE)) {
            val template = context.assets.open("autounattend.xml").use { it.readBytes().decodeToString() }
            writer.add("autounattend.xml", Unattend.build(template, config).toByteArray())
        }
        for (driver in listOf("netkvm", "vioinput")) for (name in context.assets.list("drivers/$driver").orEmpty()) {
            writer.add("drivers/$driver/$name", context.assets.open("drivers/$driver/$name").use { it.readBytes() })
        }
        writer.add("repair.cmd", Unattend.repair(context.assets.open("repair.cmd").use { it.readBytes().decodeToString() }, config).toByteArray())
        writer.add("drivers/license.txt", context.assets.open("drivers/LICENSE.txt").use { it.readBytes() })
        return File(home, ANSWER).also { f -> f.outputStream().buffered().use(writer::write) }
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
        private const val ANSWER = "answer.iso"
        private const val COPIED = "copied"
        private const val PREPARED = "prepared"
        private val KEPT = listOf(COPIED, PREPARED)
        private const val SAVE_MARGIN = 512L shl 20
        private const val FLASH_SIZE = 64L shl 20
        private const val MIN_FREE = 2L shl 30
        private const val KEY_PRESS_SECONDS = 30L
        private const val DISC_RETRIES = 5
        private const val UNASKED_RETRIES = 3
        private const val PROGRESS_SECONDS = 3L
        private const val POWER_BUTTON_SECONDS = 180L
        private const val FALLBACK_DNS = "1.1.1.1"

        /** True only where the vendor or a root solution opened /dev/kvm to apps. */
        fun kvmUsable() = File("/dev/kvm").let { it.canRead() && it.canWrite() }
    }
}

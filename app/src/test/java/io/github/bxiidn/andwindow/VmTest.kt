package io.github.bxiidn.andwindow

import io.github.bxiidn.andwindow.vm.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class VmTest {
    private val host = HostFiles("/lib/qemu", "/data", "/fw/code.fd", "/fw/vars.fd", "/vm/disk.qcow2", serialLog = "/vm/serial.log")
    private fun List<String>.valueOf(flag: String, containing: String = "") = zipWithNext().firstOrNull { it.first == flag && it.second.contains(containing) }?.second

    @Test fun commandReflectsSettings() {
        val c = VmConfig(ramMb = 6144, cpuCores = 6, width = 1600, height = 720, tbCacheMb = 256)
        val cmd = QemuCommand.build(c, host)
        assertEquals("6144M", cmd.valueOf("-m"))
        assertEquals("6,sockets=1,cores=6,threads=1", cmd.valueOf("-smp"))
        assertEquals("cortex-a76", cmd.valueOf("-cpu"))
        assertEquals("tcg,thread=multi,tb-size=256", cmd.valueOf("-accel"))
        assertEquals("name=opt/andwindow/ramfb,string=1600x720", cmd.valueOf("-fw_cfg"))
        assertNull("no disc without a medium", cmd.valueOf("-drive", "media=cdrom"))
    }

    @Test fun optionalDevicesFollowSwitches() {
        val off = QemuCommand.build(VmConfig(network = false, audio = false), host).joinToString(" ")
        assertFalse(off.contains("netdev")); assertFalse(off.contains("audiodev")); assertFalse(off.contains("multitouch"))
        val on = QemuCommand.build(VmConfig(touchMode = TouchMode.MULTITOUCH), host).joinToString(" ")
        assertTrue(on.contains("virtio-multitouch-pci")); assertTrue(on.contains("-netdev user")); assertTrue(on.contains("audiodev=snd"))
        val kvm = QemuCommand.build(VmConfig(), host.copy(kvm = true))
        assertEquals("kvm", kvm.valueOf("-accel")); assertEquals("host", kvm.valueOf("-cpu"))
    }

    @Test fun eachGuestGetsADisplayItCanDrive() {
        val windows = QemuCommand.build(VmConfig(medium = Medium("w")), host); val linux = QemuCommand.build(VmConfig(medium = Medium("l", windows = false)), host)
        assertTrue("ramfb" in windows); assertFalse(windows.any { "virtio-gpu" in it })
        assertFalse("ramfb" in linux); assertTrue("virtio-gpu-pci,xres=1280,yres=720" in linux)
    }

    @Test fun pickedIsoTravelsAsDescriptor() {
        val cmd = QemuCommand.build(VmConfig(), host.copy(iso = "/dev/fdset/1", isoFd = 77))
        assertEquals("fd=77,set=1,opaque=iso", cmd.valueOf("-add-fd"))
        assertTrue(cmd.valueOf("-drive", "id=iso")!!.endsWith("file.filename=/dev/fdset/1"))
    }

    @Test fun commasCannotInjectOptions() {
        val cmd = QemuCommand.build(VmConfig(), host.copy(disk = "/sd/a,readonly=on/disk.qcow2"))
        assertTrue(cmd.valueOf("-drive", "id=disk")!!.endsWith("file=/sd/a,,readonly=on/disk.qcow2"))
    }

    @Test fun nothingListensOnTheNetwork() {
        val cmd = QemuCommand.build(VmConfig(), host)
        assertTrue(cmd.valueOf("-vnc")!!.startsWith("unix:")); assertTrue(cmd.valueOf("-qmp")!!.startsWith("unix:"))
        assertFalse(cmd.any { it.contains("tcp:") || it.contains("hostfwd") })
    }

    @Test fun sanitizeClampsEverything() {
        val c = VmConfig(ramMb = 1, cpuCores = 99, diskGb = 1, width = 9999, height = 1, tbCacheMb = 0, userName = "a/b:c*").sanitized()
        assertEquals(VmConfig(ramMb = 2048, cpuCores = 16, diskGb = 32, width = 3840, height = 480, tbCacheMb = 128, userName = "abc"), c)
        assertEquals("User", VmConfig(userName = "///").sanitized().userName)
        assertEquals(1600, VmConfig(width = 1604).sanitized().width)
    }

    private val template = File("src/main/assets/autounattend.xml").readText()

    @Test fun repairScriptIsComplete() {
        for (tune in listOf(true, false)) {
            val cmd = Unattend.repair(File("src/main/assets/repair.cmd").readText(), VmConfig(userName = "Ayu Ñ", tuneWindows = tune))
            assertFalse(cmd.contains("{{")); assertTrue(cmd.contains("net user \"Ayu Ñ\" /add"))
            assertEquals("Windows wants both characters at every line's end", cmd.count { it == '\n' }, Regex("\r\n").findAll(cmd).count())
            assertEquals(tune, cmd.contains("bcdedit"))
            // An interruption before this point must leave the setup able to go on.
            assertTrue(cmd.indexOf("OOBEInProgress") > cmd.indexOf("pnputil"))
        }
        assertTrue("every character is on the keyboard", Unattend.REPAIR.all { io.github.bxiidn.andwindow.display.Keys.forChar(it) != null })
    }

    @Test fun answerFileIsValidXml() {
        for (tune in listOf(true, false)) {
            val xml = Unattend.build(template, VmConfig(medium = Medium("x", language = "ja-JP"), userName = "Ayu Ñ", tuneWindows = tune))
            assertFalse(xml.contains("{{"))
            assertEquals(tune, xml.contains("""reg add HKLM\SYSTEM\CurrentControlSet\Services\SysMain /v Start /t REG_DWORD /d 4 /f""")); assertTrue(xml.contains("/d 4294967295 /f"))
            assertEquals(tune, xml.contains("cmd /c bcdedit /set {default}")); assertFalse("nothing left to fill in", xml.contains("{{"))
            assertTrue("a tap must not stop the drivers", xml.indexOf("QuickEdit") in 1 until xml.indexOf("pnputil"))
            val orders = Regex("<SynchronousCommand[^>]*><Order>(\\d+)").findAll(xml).map { it.groupValues[1].toInt() }.toList()
            assertEquals((1..orders.size).toList(), orders)
            assertFalse("a failure here would end Setup", Regex("<RunSynchronousCommand.*bcdedit").containsMatchIn(xml))
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
            assertEquals("Ayu Ñ", doc.getElementsByTagName("Username").item(0).textContent)
            assertEquals("ja-JP", doc.getElementsByTagName("SystemLocale").item(0).textContent)
            // Setup refuses a file whose orders repeat within a list.
            for (list in listOf("RunSynchronous", "FirstLogonCommands")) {
                val nodes = doc.getElementsByTagName(list)
                for (i in 0 until nodes.length) {
                    val children = nodes.item(i).childNodes
                    val orders = (0 until children.length).map(children::item).filter { it.nodeName.endsWith("Command") }.map { it.firstChild.textContent }
                    assertTrue(orders.isNotEmpty())
                    assertEquals(orders.distinct(), orders)
                }
            }
        }
    }

    @Test fun isoHoldsWhatWasAdded() {
        val big = ByteArray(5000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        IsoWriter("ANDWINDOW").apply { add("autounattend.xml", "<x/>".toByteArray()); add("drivers/netkvm/netkvm.sys", big); add("drivers/netkvm/netkvm.inf", byteArrayOf(1)) }.write(out)
        val iso = out.toByteArray()
        assertEquals(0, iso.size % 2048)
        assertEquals("CD001", String(iso, 16 * 2048 + 1, 5)); assertEquals("CD001", String(iso, 17 * 2048 + 1, 5))
        assertEquals(iso.size / 2048, le32(iso, 16 * 2048 + 80))
        for (descriptor in listOf(16, 17)) {
            val tree = walk(iso, descriptor)
            assertEquals(3, tree.size)
            assertArrayEquals(big, tree.entries.single { it.key.lowercase().contains("netkvm.sys") }.value)
        }
        assertEquals(setOf("/autounattend.xml", "/drivers/netkvm/netkvm.sys", "/drivers/netkvm/netkvm.inf"), walk(iso, 17).keys)
    }

    private fun le32(b: ByteArray, o: Int) = (0..3).sumOf { (b[o + it].toInt() and 255) shl (8 * it) }

    private fun walk(iso: ByteArray, descriptor: Int): Map<String, ByteArray> {
        val found = sortedMapOf<String, ByteArray>()
        fun dir(sector: Int, size: Int, path: String) {
            var o = sector * 2048
            while (o < sector * 2048 + size) {
                val length = iso[o].toInt() and 255
                if (length == 0) { o = (o / 2048 + 1) * 2048; continue }
                val id = iso.copyOfRange(o + 33, o + 33 + iso[o + 32])
                if (id.size > 1 || id[0] > 1) {
                    val name = path + "/" + String(id, if (descriptor == 17) Charsets.UTF_16BE else Charsets.US_ASCII)
                    val at = le32(iso, o + 2); val n = le32(iso, o + 10)
                    if (iso[o + 25].toInt() and 2 != 0) dir(at, n, name) else found[name] = iso.copyOfRange(at * 2048, at * 2048 + n)
                }
                o += length
            }
        }
        val root = descriptor * 2048 + 156
        dir(le32(iso, root + 2), le32(iso, root + 10), "")
        return found
    }

    @Test fun bootWatcherReadsRealFirmwareOutput() {
        // Copied from a real installation, before and after the first restart.
        val disc = "BdsDxe: loading Boot0001 \"UEFI QEMU QEMU USB HARDDRIVE 1-0000:00:01.0-3\" from PciRoot(0x0)/Pci(0x1,0x0)/USB(0x2,0x0)\r\n" +
            "BdsDxe: starting Boot0001 \"UEFI QEMU QEMU USB HARDDRIVE 1-0000:00:01.0-3\" from PciRoot(0x0)/Pci(0x1,0x0)/USB(0x2,0x0)\r\n"
        val disk = "BdsDxe: starting Boot0004 \"Windows Boot Manager\" from HD(1,GPT,0B1C,0x800,0x82000)/\\EFI\\Microsoft\\Boot\\bootmgfw.efi\r\n"
        assertEquals(listOf(BootWatcher.Source.DISC), BootWatcher.parse(disc))
        assertEquals(listOf(BootWatcher.Source.DISC, BootWatcher.Source.DISK), BootWatcher.parse(disc + disk))
        assertEquals("half a line is not a boot yet", emptyList<Any>(), BootWatcher.parse(disk.dropLast(30)))
    }

    @Test fun aMissedKeyPressShowsAsTheFirmwareShell() {
        // Copied from a real start in which nobody pressed the key Windows' disc asks for.
        val shell = "BdsDxe: starting Boot0003 \"EFI Internal Shell\" from Fv(64074AFE-340A-4BE6-94BA-91B5B4D0F71E)/FvFile(7C04A583-9E3E-4F1C-AD65-E05268D0B4D1)\r\n"
        assertEquals(listOf(BootWatcher.Source.SHELL), BootWatcher.parse(shell))
    }

    @Test fun installationFollowsTheStartsFromDisk() {
        val seen = mutableListOf(Setup.COPYING)
        for (boot in listOf(BootWatcher.Source.DISC, BootWatcher.Source.SHELL, BootWatcher.Source.DISC, BootWatcher.Source.DISK, BootWatcher.Source.DISK, BootWatcher.Source.DISK, BootWatcher.Source.DISK)) seen += Installation.after(seen.last(), boot)
        assertEquals(listOf(Setup.COPYING, Setup.COPYING, Setup.COPYING, Setup.COPYING, Setup.PREPARING, Setup.FINISHING, Setup.NONE, Setup.NONE), seen)
    }

    @Test fun windowsIsOpenedWithItsDesktop() {
        // Bytes read from the app's disc since the second start from the disk, recorded.
        assertFalse("a black screen", Installation.through(Setup.FINISHING, 2300L shl 20, 219136L - 178176)); assertTrue(Installation.through(Setup.FINISHING, 2500L shl 20, 735232L - 178176))
        assertFalse("only the last stage ends this way", Installation.through(Setup.PREPARING, 2500L shl 20, 735232L))
        assertTrue("no drivers, no endless wait", Installation.through(Setup.FINISHING, 6000L shl 20, 0))
    }

    @Test fun progressOnlyGrowsAndNeverPromisesTheNextStage() {
        val stages = listOf(Setup.COPYING to 30_000, Setup.PREPARING to 8000, Setup.FINISHING to 5000).map { (s, mb) -> (0..mb step 50).map { Installation.percent(s, it.toLong() shl 20) } }
        val all = stages.flatten()
        assertEquals(0, all.first()); assertEquals(all.sorted(), all); assertEquals(99, all.last())
        assertTrue("a stage ends below where the next begins", stages.zipWithNext().all { (a, b) -> a.last() < b.first() })
        assertTrue("no big leaps", stages.all { s -> s.zipWithNext().all { (a, b) -> b - a <= 7 } })
    }

    @Test fun onlyWindowsThatAnswersItselfInstallsWithoutAScreen() {
        val c = VmConfig(medium = Medium("w"))
        assertTrue(c.installsAlone); assertFalse(c.copy(autoInstall = false).installsAlone); assertFalse(c.copy(installed = true).installsAlone)
        assertFalse(VmConfig().installsAlone); assertFalse(VmConfig(medium = Medium("l", windows = false)).installsAlone)
        assertFalse(InstallProgress(Setup.COPYING, 3, quietMinutes = 29).stuck); assertTrue(InstallProgress(Setup.COPYING, 3, quietMinutes = 30).stuck)
    }

    @Test fun qmpTalksInOrder() {
        val toClient = PipedOutputStream(); val fromClient = PipedInputStream()
        val events = LinkedBlockingQueue<String>(); val got = LinkedBlockingQueue<String>()
        val server = toClient.writer()
        val clientIn = PipedInputStream(toClient); val clientOut = PipedOutputStream(fromClient)
        thread(isDaemon = true) {
            server.write("{\"QMP\": {}}\r\n"); server.flush()
            fromClient.bufferedReader().forEachLine {
                got.put(it)
                server.write("{\"event\": \"STOP\"}\r\n" + if (it.contains("\"boom\"")) "{\"error\": {\"class\": \"GenericError\", \"desc\": \"no\"}}\r\n" else "{\"return\": {}}\r\n"); server.flush()
            }
        }
        val qmp = QmpClient(clientIn, clientOut) { events.put(it) }
        qmp.sendKey("ctrl", "alt")
        qmp.touch(listOf(QmpClient.Contact(0, QmpClient.Phase.BEGIN, 5, 6)))
        assertEquals("boom: no", assertThrows(java.io.IOException::class.java) { qmp.execute("boom") }.message)
        assertTrue(got.poll(1, TimeUnit.SECONDS)!!.contains("qmp_capabilities"))
        assertEquals("""{"execute":"send-key","arguments":{"keys":[{"type":"qcode","data":"ctrl"},{"type":"qcode","data":"alt"}]}}""", got.poll(1, TimeUnit.SECONDS))
        val touch = got.poll(1, TimeUnit.SECONDS)!!
        assertTrue(touch.contains(""""type":"begin","slot":0,"tracking-id":0"""))
        assertFalse("a button event would reach the tablet", touch.contains(""""btn"""))
        assertEquals("STOP", events.poll(1, TimeUnit.SECONDS))
    }
}

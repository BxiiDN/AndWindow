package io.github.bxiidn.andwindow

import io.github.bxiidn.andwindow.vm.*
import org.junit.Assert.*
import org.junit.Test

class DeviceCheckTest {
    private val flagship = DeviceFacts("Phone", "Chip", 35, true, 11400, 8192, listOf(2265600, 2265600, 3148800, 3148800, 3148800, 2956800, 2956800, 3302400), 8, true, 96_000_000_000, "", true, false, 1080, 2340)
    private fun grade(f: DeviceFacts, t: Topic) = DeviceCheck.assess(f, VmConfig()).findings.single { it.topic == t }.grade

    @Test fun flagshipGetsFastCoresAndHalfTheMemory() {
        val r = DeviceCheck.assess(flagship, VmConfig(userName = "Ani", touchMode = TouchMode.TRACKPAD))
        assertEquals(6, r.recommended.cpuCores); assertEquals(5632, r.recommended.ramMb); assertEquals(1560 to 720, r.recommended.width to r.recommended.height)
        assertEquals("choices of taste stay", "Ani" to TouchMode.TRACKPAD, r.recommended.userName to r.recommended.touchMode)
        assertEquals("nothing but KVM makes it better than fair", Grade.FAIR, r.grade)
        assertEquals(Grade.GOOD, DeviceCheck.assess(flagship.copy(kvm = true), VmConfig()).grade)
    }

    @Test fun littleCoresAreLeftOut() {
        assertEquals(2, DeviceCheck.fastCores(flagship.copy(coreKhz = List(6) { 2000000 } + List(2) { 2400000 })))
        assertEquals("all alike: keep one for the app", 7, DeviceCheck.fastCores(flagship.copy(coreKhz = List(8) { 2000000 })))
        assertEquals("hidden clocks", 7, DeviceCheck.fastCores(flagship.copy(coreKhz = emptyList())))
        assertEquals("some hidden", 7, DeviceCheck.fastCores(flagship.copy(coreKhz = listOf(2000000, 3000000))))
        assertEquals(1, DeviceCheck.fastCores(flagship.copy(coreKhz = emptyList(), cores = 1)))
    }

    @Test fun problemsAreNamed() {
        assertEquals(Grade.BLOCKED, grade(flagship.copy(arm64 = false), Topic.PROCESSOR)); assertEquals(Grade.POOR, grade(flagship.copy(atomics = false), Topic.PROCESSOR))
        assertEquals(Grade.BLOCKED, grade(flagship.copy(ramMb = 2800), Topic.MEMORY)); assertEquals(Grade.POOR, grade(flagship.copy(ramMb = 5400), Topic.MEMORY))
        assertEquals(Grade.BLOCKED, grade(flagship.copy(freeBytes = 20_000_000_000), Topic.STORAGE))
        assertEquals("installed already", Grade.GOOD, DeviceCheck.assess(flagship.copy(freeBytes = 20_000_000_000), VmConfig(), hasDisk = true).findings.single { it.topic == Topic.STORAGE }.grade)
        assertEquals(Grade.BLOCKED, DeviceCheck.assess(flagship.copy(ramMb = 2800, kvm = true), VmConfig()).grade)
    }

    @Test fun anExistingDiskIsNotTouched() {
        val c = DeviceCheck.assess(flagship.copy(volume = "/sd"), VmConfig(diskGb = 128, volume = "/old"), hasDisk = true).recommended
        assertEquals(128 to "/old", c.diskGb to c.volume)
        assertEquals("/sd", DeviceCheck.assess(flagship.copy(volume = "/sd"), VmConfig()).recommended.volume)
    }

    @Test fun anEightGigabyteTabletKeepsRoomForAndroid() {
        // A Snapdragon 870 tablet on which Android closed Windows with 3.5 GB.
        val tablet = flagship.copy(ramMb = 7300, maxRamMb = 5120, coreKhz = List(4) { 1804800 } + List(3) { 2419200 } + 3187200, screenWidth = 2880, screenHeight = 1800)
        val c = DeviceCheck.assess(tablet, VmConfig()).recommended
        assertEquals(listOf(3072, 4, 1152, 720, 512), listOf(c.ramMb, c.cpuCores, c.width, c.height, c.tbCacheMb))
        assertEquals("a smaller one has nothing left to give", 2560, DeviceCheck.assess(tablet.copy(ramMb = 5600), VmConfig()).recommended.ramMb)
    }

    @Test fun theEndIsExplained() {
        fun ending(reason: Int, status: Int = 0, at: Long = 200) = Endings.of(ExitNote(at, reason, status, ""), 100)
        assertEquals(Ending.MEMORY, ending(3)); assertEquals("killed without a reason", Ending.MEMORY, ending(2, 9))
        assertEquals("cleaned up by the vendor", Ending.SYSTEM, ending(13)); assertEquals("swiped away", Ending.SYSTEM, ending(10))
        assertEquals("a crash", Ending.UNKNOWN, ending(5)); assertEquals(Ending.UNKNOWN, ending(2, 11))
        assertEquals("a note from before this run", Ending.UNKNOWN, ending(3, at = 99)); assertEquals(Ending.UNKNOWN, Endings.of(null, 100))
    }

    @Test fun recommendationIsAlwaysValid() {
        for (ram in listOf(1000, 3700, 7400, 15300, 23000)) for (cores in listOf(1, 4, 8, 12)) {
            val c = DeviceCheck.assess(flagship.copy(ramMb = ram, maxRamMb = maxOf(2048, ram * 3 / 4 / 512 * 512), cores = cores, coreKhz = emptyList(), screenWidth = 0, screenHeight = 0), VmConfig()).recommended
            assertEquals(c, c.sanitized()); assertTrue(c.ramMb <= maxOf(2048, ram * 3 / 4))
        }
    }
}

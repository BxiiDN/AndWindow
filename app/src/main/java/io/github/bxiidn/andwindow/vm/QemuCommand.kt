package io.github.bxiidn.andwindow.vm

/** Files and capabilities of the device the VM runs on; everything else comes from [VmConfig]. */
data class HostFiles(
    val qemu: String,
    /** Directory with `keymaps/`. */
    val dataDir: String,
    val firmwareCode: String,
    val firmwareVars: String,
    val disk: String,
    /** Path of the install medium, or `/dev/fdset/1` together with [isoFd]. */
    val iso: String? = null,
    val isoFd: Int? = null,
    val answerIso: String? = null,
    val serialLog: String,
    val kvm: Boolean = false,
    /** Wait for a saved session instead of booting. */
    val resume: Boolean = false,
)

/** Builds the QEMU argument list. Pure, so tests can check it without a device. */
object QemuCommand {
    // Relative to the VM directory: a Unix socket path may not exceed 107 bytes.
    const val QMP_SOCKET = "qmp.sock"
    const val VNC_SOCKET = "vnc.sock"

    /** QEMU splits option strings at commas; a literal one is written twice. */
    fun escape(path: String) = path.replace(",", ",,")

    fun build(config: VmConfig, host: HostFiles): List<String> = buildList {
        val c = config.sanitized()
        fun arg(vararg parts: String) = addAll(parts)

        arg(host.qemu)
        arg("-L", host.dataDir)
        arg("-nodefaults", "-no-user-config")
        arg("-name", "AndWindow")
        arg("-M", if (host.kvm) "virt,gic-version=max" else "virt,gic-version=3")
        if (host.kvm) {
            arg("-accel", "kvm", "-cpu", "host")
        } else {
            arg("-accel", "tcg,thread=multi,tb-size=${c.tbCacheMb}", "-cpu", c.cpuModel.qemu)
        }
        // Windows counts sockets, and client editions stop at one or two: expose cores instead.
        arg("-smp", "${c.cpuCores},sockets=1,cores=${c.cpuCores},threads=1")
        arg("-m", "${c.ramMb}M")
        arg("-rtc", "base=localtime")

        arg("-drive", "if=pflash,unit=0,format=raw,readonly=on,file=${escape(host.firmwareCode)}")
        arg("-drive", "if=pflash,unit=1,format=raw,file=${escape(host.firmwareVars)}")

        if (c.medium?.windows == false) {
            // Small Linux systems ignore the firmware framebuffer but bring a driver for this one.
            arg("-device", "virtio-gpu-pci,xres=${c.width},yres=${c.height}")
        } else {
            // Windows has no driver for a virtual GPU out of the box; it draws into the firmware framebuffer.
            arg("-fw_cfg", "name=opt/andwindow/ramfb,string=${c.width}x${c.height}")
            arg("-device", "ramfb")
        }

        arg("-device", "qemu-xhci,id=usb")
        arg("-device", "usb-kbd,bus=usb.0")
        arg("-device", "usb-tablet,bus=usb.0")
        if (c.touchMode == TouchMode.MULTITOUCH) arg("-device", "virtio-multitouch-pci,id=touch")

        // NVMe: Windows has the driver, so Setup sees the disk without any extra media.
        // Until Windows is on the disk there is nothing to lose, and skipping flushes makes Setup faster.
        val cache = if (c.installed) "writeback" else "unsafe"
        arg("-drive", "if=none,id=disk,format=qcow2,cache=$cache,discard=unmap,detect-zeroes=unmap,file=${escape(host.disk)}")
        arg("-device", "nvme,drive=disk,serial=andwindow,bootindex=0")

        host.iso?.let { iso ->
            host.isoFd?.let { arg("-add-fd", "fd=$it,set=1,opaque=iso") }
            arg("-drive", "if=none,id=iso,format=raw,media=cdrom,readonly=on,file.locking=off,file.driver=file,file.filename=${escape(iso)}")
            arg("-device", "usb-storage,bus=usb.0,drive=iso,removable=on,bootindex=1")
        }
        host.answerIso?.let {
            arg("-drive", "if=none,id=answer,format=raw,media=cdrom,readonly=on,file=${escape(it)}")
            arg("-device", "usb-storage,bus=usb.0,drive=answer,removable=on")
        }

        if (c.network) {
            arg("-netdev", "user,id=net")
            arg("-device", "virtio-net-pci,netdev=net,romfile=")
        }
        arg("-device", "virtio-rng-pci")

        val vncAudio = if (c.audio) {
            arg("-audiodev", "none,id=snd")
            arg("-device", "ich9-intel-hda", "-device", "hda-output,audiodev=snd")
            ",audiodev=snd"
        } else ""
        // Unix sockets in the app's private directory: no other app can reach the screen or the monitor.
        arg("-display", "none", "-vnc", "unix:$VNC_SOCKET$vncAudio")
        arg("-qmp", "unix:$QMP_SOCKET,server=on,wait=off")
        arg("-serial", "file:${host.serialLog}")
        arg("-monitor", "none")
        if (host.resume) arg("-incoming", "defer")
    }
}

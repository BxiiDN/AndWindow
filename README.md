<p align="center"><img src="docs/images/hero.webp" alt="WinAdroid launcher: off, downloading, running" width="820"></p>

# AndWindow

**English** · [Bahasa Indonesia](README.id.md)

WinAdroid runs Windows 11 ARM in a window on an Android phone. Nothing is flashed, the phone does not reboot, and it needs neither root nor a computer. Pick Windows from the catalog, wait for the download, press Install.

[**Download WinAdroid.apk**](https://github.com/BxiiDN/AndWindow/releases/latest)

> [!IMPORTANT]
> **It is slow.** Phones do not let apps use the processor's virtualisation, so every Windows instruction is translated in software. Installing takes hours, and the desktop is for looking around, light tools and curiosity, not for games or daily work. Version 0.2.2 **has not been tried on a physical phone yet**. On a PC, the app's virtual machine runs Windows 11 with working touch and network; [docs/AUDIT.md](docs/AUDIT.md) lists exactly what was tested.

## What it does

- **Catalog.** Windows 11 25H2 for ARM64 in 22 languages, straight from Microsoft's servers. Downloads pause, resume and survive a lost connection. The newest release comes through Microsoft's own page, opened inside the app. You can also use an ISO you already have; it is read where it is, not copied.
- **Phone check.** Looks at your chip, fast cores, memory, storage, GPU and virtualisation, says plainly how well Windows will run, and sets the best values in one tap.
- **Continue instead of booting.** *Save and close* writes the running session to storage. The next start brings back Windows with every window where you left it, without booting. On a PC that took 1 second instead of almost 4 minutes; expect both to be slower on a phone. It needs as much free storage as the machine has RAM.
- **Hands-off installation, in the launcher.** The launcher shows how far Windows is while it installs; use other apps or turn the screen off meanwhile. If Android cuts the installation short, it carries on by itself. When the Windows desktop is there, its screen opens, or a notification calls you back. An answer file partitions the virtual disk, skips the TPM and Secure Boot checks a virtual machine cannot pass and the first-run setup pages, creates a local account, installs the network and touch drivers and switches off background work that slows start-up.
- **Memory, cores, storage, display.** RAM from 2 GB up to three quarters of the phone's, 1 to 16 cores, a disk of 32 GB to 1 TB on internal storage or an SD card, any resolution from 640×480 to 3840×2400.
- **Three touch modes.** Direct (tap where you want to click), trackpad (move a pointer), and multi-touch (Windows sees a real touchscreen).
- **Keyboard and keys.** The phone's keyboard, hardware keyboards and mice, plus Start, Alt+Tab, Ctrl+Alt+Del and friends.
- **Sound, internet, pause, and a machine that keeps running** while you use other apps.

<p align="center"><img src="docs/images/windows.webp" alt="The Windows 11 desktop with the Start menu open" width="780"><br><sub>Windows 11 ARM on the app's virtual machine, on a PC. The Start menu was opened by touch.</sub></p>

## What "GPU acceleration" means here

The phone's GPU draws and scales the Windows screen through OpenGL ES. 3D inside Windows still runs on the processor: there is no signed 3D driver for a virtual GPU on Windows ARM64. When one appears, the setting has somewhere to go.

## What you need

| | |
|---|---|
| Phone | 64-bit ARM, Android 10 or newer |
| RAM | 8 GB at least, 12 GB or more recommended |
| Free storage | 35 GB: the ISO is 7.3 GB and Windows grows past 20 GB |
| Licence | Your own Windows licence. Unactivated Windows shows a watermark. |

Android may stop an app that uses this much memory or this many processes. If Windows disappears while you are in another app, lower the RAM. On recent Android versions, turning on *Disable child process restrictions* in Developer options also helps.

## How it works

```
 Kotlin/Compose launcher ── QMP (Unix socket) ──▶ QEMU 11.1 (its own process)
        │                                          ├─ ARM64 CPU translated by TCG, or KVM where a phone offers it
        └── RFB (Unix socket) ◀── screen, sound ───├─ EDK II UEFI firmware with a custom-size framebuffer
             └─ OpenGL ES texture                  └─ NVMe disk, USB input, virtio network and touch
```

No port is opened: both sockets live in the app's private storage.

## Build it

[docs/BUILDING.md](docs/BUILDING.md) goes from a clean machine to an APK; every third-party source is pinned by SHA-256. [docs/TESTING.md](docs/TESTING.md) covers the tests, including running the Android build of QEMU on a PC.

## Licence

The app is [GPL-2.0-or-later](LICENSE). QEMU, EDK II, the virtio drivers, the fonts and the rest keep their own licences, listed in [THIRD_PARTY.md](THIRD_PARTY.md).

This project is not affiliated with or endorsed by Microsoft. Windows is a trademark of the Microsoft group of companies. No Microsoft software is included; the app only downloads it from Microsoft at your request.

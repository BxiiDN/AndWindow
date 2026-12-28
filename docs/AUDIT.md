# Audit of version 0.1.0

A self-audit, done by the author (Claude, an AI, at the repository owner's request) before the first release. It is not an independent third-party review.

## Security

| Question | Finding |
|---|---|
| Does the machine open network ports? | No. The screen and control channels are Unix sockets in the app's private directory. A unit test fails if a TCP listener or port forward appears on the command line. |
| Can a guest reach the phone's own network? | Yes. Windows shares the phone's connection through NAT, so it can reach the local network like any app with internet permission. Nothing outside can connect in. The Internet switch removes the network card. |
| Can a hostile ISO or guest escape? | It would need a hole in QEMU. QEMU is built without default features to keep that surface small, runs as a separate process, and stays inside Android's app sandbox, with no storage or contacts permission. |
| Are downloads authentic? | Everything is HTTPS. The catalog lists only `microsoft.com` for Windows, and the embedded browser refuses every other host. The English 25H2 image and Alpine are also checked against a SHA-256; the other 21 languages are checked by size only, because we have not hashed them. |
| Can file names or paths inject options? | Commas are escaped for QEMU, names from URLs are reduced to safe characters, and user text is XML-escaped in the answer file. Tested. |
| Which permissions? | Internet, network state, foreground services, wake lock, notifications. No root, storage, location or accounts. |
| What leaves the phone? | Only the downloads the user starts, and whatever the guest does. There is no analytics or crash reporting. |
| Are the shipped binaries traceable? | Every source is pinned by SHA-256 and compiled by the scripts in `native/`, which CI runs from scratch. The virtio drivers are the signed upstream files. |

The Windows installation turns off the TPM, Secure Boot, CPU, RAM and disk checks, creates an administrator **without a password** that signs in by itself, and prevents automatic BitLocker. That suits a machine that only the phone's owner can reach. Set a password in Windows if you share the phone.

## Defects found and fixed during the audit

- "Shut down" pressed twice during Windows Setup, which ignores the power button, cut the power without asking and could have ruined hours of installation. It now asks, and the status recovers by itself.
- Windows could answer the power button by going to sleep. The answer file now sets it to shut down.
- The OpenGL shader used medium precision, which cannot address every column of a screen wider than 1024 pixels on phone GPUs.
- Linux images showed a black screen because they ignore the firmware framebuffer. They now get a virtio display.
- Controls disconnected for good if QEMU did not answer within 10 seconds. The limit is now 60.
- The Android build of QEMU lacked `preadv`/`pwritev`, because a build check looked for them the wrong way. Saving a session failed and disk access took a detour.
- Saved sessions, reviewed before release: a session that Android interrupted while loading was thrown away without asking; it is now kept until the user decides. Deleting and writing sessions is synced to storage, so a flat battery cannot pair old memory with a newer disk. A session file that was cut short crashes QEMU 11.1.4, so the app checks its size first.
- Boot settings were applied during Setup, where a failing command can end the installation. They now run at the first sign-in.
- The app presses a key for Windows' "Press any key to boot from CD". It did so for Linux discs too, where any key stops the boot menu's countdown, so Linux never started. Found by the test on the Android emulator.

## What was tested

Every row was run on the code of this release. CI repeats the ones marked CI on every push.

| Test | Where | Result |
|---|---|---|
| Logic, protocol clients, downloads, answer file, phone check, every screen as a picture | PC, CI | Passed |
| Firmware starts, picture arrives, touch, pause and resume inside the app's sandbox | Android 15 emulator, x86_64, CI | Passed |
| Linux boots from a disc in the app, takes typing, is saved, continues in a new process and still takes typing | Android 15 emulator, x86_64, CI | Passed. Continuing took 0.25 s and 0.50 s in two runs, with 2 GB of guest memory. Earlier runs failed at random because the test mistook the blinking cursor for a change; that is fixed. |
| The shrunk release build opens without crashing | Android 15 emulator, x86_64, CI | Passed. It is signed with a throwaway key and built for x86_64, so it is not the same file as the published APK. |
| The ARM64 emulator that phones get boots the firmware and Linux to a login | ARM server with Android's linker, CI | Passed |
| A damaged saved session is refused, not continued | PC | Passed |
| The published APK: signature, 16 KB page alignment, label, permissions, ARM64 only | PC | Passed |

## What was not tested

- **A physical phone.** Nothing here has run on one. Speed, heat, touch feel, sound playback and how eagerly a vendor's Android ends the app are unknown.
- **Windows 11 up to the desktop.** On a PC with a standard QEMU 8.2 and an earlier version of the answer file, Setup started by itself, passed the hardware checks, partitioned the disk, copied Windows, restarted from the virtual disk and was still installing after almost two hours. The desktop, the drivers inside Windows, multi-touch in Windows, the first sign-in commands, and saving a session with Windows in it have not been seen working.
- **The Windows start-up tuning.** Its effect was not measured.
- **Hardware virtualisation (KVM).** The code path exists, but no device with it was available.
- **The phone check's verdicts** come from rules tested with made-up phones, not from measurements on real ones.
- The 21 catalog images other than English were not downloaded in full.

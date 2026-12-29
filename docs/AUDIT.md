# Audit of version 0.2.3

A self-audit, done by the author (Claude, an AI, at the repository owner's request) before the first release and brought up to date for this one. It is not an independent third-party review.

## Security

| Question | Finding |
|---|---|
| Does the machine open network ports? | No. The screen and control channels are Unix sockets in the app's private directory. A unit test fails if a TCP listener or port forward appears on the command line. |
| Can a guest reach the phone's own network? | Yes. Windows shares the phone's connection through NAT, so it can reach the local network like any app with internet permission. Nothing outside can connect in. The Internet switch removes the network card. |
| Can a hostile ISO or guest escape? | It would need a hole in QEMU. QEMU is built without default features to keep that surface small, runs as a separate process, and stays inside Android's app sandbox, with no storage or contacts permission. |
| Are downloads authentic? | Everything is HTTPS. The catalog lists only `microsoft.com` for Windows, and the embedded browser refuses every other host. The English 25H2 image and Alpine are also checked against a SHA-256; the other 21 languages are checked by size only, because we have not hashed them. |
| Can file names or paths inject options? | Commas are escaped for QEMU, names from URLs are reduced to safe characters, and user text is XML-escaped in the answer file. Tested. |
| Which permissions? | Internet, network state, foreground services, wake lock, notifications, and asking to be left out of battery saving. No root, storage, location or accounts. |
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
- Multi-touch did not work in Windows at all: the driver refused QEMU's touchscreen because it lacks two axes that real ones have. Once accepted, it would also have swallowed ordinary mouse clicks. Both are fixed in `native/patches/qemu-0003-windows-multitouch.patch`. Found by running Windows.
- After a change of the display size, Windows kept the old size with black bars around it. A small task in Windows now forgets the old size at each sign-in.

Found while the installation moved into the launcher (0.2.0):

- Windows' disc waits five seconds for a key. If the phone was too busy to press it in time, the machine ended up in the firmware's command line and stayed there. It now starts again by itself, up to five times.
- The first plan was to open Windows' screen at its second start from the disk. A recorded installation showed "Installing 80%" there, so the launcher now waits for the first setup screen, which gives itself away by a burst of reading.
- When the virtual disk had to be made anew, for example after choosing another storage, the machine still started as if Windows were on it, without the installation disc.

Reported by the first user on a real device (0.2.1):

- After an installation was cut short, Windows Setup found the remains and stopped at a question about an upgrade, which the launcher hid. Reproduced on a PC by killing the machine while it copied. The app now starts over on an empty disk. It only empties a disk that it made itself, that nothing has ever started from, and that the firmware has just passed over. Disks made by 0.2.0 or earlier do not carry that mark: there the question still appears, and the answer is No.

Found after that report (0.2.2):

- When Android ended the app or its machine during an installation, nothing went on until the user came back and pressed a button. It now carries on by itself, up to three times without getting further.
- An installation cannot survive an interruption once Windows runs from its disk. While it sets up devices, it says afterwards that it "cannot proceed". Later, it shows "Just a moment...", restarts by itself and asks "Why did my PC restart?", which is what the user saw. Both reproduced on a PC by killing the machine. The app now keeps the disk as it was once everything had been copied, and again once the devices were ready, and goes back to that, so only the interrupted stage is repeated.
- The disk's fast but careless write mode, meant for copying only, stayed on until the first shutdown. An app ended in that time could have damaged Windows. The machine is now started anew with safe writes as soon as Windows runs from its disk.
- The first-run pages ("Just a moment...") had nothing left to ask. New installations skip them. For a Windows that is already caught in them, the machine's controls offer a repair.
- Windows would have asked for a new password after 42 days, although the account has none. Passwords no longer expire.
- The display was allowed to turn itself off while the first sign-in installed the drivers, which looked like a machine that hangs. Seen on a PC; a key press brought it back.

Reported from the first tablet that reached the desktop (0.2.3), a Snapdragon 870 with 8 GB of memory:

- A tap on the black window that installs the drivers selects text in it, and Windows holds the program for as long as that lasts. New installations turn this selection off before the drivers come.
- The phone check gave Windows 3.5 GB there. With QEMU's own needs that leaves too little for Android, which is a likely reason why the installation was cut short twice. Phones of that size now get 3 GB.
- When the app was killed while Windows was in use, it said nothing about it. It now reads Android's own note about the end, says whether memory or the system's housekeeping was the reason, and keeps the note in the log.
- The battery exemption was offered during the installation only. The phone check now always shows it, and on Xiaomi devices leads to the two switches that vendor adds.

## What was tested

Unless a row says otherwise, it was run on the code of this release. CI repeats the ones marked CI on every push.

| Test | Where | Result |
|---|---|---|
| Logic, protocol clients, downloads, answer file, phone check, every screen as a picture | PC, CI | Passed |
| Firmware starts, picture arrives, touch, pause and resume inside the app's sandbox | Android 15 emulator, x86_64, CI | Passed |
| Linux boots from a disc in the app, takes typing, is saved, continues in a new process and still takes typing | Android 15 emulator, x86_64, CI | Passed. Continuing took 0.25 s and 0.50 s in two runs, with 2 GB of guest memory. Earlier runs failed at random because the test mistook the blinking cursor for a change; that is fixed. |
| The shrunk release build opens without crashing | Android 15 emulator, x86_64, CI | Passed. It is signed with a throwaway key and built for x86_64, so it is not the same file as the published APK. |
| The ARM64 emulator that phones get boots the firmware and Linux to a login | ARM server with Android's linker, CI | Passed |
| Windows 11 ARM 25H2 installs from the disc to the desktop without a single question | PC, this release's QEMU, the command line and answer file of 0.2.0 (4 GB, 4 cores) | Passed, in 130 minutes: 59 to copy, 54 to set up devices, 3 until the first setup screen, 14 more to the desktop. The launcher's percentages come from this recording. The computer did other work at the same time. Afterwards the network was connected and Start opened by touch. The first shutdown took several minutes because Windows finished its updates. |
| An installation carries on after the machine was killed halfway | PC, standard QEMU 8.2, an earlier version of the answer file | Passed |
| An installation that was cut short while copying starts over on an empty disk, and a disk that starts is left alone | Android 15 emulator, x86_64, CI | Passed, with stand-ins for Windows |
| The machine is killed while Windows sets up its devices, and again in the last stage: the app carries on from the state it kept | Android 15 emulator, x86_64, CI | Passed, with Linux standing in for Windows. The first time, the disk was overwritten before the kill. |
| Android ends the whole app during an installation: it carries on by itself, and gives up after three times without getting further | Android 15 emulator, x86_64, CI | Passed |
| Windows' devices and first sign-in with this release's answer file, from a disk with everything copied | PC, this release's QEMU | Passed: no first-run pages, drivers and network installed, and the desktop came back after a restart |
| The repair for "Why did my PC restart?" | PC, this release's QEMU; Windows was brought into that state by killing its machine twice | Passed: the keys that the two buttons in the machine's controls send led to the desktop with network. "Preparing Windows" took 10 minutes. |
| Answering No to Setup's question about an upgrade | PC, this release's QEMU | Passed: the installation started again without further questions |
| The launcher shows the installation, stays through both restarts, calls the user back with a notification and then opens the machine's screen; a disc that did not start is tried again | Android 15 emulator, x86_64, CI | Passed, with Linux on the virtual disk standing in for Windows |
| Windows runs on the QEMU of 0.1.0, which is unchanged, with the app's own command line (4 GB, 4 cores, 1560×720) | PC, x86_64 build with Android's linker | Passed: screen, keyboard, mouse, network (Edge loaded a page), one-finger tap, two-finger pinch, the power button, which shut Windows down in 34 to 50 s, and a changed display size |
| Starting Windows: full start against continuing a saved session | The same PC | 215 to 229 s to the taskbar in five full starts; **0.7 and 1.0 s** to continue, with touch still working. Saving took about 2 s and up to 4.2 GB. A phone will be slower at both. |
| Windows with 3 GB of memory | PC | Desktop reached; 1.5 GB still free there with one window open |
| A tap on a black window | PC | Before the change it stopped the program in it, as on the user's tablet. In windows opened after the change the program went on |
| A damaged saved session is refused, not continued | PC | Passed |
| The published APK: signature, 16 KB page alignment, label, permissions, ARM64 only | PC | Passed |

## What was not tested

- **A physical device.** One user reached the Windows desktop on theirs, a Snapdragon 870 tablet with 8 GB, and sent photos of it; the drivers were then installed by hand. None of these tests ran on a device. Speed, heat, touch feel, sound playback and how eagerly a vendor's Android ends the app are unknown, and so is whether the shortcuts to Xiaomi's own pages open on every version. If one does not, the app's own settings page opens instead.
- **Going back to a kept state with Windows on the disk.** That was tested with Linux only.
- **Windows inside the app itself.** Windows was installed and ran on the app's QEMU and command line on a PC, not through the app on Android. The moment at which the launcher opens Windows was checked against the recording, not seen in the app; with other settings or another edition it may come a little early or late. Sound in Windows was not listened to; Windows only reported its audio device as working.
- **The Windows start-up tuning.** The settings are in place, but nobody measured how much they save.
- **Hardware virtualisation (KVM).** The code path exists, but no device with it was available.
- **The phone check's verdicts** come from rules tested with made-up phones, not from measurements on real ones.
- The 21 catalog images other than English were not downloaded in full.

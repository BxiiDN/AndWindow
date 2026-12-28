# Testing

| What | Command | Needs |
|---|---|---|
| Logic, protocol clients, downloads, answer file, ISO writer | `./gradlew :app:testDebugUnitTest` | nothing |
| Every screen as a picture, in `app/build/screenshots` | same | nothing |
| Static analysis | `./gradlew :app:lintDebug` | nothing |
| The app's command line and clients against the real QEMU, on a PC | below | built QEMU and firmware |
| QEMU inside the app sandbox on Android | `./gradlew :app:connectedDebugAndroidTest -PtestAbi=x86_64` | emulator or phone |

## The Android QEMU on a PC

QEMU built for Android needs Android's linker and C library. `tools/bionic.sh` takes both from Google's emulator image. On a PC with the other architecture the binary runs under `qemu-aarch64`, which is slow but does work.

```sh
tools/bionic.sh x86_64 /tmp/bionic
export BIONIC=/tmp/bionic ABI=x86_64 ANDWINDOW_QEMU=$PWD/tools/run-qemu.sh
export ANDWINDOW_TEST_ISO=/path/to/alpine-virt-3.25.1-aarch64.iso     # optional: boots Linux to a login and types
./gradlew :app:testDebugUnitTest --tests '*HostMachineTest'
```

Screens land in `app/build/machine`.

For the Linux half of the on-device test, push the ISO first: `adb push alpine.iso /data/local/tmp/test.iso`.

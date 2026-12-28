# Building

You need Linux on x86_64, JDK 17 or newer, the Android SDK (platform 36, build-tools 36.0.0) and NDK 28.2.13676358.

```sh
sudo apt-get install build-essential ninja-build pkg-config flex bison python3-venv patch \
  gcc-aarch64-linux-gnu acpica-tools uuid-dev
python3 -m venv ~/meson && ~/meson/bin/pip install 'meson==1.9.1'   # GLib needs 1.4 or newer
export PATH=~/meson/bin:$PATH
export ANDROID_HOME=/path/to/sdk ANDROID_NDK_HOME=/path/to/sdk/ndk/28.2.13676358

native/build.sh arm64-v8a      # QEMU and its libraries, about 15 minutes on 4 cores
native/firmware/build.sh       # UEFI firmware, about 2 minutes
./gradlew :app:assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
```

`native/versions.env` lists every source with its SHA-256; `native/fetch.sh` refuses a file that does not match. Our changes to those sources are the patches in `native/patches` and `native/firmware/patches`.

## Desktop emulator

The Android emulator on a PC is x86_64. Build that ABI too, and ask Gradle to include it:

```sh
native/build.sh x86_64
./gradlew :app:installDebug -PtestAbi=x86_64
```

## Release build

Signing data comes from the environment and never from the repository:

```sh
export ANDWINDOW_KEYSTORE=/safe/place/release.jks ANDWINDOW_KEYSTORE_PASSWORD=...
export ANDWINDOW_KEY_ALIAS=winadroid
./gradlew :app:assembleRelease
```

Without these variables the release APK is left unsigned. Updates install only over an APK signed with the same key, so keep the keystore backed up.

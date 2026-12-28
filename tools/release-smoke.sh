#!/usr/bin/env bash
# Install the shrunk release APK on the connected device, open it and look for a crash.
set -euo pipefail
cd "$(dirname "$0")/.."
key=$(mktemp -d); export ANDWINDOW_KEYSTORE=$key/test.jks ANDWINDOW_KEYSTORE_PASSWORD=throwaway ANDWINDOW_KEY_ALIAS=test
keytool -genkeypair -keystore "$ANDWINDOW_KEYSTORE" -storepass throwaway -alias test -keyalg RSA -keysize 2048 -dname CN=test
./gradlew :app:assembleRelease -PtestAbi=x86_64
app=io.github.bxiidn.andwindow
adb uninstall $app > /dev/null 2>&1 || true
adb install app/build/outputs/apk/release/app-release.apk
adb logcat -c
adb shell am start -W -n $app/.MainActivity
sleep 12
mkdir -p shots; adb exec-out screencap -p > shots/release.png
if adb logcat -d -b crash | grep -A30 "$app"; then echo "the release build crashed" >&2; exit 1; fi
adb shell pidof $app

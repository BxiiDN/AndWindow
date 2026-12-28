#!/usr/bin/env bash
# Run the on-device tests on the connected emulator and bring the screenshots back to ./shots.
#   tools/device-test.sh [linux.iso]
set -euo pipefail
cd "$(dirname "$0")/.."
app=io.github.bxiidn.andwindow
./gradlew :app:installDebug :app:installDebugAndroidTest -PtestAbi=x86_64
if [ $# -gt 0 ]; then adb push "$1" /data/local/tmp/test.iso; adb shell chmod 644 /data/local/tmp/test.iso; fi
adb logcat -c; adb shell am instrument -w $app.test/androidx.test.runner.AndroidJUnitRunner | tee device-test.log || true
adb logcat -d -s MachineTest:I AndWindow:W | tail -40
adb pull /sdcard/Android/data/$app/files/shots shots || true
grep -q "^OK (" device-test.log

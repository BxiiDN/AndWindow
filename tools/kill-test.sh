#!/usr/bin/env bash
# Kill the app in the middle of an installation, as Android does, and see that it carries on by itself.
# Needs the debug app from tools/device-test.sh on the connected emulator.
set -euo pipefail
app=io.github.bxiidn.andwindow
as() { adb shell "run-as $app sh -c '$1'"; }
# The app itself, not the machine it runs.
pid() { adb shell pidof $app 2>/dev/null | tr -d '\r' | awk '{print $1}'; }
machine() { adb shell "run-as $app pidof libqemu-system.so" 2>/dev/null | tr -d '\r'; }
wait_for() { local what=$1 n=$2; shift 2; for _ in $(seq "$n"); do "$@" && { echo "ok: $what"; return; }; sleep 2; done; echo "FAILED: $what" >&2; adb logcat -d | grep -i "andwindow" | tail -60; as 'cat files/vm/qemu.log files/vm.json; ls -la files/vm' || true; exit 1; }
runs() { [ -n "$(machine)" ]; }
again() { local p m; p=$(pid) m=$(machine); [ -n "$p" ] && [ -n "$m" ] && [ "$p" != "$old" ] && [ "$m" != "$oldm" ]; }
counted() { [ "$(as 'cat files/vm/unfinished' 2>/dev/null | tr -d '\r')" = "$1" ]; }
strike() { old=$(pid) oldm=$(machine); echo "killing $old (machine $oldm)"; as "kill -9 $old"; }

adb shell am force-stop $app
adb shell pm grant $app android.permission.POST_NOTIFICATIONS || true
as 'rm -rf files/vm files/vm.json; mkdir -p files/vm; dd if=/dev/zero of=files/blank.iso bs=1048576 count=1 2>/dev/null; echo 0 > files/vm/unfinished'
echo '{"medium":{"name":"Not really Windows","path":"/data/data/'$app'/files/blank.iso"},"ramMb":2048,"cpuCores":2,"diskGb":32,"setup":"COPYING"}' | adb shell "run-as $app sh -c 'cat > files/vm.json'"

# Opened after a kill: the installation goes on without a tap.
adb shell am start -W -n $app/.MainActivity
wait_for "opening the app goes on with the installation" 45 runs
wait_for "it counts what it did unasked" 15 counted 1

# Killed with the launcher in the background, once as installed and once with the battery exemption.
for way in plain exempt; do
  [ $way = exempt ] && adb shell dumpsys deviceidle whitelist +$app
  adb shell input keyevent HOME; sleep 8
  strike
  wait_for "Android brings the installation back ($way)" 90 again
  adb shell dumpsys activity services $app | grep -E "isForeground=true" || { echo "FAILED: not in the foreground" >&2; exit 1; }
done
wait_for "three times unasked" 15 counted 3

# A phone that cannot keep it alive must not try forever.
adb shell input keyevent HOME; sleep 5; strike; sleep 45
if runs; then echo "FAILED: a fourth try" >&2; exit 1; fi
echo "ok: it gives up after three"
adb shell am force-stop $app

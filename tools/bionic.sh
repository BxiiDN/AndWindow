#!/usr/bin/env bash
# Fetch Android's own linker and C library, so the emulator built for Android can
# run on a Linux computer of the same architecture (or under qemu-user).
#   tools/bionic.sh <arm64-v8a|x86_64> <output directory>
# Needs: curl, 7z, debugfs, python3.
set -euo pipefail
abi=$1 out=$2; here=$(cd "$(dirname "$0")" && pwd)
case $abi in arm64-v8a) image=arm64-v8a-30_r02;; x86_64) image=x86_64-30_r11;; *) echo "unsupported ABI $abi" >&2; exit 1;; esac
mkdir -p "$out/lib"; tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
curl -fsSL --retry 5 -o "$tmp/image.zip" "https://dl.google.com/android/repository/sys-img/android/$image.zip"
7z e -y -o"$tmp" "$tmp/image.zip" '*/system.img' >/dev/null; rm "$tmp/image.zip"
python3 -I "$here/super.py" "$tmp/system.img" "$tmp/system.ext4"; rm "$tmp/system.img"
dump() { debugfs -R "dump $2 $3" "$1" 2>/dev/null; [ -s "$3" ] || { echo "not found: $2" >&2; exit 1; }; }
dump "$tmp/system.ext4" /system/lib64/libz.so "$out/lib/libz.so"
dump "$tmp/system.ext4" /system/apex/com.android.runtime.apex "$tmp/runtime.apex"
7z e -y -o"$tmp" "$tmp/runtime.apex" apex_payload.img >/dev/null
for l in libc libm libdl; do dump "$tmp/apex_payload.img" "/lib64/bionic/$l.so" "$out/lib/$l.so"; done
dump "$tmp/apex_payload.img" /bin/linker64 "$out/linker64"; chmod +x "$out/linker64"

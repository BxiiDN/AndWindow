#!/usr/bin/env bash
# Build the UEFI firmware (EDK II, ArmVirtQemu) from the tree inside the QEMU source archive.
# Needs: aarch64-linux-gnu-gcc, iasl, uuid-dev, a host gcc, python3.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); . "$here/../versions.env"
export DL=${DL:-$here/../work/dl}; W=${WORK:-$here/../work}/firmware
"$here/../fetch.sh"
rm -rf "$W"; mkdir -p "$W"
tar xf "$DL/qemu-$QEMU_VERSION.tar.xz" -C "$W" --strip-components=3 "qemu-$QEMU_VERSION/roms/edk2"
cd "$W"
for p in "$here"/patches/*.patch; do patch -p1 --binary --no-backup-if-mismatch < "$p"; done
export PACKAGES_PATH=$W GCC_AARCH64_PREFIX=aarch64-linux-gnu- PYTHON_COMMAND=python3 WORKSPACE=$W
make -C BaseTools -j"$(nproc)" >"$W/basetools.log" 2>&1 || { tail -40 "$W/basetools.log"; exit 1; }
set +eu; . ./edksetup.sh >/dev/null; set -eu
build -n "$(nproc)" -a AARCH64 -t GCC -b RELEASE -p ArmVirtPkg/ArmVirtQemu.dsc -D NETWORK_ENABLE=FALSE >"$W/build.log" 2>&1 || { tail -40 "$W/build.log"; exit 1; }
OUT=$here/../../app/src/main/assets/firmware; mkdir -p "$OUT"
cp Build/ArmVirtQemu-AARCH64/RELEASE_GCC/FV/QEMU_EFI.fd "$OUT/code.fd"
cp Build/ArmVirtQemu-AARCH64/RELEASE_GCC/FV/QEMU_VARS.fd "$OUT/vars.fd"
ls -l "$OUT"

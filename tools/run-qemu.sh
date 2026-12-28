#!/usr/bin/env bash
# Run the Android build of QEMU on this computer; HostMachineTest uses it as ANDWINDOW_QEMU.
#   BIONIC=<directory made by bionic.sh> ABI=<abi> tools/run-qemu.sh <system|img> [arguments]
set -euo pipefail
: "${BIONIC:?directory made by tools/bionic.sh}"; abi=${ABI:-arm64-v8a}; kind=$1; shift
bin=$(cd "$(dirname "$0")/../app/src/main/jniLibs/$abi" && pwd)/libqemu-$kind.so
case $(uname -m)-$abi in
  aarch64-arm64-v8a|x86_64-x86_64) export LD_LIBRARY_PATH=$BIONIC/lib; exec "$BIONIC/linker64" "$bin" "$@";;
  *) exec qemu-aarch64 -E "LD_LIBRARY_PATH=$BIONIC/lib" "$BIONIC/linker64" "$bin" "$@";;
esac

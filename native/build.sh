#!/usr/bin/env bash
# Cross-compile QEMU and its dependencies for Android.
#
#   ANDROID_NDK_HOME=/path/to/ndk native/build.sh arm64-v8a
#
# Result: app/src/main/jniLibs/<abi>/libqemu-{system,img}.so. They are ordinary
# PIE executables; the lib*.so names make Android install them in the app's
# native library directory, the only place an app may execute files from.
set -euo pipefail
ABI=${1:-arm64-v8a}
here=$(cd "$(dirname "$0")" && pwd); . "$here/versions.env"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}"
API=29   # Android 10: the first release with native ELF TLS, which QEMU uses in its hot paths
case $ABI in
  arm64-v8a) TRIPLE=aarch64-linux-android; CPU=aarch64; KVM=--enable-kvm;;
  x86_64)    TRIPLE=x86_64-linux-android;  CPU=x86_64;  KVM=;;
  *) echo "unsupported ABI $ABI" >&2; exit 1;;
esac
JOBS=${JOBS:-$(nproc)}
export DL=${DL:-$here/work/dl}
W=${WORK:-$here/work}/$ABI; P=$W/prefix; mkdir -p "$W" "$P"
"$here/fetch.sh"

TC=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin
export CC=$TC/$TRIPLE$API-clang CXX=$TC/$TRIPLE$API-clang++ AR=$TC/llvm-ar RANLIB=$TC/llvm-ranlib STRIP=$TC/llvm-strip NM=$TC/llvm-nm
export PKG_CONFIG=pkg-config PKG_CONFIG_LIBDIR=$P/lib/pkgconfig PKG_CONFIG_PATH=
unset CFLAGS CXXFLAGS LDFLAGS
OPT="-O2 -fPIC -I$P/include"

cat > "$W/cross.ini" <<INI
[binaries]
c = '$CC'
cpp = '$CXX'
ar = '$AR'
strip = '$STRIP'
pkg-config = 'pkg-config'
[built-in options]
c_args = ['-I$P/include']
c_link_args = ['-L$P/lib']
[properties]
needs_exe_wrapper = true
pkg_config_libdir = '$P/lib/pkgconfig'
[host_machine]
system = 'android'
cpu_family = '$CPU'
cpu = '$CPU'
endian = 'little'
INI

unpack() { # unpack <archive> -> cd into a fresh tree with native/patches/<name>-*.patch applied
  local name=${1%%-[0-9]*} dir=$W/src/$1
  rm -rf "$dir"; mkdir -p "$dir"
  tar xf "$(ls "$DL/$1".tar.{xz,gz,bz2} 2>/dev/null)" -C "$dir" --strip-components=1 --exclude='*/roms/edk2/*'
  cd "$dir"
  for p in "$here"/patches/"$name"-*.patch; do [ -e "$p" ] && patch -p1 --no-backup-if-mismatch < "$p"; done
  return 0
}
done_() { [ -e "$W/.done-$1" ]; }
mark() { touch "$W/.done-$1"; }
mes() { meson setup build --cross-file "$W/cross.ini" --prefix="$P" --libdir=lib --buildtype=release -Ddefault_library=static --wrap-mode=nodownload "$@" >"$W/log" 2>&1 && ninja -C build -j"$JOBS" install >>"$W/log" 2>&1 || { tail -40 "$W/log"; exit 1; }; }

if ! done_ libffi; then unpack libffi-3.5.2
  CFLAGS=$OPT ./configure --host=$TRIPLE --prefix="$P" --enable-static --disable-shared --disable-docs >/dev/null && make -j"$JOBS" install >/dev/null; mark libffi; fi
if ! done_ pcre2; then unpack pcre2-10.47
  CFLAGS=$OPT ./configure --host=$TRIPLE --prefix="$P" --enable-static --disable-shared >/dev/null && make -j"$JOBS" install >/dev/null; mark pcre2; fi
if ! done_ glib; then unpack glib-2.84.4
  mkdir -p subprojects/proxy-libintl && tar xf "$DL/proxy-libintl-0.4.tar.gz" -C subprojects/proxy-libintl --strip-components=1
  mes -Dtests=false -Dintrospection=disabled -Dlibmount=disabled -Dselinux=disabled -Dman-pages=disabled -Ddocumentation=false -Dnls=disabled -Dsysprof=disabled -Dlibelf=disabled -Dxattr=false
  mark glib; fi
if ! done_ pixman; then unpack pixman-0.46.4; mes -Dtests=disabled -Ddemos=disabled -Dgtk=disabled -Dlibpng=disabled -Dopenmp=disabled; mark pixman; fi
if ! done_ slirp; then unpack libslirp-4.9.1; echo 4.9.1 > .tarball-version; mes; mark slirp; fi
if ! done_ zstd; then unpack zstd-1.5.7
  make -C lib -j"$JOBS" CFLAGS="$OPT" PREFIX="$P" install-static install-includes install-pc >/dev/null; mark zstd; fi
if ! done_ dtc; then unpack dtc-1.7.2
  make -j"$JOBS" CFLAGS="$OPT -Ilibfdt" libfdt/libfdt.a >/dev/null
  cp libfdt/libfdt.a "$P/lib/"; cp libfdt/{fdt,libfdt,libfdt_env}.h "$P/include/"; mark dtc; fi

if ! done_ qemu; then
  unpack qemu-$QEMU_VERSION
  # Only what a Windows-on-ARM guest needs, so the attack surface and the APK stay small.
  ./configure --cross-prefix="$TC/llvm-" --cc="$CC" --cxx="$CXX" --host-cc=cc --cpu=$CPU \
    --prefix=/qemu --target-list=aarch64-softmmu --without-default-features \
    --enable-tcg $KVM --enable-pie --enable-pixman --enable-vnc --enable-slirp --enable-zstd --enable-fdt=system \
    --enable-tools --with-coroutine=sigaltstack --disable-werror --disable-debug-info \
    --enable-lto --disable-qom-cast-debug \
    --extra-cflags="-I$P/include -O3" --extra-ldflags="-L$P/lib"
  grep -q '^#define CONFIG_PREADV' build/config-host.h || { echo "preadv was not found; saved sessions would fail" >&2; exit 1; }
  ninja -C build -j"$JOBS" qemu-system-aarch64 qemu-img
  mark qemu
fi
OUT=$here/../app/src/main/jniLibs/$ABI; mkdir -p "$OUT"
"$STRIP" -o "$OUT/libqemu-system.so" "$W/src/qemu-$QEMU_VERSION/build/qemu-system-aarch64"
"$STRIP" -o "$OUT/libqemu-img.so" "$W/src/qemu-$QEMU_VERSION/build/qemu-img"
ls -l "$OUT"

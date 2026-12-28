# Third-party software

Compiled from the sources pinned in `native/versions.env`, with the patches in `native/`:

| Component | Version | Licence |
|---|---|---|
| [QEMU](https://www.qemu.org) | 11.1.4 | GPL-2.0, parts under compatible licences |
| [EDK II](https://github.com/tianocore/edk2) (in the QEMU source archive) | as shipped with QEMU 11.1.4 | BSD-2-Clause-Patent |
| [GLib](https://gitlab.gnome.org/GNOME/glib) | 2.84.4 | LGPL-2.1-or-later |
| [libslirp](https://gitlab.freedesktop.org/slirp/libslirp) | 4.9.1 | BSD-3-Clause |
| [PCRE2](https://github.com/PCRE2Project/pcre2) | 10.47 | BSD-3-Clause |
| [libffi](https://github.com/libffi/libffi) | 3.5.2 | MIT |
| [pixman](https://www.pixman.org) | 0.46.4 | MIT |
| [zstd](https://github.com/facebook/zstd) | 1.5.7 | BSD-3-Clause |
| [libfdt (dtc)](https://git.kernel.org/pub/scm/utils/dtc/dtc.git) | 1.7.2 | BSD-2-Clause, or GPL-2.0-or-later |
| [proxy-libintl](https://github.com/frida/proxy-libintl) | 0.4 | LGPL-2.0-or-later |

Shipped as published:

| Component | Version | Licence |
|---|---|---|
| [virtio-win](https://github.com/virtio-win/kvm-guest-drivers-windows) NetKVM and vioinput, ARM64, signed | 0.1.302 | BSD-3-Clause, in `app/src/main/assets/drivers/LICENSE.txt` |
| [Unbounded](https://github.com/w3f/unbounded), [Figtree](https://github.com/erikdkennedy/figtree), subset | | OFL-1.1, in `docs/licenses` |
| AndroidX, Jetpack Compose, Kotlin, kotlinx | see `app/build.gradle.kts` | Apache-2.0 |

Each GitHub release carries an archive with the complete corresponding source of the GPL and LGPL parts.

#!/usr/bin/env python3
"""Boot the bundled firmware on the Android build of QEMU and wait for its boot menu.

   BIONIC=<directory made by bionic.sh> [ABI=arm64-v8a] [ISO=alpine-virt.iso] tools/boot-test.py

With ISO, waits for a Linux login prompt on the serial console instead."""
import os, shutil, subprocess, sys, tempfile, time

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
iso = os.environ.get("ISO")
want = b"login:" if iso else b"BdsDxe: "
limit = int(os.environ.get("LIMIT", "600"))
with tempfile.TemporaryDirectory() as tmp:
    for name in ("code.fd", "vars.fd"):
        shutil.copy(f"{root}/app/src/main/assets/firmware/{name}", tmp)
        os.truncate(f"{tmp}/{name}", 64 << 20)
    serial = f"{tmp}/serial.log"
    qemu = f"{root}/tools/run-qemu.sh"
    subprocess.run([qemu, "img", "create", "-q", "-f", "qcow2", f"{tmp}/disk.qcow2", "32G"], check=True)
    args = [qemu, "system", "-L", f"{root}/app/src/main/assets", "-nodefaults", "-M", "virt,gic-version=3",
            "-accel", "tcg,thread=multi,tb-size=256", "-cpu", "cortex-a76", "-smp", "2", "-m", "1024",
            "-drive", f"if=pflash,unit=0,format=raw,readonly=on,file={tmp}/code.fd", "-drive", f"if=pflash,unit=1,format=raw,file={tmp}/vars.fd",
            "-device", "ramfb", "-device", "qemu-xhci,id=usb", "-device", "usb-kbd", "-device", "usb-tablet",
            "-drive", f"if=none,id=disk,format=qcow2,file={tmp}/disk.qcow2", "-device", "nvme,drive=disk,serial=andwindow",
            "-netdev", "user,id=net", "-device", "virtio-net-pci,netdev=net,romfile=", "-display", "none", "-serial", f"file:{serial}"]
    if iso:
        args += ["-drive", f"if=none,id=iso,format=raw,media=cdrom,readonly=on,file={iso}", "-device", "usb-storage,drive=iso"]
    start = time.time()
    vm = subprocess.Popen(args)
    try:
        while time.time() - start < limit:
            text = open(serial, "rb").read() if os.path.exists(serial) else b""
            if want in text:
                print(f"ok: {want.decode()!r} after {time.time() - start:.0f} s")
                sys.exit(0)
            if vm.poll() is not None:
                sys.exit(f"QEMU ended with code {vm.returncode}\n{text[-2000:].decode(errors='replace')}")
            time.sleep(1)
        sys.exit(f"nothing after {limit} s\n{text[-2000:].decode(errors='replace')}")
    finally:
        vm.terminate(); vm.wait()

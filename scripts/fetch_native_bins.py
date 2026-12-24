#!/usr/bin/env python3
"""
Fetches real Android-compatible native binaries (busybox-static from Alpine,
and proot + proot_loader + libtalloc from Termux APT) and prepares them inside
app/src/main/jniLibs/<abi>/ with Android-compatible lib*.so naming.
"""

import io
import os
import re
import shutil
import stat
import subprocess
import tarfile
import tempfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JNI_LIBS = ROOT / "app" / "src" / "main" / "jniLibs"

ALPINE_VER = "v3.20"
ALPINE_MIRRORS = [
    f"https://dl-cdn.alpinelinux.org/alpine/{ALPINE_VER}/main",
    f"https://mirror.leaseweb.net/alpine/{ALPINE_VER}/main",
]

TERMUX_MIRRORS = [
    "https://packages-cf.termux.dev/apt/termux-main",
    "https://packages.termux.dev/apt/termux-main",
    "https://mirrors.kernel.org/termux/termux-main",
]

ABI_CONFIGS = [
    {
        "abi": "arm64-v8a",
        "alpine_arch": "aarch64",
        "termux_arch": "aarch64",
    },
    {
        "abi": "armeabi-v7a",
        "alpine_arch": "armv7",
        "termux_arch": "arm",
    },
]


def download_bytes(url: str, timeout: int = 45) -> bytes:
    req = urllib.request.Request(
        url,
        headers={"User-Agent": "Azlinx-Builder/1.0"},
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def make_executable(path: Path):
    st = os.stat(path)
    os.chmod(path, st.st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


def fetch_alpine_busybox(alpine_arch: str, out_dir: Path) -> bool:
    for mirror in ALPINE_MIRRORS:
        index_url = f"{mirror}/{alpine_arch}/APKINDEX.tar.gz"
        try:
            print(f"[BusyBox] Fetching index: {index_url}")
            idx_bytes = download_bytes(index_url)
            apk_version = None
            with tarfile.open(fileobj=io.BytesIO(idx_bytes), mode="r:gz") as tf:
                member = tf.getmember("APKINDEX")
                content = tf.extractfile(member).read().decode("utf-8", errors="ignore")
                for block in content.split("\n\n"):
                    lines = block.splitlines()
                    pkg = None
                    ver = None
                    for line in lines:
                        if line.startswith("P:"):
                            pkg = line[2:].strip()
                        elif line.startswith("V:"):
                            ver = line[2:].strip()
                    if pkg == "busybox-static" and ver:
                        apk_version = ver
                        break

            if not apk_version:
                print(f"[BusyBox] busybox-static not found in {index_url}")
                continue

            apk_url = f"{mirror}/{alpine_arch}/busybox-static-{apk_version}.apk"
            print(f"[BusyBox] Downloading {apk_url}")
            apk_bytes = download_bytes(apk_url)

            with tempfile.TemporaryDirectory() as tmp:
                apk_path = Path(tmp) / "busybox.apk"
                apk_path.write_bytes(apk_bytes)
                extract_dir = Path(tmp) / "out"
                extract_dir.mkdir()
                subprocess.run(
                    ["tar", "-xzf", str(apk_path), "-C", str(extract_dir)],
                    check=False,
                    stderr=subprocess.DEVNULL,
                )
                candidates = list(extract_dir.rglob("busybox.static"))
                if not candidates:
                    candidates = list(extract_dir.rglob("busybox"))
                if candidates:
                    dest = out_dir / "libbusybox.so"
                    shutil.copy2(candidates[0], dest)
                    make_executable(dest)
                    print(f"[BusyBox] Saved {dest} ({dest.stat().st_size} bytes)")
                    return True
        except Exception as e:
            print(f"[BusyBox] Mirror failed ({mirror}): {e}")
    return False


def parse_termux_packages(text: str, wanted: set) -> dict:
    found = {}
    for block in text.split("\n\n"):
        pkg = None
        filename = None
        for line in block.splitlines():
            if line.startswith("Package: "):
                pkg = line[len("Package: "):].strip()
            elif line.startswith("Filename: "):
                filename = line[len("Filename: "):].strip()
        if pkg in wanted and filename:
            found[pkg] = filename
    return found


def patch_elf_needed(binary_path: Path, old_prefix: str, new_name: str):
    try:
        out = subprocess.check_output(
            ["readelf", "-d", str(binary_path)],
            text=True,
            stderr=subprocess.DEVNULL,
        )
        needed = re.findall(r"Shared library:\s+\[([^\]]+)\]", out)
        for lib in needed:
            if lib.startswith(old_prefix) and lib != new_name:
                print(f"[PatchELF] {binary_path.name}: replacing {lib} -> {new_name}")
                subprocess.run(
                    ["patchelf", "--replace-needed", lib, new_name, str(binary_path)],
                    check=True,
                )
        subprocess.run(["patchelf", "--remove-rpath", str(binary_path)], check=False)
    except Exception as e:
        print(f"[PatchELF] Warning for {binary_path.name}: {e}")


def fetch_termux_proot(termux_arch: str, out_dir: Path) -> bool:
    for mirror in TERMUX_MIRRORS:
        pkg_url = f"{mirror}/dists/stable/main/binary-{termux_arch}/Packages"
        try:
            print(f"[PRoot] Fetching Termux index: {pkg_url}")
            idx_text = download_bytes(pkg_url, timeout=60).decode("utf-8", errors="ignore")
            pkgs = parse_termux_packages(idx_text, {"proot", "libtalloc"})
            if "proot" not in pkgs or "libtalloc" not in pkgs:
                print(f"[PRoot] Missing packages in index: {pkgs}")
                continue

            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                extract_dir = tmp_path / "extracted"
                extract_dir.mkdir()

                for name, rel_path in pkgs.items():
                    deb_url = f"{mirror}/{rel_path}"
                    print(f"[PRoot] Downloading {name}: {deb_url}")
                    deb_file = tmp_path / f"{name}.deb"
                    deb_file.write_bytes(download_bytes(deb_url, timeout=60))
                    subprocess.run(
                        ["dpkg-deb", "-x", str(deb_file), str(extract_dir)],
                        check=True,
                    )

                proot_bins = [
                    p for p in extract_dir.rglob("proot")
                    if p.is_file() and not p.is_symlink() and "bin" in str(p)
                ]
                loader_bins = [
                    p for p in extract_dir.rglob("loader")
                    if p.is_file() and not p.is_symlink()
                ]
                loader32_bins = [
                    p for p in extract_dir.rglob("loader32")
                    if p.is_file() and not p.is_symlink()
                ]
                talloc_libs = [
                    p for p in extract_dir.rglob("libtalloc.so*")
                    if p.is_file() and not p.is_symlink()
                ]

                if not proot_bins or not talloc_libs:
                    print(f"[PRoot] Could not locate extracted binaries: proot={proot_bins}, talloc={talloc_libs}")
                    continue

                dest_proot = out_dir / "libproot.so"
                dest_talloc = out_dir / "libtalloc.so"

                shutil.copy2(proot_bins[0], dest_proot)
                shutil.copy2(talloc_libs[0], dest_talloc)

                subprocess.run(["patchelf", "--set-soname", "libtalloc.so", str(dest_talloc)], check=False)
                subprocess.run(["patchelf", "--remove-rpath", str(dest_talloc)], check=False)
                patch_elf_needed(dest_proot, "libtalloc.so", "libtalloc.so")

                make_executable(dest_proot)
                make_executable(dest_talloc)

                if loader_bins:
                    dest_loader = out_dir / "libproot_loader.so"
                    shutil.copy2(loader_bins[0], dest_loader)
                    make_executable(dest_loader)
                    print(f"[PRoot] Saved {dest_loader} ({dest_loader.stat().st_size} bytes)")

                if loader32_bins:
                    dest_loader32 = out_dir / "libproot_loader32.so"
                    shutil.copy2(loader32_bins[0], dest_loader32)
                    make_executable(dest_loader32)
                    print(f"[PRoot] Saved {dest_loader32} ({dest_loader32.stat().st_size} bytes)")

                print(f"[PRoot] Saved {dest_proot} ({dest_proot.stat().st_size} bytes)")
                print(f"[PRoot] Saved {dest_talloc} ({dest_talloc.stat().st_size} bytes)")
                return True
        except Exception as e:
            print(f"[PRoot] Mirror failed ({mirror}): {e}")
    return False


def main():
    JNI_LIBS.mkdir(parents=True, exist_ok=True)
    any_proot_ok = False
    for cfg in ABI_CONFIGS:
        abi = cfg["abi"]
        out_dir = JNI_LIBS / abi
        out_dir.mkdir(parents=True, exist_ok=True)
        print(f"\n=== Preparing ABI: {abi} ===")
        bb_ok = fetch_alpine_busybox(cfg["alpine_arch"], out_dir)
        pr_ok = fetch_termux_proot(cfg["termux_arch"], out_dir)
        print(f"[{abi}] busybox={bb_ok}, proot={pr_ok}")
        if pr_ok:
            any_proot_ok = True

    if not any_proot_ok:
        raise SystemExit("ERROR: Failed to fetch PRoot binaries for all ABIs.")


if __name__ == "__main__":
    main()

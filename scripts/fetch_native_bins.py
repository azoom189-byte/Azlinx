#!/usr/bin/env python3
"""
Fetches real Android-compatible native binaries (busybox-static from Alpine,
and proot + ALL its non-system shared library dependencies like libtalloc and
libandroid-shmem from Termux APT) into app/src/main/jniLibs/<abi>/ with
Android-compatible lib*.so naming, and verifies zero missing dependencies.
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
    {"abi": "arm64-v8a", "alpine_arch": "aarch64", "termux_arch": "aarch64"},
    {"abi": "armeabi-v7a", "alpine_arch": "armv7", "termux_arch": "arm"},
]

ANDROID_SYSTEM_LIBS = {
    "libc.so", "libm.so", "libdl.so", "liblog.so", "libz.so",
    "libstdc++.so", "libandroid.so", "libnativewindow.so",
}


def download_bytes(url: str, timeout: int = 45) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "Azlinx-Builder/1.0"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def make_executable(path: Path):
    st = os.stat(path)
    os.chmod(path, st.st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


def is_elf(path: Path) -> bool:
    try:
        with open(path, "rb") as f:
            return f.read(4) == b"\x7fELF"
    except Exception:
        return False


def normalize_so_name(so_name: str) -> str:
    idx = so_name.find(".so")
    if idx != -1:
        return so_name[: idx + 3]
    return so_name


def get_needed_libs(binary_path: Path) -> list:
    try:
        out = subprocess.check_output(
            ["readelf", "-d", str(binary_path)],
            text=True,
            stderr=subprocess.DEVNULL,
        )
        return re.findall(r"Shared library:\s+\[([^\]]+)\]", out)
    except Exception:
        return []


def fetch_alpine_busybox(alpine_arch: str, out_dir: Path) -> bool:
    for mirror in ALPINE_MIRRORS:
        index_url = f"{mirror}/{alpine_arch}/APKINDEX.tar.gz"
        try:
            print(f"[BusyBox] Fetching index: {index_url}")
            idx_bytes = download_bytes(index_url)
            apk_version = None
            with tarfile.open(fileobj=io.BytesIO(idx_bytes), mode="r:gz") as tf:
                content = tf.extractfile(tf.getmember("APKINDEX")).read().decode("utf-8", errors="ignore")
                for block in content.split("\n\n"):
                    pkg = ver = None
                    for line in block.splitlines():
                        if line.startswith("P:"):
                            pkg = line[2:].strip()
                        elif line.startswith("V:"):
                            ver = line[2:].strip()
                    if pkg == "busybox-static" and ver:
                        apk_version = ver
                        break
            if not apk_version:
                continue

            apk_url = f"{mirror}/{alpine_arch}/busybox-static-{apk_version}.apk"
            print(f"[BusyBox] Downloading {apk_url}")
            apk_bytes = download_bytes(apk_url)
            with tempfile.TemporaryDirectory() as tmp:
                apk_path = Path(tmp) / "busybox.apk"
                apk_path.write_bytes(apk_bytes)
                extract_dir = Path(tmp) / "out"
                extract_dir.mkdir()
                subprocess.run(["tar", "-xzf", str(apk_path), "-C", str(extract_dir)], check=False, stderr=subprocess.DEVNULL)
                candidates = list(extract_dir.rglob("busybox.static")) or list(extract_dir.rglob("busybox"))
                if candidates:
                    dest = out_dir / "libbusybox.so"
                    shutil.copy2(candidates[0], dest)
                    make_executable(dest)
                    print(f"[BusyBox] Saved {dest} ({dest.stat().st_size} bytes)")
                    return True
        except Exception as e:
            print(f"[BusyBox] Mirror failed ({mirror}): {e}")
    return False


def parse_all_termux_packages(text: str) -> dict:
    db = {}
    for block in text.split("\n\n"):
        pkg = filename = None
        deps = []
        for line in block.splitlines():
            if line.startswith("Package: "):
                pkg = line[len("Package: "):].strip()
            elif line.startswith("Filename: "):
                filename = line[len("Filename: "):].strip()
            elif line.startswith("Depends: "):
                raw_deps = line[len("Depends: "):].strip()
                for part in raw_deps.split(","):
                    first_alt = part.split("|")[0].strip()
                    name = first_alt.split()[0].split("(")[0].strip()
                    if name:
                        deps.append(name)
        if pkg and filename:
            db[pkg] = {"filename": filename, "deps": deps}
    return db


def resolve_pkg_tree(db: dict, roots: list) -> list:
    visited = set()
    queue = list(roots)
    order = []
    while queue:
        p = queue.pop(0)
        if p in visited or p not in db:
            continue
        visited.add(p)
        order.append(p)
        for d in db[p]["deps"]:
            if d not in visited and d in db:
                queue.append(d)
    return order


def fetch_termux_proot(termux_arch: str, out_dir: Path) -> bool:
    for mirror in TERMUX_MIRRORS:
        pkg_url = f"{mirror}/dists/stable/main/binary-{termux_arch}/Packages"
        try:
            print(f"[PRoot] Fetching Termux index: {pkg_url}")
            idx_text = download_bytes(pkg_url, timeout=60).decode("utf-8", errors="ignore")
            db = parse_all_termux_packages(idx_text)
            if "proot" not in db:
                continue

            pkg_list = resolve_pkg_tree(db, ["proot", "libtalloc", "libandroid-shmem"])
            print(f"[PRoot] Resolved dependency packages ({termux_arch}): {pkg_list}")

            with tempfile.TemporaryDirectory() as tmp:
                tmp_path = Path(tmp)
                extract_dir = tmp_path / "extracted"
                extract_dir.mkdir()

                for name in pkg_list:
                    deb_url = f"{mirror}/{db[name]['filename']}"
                    print(f"[PRoot] Downloading {name}: {deb_url}")
                    deb_file = tmp_path / f"{name}.deb"
                    deb_file.write_bytes(download_bytes(deb_url, timeout=60))
                    subprocess.run(["dpkg-deb", "-x", str(deb_file), str(extract_dir)], check=True)

                proot_bins = [
                    p for p in extract_dir.rglob("proot")
                    if p.is_file() and not p.is_symlink() and "bin" in str(p) and is_elf(p)
                ]
                if not proot_bins:
                    print("[PRoot] proot binary not found after extraction")
                    continue

                dest_proot = out_dir / "libproot.so"
                shutil.copy2(proot_bins[0], dest_proot)
                make_executable(dest_proot)

                for loader_name, out_name in [("loader", "libproot_loader.so"), ("loader32", "libproot_loader32.so")]:
                    found = [p for p in extract_dir.rglob(loader_name) if p.is_file() and not p.is_symlink() and is_elf(p)]
                    if found:
                        dest = out_dir / out_name
                        shutil.copy2(found[0], dest)
                        make_executable(dest)
                        print(f"[PRoot] Saved {dest} ({dest.stat().st_size} bytes)")

                bundled_libs = {}
                for p in extract_dir.rglob("lib*.so*"):
                    if not p.is_file() or p.is_symlink() or not is_elf(p):
                        continue
                    norm_name = normalize_so_name(p.name)
                    if norm_name in {"libproot.so", "libbusybox.so"} or norm_name in ANDROID_SYSTEM_LIBS:
                        continue
                    dest_lib = out_dir / norm_name
                    shutil.copy2(p, dest_lib)
                    subprocess.run(["patchelf", "--set-soname", norm_name, str(dest_lib)], check=False)
                    subprocess.run(["patchelf", "--remove-rpath", str(dest_lib)], check=False)
                    make_executable(dest_lib)
                    bundled_libs[norm_name] = dest_lib
                    print(f"[PRoot] Bundled dep lib: {dest_lib.name} (from {p.name}, {dest_lib.stat().st_size} bytes)")

                all_elfs = [dest_proot] + list(bundled_libs.values())
                for elf in all_elfs:
                    subprocess.run(["patchelf", "--remove-rpath", str(elf)], check=False)
                    for needed in get_needed_libs(elf):
                        norm = normalize_so_name(needed)
                        if needed != norm and norm in bundled_libs:
                            print(f"[PatchELF] {elf.name}: {needed} -> {norm}")
                            subprocess.run(["patchelf", "--replace-needed", needed, norm, str(elf)], check=True)

                missing = []
                for elf in all_elfs:
                    deps = get_needed_libs(elf)
                    print(f"[Verify] {elf.name} needs: {deps}")
                    for dep in deps:
                        if dep in ANDROID_SYSTEM_LIBS:
                            continue
                        if not (out_dir / dep).exists():
                            missing.append(f"{elf.name} -> {dep}")

                if missing:
                    raise RuntimeError(f"Missing native shared libraries for {termux_arch}: {missing}")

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

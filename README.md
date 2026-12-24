# Azlinx

**Azlinx** is a standalone Android & Android TV (Xiaomi Mi TV) application that brings lightweight Linux desktop environments (Alpine Linux + PRoot + native RFB/VNC engine) to devices with **4GB+ RAM** — including a dedicated **1GB Free RAM Survival Mode** — plus a built-in **Mi TV PC Receiver Mode** over LAN.

## Features
- **4GB+ RAM Hardware Standards Gate:** Real-time RAM inspection with automatic profile classification (`Openbox`, `LXQt`, `XFCE Lite`, `JWM Micro`).
- **1GB Free RAM Survival Mode:** Disables compositing/effects, tunes resolution (`1280x720`), limits malloc arenas, and selects lightweight defaults.
- **Universal APK (Phone + Xiaomi Mi TV):**
  - **Host Mode (Phone):** Runs Alpine Linux + Xvnc locally and optionally broadcasts over LAN via UDP discovery.
  - **TV PC Receiver Mode (Mi TV):** Auto-discovers your phone on Wi-Fi and turns your TV into a full Linux PC display with USB/BT mouse & keyboard or D-Pad virtual cursor.
- **Zero WebView RAM Tax:** Pure Kotlin RFB 3.8 VNC client supporting Raw, CopyRect, and Zlib compression directly on an Android Canvas.
- **Live Debug Console:** Real-time log capture for native binaries, PRoot, Alpine setup, and VNC connections with one-tap copy.

## Build via GitHub Actions
Push this repository to GitHub. The `.github/workflows/build.yml` workflow automatically downloads native `proot`, `libtalloc`, and `busybox-static` binaries for `arm64-v8a` and `armeabi-v7a`, patches library paths, and compiles `Azlinx-Universal-Debug.apk`.

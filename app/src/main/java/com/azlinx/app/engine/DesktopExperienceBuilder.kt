package com.azlinx.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import com.azlinx.app.core.DistroSpec
import com.azlinx.app.core.LogManager
import com.azlinx.app.core.PackageManagerType
import java.io.File
import java.io.FileOutputStream

object DesktopExperienceBuilder {

    fun setupDesktopFiles(rootfs: File, distro: DistroSpec) {
        try {
            val azDir = File(rootfs, "root/.azlinx").apply { mkdirs() }
            val desktopDir = File(rootfs, "root/Desktop").apply { mkdirs() }
            File(rootfs, "root/.config/xfce4/xfconf/xfce-perchannel-xml").mkdirs()
            val gtk3Dir = File(rootfs, "root/.config/gtk-3.0").apply { mkdirs() }

            val wallpaperFile = File(azDir, "wallpaper.png")
            generateWallpaperPng(wallpaperFile, distro.id)

            writeAppStoreScript(File(azDir, "appstore.sh"), distro)
            writeXfceLauncherScript(File(azDir, "launch_xfce.sh"), distro)
            writeDesktopShortcuts(desktopDir, distro)
            writeGtk3Settings(gtk3Dir)

            LogManager.log("OS-UI", "Configured ${distro.name} desktop, wallpaper, icons, and store.")
        } catch (e: Exception) {
            LogManager.log("OS-UI", "Desktop config warning: ${e.message}")
        }
    }

    private data class WallpaperPalette(
        val bg1: String,
        val bg2: String,
        val bg3: String,
        val glowLeft: String,
        val glowRight: String,
        val waveA: String,
        val waveB: String
    )

    private fun generateWallpaperPng(dest: File, distroId: String) {
        val w = 1600
        val h = 900
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val (bg1, bg2, bg3, glowLeft, glowRight, waveA, waveB) = when (distroId) {
            "ubuntu" -> WallpaperPalette(
                "#18091A", "#2C0E26", "#160A18",
                "#66F97316", "#55A855F7", "#38F97316", "#28C026D3"
            )
            "kali" -> WallpaperPalette(
                "#040A14", "#081C34", "#050E1C",
                "#6638BDF8", "#552563EB", "#350EA5E9", "#281D4ED8"
            )
            "arch" -> WallpaperPalette(
                "#0A071A", "#1B1038", "#0E0A22",
                "#66A855F7", "#55EC4899", "#387C3AED", "#2838BDF8"
            )
            else -> WallpaperPalette(
                "#060B14", "#0C192C", "#07131E",
                "#5538BDF8", "#5510B981", "#3310B981", "#2238BDF8"
            )
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(Color.parseColor(bg1), Color.parseColor(bg2), Color.parseColor(bg3)),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val g1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.36f, h * 0.44f, w * 0.45f,
                intArrayOf(Color.parseColor(glowLeft), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(w * 0.36f, h * 0.44f, w * 0.45f, g1)

        val g2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.68f, h * 0.58f, w * 0.42f,
                intArrayOf(Color.parseColor(glowRight), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(w * 0.68f, h * 0.58f, w * 0.42f, g2)

        val wave1 = Path().apply {
            moveTo(0f, h * 0.72f)
            cubicTo(w * 0.28f, h * 0.40f, w * 0.56f, h * 0.88f, w.toFloat(), h * 0.42f)
            lineTo(w.toFloat(), h.toFloat())
            lineTo(0f, h.toFloat())
            close()
        }
        val wave1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, h * 0.4f, w.toFloat(), h.toFloat(),
                Color.parseColor(waveA),
                Color.parseColor(waveB),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(wave1, wave1Paint)

        val wave2 = Path().apply {
            moveTo(0f, h * 0.85f)
            cubicTo(w * 0.35f, h * 0.58f, w * 0.65f, h * 0.96f, w.toFloat(), h * 0.64f)
            lineTo(w.toFloat(), h.toFloat())
            lineTo(0f, h.toFloat())
            close()
        }
        canvas.drawPath(wave2, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2A0B1120")
        })

        // Subtle geometric emblem
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.parseColor("#2CF1F5F9")
        }
        canvas.drawCircle(w * 0.5f, h * 0.46f, 138f, ringPaint)

        FileOutputStream(dest).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 92, fos)
        }
        bmp.recycle()
    }

    private fun writeGtk3Settings(gtk3Dir: File) {
        File(gtk3Dir, "settings.ini").writeText(
            """
            [Settings]
            gtk-application-prefer-dark-theme=1
            gtk-font-name=DejaVu Sans 10
            gtk-cursor-theme-size=24
            """.trimIndent() + "\n"
        )
        // Make XFCE Panel buttons crisp white on dark taskbar
        File(gtk3Dir, "gtk.css").writeText(
            """
            .xfce4-panel, .xfce4-panel label, .xfce4-panel button {
                color: #F8FAFC;
            }
            .xfce4-panel button:hover {
                background-color: rgba(255, 255, 255, 0.12);
            }
            """.trimIndent() + "\n"
        )
    }

    private fun writeDesktopShortcuts(desktopDir: File, distro: DistroSpec) {
        val storeName = "${distro.shortTitle} Store"
        val shortcuts = mapOf(
            "1_Files.desktop" to """
                [Desktop Entry]
                Version=1.0
                Type=Application
                Name=Files
                Comment=File Manager
                Exec=thunar
                Icon=system-file-manager
                Terminal=false
                Categories=System;FileManager;
            """.trimIndent(),
            "2_Terminal.desktop" to """
                [Desktop Entry]
                Version=1.0
                Type=Application
                Name=Terminal
                Comment=Linux Shell
                Exec=xfce4-terminal
                Icon=utilities-terminal
                Terminal=false
                Categories=System;TerminalEmulator;
            """.trimIndent(),
            "3_Editor.desktop" to """
                [Desktop Entry]
                Version=1.0
                Type=Application
                Name=Text Editor
                Comment=Code and Notes
                Exec=mousepad
                Icon=accessories-text-editor
                Terminal=false
                Categories=Utility;TextEditor;
            """.trimIndent(),
            "4_Settings.desktop" to """
                [Desktop Entry]
                Version=1.0
                Type=Application
                Name=Settings
                Comment=System Preferences
                Exec=xfce4-settings-manager
                Icon=preferences-system
                Terminal=false
                Categories=Settings;
            """.trimIndent(),
            "5_AppStore.desktop" to """
                [Desktop Entry]
                Version=1.0
                Type=Application
                Name=$storeName
                Comment=Install Desktop Software
                Exec=xfce4-terminal --title="$storeName" -e "/bin/sh /root/.azlinx/appstore.sh"
                Icon=system-software-install
                Terminal=false
                Categories=System;PackageManager;
            """.trimIndent()
        )

        for ((name, content) in shortcuts) {
            val f = File(desktopDir, name)
            f.writeText(content + "\n")
            f.setExecutable(true, false)
        }
    }

    private fun writeAppStoreScript(scriptFile: File, distro: DistroSpec) {
        val script = when (distro.packageManager) {
            PackageManagerType.APK -> """
                #!/bin/sh
                while true; do
                  clear
                  echo "=========================================="
                  echo "      Azlinx Alpine — Software Store      "
                  echo "=========================================="
                  echo "1) Install Firefox Browser (Web)"
                  echo "2) Install Dev Pack (Python3 + Node.js + Git + Geany)"
                  echo "3) Install LibreOffice (Word / Excel / Slides)"
                  echo "4) Install NetSurf Ultra-Light Browser"
                  echo "5) Update All Packages (apk upgrade)"
                  echo "0) Exit"
                  echo "------------------------------------------"
                  printf "Choose [0-5]: "
                  read choice
                  case "${'$'}choice" in
                    1)
                      apk add --no-cache firefox mesa-dri-gallium || true
                      cat <<'EOF' > /root/Desktop/6_Firefox.desktop
                [Desktop Entry]
                Version=1.0
                Type=Application
                Name=Firefox
                Exec=env MOZ_DISABLE_CONTENT_SANDBOX=1 MOZ_FAKE_NO_SANDBOX=1 firefox --no-remote
                Icon=firefox
                Terminal=false
                EOF
                      chmod +x /root/Desktop/6_Firefox.desktop
                      echo "Done! Firefox added to Desktop."
                      ;;
                    2) apk add --no-cache python3 py3-pip nodejs npm git geany gcc musl-dev || true ;;
                    3) apk add --no-cache libreoffice || true ;;
                    4) apk add --no-cache netsurf || true ;;
                    5) apk update && apk upgrade ;;
                    0) exit 0 ;;
                    *) echo "Invalid choice." ;;
                  esac
                  printf "\nPress Enter to continue..."
                  read _dummy
                done
            """.trimIndent() + "\n"

            PackageManagerType.APT -> if (distro.id == "kali") {
                """
                #!/bin/sh
                export DEBIAN_FRONTEND=noninteractive
                while true; do
                  clear
                  echo "=========================================="
                  echo "       Kali Linux — Tools & Store         "
                  echo "=========================================="
                  echo "1) Install Kali Core Tools (nmap, hydra, sqlmap, gobuster, whois)"
                  echo "2) Install Firefox ESR Browser"
                  echo "3) Install Dev Pack (Python3, pip, Node.js, Git, Geany)"
                  echo "4) Install Kali Top 10 Suite (Large ~1.5GB)"
                  echo "5) Update System (apt update && upgrade)"
                  echo "0) Exit"
                  echo "------------------------------------------"
                  printf "Choose [0-5]: "
                  read choice
                  case "${'$'}choice" in
                    1) apt-get update && apt-get install -y --no-install-recommends nmap hydra sqlmap gobuster whois nikto john || true ;;
                    2)
                      apt-get update && apt-get install -y --no-install-recommends firefox-esr || true
                      cat <<'EOF' > /root/Desktop/6_Firefox.desktop
                [Desktop Entry]
                Version=1.0
                Type=Application
                Name=Firefox ESR
                Exec=env MOZ_DISABLE_CONTENT_SANDBOX=1 MOZ_FAKE_NO_SANDBOX=1 firefox-esr --no-remote
                Icon=firefox-esr
                Terminal=false
                EOF
                      chmod +x /root/Desktop/6_Firefox.desktop
                      echo "Done! Firefox ESR added to Desktop."
                      ;;
                    3) apt-get update && apt-get install -y --no-install-recommends python3 python3-pip nodejs npm git geany build-essential || true ;;
                    4) apt-get update && apt-get install -y kali-tools-top10 || true ;;
                    5) apt-get update && apt-get upgrade -y || true ;;
                    0) exit 0 ;;
                    *) echo "Invalid choice." ;;
                  esac
                  printf "\nPress Enter to continue..."
                  read _dummy
                done
                """.trimIndent() + "\n"
            } else {
                """
                #!/bin/sh
                export DEBIAN_FRONTEND=noninteractive
                while true; do
                  clear
                  echo "=========================================="
                  echo "     Ubuntu 24.04 LTS — Software Store    "
                  echo "=========================================="
                  echo "1) Install Firefox / Falkon Web Browser"
                  echo "2) Install Dev Pack (Python3, pip, Node.js, Git, Geany, GCC)"
                  echo "3) Install LibreOffice (Word / Excel / Slides)"
                  echo "4) Install GIMP Image Editor"
                  echo "5) Update System (apt update && upgrade)"
                  echo "0) Exit"
                  echo "------------------------------------------"
                  printf "Choose [0-5]: "
                  read choice
                  case "${'$'}choice" in
                    1)
                      apt-get update && apt-get install -y --no-install-recommends falkon || apt-get install -y --no-install-recommends epiphany-browser || true
                      echo "Done! Browser installed (open from Start Menu -> Internet)."
                      ;;
                    2) apt-get update && apt-get install -y --no-install-recommends python3 python3-pip nodejs npm git geany build-essential || true ;;
                    3) apt-get update && apt-get install -y --no-install-recommends libreoffice || true ;;
                    4) apt-get update && apt-get install -y --no-install-recommends gimp || true ;;
                    5) apt-get update && apt-get upgrade -y || true ;;
                    0) exit 0 ;;
                    *) echo "Invalid choice." ;;
                  esac
                  printf "\nPress Enter to continue..."
                  read _dummy
                done
                """.trimIndent() + "\n"
            }

            PackageManagerType.PACMAN -> """
                #!/bin/sh
                while true; do
                  clear
                  echo "=========================================="
                  echo "  Arch / EndeavourOS — Software Store     "
                  echo "=========================================="
                  echo "1) Install Firefox Browser (Full Desktop)"
                  echo "2) Install Dev Pack (Python, Node.js, npm, Git, Geany, GCC)"
                  echo "3) Install LibreOffice Fresh"
                  echo "4) Install GIMP + VLC Media Player"
                  echo "5) Full Rolling Update (pacman -Syu)"
                  echo "0) Exit"
                  echo "------------------------------------------"
                  printf "Choose [0-5]: "
                  read choice
                  case "${'$'}choice" in
                    1)
                      pacman -Sy --noconfirm firefox || true
                      cat <<'EOF' > /root/Desktop/6_Firefox.desktop
                [Desktop Entry]
                Version=1.0
                Type=Application
                Name=Firefox
                Exec=env MOZ_DISABLE_CONTENT_SANDBOX=1 MOZ_FAKE_NO_SANDBOX=1 firefox --no-remote
                Icon=firefox
                Terminal=false
                EOF
                      chmod +x /root/Desktop/6_Firefox.desktop
                      echo "Done! Firefox added to Desktop."
                      ;;
                    2) pacman -Sy --noconfirm python python-pip nodejs npm git geany gcc make || true ;;
                    3) pacman -Sy --noconfirm libreoffice-fresh || true ;;
                    4) pacman -Sy --noconfirm gimp vlc || true ;;
                    5) pacman -Syu --noconfirm || true ;;
                    0) exit 0 ;;
                    *) echo "Invalid choice." ;;
                  esac
                  printf "\nPress Enter to continue..."
                  read _dummy
                done
            """.trimIndent() + "\n"
        }

        scriptFile.writeText(script)
        scriptFile.setExecutable(true, false)
    }

    private fun writeXfceLauncherScript(scriptFile: File, distro: DistroSpec) {
        val menuLabel = " ${distro.shortTitle}"
        val script = """
            #!/bin/sh
            export TZ="AST-3"
            export XDG_CONFIG_HOME=/root/.config
            export XDG_DATA_HOME=/root/.local/share
            export XDG_CACHE_HOME=/root/.cache
            export XDG_RUNTIME_DIR=/tmp/runtime-root
            export XDG_DATA_DIRS=/usr/local/share:/usr/share
            export XDG_CONFIG_DIRS=/etc/xdg
            export GTK_OVERLAY_SCROLLING=0
            export MOZ_DISABLE_CONTENT_SANDBOX=1
            export MOZ_FAKE_NO_SANDBOX=1

            mkdir -p "${'$'}XDG_RUNTIME_DIR" /root/.config/xfce4/xfconf/xfce-perchannel-xml /root/Desktop
            chmod 700 "${'$'}XDG_RUNTIME_DIR" 2>/dev/null || true

            GTK_THEME="Adwaita-dark"
            WM_THEME="Default"
            if [ -d /usr/share/themes/Arc-Dark ]; then
              GTK_THEME="Arc-Dark"
              WM_THEME="Arc-Dark"
            elif [ -d /usr/share/themes/Adwaita-dark ]; then
              GTK_THEME="Adwaita-dark"
            fi

            ICON_THEME="Tango"
            if [ -d /usr/share/icons/Tango ]; then
              ICON_THEME="Tango"
            elif [ -d /usr/share/icons/Adwaita ]; then
              ICON_THEME="Adwaita"
            fi

            MENU_PLUGIN="applicationsmenu"
            if find /usr/lib /usr/lib64 -name "*whiskermenu*" 2>/dev/null | grep -q whiskermenu; then
              MENU_PLUGIN="whiskermenu"
            fi

            XML_DIR="/root/.config/xfce4/xfconf/xfce-perchannel-xml"

            cat <<EOF > "${'$'}XML_DIR/xsettings.xml"
            <?xml version="1.0" encoding="UTF-8"?>
            <channel name="xsettings" version="1.0">
              <property name="Net" type="empty">
                <property name="ThemeName" type="string" value="${'$'}GTK_THEME"/>
                <property name="IconThemeName" type="string" value="${'$'}ICON_THEME"/>
              </property>
              <property name="Gtk" type="empty">
                <property name="FontName" type="string" value="DejaVu Sans 10"/>
                <property name="CursorThemeSize" type="int" value="24"/>
                <property name="DecorationLayout" type="string" value="menu:minimize,maximize,close"/>
              </property>
              <property name="Xft" type="empty">
                <property name="DPI" type="int" value="104"/>
                <property name="Antialias" type="int" value="1"/>
                <property name="Hinting" type="int" value="1"/>
                <property name="HintStyle" type="string" value="hintslight"/>
              </property>
            </channel>
            EOF

            cat <<EOF > "${'$'}XML_DIR/xfwm4.xml"
            <?xml version="1.0" encoding="UTF-8"?>
            <channel name="xfwm4" version="1.0">
              <property name="general" type="empty">
                <property name="theme" type="string" value="${'$'}WM_THEME"/>
                <property name="title_font" type="string" value="DejaVu Sans Bold 10"/>
                <property name="use_compositing" type="bool" value="false"/>
                <property name="button_layout" type="string" value="O|HMC"/>
                <property name="snap_to_border" type="bool" value="true"/>
                <property name="snap_to_windows" type="bool" value="true"/>
                <property name="workspace_count" type="int" value="2"/>
              </property>
            </channel>
            EOF

            cat <<EOF > "${'$'}XML_DIR/xfce4-panel.xml"
            <?xml version="1.0" encoding="UTF-8"?>
            <channel name="xfce4-panel" version="1.0">
              <property name="configver" type="int" value="2"/>
              <property name="panels" type="array">
                <value type="int" value="1"/>
                <property name="dark-mode" type="bool" value="true"/>
                <property name="panel-1" type="empty">
                  <property name="position" type="string" value="p=8;x=640;y=700"/>
                  <property name="length" type="double" value="100"/>
                  <property name="position-locked" type="bool" value="true"/>
                  <property name="size" type="uint" value="42"/>
                  <property name="icon-size" type="uint" value="24"/>
                  <property name="background-style" type="uint" value="1"/>
                  <property name="background-rgba" type="array">
                    <value type="double" value="0.06"/>
                    <value type="double" value="0.09"/>
                    <value type="double" value="0.15"/>
                    <value type="double" value="0.96"/>
                  </property>
                  <property name="plugin-ids" type="array">
                    <value type="int" value="1"/>
                    <value type="int" value="2"/>
                    <value type="int" value="3"/>
                    <value type="int" value="4"/>
                    <value type="int" value="5"/>
                  </property>
                </property>
              </property>
              <property name="plugins" type="empty">
                <property name="plugin-1" type="string" value="${'$'}MENU_PLUGIN">
                  <property name="button-title" type="string" value="$menuLabel"/>
                  <property name="show-button-title" type="bool" value="true"/>
                  <property name="button-icon" type="string" value="start-here"/>
                </property>
                <property name="plugin-2" type="string" value="tasklist">
                  <property name="grouping" type="uint" value="1"/>
                  <property name="show-labels" type="bool" value="true"/>
                  <property name="flat-buttons" type="bool" value="true"/>
                </property>
                <property name="plugin-3" type="string" value="separator">
                  <property name="expand" type="bool" value="true"/>
                  <property name="style" type="uint" value="0"/>
                </property>
                <property name="plugin-4" type="string" value="pager"/>
                <property name="plugin-5" type="string" value="clock">
                  <property name="digital-layout" type="uint" value="3"/>
                  <property name="digital-time-format" type="string" value="%H:%M"/>
                </property>
              </property>
            </channel>
            EOF

            cat <<EOF > "${'$'}XML_DIR/xfce4-desktop.xml"
            <?xml version="1.0" encoding="UTF-8"?>
            <channel name="xfce4-desktop" version="1.0">
              <property name="desktop-icons" type="empty">
                <property name="style" type="int" value="2"/>
                <property name="icon-size" type="uint" value="44"/>
                <property name="file-icons" type="empty">
                  <property name="show-home" type="bool" value="true"/>
                  <property name="show-filesystem" type="bool" value="false"/>
                  <property name="show-trash" type="bool" value="true"/>
                  <property name="show-removable" type="bool" value="false"/>
                </property>
              </property>
              <property name="backdrop" type="empty">
                <property name="screen0" type="empty">
                  <property name="monitorVNC-0" type="empty">
                    <property name="workspace0" type="empty">
                      <property name="image-style" type="int" value="5"/>
                      <property name="last-image" type="string" value="/root/.azlinx/wallpaper.png"/>
                    </property>
                  </property>
                  <property name="monitor0" type="empty">
                    <property name="workspace0" type="empty">
                      <property name="image-style" type="int" value="5"/>
                      <property name="last-image" type="string" value="/root/.azlinx/wallpaper.png"/>
                    </property>
                  </property>
                </property>
              </property>
            </channel>
            EOF

            exec dbus-run-session -- /bin/sh -c '
              # Auto-trust Desktop shortcuts so XFCE opens them without Untrusted prompt
              if command -v gio >/dev/null 2>&1 && command -v sha256sum >/dev/null 2>&1; then
                for f in /root/Desktop/*.desktop; do
                  [ -f "${'$'}f" ] || continue
                  chmod +x "${'$'}f" 2>/dev/null || true
                  SUM=${'$'}(sha256sum "${'$'}f" | cut -d" " -f1)
                  gio set -t string "${'$'}f" metadata::xfce-exe-checksum "${'$'}SUM" 2>/dev/null || true
                done
              fi
              xfsettingsd --daemon 2>/dev/null || xfsettingsd &
              xfwm4 --compositor=off --replace &
              sleep 1
              xfdesktop &
              xfce4-panel --disable-wm-check &
              sleep 2
              for prop in ${'$'}(xfconf-query -c xfce4-desktop -l 2>/dev/null | grep "last-image"); do
                xfconf-query -c xfce4-desktop -p "${'$'}prop" -s /root/.azlinx/wallpaper.png 2>/dev/null || true
              done
              for prop in ${'$'}(xfconf-query -c xfce4-desktop -l 2>/dev/null | grep "image-style"); do
                xfconf-query -c xfce4-desktop -p "${'$'}prop" -s 5 2>/dev/null || true
              done
              wait
            '
        """.trimIndent() + "\n"
        scriptFile.writeText(script)
        scriptFile.setExecutable(true, false)
    }
}

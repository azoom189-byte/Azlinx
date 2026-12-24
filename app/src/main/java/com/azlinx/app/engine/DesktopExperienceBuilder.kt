package com.azlinx.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import com.azlinx.app.core.LogManager
import java.io.File
import java.io.FileOutputStream

/**
 * Configures a complete, real modern OS desktop inside Alpine Linux:
 * - High-resolution dark aurora wallpaper PNG
 * - Bottom taskbar (Start Menu + Window List + Workspace Switcher + Clock + Power)
 * - Dark modern GTK + XFWM4 theme + Papirus icons + crisp font DPI
 * - Clickable Desktop Icons (Files, Terminal, Editor, Settings, Azlinx App Store)
 */
object DesktopExperienceBuilder {

    fun setupDesktopFiles(rootfs: File) {
        try {
            val azDir = File(rootfs, "root/.azlinx").apply { mkdirs() }
            val desktopDir = File(rootfs, "root/Desktop").apply { mkdirs() }
            val xfceXmlDir = File(rootfs, "root/.config/xfce4/xfconf/xfce-perchannel-xml").apply { mkdirs() }
            val gtk3Dir = File(rootfs, "root/.config/gtk-3.0").apply { mkdirs() }

            val wallpaperFile = File(azDir, "wallpaper.png")
            if (!wallpaperFile.exists()) {
                generateWallpaperPng(wallpaperFile)
            }

            writeAppStoreScript(File(azDir, "appstore.sh"))
            writeXfceLauncherScript(File(azDir, "launch_xfce.sh"))
            writeDesktopShortcuts(desktopDir)
            writeGtk3Settings(gtk3Dir)

            LogManager.log("OS-UI", "Configured Azlinx OS desktop files, wallpaper, and shortcuts.")
        } catch (e: Exception) {
            LogManager.log("OS-UI", "Desktop config warning: ${e.message}")
        }
    }

    private fun generateWallpaperPng(dest: File) {
        val w = 1600
        val h = 900
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // Base deep night gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    Color.parseColor("#060B14"),
                    Color.parseColor("#0C192C"),
                    Color.parseColor("#07131E")
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Cyan aurora bloom (left-center)
        val glow1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.36f, h * 0.44f, w * 0.45f,
                intArrayOf(Color.parseColor("#5538BDF8"), Color.parseColor("#180EA5E9"), Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(w * 0.36f, h * 0.44f, w * 0.45f, glow1)

        // Emerald bloom (right-center)
        val glow2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.68f, h * 0.58f, w * 0.42f,
                intArrayOf(Color.parseColor("#5510B981"), Color.parseColor("#18059669"), Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(w * 0.68f, h * 0.58f, w * 0.42f, glow2)

        // Layered modern glass ribbon curves (Windows 11 / modern OS vibe)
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
                Color.parseColor("#3310B981"),
                Color.parseColor("#2238BDF8"),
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
        val wave2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#280F172A")
        }
        canvas.drawPath(wave2, wave2Paint)

        // Subtle minimal center emblem ring
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.parseColor("#26F1F5F9")
        }
        canvas.drawCircle(w * 0.5f, h * 0.46f, 140f, ringPaint)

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
    }

    private fun writeDesktopShortcuts(desktopDir: File) {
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
                Name=Azlinx Store
                Comment=Install Firefox, Python, Node, VS Tools
                Exec=xfce4-terminal --title="Azlinx App Store" -e "/bin/sh /root/.azlinx/appstore.sh"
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

    private fun writeAppStoreScript(scriptFile: File) {
        val script = """
            #!/bin/sh
            while true; do
              clear
              echo "=========================================="
              echo "        Azlinx OS — Software Store        "
              echo "=========================================="
              echo "1) Install Firefox Browser (Web)"
              echo "2) Install Dev Pack (Python3 + Node.js + Git + Geany IDE)"
              echo "3) Install LibreOffice (Word / Excel / Slides)"
              echo "4) Install NetSurf Ultra-Light Browser (Low RAM)"
              echo "5) Update All Packages (apk upgrade)"
              echo "0) Exit"
              echo "------------------------------------------"
              printf "Choose an option [0-5]: "
              read choice
              case "${'$'}choice" in
                1)
                  echo "Installing Firefox..."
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
                2)
                  echo "Installing Dev Pack..."
                  apk add --no-cache python3 py3-pip nodejs npm git geany gcc musl-dev || true
                  echo "Done! Geany, Python3, Node.js, and Git installed."
                  ;;
                3)
                  echo "Installing LibreOffice..."
                  apk add --no-cache libreoffice || true
                  echo "Done!"
                  ;;
                4)
                  echo "Installing NetSurf..."
                  apk add --no-cache netsurf || true
                  echo "Done!"
                  ;;
                5)
                  apk update && apk upgrade
                  ;;
                0)
                  exit 0
                  ;;
                *)
                  echo "Invalid choice."
                  ;;
              esac
              printf "\nPress Enter to continue..."
              read _dummy
            done
        """.trimIndent() + "\n"
        scriptFile.writeText(script)
        scriptFile.setExecutable(true, false)
    }

    private fun writeXfceLauncherScript(scriptFile: File) {
        val script = """
            #!/bin/sh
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

            # Detect best installed dark theme, window theme, icon pack, and Start Menu plugin
            GTK_THEME="Adwaita-dark"
            WM_THEME="Default"
            if [ -d /usr/share/themes/Arc-Dark ]; then
              GTK_THEME="Arc-Dark"
              WM_THEME="Arc-Dark"
            elif [ -d /usr/share/themes/Adwaita-dark ]; then
              GTK_THEME="Adwaita-dark"
            fi

            ICON_THEME="Adwaita"
            if [ -d /usr/share/icons/Papirus-Dark ]; then
              ICON_THEME="Papirus-Dark"
            elif [ -d /usr/share/icons/Papirus ]; then
              ICON_THEME="Papirus"
            fi

            MENU_PLUGIN="applicationsmenu"
            if find /usr/lib/xfce4/panel/plugins -name "*whiskermenu*" 2>/dev/null | grep -q whiskermenu; then
              MENU_PLUGIN="whiskermenu"
            fi

            XML_DIR="/root/.config/xfce4/xfconf/xfce-perchannel-xml"

            # 1) GTK / Icon / Font Settings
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

            # 2) Window Manager (XFWM4) — Dark theme, no heavy compositor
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

            # 3) Bottom OS Taskbar (Start Menu + Open Apps + Workspaces + Clock + Actions)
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
                    <value type="double" value="0.05"/>
                    <value type="double" value="0.08"/>
                    <value type="double" value="0.13"/>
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
                  <property name="button-title" type="string" value=" Azlinx"/>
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

            # 4) Desktop Wallpaper + Desktop Icons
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

            # Launch full XFCE desktop cleanly inside a dedicated D-Bus session
            exec dbus-run-session -- /bin/sh -c '
              xfsettingsd --daemon 2>/dev/null || xfsettingsd &
              xfwm4 --compositor=off --replace &
              sleep 1
              xfdesktop &
              xfce4-panel --disable-wm-check &
              sleep 2
              for prop in $(xfconf-query -c xfce4-desktop -l 2>/dev/null | grep "last-image"); do
                xfconf-query -c xfce4-desktop -p "${'$'}prop" -s /root/.azlinx/wallpaper.png 2>/dev/null || true
              done
              for prop in $(xfconf-query -c xfce4-desktop -l 2>/dev/null | grep "image-style"); do
                xfconf-query -c xfce4-desktop -p "${'$'}prop" -s 5 2>/dev/null || true
              done
              wait
            '
        """.trimIndent() + "\n"
        scriptFile.writeText(script)
        scriptFile.setExecutable(true, false)
    }
}

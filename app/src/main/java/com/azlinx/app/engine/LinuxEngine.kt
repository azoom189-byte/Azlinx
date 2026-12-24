package com.azlinx.app.engine

import android.content.Context
import android.os.Build
import android.system.Os
import com.azlinx.app.core.DesktopProfile
import com.azlinx.app.core.DistroCatalog
import com.azlinx.app.core.DistroSpec
import com.azlinx.app.core.LogManager
import com.azlinx.app.core.PackageManagerType
import com.azlinx.app.core.TarGzExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL

object LinuxEngine {
    const val VNC_PORT = 5901
    private const val ALPINE_BRANCH = "v3.20"

    @Volatile
    private var desktopProcess: Process? = null

    @Volatile
    var isRunning: Boolean = false
        private set

    @Volatile
    var activeDistroId: String? = null
        private set

    fun getRootfsDir(context: Context, distro: DistroSpec): File =
        File(context.filesDir, distro.rootfsFolder)

    fun getTmpDir(context: Context): File =
        File(context.filesDir, "proot_tmp").apply { mkdirs() }

    private fun pathExistsEvenIfDanglingSymlink(file: File): Boolean {
        return try {
            Os.lstat(file.absolutePath)
            true
        } catch (_: Exception) {
            file.exists()
        }
    }

    fun isRootfsInstalled(context: Context, distro: DistroSpec): Boolean {
        val rootfs = getRootfsDir(context, distro)
        if (!rootfs.exists()) return false
        val hasShell = pathExistsEvenIfDanglingSymlink(File(rootfs, "bin/sh")) ||
            File(rootfs, "usr/bin/sh").exists() ||
            File(rootfs, "usr/bin/bash").exists()
        val hasMarkers = distro.releaseCheckFiles.all { rel ->
            pathExistsEvenIfDanglingSymlink(File(rootfs, rel))
        }
        return hasShell && hasMarkers
    }

    fun isProfileInstalled(context: Context, distro: DistroSpec, profileId: String): Boolean {
        return File(getRootfsDir(context, distro), "root/.azlinx/installed_${profileId}_v2").exists()
    }

    fun resetRootfs(context: Context, distro: DistroSpec) {
        if (activeDistroId == distro.id || isRunning) {
            stopDesktop()
        }
        val rootfs = getRootfsDir(context, distro)
        if (rootfs.exists()) {
            rootfs.deleteRecursively()
        }
        LogManager.log("ENGINE", "Wiped ${distro.name} (${distro.rootfsFolder}) cleanly.")
    }

    private fun isArm64(): Boolean {
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        return abi.contains("arm64")
    }

    suspend fun ensureRootfsInstalled(
        context: Context,
        distro: DistroSpec,
        onStatus: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val rootfs = getRootfsDir(context, distro)
        if (isRootfsInstalled(context, distro)) {
            configureBaseRootfs(rootfs, distro)
            if (distro.id == "alpine") {
                try { Os.chmod(File(rootfs, "bin/busybox").absolutePath, 0x1ED) } catch (_: Exception) {}
            }
            LogManager.log("ENGINE", "${distro.name} rootfs already installed.")
            return@withContext true
        }

        val urls = if (isArm64()) distro.arm64Urls else distro.armv7Urls
        var cacheFile: File? = null
        var downloaded = false

        for (urlStr in urls) {
            val fileName = urlStr.substringAfterLast("/").ifBlank { "${distro.id}_rootfs.tar.gz" }
            val destCache = File(context.cacheDir, fileName)
            try {
                onStatus("جاري تحميل ${distro.name} (${distro.downloadSizeLabel})...")
                LogManager.log("DOWNLOAD", "GET $urlStr")
                val conn = openFollowingRedirects(urlStr)
                if (conn.responseCode == 200) {
                    val contentLen = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        FileOutputStream(destCache).use { output ->
                            val buf = ByteArray(32768)
                            var total = 0L
                            var lastReport = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                total += n
                                val now = System.currentTimeMillis()
                                if (now - lastReport > 700L) {
                                    lastReport = now
                                    val mb = total / (1024.0 * 1024.0)
                                    val pctStr = if (contentLen > 0) {
                                        val totalMb = contentLen / (1024.0 * 1024.0)
                                        String.format("%.1f / %.1f MB", mb, totalMb)
                                    } else {
                                        String.format("%.1f MB", mb)
                                    }
                                    onStatus("تحميل ${distro.shortTitle}: $pctStr")
                                }
                            }
                            LogManager.log("DOWNLOAD", "Downloaded ${total / 1024} KB ($fileName)")
                        }
                    }
                    cacheFile = destCache
                    downloaded = true
                    break
                } else {
                    LogManager.log("DOWNLOAD", "HTTP ${conn.responseCode} from $urlStr")
                    destCache.delete()
                }
            } catch (e: Exception) {
                LogManager.log("DOWNLOAD", "Mirror failed ($urlStr): ${e.message}")
                destCache.delete()
            }
        }

        val archive = cacheFile
        if (!downloaded || archive == null || !archive.exists()) {
            onStatus("فشل تحميل ${distro.name} — تحقق من الإنترنت وحاول مجدداً")
            return@withContext false
        }

        try {
            if (rootfs.exists()) rootfs.deleteRecursively()
            rootfs.mkdirs()
            onStatus("جاري فك ضغط نظام ${distro.name} (قد يستغرق دقيقة للأنظمة الكبيرة)...")
            LogManager.log("ENGINE", "Extracting ${archive.name} to ${rootfs.absolutePath}")
            val stats = TarGzExtractor.extractArchive(archive, rootfs) { entries ->
                onStatus("فك ضغط ${distro.shortTitle}: $entries ملف...")
            }
            archive.delete()
            LogManager.log(
                "ENGINE",
                "Extracted ${distro.id}: files=${stats.files}, dirs=${stats.dirs}, symlinks=${stats.symlinks}"
            )

            if (distro.id == "alpine") {
                val shFile = File(rootfs, "bin/sh")
                if (!pathExistsEvenIfDanglingSymlink(shFile)) {
                    try { Os.symlink("/bin/busybox", shFile.absolutePath) } catch (_: Exception) {}
                }
            }

            configureBaseRootfs(rootfs, distro)
            val ok = isRootfsInstalled(context, distro)
            LogManager.log("ENGINE", "Rootfs verify (${distro.id}) => $ok")
            if (!ok) {
                onStatus("فشل التحقق من ملفات ${distro.name} — راجع السجل الحي")
            }
            return@withContext ok
        } catch (e: Exception) {
            archive.delete()
            LogManager.log("ENGINE", "Extraction error (${distro.id}): ${e.message}")
            onStatus("خطأ أثناء فك ضغط ${distro.shortTitle}: ${e.message}")
            return@withContext false
        }
    }

    private fun openFollowingRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0 until 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 25000
                readTimeout = 90000
                setRequestProperty("User-Agent", "Azlinx/1.2")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location") ?: return conn
                currentUrl = URL(URL(currentUrl), loc).toString()
                conn.disconnect()
            } else {
                return conn
            }
        }
        return (URL(currentUrl).openConnection() as HttpURLConnection)
    }

    private fun writeFileReplacingSymlink(file: File, content: String) {
        file.parentFile?.mkdirs()
        try { Os.remove(file.absolutePath) } catch (_: Exception) { if (file.exists()) file.delete() }
        file.writeText(content)
    }

    private fun configureBaseRootfs(rootfs: File, distro: DistroSpec) {
        File(rootfs, "etc").mkdirs()
        File(rootfs, "tmp").mkdirs()
        File(rootfs, "root/.azlinx").mkdirs()
        File(rootfs, "root/.config/tint2").mkdirs()

        // Always replace resolv.conf safely (Arch/Ubuntu sometimes ship a dangling systemd symlink)
        writeFileReplacingSymlink(
            File(rootfs, "etc/resolv.conf"),
            "nameserver 1.1.1.1\nnameserver 8.8.8.8\n"
        )
        writeFileReplacingSymlink(
            File(rootfs, "etc/hosts"),
            "127.0.0.1 localhost azlinx\n::1 localhost\n"
        )

        when (distro.packageManager) {
            PackageManagerType.APK -> {
                File(rootfs, "etc/apk").mkdirs()
                writeFileReplacingSymlink(
                    File(rootfs, "etc/apk/repositories"),
                    "http://dl-cdn.alpinelinux.org/alpine/$ALPINE_BRANCH/main\n" +
                        "http://dl-cdn.alpinelinux.org/alpine/$ALPINE_BRANCH/community\n"
                )
            }

            PackageManagerType.APT -> {
                // Disable APT _apt sandbox user under PRoot
                File(rootfs, "etc/apt/apt.conf.d").mkdirs()
                writeFileReplacingSymlink(
                    File(rootfs, "etc/apt/apt.conf.d/99proot"),
                    "APT::Sandbox::User \"root\";\n" +
                        "Acquire::Retries \"3\";\n" +
                        "Dpkg::Options { \"--force-confdef\"; \"--force-confold\"; };\n"
                )
                // Prevent systemd/daemon start failures during apt-get install in PRoot
                val policyRc = File(rootfs, "usr/sbin/policy-rc.d")
                writeFileReplacingSymlink(policyRc, "#!/bin/sh\nexit 101\n")
                policyRc.setExecutable(true, false)

                if (distro.id == "ubuntu") {
                    File(rootfs, "etc/apt/sources.list.d").mkdirs()
                    writeFileReplacingSymlink(
                        File(rootfs, "etc/apt/sources.list.d/azlinx-ubuntu.list"),
                        "deb http://ports.ubuntu.com/ubuntu-ports noble main restricted universe multiverse\n" +
                            "deb http://ports.ubuntu.com/ubuntu-ports noble-updates main restricted universe multiverse\n" +
                            "deb http://ports.ubuntu.com/ubuntu-ports noble-security main restricted universe multiverse\n"
                    )
                } else if (distro.id == "kali") {
                    writeFileReplacingSymlink(
                        File(rootfs, "etc/apt/sources.list"),
                        "deb http://http.kali.org/kali kali-rolling main contrib non-free non-free-firmware\n"
                    )
                }
            }

            PackageManagerType.PACMAN -> {
                val mirrorlist = File(rootfs, "etc/pacman.d/mirrorlist")
                writeFileReplacingSymlink(
                    mirrorlist,
                    "Server = http://mirror.archlinuxarm.org/\$arch/\$repo\n"
                )
                val pacmanConf = File(rootfs, "etc/pacman.conf")
                if (pacmanConf.exists()) {
                    var txt = pacmanConf.readText()
                    txt = txt.replace(Regex("(?m)^CheckSpace"), "#CheckSpace")
                    txt = txt.replace(Regex("(?m)^#?DisableSandbox"), "DisableSandbox")
                    if (!txt.contains("DisableSandbox")) {
                        txt = txt.replace("[options]", "[options]\nDisableSandbox")
                    }
                    // Prevent GPG entropy/ipc hang under Android PRoot
                    txt = txt.replace(Regex("(?m)^SigLevel\\s*=.*"), "SigLevel = Never")
                    txt = txt.replace(Regex("(?m)^LocalFileSigLevel\\s*=.*"), "LocalFileSigLevel = Optional")
                    pacmanConf.writeText(txt)
                }
            }
        }

        val tint2Conf = """
            rounded = 0
            border_width = 0
            background_color = #0D141D 95
            panel_items = LTSC
            panel_size = 100% 34
            panel_position = bottom center horizontal
            panel_layer = top
            taskbar_mode = single_desktop
            taskbar_padding = 4 2 4
            task_text = 1
            task_icon = 1
            task_centered = 1
            task_font = DejaVu Sans 9
            task_font_color = #F1F5F9 100
            time1_format = %H:%M
            time1_font = DejaVu Sans Bold 10
            clock_font_color = #10B981 100
            clock_padding = 8 0
        """.trimIndent() + "\n"

        File(rootfs, "root/.config/tint2/tint2rc").writeText(tint2Conf)
    }

    private fun buildProotProcess(
        context: Context,
        distro: DistroSpec,
        shellCmd: String
    ): ProcessBuilder {
        val libDir = File(context.applicationInfo.nativeLibraryDir)
        val prootBin = File(libDir, "libproot.so")
        val loaderBin = File(libDir, "libproot_loader.so")
        val loader32Bin = File(libDir, "libproot_loader32.so")
        val rootfs = getRootfsDir(context, distro)
        val tmpDir = getTmpDir(context)

        if (!prootBin.exists()) {
            throw IllegalStateException(
                "لم يتم العثور على libproot.so داخل ${libDir.absolutePath}."
            )
        }

        val cmd = mutableListOf(
            prootBin.absolutePath,
            "--kill-on-exit",
            "-0",
            "--link2symlink",
            "-r", rootfs.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "${rootfs.absolutePath}/tmp:/dev/shm",
            "-w", "/root",
            "/usr/bin/env", "-i",
            "HOME=/root",
            "USER=root",
            "TERM=xterm-256color",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "LANG=C.UTF-8",
            "TZ=AST-3",
            "DISPLAY=:1",
            "MALLOC_ARENA_MAX=2",
            "/bin/sh", "-c", shellCmd
        )

        val pb = ProcessBuilder(cmd)
        pb.redirectErrorStream(true)
        val env = pb.environment()
        env["LD_LIBRARY_PATH"] = libDir.absolutePath
        env["PROOT_TMP_DIR"] = tmpDir.absolutePath
        env["PROOT_NO_SECCOMP"] = "1"
        if (loaderBin.exists()) env["PROOT_LOADER"] = loaderBin.absolutePath
        if (loader32Bin.exists()) env["PROOT_LOADER_32"] = loader32Bin.absolutePath
        return pb
    }

    suspend fun ensureProfileInstalled(
        context: Context,
        distro: DistroSpec,
        profile: DesktopProfile,
        onStatus: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (isProfileInstalled(context, distro, profile.id)) {
            LogManager.log("ENGINE", "${distro.id}/${profile.id} already installed.")
            return@withContext true
        }

        val rootfs = getRootfsDir(context, distro)
        File(rootfs, "usr/share/icons").listFiles()
            ?.filter { it.name.contains("Papirus", ignoreCase = true) }
            ?.forEach { it.deleteRecursively() }

        onStatus("جاري تثبيت حزم ${distro.shortTitle} (${profile.title}) — أول مرة فقط...")

        val installScript = when (distro.packageManager) {
            PackageManagerType.APK -> """
                set -e
                chmod 1777 /tmp 2>/dev/null || true
                apk del --no-scripts papirus-icon-theme 2>/dev/null || true
                apk update
                VALID_PKGS="tigervnc xauth xkbcomp xkeyboard-config dbus dbus-x11 font-dejavu xsetroot"
                for pkg in ${profile.apkPackages}; do
                    if apk search -e "${'$'}pkg" 2>/dev/null | grep -q .; then
                        VALID_PKGS="${'$'}VALID_PKGS ${'$'}pkg"
                    else
                        echo "WARN: optional pkg ${'$'}pkg skipped"
                    fi
                done
                echo "Batch installing: ${'$'}VALID_PKGS"
                apk add ${'$'}VALID_PKGS
                rm -rf /var/cache/apk/* 2>/dev/null || true
                mkdir -p /root/.azlinx
                touch /root/.azlinx/installed_${profile.id}_v2
                echo "AZLINX_INSTALL_DONE"
            """.trimIndent()

            PackageManagerType.APT -> """
                set -e
                export DEBIAN_FRONTEND=noninteractive
                chmod 1777 /tmp 2>/dev/null || true
                apt-get update
                apt-get install -y --no-install-recommends tigervnc-standalone-server xauth x11-xserver-utils dbus-x11 ca-certificates ${profile.apkPackages}
                apt-get clean
                rm -rf /var/lib/apt/lists/* 2>/dev/null || true
                mkdir -p /root/.azlinx
                touch /root/.azlinx/installed_${profile.id}_v2
                echo "AZLINX_INSTALL_DONE"
            """.trimIndent()

            PackageManagerType.PACMAN -> """
                set -e
                chmod 1777 /tmp 2>/dev/null || true
                pacman -Syy --noconfirm
                pacman -S --noconfirm --needed tigervnc xorg-xauth xorg-xkbcomp xkeyboard-config xorg-xsetroot dbus ${profile.apkPackages}
                rm -rf /var/cache/pacman/pkg/* 2>/dev/null || true
                mkdir -p /root/.azlinx
                touch /root/.azlinx/installed_${profile.id}_v2
                echo "AZLINX_INSTALL_DONE"
            """.trimIndent()
        }

        try {
            LogManager.log("PKG", "Installing ${distro.id}/${profile.id}: ${profile.apkPackages}")
            val proc = buildProotProcess(context, distro, installScript).start()
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val text = line ?: continue
                    LogManager.log(distro.shortTitle.uppercase(), text)
                    if (
                        text.contains("Installing ") ||
                        text.contains("Unpacking ") ||
                        text.contains("Setting up ") ||
                        text.contains("Get:") ||
                        text.contains("downloading ") ||
                        text.contains("installing ")
                    ) {
                        onStatus("تثبيت ${distro.shortTitle}: ${text.take(44)}")
                    }
                }
            }
            val code = proc.waitFor()
            LogManager.log("PKG", "Installation (${distro.id}) exited with code $code")
            if (code != 0) {
                onStatus("توقف تثبيت ${distro.shortTitle} برمز خطأ ($code) — افتح السجل للنسخ")
                return@withContext false
            }
            return@withContext true
        } catch (e: Exception) {
            LogManager.log("PKG", "Install exception (${distro.id}): ${e.message}")
            onStatus("خطأ تشغيل PRoot: ${e.message}")
            return@withContext false
        }
    }

    suspend fun startDesktop(
        context: Context,
        distro: DistroSpec,
        profile: DesktopProfile,
        survival1Gb: Boolean,
        broadcastLan: Boolean,
        onStatus: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        stopDesktop()

        if (!ensureRootfsInstalled(context, distro, onStatus)) return@withContext false
        if (!ensureProfileInstalled(context, distro, profile, onStatus)) return@withContext false

        val rootfs = getRootfsDir(context, distro)
        DesktopExperienceBuilder.setupDesktopFiles(rootfs, distro)

        // Full 1GB mode on Arch/EndeavourOS uses crisp high-res unless TV LAN survival is on
        val geometry = when {
            broadcastLan && survival1Gb -> "1280x720"
            broadcastLan -> "1600x900"
            distro.id == "arch" && !survival1Gb -> "1680x800"
            survival1Gb -> "1360x640"
            else -> "1600x760"
        }
        val depth = if (survival1Gb && distro.id != "arch") "16" else "24"
        val localhostFlag = if (broadcastLan) "-localhost=0" else "-localhost=1"

        val startScript = """
            rm -f /tmp/.X1-lock /tmp/.X11-unix/X1 2>/dev/null || true
            mkdir -p /tmp/.X11-unix /run/dbus
            chmod 1777 /tmp /tmp/.X11-unix 2>/dev/null || true
            export DISPLAY=:1
            export TZ="AST-3"
            export XDG_RUNTIME_DIR=/tmp/runtime-root
            mkdir -p /tmp/runtime-root
            chmod 700 /tmp/runtime-root 2>/dev/null || true
            export GDK_RENDERING=image
            export QT_X11_NO_MITSHM=1
            VNC_BIN=${'$'}(command -v Xtigervnc || command -v Xvnc)
            "${'$'}VNC_BIN" :1 -geometry $geometry -depth $depth -rfbport $VNC_PORT -SecurityTypes None -AlwaysShared -AcceptPointerEvents -AcceptKeyEvents $localhostFlag &
            XVNC_PID=${'$'}!
            sleep 1
            xsetroot -solid "#0D141D" 2>/dev/null || true
            export XDG_DATA_DIRS=/usr/local/share:/usr/share
            ${profile.startCommand} &
            wait ${'$'}XVNC_PID
        """.trimIndent()

        val scriptFile = File(rootfs, "root/.azlinx/start_current.sh")
        scriptFile.writeText("#!/bin/sh\n$startScript\n")
        scriptFile.setExecutable(true, false)

        onStatus("جاري إقلاع ${distro.name} ($geometry)...")
        LogManager.log("DESKTOP", "Launching ${distro.id}/${profile.id} geometry=$geometry depth=$depth lan=$broadcastLan")

        try {
            val proc = buildProotProcess(context, distro, "/bin/sh /root/.azlinx/start_current.sh").start()
            desktopProcess = proc
            activeDistroId = distro.id
            isRunning = true

            Thread {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            LogManager.log("XVNC", line ?: "")
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    isRunning = false
                    activeDistroId = null
                    LogManager.log("DESKTOP", "Desktop session stopped.")
                }
            }.start()

            var ready = false
            for (attempt in 1..28) {
                if (!isRunning) break
                try {
                    Socket("127.0.0.1", VNC_PORT).use {
                        ready = true
                    }
                    if (ready) break
                } catch (_: Exception) {
                    delay(500)
                }
            }

            if (ready) {
                LogManager.log("DESKTOP", "Xvnc is READY on port $VNC_PORT (${distro.id})")
                onStatus("${distro.shortTitle} يعمل الآن بنجاح ($geometry)")
                return@withContext true
            } else {
                LogManager.log("DESKTOP", "Timed out waiting for Xvnc port $VNC_PORT")
                onStatus("لم يستجب خادم العرض Xvnc — راجع السجل الحي")
                return@withContext false
            }
        } catch (e: Exception) {
            isRunning = false
            activeDistroId = null
            LogManager.log("DESKTOP", "Failed to start desktop: ${e.message}")
            onStatus("خطأ في تشغيل سطح المكتب: ${e.message}")
            return@withContext false
        }
    }

    /**
     * Cleanly terminates both the PRoot wrapper and any lingering child Xvnc/desktop
     * processes belonging to this app UID so switching between OSes never requires Force Stop.
     */
    fun stopDesktop() {
        try {
            desktopProcess?.destroy()
            Thread.sleep(250)
            desktopProcess?.destroyForcibly()
        } catch (_: Exception) {
        }
        killLingeringProotAndVncProcesses()
        desktopProcess = null
        activeDistroId = null
        isRunning = false
        LogManager.log("ENGINE", "Desktop & Xvnc processes terminated cleanly.")
    }

    private fun killLingeringProotAndVncProcesses() {
        val myPid = android.os.Process.myPid()
        val procDir = File("/proc")
        val entries = procDir.listFiles() ?: return
        for (entry in entries) {
            val pid = entry.name.toIntOrNull() ?: continue
            if (pid == myPid) continue
            try {
                val cmdline = File(entry, "cmdline").readText()
                if (
                    cmdline.contains("libproot") ||
                    cmdline.contains("Xvnc") ||
                    cmdline.contains("Xtigervnc") ||
                    cmdline.contains("xfdesktop") ||
                    cmdline.contains("xfce4-panel") ||
                    cmdline.contains("lxqt-session") ||
                    cmdline.contains("openbox")
                ) {
                    android.os.Process.sendSignal(pid, android.os.Process.SIGNAL_KILL)
                }
            } catch (_: Exception) {
                // Processes from other UIDs are unreadable; ignore safely
            }
        }
    }

    fun getDistroById(id: String): DistroSpec = DistroCatalog.byId(id)
}

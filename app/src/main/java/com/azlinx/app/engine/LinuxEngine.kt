package com.azlinx.app.engine

import android.content.Context
import android.os.Build
import android.system.Os
import com.azlinx.app.core.DesktopProfile
import com.azlinx.app.core.LogManager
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
    private const val ALPINE_VERSION = "3.20.3"
    private const val ALPINE_BRANCH = "v3.20"

    @Volatile
    private var desktopProcess: Process? = null

    @Volatile
    var isRunning: Boolean = false
        private set

    fun getRootfsDir(context: Context): File = File(context.filesDir, "alpine_rootfs")
    fun getTmpDir(context: Context): File = File(context.filesDir, "proot_tmp").apply { mkdirs() }

    private fun pathExistsEvenIfDanglingSymlink(file: File): Boolean {
        return try {
            Os.lstat(file.absolutePath)
            true
        } catch (_: Exception) {
            file.exists()
        }
    }

    fun isRootfsInstalled(context: Context): Boolean {
        val rootfs = getRootfsDir(context)
        val hasBusybox = File(rootfs, "bin/busybox").exists()
        val hasRelease = File(rootfs, "etc/alpine-release").exists()
        val hasSh = pathExistsEvenIfDanglingSymlink(File(rootfs, "bin/sh"))
        return hasBusybox && hasRelease && hasSh
    }

    fun isProfileInstalled(context: Context, profileId: String): Boolean {
        return File(getRootfsDir(context), "root/.azlinx/installed_${profileId}_v2").exists()
    }

    fun resetRootfs(context: Context) {
        stopDesktop()
        val rootfs = getRootfsDir(context)
        if (rootfs.exists()) {
            rootfs.deleteRecursively()
        }
        LogManager.log("ENGINE", "Rootfs wiped cleanly.")
    }

    private fun resolveAlpineArch(): String {
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        return if (abi.contains("arm64")) "aarch64" else "armv7"
    }

    suspend fun ensureRootfsInstalled(
        context: Context,
        onStatus: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (isRootfsInstalled(context)) {
            val rootfs = getRootfsDir(context)
            configureBaseRootfs(rootfs)
            try { Os.chmod(File(rootfs, "bin/busybox").absolutePath, 0x1ED) } catch (_: Exception) {}
            LogManager.log("ENGINE", "Alpine rootfs already installed.")
            return@withContext true
        }

        val arch = resolveAlpineArch()
        val tarName = "alpine-minirootfs-$ALPINE_VERSION-$arch.tar.gz"
        val urls = listOf(
            "https://dl-cdn.alpinelinux.org/alpine/$ALPINE_BRANCH/releases/$arch/$tarName",
            "https://mirror.leaseweb.net/alpine/$ALPINE_BRANCH/releases/$arch/$tarName"
        )

        val cacheFile = File(context.cacheDir, tarName)
        var downloaded = false

        for (urlStr in urls) {
            try {
                onStatus("جاري تحميل نواة Alpine Linux ($arch — حوالي 3.8 ميجا)...")
                LogManager.log("DOWNLOAD", "GET $urlStr")
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 45000
                    setRequestProperty("User-Agent", "Azlinx/1.0")
                }
                if (conn.responseCode == 200) {
                    conn.inputStream.use { input ->
                        FileOutputStream(cacheFile).use { output ->
                            val buf = ByteArray(16384)
                            var total = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                total += n
                            }
                            LogManager.log("DOWNLOAD", "Downloaded ${total / 1024} KB")
                        }
                    }
                    downloaded = true
                    break
                } else {
                    LogManager.log("DOWNLOAD", "HTTP ${conn.responseCode} from $urlStr")
                }
            } catch (e: Exception) {
                LogManager.log("DOWNLOAD", "Failed mirror $urlStr: ${e.message}")
            }
        }

        if (!downloaded || !cacheFile.exists()) {
            onStatus("فشل تحميل نواة Alpine Linux — تحقق من الإنترنت")
            return@withContext false
        }

        try {
            val rootfs = getRootfsDir(context)
            rootfs.mkdirs()
            onStatus("جاري فك ضغط نواة Alpine Linux...")
            LogManager.log("ENGINE", "Extracting $tarName to ${rootfs.absolutePath}")
            val stats = TarGzExtractor.extractTarGz(cacheFile, rootfs)
            cacheFile.delete()
            LogManager.log(
                "ENGINE",
                "Extracted files=${stats.files}, dirs=${stats.dirs}, symlinks=${stats.symlinks}"
            )

            // Guarantee bin/sh symlink exists inside rootfs
            val shFile = File(rootfs, "bin/sh")
            if (!pathExistsEvenIfDanglingSymlink(shFile)) {
                try {
                    Os.symlink("/bin/busybox", shFile.absolutePath)
                } catch (_: Exception) {
                }
            }

            configureBaseRootfs(rootfs)
            val hasBb = File(rootfs, "bin/busybox").exists()
            val hasRel = File(rootfs, "etc/alpine-release").exists()
            val hasSh = pathExistsEvenIfDanglingSymlink(shFile)
            val ok = hasBb && hasRel && hasSh
            LogManager.log(
                "ENGINE",
                "Rootfs verify: busybox=$hasBb, release=$hasRel, sh=$hasSh => result=$ok"
            )
            return@withContext ok
        } catch (e: Exception) {
            LogManager.log("ENGINE", "Extraction error: ${e.message}")
            onStatus("خطأ أثناء فك ضغط النظام: ${e.message}")
            return@withContext false
        }
    }

    private fun configureBaseRootfs(rootfs: File) {
        File(rootfs, "etc").mkdirs()
        File(rootfs, "etc/apk").mkdirs()
        File(rootfs, "tmp").mkdirs()
        File(rootfs, "root/.azlinx").mkdirs()
        File(rootfs, "root/.config/tint2").mkdirs()

        File(rootfs, "etc/resolv.conf").writeText(
            "nameserver 1.1.1.1\nnameserver 8.8.8.8\n"
        )
        File(rootfs, "etc/hosts").writeText(
            "127.0.0.1 localhost azlinx\n::1 localhost\n"
        )
        // Use HTTP for Alpine apk repos (packages are still cryptographically verified by /etc/apk/keys)
        // so TLS/CA quirks inside PRoot never block installation.
        File(rootfs, "etc/apk/repositories").writeText(
            "http://dl-cdn.alpinelinux.org/alpine/$ALPINE_BRANCH/main\n" +
                "http://dl-cdn.alpinelinux.org/alpine/$ALPINE_BRANCH/community\n"
        )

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

    private fun buildProotProcess(context: Context, shellCmd: String): ProcessBuilder {
        val libDir = File(context.applicationInfo.nativeLibraryDir)
        val prootBin = File(libDir, "libproot.so")
        val loaderBin = File(libDir, "libproot_loader.so")
        val loader32Bin = File(libDir, "libproot_loader32.so")
        val rootfs = getRootfsDir(context)
        val tmpDir = getTmpDir(context)

        val dirListing = libDir.listFiles()?.joinToString { "${it.name}(x=${it.canExecute()})" } ?: "empty"
        LogManager.log("PROOT", "nativeLibraryDir=${libDir.absolutePath} [$dirListing]")

        if (!prootBin.exists()) {
            throw IllegalStateException(
                "لم يتم العثور على libproot.so داخل ${libDir.absolutePath}. تأكد من بناء التطبيق عبر GitHub Actions."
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
        if (loaderBin.exists()) {
            env["PROOT_LOADER"] = loaderBin.absolutePath
        }
        if (loader32Bin.exists()) {
            env["PROOT_LOADER_32"] = loader32Bin.absolutePath
        }
        return pb
    }

    suspend fun ensureProfileInstalled(
        context: Context,
        profile: DesktopProfile,
        onStatus: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (isProfileInstalled(context, profile.id)) {
            LogManager.log("ENGINE", "Profile ${profile.id} already installed.")
            return@withContext true
        }

        onStatus("جاري تثبيت حزم ${profile.title} و TigerVNC (أول مرة فقط)...")
        File(getRootfsDir(context), "usr/share/icons").listFiles()
            ?.filter { it.name.contains("Papirus", ignoreCase = true) }
            ?.forEach { it.deleteRecursively() }

        val installScript = """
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

        try {
            LogManager.log("APK", "Installing base + ${profile.id}: ${profile.apkPackages}")
            val proc = buildProotProcess(context, installScript).start()
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val text = line ?: continue
                    LogManager.log("ALPINE", text)
                    if (text.contains("Installing ") || text.contains("fetch ")) {
                        onStatus("تثبيت: ${text.take(48)}")
                    }
                }
            }
            val code = proc.waitFor()
            LogManager.log("APK", "Installation exited with code $code")
            if (code != 0) {
                onStatus("توقف التثبيت برمز خطأ ($code) — افتح السجل للنسخ")
                return@withContext false
            }
            return@withContext true
        } catch (e: Exception) {
            LogManager.log("APK", "Install exception: ${e.message}")
            onStatus("خطأ تشغيل PRoot: ${e.message}")
            return@withContext false
        }
    }

    suspend fun startDesktop(
        context: Context,
        profile: DesktopProfile,
        survival1Gb: Boolean,
        broadcastLan: Boolean,
        onStatus: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        stopDesktop()

        if (!ensureRootfsInstalled(context, onStatus)) return@withContext false
        if (!ensureProfileInstalled(context, profile, onStatus)) return@withContext false

        DesktopExperienceBuilder.setupDesktopFiles(getRootfsDir(context))
        val geometry = when {
            broadcastLan && survival1Gb -> "1280x720"
            broadcastLan -> "1600x900"
            survival1Gb -> "1360x640"
            else -> "1600x760"
        }
        val depth = if (survival1Gb) "16" else "24"
        val localhostFlag = if (broadcastLan) "-localhost=0" else "-localhost=1"

        val startScript = """
            rm -f /tmp/.X1-lock /tmp/.X11-unix/X1 2>/dev/null || true
            mkdir -p /tmp/.X11-unix /run/dbus
            chmod 1777 /tmp /tmp/.X11-unix 2>/dev/null || true
            export DISPLAY=:1
            export XDG_RUNTIME_DIR=/tmp
            export GDK_RENDERING=image
            export QT_X11_NO_MITSHM=1
            Xvnc :1 -geometry $geometry -depth $depth -rfbport $VNC_PORT -SecurityTypes None -AlwaysShared -AcceptPointerEvents -AcceptKeyEvents $localhostFlag &
            XVNC_PID=${'$'}!
            sleep 1
            xsetroot -solid "#0D141D" 2>/dev/null || true
            export XDG_DATA_DIRS=/usr/local/share:/usr/share
            ${profile.startCommand} &
            wait ${'$'}XVNC_PID
        """.trimIndent()

        val rootfs = getRootfsDir(context)
        val scriptFile = File(rootfs, "root/.azlinx/start_current.sh")
        scriptFile.writeText("#!/bin/sh\n$startScript\n")
        scriptFile.setExecutable(true, false)

        onStatus("جاري تشغيل ${profile.title} ($geometry)...")
        LogManager.log("DESKTOP", "Launching ${profile.id} geometry=$geometry depth=$depth lan=$broadcastLan")

        try {
            val proc = buildProotProcess(context, "/bin/sh /root/.azlinx/start_current.sh").start()
            desktopProcess = proc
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
                    LogManager.log("DESKTOP", "Desktop session stopped.")
                }
            }.start()

            var ready = false
            for (attempt in 1..24) {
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
                LogManager.log("DESKTOP", "Xvnc is READY on port $VNC_PORT")
                onStatus("سطح المكتب يعمل الآن بنجاح ($geometry)")
                return@withContext true
            } else {
                LogManager.log("DESKTOP", "Timed out waiting for Xvnc port $VNC_PORT")
                onStatus("لم يستجب خادم العرض Xvnc — راجع السجل الحي")
                return@withContext false
            }
        } catch (e: Exception) {
            isRunning = false
            LogManager.log("DESKTOP", "Failed to start desktop: ${e.message}")
            onStatus("خطأ في تشغيل سطح المكتب: ${e.message}")
            return@withContext false
        }
    }

    fun stopDesktop() {
        try {
            desktopProcess?.destroy()
            desktopProcess?.destroyForcibly()
        } catch (_: Exception) {
        }
        desktopProcess = null
        isRunning = false
        LogManager.log("ENGINE", "Desktop process terminated.")
    }
}

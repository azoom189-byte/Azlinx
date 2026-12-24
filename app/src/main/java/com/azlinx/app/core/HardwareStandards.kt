package com.azlinx.app.core

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

enum class ProfileSuitability(val labelAr: String) {
    RECOMMENDED("موصى به لجهازك"),
    SURVIVAL_OK("يعمل بوضع الرام الواحد"),
    HEAVY("يحتاج رام أعلى")
}

data class DesktopProfile(
    val id: String,
    val title: String,
    val ramEstimate: String,
    val minFreeMbRecommended: Int,
    val minTotalMbRequired: Int,
    val description: String,
    val apkPackages: String,
    val startCommand: String
)

data class HardwareReport(
    val totalRamMb: Long,
    val availRamMb: Long,
    val meets4GbStandard: Boolean,
    val isLowFreeRam: Boolean,
    val isAndroidTv: Boolean,
    val primaryAbi: String,
    val hasProot: Boolean,
    val hasBusybox: Boolean,
    val hasTalloc: Boolean,
    val hasLoader: Boolean,
    val needsPhantomGuardWarning: Boolean
)

object HardwareStandards {

    val alpineProfiles = listOf(
        DesktopProfile(
            id = "xfce",
            title = "Azlinx OS — XFCE الكامل (موصى به)",
            ramEstimate = "260 - 420 MB RAM",
            minFreeMbRecommended = 700,
            minTotalMbRequired = 3400,
            description = "واجهة نظام تشغيل حقيقية: شريط مهام سفلي، قائمة ابدأ، خلفية داكنة، أيقونات ملوّنة، ودعم العربية.",
            apkPackages = "xfce4 xfce4-terminal xfce4-whiskermenu-plugin thunar mousepad ristretto galculator tango-icon-theme adwaita-icon-theme font-noto-arabic gvfs bash curl htop",
            startCommand = "/bin/sh /root/.azlinx/launch_xfce.sh"
        ),
        DesktopProfile(
            id = "lxqt",
            title = "LXQt (سطح مكتب متكامل وخفيف)",
            ramEstimate = "180 - 280 MB RAM",
            minFreeMbRecommended = 600,
            minTotalMbRequired = 3400,
            description = "واجهة كمبيوتر كاملة بقائمة ابدأ وشريط مهام وإعدادات متكاملة واستهلاك رام منخفض جداً.",
            apkPackages = "lxqt-session lxqt-panel lxqt-runner pcmanfm-qt qterminal openbox tango-icon-theme adwaita-icon-theme font-noto-arabic bash",
            startCommand = "dbus-run-session -- startlxqt"
        ),
        DesktopProfile(
            id = "openbox",
            title = "Openbox (فائق الخفة للرام المنخفض)",
            ramEstimate = "90 - 160 MB RAM",
            minFreeMbRecommended = 300,
            minTotalMbRequired = 2000,
            description = "أسرع واجهة لأجهزة 4 جيجا رام برام فاضي محدود. تأتي مع خلفية وأيقونات سطح مكتب وشريط مهام سفلي.",
            apkPackages = "openbox tint2 pcmanfm lxterminal mousepad tango-icon-theme adwaita-icon-theme font-noto-arabic bash",
            startCommand = "dbus-run-session -- /bin/sh -c 'pcmanfm --desktop --set-wallpaper=/root/.azlinx/wallpaper.png --wallpaper-mode=crop & tint2 & exec openbox-session'"
        ),
        DesktopProfile(
            id = "jwm",
            title = "JWM Micro (وضع الإنقاذ / Mi TV محلي)",
            ramEstimate = "50 - 90 MB RAM",
            minFreeMbRecommended = 200,
            minTotalMbRequired = 1500,
            description = "أخف واجهة ممكنة على الإطلاق للتشغيل المحلي حتى على الأجهزة محدودة الرام جداً.",
            apkPackages = "jwm xterm pcmanfm",
            startCommand = "exec jwm"
        )
    )

    val ubuntuProfiles = listOf(
        DesktopProfile(
            id = "xfce",
            title = "Ubuntu 24.04 — XFCE Desktop (موصى به)",
            ramEstimate = "450 - 800 MB RAM",
            minFreeMbRecommended = 850,
            minTotalMbRequired = 3400,
            description = "تجربة أوبونتو الكاملة بواجهة داكنة، متجر برامج لتثبيت Firefox وPython وNode.js وحزم .deb.",
            apkPackages = "xfce4 xfce4-terminal xfce4-whiskermenu-plugin thunar mousepad ristretto tango-icon-theme adwaita-icon-theme fonts-dejavu-core fonts-noto-core curl git nano htop",
            startCommand = "/bin/sh /root/.azlinx/launch_xfce.sh"
        ),
        DesktopProfile(
            id = "openbox",
            title = "Ubuntu 24.04 — Openbox خفيف",
            ramEstimate = "220 - 380 MB RAM",
            minFreeMbRecommended = 500,
            minTotalMbRequired = 2500,
            description = "نفس قوة أوبونتو وحزم apt مع واجهة فائقة الخفة لتوفير الرام.",
            apkPackages = "openbox tint2 pcmanfm lxterminal mousepad tango-icon-theme fonts-dejavu-core curl git nano",
            startCommand = "dbus-run-session -- /bin/sh -c 'pcmanfm --desktop --set-wallpaper=/root/.azlinx/wallpaper.png --wallpaper-mode=crop & tint2 & exec openbox-session'"
        )
    )

    val kaliProfiles = listOf(
        DesktopProfile(
            id = "xfce",
            title = "Kali Linux — Cyber XFCE (موصى به)",
            ramEstimate = "480 - 850 MB RAM",
            minFreeMbRecommended = 850,
            minTotalMbRequired = 3400,
            description = "سطح مكتب Kali الداكن مع أدوات الشبكات الأساسية (nmap/netcat/python3) ومتجر لتثبيت حزم Kali الأمنية.",
            apkPackages = "xfce4 xfce4-terminal xfce4-whiskermenu-plugin thunar mousepad tango-icon-theme adwaita-icon-theme fonts-dejavu-core curl git nano htop nmap netcat-openbsd dnsutils iputils-ping python3",
            startCommand = "/bin/sh /root/.azlinx/launch_xfce.sh"
        ),
        DesktopProfile(
            id = "openbox",
            title = "Kali Linux — Openbox سريع",
            ramEstimate = "240 - 400 MB RAM",
            minFreeMbRecommended = 500,
            minTotalMbRequired = 2500,
            description = "واجهة سريعة لـ Kali للأدوات الطرفية وفحص الشبكات بأقل استهلاك رام.",
            apkPackages = "openbox tint2 pcmanfm lxterminal mousepad tango-icon-theme fonts-dejavu-core curl git nano nmap python3",
            startCommand = "dbus-run-session -- /bin/sh -c 'pcmanfm --desktop --set-wallpaper=/root/.azlinx/wallpaper.png --wallpaper-mode=crop & tint2 & exec openbox-session'"
        )
    )

    val archProfiles = listOf(
        DesktopProfile(
            id = "xfce",
            title = "EndeavourOS Workstation (وضع 1GB كامل)",
            ramEstimate = "650 - 1024 MB RAM",
            minFreeMbRecommended = 950,
            minTotalMbRequired = 3400,
            description = "محطة عمل Arch Linux بطابع EndeavourOS الفضائي: ثيم Arc-Dark، أدوات برمجة كاملة، وأحدث الحزم عبر pacman.",
            apkPackages = "xfce4 xfce4-terminal xfce4-whiskermenu-plugin thunar mousepad ristretto galculator tango-icon-theme adwaita-icon-theme arc-gtk-theme ttf-dejavu noto-fonts curl git htop fastfetch python nano",
            startCommand = "/bin/sh /root/.azlinx/launch_xfce.sh"
        ),
        DesktopProfile(
            id = "openbox",
            title = "Arch / EndeavourOS — Openbox خفيف",
            ramEstimate = "280 - 450 MB RAM",
            minFreeMbRecommended = 550,
            minTotalMbRequired = 2500,
            description = "نظام Arch Linux ARM مع pacman وواجهة Openbox خفيفة.",
            apkPackages = "openbox tint2 pcmanfm lxterminal mousepad tango-icon-theme ttf-dejavu curl git htop nano",
            startCommand = "dbus-run-session -- /bin/sh -c 'pcmanfm --desktop --set-wallpaper=/root/.azlinx/wallpaper.png --wallpaper-mode=crop & tint2 & exec openbox-session'"
        )
    )

    // Backward-compatible alias
    val profiles: List<DesktopProfile> get() = alpineProfiles

    fun profilesForDistro(distroId: String): List<DesktopProfile> = when (distroId) {
        "ubuntu" -> ubuntuProfiles
        "kali" -> kaliProfiles
        "arch" -> archProfiles
        else -> alpineProfiles
    }

    fun inspect(context: Context): HardwareReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)

        val totalMb = mi.totalMem / (1024L * 1024L)
        val availMb = mi.availMem / (1024L * 1024L)

        val meets4Gb = totalMb >= 3400L
        val isLowFree = availMb <= 1350L

        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        val isTv = uiMode.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            context.packageManager.hasSystemFeature("android.software.leanback")

        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val libDir = File(context.applicationInfo.nativeLibraryDir)

        val hasProot = File(libDir, "libproot.so").exists()
        val hasBusybox = File(libDir, "libbusybox.so").exists()
        val hasTalloc = File(libDir, "libtalloc.so").exists()
        val hasLoader = File(libDir, "libproot_loader.so").exists()

        return HardwareReport(
            totalRamMb = totalMb,
            availRamMb = availMb,
            meets4GbStandard = meets4Gb,
            isLowFreeRam = isLowFree,
            isAndroidTv = isTv,
            primaryAbi = abi,
            hasProot = hasProot,
            hasBusybox = hasBusybox,
            hasTalloc = hasTalloc,
            hasLoader = hasLoader,
            needsPhantomGuardWarning = Build.VERSION.SDK_INT >= 31
        )
    }

    fun evaluateProfile(profile: DesktopProfile, report: HardwareReport, survival1Gb: Boolean): ProfileSuitability {
        val effectiveAvail = if (survival1Gb) report.availRamMb + 200 else report.availRamMb
        if (!report.meets4GbStandard && profile.minTotalMbRequired >= 3400) {
            return ProfileSuitability.HEAVY
        }
        return when {
            report.availRamMb >= profile.minFreeMbRecommended + 200 -> ProfileSuitability.RECOMMENDED
            effectiveAvail >= profile.minFreeMbRecommended -> ProfileSuitability.SURVIVAL_OK
            else -> ProfileSuitability.HEAVY
        }
    }

    fun getLocalWifiIp(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (iface.isLoopback || !iface.isUp) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                    }
                }
            }
            "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }
}

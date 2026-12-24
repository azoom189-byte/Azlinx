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
    HEAVY("ثقيل على الرام الحالي")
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

    val profiles = listOf(
        DesktopProfile(
            id = "openbox",
            title = "Openbox (فائق الخفة — قياسي)",
            ramEstimate = "80 - 150 MB RAM",
            minFreeMbRecommended = 350,
            minTotalMbRequired = 2000,
            description = "أسرع واجهة لأجهزة 4 جيجا رام ووضع الرام الواحد. تأتي بشريط مهام tint2 ومدير ملفات وطرفية ومحرر نصوص.",
            apkPackages = "openbox tint2 pcmanfm lxterminal mousepad adwaita-icon-theme",
            startCommand = "tint2 &\nexec openbox-session"
        ),
        DesktopProfile(
            id = "lxqt",
            title = "LXQt (متوازن بشكل كمبيوتر كامل)",
            ramEstimate = "180 - 280 MB RAM",
            minFreeMbRecommended = 650,
            minTotalMbRequired = 3500,
            description = "واجهة سطح مكتب متكاملة بقائمة ابدأ وشريط مهام وإعدادات كاملة، ممتازة لأجهزة 4 جيجا رام فأكثر.",
            apkPackages = "lxqt-session lxqt-panel lxqt-runner pcmanfm-qt qterminal openbox adwaita-icon-theme",
            startCommand = "exec startlxqt"
        ),
        DesktopProfile(
            id = "xfce",
            title = "XFCE Lite (عصري وقابل للتخصيص)",
            ramEstimate = "300 - 450 MB RAM",
            minFreeMbRecommended = 950,
            minTotalMbRequired = 3500,
            description = "واجهة سطح مكتب غنية وأنيقة. في وضع الرام الواحد يتم تعطيل المؤثرات والظلال تلقائياً لتوفير الذاكرة.",
            apkPackages = "xfce4 xfce4-terminal thunar mousepad adwaita-icon-theme",
            startCommand = "xfconf-query -c xfwm4 -p /general/use_compositing -s false 2>/dev/null || true\nexec startxfce4"
        ),
        DesktopProfile(
            id = "jwm",
            title = "JWM Micro (وضع الإنقاذ / Mi TV محلي)",
            ramEstimate = "50 - 90 MB RAM",
            minFreeMbRecommended = 200,
            minTotalMbRequired = 1500,
            description = "أخف واجهة ممكنة على الإطلاق، مناسبة للتجربة المحلية حتى على الأجهزة محدودة الرام جداً.",
            apkPackages = "jwm xterm pcmanfm",
            startCommand = "exec jwm"
        )
    )

    fun inspect(context: Context): HardwareReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)

        val totalMb = mi.totalMem / (1024L * 1024L)
        val availMb = mi.availMem / (1024L * 1024L)

        // Physical 4GB RAM Android phones report ~3500-3950 MB usable kernel RAM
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
        if (!report.meets4GbStandard && profile.minTotalMbRequired >= 3500) {
            return ProfileSuitability.HEAVY
        }
        return when {
            report.availRamMb >= profile.minFreeMbRecommended + 250 -> ProfileSuitability.RECOMMENDED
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

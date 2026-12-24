package com.azlinx.app.core

enum class PackageManagerType {
    APK,
    APT,
    PACMAN
}

data class DistroSpec(
    val id: String,
    val name: String,
    val shortTitle: String,
    val badge: String,
    val packageManager: PackageManagerType,
    val rootfsFolder: String,
    val ramTier: String,
    val downloadSizeLabel: String,
    val accentHex: String,
    val description: String,
    val arm64Urls: List<String>,
    val armv7Urls: List<String>,
    val releaseCheckFiles: List<String>,
    val defaultDesktopId: String
)

object DistroCatalog {

    val distros: List<DistroSpec> = listOf(
        DistroSpec(
            id = "alpine",
            name = "Alpine Linux 3.20",
            shortTitle = "Alpine",
            badge = "فائق الخفة • apk",
            packageManager = PackageManagerType.APK,
            rootfsFolder = "alpine_rootfs",
            ramTier = "150 – 400 MB RAM",
            downloadSizeLabel = "3.8 MB",
            accentHex = "#10B981",
            description = "نظامك المثبّت حالياً — الأسرع والأخف على الإطلاق للبث السريع وتوفير الرام، مع 4 واجهات كاملة.",
            arm64Urls = listOf(
                "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/aarch64/alpine-minirootfs-3.20.3-aarch64.tar.gz",
                "https://mirror.leaseweb.net/alpine/v3.20/releases/aarch64/alpine-minirootfs-3.20.3-aarch64.tar.gz"
            ),
            armv7Urls = listOf(
                "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/armv7/alpine-minirootfs-3.20.3-armv7.tar.gz",
                "https://mirror.leaseweb.net/alpine/v3.20/releases/armv7/alpine-minirootfs-3.20.3-armv7.tar.gz"
            ),
            releaseCheckFiles = listOf("etc/alpine-release", "bin/busybox"),
            defaultDesktopId = "xfce"
        ),
        DistroSpec(
            id = "ubuntu",
            name = "Ubuntu 24.04 LTS (Noble)",
            shortTitle = "Ubuntu",
            badge = "أعلى توافق • apt",
            packageManager = PackageManagerType.APT,
            rootfsFolder = "ubuntu_rootfs",
            ramTier = "450 – 800 MB RAM",
            downloadSizeLabel = "29 MB",
            accentHex = "#F97316",
            description = "أشهر توزيعة كمبيوتر بمكتبة glibc الكاملة؛ تدعم حزم .deb وFirefox وPython وNode.js وبرامج التطوير.",
            arm64Urls = listOf(
                "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
                "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04.4-base-arm64.tar.gz",
                "https://cdimage.ubuntu.com/ubuntu-base/noble/daily/current/noble-base-arm64.tar.gz"
            ),
            armv7Urls = listOf(
                "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04.5-base-armhf.tar.gz",
                "https://cdimage.ubuntu.com/ubuntu-base/noble/daily/current/noble-base-armhf.tar.gz"
            ),
            releaseCheckFiles = listOf("etc/os-release", "usr/bin/apt-get"),
            defaultDesktopId = "xfce"
        ),
        DistroSpec(
            id = "kali",
            name = "Kali Linux Rolling",
            shortTitle = "Kali",
            badge = "الأمن السيبراني • apt",
            packageManager = PackageManagerType.APT,
            rootfsFolder = "kali_rootfs",
            ramTier = "450 – 850 MB RAM",
            downloadSizeLabel = "120 MB",
            accentHex = "#38BDF8",
            description = "نسخة Kali NetHunter الرسمية للشبكات والأمن السيبراني، تأتي بواجهة داكنة ومتجر لتثبيت أدوات Kali بضغطة.",
            arm64Urls = listOf(
                "https://kali.download/nethunter-images/current/rootfs/kali-nethunter-rootfs-minimal-arm64.tar.xz",
                "https://old.kali.org/nethunter-images/kali-2025.1a/rootfs/kali-nethunter-rootfs-minimal-arm64.tar.xz"
            ),
            armv7Urls = listOf(
                "https://kali.download/nethunter-images/current/rootfs/kali-nethunter-rootfs-minimal-armhf.tar.xz",
                "https://old.kali.org/nethunter-images/kali-2025.1a/rootfs/kali-nethunter-rootfs-minimal-armhf.tar.xz"
            ),
            releaseCheckFiles = listOf("etc/os-release", "usr/bin/apt-get"),
            defaultDesktopId = "xfce"
        ),
        DistroSpec(
            id = "arch",
            name = "Arch Linux — EndeavourOS Edition",
            shortTitle = "EndeavourOS",
            badge = "نظام 1GB كامل • pacman",
            packageManager = PackageManagerType.PACMAN,
            rootfsFolder = "arch_rootfs",
            ramTier = "650 – 1024 MB RAM",
            downloadSizeLabel = "350 MB",
            accentHex = "#A855F7",
            description = "اختيارنا لك لمحطة عمل كاملة تستهلك حتى 1 قيقا رام: Arch ARM بتخصيص EndeavourOS الفضائي، أحدث الحزم دائماً، ومدير حزم pacman.",
            arm64Urls = listOf(
                "http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz",
                "https://github.com/termux/proot-distro/releases/download/v4.34.2/archlinux-aarch64-pd-v4.34.2.tar.xz"
            ),
            armv7Urls = listOf(
                "http://os.archlinuxarm.org/os/ArchLinuxARM-armv7-latest.tar.gz"
            ),
            releaseCheckFiles = listOf("etc/os-release", "usr/bin/pacman"),
            defaultDesktopId = "xfce"
        )
    )

    fun byId(id: String): DistroSpec = distros.firstOrNull { it.id == id } ?: distros.first()
}

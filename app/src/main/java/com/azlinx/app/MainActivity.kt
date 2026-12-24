package com.azlinx.app

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.azlinx.app.core.DesktopProfile
import com.azlinx.app.core.DistroCatalog
import com.azlinx.app.core.DistroSpec
import com.azlinx.app.core.HardwareReport
import com.azlinx.app.core.HardwareStandards
import com.azlinx.app.core.LogManager
import com.azlinx.app.core.ProfileSuitability
import com.azlinx.app.engine.LinuxEngine
import com.azlinx.app.engine.LinuxHostService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var launchJob: Job? = null

    private lateinit var report: HardwareReport
    private var selectedDistro: DistroSpec = DistroCatalog.distros.first()
    private var selectedProfile: DesktopProfile = HardwareStandards.profilesForDistro("alpine").first()

    private lateinit var tvDeviceModeTag: TextView
    private lateinit var tvArchBadge: TextView
    private lateinit var tvRamStatusBadge: TextView
    private lateinit var tvRamNumbers: TextView
    private lateinit var progressRam: ProgressBar
    private lateinit var tvEngineBinariesStatus: TextView
    private lateinit var tvPhantomGuardNotice: TextView
    private lateinit var switchSurvival1Gb: SwitchCompat
    private lateinit var switchTvBroadcast: SwitchCompat
    private lateinit var tvLanIpInfo: TextView
    private lateinit var distrosContainer: LinearLayout
    private lateinit var profilesContainer: LinearLayout
    private lateinit var tvEngineStatus: TextView
    private lateinit var progressEngine: ProgressBar
    private lateinit var btnLaunchLinux: Button
    private lateinit var btnOpenDesktop: Button
    private lateinit var btnStopLinux: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvDeviceModeTag = findViewById(R.id.tvDeviceModeTag)
        tvArchBadge = findViewById(R.id.tvArchBadge)
        tvRamStatusBadge = findViewById(R.id.tvRamStatusBadge)
        tvRamNumbers = findViewById(R.id.tvRamNumbers)
        progressRam = findViewById(R.id.progressRam)
        tvEngineBinariesStatus = findViewById(R.id.tvEngineBinariesStatus)
        tvPhantomGuardNotice = findViewById(R.id.tvPhantomGuardNotice)
        switchSurvival1Gb = findViewById(R.id.switchSurvival1Gb)
        switchTvBroadcast = findViewById(R.id.switchTvBroadcast)
        tvLanIpInfo = findViewById(R.id.tvLanIpInfo)
        distrosContainer = findViewById(R.id.distrosContainer)
        profilesContainer = findViewById(R.id.profilesContainer)
        tvEngineStatus = findViewById(R.id.tvEngineStatus)
        progressEngine = findViewById(R.id.progressEngine)
        btnLaunchLinux = findViewById(R.id.btnLaunchLinux)
        btnOpenDesktop = findViewById(R.id.btnOpenDesktop)
        btnStopLinux = findViewById(R.id.btnStopLinux)

        LogManager.log("APP", "Azlinx v1.2.0 Multi-OS started on ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")

        refreshHardwareAndProfiles()

        findViewById<View>(R.id.cardTvReceiverQuick).setOnClickListener {
            startActivity(Intent(this, TvReceiverActivity::class.java))
        }

        switchSurvival1Gb.setOnCheckedChangeListener { _, _ ->
            renderProfiles()
        }

        switchTvBroadcast.setOnCheckedChangeListener { _, isChecked ->
            updateLanIpText(isChecked)
        }

        btnLaunchLinux.setOnClickListener {
            startLinuxSession()
        }

        btnOpenDesktop.setOnClickListener {
            if (!LinuxEngine.isRunning) {
                Toast.makeText(this, "شغّل سطح المكتب أولاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            openLocalDesktop()
        }

        btnStopLinux.setOnClickListener {
            stopLinuxSession()
        }

        findViewById<Button>(R.id.btnOpenConsole).setOnClickListener {
            startActivity(Intent(this, ConsoleActivity::class.java))
        }

        findViewById<Button>(R.id.btnResetRootfs).setOnClickListener {
            val distro = selectedDistro
            AlertDialog.Builder(this)
                .setTitle("حذف نظام ${distro.shortTitle} فقط")
                .setMessage("سيتم حذف ملفات ${distro.name} لإعادة تثبيته من جديد دون المساس ببقية الأنظمة المثبّتة. هل أنت متأكد؟")
                .setPositiveButton("نعم، احذف ${distro.shortTitle}") { _, _ ->
                    LinuxEngine.resetRootfs(this, distro)
                    renderDistros()
                    renderProfiles()
                    tvEngineStatus.text = "الحالة: تم حذف ${distro.shortTitle} بنجاح، وبقية الأنظمة محفوظة"
                }
                .setNegativeButton("إلغاء", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshHardwareAndProfiles()
    }

    private fun refreshHardwareAndProfiles() {
        report = HardwareStandards.inspect(this)
        tvArchBadge.text = report.primaryAbi.uppercase()

        tvDeviceModeTag.text = if (report.isAndroidTv) {
            "وضع Android TV / Xiaomi Mi TV — يوصى بوضع مستقبل شاشة PC"
        } else {
            "Multi-OS Host — Alpine / Ubuntu / Kali / EndeavourOS"
        }

        val totalGb = String.format("%.1f GB", report.totalRamMb / 1024f)
        val availGb = String.format("%.2f GB", report.availRamMb / 1024f)
        tvRamNumbers.text = "إجمالي الرام: $totalGb (${report.totalRamMb} MB)  |  الفاضي الآن: $availGb (${report.availRamMb} MB)"

        val usedPercent = (((report.totalRamMb - report.availRamMb) * 100L) / report.totalRamMb.coerceAtLeast(1L)).toInt()
        progressRam.progress = usedPercent.coerceIn(0, 100)

        if (report.meets4GbStandard) {
            tvRamStatusBadge.text = if (report.isLowFreeRam) "4GB+ (وضع الرام الواحد)" else "مطابق لمعيار 4GB+"
            tvRamStatusBadge.setTextColor(
                ContextCompat.getColor(this, if (report.isLowFreeRam) R.color.az_amber else R.color.az_accent)
            )
        } else {
            tvRamStatusBadge.text = "أقل من 4GB — وضع TV/Micro"
            tvRamStatusBadge.setTextColor(ContextCompat.getColor(this, R.color.az_cyan))
        }

        if (report.isLowFreeRam) {
            switchSurvival1Gb.isChecked = true
        }

        val binSummary = "PRoot: ${if (report.hasProot) "جاهز" else "مفقود"} | " +
            "Talloc: ${if (report.hasTalloc) "جاهز" else "مفقود"} | " +
            "BusyBox: ${if (report.hasBusybox) "جاهز" else "احتياطي"}"
        tvEngineBinariesStatus.text = "فحص المحرك: $binSummary"

        if (report.needsPhantomGuardWarning) {
            tvPhantomGuardNotice.visibility = View.VISIBLE
            tvPhantomGuardNotice.text =
                "تنبيه Android 12+: لمنع النظام من إغلاق لينكس (Signal 9)، فعّل «Disable child process restrictions» من خيارات المطور مرة واحدة."
        }

        updateLanIpText(switchTvBroadcast.isChecked)
        renderDistros()
        renderProfiles()
    }

    private fun updateLanIpText(broadcastEnabled: Boolean) {
        val ip = HardwareStandards.getLocalWifiIp()
        tvLanIpInfo.text = if (broadcastEnabled) {
            "البث مفعل! افتح Azlinx على Xiaomi Mi TV أو اتصل بـ $ip:${LinuxEngine.VNC_PORT}"
        } else {
            getString(R.string.tv_broadcast_desc)
        }
    }

    private fun renderDistros() {
        distrosContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)

        for (distro in DistroCatalog.distros) {
            val view = inflater.inflate(R.layout.item_distro_card, distrosContainer, false)
            val tvName = view.findViewById<TextView>(R.id.tvDistroName)
            val tvStatus = view.findViewById<TextView>(R.id.tvDistroStatus)
            val tvMeta = view.findViewById<TextView>(R.id.tvDistroMeta)
            val tvDesc = view.findViewById<TextView>(R.id.tvDistroDesc)

            val installed = LinuxEngine.isRootfsInstalled(this, distro)
            val isActive = LinuxEngine.isRunning && LinuxEngine.activeDistroId == distro.id

            tvName.text = distro.name
            tvMeta.text = "${distro.badge}  |  الرام: ${distro.ramTier}  |  النواة: ${distro.downloadSizeLabel}"
            try {
                tvMeta.setTextColor(Color.parseColor(distro.accentHex))
            } catch (_: Exception) {
            }
            tvDesc.text = distro.description

            when {
                isActive -> {
                    tvStatus.text = "يعمل الآن ●"
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.az_accent))
                }
                installed -> {
                    tvStatus.text = "مثبّت ✓"
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.az_cyan))
                }
                else -> {
                    tvStatus.text = "جاهز للتحميل"
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.az_text_secondary))
                }
            }

            view.isSelected = (distro.id == selectedDistro.id)
            view.setOnClickListener {
                selectedDistro = distro
                val list = HardwareStandards.profilesForDistro(distro.id)
                selectedProfile = list.firstOrNull { it.id == distro.defaultDesktopId } ?: list.first()
                renderDistros()
                renderProfiles()
            }
            distrosContainer.addView(view)
        }
    }

    private fun renderProfiles() {
        profilesContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val survival = switchSurvival1Gb.isChecked
        val distro = selectedDistro
        val list = HardwareStandards.profilesForDistro(distro.id)

        if (list.none { it.id == selectedProfile.id }) {
            selectedProfile = list.first()
        }

        for (profile in list) {
            val view = inflater.inflate(R.layout.item_desktop_profile, profilesContainer, false)
            val tvName = view.findViewById<TextView>(R.id.tvProfileName)
            val tvBadge = view.findViewById<TextView>(R.id.tvProfileBadge)
            val tvSpecs = view.findViewById<TextView>(R.id.tvProfileSpecs)
            val tvDesc = view.findViewById<TextView>(R.id.tvProfileDesc)

            val installedMark = if (LinuxEngine.isProfileInstalled(this, distro, profile.id)) " ✓ مثبت" else ""
            tvName.text = "${profile.title}$installedMark"
            tvSpecs.text = "الاستهلاك المتوقع: ${profile.ramEstimate}"
            tvDesc.text = profile.description

            val suitability = HardwareStandards.evaluateProfile(profile, report, survival)
            tvBadge.text = suitability.labelAr
            val badgeColor = when (suitability) {
                ProfileSuitability.RECOMMENDED -> R.color.az_accent
                ProfileSuitability.SURVIVAL_OK -> R.color.az_amber
                ProfileSuitability.HEAVY -> R.color.az_red
            }
            tvBadge.setTextColor(ContextCompat.getColor(this, badgeColor))

            view.isSelected = (profile.id == selectedProfile.id)
            view.setOnClickListener {
                selectedProfile = profile
                renderProfiles()
            }
            profilesContainer.addView(view)
        }

        btnLaunchLinux.text = if (LinuxEngine.isProfileInstalled(this, distro, selectedProfile.id)) {
            "تشغيل ${distro.shortTitle} الآن"
        } else {
            "تثبيت وتشغيل ${distro.shortTitle}"
        }
    }

    private fun startLinuxSession() {
        if (!report.hasProot) {
            Toast.makeText(this, "ملف محرك PRoot غير مدمج في هذه النسخة — راجع السجل الحي", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, ConsoleActivity::class.java))
            return
        }

        val survival = switchSurvival1Gb.isChecked
        val broadcastLan = switchTvBroadcast.isChecked
        val distro = selectedDistro
        val profile = selectedProfile
        val resolution = if (survival) "1280x720" else "1600x900"

        btnLaunchLinux.isEnabled = false
        progressEngine.visibility = View.VISIBLE

        launchJob?.cancel()
        launchJob = uiScope.launch {
            val ok = LinuxEngine.startDesktop(
                context = this@MainActivity,
                distro = distro,
                profile = profile,
                survival1Gb = survival,
                broadcastLan = broadcastLan
            ) { status ->
                uiScope.launch {
                    tvEngineStatus.text = "الحالة: $status"
                }
            }

            withContext(Dispatchers.Main) {
                btnLaunchLinux.isEnabled = true
                progressEngine.visibility = View.GONE
                renderDistros()
                renderProfiles()

                if (ok) {
                    val svcIntent = Intent(this@MainActivity, LinuxHostService::class.java).apply {
                        action = LinuxHostService.ACTION_START
                        putExtra(LinuxHostService.EXTRA_PROFILE_NAME, "${distro.shortTitle} (${profile.id.uppercase()})")
                        putExtra(LinuxHostService.EXTRA_RESOLUTION, resolution)
                        putExtra(LinuxHostService.EXTRA_BROADCAST_LAN, broadcastLan)
                    }
                    try {
                        ContextCompat.startForegroundService(this@MainActivity, svcIntent)
                    } catch (e: Exception) {
                        LogManager.log("SERVICE", "Foreground service notice: ${e.message}")
                    }
                    openLocalDesktop()
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "تعذّر إقلاع ${distro.shortTitle} — افتح «سجل التشغيل الحي» وانسخه لإصلاح المشكلة",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun stopLinuxSession() {
        launchJob?.cancel()
        val stopIntent = Intent(this, LinuxHostService::class.java).apply {
            action = LinuxHostService.ACTION_STOP
        }
        startService(stopIntent)
        LinuxEngine.stopDesktop()
        progressEngine.visibility = View.GONE
        btnLaunchLinux.isEnabled = true
        renderDistros()
        tvEngineStatus.text = "الحالة: تم إيقاف بيئة لينكس وخادم العرض بالكامل"
    }

    private fun openLocalDesktop() {
        val intent = Intent(this, DesktopActivity::class.java).apply {
            putExtra(DesktopActivity.EXTRA_HOST, "127.0.0.1")
            putExtra(DesktopActivity.EXTRA_PORT, LinuxEngine.VNC_PORT)
            putExtra(DesktopActivity.EXTRA_USE_ZLIB, false)
            putExtra(DesktopActivity.EXTRA_TV_MODE, report.isAndroidTv)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }
}

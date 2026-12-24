package com.azlinx.app

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.azlinx.app.network.DiscoveredHost
import com.azlinx.app.network.LanDiscovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TvReceiverActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val hosts = LinkedHashMap<String, DiscoveredHost>()

    private lateinit var tvDiscoveryStatus: TextView
    private lateinit var discoveredHostsContainer: LinearLayout
    private lateinit var etHostIp: EditText
    private lateinit var etHostPort: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tv_receiver)

        tvDiscoveryStatus = findViewById(R.id.tvDiscoveryStatus)
        discoveredHostsContainer = findViewById(R.id.discoveredHostsContainer)
        etHostIp = findViewById(R.id.etHostIp)
        etHostPort = findViewById(R.id.etHostPort)

        findViewById<Button>(R.id.btnManualConnect).setOnClickListener {
            val ip = etHostIp.text.toString().trim()
            val port = etHostPort.text.toString().trim().toIntOrNull() ?: 5901
            if (ip.isEmpty()) {
                Toast.makeText(this, "أدخل عنوان IP الجوال أولاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            openTvDesktop(ip, port)
        }

        scope.launch {
            LanDiscovery.listenForHosts { host ->
                runOnUiThread {
                    hosts[host.ip] = host
                    renderDiscoveredHosts()
                }
            }
        }
    }

    private fun renderDiscoveredHosts() {
        discoveredHostsContainer.removeAllViews()
        tvDiscoveryStatus.text = "تم العثور على ${hosts.size} جهاز Azlinx جاهز على الشبكة:"

        for (host in hosts.values) {
            val btn = Button(this).apply {
                text = "${host.deviceName}  —  ${host.profile} (${host.resolution})\n${host.ip}:${host.port}"
                isAllCaps = false
                setTextColor(ContextCompat.getColor(this@TvReceiverActivity, R.color.az_text_primary))
                background = ContextCompat.getDrawable(this@TvReceiverActivity, R.drawable.bg_card_focusable)
                setPadding(24, 24, 24, 24)
                isFocusable = true
                setOnClickListener {
                    openTvDesktop(host.ip, host.port)
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 16
            }
            discoveredHostsContainer.addView(btn, lp)
        }
    }

    private fun openTvDesktop(ip: String, port: Int) {
        val intent = Intent(this, DesktopActivity::class.java).apply {
            putExtra(DesktopActivity.EXTRA_HOST, ip)
            putExtra(DesktopActivity.EXTRA_PORT, port)
            putExtra(DesktopActivity.EXTRA_USE_ZLIB, true)
            putExtra(DesktopActivity.EXTRA_TV_MODE, true)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

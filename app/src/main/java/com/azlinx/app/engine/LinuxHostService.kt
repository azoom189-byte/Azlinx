package com.azlinx.app.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.azlinx.app.MainActivity
import com.azlinx.app.R
import com.azlinx.app.core.LogManager
import com.azlinx.app.network.LanDiscovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class LinuxHostService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var broadcastJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            broadcastJob?.cancel()
            LinuxEngine.stopDesktop()
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }

        val profileName = intent?.getStringExtra(EXTRA_PROFILE_NAME) ?: "Openbox"
        val resolution = intent?.getStringExtra(EXTRA_RESOLUTION) ?: "1280x720"
        val broadcastLan = intent?.getBooleanExtra(EXTRA_BROADCAST_LAN, false) ?: false

        startForeground(NOTIF_ID, buildNotification(profileName, broadcastLan))

        broadcastJob?.cancel()
        if (broadcastLan) {
            broadcastJob = scope.launch {
                LanDiscovery.runBroadcaster(LinuxEngine.VNC_PORT, profileName, resolution)
            }
        }
        LogManager.log("SERVICE", "LinuxHostService active (LAN=$broadcastLan)")
        return START_STICKY
    }

    private fun buildNotification(profileName: String, broadcastLan: Boolean): Notification {
        val channelId = "azlinx_host_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                channelId,
                "Azlinx Linux Engine",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }

        val openIntent = Intent(this, MainActivity::class.java)
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val text = if (broadcastLan) {
            "$profileName يعمل + البث مفعل لـ Xiaomi Mi TV"
        } else {
            "$profileName يعمل في الخلفية"
        }

        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_azlinx_logo)
            .setContentTitle("Azlinx Linux Active")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        broadcastJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID = 4091
        const val ACTION_START = "com.azlinx.app.START_HOST"
        const val ACTION_STOP = "com.azlinx.app.STOP_HOST"
        const val EXTRA_PROFILE_NAME = "profile_name"
        const val EXTRA_RESOLUTION = "resolution"
        const val EXTRA_BROADCAST_LAN = "broadcast_lan"
    }
}

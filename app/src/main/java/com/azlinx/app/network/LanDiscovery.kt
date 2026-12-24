package com.azlinx.app.network

import android.os.Build
import com.azlinx.app.core.HardwareStandards
import com.azlinx.app.core.LogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

data class DiscoveredHost(
    val deviceName: String,
    val ip: String,
    val port: Int,
    val profile: String,
    val resolution: String,
    val lastSeenMs: Long = System.currentTimeMillis()
)

object LanDiscovery {
    const val DISCOVERY_PORT = 45901
    private const val MAGIC = "AZLINX_HOST"

    suspend fun runBroadcaster(port: Int, profileName: String, resolution: String) = withContext(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply { broadcast = true }
            val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".replace("|", " ").trim()
            LogManager.log("TV-LAN", "UDP Broadcaster started on port $DISCOVERY_PORT")
            while (isActive) {
                val ip = HardwareStandards.getLocalWifiIp()
                if (ip != "127.0.0.1") {
                    val payload = "$MAGIC|$deviceName|$ip|$port|$profileName|$resolution"
                    val bytes = payload.toByteArray(Charsets.UTF_8)
                    val packet = DatagramPacket(
                        bytes,
                        bytes.size,
                        InetAddress.getByName("255.255.255.255"),
                        DISCOVERY_PORT
                    )
                    try {
                        socket.send(packet)
                    } catch (_: Exception) {
                    }
                }
                delay(2500)
            }
        } catch (e: Exception) {
            LogManager.log("TV-LAN", "Broadcaster error: ${e.message}")
        } finally {
            socket?.close()
        }
    }

    suspend fun listenForHosts(onHostFound: (DiscoveredHost) -> Unit) = withContext(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket(DISCOVERY_PORT).apply {
                broadcast = true
                soTimeout = 1500
            }
            val buf = ByteArray(512)
            LogManager.log("TV-LAN", "Listening for Azlinx hosts on UDP:$DISCOVERY_PORT")
            while (isActive) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                    val parts = text.split("|")
                    if (parts.size >= 6 && parts[0] == MAGIC) {
                        val host = DiscoveredHost(
                            deviceName = parts[1],
                            ip = parts[2],
                            port = parts[3].toIntOrNull() ?: 5901,
                            profile = parts[4],
                            resolution = parts[5]
                        )
                        onHostFound(host)
                    }
                } catch (_: SocketTimeoutException) {
                }
            }
        } catch (e: Exception) {
            LogManager.log("TV-LAN", "Listener error: ${e.message}")
        } finally {
            socket?.close()
        }
    }
}

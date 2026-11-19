package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import com.example.model.TvDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.Collections

class NetworkScanner(private val context: Context) {

    fun getLocalIpAddress(): String? {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (intf in interfaces) {
                if (intf.isLoopback || !intf.isUp) continue
                val addrs = Collections.list(intf.inetAddresses)
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && addr is java.net.Inet4Address) {
                        val host = addr.hostAddress
                        if (host != null && (host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172."))) {
                            return host
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        return null
    }

    suspend fun probeDevice(ip: String, port: Int, timeoutMs: Int = 350): Long = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                System.currentTimeMillis() - start
            }
        } catch (_: Exception) {
            -1L
        }
    }

    suspend fun scanLocalSubnet(onDeviceFound: (TvDevice) -> Unit): List<TvDevice> = withContext(Dispatchers.IO) {
        val localIp = getLocalIpAddress() ?: "192.168.1.10"
        val lastDotIndex = localIp.lastIndexOf('.')
        if (lastDotIndex == -1) return@withContext emptyList()

        val subnetPrefix = localIp.substring(0, lastDotIndex + 1)
        val discovered = mutableListOf<TvDevice>()

        // Check common local TV IP suffixes first (fast scan of 1..50, 100..150, 200..220)
        val candidateHosts = (1..60) + (100..160) + (200..230)

        // Process in concurrent batches of 20
        candidateHosts.chunked(20).forEach { batch ->
            coroutineScope {
                val tasks = batch.flatMap { hostNum ->
                    val targetIp = "$subnetPrefix$hostNum"
                    // Check ADB (5555) and Scrcpy (27183)
                    listOf(
                        async {
                            val latency = probeDevice(targetIp, 5555, 300)
                            if (latency >= 0) {
                                val name = guessDeviceName(targetIp, 5555)
                                val dev = TvDevice(
                                    ip = targetIp,
                                    port = 5555,
                                    name = name,
                                    model = "ADB Network Debugging",
                                    isDiscovered = true,
                                    latencyMs = latency
                                )
                                synchronized(discovered) { discovered.add(dev) }
                                onDeviceFound(dev)
                            }
                        },
                        async {
                            val latency = probeDevice(targetIp, 27183, 300)
                            if (latency >= 0) {
                                val name = guessDeviceName(targetIp, 27183)
                                val dev = TvDevice(
                                    ip = targetIp,
                                    port = 27183,
                                    name = name,
                                    model = "Scrcpy Native Server",
                                    isDiscovered = true,
                                    latencyMs = latency
                                )
                                synchronized(discovered) { discovered.add(dev) }
                                onDeviceFound(dev)
                            }
                        }
                    )
                }
                tasks.awaitAll()
            }
        }

        discovered
    }

    private fun guessDeviceName(ip: String, port: Int): String {
        return try {
            val addr = InetAddress.getByName(ip)
            val host = addr.canonicalHostName
            if (host != ip && host.isNotBlank()) {
                host.replace(".local", "").replace(".lan", "")
            } else {
                if (port == 27183) "Android TV (Scrcpy)" else "Android TV ($ip)"
            }
        } catch (_: Exception) {
            "Android TV ($ip)"
        }
    }
}

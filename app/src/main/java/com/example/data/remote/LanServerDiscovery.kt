package com.example.data.remote

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.TimeUnit

data class DiscoveredLanServer(
  val baseUrl: String,
  val serviceName: String,
  val productsCount: Int,
  val latencyMs: Long,
)

class LanServerDiscovery(private val context: Context? = null) {
  private val probeClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(280, TimeUnit.MILLISECONDS)
    .readTimeout(450, TimeUnit.MILLISECONDS)
    .writeTimeout(300, TimeUnit.MILLISECONDS)
    .build()

  suspend fun discoverServers(port: Int = ServerJsonParser.DEFAULT_PORT): List<DiscoveredLanServer> =
    withContext(Dispatchers.IO) {
      val localIps = detectLocalIpv4Addresses()
      val candidateUrls = linkedSetOf<String>()

      for (ip in localIps) {
        val parts = ip.split(".")
        if (parts.size == 4) {
          val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
          // Prioritize common server host numbers, then scan entire /24
          val prioritized = listOf(1, 2, 100, 101, 102, 50, 10, 20)
          prioritized.forEach { host -> candidateUrls.add("http://$prefix.$host:$port") }
          for (host in 1..254) {
            val candidateIp = "$prefix.$host"
            if (candidateIp != ip) {
              candidateUrls.add("http://$candidateIp:$port")
            }
          }
        }
      }
      // Emulator host alias fallback
      candidateUrls.add("http://10.0.2.2:$port")

      val semaphore = Semaphore(48)
      val found = coroutineScope {
        candidateUrls.map { baseUrl ->
          async {
            semaphore.withPermit {
              probeHealth(baseUrl)
            }
          }
        }.awaitAll().filterNotNull()
      }

      found.distinctBy { it.baseUrl }.sortedBy { it.latencyMs }
    }

  suspend fun probeHealth(rawUrl: String): DiscoveredLanServer? = withContext(Dispatchers.IO) {
    val baseUrl = ServerJsonParser.normalizeServerUrl(rawUrl) ?: return@withContext null
    runCatching {
      val start = System.currentTimeMillis()
      val request = Request.Builder().url("$baseUrl/health").get().build()
      probeClient.newCall(request).execute().use { resp ->
        if (!resp.isSuccessful) return@runCatching null
        val body = resp.body?.string().orEmpty()
        val health = ServerJsonParser.parseHealth(body)
        if (!health.status.equals("ok", ignoreCase = true) && health.service.isBlank()) {
          return@runCatching null
        }
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        DiscoveredLanServer(
          baseUrl = baseUrl,
          serviceName = health.service.ifBlank { "Nexo Contable Pro Server" },
          productsCount = health.productsCount,
          latencyMs = elapsed,
        )
      }
    }.getOrNull()
  }

  private fun detectLocalIpv4Addresses(): List<String> {
    val result = linkedSetOf<String>()
    runCatching {
      val cm = context?.getSystemService(ConnectivityManager::class.java)
      val activeNet = cm?.activeNetwork
      val linkProps = if (activeNet != null) cm.getLinkProperties(activeNet) else null
      linkProps?.linkAddresses?.forEach { linkAddr ->
        val addr = linkAddr.address
        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
          addr.hostAddress?.let { result.add(it) }
        }
      }
    }
    runCatching {
      val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
      for (iface in interfaces) {
        if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
        val addrs = Collections.list(iface.inetAddresses)
        for (addr in addrs) {
          if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
            addr.hostAddress?.let { result.add(it) }
          }
        }
      }
    }
    return result.toList()
  }
}

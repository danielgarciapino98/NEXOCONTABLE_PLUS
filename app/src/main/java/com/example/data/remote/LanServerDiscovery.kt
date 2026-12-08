package com.example.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.URL
import java.util.Collections
import java.util.concurrent.TimeUnit

data class DiscoveredLanServer(
  val baseUrl: String,
  val serviceName: String,
  val productsCount: Int,
  val latencyMs: Long,
)

internal object LanNetworkHelper {
  fun isPrivateLanIpv4(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val parts = host.trim().split(".")
    if (parts.size != 4) return false
    val b0 = parts[0].toIntOrNull() ?: return false
    val b1 = parts[1].toIntOrNull() ?: return false
    val b2 = parts[2].toIntOrNull() ?: return false
    val b3 = parts[3].toIntOrNull() ?: return false
    if (b0 !in 0..255 || b1 !in 0..255 || b2 !in 0..255 || b3 !in 0..255) return false
    return when {
      b0 == 10 -> true
      b0 == 192 && b1 == 168 -> true
      b0 == 172 && b1 in 16..31 -> true
      b0 == 169 && b1 == 254 -> true
      else -> false
    }
  }

  fun findWifiOrEthernetNetwork(context: Context?, targetHost: String? = null): Network? {
    if (context == null) return null
    return runCatching {
      val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching null
      val candidates = cm.allNetworks.filter { net ->
        val caps = cm.getNetworkCapabilities(net) ?: return@filter false
        (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
          caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
          !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
          hasSiteLocalIpv4(cm, net)
      }
      if (candidates.isEmpty()) return@runCatching null

      val targetPrefix = targetHost?.trim()?.split(".")?.takeIf { it.size == 4 }
        ?.let { "${it[0]}.${it[1]}.${it[2]}." }
      if (targetPrefix != null) {
        candidates.firstOrNull { net -> hasMatchingPrefixIpv4(cm, net, targetPrefix) }?.let {
          return@runCatching it
        }
      }

      val active = cm.activeNetwork
      if (active != null && active in candidates) {
        return@runCatching active
      }

      candidates.firstOrNull { net ->
        cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
      } ?: candidates.firstOrNull()
    }.getOrNull()
  }

  fun isActiveNetworkDifferent(context: Context?, targetNetwork: Network?): Boolean {
    if (context == null || targetNetwork == null) return false
    return runCatching {
      val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching false
      cm.activeNetwork != targetNetwork
    }.getOrDefault(false)
  }

  private fun hasSiteLocalIpv4(cm: ConnectivityManager, net: Network): Boolean {
    val props = cm.getLinkProperties(net) ?: return false
    return props.linkAddresses.any { linkAddr ->
      val addr = linkAddr.address
      addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress
    }
  }

  private fun hasMatchingPrefixIpv4(cm: ConnectivityManager, net: Network, prefix: String): Boolean {
    val props = cm.getLinkProperties(net) ?: return false
    return props.linkAddresses.any { linkAddr ->
      val addr = linkAddr.address
      addr is Inet4Address && (addr.hostAddress?.startsWith(prefix) == true)
    }
  }
}

class LanServerDiscovery(private val context: Context? = null) {
  private val baseProbeClient: OkHttpClient = OkHttpClient.Builder()
    .proxy(Proxy.NO_PROXY)
    .connectTimeout(900, TimeUnit.MILLISECONDS)
    .readTimeout(1500, TimeUnit.MILLISECONDS)
    .writeTimeout(900, TimeUnit.MILLISECONDS)
    .build()

  private val plainProbeClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(900, TimeUnit.MILLISECONDS)
    .readTimeout(1500, TimeUnit.MILLISECONDS)
    .writeTimeout(900, TimeUnit.MILLISECONDS)
    .build()

  suspend fun discoverServers(
    port: Int = ServerJsonParser.DEFAULT_PORT,
    hintUrls: List<String> = emptyList(),
  ): List<DiscoveredLanServer> = withContext(Dispatchers.IO) {
    val lanNet = LanNetworkHelper.findWifiOrEthernetNetwork(context)
    val lanClient = if (lanNet != null) {
      baseProbeClient.newBuilder().socketFactory(lanNet.socketFactory).build()
    } else {
      baseProbeClient
    }
    val localIps = detectLocalIpv4Addresses()

    // 1. Fast path: UDP broadcast on 8788 + hint URLs + emulator host
    val udpUrls = probeUdpDiscovery(localIps, lanNet)
    val fastCandidates = linkedSetOf<String>()
    (hintUrls + udpUrls).forEach { raw ->
      ServerJsonParser.normalizeServerUrl(raw)?.let { fastCandidates.add(it) }
    }
    fastCandidates.add("http://10.0.2.2:$port")

    if (fastCandidates.isNotEmpty()) {
      val defaultFound = probeCandidates(fastCandidates, baseProbeClient, concurrency = 8)
      if (defaultFound.isNotEmpty()) {
        return@withContext defaultFound.distinctBy { it.baseUrl }.sortedBy { it.latencyMs }
      }
      val plainFound = probeCandidates(fastCandidates, plainProbeClient, concurrency = 8)
      if (plainFound.isNotEmpty()) {
        return@withContext plainFound.distinctBy { it.baseUrl }.sortedBy { it.latencyMs }
      }
      if (lanNet != null) {
        val lanFound = probeCandidates(fastCandidates, lanClient, concurrency = 8)
        if (lanFound.isNotEmpty()) {
          return@withContext lanFound.distinctBy { it.baseUrl }.sortedBy { it.latencyMs }
        }
      }
    }

    // 2. Gentle fallback: scan the active Wi-Fi /24 subnet on the server port (no double retries)
    val subnetCandidates = buildSubnetCandidates(port = port, localIps = localIps)
    if (subnetCandidates.isEmpty()) return@withContext emptyList()
    val subnetFound = probeCandidates(subnetCandidates, baseProbeClient, concurrency = 16)
    val effectiveFound = when {
      subnetFound.isNotEmpty() -> subnetFound
      else -> {
        val plainSubnet = probeCandidates(subnetCandidates, plainProbeClient, concurrency = 16)
        if (plainSubnet.isNotEmpty() || lanNet == null) plainSubnet
        else probeCandidates(subnetCandidates, lanClient, concurrency = 16)
      }
    }
    effectiveFound
      .distinctBy { it.baseUrl }
      .sortedBy { it.latencyMs }
  }

  private fun buildSubnetCandidates(port: Int, localIps: List<String>): Set<String> {
    val candidateUrls = linkedSetOf<String>()
    for (ip in localIps) {
      val parts = ip.split(".")
      if (parts.size == 4) {
        val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
        val prioritized = listOf(1, 2, 100, 101, 102, 103, 104, 105, 50, 10, 20)
        prioritized.forEach { host ->
          val candidateIp = "$prefix.$host"
          if (candidateIp != ip) candidateUrls.add("http://$candidateIp:$port")
        }
        for (host in 1..254) {
          val candidateIp = "$prefix.$host"
          if (candidateIp != ip) candidateUrls.add("http://$candidateIp:$port")
        }
      }
    }
    return candidateUrls
  }

  private suspend fun probeCandidates(
    candidateUrls: Set<String>,
    client: OkHttpClient,
    concurrency: Int,
  ): List<DiscoveredLanServer> = coroutineScope {
    val semaphore = Semaphore(concurrency)
    candidateUrls.map { baseUrl ->
      async {
        semaphore.withPermit {
          executeProbe(client, baseUrl)
        }
      }
    }.awaitAll().filterNotNull()
  }

  suspend fun probeHealth(rawUrl: String): DiscoveredLanServer? = withContext(Dispatchers.IO) {
    val baseUrl = ServerJsonParser.normalizeServerUrl(rawUrl) ?: return@withContext null
    val host = runCatching { java.net.URI(baseUrl).host }.getOrNull()
    val lanNet = if (LanNetworkHelper.isPrivateLanIpv4(host)) {
      LanNetworkHelper.findWifiOrEthernetNetwork(context, host)
    } else null

    executeProbe(baseProbeClient, baseUrl)
      ?: executeProbe(plainProbeClient, baseUrl)
      ?: executeProbeHttpUrlConnection(baseUrl, network = null)
      ?: lanNet?.let { executeProbeHttpUrlConnection(baseUrl, network = it) }
  }

  private fun executeProbe(client: OkHttpClient, baseUrl: String): DiscoveredLanServer? {
    return runCatching {
      val start = System.currentTimeMillis()
      val request = Request.Builder().url("$baseUrl/health").get().build()
      client.newCall(request).execute().use { resp ->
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

  private fun executeProbeHttpUrlConnection(baseUrl: String, network: Network?): DiscoveredLanServer? {
    return runCatching {
      val start = System.currentTimeMillis()
      val url = URL("$baseUrl/health")
      val conn = (if (network != null) {
        network.openConnection(url, Proxy.NO_PROXY)
      } else {
        url.openConnection(Proxy.NO_PROXY)
      }) as HttpURLConnection
      try {
        conn.requestMethod = "GET"
        conn.connectTimeout = 700
        conn.readTimeout = 1000
        conn.useCaches = false
        if (conn.responseCode !in 200..299) return@runCatching null
        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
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
      } finally {
        conn.disconnect()
      }
    }.getOrNull()
  }

  private fun probeUdpDiscovery(localIps: List<String>, lanNet: Network?): List<String> {
    val discovered = linkedSetOf<String>()
    val multicastLock = runCatching {
      val wifiMgr = context?.applicationContext?.getSystemService(WifiManager::class.java)
      wifiMgr?.createMulticastLock("nexo_lan_discovery")?.apply {
        setReferenceCounted(false)
        acquire()
      }
    }.getOrNull()
    try {
      sendAndReceiveUdp(localIps, lanNet, discovered)
      if (discovered.isEmpty() && lanNet != null) {
        sendAndReceiveUdp(localIps, null, discovered)
      }
    } finally {
      runCatching {
        if (multicastLock?.isHeld == true) multicastLock.release()
      }
    }
    return discovered.toList()
  }

  private fun sendAndReceiveUdp(
    localIps: List<String>,
    lanNet: Network?,
    discovered: MutableSet<String>,
  ) {
    runCatching {
      DatagramSocket().use { sock ->
        if (lanNet != null) {
          runCatching { lanNet.bindSocket(sock) }
        }
        sock.broadcast = true
        sock.soTimeout = 550
        val payload = "NEXO_PRO_DISCOVER_V1".toByteArray(Charsets.UTF_8)
        val targets = linkedSetOf("255.255.255.255")
        localIps.forEach { ip ->
          val parts = ip.split(".")
          if (parts.size == 4) targets.add("${parts[0]}.${parts[1]}.${parts[2]}.255")
        }
        targets.forEach { bcast ->
          runCatching {
            val packet = DatagramPacket(payload, payload.size, InetAddress.getByName(bcast), 8788)
            sock.send(packet)
          }
        }
        val buf = ByteArray(1024)
        val deadline = System.currentTimeMillis() + 600L
        while (System.currentTimeMillis() < deadline) {
          val reply = DatagramPacket(buf, buf.size)
          val got = runCatching {
            sock.receive(reply)
            String(reply.data, 0, reply.length, Charsets.UTF_8).trim()
          }.getOrNull() ?: break
          runCatching {
            val obj = JSONObject(got)
            val host = obj.optString("host").ifBlank { reply.address?.hostAddress.orEmpty() }
            val port = obj.optInt("port", ServerJsonParser.DEFAULT_PORT)
            if (host.isNotBlank()) {
              discovered.add("http://$host:$port")
            }
          }
        }
      }
    }
  }

  fun detectLocalIpv4Addresses(): List<String> {
    val result = linkedSetOf<String>()
    runCatching {
      val cm = context?.getSystemService(ConnectivityManager::class.java)
      if (cm != null) {
        cm.allNetworks.forEach { net ->
          val caps = cm.getNetworkCapabilities(net) ?: return@forEach
          val isLan = (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
          if (isLan) {
            cm.getLinkProperties(net)?.linkAddresses?.forEach { linkAddr ->
              val addr = linkAddr.address
              if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                addr.hostAddress?.let { result.add(it) }
              }
            }
          }
        }
        if (result.isEmpty()) {
          val activeNet = cm.activeNetwork
          val caps = if (activeNet != null) cm.getNetworkCapabilities(activeNet) else null
          if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
          ) {
            cm.getLinkProperties(activeNet)?.linkAddresses?.forEach { linkAddr ->
              val addr = linkAddr.address
              if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                addr.hostAddress?.let { result.add(it) }
              }
            }
          }
        }
      }
    }
    runCatching {
      val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
      val skippedPrefixes = listOf("tun", "tap", "ppp", "rmnet", "ccmni", "pdp", "dummy", "lo")
      for (iface in interfaces) {
        if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
        val nameLower = iface.name.orEmpty().lowercase()
        if (skippedPrefixes.any { nameLower.startsWith(it) }) continue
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

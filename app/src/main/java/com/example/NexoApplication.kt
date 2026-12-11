package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.example.core.AppUpdateManager
import com.example.core.LocalImageStore
import com.example.data.local.NexoDatabase
import com.example.data.local.ServerPreferences
import com.example.data.local.SessionPreferences
import com.example.data.pdf.PdfGenerator
import com.example.data.remote.LanNetworkHelper
import com.example.data.remote.LanServerDiscovery
import com.example.data.remote.NexoApiClient
import com.example.data.remote.NexoSyncManager
import com.example.data.repository.NexoRepository
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
  val database: NexoDatabase by lazy { NexoDatabase.build(application) }
  val sessionPreferences: SessionPreferences by lazy { SessionPreferences(application) }
  val serverPreferences: ServerPreferences by lazy { ServerPreferences(application) }
  val apiClient: NexoApiClient by lazy { NexoApiClient(context = application) }
  val lanDiscovery: LanServerDiscovery by lazy { LanServerDiscovery(application) }
  val imageStore: LocalImageStore by lazy { LocalImageStore(application) }
  val repository: NexoRepository by lazy {
    NexoRepository(database, sessionPreferences)
  }
  val syncManager: NexoSyncManager by lazy {
    NexoSyncManager(apiClient, lanDiscovery, serverPreferences, repository)
  }
  val pdfGenerator: PdfGenerator by lazy { PdfGenerator(application) }
  val appUpdateManager: AppUpdateManager by lazy { AppUpdateManager() }
}

class NexoApplication : Application(), ImageLoaderFactory {
  lateinit var container: AppContainer
    private set

  private val baseImageClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(5, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .build()
  }

  private val noProxyImageClient: OkHttpClient by lazy {
    baseImageClient.newBuilder()
      .proxy(Proxy.NO_PROXY)
      .build()
  }

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
  }

  override fun newImageLoader(): ImageLoader {
    val appContext = this
    val lanAwareFactory = Call.Factory { request: Request ->
      val host = request.url.host
      val isPrivateLan = LanNetworkHelper.isPrivateLanIpv4(host)
      val isLocal = isPrivateLan ||
        host == "127.0.0.1" ||
        host.equals("localhost", ignoreCase = true)
      val lanNet = if (isPrivateLan) {
        LanNetworkHelper.findWifiOrEthernetNetwork(appContext, host)
      } else {
        null
      }
      val client = when {
        lanNet != null && LanNetworkHelper.isActiveNetworkDifferent(appContext, lanNet) -> {
          noProxyImageClient.newBuilder()
            .socketFactory(lanNet.socketFactory)
            .build()
        }
        isLocal -> noProxyImageClient
        else -> baseImageClient
      }
      val primaryCall = client.newCall(request)
      if (lanNet != null && client === noProxyImageClient) {
        object : Call by primaryCall {
          private fun createFallbackCall(): Call =
            noProxyImageClient.newBuilder()
              .socketFactory(lanNet.socketFactory)
              .build()
              .newCall(request)

          override fun execute(): Response {
            return try {
              primaryCall.execute()
            } catch (_: IOException) {
              createFallbackCall().execute()
            }
          }

          override fun enqueue(responseCallback: Callback) {
            primaryCall.enqueue(object : Callback {
              override fun onFailure(call: Call, e: IOException) {
                createFallbackCall().enqueue(responseCallback)
              }

              override fun onResponse(call: Call, response: Response) {
                responseCallback.onResponse(call, response)
              }
            })
          }
        }
      } else {
        primaryCall
      }
    }
    return ImageLoader.Builder(this)
      .callFactory(lanAwareFactory)
      .crossfade(false)
      .build()
  }
}

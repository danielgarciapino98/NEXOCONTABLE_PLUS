package com.example

import android.app.Application
import com.example.core.AppUpdateManager
import com.example.core.LicenseCodeVault
import com.example.core.LicenseVerifier
import com.example.core.LocalImageStore
import com.example.data.backup.BackupManager
import com.example.data.local.NexoDatabase
import com.example.data.local.ServerPreferences
import com.example.data.local.SessionPreferences
import com.example.data.pdf.PdfGenerator
import com.example.data.remote.LanServerDiscovery
import com.example.data.remote.NexoApiClient
import com.example.data.remote.NexoSyncManager
import com.example.data.repository.NexoRepository

class AppContainer(application: Application) {
  val database: NexoDatabase by lazy { NexoDatabase.build(application) }
  val sessionPreferences: SessionPreferences by lazy { SessionPreferences(application) }
  val serverPreferences: ServerPreferences by lazy { ServerPreferences(application) }
  val apiClient: NexoApiClient by lazy { NexoApiClient() }
  val lanDiscovery: LanServerDiscovery by lazy { LanServerDiscovery(application) }
  val licenseVerifier: LicenseVerifier by lazy { LicenseVerifier() }
  val licenseVault: LicenseCodeVault by lazy { LicenseCodeVault(application) }
  val imageStore: LocalImageStore by lazy { LocalImageStore(application) }
  val repository: NexoRepository by lazy {
    NexoRepository(database, sessionPreferences, licenseVerifier, licenseVault)
  }
  val syncManager: NexoSyncManager by lazy {
    NexoSyncManager(apiClient, lanDiscovery, serverPreferences, repository)
  }
  val backupManager: BackupManager by lazy { BackupManager(database, imageStore, application) }
  val pdfGenerator: PdfGenerator by lazy { PdfGenerator(application) }
  val appUpdateManager: AppUpdateManager by lazy { AppUpdateManager() }
}

class NexoApplication : Application() {
  lateinit var container: AppContainer
    private set

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
  }
}

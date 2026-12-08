package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.BuildConfig
import com.example.core.AppUpdateManager
import com.example.core.AppUpdateUiState
import com.example.core.DashboardPeriod
import com.example.core.Formatters
import com.example.core.LicenseCodeVault
import com.example.core.LicenseReserveState
import com.example.core.LicenseStatus
import com.example.core.NexoNotificationHelper
import com.example.core.PartialCutDraft
import com.example.core.ServerUiLabels
import com.example.core.TicketPrinter
import com.example.core.LocalImageStore
import com.example.data.backup.BackupManager
import com.example.data.backup.BackupPreview
import com.example.data.local.AlertPrefsState
import com.example.data.local.BusinessConfigEntity
import com.example.data.local.CashAuditEntity
import com.example.data.local.CashDenominationEntity
import com.example.data.local.CashMovementEntity
import com.example.data.local.ExpenseCategory
import com.example.data.local.ExpenseEntity
import com.example.data.local.InventoryAuditWithItems
import com.example.data.local.InventoryMovementEntity
import com.example.data.local.MovementType
import com.example.data.local.PaymentAccountEntity
import com.example.data.local.PaymentMethod
import com.example.data.local.PrinterTextEncoding
import com.example.data.local.ProductEntity
import com.example.data.local.PurchaseWithItems
import com.example.data.local.SaleEntity
import com.example.data.local.SaleItemEntity
import com.example.data.local.SaleWithItems
import com.example.data.local.ServerSessionConfig
import com.example.data.local.UserAccountEntity
import com.example.data.local.WorkShiftEntity
import com.example.data.pdf.PdfGenerator
import com.example.data.pdf.ReportPayload
import com.example.data.pdf.ReportType
import com.example.data.remote.DiscoveredLanServer
import com.example.data.remote.NexoSyncManager
import com.example.data.remote.ServerAssignmentDto
import com.example.data.remote.ServerCashRegisterDto
import com.example.data.remote.ServerConnectionStatus
import com.example.data.remote.ServerOverviewDto
import com.example.data.remote.ServerPermissionDto
import com.example.data.remote.ServerRoleDto
import com.example.data.remote.ServerSyncSnapshot
import com.example.data.remote.ServerUserDto
import com.example.data.repository.CashAuditSnapshot
import com.example.data.repository.CashSummary
import com.example.data.repository.InventoryAuditDraftLine
import com.example.data.repository.NexoRepository
import com.example.data.repository.PurchaseCartLine
import com.example.data.repository.SaleCartLine
import com.example.data.repository.SaleReturnLine
import com.example.data.repository.ShiftStockAdjustment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets

sealed interface AuthGateState {
  data object Loading : AuthGateState
  data object NeedsServerPairing : AuthGateState
  data object NeedsSetup : AuthGateState
  data class NeedsLogin(
    val businessName: String,
    val ownerName: String,
    val usernameHint: String = "admin",
    val serverBaseUrl: String = "",
  ) : AuthGateState {
    val isServerLogin: Boolean get() = serverBaseUrl.isNotBlank()
  }
  data class NeedsServerOnboarding(
    val serverBaseUrl: String,
    val currentUsername: String,
    val currentDisplayName: String,
    val businessName: String,
    val ownerName: String,
    val currencyCode: String,
    val currencySymbol: String,
  ) : AuthGateState
  data class Authenticated(
    val username: String,
    val role: String = "ADMIN",
    val displayName: String = username,
    val permissions: List<String> = emptyList(),
    val isServerMode: Boolean = false,
  ) : AuthGateState {
    val isSeller: Boolean
      get() = if (isServerMode) {
        !isAdmin && role.equals("SELLER", ignoreCase = true)
      } else {
        role.equals("SELLER", ignoreCase = true)
      }
    val isAdmin: Boolean
      get() = if (isServerMode) {
        "business.admin" in permissions ||
          role.equals("OWNER", ignoreCase = true) ||
          role.equals("ADMIN", ignoreCase = true)
      } else {
        !role.equals("SELLER", ignoreCase = true)
      }

    fun hasPermission(code: String): Boolean {
      if (!isServerMode) {
        return if (isAdmin) true else code in setOf(
          "catalog.read",
          "sales.create",
          "expenses.create",
          "cash.operate",
          "reports.read.own",
          "sync.use",
        )
      }
      return "business.admin" in permissions || code in permissions
    }
  }
}

data class NexoAppState(
  val authState: AuthGateState = AuthGateState.Loading,
  val config: BusinessConfigEntity? = null,
  val users: List<UserAccountEntity> = emptyList(),
  val licenseStatus: LicenseStatus = LicenseStatus.Trial(0L, 0L, 7),
  val products: List<ProductEntity> = emptyList(),
  val movements: List<InventoryMovementEntity> = emptyList(),
  val sales: List<SaleWithItems> = emptyList(),
  val purchases: List<PurchaseWithItems> = emptyList(),
  val expenses: List<ExpenseEntity> = emptyList(),
  val cashMovements: List<CashMovementEntity> = emptyList(),
  val cashSummary: CashSummary = CashSummary(0L, 0L, 0L, 0L, 0L, 0L),
  val paymentAccounts: List<PaymentAccountEntity> = emptyList(),
  val cashDenominations: List<CashDenominationEntity> = emptyList(),
  val cashAudits: List<CashAuditEntity> = emptyList(),
  val inventoryAudits: List<InventoryAuditWithItems> = emptyList(),
  val savedCategories: List<String> = emptyList(),
  val archivedProducts: List<ProductEntity> = emptyList(),
  val alertedLowStockIds: Set<Long> = emptySet(),
  val alertPrefsState: AlertPrefsState = AlertPrefsState(),
  val systemNotificationsEnabled: Boolean = true,
  val notificationPermissionRequested: Boolean = false,
  val workShifts: List<WorkShiftEntity> = emptyList(),
  val isServerMode: Boolean = false,
  val serverBaseUrl: String = "",
  val connectionStatus: ServerConnectionStatus = ServerConnectionStatus.DISCONNECTED,
  val isSyncing: Boolean = false,
  val isScanningLan: Boolean = false,
  val discoveredServers: List<DiscoveredLanServer> = emptyList(),
  val pendingSyncCount: Int = 0,
  val warehouseStockByProductId: Map<Long, Double> = emptyMap(),
  val myAssignedStockByProductId: Map<Long, Double> = emptyMap(),
  val cashRegisters: List<ServerCashRegisterDto> = emptyList(),
  val activeRegisterId: Long? = null,
  val serverUsers: List<ServerUserDto> = emptyList(),
  val serverRoles: List<ServerRoleDto> = emptyList(),
  val serverPermissions: List<ServerPermissionDto> = emptyList(),
  val serverAssignments: List<ServerAssignmentDto> = emptyList(),
  val serverOverview: ServerOverviewDto? = null,
  val lastSyncError: String? = null,
) {
  val isSeller: Boolean get() = (authState as? AuthGateState.Authenticated)?.isSeller == true
  val isAdmin: Boolean get() = (authState as? AuthGateState.Authenticated)?.isAdmin ?: true
  fun hasPermission(code: String): Boolean =
    (authState as? AuthGateState.Authenticated)?.hasPermission(code) == true
  val canSell: Boolean get() = hasPermission("sales.create")
  val canCreateExpense: Boolean get() = hasPermission("expenses.create")
  val canOperateCash: Boolean get() = hasPermission("cash.operate") || hasPermission("sales.create")
  val canCloseSelfShift: Boolean get() = hasPermission("shifts.close.self") || hasPermission("business.admin") || (!isServerMode && isAdmin)
  val canCloseGlobal: Boolean get() = hasPermission("cash.close") || (!isServerMode && isAdmin)
  val canReadCatalog: Boolean get() = hasPermission("catalog.read") || !isServerMode
  val canManageCatalog: Boolean get() = hasPermission("catalog.write") || (!isServerMode && isAdmin)
  val canReadWarehouse: Boolean get() = hasPermission("warehouse.read") || (!isServerMode && isAdmin)
  val canWriteWarehouse: Boolean get() = hasPermission("warehouse.write") || (!isServerMode && isAdmin)
  val canAssignInventory: Boolean get() = hasPermission("inventory.assign") || (!isServerMode && isAdmin)
  val canManageUsers: Boolean get() = hasPermission("users.manage") || (!isServerMode && isAdmin)
  val canManageRoles: Boolean get() = hasPermission("roles.manage")
  val canReadAllReports: Boolean get() = hasPermission("reports.read.all") || (!isServerMode && isAdmin)
  val canViewInventoryTab: Boolean get() = canReadWarehouse || canManageCatalog || canAssignInventory || (!isServerMode && isAdmin)
  val canViewFinanceTab: Boolean get() = canCreateExpense || canWriteWarehouse || (!isServerMode && isAdmin)
  val hasMovements: Boolean
    get() = sales.isNotEmpty() || purchases.isNotEmpty() || expenses.isNotEmpty() ||
      movements.isNotEmpty() || cashMovements.isNotEmpty()
}

data class SaleCartEntry(
  val product: ProductEntity,
  val quantity: Double,
)

data class SaleCartTab(
  val id: Int,
  val clientNumber: Int = id,
  val label: String,
  val items: List<SaleCartEntry> = emptyList(),
)

data class PurchaseCartEntry(
  val product: ProductEntity,
  val quantity: Double,
  val unitCostCents: Long,
)

class NexoViewModel(
  private val repository: NexoRepository,
  private val backupManager: BackupManager,
  private val pdfGenerator: PdfGenerator,
  private val imageStore: LocalImageStore,
  private val licenseVault: LicenseCodeVault? = null,
  private val appUpdateManager: AppUpdateManager? = null,
  private val syncManager: NexoSyncManager? = null,
) : ViewModel() {

  init {
    viewModelScope.launch {
      runCatching { repository.syncObservedTime() }
      syncManager?.let { manager ->
        val cfg = runCatching { manager.sessionFlow.first() }.getOrNull()
        if (cfg != null && cfg.isAuthenticated) {
          if (!cfg.pendingInitialSetup) {
            manager.startPeriodicSyncIfNeeded()
          }
          runCatching { manager.pullAll() }
        }
      }
    }
  }

  private val baseDataFlow = combine(
    repository.businessConfigFlow,
    repository.loggedInUsernameFlow,
    repository.productsFlow,
    repository.movementsFlow,
    repository.usersFlow,
  ) { config, username, products, movements, users ->
    Penta(config, username, products, movements, users)
  }

  private val financeDataFlow = combine(
    repository.salesFlow,
    repository.purchasesFlow,
    repository.expensesFlow,
    repository.cashMovementsFlow,
    repository.maxObservedTimeMsFlow,
  ) { sales, purchases, expenses, cash, maxObservedMs ->
    Penta(sales, purchases, expenses, cash, maxObservedMs)
  }

  private val auditDataFlow = combine(
    repository.paymentAccountsFlow,
    repository.cashDenominationsFlow,
    repository.cashAuditsFlow,
    repository.inventoryAuditsFlow,
    repository.savedCategoriesFlow,
  ) { accounts, denoms, cashAudits, invAudits, savedCats ->
    Penta(accounts, denoms, cashAudits, invAudits, savedCats)
  }

  private val licenseStateFlow: Flow<LicenseReserveState> =
    licenseVault?.state ?: flowOf(LicenseReserveState())

  private val clockFlow: Flow<Long> = flow {
    while (true) {
      emit(System.currentTimeMillis())
      delay(60L * 60_000L)
    }
  }

  private val alertPrefsCombinedFlow = combine(
    repository.alertPrefsStateFlow,
    repository.systemNotificationsEnabledFlow,
    repository.notificationPermissionRequestedFlow,
    repository.workShiftsFlow,
  ) { alertPrefs, sysNotifEnabled, permRequested, shifts ->
    Quad(alertPrefs, sysNotifEnabled, permRequested, shifts)
  }

  private val runtimeMetaFlow = combine(
    licenseStateFlow,
    clockFlow,
    repository.archivedProductsFlow,
    repository.alertedLowStockIdsFlow,
    alertPrefsCombinedFlow,
  ) { _, nowMs, archived, alertedIds, alertQuad ->
    Penta(nowMs, archived, alertedIds, alertQuad.first, Triple(alertQuad.second, alertQuad.third, alertQuad.fourth))
  }

  val ticketPrinterMac: StateFlow<String?> = repository.ticketPrinterMacFlow.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5000),
    initialValue = null,
  )

  val printerPaperWidthMm: StateFlow<Int> = repository.printerPaperWidthMmFlow.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5000),
    initialValue = 58,
  )

  val printerEncoding: StateFlow<PrinterTextEncoding> = repository.printerEncodingFlow.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5000),
    initialValue = PrinterTextEncoding.PC858,
  )

  val activeShift: StateFlow<WorkShiftEntity?> = repository.activeShiftFlow.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5000),
    initialValue = null,
  )

  val workShifts: StateFlow<List<WorkShiftEntity>> = repository.workShiftsFlow.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5000),
    initialValue = emptyList(),
  )

  val licenseReserve: StateFlow<LicenseReserveState> = licenseVault?.state
    ?: MutableStateFlow(LicenseReserveState()).asStateFlow()

  private val serverStage1Flow: Flow<ServerSyncSnapshot> = if (syncManager == null) {
    flowOf(ServerSyncSnapshot())
  } else {
    val core = combine(
      syncManager.sessionFlow,
      syncManager.connectionStatus,
      syncManager.isSyncing,
      syncManager.isScanningLan,
      syncManager.discoveredServers,
    ) { sess, conn, syncing, scanning, discovered ->
      ServerSyncSnapshot(
        session = sess,
        connectionStatus = conn,
        isSyncing = syncing,
        isScanningLan = scanning,
        discoveredServers = discovered,
      )
    }
    val stockAndCash = combine(
      syncManager.warehouseStock,
      syncManager.myAssignedStock,
      syncManager.cashRegisters,
      syncManager.pendingOpsFlow,
      syncManager.lastSyncError,
    ) { wh, mine, regs, ops, err ->
      Penta(wh, mine, regs, ops.size, err)
    }
    val adminData = combine(
      syncManager.serverUsers,
      syncManager.serverRoles,
      syncManager.serverPermissions,
      syncManager.serverAssignments,
      syncManager.serverOverview,
    ) { users, roles, perms, assigns, overview ->
      Penta(users, roles, perms, assigns, overview)
    }
    combine(core, stockAndCash, adminData) { c, sc, ad ->
      c.copy(
        warehouseStockByProductId = sc.first,
        myAssignedStockByProductId = sc.second,
        cashRegisters = sc.third,
        pendingOpsCount = sc.fourth,
        lastSyncError = sc.fifth,
        serverUsers = ad.first,
        serverRoles = ad.second,
        serverPermissions = ad.third,
        serverAssignments = ad.fourth,
        serverOverview = ad.fifth,
      )
    }
  }

  val appState: StateFlow<NexoAppState> = combine(
    baseDataFlow,
    financeDataFlow,
    auditDataFlow,
    runtimeMetaFlow,
    serverStage1Flow,
  ) { base, fin, aud, runtimeMeta, srv ->
    val config = base.first
    val loggedUser = base.second
    val users = base.fifth
    val session = srv.session
    val inServerMode = syncManager != null

    val authState = if (inServerMode) {
      when {
        !session.isPaired -> AuthGateState.NeedsServerPairing
        !session.isAuthenticated -> AuthGateState.NeedsLogin(
          businessName = config?.businessName ?: "Nexo Contable Pro",
          ownerName = config?.ownerName ?: "Servidor LAN",
          usernameHint = "",
          serverBaseUrl = session.serverBaseUrl,
        )
        session.pendingInitialSetup -> AuthGateState.NeedsServerOnboarding(
          serverBaseUrl = session.serverBaseUrl,
          currentUsername = session.username,
          currentDisplayName = session.displayName.ifBlank { session.username },
          businessName = config?.businessName ?: "",
          ownerName = config?.ownerName ?: session.displayName,
          currencyCode = config?.currencyCode ?: "CUP",
          currencySymbol = config?.currencySymbol ?: "CUP ",
        )
        else -> AuthGateState.Authenticated(
          username = session.username,
          role = session.userRole.ifBlank { "SELLER" },
          displayName = session.displayName.ifBlank { session.username },
          permissions = session.permissions,
          isServerMode = true,
        )
      }
    } else {
      val activeAccount = loggedUser?.let { uname ->
        users.firstOrNull { it.username.equals(uname, ignoreCase = true) && it.isActive }
      }
      val loginHint = users.firstOrNull { it.role.equals("ADMIN", ignoreCase = true) && it.isActive }?.username
        ?: users.firstOrNull { it.isActive }?.username
        ?: "admin"
      when {
        config == null -> AuthGateState.NeedsSetup
        loggedUser.isNullOrBlank() || activeAccount == null ->
          AuthGateState.NeedsLogin(config.businessName, config.ownerName, loginHint)
        else -> AuthGateState.Authenticated(
          username = activeAccount.username,
          role = activeAccount.role,
          displayName = activeAccount.displayName.ifBlank { activeAccount.username },
          permissions = emptyList(),
          isServerMode = false,
        )
      }
    }

    val licenseStatus = if (inServerMode) {
      LicenseStatus.Active(
        payload = com.example.core.LicensePayload(
          version = 1,
          licenseId = "SERVER",
          businessName = config?.businessName.orEmpty(),
          deviceId = "LAN",
          plan = "SERVIDOR_LAN",
          months = 12,
          isMigration = false,
          issuedAt = 0L,
          expiresAt = Long.MAX_VALUE / 2,
        ),
        activatedAt = 0L,
        daysRemaining = 365,
      )
    } else {
      repository.evaluateLicense(
        config = config,
        nowMs = runtimeMeta.first,
        maxObservedPrefMs = fin.fifth,
      )
    }
    val cashSummary = repository.computeCashSummary(fin.fourth)

    NexoAppState(
      authState = authState,
      config = config,
      users = users,
      licenseStatus = licenseStatus,
      products = base.third,
      movements = base.fourth,
      sales = fin.first,
      purchases = fin.second,
      expenses = fin.third,
      cashMovements = fin.fourth,
      cashSummary = cashSummary,
      paymentAccounts = aud.first,
      cashDenominations = aud.second,
      cashAudits = aud.third,
      inventoryAudits = aud.fourth,
      savedCategories = aud.fifth,
      archivedProducts = runtimeMeta.second,
      alertedLowStockIds = runtimeMeta.third,
      alertPrefsState = runtimeMeta.fourth,
      systemNotificationsEnabled = runtimeMeta.fifth.first,
      notificationPermissionRequested = runtimeMeta.fifth.second,
      workShifts = runtimeMeta.fifth.third,
      isServerMode = inServerMode,
      serverBaseUrl = session.serverBaseUrl,
      connectionStatus = srv.connectionStatus,
      isSyncing = srv.isSyncing,
      isScanningLan = srv.isScanningLan,
      discoveredServers = srv.discoveredServers,
      pendingSyncCount = srv.pendingOpsCount,
      warehouseStockByProductId = srv.warehouseStockByProductId,
      myAssignedStockByProductId = srv.myAssignedStockByProductId,
      cashRegisters = srv.cashRegisters,
      activeRegisterId = session.activeRegisterId,
      serverUsers = srv.serverUsers,
      serverRoles = srv.serverRoles,
      serverPermissions = srv.serverPermissions,
      serverAssignments = srv.serverAssignments,
      serverOverview = srv.serverOverview,
      lastSyncError = srv.lastSyncError,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5000),
    initialValue = NexoAppState(),
  )

  private var currentRoute: String = "dashboard"
  private val _scannedInventoryProduct = MutableStateFlow<ProductEntity?>(null)
  val scannedInventoryProduct: StateFlow<ProductEntity?> = _scannedInventoryProduct.asStateFlow()

  private val _scannedCloseProduct = MutableStateFlow<ProductEntity?>(null)
  val scannedCloseProduct: StateFlow<ProductEntity?> = _scannedCloseProduct.asStateFlow()

  fun clearScannedInventoryProduct() {
    _scannedInventoryProduct.value = null
  }

  fun clearScannedCloseProduct() {
    _scannedCloseProduct.value = null
  }

  private val _scannedProductCode = MutableStateFlow<String?>(null)
  val scannedProductCode: StateFlow<String?> = _scannedProductCode.asStateFlow()

  private var purchaseEntryDialogOpen: Boolean = false

  fun setPurchaseEntryDialogOpen(open: Boolean) {
    purchaseEntryDialogOpen = open
    if (!open) _scannedProductCode.value = null
  }

  fun clearScannedProductCode() {
    _scannedProductCode.value = null
  }

  fun setCurrentRoute(route: String) {
    currentRoute = route
  }

  /** Procesa un código leído por la pistola OTG (HID). */
  fun handleHardwareScan(code: String) {
    if (appState.value.authState !is AuthGateState.Authenticated) return
    if (appState.value.isSeller && currentRoute != "sales") return
    val product = appState.value.products.firstOrNull {
      it.code.equals(code, ignoreCase = true)
    }
    if (product != null) {
      when (currentRoute) {
        "sales" -> {
          notify("Producto: ${product.name}")
          addToSaleCart(product)
        }
        "inventory" -> {
          notify("Producto: ${product.name}")
          _scannedInventoryProduct.value = product
        }
        "shift_close" -> {
          notify("Producto: ${product.name}")
          _scannedCloseProduct.value = product
        }
        "finance" -> {
          if (purchaseEntryDialogOpen) {
            notify("Producto: ${product.name}")
            _scannedProductCode.value = code
          }
        }
      }
    } else {
      when (currentRoute) {
        "finance" -> {
          if (purchaseEntryDialogOpen) {
            _scannedProductCode.value = code
          }
        }
        else -> notify("Código $code no encontrado")
      }
    }
  }

  private val _isBusy = MutableStateFlow(false)
  val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

  private val _dashboardPeriod = MutableStateFlow(DashboardPeriod.DAY)
  val dashboardPeriod: StateFlow<DashboardPeriod> = _dashboardPeriod.asStateFlow()

  private val _saleCartTabs = MutableStateFlow(listOf(SaleCartTab(id = 1, clientNumber = 1, label = "Cliente 1")))
  val saleCartTabs: StateFlow<List<SaleCartTab>> = _saleCartTabs.asStateFlow()

  private val _activeSaleCartIndex = MutableStateFlow(0)
  val activeSaleCartIndex: StateFlow<Int> = _activeSaleCartIndex.asStateFlow()

  private var nextSaleCartId = 2

  private val _saleCart = MutableStateFlow<List<SaleCartEntry>>(emptyList())
  val saleCart: StateFlow<List<SaleCartEntry>> = _saleCart.asStateFlow()

  private val _purchaseCart = MutableStateFlow<List<PurchaseCartEntry>>(emptyList())
  val purchaseCart: StateFlow<List<PurchaseCartEntry>> = _purchaseCart.asStateFlow()

  private val _lastCompletedSale = MutableStateFlow<SaleWithItems?>(null)
  val lastCompletedSale: StateFlow<SaleWithItems?> = _lastCompletedSale.asStateFlow()

  private val _lastCompletedPurchase = MutableStateFlow<PurchaseWithItems?>(null)
  val lastCompletedPurchase: StateFlow<PurchaseWithItems?> = _lastCompletedPurchase.asStateFlow()

  private val _pendingBackupPreview = MutableStateFlow<BackupPreview?>(null)
  val pendingBackupPreview: StateFlow<BackupPreview?> = _pendingBackupPreview.asStateFlow()

  private val _updateState = MutableStateFlow<AppUpdateUiState>(AppUpdateUiState.Idle)
  val updateState: StateFlow<AppUpdateUiState> = _updateState.asStateFlow()

  private var updateCheckJob: Job? = null
  private var updateDownloadJob: Job? = null
  private var postponedUpdateVersionInSession: Int? = null
  private var lastSuccessfulUpdateCheckInSessionMs: Long = 0L

  private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
  val messages = _messages.asSharedFlow()

  private fun notify(msg: String) {
    _messages.tryEmit(msg)
  }

  fun notifyMessage(msg: String) {
    notify(msg)
  }

  fun checkAppUpdateIfNeeded(context: Context, forceCheck: Boolean = false) {
    val manager = appUpdateManager ?: return
    if (_updateState.value !is AppUpdateUiState.Idle && !forceCheck) return
    if (updateCheckJob?.isActive == true) return
    if (!manager.hasNetwork(context)) {
      if (forceCheck) notify("Sin conexión a Internet para buscar actualizaciones.")
      return
    }

    val appCtx = context.applicationContext
    updateCheckJob = viewModelScope.launch {
      runCatching {
        val prefs = repository.getUpdateCheckPrefs()
        when (
          val outcome = manager.checkForUpdate(
            currentVersionCode = BuildConfig.VERSION_CODE,
            lastCheckAtMs = lastSuccessfulUpdateCheckInSessionMs,
            lastEtag = prefs.lastEtag,
            forceCheck = forceCheck,
          )
        ) {
          is AppUpdateManager.CheckOutcome.UpdateAvailable -> {
            lastSuccessfulUpdateCheckInSessionMs = outcome.checkedAtMs
            repository.recordSuccessfulUpdateCheck(outcome.checkedAtMs, outcome.etag)
            val release = outcome.release
            if (
              appState.value.systemNotificationsEnabled &&
              NexoNotificationHelper.hasPermission(appCtx) &&
              prefs.notifiedVersionCode < release.versionCode
            ) {
              NexoNotificationHelper.postAlert(
                context = appCtx,
                notificationId = NexoNotificationHelper.NOTIF_ID_APP_UPDATE,
                title = "Actualización disponible (v${release.versionCode})",
                message = "Hay una nueva versión de NEXOCONTABLE (${release.releaseTitle}) lista para descargar.",
              )
              repository.markUpdateVersionNotified(release.versionCode)
            }
            if (forceCheck || postponedUpdateVersionInSession != release.versionCode) {
              _updateState.value = AppUpdateUiState.Available(release)
            }
          }
          is AppUpdateManager.CheckOutcome.UpToDate -> {
            lastSuccessfulUpdateCheckInSessionMs = outcome.checkedAtMs
            repository.recordSuccessfulUpdateCheck(outcome.checkedAtMs, outcome.etag)
            if (forceCheck) {
              notify("Ya tienes la versión más reciente (v${BuildConfig.VERSION_NAME}).")
            }
          }
          AppUpdateManager.CheckOutcome.SkippedCooldown -> Unit
          is AppUpdateManager.CheckOutcome.FailedSilently -> {
            if (forceCheck) {
              notify("No se pudo buscar actualizaciones (${outcome.reason}).")
            }
          }
        }
      }
    }
  }

  fun startApkUpdateDownload(context: Context) {
    val manager = appUpdateManager ?: return
    val release = when (val cur = _updateState.value) {
      is AppUpdateUiState.Available -> cur.release
      is AppUpdateUiState.Error -> cur.release
      else -> return
    }
    val appCtx = context.applicationContext
    updateDownloadJob?.cancel()
    updateDownloadJob = viewModelScope.launch {
      _updateState.value = AppUpdateUiState.Downloading(release, 0L, release.expectedSizeBytes)
      val res = manager.downloadAndVerifyApk(appCtx, release) { downloaded, total ->
        _updateState.value = AppUpdateUiState.Downloading(release, downloaded, total)
      }
      res.onSuccess { apkFile ->
        NexoNotificationHelper.cancelAlert(appCtx, NexoNotificationHelper.NOTIF_ID_APP_UPDATE)
        if (AppUpdateManager.canInstallUnknownApps(appCtx)) {
          _updateState.value = AppUpdateUiState.ReadyToInstall(release, apkFile.absolutePath)
        } else {
          _updateState.value = AppUpdateUiState.NeedsInstallPermission(release, apkFile.absolutePath)
        }
      }.onFailure { err ->
        if (err is CancellationException) return@onFailure
        _updateState.value = AppUpdateUiState.Error(
          release = release,
          message = err.message ?: "No se pudo descargar la actualización.",
        )
      }
    }
  }

  fun cancelApkUpdateDownload() {
    updateDownloadJob?.cancel()
    updateDownloadJob = null
    val cur = _updateState.value
    if (cur is AppUpdateUiState.Downloading) {
      _updateState.value = AppUpdateUiState.Available(cur.release)
    }
  }

  fun postponeApkUpdate() {
    val versionCode = when (val cur = _updateState.value) {
      is AppUpdateUiState.Available -> cur.release.versionCode
      is AppUpdateUiState.NeedsInstallPermission -> cur.release.versionCode
      is AppUpdateUiState.ReadyToInstall -> cur.release.versionCode
      is AppUpdateUiState.Error -> cur.release.versionCode
      else -> null
    }
    if (versionCode != null) {
      postponedUpdateVersionInSession = versionCode
    }
    _updateState.value = AppUpdateUiState.Idle
  }

  fun recheckInstallPermissionAndProceed(context: Context) {
    val cur = _updateState.value
    if (cur is AppUpdateUiState.NeedsInstallPermission && AppUpdateManager.canInstallUnknownApps(context)) {
      _updateState.value = AppUpdateUiState.ReadyToInstall(cur.release, cur.apkFilePath)
    }
  }

  fun setDashboardPeriod(period: DashboardPeriod) {
    _dashboardPeriod.value = period
  }

  fun setupBusiness(
    businessName: String,
    ownerName: String,
    username: String,
    password: String,
    currencyCode: String,
    currencySymbol: String,
    initialCashCents: Long,
  ) {
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.setupBusinessAndAdmin(
          businessName = businessName,
          ownerName = ownerName,
          username = username,
          password = password,
          currencyCode = currencyCode,
          currencySymbol = currencySymbol,
          initialCashCents = initialCashCents,
        ).onFailure { notify(it.message ?: "Error al configurar el negocio") }
          .onSuccess { notify("Negocio configurado correctamente") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun scanLanServers() {
    val manager = syncManager ?: return
    if (appState.value.isScanningLan) return
    viewModelScope.launch {
      manager.scanLanServers()
        .onSuccess { found ->
          if (found.isEmpty()) notify("No se encontraron servidores en esta red Wi-Fi. Verifica que el servidor esté ejecutándose.")
        }
        .onFailure { notify(it.message ?: "Error al buscar servidores en la red") }
    }
  }

  fun pairWithServer(rawUrlOrQr: String, onPaired: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.probeAndPair(rawUrlOrQr)
          .onSuccess { info ->
            notify("Conectado a ${info.service}")
            onPaired()
          }
          .onFailure {
            notify(it.message ?: "No se pudo conectar al servidor")
          }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun disconnectServer() {
    val manager = syncManager ?: return
    viewModelScope.launch {
      resetAllSaleCarts()
      _purchaseCart.value = emptyList()
      manager.disconnectServer()
      notify("Servidor desvinculado")
    }
  }

  fun syncNow() {
    val manager = syncManager ?: return
    if (!appState.value.isServerMode) return
    viewModelScope.launch {
      manager.pullAll()
        .onSuccess { notify("Datos y permisos actualizados") }
        .onFailure { notify(it.message ?: "No se pudo actualizar ahora") }
    }
  }

  fun login(username: String, password: String) {
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          syncManager.login(username, password)
            .onSuccess {
              val needsOnboarding = syncManager.sessionFlow.first().pendingInitialSetup
              if (needsOnboarding) {
                notify("Acceso inicial detectado. Configura tu cuenta, negocio y trabajadores.")
              } else {
                notify("Bienvenido, ${it.displayName}")
              }
            }
            .onFailure { notify(it.message ?: "No se pudo iniciar sesión en el servidor") }
        } else {
          repository.login(username, password)
            .onFailure { notify(it.message ?: "Credenciales inválidas") }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun submitOnboardingAccount(
    displayName: String,
    newUsername: String,
    newPassword: String,
    onSuccess: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.completeOnboardingAccount(displayName, newUsername, newPassword)
          .onSuccess {
            notify("Usuario administrador '${it.username}' configurado")
            onSuccess()
          }
          .onFailure { notify(it.message ?: "No se pudo configurar la nueva cuenta") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun submitOnboardingBusiness(
    businessName: String,
    ownerName: String,
    currencyCode: String,
    currencySymbol: String,
    reportHeaderInfo: String = "",
    onSuccess: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.saveOnboardingBusiness(
          businessName = businessName,
          ownerName = ownerName,
          currencyCode = currencyCode,
          currencySymbol = currencySymbol,
          reportHeaderInfo = reportHeaderInfo,
        )
          .onSuccess {
            notify("Nombre y datos del negocio guardados")
            onSuccess()
          }
          .onFailure { notify(it.message ?: "No se pudo guardar la configuración del negocio") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun addOnboardingWorker(
    displayName: String,
    username: String,
    password: String,
    roleCode: String,
    onSuccess: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.createOnboardingWorker(displayName, username, password, roleCode)
          .onSuccess {
            notify("Trabajador '${displayName.trim()}' agregado al servidor")
            onSuccess()
          }
          .onFailure { notify(it.message ?: "No se pudo crear el trabajador") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun finishServerOnboarding() {
    val manager = syncManager ?: return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.finishOnboarding()
          .onSuccess { notify("Configuración inicial completada") }
          .onFailure { notify(it.message ?: "No se pudo finalizar la configuración inicial") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  private fun resetAllSaleCarts() {
    nextSaleCartId = 2
    _saleCartTabs.value = listOf(SaleCartTab(id = 1, clientNumber = 1, label = "Cliente 1"))
    _activeSaleCartIndex.value = 0
    _saleCart.value = emptyList()
  }

  private fun setActiveSaleCartItems(items: List<SaleCartEntry>) {
    val tabs = _saleCartTabs.value.toMutableList()
    val idx = _activeSaleCartIndex.value.coerceIn(0, tabs.lastIndex)
    tabs[idx] = tabs[idx].copy(items = items)
    _saleCartTabs.value = tabs
    _saleCart.value = items
  }

  fun selectSaleCart(index: Int) {
    val tabs = _saleCartTabs.value
    if (index in tabs.indices) {
      _activeSaleCartIndex.value = index
      _saleCart.value = tabs[index].items
    }
  }

  fun createSaleCart() {
    val tabs = _saleCartTabs.value
    if (tabs.size >= MAX_SALE_CARTS) {
      notify("Máximo $MAX_SALE_CARTS carritos simultáneos")
      return
    }
    val usedNumbers = tabs.map { it.clientNumber }.toSet()
    val freeNumber = (1..MAX_SALE_CARTS).first { it !in usedNumbers }
    val newTab = SaleCartTab(
      id = nextSaleCartId,
      clientNumber = freeNumber,
      label = "Cliente $freeNumber",
    )
    nextSaleCartId += 1
    val updated = tabs + newTab
    _saleCartTabs.value = updated
    _activeSaleCartIndex.value = updated.lastIndex
    _saleCart.value = emptyList()
  }

  fun closeSaleCart(index: Int) {
    val tabs = _saleCartTabs.value
    if (index !in tabs.indices) return
    if (tabs.size == 1) {
      val normalized = listOf(tabs[0].copy(clientNumber = 1, label = "Cliente 1", items = emptyList()))
      _saleCartTabs.value = normalized
      _activeSaleCartIndex.value = 0
      _saleCart.value = emptyList()
      return
    }
    val updated = tabs.toMutableList().apply { removeAt(index) }
    val nextIdx = _activeSaleCartIndex.value.let { current ->
      when {
        index < current -> current - 1
        current >= updated.size -> updated.lastIndex
        else -> current
      }
    }.coerceIn(0, updated.lastIndex)
    val normalized = if (updated.size == 1 && updated[0].items.isEmpty()) {
      listOf(updated[0].copy(clientNumber = 1, label = "Cliente 1"))
    } else {
      updated
    }
    _saleCartTabs.value = normalized
    _activeSaleCartIndex.value = nextIdx
    _saleCart.value = normalized[nextIdx].items
  }

  fun logout() {
    viewModelScope.launch {
      resetAllSaleCarts()
      _purchaseCart.value = emptyList()
      if (appState.value.isServerMode && syncManager != null) {
        syncManager.logout()
      } else {
        repository.logout()
      }
    }
  }

  private fun requireAdminAccess(actionLabel: String = "Esta función"): Boolean {
    if (appState.value.isSeller) {
      notify("$actionLabel solo está disponible para el administrador.")
      return false
    }
    return true
  }

  private fun requirePermission(permission: String, actionLabel: String): Boolean {
    if (!appState.value.hasPermission(permission)) {
      notify("$actionLabel requiere permiso ($permission).")
      return false
    }
    return true
  }

  private fun reconcileSaleCartsWithStock(stockMap: Map<Long, Double>): List<String> {
    val tabs = _saleCartTabs.value
    if (tabs.all { it.items.isEmpty() }) return emptyList()
    val notes = mutableListOf<String>()
    val updatedTabs = tabs.map { tab ->
      if (tab.items.isEmpty()) return@map tab
      val nextItems = mutableListOf<SaleCartEntry>()
      for (entry in tab.items) {
        val avail = stockMap[entry.product.id] ?: entry.product.stock
        if (avail <= 0.0001) {
          notes += "${entry.product.name} quitado de ${tab.label} (agotado)"
        } else if (entry.quantity > avail + 0.0001) {
          nextItems += entry.copy(
            product = entry.product.copy(stock = avail),
            quantity = avail,
          )
          notes += "${entry.product.name} ajustado a ${Formatters.formatQuantity(avail)} en ${tab.label}"
        } else {
          nextItems += entry.copy(product = entry.product.copy(stock = avail))
        }
      }
      tab.copy(items = nextItems)
    }
    _saleCartTabs.value = updatedTabs
    val activeIdx = _activeSaleCartIndex.value.coerceIn(0, updatedTabs.lastIndex)
    _activeSaleCartIndex.value = activeIdx
    _saleCart.value = updatedTabs[activeIdx].items
    return notes
  }

  private fun currentAuthUsername(): String? =
    (appState.value.authState as? AuthGateState.Authenticated)?.username

  fun resolveUserDisplayName(username: String): String {
    val clean = username.trim()
    if (clean.isEmpty()) return username
    return appState.value.users.firstOrNull { it.username.equals(clean, ignoreCase = true) }
      ?.displayName?.takeIf { it.isNotBlank() } ?: clean
  }

  suspend fun verifyAdminPassword(password: String): Boolean {
    return repository.verifyAdminPassword(password)
  }

  fun createSellerUser(
    displayName: String,
    username: String,
    password: String,
    roleCode: String = "SELLER",
    onDone: () -> Unit = {},
  ) {
    if (!requirePermission("users.manage", "Crear usuarios")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          syncManager.createUser(username, displayName, password, roleCode)
            .onSuccess {
              notify("Usuario $displayName ($roleCode) creado en servidor")
              onDone()
            }
            .onFailure { notify(it.message ?: "No se pudo crear el usuario") }
        } else {
          repository.createSellerUser(displayName, username, password, callerUsername = caller)
            .onSuccess {
              notify("Vendedor ${it.displayName} creado")
              onDone()
            }
            .onFailure { notify(it.message ?: "No se pudo crear el vendedor") }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun updateServerUserRole(userId: Long, roleCode: String, onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!requirePermission("users.manage", "Cambiar rol")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.updateUserRole(userId, roleCode)
          .onSuccess {
            notify("Rol actualizado a ${ServerUiLabels.roleSpanishName(roleCode)}")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo actualizar el rol") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun updateRolePermissions(roleId: Long, permissions: List<String>, onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!requirePermission("roles.manage", "Editar permisos")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.updateRolePermissions(roleId, permissions)
          .onSuccess {
            notify("Permisos actualizados y aplicados")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudieron guardar los permisos") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun setUserActive(userId: Long, active: Boolean) {
    if (!requireAdminAccess("Administrar usuarios")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.setUserActive(userId, active, callerUsername = caller)
          .onSuccess { notify(if (active) "Usuario reactivado" else "Usuario desactivado") }
          .onFailure { notify(it.message ?: "No se pudo actualizar el usuario") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun resetUserPassword(userId: Long, newPassword: String, onDone: () -> Unit = {}) {
    if (!requirePermission("users.manage", "Restablecer contraseñas")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          syncManager.resetUserCredentials(userId, newPassword)
            .onSuccess {
              notify("Contraseña actualizada y usuario reactivado en servidor")
              onDone()
            }
            .onFailure { notify(it.message ?: "No se pudo actualizar la contraseña") }
        } else {
          repository.resetUserPassword(userId, newPassword, callerUsername = caller)
            .onSuccess {
              notify("Contraseña actualizada")
              onDone()
            }
            .onFailure { notify(it.message ?: "No se pudo actualizar la contraseña") }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun createTempCameraUri(): Pair<Uri, File>? {
    return runCatching { imageStore.createTempCameraUri() }
      .onFailure { notify(it.message ?: "No se pudo preparar la cámara") }
      .getOrNull()
  }

  fun saveProductImageFromUri(uri: Uri, onSaved: (String) -> Unit) {
    viewModelScope.launch {
      imageStore.saveProductImageFromUri(uri)
        .onSuccess(onSaved)
        .onFailure { notify(it.message ?: "No se pudo guardar la imagen") }
    }
  }

  fun saveProductImageFromFile(tempFile: File, onSaved: (String) -> Unit) {
    viewModelScope.launch {
      imageStore.saveProductImageFromFile(tempFile)
        .onSuccess(onSaved)
        .onFailure { notify(it.message ?: "No se pudo procesar la foto") }
    }
  }

  suspend fun decodeProductBitmapFromUri(uri: Uri): Result<Bitmap> {
    return imageStore.decodeEditableBitmapFromUri(uri).onFailure {
      notify(it.message ?: "No se pudo leer la imagen")
    }
  }

  suspend fun decodeProductBitmapFromFile(tempFile: File): Result<Bitmap> {
    return imageStore.decodeEditableBitmapFromFile(tempFile).onFailure {
      notify(it.message ?: "No se pudo procesar la foto")
    }
  }

  fun saveCroppedProductBitmap(bitmap: Bitmap, onSaved: (String) -> Unit) {
    viewModelScope.launch {
      imageStore.saveCroppedProductBitmap(bitmap)
        .onSuccess(onSaved)
        .onFailure { notify(it.message ?: "No se pudo guardar la imagen") }
    }
  }

  fun addCategory(name: String, onDone: () -> Unit = {}) {
    if (!requireAdminAccess("Gestionar categorías")) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      repository.addSavedCategory(name, callerUsername = caller)
        .onSuccess { onDone() }
        .onFailure { notify(it.message ?: "No se pudo crear la categoría") }
    }
  }

  fun renameCategory(oldName: String, newName: String, onDone: () -> Unit = {}) {
    if (!requireAdminAccess("Gestionar categorías")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.renameCategory(oldName, newName, callerUsername = caller)
          .onSuccess { notify("Categoría actualizada"); onDone() }
          .onFailure { notify(it.message ?: "No se pudo renombrar la categoría") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun removeCategory(name: String, onDone: () -> Unit = {}) {
    if (!requireAdminAccess("Gestionar categorías")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.removeCategory(name, callerUsername = caller)
          .onSuccess { notify("Categoría eliminada (productos movidos a General)"); onDone() }
          .onFailure { notify(it.message ?: "No se pudo eliminar la categoría") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveQrImageFromUri(uri: Uri, onSaved: (String) -> Unit) {
    viewModelScope.launch {
      imageStore.saveOriginalQrImageFromUri(uri)
        .onSuccess(onSaved)
        .onFailure { notify(it.message ?: "No se pudo guardar el código QR") }
    }
  }

  fun saveProduct(
    existingId: Long?,
    code: String,
    name: String,
    description: String,
    category: String,
    costPriceCents: Long,
    salePriceCents: Long,
    initialStock: Double,
    minStock: Double,
    imagePath: String? = null,
    keepExistingImageWhenNull: Boolean = true,
    onSaved: () -> Unit,
  ) {
    if (!requirePermission("catalog.write", "Gestionar inventario")) return
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          if (existingId != null) {
            notify("La edición de catálogo en servidor aún no está habilitada; usa Entrada de almacén para sumar stock.")
          } else {
            syncManager.createProduct(
              code = code,
              name = name,
              description = description,
              category = category,
              costPriceCents = costPriceCents,
              salePriceCents = salePriceCents,
              minStock = minStock,
              initialQuantity = initialStock,
            ).onSuccess {
              notify("Producto registrado en servidor (Almacén general)")
              onSaved()
            }.onFailure {
              notify(it.message ?: "Error registrando producto en servidor")
            }
          }
        } else {
          repository.saveProduct(
            existingId = existingId,
            code = code,
            name = name,
            description = description,
            category = category,
            costPriceCents = costPriceCents,
            salePriceCents = salePriceCents,
            initialStock = initialStock,
            minStock = minStock,
            performedBy = user,
            imagePath = imagePath,
            keepExistingImageWhenNull = keepExistingImageWhenNull,
          ).onSuccess {
            notify(if (existingId == null) "Producto registrado" else "Producto actualizado")
            onSaved()
          }.onFailure {
            notify(it.message ?: "Error guardando producto")
          }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun postWarehouseReceipt(
    items: List<Pair<Long, Double>>,
    reason: String,
    onDone: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (!requirePermission("warehouse.write", "Registrar entrada en almacén")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.postWarehouseReceipt(items, reason)
          .onSuccess { queuedOffline ->
            notify(if (queuedOffline) "Entrada guardada sin conexión (pendiente de sincronizar)" else "Entrada en almacén registrada")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo registrar la entrada en almacén") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun postInventoryAssignment(
    sellerUserId: Long,
    items: List<Pair<Long, Double>>,
    notes: String,
    onDone: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (!requirePermission("inventory.assign", "Asignar inventario a vendedor")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.postAssignment(sellerUserId, items, notes)
          .onSuccess { queuedOffline ->
            notify(if (queuedOffline) "Asignación guardada en cola offline" else "Inventario asignado al vendedor")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo asignar el inventario") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  /** Crea un producto desde una entrada de inventario y lo devuelve para agregarlo a la línea. */
  fun createProductForPurchase(
    code: String,
    name: String,
    description: String,
    category: String,
    costPriceCents: Long,
    salePriceCents: Long,
    initialStock: Double,
    minStock: Double,
    imagePath: String? = null,
    onCreated: (ProductEntity) -> Unit,
  ) {
    if (!requireAdminAccess("Crear productos")) return
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.saveProduct(
          existingId = null,
          code = code,
          name = name,
          description = description,
          category = category,
          costPriceCents = costPriceCents,
          salePriceCents = salePriceCents,
          initialStock = initialStock,
          minStock = minStock,
          performedBy = user,
          imagePath = imagePath,
        ).onSuccess { product ->
          addToPurchaseCart(product, 1.0, product.costPriceCents)
          notify("Producto ${product.code} creado y agregado a la entrada")
          onCreated(product)
        }.onFailure {
          notify(it.message ?: "No se pudo crear el producto")
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun updateProductSalePrice(
    productId: Long,
    newSalePriceCents: Long,
    onUpdated: (ProductEntity) -> Unit = {},
  ) {
    if (!requireAdminAccess("Cambiar precios")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.updateProductSalePrice(productId, newSalePriceCents, callerUsername = caller)
          .onSuccess { updated ->
            _purchaseCart.value = _purchaseCart.value.map { entry ->
              if (entry.product.id == updated.id) entry.copy(product = updated) else entry
            }
            notify("Precio de venta actualizado")
            onUpdated(updated)
          }
          .onFailure { notify(it.message ?: "Error actualizando precio de venta") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun setProductActive(productId: Long, active: Boolean, onDone: () -> Unit = {}) {
    if (!requireAdminAccess("Archivar o reactivar productos")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.setProductActive(productId, active, callerUsername = caller)
          .onSuccess {
            notify(if (active) "Producto reactivado en catálogo activo" else "Producto archivado (cupo liberado)")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo actualizar el estado del producto") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun adjustStock(
    productId: Long,
    newStock: Double,
    reason: String,
    note: String,
    onDone: () -> Unit,
  ) {
    if (!requireAdminAccess("Ajustar inventario")) return
    if (_isBusy.value) return
    val product = appState.value.products.firstOrNull { it.id == productId } ?: return
    val delta = newStock - product.stock
    if (kotlin.math.abs(delta) < 0.0001) {
      notify("La existencia no cambió")
      return
    }
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.recordInventoryMovement(
          productId = productId,
          type = MovementType.ADJUSTMENT,
          quantity = delta,
          reason = "$reason${if (note.isBlank()) "" else " - ${note.trim()}"}",
          performedBy = user,
        ).onSuccess {
          val cartNotes = reconcileSaleCartsWithStock(repository.getStockSnapshot())
          val suffix = if (cartNotes.isNotEmpty()) " • ${cartNotes.take(2).joinToString("; ")}" else ""
          notify("Ajuste registrado: $reason$suffix")
          onDone()
        }.onFailure {
          notify(it.message ?: "No se pudo registrar el ajuste")
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  /** Baja/merma registrada dentro de un turno, vinculada al cierre. */
  fun recordShiftWriteOff(
    shiftId: Long,
    productId: Long,
    quantity: Double,
    reason: String,
    note: String,
    onDone: () -> Unit,
  ) {
    if (!requireAdminAccess("Registrar bajas")) return
    if (_isBusy.value) return
    val product = appState.value.products.firstOrNull { it.id == productId } ?: return
    if (quantity <= 0.0 || quantity > product.stock + 0.0001) {
      notify("Cantidad de baja inválida")
      return
    }
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.recordInventoryMovement(
          productId = productId,
          type = MovementType.LOSS,
          quantity = quantity,
          reason = "$reason${if (note.isBlank()) "" else " - ${note.trim()}"}",
          performedBy = user,
          unitCostCents = product.costPriceCents,
          referenceType = "CUADRE_TURNO",
          referenceId = shiftId,
        ).onSuccess {
          val cartNotes = reconcileSaleCartsWithStock(repository.getStockSnapshot())
          val suffix = if (cartNotes.isNotEmpty()) " • ${cartNotes.take(2).joinToString("; ")}" else ""
          notify("Baja registrada y descontada del inventario$suffix")
          onDone()
        }.onFailure {
          notify(it.message ?: "No se pudo registrar la baja")
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun recordInventoryMovement(
    productId: Long,
    type: MovementType,
    quantity: Double,
    reason: String,
    allowNegativeAuthorized: Boolean,
    unitCostCents: Long? = null,
    timestamp: Long? = null,
    newSalePriceCents: Long? = null,
    onDone: () -> Unit,
  ) {
    if (!requireAdminAccess("Movimientos de inventario")) return
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.recordInventoryMovement(
          productId = productId,
          type = type,
          quantity = quantity,
          reason = reason,
          performedBy = user,
          allowNegativeAuthorized = allowNegativeAuthorized,
          unitCostCents = unitCostCents,
          timestamp = timestamp,
          newSalePriceCents = newSalePriceCents,
        ).onSuccess {
          val cartNotes = reconcileSaleCartsWithStock(repository.getStockSnapshot())
          val baseMsg = if (newSalePriceCents != null) "Movimiento y precio de venta actualizados"
          else "Movimiento de inventario registrado"
          val suffix = if (cartNotes.isNotEmpty()) " • ${cartNotes.take(2).joinToString("; ")}" else ""
          notify("$baseMsg$suffix")
          onDone()
        }.onFailure {
          notify(it.message ?: "No se pudo registrar el movimiento")
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun markDashboardAlertsSeen(
    outIds: Set<Long>,
    lowIds: Set<Long>,
    licenseTier: String?,
    shiftIds: Set<Long> = emptySet(),
  ) {
    viewModelScope.launch {
      repository.markAlertsSeen(outIds, lowIds, licenseTier, shiftIds)
    }
  }

  fun dismissOutOfStockAlert(outIds: Set<Long>, context: Context? = null) {
    viewModelScope.launch {
      repository.dismissOutOfStockAlerts(outIds)
      context?.let { NexoNotificationHelper.cancelAlert(it, NexoNotificationHelper.NOTIF_ID_OUT_OF_STOCK) }
    }
  }

  fun dismissLowStockAlert(lowIds: Set<Long>, context: Context? = null) {
    viewModelScope.launch {
      repository.dismissLowStockAlerts(lowIds)
      context?.let { NexoNotificationHelper.cancelAlert(it, NexoNotificationHelper.NOTIF_ID_LOW_STOCK) }
    }
  }

  fun dismissLicenseAlert(licenseTier: String, context: Context? = null) {
    viewModelScope.launch {
      repository.dismissLicenseAlert(licenseTier)
      context?.let { NexoNotificationHelper.cancelAlert(it, NexoNotificationHelper.NOTIF_ID_LICENSE) }
    }
  }

  fun dismissShiftAlert(shiftIds: Set<Long>, context: Context? = null) {
    viewModelScope.launch {
      repository.dismissShiftAlerts(shiftIds)
      context?.let { NexoNotificationHelper.cancelAlert(it, NexoNotificationHelper.NOTIF_ID_SHIFT_DISCREPANCY) }
    }
  }

  fun dismissAllDashboardAlerts(
    outIds: Set<Long>,
    lowIds: Set<Long>,
    licenseTier: String?,
    shiftIds: Set<Long> = emptySet(),
    context: Context? = null,
  ) {
    viewModelScope.launch {
      repository.dismissAllAlerts(outIds, lowIds, licenseTier, shiftIds)
      context?.let { NexoNotificationHelper.cancelAll(it) }
    }
  }

  fun setSystemNotificationsEnabled(enabled: Boolean, context: Context? = null) {
    viewModelScope.launch {
      repository.setSystemNotificationsEnabled(enabled)
      if (!enabled) {
        context?.let { NexoNotificationHelper.cancelAll(it) }
      } else if (context != null) {
        syncSystemNotifications(context)
      }
      notify(if (enabled) "Notificaciones del sistema activadas" else "Notificaciones del sistema desactivadas")
    }
  }

  fun markNotificationPermissionRequested() {
    viewModelScope.launch {
      repository.setNotificationPermissionRequested()
    }
  }

  fun syncSystemNotifications(context: Context) {
    val st = appState.value
    if (st.authState !is AuthGateState.Authenticated || st.config == null) return
    val outProducts = st.products.filter { it.stock <= 0.0 }
    val lowProducts = st.products.filter { it.stock > 0.0 && it.stock <= it.minStock }
    val activeOutIds = outProducts.map { it.id }.toSet()
    val activeLowIds = lowProducts.map { it.id }.toSet()
    val activeLicTier = activeLicenseAlertTier(st.licenseStatus)
    val shiftAlerts = if (st.isAdmin) extractDiscrepantShiftAlerts(st.workShifts, st.users) else emptyList()
    val activeShiftIds = shiftAlerts.map { it.shiftId }.toSet()

    viewModelScope.launch {
      repository.pruneRecoveredAlertStates(activeOutIds, activeLowIds, activeLicTier, activeShiftIds)
      if (activeOutIds.isEmpty()) {
        NexoNotificationHelper.cancelAlert(context, NexoNotificationHelper.NOTIF_ID_OUT_OF_STOCK)
      }
      if (activeLowIds.isEmpty()) {
        NexoNotificationHelper.cancelAlert(context, NexoNotificationHelper.NOTIF_ID_LOW_STOCK)
      }
      if (activeLicTier == null) {
        NexoNotificationHelper.cancelAlert(context, NexoNotificationHelper.NOTIF_ID_LICENSE)
      }
      if (activeShiftIds.isEmpty() || st.isSeller) {
        NexoNotificationHelper.cancelAlert(context, NexoNotificationHelper.NOTIF_ID_SHIFT_DISCREPANCY)
      }
      if (!st.systemNotificationsEnabled || !NexoNotificationHelper.hasPermission(context)) {
        return@launch
      }

      val prefs = st.alertPrefsState
      var changed = false
      if (activeOutIds.any { it !in prefs.notifiedOutOfStockIds && it !in prefs.dismissedOutOfStockIds }) {
        val sample = outProducts.take(3).joinToString(", ") { it.name }
        val extra = if (outProducts.size > 3) " y ${outProducts.size - 3} más" else ""
        NexoNotificationHelper.postAlert(
          context = context,
          notificationId = NexoNotificationHelper.NOTIF_ID_OUT_OF_STOCK,
          title = "${outProducts.size} producto(s) agotado(s) (stock 0)",
          message = "$sample$extra. Revisa Inventario para reponer.",
        )
        changed = true
      }
      if (activeLowIds.any { it !in prefs.notifiedLowStockIds && it !in prefs.dismissedLowStockAlertIds }) {
        val sample = lowProducts.take(3).joinToString(", ") { "${it.name} (${Formatters.formatQuantity(it.stock)})" }
        val extra = if (lowProducts.size > 3) " y ${lowProducts.size - 3} más" else ""
        NexoNotificationHelper.postAlert(
          context = context,
          notificationId = NexoNotificationHelper.NOTIF_ID_LOW_STOCK,
          title = "${lowProducts.size} producto(s) con stock bajo",
          message = "$sample$extra.",
        )
        changed = true
      }
      if (activeLicTier != null &&
        prefs.notifiedLicenseTier != activeLicTier &&
        prefs.dismissedLicenseTier != activeLicTier
      ) {
        val (title, body) = when (val lic = st.licenseStatus) {
          is LicenseStatus.Expired ->
            "Licencia vencida" to "El sistema está en modo solo lectura. Activa una licencia para continuar."
          is LicenseStatus.Trial ->
            "Evaluación por vencer" to "Quedan ${lic.daysRemaining} día(s) de evaluación local."
          is LicenseStatus.Active ->
            "Licencia por vencer" to "Tu licencia vence en ${lic.daysRemaining} día(s). Renuévala a tiempo."
        }
        NexoNotificationHelper.postAlert(
          context = context,
          notificationId = NexoNotificationHelper.NOTIF_ID_LICENSE,
          title = title,
          message = body,
        )
        changed = true
      }
      if (st.isAdmin && activeShiftIds.any { it !in prefs.notifiedShiftAlertIds && it !in prefs.dismissedShiftAlertIds }) {
        val sym = st.config.currencySymbol
        val latest = shiftAlerts.first()
        val netAbs = kotlin.math.abs(latest.netBalanceCents)
        val kindLabel = if (latest.isSurplus) "Sobrante real" else "Faltante real"
        val body = if (shiftAlerts.size == 1) {
          "Turno #${latest.shiftId} (${latest.displayName}): $kindLabel de ${Formatters.formatMoney(netAbs, sym)} (${latest.valuationLabel})."
        } else {
          "${shiftAlerts.size} turnos con diferencia neta real. Más reciente: Turno #${latest.shiftId} (${latest.displayName}, $kindLabel ${Formatters.formatMoney(netAbs, sym)})."
        }
        NexoNotificationHelper.postAlert(
          context = context,
          notificationId = NexoNotificationHelper.NOTIF_ID_SHIFT_DISCREPANCY,
          title = "Descuadre neto en cierre de turno",
          message = body,
        )
        changed = true
      }
      if (changed) {
        repository.updateNotifiedAlertSnapshot(activeOutIds, activeLowIds, activeLicTier, activeShiftIds)
      }
    }
  }

  private fun effectiveSaleStock(product: ProductEntity): Double {
    return if (appState.value.isServerMode) {
      appState.value.myAssignedStockByProductId[product.id] ?: 0.0
    } else {
      product.stock
    }
  }

  // POS Sale Cart
  fun addToSaleCart(product: ProductEntity, quantity: Double = 1.0): Boolean {
    if (quantity <= 0.0 || !quantity.isFinite()) {
      notify("La cantidad debe ser mayor a cero")
      return false
    }
    val liveProduct = appState.value.products.find { it.id == product.id } ?: product
    val availableStock = effectiveSaleStock(liveProduct)
    if (availableStock <= 0.0) {
      notify(
        if (appState.value.isServerMode) {
          "${liveProduct.name} no tiene stock asignado a tu usuario"
        } else {
          "${liveProduct.name} está agotado y no tiene existencias disponibles"
        }
      )
      return false
    }
    val productForCart = liveProduct.copy(stock = availableStock)
    val current = _saleCart.value.toMutableList()
    val idx = current.indexOfFirst { it.product.id == liveProduct.id }
    if (idx >= 0) {
      val nextQty = current[idx].quantity + quantity
      if (nextQty > availableStock + 0.0001) {
        notify("Stock máximo disponible alcanzado para ${liveProduct.name} (${Formatters.formatQuantity(availableStock)})")
        return false
      }
      current[idx] = current[idx].copy(product = productForCart, quantity = nextQty)
    } else {
      if (quantity > availableStock + 0.0001) {
        notify("Cantidad supera el stock disponible (${Formatters.formatQuantity(availableStock)})")
        return false
      }
      current.add(SaleCartEntry(productForCart, quantity))
    }
    setActiveSaleCartItems(current)
    return true
  }

  fun updateSaleCartQty(productId: Long, newQty: Double) {
    if (newQty <= 0.0) {
      removeFromSaleCart(productId)
      return
    }
    val current = _saleCart.value.toMutableList()
    val idx = current.indexOfFirst { it.product.id == productId }
    if (idx >= 0) {
      val product = appState.value.products.find { it.id == productId } ?: current[idx].product
      val availableStock = effectiveSaleStock(product)
      if (newQty > availableStock + 0.0001) {
        notify("Cantidad supera el stock disponible (${Formatters.formatQuantity(availableStock)})")
        return
      }
      current[idx] = current[idx].copy(product = product.copy(stock = availableStock), quantity = newQty)
      setActiveSaleCartItems(current)
    }
  }

  fun removeFromSaleCart(productId: Long) {
    setActiveSaleCartItems(_saleCart.value.filterNot { it.product.id == productId })
  }

  fun clearSaleCart() {
    setActiveSaleCartItems(emptyList())
  }

  fun confirmSale(
    discountCents: Long,
    paymentMethod: PaymentMethod,
    amountPaidCents: Long,
    notes: String,
    customerName: String = "",
    paymentAccountId: Long? = null,
    onDone: () -> Unit = {},
  ) {
    if (_isBusy.value) return
    val cartSnapshot = _saleCart.value
    val lines = cartSnapshot.map { SaleCartLine(it.product.id, it.quantity) }
    val depletedNames = cartSnapshot
      .filter { (it.product.stock - it.quantity) <= 0.0001 }
      .map { it.product.name }
      .distinct()
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          if (!requirePermission("sales.create", "Registrar ventas")) return@launch
          val cfg = appState.value.config
          val currencyCode = cfg?.currencyCode ?: "CUP"
          val currencySymbol = cfg?.currencySymbol ?: "CUP "
          val now = System.currentTimeMillis()
          val subtotal = cartSnapshot.sumOf { kotlin.math.round(it.product.salePriceCents * it.quantity).toLong() }
          val totalCost = cartSnapshot.sumOf { kotlin.math.round(it.product.costPriceCents * it.quantity).toLong() }
          syncManager.postSale(
            lines = lines,
            customerName = customerName,
            paymentMethod = paymentMethod,
            amountPaidCents = amountPaidCents,
            discountCents = discountCents,
            notes = notes,
            paymentAccountId = paymentAccountId,
          ).onSuccess { (resp, queuedOffline) ->
            if (_saleCartTabs.value.size > 1) {
              closeSaleCart(_activeSaleCartIndex.value)
            } else {
              closeSaleCart(0)
            }
            val receiptNum = resp?.receiptNumber ?: "OFFLINE-${now % 100000}"
            val resolvedTotal = resp?.totalCents ?: (subtotal - discountCents).coerceAtLeast(0L)
            val resolvedChange = resp?.changeCents ?: (amountPaidCents - resolvedTotal).coerceAtLeast(0L)
            val syntheticSale = SaleWithItems(
              sale = SaleEntity(
                id = resp?.saleId ?: now,
                receiptNumber = receiptNum,
                clientOperationId = "srv-$now",
                customerName = customerName,
                currencyCode = currencyCode,
                currencySymbol = currencySymbol,
                subtotalCents = resp?.subtotalCents ?: subtotal,
                discountCents = resp?.discountCents ?: discountCents,
                totalCents = resolvedTotal,
                totalCostCents = totalCost,
                grossProfitCents = resolvedTotal - totalCost,
                paymentMethod = paymentMethod.label,
                paymentAccountId = paymentAccountId,
                amountPaidCents = amountPaidCents,
                changeCents = resolvedChange,
                notes = notes,
                performedBy = user,
                timestamp = now,
                shiftId = activeShift.value?.id,
              ),
              items = cartSnapshot.map { entry ->
                val lineTot = kotlin.math.round(entry.product.salePriceCents * entry.quantity).toLong()
                val lineCost = kotlin.math.round(entry.product.costPriceCents * entry.quantity).toLong()
                SaleItemEntity(
                  saleId = resp?.saleId ?: now,
                  productId = entry.product.id,
                  productCodeSnapshot = entry.product.code,
                  productNameSnapshot = entry.product.name,
                  quantity = entry.quantity,
                  unitPriceCents = entry.product.salePriceCents,
                  unitCostCents = entry.product.costPriceCents,
                  lineTotalCents = lineTot,
                  lineCostCents = lineCost,
                )
              },
            )
            reconcileSaleCartsWithStock(syncManager.myAssignedStock.value)
            _lastCompletedSale.value = syntheticSale
            notify(
              if (queuedOffline) "Venta guardada sin conexión (pendiente de sincronizar)"
              else "Venta $receiptNum confirmada en servidor"
            )
            onDone()
          }.onFailure {
            notify(it.message ?: "Error al confirmar la venta en servidor")
          }
        } else {
          repository.confirmSale(
            lines = lines,
            discountCents = discountCents,
            paymentMethod = paymentMethod,
            amountPaidCents = amountPaidCents,
            notes = notes,
            performedBy = user,
            customerName = customerName,
            paymentAccountId = paymentAccountId,
          ).onSuccess { sale ->
            if (_saleCartTabs.value.size > 1) {
              closeSaleCart(_activeSaleCartIndex.value)
            } else {
              closeSaleCart(0)
            }
            val cartNotes = reconcileSaleCartsWithStock(repository.getStockSnapshot())
            _lastCompletedSale.value = sale
            val depletedNotice = if (cartNotes.isNotEmpty()) {
              " • ${cartNotes.take(2).joinToString("; ")}" +
                if (cartNotes.size > 2) " (+${cartNotes.size - 2})" else ""
            } else if (depletedNames.isNotEmpty()) {
              " • Agotado: ${depletedNames.take(3).joinToString(", ")}" +
                if (depletedNames.size > 3) " (+${depletedNames.size - 3})" else ""
            } else {
              ""
            }
            notify("Venta ${sale.sale.receiptNumber} confirmada$depletedNotice")
            onDone()
          }.onFailure {
            notify(it.message ?: "Error al confirmar la venta")
          }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun processSaleReturn(
    saleId: Long,
    returnLines: List<SaleReturnLine>,
    refundMethod: PaymentMethod,
    reason: String,
    onDone: () -> Unit = {},
  ) {
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.processSaleReturn(
          saleId = saleId,
          returnLines = returnLines,
          refundMethod = refundMethod,
          reason = reason,
          performedBy = user,
        ).onSuccess { updatedSale ->
          _lastCompletedSale.value = updatedSale
          notify("Devolución registrada en ${updatedSale.sale.receiptNumber}")
          onDone()
        }.onFailure {
          notify(it.message ?: "Error al registrar devolución")
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun dismissReceiptDialog() {
    _lastCompletedSale.value = null
  }

  fun openReceipt(sale: SaleWithItems) {
    _lastCompletedSale.value = sale
  }

  fun dismissPurchaseReceiptDialog() {
    _lastCompletedPurchase.value = null
  }

  fun openPurchaseReceipt(purchase: PurchaseWithItems) {
    _lastCompletedPurchase.value = purchase
  }

  // Purchase Cart
  fun addToPurchaseCart(product: ProductEntity, quantity: Double, unitCostCents: Long) {
    if (quantity <= 0.0 || unitCostCents < 0L) {
      notify("Ingresa cantidad y costo unitario válidos")
      return
    }
    val current = _purchaseCart.value.toMutableList()
    val idx = current.indexOfFirst { it.product.id == product.id }
    if (idx >= 0) {
      current[idx] = PurchaseCartEntry(product, quantity, unitCostCents)
    } else {
      current.add(PurchaseCartEntry(product, quantity, unitCostCents))
    }
    _purchaseCart.value = current
  }

  fun removeFromPurchaseCart(productId: Long) {
    _purchaseCart.value = _purchaseCart.value.filterNot { it.product.id == productId }
  }

  fun confirmPurchase(
    supplierName: String,
    purchaseDate: Long,
    paymentMethod: PaymentMethod,
    notes: String,
    onDone: () -> Unit,
  ) {
    if (!requireAdminAccess("Registrar compras")) return
    if (_isBusy.value) return
    val lines = _purchaseCart.value.map { PurchaseCartLine(it.product.id, it.quantity, it.unitCostCents) }
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.confirmPurchase(
          supplierName = supplierName,
          purchaseDate = purchaseDate,
          lines = lines,
          paymentMethod = paymentMethod,
          notes = notes,
          performedBy = user,
        ).onSuccess { purchaseId ->
          _purchaseCart.value = emptyList()
          reconcileSaleCartsWithStock(repository.getStockSnapshot())
          val fullPurchase = runCatching { repository.getPurchaseWithItems(purchaseId) }.getOrNull()
          if (fullPurchase != null) {
            _lastCompletedPurchase.value = fullPurchase
          }
          notify("Entrada registrada y costo promedio actualizado")
          onDone()
        }.onFailure {
          notify(it.message ?: "Error al registrar compra")
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun markPurchaseAsPaid(purchaseId: Long, method: PaymentMethod, onDone: () -> Unit = {}) {
    if (!requireAdminAccess("Pagar compras")) return
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.markPurchaseAsPaid(purchaseId, method, user)
          .onSuccess { notify("Pago de entrada registrado en caja"); onDone() }
          .onFailure { notify(it.message ?: "Error al registrar pago") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun recordExpense(
    category: ExpenseCategory,
    concept: String,
    amountCents: Long,
    expenseDate: Long,
    paymentMethod: PaymentMethod,
    notes: String,
    onDone: () -> Unit,
  ) {
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          if (!requirePermission("expenses.create", "Registrar gastos")) return@launch
          syncManager.postExpense(
            category = category.label,
            concept = concept,
            amountCents = amountCents,
            paymentMethod = paymentMethod,
            notes = notes,
          ).onSuccess { queuedOffline ->
            notify(if (queuedOffline) "Gasto guardado sin conexión (pendiente)" else "Gasto registrado en servidor")
            onDone()
          }.onFailure {
            notify(it.message ?: "Error al registrar gasto")
          }
        } else {
          repository.recordExpense(
            category = category,
            concept = concept,
            amountCents = amountCents,
            expenseDate = expenseDate,
            paymentMethod = paymentMethod,
            notes = notes,
            performedBy = user,
          ).onSuccess {
            notify("Gasto registrado")
            onDone()
          }.onFailure {
            notify(it.message ?: "Error al registrar gasto")
          }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun updateExpense(
    expenseId: Long,
    category: ExpenseCategory,
    concept: String,
    amountCents: Long,
    expenseDate: Long,
    paymentMethod: PaymentMethod,
    notes: String,
    onDone: () -> Unit,
  ) {
    if (_isBusy.value) return
    val caller = currentAuthUsername() ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.updateExpense(
          expenseId = expenseId,
          category = category,
          concept = concept,
          amountCents = amountCents,
          expenseDate = expenseDate,
          paymentMethod = paymentMethod,
          notes = notes,
          callerUsername = caller,
        ).onSuccess {
          notify("Gasto actualizado")
          onDone()
        }.onFailure {
          notify(it.message ?: "Error al actualizar gasto")
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun deleteExpense(expenseId: Long, onDone: () -> Unit = {}) {
    if (_isBusy.value) return
    val caller = currentAuthUsername() ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.deleteExpense(expenseId, callerUsername = caller)
          .onSuccess {
            notify("Gasto eliminado")
            onDone()
          }
          .onFailure {
            notify(it.message ?: "Error al eliminar gasto")
          }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun recordManualCashMovement(
    isIncome: Boolean,
    amountCents: Long,
    description: String,
    paymentMethod: PaymentMethod = PaymentMethod.CASH,
    onDone: () -> Unit,
  ) {
    if (!requireAdminAccess("Movimientos manuales de caja")) return
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.recordManualCashMovement(isIncome, amountCents, description, user, paymentMethod)
          .onSuccess {
            notify(if (isIncome) "Entrada registrada correctamente" else "Salida registrada correctamente")
            onDone()
          }
          .onFailure { notify(it.message ?: "Error al registrar movimiento de caja") }
      } catch (e: Exception) {
        notify(e.message ?: "Error inesperado en movimiento de caja")
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun openShift(openingCashCents: Long, notes: String, onDone: () -> Unit) {
    val defaultRegId = appState.value.cashRegisters.firstOrNull { it.isActive }?.id ?: 1L
    openServerShift(defaultRegId, openingCashCents, notes, onDone)
  }

  fun openServerShift(registerId: Long, openingCashCents: Long, notes: String, onDone: () -> Unit) {
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          syncManager.openShift(registerId, openingCashCents, notes)
            .onSuccess {
              notify("Turno #${it.shiftId} abierto en caja #$registerId")
              onDone()
            }
            .onFailure { notify(it.message ?: "No se pudo abrir el turno") }
        } else {
          repository.openShift(openingCashCents, notes, user)
            .onSuccess { notify("Turno abierto correctamente"); onDone() }
            .onFailure { notify(it.message ?: "No se pudo abrir el turno") }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun closeShift(
    shiftId: Long,
    countedCashCents: Long,
    breakdownJson: String,
    notes: String,
    stockDifferenceCents: Long = 0L,
    reportedTransferCents: Long = 0L,
    stockAdjustments: List<ShiftStockAdjustment> = emptyList(),
    onDone: () -> Unit,
  ) {
    if (!appState.value.canCloseSelfShift) {
      notify("No tienes permiso para cerrar el turno.")
      return
    }
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          val physicalInv = appState.value.myAssignedStockByProductId.toMutableMap()
          stockAdjustments.forEach { adj -> physicalInv[adj.productId] = adj.realStock }
          val denomMap = runCatching {
            val arr = org.json.JSONArray(breakdownJson)
            buildMap {
              for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val label = obj.optString("label").ifBlank { obj.optLong("valueCents").toString() }
                val count = obj.optInt("qty", obj.optInt("count", 0))
                if (count > 0) put(label, count)
              }
            }
          }.getOrDefault(emptyMap())

          syncManager.closeShift(
            shiftId = shiftId,
            countedCashCents = countedCashCents,
            physicalInventory = physicalInv,
            notes = notes,
            denominationBreakdownJson = breakdownJson,
            denominationBreakdownMap = denomMap,
          ).onSuccess { resp ->
            reconcileSaleCartsWithStock(syncManager.myAssignedStock.value)
            notify("Turno #${resp.shiftId} cerrado y entrega de efectivo registrada")
            onDone()
          }.onFailure {
            notify(it.message ?: "No se pudo cerrar el turno en servidor")
          }
        } else {
          repository.closeShift(
            shiftId = shiftId,
            countedCashCents = countedCashCents,
            breakdownJson = breakdownJson,
            notes = notes,
            username = user,
            stockDifferenceCents = stockDifferenceCents,
            reportedTransferCents = reportedTransferCents,
            stockAdjustments = stockAdjustments,
          )
            .onSuccess {
              reconcileSaleCartsWithStock(repository.getStockSnapshot())
              notify("Turno cerrado y cuadre guardado")
              onDone()
            }
            .onFailure { notify(it.message ?: "No se pudo cerrar el turno") }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun postGlobalClose(
    countedByRegister: Map<Long, Long>,
    treasuryCountedCents: Long,
    notes: String,
    onDone: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (!requirePermission("cash.close", "Cierre global de cajas")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.postGlobalClose(countedByRegister, treasuryCountedCents, notes)
          .onSuccess {
            notify("Cierre global #${it.closingId} completado • Cajas reiniciadas a 0")
            onDone()
          }
          .onFailure { notify(it.message ?: "Error al ejecutar el cierre global") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun createCashRegister(
    name: String,
    location: String,
    openingFloatCents: Long,
    onDone: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (!requirePermission("cash.close", "Crear caja registradora")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.createCashRegister(name, location, openingFloatCents)
          .onSuccess {
            notify("Caja '$name' creada en servidor")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo crear la caja") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun authorizeUserOnRegister(registerId: Long, userId: Long, onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!requirePermission("cash.close", "Autorizar cajero en caja")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.authorizeUserOnRegister(registerId, userId)
          .onSuccess {
            notify("Usuario autorizado en la caja #$registerId")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo autorizar en la caja") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun reopenLastShift(shiftId: Long, onDone: () -> Unit = {}) {
    if (!requireAdminAccess("Reabrir turnos")) return
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.reopenLastShift(shiftId, user)
          .onSuccess {
            reconcileSaleCartsWithStock(repository.getStockSnapshot())
            notify("Turno #$shiftId reabierto correctamente")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo reabrir el turno") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun updateOpeningCashBalance(newBalanceCents: Long, onDone: () -> Unit) {
    if (!requireAdminAccess("Ajustar saldo inicial")) return
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.setOpeningCashBalance(newBalanceCents, user)
          .onSuccess {
            notify("Saldo inicial actualizado")
            onDone()
          }
          .onFailure { notify(it.message ?: "Error actualizando saldo inicial") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  // Settings & License
  fun updateBusinessSettings(
    businessName: String,
    ownerName: String,
    currencyCode: String,
    currencySymbol: String,
    dateFormatPattern: String,
    reportHeaderInfo: String,
    reportFooterNote: String,
    inventoryValuationMethod: String,
  ) {
    if (!requireAdminAccess("Configuración del negocio")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          syncManager.updateBusinessConfig(
            businessName = businessName,
            ownerName = ownerName,
            currencyCode = currencyCode,
            currencySymbol = currencySymbol,
            dateFormatPattern = dateFormatPattern,
            reportHeaderInfo = reportHeaderInfo,
            reportFooterNote = reportFooterNote,
          )
            .onSuccess { notify("Configuración guardada") }
            .onFailure { notify(it.message ?: "Error al guardar configuración") }
        } else {
          repository.updateBusinessSettings(
            businessName = businessName,
            ownerName = ownerName,
            currencyCode = currencyCode,
            currencySymbol = currencySymbol,
            dateFormatPattern = dateFormatPattern,
            reportHeaderInfo = reportHeaderInfo,
            reportFooterNote = reportFooterNote,
            inventoryValuationMethod = inventoryValuationMethod,
            callerUsername = caller,
          ).onSuccess { notify("Configuración guardada") }
            .onFailure { notify(it.message ?: "Error al guardar configuración") }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun changePassword(currentPassword: String, newPassword: String, onDone: () -> Unit) {
    if (!appState.value.isServerMode && !requireAdminAccess("Cambiar contraseña del administrador")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          syncManager.changeOwnPassword(currentPassword, newPassword)
            .onSuccess {
              notify("Contraseña actualizada en servidor")
              onDone()
            }
            .onFailure { notify(it.message ?: "No se pudo cambiar la contraseña") }
        } else {
          repository.changeAdminPassword(currentPassword, newPassword, callerUsername = caller)
            .onSuccess {
              notify("Contraseña actualizada correctamente")
              onDone()
            }
            .onFailure { notify(it.message ?: "No se pudo cambiar la contraseña") }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun requestLicenseCode(onRequested: (Int) -> Unit) {
    if (!requireAdminAccess("Licencia")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.requestLicenseCode()
          .onSuccess { number ->
            notify("Código solicitado: $number")
            onRequested(number)
          }
          .onFailure { notify(it.message ?: "No se pudo solicitar un código") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun activateLicenseCode(number: Int, pastedCode: String, onActivated: () -> Unit) {
    if (!requireAdminAccess("Licencia")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.activateLicenseCode(number, pastedCode)
          .onSuccess {
            notify("Licencia activada por un mes")
            onActivated()
          }
          .onFailure { notify(it.message ?: "Código de licencia inválido") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  // PDF Generation, Sharing, Printing & Saving
  fun buildReportPayload(type: ReportType, fromMs: Long, toMs: Long): ReportPayload? {
    if (appState.value.isSeller) return null
    val state = appState.value
    val cfg = state.config ?: return null
    return pdfGenerator.buildReportPayload(
      type = type,
      config = cfg,
      fromMs = fromMs,
      toMs = toMs,
      products = state.products,
      sales = state.sales,
      purchases = state.purchases,
      expenses = state.expenses,
      movements = state.movements,
      cashMovements = state.cashMovements,
      cashSummaryAllTime = state.cashSummary,
    )
  }

  fun shareReceiptPdf(sale: SaleWithItems) {
    val cfg = appState.value.config ?: return
    val sellerLabel = resolveUserDisplayName(sale.sale.performedBy)
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateReceiptPdf(sale, cfg, attendedByLabel = sellerLabel)
          pdfGenerator.sharePdf(file, "Compartir comprobante ${sale.sale.receiptNumber}")
        }.onFailure { notify("No se pudo generar el comprobante PDF: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printTicket(sale: SaleWithItems) {
    val config = appState.value.config ?: return
    val sellerLabel = resolveUserDisplayName(sale.sale.performedBy)
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        TicketPrinter(mac, widthMm, encoding).printSale(sale, config, attendedByLabel = sellerLabel)
          .onSuccess { notify("Ticket de venta enviado a la impresora") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printExpenseTicket(expense: ExpenseEntity) {
    val config = appState.value.config ?: return
    val actorLabel = resolveUserDisplayName(expense.performedBy)
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        TicketPrinter(mac, widthMm, encoding).printExpense(expense, config, performedByLabel = actorLabel)
          .onSuccess { notify("Ticket de gasto enviado a la impresora") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun shareExpensePdf(expense: ExpenseEntity) {
    val cfg = appState.value.config ?: return
    val actorLabel = resolveUserDisplayName(expense.performedBy)
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateExpenseReceiptPdf(expense, cfg, performedByLabel = actorLabel)
          pdfGenerator.sharePdf(file, "Compartir gasto #${expense.id}")
        }.onFailure { notify("No se pudo generar el PDF de gasto: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveExpensePdfToUri(context: Context, uri: Uri, expense: ExpenseEntity) {
    val cfg = appState.value.config ?: return
    val actorLabel = resolveUserDisplayName(expense.performedBy)
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val file = pdfGenerator.generateExpenseReceiptPdf(expense, cfg, performedByLabel = actorLabel)
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
          } ?: error("No se pudo abrir la ubicación elegida")
        }
        notify("PDF de gasto guardado correctamente")
      } catch (e: Exception) {
        notify("No se pudo guardar el PDF: ${e.message}")
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printExpensePdf(activityContext: Context, expense: ExpenseEntity) {
    val cfg = appState.value.config ?: return
    val actorLabel = resolveUserDisplayName(expense.performedBy)
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateExpenseReceiptPdf(expense, cfg, performedByLabel = actorLabel)
          pdfGenerator.printPdf(activityContext, file, "Gasto #${expense.id}")
        }.onFailure { notify("No se pudo imprimir el PDF: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printPurchaseTicket(purchase: PurchaseWithItems) {
    if (!requireAdminAccess("Entradas de mercancía")) return
    val config = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        TicketPrinter(mac, widthMm, encoding).printPurchase(purchase, config)
          .onSuccess { notify("Ticket de entrada enviado a la impresora") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun sharePurchasePdf(purchase: PurchaseWithItems) {
    if (!requireAdminAccess("Entradas de mercancía")) return
    val cfg = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generatePurchaseReceiptPdf(purchase, cfg)
          pdfGenerator.sharePdf(file, "Compartir entrada ${purchase.purchase.invoiceNumber}")
        }.onFailure { notify("No se pudo generar el PDF de entrada: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun savePurchasePdfToUri(context: Context, uri: Uri, purchase: PurchaseWithItems) {
    if (!requireAdminAccess("Entradas de mercancía")) return
    val cfg = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val file = pdfGenerator.generatePurchaseReceiptPdf(purchase, cfg)
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
          } ?: error("No se pudo abrir la ubicación elegida")
        }
        notify("PDF de entrada guardado correctamente")
      } catch (e: Exception) {
        notify("No se pudo guardar el PDF: ${e.message}")
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printPurchasePdf(activityContext: Context, purchase: PurchaseWithItems) {
    if (!requireAdminAccess("Entradas de mercancía")) return
    val cfg = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generatePurchaseReceiptPdf(purchase, cfg)
          pdfGenerator.printPdf(activityContext, file, "Entrada ${purchase.purchase.invoiceNumber}")
        }.onFailure { notify("No se pudo imprimir el PDF: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  private fun buildShiftReportLines(shift: WorkShiftEntity, widthMm: Int): List<String> {
    val st = appState.value
    val cfg = st.config
    val sym = cfg?.currencySymbol ?: "CUP "
    val df = cfg?.dateFormatPattern ?: "dd/MM/yyyy"
    return TicketPrinter.shiftPreview(
      shift = shift,
      symbol = sym,
      dateFormat = df,
      paperWidthMm = widthMm,
      businessName = cfg?.businessName.orEmpty(),
      sales = st.sales,
      purchases = st.purchases,
      expenses = st.expenses,
      writeOffMovements = st.movements,
      lowStockProducts = if (shift.closedAt == null) {
        st.products.filter { it.isActive && it.stock <= it.minStock && it.id !in st.alertedLowStockIds }
      } else {
        st.products.filter { it.isActive && it.stock <= it.minStock }
      },
      cashMovements = st.cashMovements,
      valuationMethod = cfg?.inventoryValuationMethod ?: "SALE_PRICE",
      products = st.products,
    ).lines()
  }

  fun printShiftTicket(shiftId: Long) {
    if (!requireAdminAccess("Cierre de turno")) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val shift = repository.getShift(shiftId) ?: return@launch
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        val lines = buildShiftReportLines(shift, widthMm)
        val mac = repository.getTicketPrinterMac()
        TicketPrinter(mac, widthMm, encoding).printText(lines)
          .onSuccess { notify("Ticket de cierre enviado") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveShiftPdfToUri(context: Context, uri: Uri, shiftId: Long) {
    if (!requireAdminAccess("Cierre de turno")) return
    val st = appState.value
    val cfg = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val shift = repository.getShift(shiftId) ?: return@launch
        val file = pdfGenerator.generateShiftReportPdf(
          shift = shift,
          config = cfg,
          sales = st.sales,
          purchases = st.purchases,
          expenses = st.expenses,
          cashMovements = st.cashMovements,
          inventoryMovements = st.movements,
          products = st.products,
        )
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
          } ?: error("No se pudo abrir la ubicación elegida")
        }
        notify("Balance PDF del turno guardado")
      } catch (e: Exception) {
        notify("No se pudo guardar el PDF: ${e.message}")
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun shareShiftPdf(shiftId: Long) {
    if (!requireAdminAccess("Cierre de turno")) return
    val st = appState.value
    val cfg = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val shift = repository.getShift(shiftId) ?: return@launch
        val file = pdfGenerator.generateShiftReportPdf(
          shift = shift,
          config = cfg,
          sales = st.sales,
          purchases = st.purchases,
          expenses = st.expenses,
          cashMovements = st.cashMovements,
          inventoryMovements = st.movements,
          products = st.products,
        )
        pdfGenerator.sharePdf(file, "Balance de turno ${shift.id}")
      } catch (e: Exception) {
        notify("No se pudo generar el PDF: ${e.message}")
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printTestTicket() {
    val config = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        TicketPrinter(mac, widthMm, encoding).printTest(config)
          .onSuccess { notify("Ticket de prueba enviado") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun setTicketPrinterMac(mac: String?, onDone: () -> Unit) {
    viewModelScope.launch {
      repository.setTicketPrinterMac(mac)
      notify(if (mac.isNullOrBlank()) "Impresora desvinculada" else "Impresora guardada")
      onDone()
    }
  }

  fun setPrinterPaperWidthMm(widthMm: Int) {
    viewModelScope.launch {
      repository.setPrinterPaperWidthMm(widthMm)
      notify("Formato de papel: ${if (widthMm >= 80) "80 mm" else "58 mm"}")
    }
  }

  fun setPrinterEncoding(encoding: PrinterTextEncoding) {
    viewModelScope.launch {
      repository.setPrinterEncoding(encoding)
      notify("Codificación de impresora: ${encoding.label}")
    }
  }

  fun printPartialCutTicket(draft: PartialCutDraft) {
    val config = appState.value.config ?: return
    val shift = activeShift.value
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        val lines = TicketPrinter.partialSalesCutPreview(draft, shift, config, widthMm).lines() + " "
        TicketPrinter(mac, widthMm, encoding).printText(lines)
          .onSuccess { notify("Corte de ventas enviado a la impresora") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printInventoryStockTicket() {
    if (!requireAdminAccess("Inventario")) return
    val st = appState.value
    val config = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        val lines = TicketPrinter.inventoryStockPreview(st.products, config, widthMm).lines() + " "
        TicketPrinter(mac, widthMm, encoding).printText(lines)
          .onSuccess { notify("Ticket de inventario enviado a la impresora") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun shareAvailableInventoryPdf() {
    if (!requireAdminAccess("Inventario")) return
    val st = appState.value
    val cfg = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateAvailableInventoryPdf(st.products, cfg)
          pdfGenerator.sharePdf(file, "Compartir inventario disponible")
        }.onFailure { notify("No se pudo generar el PDF: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveAvailableInventoryPdfToUri(context: Context, uri: Uri) {
    if (!requireAdminAccess("Inventario")) return
    val st = appState.value
    val cfg = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val file = pdfGenerator.generateAvailableInventoryPdf(st.products, cfg)
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
          } ?: error("No se pudo abrir la ubicación elegida")
        }
        notify("PDF de inventario guardado correctamente")
      } catch (e: Exception) {
        notify("No se pudo guardar el PDF: ${e.message}")
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printAvailableInventoryPdf(activityContext: Context) {
    if (!requireAdminAccess("Inventario")) return
    val st = appState.value
    val cfg = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateAvailableInventoryPdf(st.products, cfg)
          pdfGenerator.printPdf(activityContext, file, "Inventario disponible")
        }.onFailure { notify("No se pudo imprimir el PDF: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printReceiptPdf(activityContext: Context, sale: SaleWithItems) {
    val cfg = appState.value.config ?: return
    val sellerLabel = resolveUserDisplayName(sale.sale.performedBy)
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateReceiptPdf(sale, cfg, attendedByLabel = sellerLabel)
          pdfGenerator.printPdf(activityContext, file, "Comprobante ${sale.sale.receiptNumber}")
        }.onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun shareReportPdf(payload: ReportPayload) {
    if (!requireAdminAccess("Informes")) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateReportPdf(payload)
          pdfGenerator.sharePdf(file, "Compartir ${payload.type.title}")
        }.onFailure { notify("No se pudo generar el PDF: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printReportPdf(activityContext: Context, payload: ReportPayload) {
    if (!requireAdminAccess("Informes")) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateReportPdf(payload)
          pdfGenerator.printPdf(activityContext, file, payload.type.title)
        }.onFailure { notify("No se pudo imprimir el informe: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveReportPdfToUri(context: Context, uri: Uri, payload: ReportPayload) {
    if (!requireAdminAccess("Informes")) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val tempFile = pdfGenerator.generateReportPdf(payload)
          withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri)?.use { out ->
              tempFile.inputStream().use { it.copyTo(out) }
            } ?: error("No se pudo abrir la ubicación elegida")
          }
        }.onSuccess { notify("Informe PDF guardado correctamente") }
          .onFailure { notify("Error al guardar PDF: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  // Backup Export & Verified Restore (ZIP + JSON backwards compatibility)
  fun exportBackupToUri(context: Context, uri: Uri) {
    if (!requireAdminAccess("Copias de seguridad")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri)?.use { out ->
              backupManager.createBackupZip(out)
            } ?: error("No se pudo escribir en la ubicación seleccionada")
          }
        }.onSuccess { notify("Copia de seguridad ZIP guardada con verificación SHA-256") }
          .onFailure { notify("Error al crear copia: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun inspectBackupUri(context: Context, uri: Uri) {
    if (!requireAdminAccess("Copias de seguridad")) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val inspected = runCatching {
          val tempZip = File(context.cacheDir, "restore_preview_${System.currentTimeMillis()}.zip")
          var isZip = false
          withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { input ->
              val header = ByteArray(2)
              val read = input.read(header)
              isZip = read == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
              if (isZip) {
                tempZip.outputStream().use { out ->
                  out.write(header, 0, read)
                  input.copyTo(out)
                }
              } else {
                val rest = input.readBytes()
                val combined = if (read > 0) header.copyOf(read) + rest else rest
                tempZip.delete()
                return@withContext String(combined, StandardCharsets.UTF_8) to null
              }
            } ?: error("No se pudo leer el archivo")
            null to tempZip
          }
        }
        if (inspected.isFailure) {
          notify("Error leyendo archivo: ${inspected.exceptionOrNull()?.message}")
          return@launch
        }
        val (rawJson, tempZip) = inspected.getOrThrow()
        if (tempZip != null) {
          backupManager.validateBackupZip(tempZip)
            .onSuccess {
              _pendingBackupPreview.value?.cachedZipFilePath?.let { old -> File(old).delete() }
              _pendingBackupPreview.value = it
            }
            .onFailure {
              tempZip.delete()
              notify(it.message ?: "Archivo ZIP de copia inválido")
            }
        } else if (rawJson != null) {
          backupManager.validateBackup(rawJson)
            .onSuccess {
              _pendingBackupPreview.value?.cachedZipFilePath?.let { old -> File(old).delete() }
              _pendingBackupPreview.value = it
            }
            .onFailure { notify(it.message ?: "Archivo de copia inválido") }
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun cancelBackupRestore() {
    _pendingBackupPreview.value?.cachedZipFilePath?.let { runCatching { File(it).delete() } }
    _pendingBackupPreview.value = null
  }

  fun confirmBackupRestore() {
    if (!requireAdminAccess("Copias de seguridad")) return
    val preview = _pendingBackupPreview.value ?: return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val result = if (preview.isZip) {
          backupManager.restoreVerifiedZip(preview)
        } else {
          backupManager.restoreVerifiedBackup(preview)
        }
        result
          .onSuccess {
            preview.cachedZipFilePath?.let { runCatching { File(it).delete() } }
            _pendingBackupPreview.value = null
            resetAllSaleCarts()
            _purchaseCart.value = emptyList()
            notify("Copia de seguridad restaurada correctamente")
          }
          .onFailure {
            notify(it.message ?: "Fallo al restaurar. Datos originales intactos.")
          }
      } finally {
        _isBusy.value = false
      }
    }
  }

  // Audits & Payment Accounts
  fun computeCashAuditSnapshot(): CashAuditSnapshot {
    val st = appState.value
    return repository.computeCashAuditSnapshot(
      sales = st.sales,
      purchases = st.purchases,
      expenses = st.expenses,
      cashMovements = st.cashMovements,
    )
  }

  fun saveCashDenomination(
    existingId: Long?,
    currencyCode: String,
    valueCents: Long,
    label: String,
    isCoin: Boolean,
    onDone: () -> Unit,
  ) {
    if (!requireAdminAccess("Denominaciones")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.saveCashDenomination(existingId, currencyCode, valueCents, label, isCoin, callerUsername = caller)
          .onSuccess {
            notify("Denominación guardada")
            onDone()
          }
          .onFailure { notify(it.message ?: "Error al guardar denominación") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun deleteCashDenomination(id: Long) {
    if (!requireAdminAccess("Denominaciones")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.deleteCashDenomination(id, callerUsername = caller)
          .onSuccess { notify("Denominación eliminada") }
          .onFailure { notify(it.message ?: "Error al eliminar denominación") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveCashAudit(
    snapshot: CashAuditSnapshot,
    countedCashCents: Long,
    breakdownJson: String,
    notes: String,
    onDone: () -> Unit,
  ) {
    if (!requireAdminAccess("Cuadre de caja")) return
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.saveCashAudit(snapshot, countedCashCents, breakdownJson, notes, user)
          .onSuccess {
            notify("Cuadre de caja guardado")
            onDone()
          }
          .onFailure { notify(it.message ?: "Error al guardar cuadre de caja") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun buildInventoryAuditDraft(
    products: List<ProductEntity> = appState.value.products,
    movements: List<InventoryMovementEntity> = appState.value.movements,
  ): List<InventoryAuditDraftLine> {
    return repository.buildInventoryAuditDraft(products, movements)
  }

  fun saveInventoryAudit(
    lines: List<InventoryAuditDraftLine>,
    applyAdjustments: Boolean,
    notes: String,
    onDone: () -> Unit,
  ) {
    if (!requireAdminAccess("Cuadre de inventario")) return
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.saveInventoryAudit(lines, applyAdjustments, notes, user)
          .onSuccess {
            notify("Cuadre de inventario guardado")
            onDone()
          }
          .onFailure { notify(it.message ?: "Error al guardar cuadre de inventario") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun savePaymentAccount(
    existingId: Long?,
    holderName: String,
    bankName: String,
    accountOrCardNumber: String,
    phoneNumber: String,
    currencyCode: String,
    qrImagePath: String?,
    supportsTransfer: Boolean,
    supportsTransfermovil: Boolean,
    keepExistingQrWhenNull: Boolean,
    onDone: () -> Unit,
  ) {
    if (!requireAdminAccess("Cuentas de cobro")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.savePaymentAccount(
          existingId = existingId,
          holderName = holderName,
          bankName = bankName,
          accountOrCardNumber = accountOrCardNumber,
          phoneNumber = phoneNumber,
          currencyCode = currencyCode,
          qrImagePath = qrImagePath,
          supportsTransfer = supportsTransfer,
          supportsTransfermovil = supportsTransfermovil,
          keepExistingQrWhenNull = keepExistingQrWhenNull,
          callerUsername = caller,
        ).onSuccess {
          notify("Cuenta de cobro guardada")
          onDone()
        }.onFailure {
          notify(it.message ?: "Error al guardar cuenta")
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun deletePaymentAccount(id: Long) {
    if (!requireAdminAccess("Cuentas de cobro")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        repository.deletePaymentAccount(id, callerUsername = caller)
          .onSuccess { notify("Cuenta eliminada") }
          .onFailure { notify(it.message ?: "Error al eliminar cuenta") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
  private data class Penta<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)

  data class ShiftDiscrepancyAlert(
    val shiftId: Long,
    val username: String,
    val displayName: String,
    val closedAtMs: Long,
    val netBalanceCents: Long,
    val valuationLabel: String,
  ) {
    val isSurplus: Boolean get() = netBalanceCents > 0L
  }

  companion object {
    const val MAX_SALE_CARTS = 8

    fun extractDiscrepantShiftAlerts(
      shifts: List<WorkShiftEntity>,
      users: List<UserAccountEntity>,
    ): List<ShiftDiscrepancyAlert> {
      return shifts.mapNotNull { shift ->
        val closedAt = shift.closedAt ?: return@mapNotNull null
        val json = runCatching { org.json.JSONObject(shift.summaryJson) }.getOrNull() ?: return@mapNotNull null
        val effectiveValuation = json.optString("valuationMethod", "SALE_PRICE")
        val cashDiff = shift.differenceCents ?: 0L
        val transferDiff = json.optLong("transferDifferenceCents", 0L)
        val stockDiff = json.optLong("stockDifferenceCents", 0L)
        val excessUnits = json.optDouble("excessUnits", 0.0)
        val eval = com.example.core.evaluateShiftCuadre(
          cashDiffCents = cashDiff,
          transferDiffCents = transferDiff,
          stockValueCents = stockDiff,
          valuationMethod = effectiveValuation,
          excessUnits = excessUnits,
        )
        val isComp = json.optBoolean("isCompensated", false) || eval.isCompensated
        if (isComp || kotlin.math.abs(eval.netBalanceCents) <= 1L) return@mapNotNull null
        val displayName = users.firstOrNull { it.username.equals(shift.username, ignoreCase = true) }
          ?.displayName?.takeIf { it.isNotBlank() } ?: shift.username
        ShiftDiscrepancyAlert(
          shiftId = shift.id,
          username = shift.username,
          displayName = displayName,
          closedAtMs = closedAt,
          netBalanceCents = eval.netBalanceCents,
          valuationLabel = if (effectiveValuation == "COST_PRICE") "al costo" else "a p. venta",
        )
      }.sortedByDescending { it.closedAtMs }
    }

    fun activeLicenseAlertTier(status: LicenseStatus): String? = when (status) {
      is LicenseStatus.Expired -> "EXPIRED"
      is LicenseStatus.Trial -> when {
        status.daysRemaining <= 1 -> "TRIAL_URGENT"
        status.daysRemaining <= 5 -> "TRIAL_SOON"
        else -> null
      }
      is LicenseStatus.Active -> when {
        status.daysRemaining <= 2 -> "ACTIVE_URGENT"
        status.daysRemaining <= 7 -> "ACTIVE_SOON"
        else -> null
      }
    }

    fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return NexoViewModel(
          repository = container.repository,
          backupManager = container.backupManager,
          pdfGenerator = container.pdfGenerator,
          imageStore = container.imageStore,
          licenseVault = container.licenseVault,
          appUpdateManager = container.appUpdateManager,
          syncManager = container.syncManager,
        ) as T
      }
    }
  }
}

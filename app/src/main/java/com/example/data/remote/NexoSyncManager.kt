package com.example.data.remote

import com.example.core.ServerUiLabels
import com.example.data.local.PaymentMethod
import com.example.data.local.PurchaseWithItems
import com.example.data.local.ServerPreferences
import com.example.data.local.ServerSessionConfig
import com.example.data.repository.NexoRepository
import com.example.data.repository.SaleCartLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

data class ServerSyncSnapshot(
  val session: ServerSessionConfig = ServerSessionConfig(),
  val connectionStatus: ServerConnectionStatus = ServerConnectionStatus.DISCONNECTED,
  val isSyncing: Boolean = false,
  val isScanningLan: Boolean = false,
  val discoveredServers: List<DiscoveredLanServer> = emptyList(),
  val warehouseStockByProductId: Map<Long, Double> = emptyMap(),
  val myAssignedStockByProductId: Map<Long, Double> = emptyMap(),
  val cashRegisters: List<ServerCashRegisterDto> = emptyList(),
  val stores: List<ServerStoreDto> = emptyList(),
  val serverCategories: List<ServerCategoryDto> = emptyList(),
  val storeInventoryByStoreId: Map<Long, Map<Long, Double>> = emptyMap(),
  val lowStockAlerts: List<ServerLowStockAlertDto> = emptyList(),
  val currentCycle: ServerGlobalCycleDto? = null,
  val currentStoreShift: ServerStoreShiftDto? = null,
  val pendingClosings: ServerPendingClosingsDto? = null,
  val lastClosedCycleSummary: ServerGlobalCycleSummaryDto? = null,
  val serverUsers: List<ServerUserDto> = emptyList(),
  val serverRoles: List<ServerRoleDto> = emptyList(),
  val serverPermissions: List<ServerPermissionDto> = emptyList(),
  val serverAssignments: List<ServerAssignmentDto> = emptyList(),
  val serverSales: List<ServerSaleDto> = emptyList(),
  val serverExpenses: List<ServerExpenseDto> = emptyList(),
  val serverPurchases: List<PurchaseWithItems> = emptyList(),
  val serverOverview: ServerOverviewDto? = null,
  val pendingOpsCount: Int = 0,
  val pendingOperations: List<PendingSyncOperation> = emptyList(),
  val lastSyncError: String? = null,
)

class NexoSyncManager(
  private val apiClient: NexoApiClient,
  private val lanDiscovery: LanServerDiscovery,
  private val serverPreferences: ServerPreferences,
  private val repository: NexoRepository,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val flushMutex = Mutex()
  private var periodicJob: Job? = null

  val sessionFlow: Flow<ServerSessionConfig> = serverPreferences.configFlow

  private val _connectionStatus = MutableStateFlow(ServerConnectionStatus.DISCONNECTED)
  val connectionStatus: StateFlow<ServerConnectionStatus> = _connectionStatus.asStateFlow()

  private val _isSyncing = MutableStateFlow(false)
  val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

  private val _isScanningLan = MutableStateFlow(false)
  val isScanningLan: StateFlow<Boolean> = _isScanningLan.asStateFlow()

  private val _discoveredServers = MutableStateFlow<List<DiscoveredLanServer>>(emptyList())
  val discoveredServers: StateFlow<List<DiscoveredLanServer>> = _discoveredServers.asStateFlow()

  private val _warehouseStock = MutableStateFlow<Map<Long, Double>>(emptyMap())
  val warehouseStock: StateFlow<Map<Long, Double>> = _warehouseStock.asStateFlow()

  private val _myAssignedStock = MutableStateFlow<Map<Long, Double>>(emptyMap())
  val myAssignedStock: StateFlow<Map<Long, Double>> = _myAssignedStock.asStateFlow()

  private val _cashRegisters = MutableStateFlow<List<ServerCashRegisterDto>>(emptyList())
  val cashRegisters: StateFlow<List<ServerCashRegisterDto>> = _cashRegisters.asStateFlow()

  private val _stores = MutableStateFlow<List<ServerStoreDto>>(emptyList())
  val stores: StateFlow<List<ServerStoreDto>> = _stores.asStateFlow()

  private val _serverCategories = MutableStateFlow<List<ServerCategoryDto>>(emptyList())
  val serverCategories: StateFlow<List<ServerCategoryDto>> = _serverCategories.asStateFlow()

  private val _storeInventoryByStoreId = MutableStateFlow<Map<Long, Map<Long, Double>>>(emptyMap())
  val storeInventoryByStoreId: StateFlow<Map<Long, Map<Long, Double>>> = _storeInventoryByStoreId.asStateFlow()

  private val _lowStockAlerts = MutableStateFlow<List<ServerLowStockAlertDto>>(emptyList())
  val lowStockAlerts: StateFlow<List<ServerLowStockAlertDto>> = _lowStockAlerts.asStateFlow()

  private val _currentCycle = MutableStateFlow<ServerGlobalCycleDto?>(null)
  val currentCycle: StateFlow<ServerGlobalCycleDto?> = _currentCycle.asStateFlow()

  private val _currentStoreShift = MutableStateFlow<ServerStoreShiftDto?>(null)
  val currentStoreShift: StateFlow<ServerStoreShiftDto?> = _currentStoreShift.asStateFlow()

  private val _pendingClosings = MutableStateFlow<ServerPendingClosingsDto?>(null)
  val pendingClosings: StateFlow<ServerPendingClosingsDto?> = _pendingClosings.asStateFlow()

  private val _lastClosedCycleSummary = MutableStateFlow<ServerGlobalCycleSummaryDto?>(null)
  val lastClosedCycleSummary: StateFlow<ServerGlobalCycleSummaryDto?> = _lastClosedCycleSummary.asStateFlow()

  private val _serverUsers = MutableStateFlow<List<ServerUserDto>>(emptyList())
  val serverUsers: StateFlow<List<ServerUserDto>> = _serverUsers.asStateFlow()

  private val _serverRoles = MutableStateFlow<List<ServerRoleDto>>(emptyList())
  val serverRoles: StateFlow<List<ServerRoleDto>> = _serverRoles.asStateFlow()

  private val _serverPermissions = MutableStateFlow<List<ServerPermissionDto>>(emptyList())
  val serverPermissions: StateFlow<List<ServerPermissionDto>> = _serverPermissions.asStateFlow()

  private val _serverAssignments = MutableStateFlow<List<ServerAssignmentDto>>(emptyList())
  val serverAssignments: StateFlow<List<ServerAssignmentDto>> = _serverAssignments.asStateFlow()

  private val _serverSales = MutableStateFlow<List<ServerSaleDto>>(emptyList())
  val serverSales: StateFlow<List<ServerSaleDto>> = _serverSales.asStateFlow()

  private val _serverExpenses = MutableStateFlow<List<ServerExpenseDto>>(emptyList())
  val serverExpenses: StateFlow<List<ServerExpenseDto>> = _serverExpenses.asStateFlow()

  private val _serverPurchases = MutableStateFlow<List<PurchaseWithItems>>(emptyList())
  val serverPurchases: StateFlow<List<PurchaseWithItems>> = _serverPurchases.asStateFlow()

  private val _serverOverview = MutableStateFlow<ServerOverviewDto?>(null)
  val serverOverview: StateFlow<ServerOverviewDto?> = _serverOverview.asStateFlow()

  private val _lastSyncError = MutableStateFlow<String?>(null)
  val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

  fun recordServerPurchasePreview(purchase: PurchaseWithItems) {
    _serverPurchases.value = (listOf(purchase) + _serverPurchases.value)
      .distinctBy { it.purchase.invoiceNumber to it.purchase.purchaseDate }
      .take(100)
  }

  @Volatile
  private var lastBootstrapPassword: String? = null

  val pendingOpsFlow: Flow<List<PendingSyncOperation>> = serverPreferences.pendingOperationsFlow

  fun startPeriodicSyncIfNeeded() {
    if (periodicJob?.isActive == true) return
    periodicJob = scope.launch {
      while (isActive) {
        val cfg = serverPreferences.getConfig()
        if (cfg.isAuthenticated && !cfg.pendingInitialSetup) {
          pullIncrementalOrFull()
        }
        delay(AUTO_SYNC_INTERVAL_MS)
      }
    }
  }

  suspend fun onNetworkAvailable() {
    val cfg = serverPreferences.getConfig()
    if (!cfg.isAuthenticated || cfg.pendingInitialSetup) return
    val hadPendingOps = serverPreferences.getPendingOperations().isNotEmpty()
    delay(500L)
    var lastFlushErr: Throwable? = null
    for (attempt in 0..1) {
      val flushRes = runCatching { flushPendingOperationsInternal(cfg) }
      if (flushRes.isSuccess) {
        lastFlushErr = null
        break
      }
      lastFlushErr = flushRes.exceptionOrNull()
      if (lastFlushErr is IOException && attempt == 0) {
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        delay(2_000L)
      } else {
        break
      }
    }
    if (lastFlushErr is IOException) {
      _connectionStatus.value = ServerConnectionStatus.RECONNECTING
      _lastSyncError.value = lastFlushErr.message
      return
    }
    runCatching {
      if (hadPendingOps) pullAll().getOrThrow() else pullIncrementalOrFull()
    }.onFailure { err ->
      if (err is IOException) {
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
      }
      _lastSyncError.value = err.message
    }
  }

  companion object {
    const val AUTO_SYNC_INTERVAL_MS = 12_000L
  }

  fun stopPeriodicSync() {
    periodicJob?.cancel()
    periodicJob = null
  }

  private fun clearInMemoryState() {
    _myAssignedStock.value = emptyMap()
    _warehouseStock.value = emptyMap()
    _cashRegisters.value = emptyList()
    _stores.value = emptyList()
    _serverCategories.value = emptyList()
    _storeInventoryByStoreId.value = emptyMap()
    _lowStockAlerts.value = emptyList()
    _currentCycle.value = null
    _currentStoreShift.value = null
    _pendingClosings.value = null
    _lastClosedCycleSummary.value = null
    _serverUsers.value = emptyList()
    _serverRoles.value = emptyList()
    _serverPermissions.value = emptyList()
    _serverAssignments.value = emptyList()
    _serverSales.value = emptyList()
    _serverExpenses.value = emptyList()
    _serverPurchases.value = emptyList()
    _serverOverview.value = null
    _connectionStatus.value = ServerConnectionStatus.DISCONNECTED
    _lastSyncError.value = null
  }

  private fun normalizedRole(me: ServerUserDto): String =
    ServerUiLabels.normalizeRoleCode(me.roleCode.ifBlank { me.role })

  private fun syncStoresAndRegisters(stores: List<ServerStoreDto>) {
    _stores.value = stores
    _cashRegisters.value = stores.map { s ->
      ServerCashRegisterDto(
        id = s.id,
        name = s.name,
        location = s.location,
        openingFloatCents = 0L,
        currentBalanceCents = s.currentBalanceCents,
        isActive = s.isActive,
      )
    }
  }

  suspend fun scanLanServers(): Result<List<DiscoveredLanServer>> = runCatching {
    _isScanningLan.value = true
    _lastSyncError.value = null
    try {
      val cfg = serverPreferences.getConfig()
      val hints = listOfNotNull(cfg.serverBaseUrl.takeIf { it.isNotBlank() })
      val list = lanDiscovery.discoverServers(hintUrls = hints)
      _discoveredServers.value = list
      if (list.isEmpty()) {
        val localIps = lanDiscovery.detectLocalIpv4Addresses()
        _lastSyncError.value = if (localIps.isEmpty()) {
          "No se detectó red Wi-Fi local en este teléfono. Activa el Wi-Fi de la misma red del servidor."
        } else {
          "No se detectó el servidor en la red Wi-Fi (${localIps.joinToString()}). Verifica que el servidor tenga 'Permitir conexiones de la red local' activado y el puerto TCP 8765 abierto en Windows, o escribe IP:puerto manualmente."
        }
      }
      list
    } catch (t: Throwable) {
      _lastSyncError.value = t.message ?: "Error al escanear la red Wi-Fi."
      throw t
    } finally {
      _isScanningLan.value = false
    }
  }

  suspend fun probeAndPair(rawInput: String): Result<ServerConnectInfoDto> = runCatching {
    _lastSyncError.value = null
    val normalized = ServerJsonParser.normalizeServerUrl(rawInput)
      ?: run {
        val msg = "Dirección inválida. Usa IP:puerto (ej. 192.168.1.50:8765) o escanea el QR del servidor."
        _lastSyncError.value = msg
        throw IllegalArgumentException(msg)
      }
    _connectionStatus.value = ServerConnectionStatus.CONNECTING
    val infoResult = apiClient.getConnectInfo(normalized)
    val info = if (infoResult.isSuccess) {
      infoResult.getOrThrow()
    } else {
      val connectErr = infoResult.exceptionOrNull()
      val health = apiClient.getHealth(normalized).getOrElse { healthErr ->
        _connectionStatus.value = ServerConnectionStatus.DISCONNECTED
        val primaryErr = if (connectErr is ApiHttpException) connectErr else healthErr
        val diag = if (primaryErr is IOException) apiClient.diagnoseConnection(normalized) else null
        val msg = formatNetworkErrorMessage(normalized, primaryErr, diag)
        _lastSyncError.value = msg
        throw IllegalStateException(msg, primaryErr)
      }
      ServerConnectInfoDto(
        service = health.service.ifBlank { "Servidor Nexo Contable Pro" },
        apiVersion = "0.2.0",
        loginEndpoint = "/auth/login",
        requiresIndividualLogin = true,
        needsSetup = health.needsSetup,
        businessName = health.businessName,
      )
    }
    serverPreferences.setServerBaseUrl(normalized)
    val advertisedBizName = info.businessName?.takeIf { it.isNotBlank() }
    repository.ensureServerBusinessConfig(
      businessName = advertisedBizName ?: "Nexo Contable Pro",
      ownerName = "Propietario",
      forceOverwrite = advertisedBizName != null,
    )
    _connectionStatus.value = ServerConnectionStatus.ONLINE
    _lastSyncError.value = null
    info
  }

  private fun formatNetworkErrorMessage(
    targetUrl: String,
    err: Throwable,
    extraDiag: String? = null,
  ): String {
    val detail = err.message?.trim()?.takeIf { it.isNotBlank() }
    val suppressedList = err.suppressedExceptions
      .mapNotNull { it.message?.trim()?.takeIf { msg -> msg.isNotBlank() && msg != detail } }
      .distinct()
    val technicalSuffix = buildString {
      if (!extraDiag.isNullOrBlank()) append("\n$extraDiag")
      if (detail != null) append("\nDetalle: $detail")
      if (suppressedList.isNotEmpty()) append(" | Alt: ${suppressedList.joinToString(" / ")}")
    }
    return when (err) {
      is ApiHttpException -> err.message
      is java.net.ConnectException ->
        "Conexión rechazada en $targetUrl. Si ya responde en Chrome del móvil, revisa permisos de Red local / Wi-Fi / Dispositivos cercanos para esta app o desactiva VPN.$technicalSuffix"
      is java.net.SocketTimeoutException ->
        "Sin respuesta de $targetUrl (tiempo agotado). Revisa el firewall de Windows (TCP 8765) y que ambos estén en el mismo Wi-Fi.$technicalSuffix"
      is java.net.UnknownHostException ->
        "No se encuentra el host de $targetUrl. Revisa la IP escrita.$technicalSuffix"
      is IOException ->
        "No se pudo conectar a $targetUrl (${err.message ?: "red inaccesible"}). Verifica Wi-Fi, VPN y firewall.$technicalSuffix"
      else -> err.message ?: "No se pudo conectar a $targetUrl"
    }
  }

  suspend fun login(username: String, password: String): Result<ServerUserDto> = runCatching {
    val cfg = serverPreferences.getConfig()
    if (!cfg.isPaired) throw IllegalStateException("Primero conecta la aplicación a un servidor.")
    _connectionStatus.value = ServerConnectionStatus.CONNECTING
    val loginRes = apiClient.login(cfg.serverBaseUrl, username, password).getOrElse { err ->
      _connectionStatus.value = if (err is IOException) ServerConnectionStatus.DISCONNECTED else ServerConnectionStatus.ONLINE
      throw err
    }
    val me = apiClient.getMe(cfg.serverBaseUrl, loginRes.accessToken).getOrThrow()
    val roleCode = normalizedRole(me)
    val explicitMustChange =
      loginRes.user.mustChangePassword ||
        me.mustChangePassword ||
        (me.username.equals("admin", ignoreCase = true) && password == "12345678")

    val initialUsers = if (
      !explicitMustChange &&
      me.username.equals("admin", ignoreCase = true) &&
      !cfg.isSetupCompletedFor(cfg.serverBaseUrl) &&
      roleCode == "OWNER"
    ) {
      apiClient.getUsers(cfg.serverBaseUrl, loginRes.accessToken).getOrNull()
    } else null

    val isInitialBootstrap =
      explicitMustChange ||
        (me.username.equals("admin", ignoreCase = true) &&
          !cfg.isSetupCompletedFor(cfg.serverBaseUrl) &&
          (initialUsers == null || initialUsers.size <= 1))

    if (isInitialBootstrap) {
      lastBootstrapPassword = password
      serverPreferences.setPendingInitialSetup(true)
    } else {
      lastBootstrapPassword = null
      serverPreferences.setPendingInitialSetup(false)
    }

    serverPreferences.saveAuthSession(
      token = loginRes.accessToken,
      userId = me.id,
      username = me.username,
      displayName = me.displayName,
      role = roleCode,
      permissions = me.permissions,
      avatarUrl = me.avatarUrl,
      assignedStoreIds = me.assignedStoreIds,
    )
    repository.ensureServerBusinessConfig("Nexo Contable Pro", me.displayName, forceOverwrite = false)
    repository.syncServerSessionUser(me.username, me.displayName, roleCode)

    val updatedCfg = serverPreferences.getConfig()
    if (updatedCfg.activeShiftId != null) {
      repository.upsertSyncedWorkShift(
        shiftId = updatedCfg.activeShiftId,
        username = me.username,
        openingCashCents = updatedCfg.activeShiftOpeningCashCents,
        openedAt = updatedCfg.activeShiftOpenedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
        notes = "",
      )
    }

    _connectionStatus.value = ServerConnectionStatus.ONLINE
    _lastSyncError.value = null
    if (!isInitialBootstrap) {
      startPeriodicSyncIfNeeded()
      pullAll()
    }
    me
  }

  suspend fun logout() {
    stopPeriodicSync()
    lastBootstrapPassword = null
    serverPreferences.clearAuthSession()
    repository.clearServerSessionUser()
    clearInMemoryState()
  }

  suspend fun disconnectServer() {
    stopPeriodicSync()
    lastBootstrapPassword = null
    serverPreferences.disconnectServer()
    repository.clearServerSessionUser()
    clearInMemoryState()
  }

  suspend fun pullAll(): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    if (!cfg.isAuthenticated || cfg.pendingInitialSetup) return@runCatching
    _isSyncing.value = true
    try {
      flushPendingOperationsInternal(cfg)

      val meResult = apiClient.getMe(cfg.serverBaseUrl, cfg.authToken)
      meResult.onFailure { err ->
        if (err is ApiHttpException && err.statusCode == 401) {
          logout()
          throw IllegalStateException("Tu sesión en el servidor expiró. Inicia sesión nuevamente.")
        }
        throw err
      }
      val me = meResult.getOrThrow()
      val roleCode = normalizedRole(me)
      if (
        roleCode != cfg.userRole ||
        me.permissions != cfg.permissions ||
        me.displayName != cfg.displayName ||
        (me.avatarUrl ?: "") != cfg.avatarUrl ||
        me.assignedStoreIds != cfg.assignedStoreIds
      ) {
        serverPreferences.saveAuthSession(
          token = cfg.authToken,
          userId = me.id,
          username = me.username,
          displayName = me.displayName,
          role = roleCode,
          permissions = me.permissions,
          avatarUrl = me.avatarUrl,
          assignedStoreIds = me.assignedStoreIds,
        )
        repository.syncServerSessionUser(me.username, me.displayName, roleCode)
      }

      val isOwner = roleCode == "OWNER"
      val isWarehouse = roleCode == "WAREHOUSE"
      val isSeller = roleCode == "SELLER"
      val isAccountant = roleCode == "ACCOUNTANT"

      // 1. Categories & Catalog
      apiClient.getCategories(cfg.serverBaseUrl, cfg.authToken).onSuccess { cats ->
        _serverCategories.value = cats
        if (cats.isNotEmpty()) {
          repository.replaceSyncedCategories(cats.map { it.name })
        }
      }

      val products = apiClient.getAllProducts(cfg.serverBaseUrl, cfg.authToken).getOrThrow()

      // 2. Warehouse Inventory (OWNER, WAREHOUSE, ACCOUNTANT)
      var warehouseMap: Map<Long, Double>? = null
      if (isOwner || isWarehouse || isAccountant) {
        apiClient.getWarehouseInventory(cfg.serverBaseUrl, cfg.authToken).onSuccess { items ->
          val map = items.associate { it.productId to it.quantity }
          warehouseMap = map
          _warehouseStock.value = map
        }
      } else {
        _warehouseStock.value = emptyMap()
      }

      // 3. Stores (primary entity in v0.2, fallback to syncPull / cashRegisters if needed)
      val storesRes = apiClient.getStores(cfg.serverBaseUrl, cfg.authToken)
      val fetchedStores = storesRes.getOrElse { emptyList() }
      if (fetchedStores.isNotEmpty()) {
        syncStoresAndRegisters(fetchedStores)
      } else if (storesRes.isSuccess) {
        syncStoresAndRegisters(emptyList())
      } else if (isOwner || isSeller) {
        apiClient.getCashRegisters(cfg.serverBaseUrl, cfg.authToken).onSuccess { regs ->
          _cashRegisters.value = regs
        }
      }

      val delta = apiClient.syncPull(cfg.serverBaseUrl, cfg.authToken, 0L).getOrNull()
      if (delta != null && delta.stores.isNotEmpty() && _stores.value.isEmpty()) {
        syncStoresAndRegisters(delta.stores)
      }
      if (delta != null && delta.categories.isNotEmpty() && _serverCategories.value.isEmpty()) {
        _serverCategories.value = delta.categories
        repository.replaceSyncedCategories(delta.categories.map { it.name })
      }

      // Ensure activeStoreId is valid
      val activeCfg = serverPreferences.getConfig()
      val availableStores = if (isSeller && me.assignedStoreIds.isNotEmpty()) {
        _stores.value.filter { it.id in me.assignedStoreIds }
      } else {
        _stores.value
      }
      val resolvedStoreId = when {
        isSeller && me.assignedStoreIds.isNotEmpty() -> {
          activeCfg.activeStoreId?.takeIf { it in me.assignedStoreIds } ?: me.assignedStoreIds.first()
        }
        activeCfg.activeStoreId != null && availableStores.any { it.id == activeCfg.activeStoreId } ->
          activeCfg.activeStoreId
        else -> availableStores.firstOrNull { it.isActive }?.id ?: availableStores.firstOrNull()?.id
      }
      if (resolvedStoreId != activeCfg.activeStoreId) {
        serverPreferences.setActiveStoreId(resolvedStoreId)
      }

      // 4. Per-Store Inventories
      val nextStoreInv = mutableMapOf<Long, MutableMap<Long, Double>>()
      if (delta != null && delta.storeInventory.isNotEmpty()) {
        delta.storeInventory.forEach { item ->
          val map = nextStoreInv.getOrPut(item.storeId) { mutableMapOf() }
          map[item.productId] = item.quantity
        }
      }
      val storesToFetchInv = when {
        isOwner || isWarehouse -> _stores.value.filter { it.isActive }.map { it.id }
        isSeller -> listOfNotNull(resolvedStoreId ?: me.assignedStoreIds.firstOrNull())
        else -> emptyList()
      }
      storesToFetchInv.forEach { stId ->
        apiClient.getStoreInventory(cfg.serverBaseUrl, cfg.authToken, stId).onSuccess { items ->
          nextStoreInv[stId] = items.associate { it.productId to it.quantity }.toMutableMap()
        }
      }
      val pendingSalesOps = serverPreferences.getPendingOperations().filter { it.operationType == "SALE" }
      val adjustedStoreInv = nextStoreInv.mapValues { (stId, invMap) ->
        applyQueuedSaleStockDeductions(stId, invMap, pendingSalesOps)
      }
      _storeInventoryByStoreId.value = adjustedStoreInv

      // Seller active stock for POS
      val storeStockForActive = resolvedStoreId?.let { adjustedStoreInv[it] }
      if (storeStockForActive != null) {
        _myAssignedStock.value = storeStockForActive
        if (warehouseMap == null) warehouseMap = storeStockForActive
      } else {
        val assignedItems = apiClient.getMyInventory(cfg.serverBaseUrl, cfg.authToken).getOrNull()
        if (assignedItems != null) {
          val assignedMap = applyQueuedSaleStockDeductions(
            storeId = resolvedStoreId,
            baseMap = assignedItems.associate { it.productId to it.quantity },
            pendingSales = pendingSalesOps,
          )
          _myAssignedStock.value = assignedMap
          if (warehouseMap == null) warehouseMap = assignedMap
        }
      }

      repository.upsertSyncedProducts(
        serverProducts = products,
        warehouseStock = warehouseMap,
        fullReplace = true,
        serverBaseUrl = cfg.serverBaseUrl,
      )

      // 5. Low-stock Alerts (OWNER, WAREHOUSE)
      if (isOwner || isWarehouse) {
        apiClient.getLowStockAlerts(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _lowStockAlerts.value = it
        }
      } else {
        _lowStockAlerts.value = emptyList()
      }

      // 6. Sales & Expenses (NEVER for WAREHOUSE)
      if (isOwner || isSeller || isAccountant) {
        apiClient.getSales(cfg.serverBaseUrl, cfg.authToken).onSuccess { freshSales ->
          val merged = mergeCachedSaleItems(freshSales, _serverSales.value)
          _serverSales.value = merged
          repository.replaceSyncedSales(merged)
        }
        apiClient.getExpenses(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverExpenses.value = it
          repository.replaceSyncedExpenses(it)
        }
      }

      // 7. Users (OWNER only)
      if (isOwner) {
        apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken, includeInactive = false).onSuccess { users ->
          val visibleUsers = users.filterNot { it.isBootstrap }
          _serverUsers.value = visibleUsers
          repository.upsertSyncedUsers(visibleUsers)
        }
      } else {
        _serverUsers.value = emptyList()
      }

      // 8. Global Cycle (optional compat) & Current Store Shift
      if (isOwner || isSeller || isAccountant) {
        apiClient.getCurrentCycle(cfg.serverBaseUrl, cfg.authToken)
          .onSuccess { cycle ->
            _currentCycle.value = cycle
            if (isOwner && cycle != null && cycle.status.equals("CLOSED", ignoreCase = true)) {
              apiClient.getGlobalCycleSummary(cfg.serverBaseUrl, cfg.authToken, cycle.id).onSuccess { summary ->
                _lastClosedCycleSummary.value = summary
              }
            }
          }
          .onFailure { err ->
            if (err is ApiHttpException && (err.statusCode == 404 || err.statusCode == 405)) {
              _currentCycle.value = null
            }
          }
      } else {
        _currentCycle.value = delta?.currentCycle
      }

      if (isOwner || isSeller) {
        apiClient.getCurrentShift(cfg.serverBaseUrl, cfg.authToken, resolvedStoreId).onSuccess { shift ->
          syncActiveShiftState(shift, me.username)
        }
      } else {
        _currentStoreShift.value = null
      }

      // 9. Pending Closings for Accountant / Owner
      if (isOwner || isAccountant) {
        apiClient.getPendingClosings(cfg.serverBaseUrl, cfg.authToken).onSuccess { pending ->
          _pendingClosings.value = pending
        }
      } else {
        _pendingClosings.value = null
      }

      if (isOwner) {
        apiClient.getOverview(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverOverview.value = it
        }
      } else {
        _serverOverview.value = null
      }

      if (isOwner || isWarehouse || isSeller) {
        val assignRes = apiClient.getAssignments(cfg.serverBaseUrl, cfg.authToken)
        if (assignRes.isSuccess) {
          _serverAssignments.value = assignRes.getOrDefault(emptyList())
        } else if (delta != null && delta.assignments.isNotEmpty()) {
          _serverAssignments.value = delta.assignments
        }
      } else {
        _serverAssignments.value = emptyList()
      }

      var remoteBizConfig: ServerBusinessConfigDto? = null
      apiClient.getBusinessConfig(cfg.serverBaseUrl, cfg.authToken).onSuccess { remoteBiz ->
        remoteBizConfig = remoteBiz
        if (remoteBiz.businessName.isNotBlank()) {
          repository.ensureServerBusinessConfig(
            businessName = remoteBiz.businessName,
            ownerName = remoteBiz.ownerName.ifBlank { me.displayName },
            currencyCode = remoteBiz.currencyCode,
            currencySymbol = remoteBiz.currencySymbol,
            dateFormatPattern = remoteBiz.dateFormatPattern,
            reportHeaderInfo = remoteBiz.reportHeaderInfo,
            reportFooterNote = remoteBiz.reportFooterNote,
            forceOverwrite = true,
          )
        }
      }

      syncPaymentAccountsFromServer(cfg, delta, remoteBizConfig)

      serverPreferences.setLastSyncMs(System.currentTimeMillis())
      _connectionStatus.value = ServerConnectionStatus.ONLINE
      _lastSyncError.value = null
    } catch (err: Throwable) {
      if (err is IOException) {
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
      }
      _lastSyncError.value = err.message
      throw err
    } finally {
      _isSyncing.value = false
    }
  }

  private suspend fun pullIncrementalOrFull() {
    val cfg = serverPreferences.getConfig()
    if (!cfg.isAuthenticated || cfg.pendingInitialSetup) return
    if (cfg.lastSyncMs <= 0L) {
      pullAll()
      return
    }
    runCatching {
      flushPendingOperationsInternal(cfg)

      val meResult = apiClient.getMe(cfg.serverBaseUrl, cfg.authToken)
      meResult.onFailure { err ->
        if (err is ApiHttpException && err.statusCode == 401) {
          logout()
          return@runCatching
        } else if (err is IOException) {
          _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        }
        return@runCatching
      }
      val me = meResult.getOrThrow()
      val roleCode = normalizedRole(me)
      val sessionChanged =
        roleCode != cfg.userRole ||
          me.permissions != cfg.permissions ||
          me.displayName != cfg.displayName ||
          (me.avatarUrl ?: "") != cfg.avatarUrl ||
          me.assignedStoreIds != cfg.assignedStoreIds
      if (sessionChanged) {
        serverPreferences.saveAuthSession(
          token = cfg.authToken,
          userId = me.id,
          username = me.username,
          displayName = me.displayName,
          role = roleCode,
          permissions = me.permissions,
          avatarUrl = me.avatarUrl,
          assignedStoreIds = me.assignedStoreIds,
        )
        repository.syncServerSessionUser(me.username, me.displayName, roleCode)
      }

      val isOwner = roleCode == "OWNER"
      val isWarehouse = roleCode == "WAREHOUSE"
      val isSeller = roleCode == "SELLER"
      val isAccountant = roleCode == "ACCOUNTANT"

      val since = (cfg.lastSyncMs - 5_000L).coerceAtLeast(0L)
      val delta = apiClient.syncPull(cfg.serverBaseUrl, cfg.authToken, since).getOrElse { err ->
        if (err is ApiHttpException && err.statusCode == 401) {
          logout()
        } else if (err is IOException) {
          _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        }
        return@runCatching
      }

      if (delta.categories.isNotEmpty()) {
        _serverCategories.value = delta.categories
        repository.replaceSyncedCategories(delta.categories.map { it.name })
      }
      if (delta.products.isNotEmpty()) {
        repository.upsertSyncedProducts(
          serverProducts = delta.products,
          warehouseStock = null,
          fullReplace = false,
          serverBaseUrl = cfg.serverBaseUrl,
        )
      }
      syncPaymentAccountsFromServer(cfg, delta, null)
      if (delta.stores.isNotEmpty()) {
        syncStoresAndRegisters(delta.stores)
      }
      if (delta.currentCycle != null) {
        _currentCycle.value = delta.currentCycle
      }

      if (isOwner || isWarehouse || isAccountant) {
        apiClient.getWarehouseInventory(cfg.serverBaseUrl, cfg.authToken).onSuccess { items ->
          val map = items.associate { it.productId to it.quantity }
          _warehouseStock.value = map
          repository.updateLocalProductStockSnapshots(map)
        }
      }

      val activeCfg = serverPreferences.getConfig()
      val activeStoreId = activeCfg.activeStoreId ?: me.assignedStoreIds.firstOrNull()

      val pendingSalesOps = serverPreferences.getPendingOperations().filter { it.operationType == "SALE" }
      if (delta.storeInventory.isNotEmpty()) {
        val next = _storeInventoryByStoreId.value.mapValues { it.value.toMutableMap() }.toMutableMap()
        delta.storeInventory.forEach { item ->
          next.getOrPut(item.storeId) { mutableMapOf() }[item.productId] = item.quantity
        }
        val adjusted = next.mapValues { (stId, invMap) ->
          applyQueuedSaleStockDeductions(stId, invMap, pendingSalesOps)
        }
        _storeInventoryByStoreId.value = adjusted
        activeStoreId?.let { stId ->
          adjusted[stId]?.let { _myAssignedStock.value = it }
        }
      } else if (isSeller && activeStoreId != null) {
        apiClient.getStoreInventory(cfg.serverBaseUrl, cfg.authToken, activeStoreId).onSuccess { items ->
          val map = applyQueuedSaleStockDeductions(
            storeId = activeStoreId,
            baseMap = items.associate { it.productId to it.quantity },
            pendingSales = pendingSalesOps,
          )
          val next = _storeInventoryByStoreId.value.toMutableMap()
          next[activeStoreId] = map
          _storeInventoryByStoreId.value = next
          _myAssignedStock.value = map
        }
      }

      if (isOwner || isWarehouse) {
        apiClient.getLowStockAlerts(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _lowStockAlerts.value = it
        }
      }

      if (isOwner || isSeller || isAccountant) {
        apiClient.getSales(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverSales.value = it
          repository.replaceSyncedSales(it)
        }
        apiClient.getExpenses(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverExpenses.value = it
          repository.replaceSyncedExpenses(it)
        }
      }

      if (isOwner || isWarehouse || isSeller) {
        val assignRes = apiClient.getAssignments(cfg.serverBaseUrl, cfg.authToken)
        if (assignRes.isSuccess) {
          _serverAssignments.value = assignRes.getOrDefault(emptyList())
        } else if (delta.assignments.isNotEmpty()) {
          _serverAssignments.value = delta.assignments
        }
      }

      if (isOwner || isSeller || isAccountant) {
        apiClient.getCurrentCycle(cfg.serverBaseUrl, cfg.authToken)
          .onSuccess { cycle ->
            _currentCycle.value = cycle
            if (isOwner && cycle != null && cycle.status.equals("CLOSED", ignoreCase = true)) {
              apiClient.getGlobalCycleSummary(cfg.serverBaseUrl, cfg.authToken, cycle.id).onSuccess { summary ->
                _lastClosedCycleSummary.value = summary
              }
            }
          }
          .onFailure { err ->
            if (err is ApiHttpException && (err.statusCode == 404 || err.statusCode == 405)) {
              _currentCycle.value = null
            }
          }
      }

      if (isOwner || isSeller) {
        apiClient.getCurrentShift(cfg.serverBaseUrl, cfg.authToken, activeStoreId).onSuccess { shift ->
          syncActiveShiftState(shift, me.username)
        }
      }

      if (isOwner || isAccountant) {
        apiClient.getPendingClosings(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _pendingClosings.value = it
        }
      }

      if (isOwner) {
        apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken, includeInactive = false).onSuccess { users ->
          val visible = users.filterNot { it.isBootstrap }
          _serverUsers.value = visible
          repository.upsertSyncedUsers(visible)
        }
        apiClient.getStores(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          syncStoresAndRegisters(it)
        }
      }

      serverPreferences.setLastSyncMs(delta.serverTime)
      _connectionStatus.value = ServerConnectionStatus.ONLINE
      _lastSyncError.value = null
    }.onFailure { err ->
      if (err is IOException) {
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
      }
      _lastSyncError.value = err.message
    }
  }

  private suspend fun syncActiveShiftState(shift: ServerStoreShiftDto?, fallbackUsername: String) {
    _currentStoreShift.value = shift
    val activeShift = shift?.takeIf {
      it.status.equals("OPEN", ignoreCase = true) ||
        it.status.equals("CLOSING_GRACE", ignoreCase = true)
    }
    if (activeShift != null) {
      val openedAtMs = activeShift.openedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
      serverPreferences.saveActiveShift(
        shiftId = activeShift.id,
        registerId = activeShift.storeId,
        openedAt = openedAtMs,
        openingCashCents = activeShift.openingCashCents,
      )
      repository.upsertSyncedWorkShift(
        shiftId = activeShift.id,
        username = activeShift.openedBy.ifBlank { fallbackUsername },
        openingCashCents = activeShift.openingCashCents,
        openedAt = openedAtMs,
        notes = activeShift.notes,
      )
    } else if (serverPreferences.getConfig().activeShiftId != null) {
      serverPreferences.saveActiveShift(null, null)
    }
  }

  private fun applyQueuedSaleStockDeductions(
    storeId: Long?,
    baseMap: Map<Long, Double>,
    pendingSales: List<PendingSyncOperation>,
  ): Map<Long, Double> {
    if (pendingSales.isEmpty()) return baseMap
    val adjusted = baseMap.toMutableMap()
    for (op in pendingSales) {
      if (op.operationType != "SALE") continue
      val obj = runCatching { JSONObject(op.payloadJson) }.getOrNull() ?: continue
      val opStoreId = obj.optLong("store_id", 0L).takeIf { it > 0L }
      if (storeId != null && opStoreId != null && opStoreId != storeId) continue
      val items = obj.optJSONArray("items") ?: continue
      for (i in 0 until items.length()) {
        val item = items.optJSONObject(i) ?: continue
        val pid = item.optLong("product_id", 0L)
        val qty = item.optDouble("quantity", 0.0)
        if (pid > 0L && qty > 0.0) {
          adjusted[pid] = ((adjusted[pid] ?: 0.0) - qty).coerceAtLeast(0.0)
        }
      }
    }
    return adjusted
  }

  private suspend fun flushPendingOperationsInternal(cfg: ServerSessionConfig) {
    flushMutex.withLock {
      val ops = serverPreferences.getPendingOperations()
      if (ops.isEmpty()) return
      for (op in ops) {
        val res: Result<Unit> = when (op.operationType) {
          "SALE" -> apiClient.postSaleRaw(cfg.serverBaseUrl, cfg.authToken, op.payloadJson).map { Unit }
          "EXPENSE" -> apiClient.postExpenseRaw(cfg.serverBaseUrl, cfg.authToken, op.payloadJson).map { Unit }
          "WAREHOUSE_RECEIPT" -> apiClient.postWarehouseReceiptRaw(cfg.serverBaseUrl, cfg.authToken, op.payloadJson)
          "ASSIGNMENT" -> apiClient.postAssignmentRaw(cfg.serverBaseUrl, cfg.authToken, op.payloadJson)
          "TRANSFER" -> apiClient.postTransferRaw(cfg.serverBaseUrl, cfg.authToken, op.payloadJson)
          else -> Result.success(Unit)
        }
        if (res.isSuccess) {
          serverPreferences.removePendingOperation(op.operationId)
        } else {
          val err = res.exceptionOrNull()
          if (err is IOException) {
            throw err
          } else if (err is ApiHttpException && err.statusCode in 400..499 && err.statusCode != 401) {
            val msgLower = (err.message ?: "").lowercase()
            val isIdempotentDuplicate =
              msgLower.contains("duplicat") ||
                msgLower.contains("duplicad") ||
                msgLower.contains("already") ||
                msgLower.contains("ya existe")
            val isRecoverableShiftOrCycle =
              msgLower.contains("turno") ||
                msgLower.contains("shift") ||
                msgLower.contains("ciclo") ||
                msgLower.contains("cycle") ||
                msgLower.contains("abierto") ||
                msgLower.contains("cerrad")
            if (isIdempotentDuplicate || (op.operationType != "SALE" && !isRecoverableShiftOrCycle)) {
              serverPreferences.removePendingOperation(op.operationId)
            } else {
              _lastSyncError.value = "Operación pendiente (${op.operationType}): ${err.message}"
            }
          } else if (err != null) {
            throw err
          }
        }
      }
    }
  }

  suspend fun selectActiveStore(storeId: Long): Result<Unit> = runCatching {
    serverPreferences.setActiveStoreId(storeId)
    val nextStock = _storeInventoryByStoreId.value[storeId]
    if (nextStock != null) {
      _myAssignedStock.value = nextStock
    }
    val cfg = serverPreferences.getConfig()
    if (cfg.isAuthenticated) {
      val pendingSalesOps = serverPreferences.getPendingOperations().filter { it.operationType == "SALE" }
      apiClient.getStoreInventory(cfg.serverBaseUrl, cfg.authToken, storeId).onSuccess { items ->
        val map = applyQueuedSaleStockDeductions(
          storeId = storeId,
          baseMap = items.associate { it.productId to it.quantity },
          pendingSales = pendingSalesOps,
        )
        _myAssignedStock.value = map
        val nextMap = _storeInventoryByStoreId.value.toMutableMap()
        nextMap[storeId] = map
        _storeInventoryByStoreId.value = nextMap
      }
      apiClient.getCurrentShift(cfg.serverBaseUrl, cfg.authToken, storeId).onSuccess { shift ->
        syncActiveShiftState(shift, cfg.username)
      }
    }
  }

  // Categories & Products
  suspend fun createCategory(name: String): Result<ServerCategoryDto> = runCatching {
    val cfg = serverPreferences.getConfig()
    val created = apiClient.createCategory(cfg.serverBaseUrl, cfg.authToken, name).getOrThrow()
    apiClient.getCategories(cfg.serverBaseUrl, cfg.authToken).onSuccess { cats ->
      _serverCategories.value = cats
      repository.replaceSyncedCategories(cats.map { it.name })
    }
    created
  }

  suspend fun deleteCategory(categoryId: Long): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.deleteCategory(cfg.serverBaseUrl, cfg.authToken, categoryId).getOrThrow()
    apiClient.getCategories(cfg.serverBaseUrl, cfg.authToken).onSuccess { cats ->
      _serverCategories.value = cats
      repository.replaceSyncedCategories(cats.map { it.name })
    }
    pullAll()
  }

  suspend fun createProduct(
    code: String,
    name: String,
    description: String,
    category: String,
    costPriceCents: Long,
    salePriceCents: Long,
    minStock: Double,
    initialQuantity: Double,
    localImagePath: String? = null,
    imageBytes: ByteArray? = null,
    imageBase64: String? = null,
  ): Result<Long> = runCatching {
    val cfg = serverPreferences.getConfig()
    val (productId, rawInlineImg) = apiClient.createProduct(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      code = code,
      name = name,
      description = description,
      category = category,
      costPriceCents = costPriceCents,
      salePriceCents = salePriceCents,
      minStock = minStock,
      initialQuantity = initialQuantity,
      imageBase64 = imageBase64,
    ).getOrThrow()
    val hasNewImage = (imageBytes != null && imageBytes.isNotEmpty()) || !imageBase64.isNullOrBlank()
    var uploadedResolvedUrl: String? = ServerJsonParser.resolveMediaUrl(cfg.serverBaseUrl, rawInlineImg)
    var uploadErr: Throwable? = null
    if (hasNewImage && uploadedResolvedUrl == null && imageBytes != null && imageBytes.isNotEmpty()) {
      val uploadRes = apiClient.uploadProductImage(cfg.serverBaseUrl, cfg.authToken, productId, imageBytes, imageBase64)
      uploadRes.onSuccess { rawUrl ->
        uploadedResolvedUrl = ServerJsonParser.resolveMediaUrl(cfg.serverBaseUrl, rawUrl)
      }.onFailure { err ->
        uploadErr = err
      }
    }
    pullAll()
    val syncedImg = repository.productsFlow.first().firstOrNull { it.id == productId }?.imagePath
      ?.takeIf {
        it.startsWith("http://", ignoreCase = true) ||
          it.startsWith("https://", ignoreCase = true) ||
          it.startsWith("data:", ignoreCase = true)
      }
    if (hasNewImage && uploadedResolvedUrl == null && syncedImg == null) {
      if (uploadErr != null) {
        throw IllegalStateException("Producto creado, pero falló subir su foto al servidor: ${uploadErr?.message ?: "error"}")
      } else {
        throw IllegalStateException("Producto creado, pero el servidor no guardó una imagen visible para los vendedores.")
      }
    }
    val resolvedImg = uploadedResolvedUrl ?: syncedImg ?: if (!hasNewImage) localImagePath else null
    if (!resolvedImg.isNullOrBlank()) {
      repository.updateProductImagePath(productId, resolvedImg, clear = false)
    }
    productId
  }

  suspend fun updateProduct(
    productId: Long,
    code: String? = null,
    name: String? = null,
    description: String? = null,
    category: String? = null,
    costPriceCents: Long? = null,
    salePriceCents: Long? = null,
    minStock: Double? = null,
    isActive: Boolean? = null,
    localImagePath: String? = null,
    imageBytes: ByteArray? = null,
    imageBase64: String? = null,
    removeImage: Boolean = false,
  ): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    val rawInlineImg = apiClient.updateProduct(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      productId = productId,
      code = code,
      name = name,
      description = description,
      category = category,
      costPriceCents = costPriceCents,
      salePriceCents = salePriceCents,
      minStock = minStock,
      isActive = isActive,
      imageBase64 = imageBase64,
      removeImage = removeImage,
    ).getOrThrow()
    var uploadedResolvedUrl: String? = if (removeImage) null else ServerJsonParser.resolveMediaUrl(cfg.serverBaseUrl, rawInlineImg)
    var uploadErr: Throwable? = null
    val hasNewImage = (imageBytes != null && imageBytes.isNotEmpty()) || !imageBase64.isNullOrBlank()
    if (removeImage) {
      apiClient.deleteProductImage(cfg.serverBaseUrl, cfg.authToken, productId)
      repository.updateProductImagePath(productId, null, clear = true)
    } else if (hasNewImage) {
      if (uploadedResolvedUrl == null && imageBytes != null && imageBytes.isNotEmpty()) {
        apiClient.uploadProductImage(cfg.serverBaseUrl, cfg.authToken, productId, imageBytes, imageBase64)
          .onSuccess { rawUrl ->
            uploadedResolvedUrl = ServerJsonParser.resolveMediaUrl(cfg.serverBaseUrl, rawUrl)
          }
          .onFailure { err ->
            uploadErr = err
          }
      }
      if (!uploadedResolvedUrl.isNullOrBlank()) {
        repository.updateProductImagePath(productId, uploadedResolvedUrl, clear = false)
      }
    } else if (!localImagePath.isNullOrBlank()) {
      repository.updateProductImagePath(productId, localImagePath, clear = false)
    }
    pullAll()
    if (removeImage) {
      repository.updateProductImagePath(productId, null, clear = true)
    } else {
      val syncedImg = repository.productsFlow.first().firstOrNull { it.id == productId }?.imagePath
        ?.takeIf {
          it.startsWith("http://", ignoreCase = true) ||
            it.startsWith("https://", ignoreCase = true) ||
            it.startsWith("data:", ignoreCase = true)
        }
      if (hasNewImage && uploadedResolvedUrl == null && syncedImg == null) {
        if (uploadErr != null) {
          throw IllegalStateException("Cambios guardados, pero falló subir la foto al servidor: ${uploadErr?.message ?: "error"}")
        } else {
          throw IllegalStateException("Cambios guardados, pero el servidor no devolvió ni guardó la foto para los vendedores.")
        }
      }
      val resolvedImg = uploadedResolvedUrl ?: syncedImg ?: if (!hasNewImage) localImagePath else null
      if (!resolvedImg.isNullOrBlank()) {
        repository.updateProductImagePath(productId, resolvedImg, clear = false)
      }
    }
  }

  suspend fun savePaymentAccount(
    existingId: Long?,
    holderName: String,
    bankName: String,
    accountOrCardNumber: String,
    phoneNumber: String,
    currencyCode: String,
    qrImagePath: String?,
    qrBytes: ByteArray? = null,
    qrBase64: String? = null,
    supportsTransfer: Boolean,
    supportsTransfermovil: Boolean,
    keepExistingQrWhenNull: Boolean,
    callerUsername: String? = null,
  ): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    val removeQr = qrImagePath == null && !keepExistingQrWhenNull
    val apiRes = apiClient.upsertPaymentAccount(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      existingId = existingId,
      holderName = holderName,
      bankName = bankName,
      accountOrCardNumber = accountOrCardNumber,
      phoneNumber = phoneNumber,
      currencyCode = currencyCode,
      supportsTransfer = supportsTransfer,
      supportsTransfermovil = supportsTransfermovil,
      qrBase64 = qrBase64,
      removeQr = removeQr,
    )
    if (apiRes.isSuccess) {
      val savedDto = apiRes.getOrThrow()
      var qrUploadErr: Throwable? = null
      var uploadedQrUrl: String? = savedDto.qrUrl?.takeIf { it.isNotBlank() }
      val hasNewQr = (qrBytes != null && qrBytes.isNotEmpty()) || !qrBase64.isNullOrBlank()
      if (savedDto.id > 0L && hasNewQr && uploadedQrUrl == null && savedDto.qrBase64.isNullOrBlank() && qrBytes != null && qrBytes.isNotEmpty()) {
        apiClient.uploadPaymentAccountQr(cfg.serverBaseUrl, cfg.authToken, savedDto.id, qrBytes, qrBase64)
          .onSuccess { uploadedQrUrl = it }
          .onFailure { qrUploadErr = it }
      }
      val freshList = apiClient.getPaymentAccounts(cfg.serverBaseUrl, cfg.authToken).getOrNull()
      if (freshList != null && (freshList.isNotEmpty() || savedDto.id <= 0L)) {
        repository.replaceSyncedPaymentAccounts(freshList, cfg.serverBaseUrl)
        val syncedHasQr = freshList.firstOrNull { it.id == savedDto.id }?.let { !it.qrUrl.isNullOrBlank() || !it.qrBase64.isNullOrBlank() } == true
        if (hasNewQr && uploadedQrUrl == null && !syncedHasQr && qrUploadErr != null) {
          throw IllegalStateException("Cuenta guardada, pero falló subir el QR al servidor: ${qrUploadErr?.message ?: "error"}")
        }
      } else {
        if (hasNewQr && uploadedQrUrl == null && savedDto.qrUrl.isNullOrBlank() && savedDto.qrBase64.isNullOrBlank() && qrUploadErr != null) {
          throw IllegalStateException("Cuenta guardada, pero falló subir el QR al servidor: ${qrUploadErr?.message ?: "error"}")
        }
        repository.savePaymentAccount(
          existingId = existingId ?: savedDto.id.takeIf { it > 0L },
          holderName = holderName,
          bankName = bankName,
          accountOrCardNumber = accountOrCardNumber,
          phoneNumber = phoneNumber,
          currencyCode = currencyCode,
          qrImagePath = ServerJsonParser.resolveMediaUrl(cfg.serverBaseUrl, uploadedQrUrl ?: savedDto.qrUrl) ?: qrImagePath,
          supportsTransfer = supportsTransfer,
          supportsTransfermovil = supportsTransfermovil,
          keepExistingQrWhenNull = keepExistingQrWhenNull,
          callerUsername = callerUsername,
        ).getOrThrow()
      }
    } else {
      val err = apiRes.exceptionOrNull()
      if (err is ApiHttpException && (err.statusCode == 404 || err.statusCode == 405)) {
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
          callerUsername = callerUsername,
        ).getOrThrow()
        mirrorPaymentAccountsToBusiness(cfg)
      } else {
        throw (err ?: IllegalStateException("No se pudo guardar la cuenta en el servidor"))
      }
    }
  }

  suspend fun deletePaymentAccount(accountId: Long, callerUsername: String? = null): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    val apiRes = apiClient.deletePaymentAccount(cfg.serverBaseUrl, cfg.authToken, accountId)
    if (apiRes.isSuccess) {
      val freshList = apiClient.getPaymentAccounts(cfg.serverBaseUrl, cfg.authToken).getOrNull()
      if (freshList != null) {
        repository.replaceSyncedPaymentAccounts(freshList, cfg.serverBaseUrl)
      } else {
        repository.deletePaymentAccount(accountId, callerUsername).getOrThrow()
      }
    } else {
      val err = apiRes.exceptionOrNull()
      if (err is ApiHttpException && (err.statusCode == 404 || err.statusCode == 405)) {
        repository.deletePaymentAccount(accountId, callerUsername).getOrThrow()
        mirrorPaymentAccountsToBusiness(cfg)
      } else {
        throw (err ?: IllegalStateException("No se pudo eliminar la cuenta en el servidor"))
      }
    }
  }

  private suspend fun syncPaymentAccountsFromServer(
    cfg: ServerSessionConfig,
    delta: ServerSyncPullResponse?,
    remoteBiz: ServerBusinessConfigDto?,
  ) {
    val directRes = apiClient.getPaymentAccounts(cfg.serverBaseUrl, cfg.authToken)
    val deltaAccounts = delta?.paymentAccounts.orEmpty()
    val bizConfig = remoteBiz ?: if (directRes.isSuccess && directRes.getOrNull().isNullOrEmpty() && deltaAccounts.isEmpty()) {
      apiClient.getBusinessConfig(cfg.serverBaseUrl, cfg.authToken).getOrNull()
    } else {
      null
    }
    val bizAccounts = bizConfig?.paymentAccounts.orEmpty()
    val existingCount = repository.paymentAccountsFlow.first().size
    val remoteList = when {
      directRes.isSuccess -> {
        val list = directRes.getOrNull().orEmpty()
        when {
          list.isNotEmpty() -> list
          deltaAccounts.isNotEmpty() -> deltaAccounts
          bizAccounts.isNotEmpty() -> bizAccounts
          existingCount == 0 || (cfg.userRole == "OWNER" && delta != null) -> list
          else -> null
        }
      }
      deltaAccounts.isNotEmpty() -> deltaAccounts
      bizAccounts.isNotEmpty() -> bizAccounts
      else -> null
    }
    if (remoteList != null) {
      repository.replaceSyncedPaymentAccounts(remoteList, cfg.serverBaseUrl)
    }
  }

  private suspend fun localPaymentAccountsAsServerDtos(): List<ServerPaymentAccountDto> {
    val currentAccounts = repository.paymentAccountsFlow.first()
    return currentAccounts.map { acc ->
      val qrB64 = acc.qrImagePath?.takeIf { !it.startsWith("http") && !it.startsWith("data:") }?.let { path ->
        runCatching {
          val file = java.io.File(path)
          if (file.exists() && file.isFile) android.util.Base64.encodeToString(file.readBytes(), android.util.Base64.NO_WRAP) else null
        }.getOrNull()
      }
      ServerPaymentAccountDto(
        id = acc.id,
        holderName = acc.holderName,
        bankName = acc.bankName,
        accountOrCardNumber = acc.accountOrCardNumber,
        lastFourDigits = acc.lastFourDigits,
        phoneNumber = acc.phoneNumber,
        currencyCode = acc.currencyCode,
        qrUrl = acc.qrImagePath?.takeIf { it.startsWith("http") || (it.startsWith("/") && !it.startsWith("/data/")) },
        qrBase64 = qrB64,
        supportsTransfer = acc.supportsTransfer,
        supportsTransfermovil = acc.supportsTransfermovil,
        isActive = acc.isActive,
        createdAt = acc.createdAt,
      )
    }
  }

  private suspend fun mirrorPaymentAccountsToBusiness(cfg: ServerSessionConfig) {
    val biz = apiClient.getBusinessConfig(cfg.serverBaseUrl, cfg.authToken).getOrNull() ?: return
    val dtos = localPaymentAccountsAsServerDtos()
    apiClient.updateBusinessConfig(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      businessName = biz.businessName,
      ownerName = biz.ownerName,
      currencyCode = biz.currencyCode,
      currencySymbol = biz.currencySymbol,
      dateFormatPattern = biz.dateFormatPattern,
      reportHeaderInfo = biz.reportHeaderInfo,
      reportFooterNote = biz.reportFooterNote,
      paymentAccounts = dtos,
    )
  }

  suspend fun postWarehouseReceipt(
    items: List<Pair<Long, Double>>,
    reason: String,
  ): Result<Boolean> = runCatching {
    val cfg = serverPreferences.getConfig()
    val opId = UUID.randomUUID().toString()
    val payload = JSONObject().apply {
      put("operation_id", opId)
      put("reason", reason.ifBlank { "Entrada almacén general" })
      put("items", JSONArray().apply {
        items.forEach { (pid, qty) ->
          put(JSONObject().apply {
            put("product_id", pid)
            put("quantity", qty)
          })
        }
      })
    }.toString()

    val res = apiClient.postWarehouseReceiptRaw(cfg.serverBaseUrl, cfg.authToken, payload)
    if (res.isSuccess) {
      pullAll()
      false
    } else {
      val err = res.exceptionOrNull()
      if (err is IOException) {
        serverPreferences.enqueuePendingOperation(
          PendingSyncOperation(
            operationId = opId,
            operationType = "WAREHOUSE_RECEIPT",
            payloadJson = payload,
            createdAt = System.currentTimeMillis(),
          )
        )
        val next = _warehouseStock.value.toMutableMap()
        items.forEach { (pid, qty) -> next[pid] = (next[pid] ?: 0.0) + qty }
        _warehouseStock.value = next
        repository.updateLocalProductStockSnapshots(next)
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        true
      } else {
        throw (err ?: IllegalStateException("Error al registrar entrada"))
      }
    }
  }

  suspend fun postTransfer(
    fromStoreId: Long?,
    toStoreId: Long,
    items: List<Pair<Long, Double>>,
    notes: String,
  ): Result<Pair<ServerAssignmentDto?, Boolean>> = runCatching {
    val cfg = serverPreferences.getConfig()
    val opId = UUID.randomUUID().toString()
    val nowMs = System.currentTimeMillis()
    val payload = JSONObject().apply {
      put("operation_id", opId)
      if (fromStoreId != null && fromStoreId > 0L) put("from_store_id", fromStoreId)
      else put("from_store_id", JSONObject.NULL)
      put("to_store_id", toStoreId)
      put("notes", notes.trim())
      put("reason", notes.trim().ifEmpty { "Transferencia de mercancía" })
      put("items", JSONArray().apply {
        items.forEach { (pid, qty) ->
          put(JSONObject().apply {
            put("product_id", pid)
            put("quantity", qty)
          })
        }
      })
    }.toString()

    val fallbackDto = ServerAssignmentDto(
      id = 0L,
      operationId = opId,
      sellerUserId = null,
      sellerUsername = null,
      assignedByName = cfg.displayName.ifBlank { cfg.username },
      status = "POSTED",
      notes = notes.trim(),
      createdAt = nowMs,
      items = items.map { ServerAssignmentItemDto(it.first, it.second) },
      fromStoreId = fromStoreId?.takeIf { it > 0L },
      toStoreId = toStoreId,
    )

    val res = apiClient.postTransferRaw(cfg.serverBaseUrl, cfg.authToken, payload)
    if (res.isSuccess) {
      pullAll()
      val matched = _serverAssignments.value.firstOrNull { it.operationId == opId }
        ?: _serverAssignments.value.firstOrNull {
          it.toStoreId == toStoreId && it.fromStoreId == fromStoreId?.takeIf { fid -> fid > 0L } &&
            it.items.size == items.size
        }
        ?: fallbackDto
      matched to false
    } else {
      val err = res.exceptionOrNull()
      if (err is IOException) {
        serverPreferences.enqueuePendingOperation(
          PendingSyncOperation(
            operationId = opId,
            operationType = "TRANSFER",
            payloadJson = payload,
            createdAt = nowMs,
          )
        )
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        fallbackDto.copy(status = "PENDING_OFFLINE") to true
      } else {
        throw (err ?: IllegalStateException("Error al transferir mercancía"))
      }
    }
  }

  suspend fun postShrinkage(
    storeId: Long?,
    productId: Long,
    quantity: Double,
    reason: String,
    shiftId: Long? = null,
  ): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    val opId = UUID.randomUUID().toString()
    apiClient.postShrinkage(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      operationId = opId,
      storeId = storeId,
      productId = productId,
      quantity = quantity,
      reason = reason,
      shiftId = shiftId,
    ).getOrThrow()
    pullAll()
  }

  suspend fun postAssignment(
    sellerUserId: Long,
    items: List<Pair<Long, Double>>,
    notes: String,
  ): Result<Boolean> = runCatching {
    val cfg = serverPreferences.getConfig()
    val opId = UUID.randomUUID().toString()
    val payload = JSONObject().apply {
      put("operation_id", opId)
      put("seller_user_id", sellerUserId)
      put("notes", notes)
      put("items", JSONArray().apply {
        items.forEach { (pid, qty) ->
          put(JSONObject().apply {
            put("product_id", pid)
            put("quantity", qty)
          })
        }
      })
    }.toString()

    val res = apiClient.postAssignmentRaw(cfg.serverBaseUrl, cfg.authToken, payload)
    if (res.isSuccess) {
      pullAll()
      false
    } else {
      val err = res.exceptionOrNull()
      if (err is IOException) {
        serverPreferences.enqueuePendingOperation(
          PendingSyncOperation(
            operationId = opId,
            operationType = "ASSIGNMENT",
            payloadJson = payload,
            createdAt = System.currentTimeMillis(),
          )
        )
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        true
      } else {
        throw (err ?: IllegalStateException("Error al asignar inventario"))
      }
    }
  }

  // Cycles, Store Shifts & Closing Workflow
  suspend fun openCycle(notes: String = ""): Result<ServerGlobalCycleDto?> = runCatching {
    val cfg = serverPreferences.getConfig()
    val cycle = apiClient.openCycle(cfg.serverBaseUrl, cfg.authToken, notes).getOrThrow()
    _currentCycle.value = cycle
    pullAll()
    cycle
  }

  suspend fun closeCycle(cycleId: Long, notes: String = ""): Result<ServerGlobalCycleDto?> = runCatching {
    val cfg = serverPreferences.getConfig()
    val cycle = apiClient.closeCycle(cfg.serverBaseUrl, cfg.authToken, cycleId, notes).getOrThrow()
    _currentCycle.value = cycle
    pullAll()
    cycle
  }

  suspend fun openShift(
    registerId: Long,
    openingCashCents: Long,
    notes: String,
  ): Result<ServerShiftOpenResponse> = runCatching {
    val cfg = serverPreferences.getConfig()
    val firstAttempt = apiClient.openShift(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      registerId = registerId,
      openingCashCents = openingCashCents,
      notes = notes,
    )
    val resp = if (firstAttempt.isSuccess) {
      firstAttempt.getOrThrow()
    } else {
      val err = firstAttempt.exceptionOrNull()
      val msgLower = (err?.message ?: "").lowercase()
      val needsCycle = err is ApiHttpException &&
        err.statusCode in listOf(400, 404, 409, 422) &&
        (msgLower.contains("ciclo") || msgLower.contains("cycle") || msgLower.contains("global"))
      if (needsCycle) {
        apiClient.openCycle(cfg.serverBaseUrl, cfg.authToken, "Auto")
        apiClient.openShift(
          baseUrl = cfg.serverBaseUrl,
          token = cfg.authToken,
          registerId = registerId,
          openingCashCents = openingCashCents,
          notes = notes,
        ).getOrThrow()
      } else {
        throw (err ?: IllegalStateException("No se pudo abrir el turno"))
      }
    }
    val resolvedStoreId = resp.storeId.takeIf { it > 0L } ?: registerId
    val now = System.currentTimeMillis()
    serverPreferences.saveActiveShift(resp.shiftId, resolvedStoreId, now, openingCashCents)
    repository.upsertSyncedWorkShift(
      shiftId = resp.shiftId,
      username = cfg.username,
      openingCashCents = openingCashCents,
      openedAt = now,
      notes = notes,
    )
    if (resp.openingInventory.isNotEmpty()) {
      _myAssignedStock.value = resp.openingInventory
      val nextInv = _storeInventoryByStoreId.value.toMutableMap()
      nextInv[resolvedStoreId] = resp.openingInventory
      _storeInventoryByStoreId.value = nextInv
    } else {
      apiClient.getStoreInventory(cfg.serverBaseUrl, cfg.authToken, resolvedStoreId).onSuccess { items ->
        val map = items.associate { it.productId to it.quantity }
        _myAssignedStock.value = map
        val nextInv = _storeInventoryByStoreId.value.toMutableMap()
        nextInv[resolvedStoreId] = map
        _storeInventoryByStoreId.value = nextInv
      }
    }
    pullAll()
    resp
  }

  suspend fun closeStoreShift(shiftId: Long, notes: String = ""): Result<ServerShiftCloseResponse> = runCatching {
    val cfg = serverPreferences.getConfig()
    val resp = apiClient.closeStoreShift(cfg.serverBaseUrl, cfg.authToken, shiftId, notes).getOrThrow()
    serverPreferences.saveActiveShift(null, null)
    pullAll()
    resp
  }

  suspend fun closeShift(
    shiftId: Long,
    countedCashCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String,
    denominationBreakdownJson: String,
    denominationBreakdownMap: Map<String, Int>,
  ): Result<ServerShiftCloseResponse> = runCatching {
    val cfg = serverPreferences.getConfig()
    val resp = apiClient.closeShift(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      shiftId = shiftId,
      countedCashCents = countedCashCents,
      physicalInventory = physicalInventory,
      notes = notes,
      denominationBreakdown = denominationBreakdownMap,
    ).getOrThrow()
    serverPreferences.saveActiveShift(null, null)
    repository.closeSyncedWorkShift(
      shiftId = shiftId,
      expectedCashCents = resp.expectedCashCents,
      countedCashCents = resp.countedCashCents,
      differenceCashCents = resp.differenceCashCents,
      summaryJson = resp.summaryJson,
      breakdownJson = denominationBreakdownJson,
    )
    pullAll()
    resp
  }

  suspend fun loadShiftAuditPreview(shiftId: Long): Result<ServerShiftAuditPreviewDto> = runCatching {
    val cfg = serverPreferences.getConfig()
    val apiRes = apiClient.getShiftAuditPreview(cfg.serverBaseUrl, cfg.authToken, shiftId)
    if (apiRes.isSuccess) {
      return@runCatching apiRes.getOrThrow()
    }
    val err = apiRes.exceptionOrNull()
    if (err !is ApiHttpException || err.statusCode !in setOf(404, 405)) {
      throw (err ?: IllegalStateException("No se pudo cargar la auditoría del turno"))
    }
    // Compatibility fallback if server has not exposed /closings/store-shifts/{id}/audit-preview yet
    val shift = _pendingClosings.value?.shifts?.firstOrNull { it.id == shiftId }
      ?: _currentStoreShift.value?.takeIf { it.id == shiftId }
      ?: _currentCycle.value?.storeShifts?.firstOrNull { it.id == shiftId }
      ?: _stores.value.firstOrNull { it.openShiftId == shiftId }?.let { st ->
        ServerStoreShiftDto(
          id = shiftId,
          storeId = st.id,
          storeName = st.name,
          status = st.openShiftStatus ?: "WAITING_COUNT",
        )
      }
      ?: throw IllegalStateException("No se encontró el turno #$shiftId para auditar.")

    val store = _stores.value.firstOrNull { it.id == shift.storeId }
    var stockMap = _storeInventoryByStoreId.value[shift.storeId].orEmpty()
    if (stockMap.isEmpty() && shift.storeId > 0L) {
      apiClient.getStoreInventory(cfg.serverBaseUrl, cfg.authToken, shift.storeId).onSuccess { items ->
        stockMap = items.associate { it.productId to it.quantity }
      }
    }
    val catalog = repository.productsFlow.first()
    val productMap = catalog.associateBy { it.id }
    val invIds = (stockMap.keys + catalog.filter { it.isActive }.map { it.id }).distinct()
    val inventoryLines = invIds.mapNotNull { pid ->
      val qty = stockMap[pid] ?: 0.0
      val prod = productMap[pid]
      if (prod == null && qty == 0.0) return@mapNotNull null
      ServerAuditInventoryLineDto(
        productId = pid,
        code = prod?.code ?: "#$pid",
        name = prod?.name ?: "Producto #$pid",
        expectedQuantity = qty,
        countedQuantity = null,
        salePriceCents = prod?.salePriceCents ?: 0L,
        costPriceCents = prod?.costPriceCents ?: 0L,
      )
    }.sortedBy { it.name.lowercase() }

    val shiftSales = _serverSales.value.filter { sale ->
      sale.shiftId == shiftId ||
        (sale.storeId == shift.storeId && shift.openedAt > 0L && sale.timestamp >= shift.openedAt)
    }
    val shiftExpenses = _serverExpenses.value.filter { exp ->
      exp.shiftId == shiftId ||
        (exp.storeId == shift.storeId && shift.openedAt > 0L && exp.createdAt >= shift.openedAt)
    }
    val cashSales = shiftSales.filter {
      it.paymentMethod.equals("CASH", ignoreCase = true) || it.paymentMethod.equals("EFECTIVO", ignoreCase = true)
    }.sumOf { (it.totalCents - it.returnedCents).coerceAtLeast(0L) }
    val transferSales = shiftSales.filter {
      !it.paymentMethod.equals("CASH", ignoreCase = true) && !it.paymentMethod.equals("EFECTIVO", ignoreCase = true)
    }.sumOf { (it.totalCents - it.returnedCents).coerceAtLeast(0L) }
    val returnsTotal = shiftSales.sumOf { it.returnedCents }
    val cashExpenses = shiftExpenses.filter {
      it.paymentMethod.equals("CASH", ignoreCase = true) || it.paymentMethod.equals("EFECTIVO", ignoreCase = true)
    }.sumOf { it.amountCents }
    val transferExpenses = shiftExpenses.filter {
      !it.paymentMethod.equals("CASH", ignoreCase = true) && !it.paymentMethod.equals("EFECTIVO", ignoreCase = true)
    }.sumOf { it.amountCents }
    val totalSales = if (shiftSales.isNotEmpty()) cashSales + transferSales else shift.salesTotalCents
    val totalExpenses = if (shiftExpenses.isNotEmpty()) cashExpenses + transferExpenses else shift.expensesTotalCents
    val expectedCash = if (shift.expectedCashCents > 0L || shiftSales.isEmpty()) {
      shift.expectedCashCents.takeIf { it > 0L } ?: (shift.openingCashCents + cashSales - cashExpenses).coerceAtLeast(0L)
    } else {
      (shift.openingCashCents + cashSales - cashExpenses).coerceAtLeast(0L)
    }
    val expectedTransfer = if (shift.expectedTransferCents > 0L || shiftSales.isEmpty()) {
      shift.expectedTransferCents
    } else {
      (transferSales - transferExpenses).coerceAtLeast(0L)
    }

    ServerShiftAuditPreviewDto(
      shift = shift,
      storeCode = store?.code.orEmpty(),
      storeName = store?.name ?: shift.storeName,
      expectedCashCents = expectedCash,
      expectedTransferCents = expectedTransfer,
      openingCashCents = shift.openingCashCents,
      salesTotalCents = totalSales,
      cashSalesCents = cashSales,
      transferSalesCents = transferSales,
      returnsTotalCents = returnsTotal,
      expensesTotalCents = totalExpenses,
      cashExpensesCents = cashExpenses,
      transferExpensesCents = transferExpenses,
      salesCount = shiftSales.size.takeIf { it > 0 } ?: shift.salesCount,
      expensesCount = shiftExpenses.size,
      inventory = inventoryLines,
    )
  }

  suspend fun finalizeShiftCount(
    shiftId: Long,
    countedCashCents: Long,
    countedTransferCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String = "",
  ): Result<ServerFinalizeCountResponse> = runCatching {
    val cfg = serverPreferences.getConfig()
    val finalizeRes = apiClient.finalizeShiftCount(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      shiftId = shiftId,
      countedCashCents = countedCashCents,
      countedTransferCents = countedTransferCents,
      physicalInventory = physicalInventory,
      notes = notes,
    )
    val res = if (finalizeRes.isSuccess) {
      finalizeRes.getOrThrow()
    } else {
      val err = finalizeRes.exceptionOrNull()
      if (err is ApiHttpException && err.statusCode in setOf(404, 405)) {
        val fallbackClose = apiClient.closeShift(
          baseUrl = cfg.serverBaseUrl,
          token = cfg.authToken,
          shiftId = shiftId,
          countedCashCents = countedCashCents,
          physicalInventory = physicalInventory,
          notes = notes,
          denominationBreakdown = emptyMap(),
        ).getOrThrow()
        val matchingShift = _pendingClosings.value?.shifts?.firstOrNull { it.id == shiftId }
          ?: _currentStoreShift.value?.takeIf { it.id == shiftId }
        ServerFinalizeCountResponse(
          shift = (matchingShift ?: ServerStoreShiftDto(id = shiftId, storeId = cfg.activeStoreId ?: 0L)).copy(
            status = "COUNTED",
            expectedCashCents = fallbackClose.expectedCashCents,
            expectedTransferCents = fallbackClose.expectedTransferCents,
            countedCashCents = fallbackClose.countedCashCents,
            countedTransferCents = countedTransferCents,
          ),
          cycleClosed = false,
          cycleId = null,
          summaryJson = fallbackClose.summaryJson,
        )
      } else {
        throw (err ?: IllegalStateException("No se pudo finalizar el conteo del turno"))
      }
    }
    if (cfg.activeShiftId == shiftId) {
      serverPreferences.saveActiveShift(null, null)
    }
    pullAll()
    if (res.cycleClosed && res.cycleId != null) {
      apiClient.getGlobalCycleSummary(cfg.serverBaseUrl, cfg.authToken, res.cycleId).onSuccess { summary ->
        _lastClosedCycleSummary.value = summary
      }
    }
    res
  }

  suspend fun reopenStoreShift(shiftId: Long, notes: String = ""): Result<ServerStoreShiftDto?> = runCatching {
    val cfg = serverPreferences.getConfig()
    val reopened = apiClient.reopenStoreShift(cfg.serverBaseUrl, cfg.authToken, shiftId, notes).getOrThrow()
    pullAll()
    reopened
  }

  suspend fun loadGlobalCycleSummary(cycleId: Long): Result<ServerGlobalCycleSummaryDto> = runCatching {
    val cfg = serverPreferences.getConfig()
    val summary = apiClient.getGlobalCycleSummary(cfg.serverBaseUrl, cfg.authToken, cycleId).getOrThrow()
    _lastClosedCycleSummary.value = summary
    summary
  }

  suspend fun postGlobalClose(
    countedByRegister: Map<Long, Long>,
    treasuryCountedCents: Long,
    notes: String,
  ): Result<ServerGlobalCloseResponse> = runCatching {
    val cfg = serverPreferences.getConfig()
    val resp = apiClient.closeGlobal(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      countedByRegister = countedByRegister,
      treasuryCountedCents = treasuryCountedCents,
      notes = notes,
    ).getOrThrow()
    pullAll()
    resp
  }

  // Sales, Returns & Expenses
  suspend fun postSale(
    lines: List<SaleCartLine>,
    customerName: String,
    paymentMethod: PaymentMethod,
    amountPaidCents: Long,
    discountCents: Long,
    notes: String,
    paymentAccountId: Long?,
    storeId: Long? = null,
  ): Result<Pair<ServerSaleCreateResponse?, Boolean>> = runCatching {
    val cfg = serverPreferences.getConfig()
    val targetStoreId = storeId ?: cfg.activeStoreId ?: cfg.assignedStoreIds.firstOrNull()
    val nowMs = System.currentTimeMillis()
    val opId = UUID.randomUUID().toString()
    val payload = JSONObject().apply {
      put("client_operation_id", opId)
      put("operation_id", opId)
      put("client_timestamp", nowMs)
      if (targetStoreId != null && targetStoreId > 0L) put("store_id", targetStoreId)
      put("customer_name", customerName.trim())
      put("payment_method", paymentMethod.label)
      put("amount_paid_cents", amountPaidCents)
      put("discount_cents", discountCents)
      put("notes", notes.trim())
      if (paymentAccountId != null) put("payment_account_id", paymentAccountId)
      put("items", JSONArray().apply {
        lines.forEach { line ->
          put(JSONObject().apply {
            put("product_id", line.productId)
            put("quantity", line.quantity)
          })
        }
      })
    }.toString()

    val res = apiClient.postSaleRaw(cfg.serverBaseUrl, cfg.authToken, payload)
    if (res.isSuccess) {
      val created = res.getOrThrow()
      if (targetStoreId != null && targetStoreId > 0L) {
        apiClient.getStoreInventory(cfg.serverBaseUrl, cfg.authToken, targetStoreId).onSuccess { items ->
          val map = items.associate { it.productId to it.quantity }
          _myAssignedStock.value = map
          val nextInv = _storeInventoryByStoreId.value.toMutableMap()
          nextInv[targetStoreId] = map
          _storeInventoryByStoreId.value = nextInv
        }
      }
      apiClient.getSales(cfg.serverBaseUrl, cfg.authToken).onSuccess { freshSales ->
        val merged = mergeCachedSaleItems(freshSales, _serverSales.value)
        _serverSales.value = merged
        repository.replaceSyncedSales(merged)
      }
      created to false
    } else {
      val err = res.exceptionOrNull()
      if (err is IOException) {
        serverPreferences.enqueuePendingOperation(
          PendingSyncOperation(
            operationId = opId,
            operationType = "SALE",
            payloadJson = payload,
            createdAt = nowMs,
          )
        )
        val next = _myAssignedStock.value.toMutableMap()
        lines.forEach { line ->
          next[line.productId] = ((next[line.productId] ?: 0.0) - line.quantity).coerceAtLeast(0.0)
        }
        _myAssignedStock.value = next
        if (targetStoreId != null && targetStoreId > 0L) {
          val allStoresInv = _storeInventoryByStoreId.value.toMutableMap()
          val stMap = (allStoresInv[targetStoreId] ?: emptyMap()).toMutableMap()
          lines.forEach { line ->
            stMap[line.productId] = ((stMap[line.productId] ?: next[line.productId] ?: 0.0) - line.quantity).coerceAtLeast(0.0)
          }
          allStoresInv[targetStoreId] = stMap
          _storeInventoryByStoreId.value = allStoresInv
        }
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        null to true
      } else {
        throw (err ?: IllegalStateException("No se pudo registrar la venta"))
      }
    }
  }

  suspend fun postSaleReturn(
    saleId: Long,
    items: List<Pair<Long, Double>>,
    refundMethod: String,
    reason: String,
    restock: Boolean = true,
    saleItemIdsByProductId: Map<Long, Long> = emptyMap(),
  ): Result<Unit> = postSaleReturnWithRestock(
    saleId = saleId,
    itemsWithRestock = items.map { (pid, qty) -> Triple(pid, qty, restock) },
    refundMethod = refundMethod,
    reason = reason,
    storeId = null,
    saleItemIdsByProductId = saleItemIdsByProductId,
  )

  suspend fun loadSaleDetail(saleId: Long): Result<ServerSaleDto?> = runCatching {
    val cfg = serverPreferences.getConfig()
    val detail = apiClient.getSaleById(cfg.serverBaseUrl, cfg.authToken, saleId).getOrThrow()
    if (detail != null) {
      val current = _serverSales.value.toMutableList()
      val idx = current.indexOfFirst { it.id == detail.id }
      if (idx >= 0) {
        current[idx] = detail
      } else {
        current.add(0, detail)
      }
      _serverSales.value = current
      repository.upsertSyncedSaleDetail(detail)
    }
    detail
  }

  private fun mergeCachedSaleItems(
    incoming: List<ServerSaleDto>,
    previous: List<ServerSaleDto>,
  ): List<ServerSaleDto> {
    if (previous.isEmpty()) return incoming
    val prevById = previous.associateBy { it.id }
    return incoming.map { s ->
      val prev = prevById[s.id]
      if (s.items.isEmpty() && prev != null && prev.items.isNotEmpty() && s.returnedCents == prev.returnedCents) {
        s.copy(items = prev.items)
      } else {
        s
      }
    }
  }

  suspend fun postSaleReturnWithRestock(
    saleId: Long,
    itemsWithRestock: List<Triple<Long, Double, Boolean>>,
    refundMethod: String,
    reason: String,
    storeId: Long? = null,
    saleItemIdsByProductId: Map<Long, Long> = emptyMap(),
  ): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    val opId = UUID.randomUUID().toString()
    apiClient.postSaleReturnWithRestock(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      saleId = saleId,
      operationId = opId,
      itemsWithRestock = itemsWithRestock,
      refundMethod = refundMethod,
      reason = reason,
      storeId = storeId,
      saleItemIdsByProductId = saleItemIdsByProductId,
    ).getOrThrow()
    apiClient.getSaleById(cfg.serverBaseUrl, cfg.authToken, saleId).onSuccess { detail ->
      if (detail != null) {
        val current = _serverSales.value.toMutableList()
        val idx = current.indexOfFirst { it.id == detail.id }
        if (idx >= 0) current[idx] = detail else current.add(0, detail)
        _serverSales.value = current
        repository.upsertSyncedSaleDetail(detail)
      }
    }
    pullAll()
  }

  suspend fun postExpense(
    category: String,
    concept: String,
    amountCents: Long,
    paymentMethod: PaymentMethod,
    notes: String,
    scope: String = "STORE",
    storeId: Long? = null,
  ): Result<Boolean> = runCatching {
    val cfg = serverPreferences.getConfig()
    val opId = UUID.randomUUID().toString()
    val cleanScope = scope.trim().uppercase().let { if (it == "GENERAL") "GENERAL" else "STORE" }
    val targetStoreId = if (cleanScope == "STORE") {
      storeId ?: cfg.activeStoreId ?: cfg.assignedStoreIds.firstOrNull()
    } else null
    val payload = JSONObject().apply {
      put("client_operation_id", opId)
      put("scope", cleanScope)
      if (targetStoreId != null && targetStoreId > 0L) put("store_id", targetStoreId)
      put("category", category)
      put("concept", concept.trim())
      put("amount_cents", amountCents)
      put("payment_method", paymentMethod.label)
      put("notes", notes.trim())
    }.toString()

    val res = apiClient.postExpenseRaw(cfg.serverBaseUrl, cfg.authToken, payload)
    if (res.isSuccess) {
      apiClient.getExpenses(cfg.serverBaseUrl, cfg.authToken).onSuccess {
        _serverExpenses.value = it
        repository.replaceSyncedExpenses(it)
      }
      false
    } else {
      val err = res.exceptionOrNull()
      if (err is IOException) {
        serverPreferences.enqueuePendingOperation(
          PendingSyncOperation(
            operationId = opId,
            operationType = "EXPENSE",
            payloadJson = payload,
            createdAt = System.currentTimeMillis(),
          )
        )
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        true
      } else {
        throw (err ?: IllegalStateException("No se pudo registrar el gasto"))
      }
    }
  }

  // Stores Management
  suspend fun createStore(
    name: String,
    code: String = "",
    location: String = "",
  ): Result<ServerStoreDto> = runCatching {
    val cfg = serverPreferences.getConfig()
    val created = apiClient.createStore(cfg.serverBaseUrl, cfg.authToken, name, code, location).getOrThrow()
    pullAll()
    created
  }

  suspend fun updateStore(
    storeId: Long,
    name: String? = null,
    code: String? = null,
    location: String? = null,
    isActive: Boolean? = null,
  ): Result<ServerStoreDto> = runCatching {
    val cfg = serverPreferences.getConfig()
    val updated = apiClient.updateStore(cfg.serverBaseUrl, cfg.authToken, storeId, name, code, location, isActive).getOrThrow()
    pullAll()
    updated
  }

  suspend fun deleteStore(storeId: Long): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.deleteStore(cfg.serverBaseUrl, cfg.authToken, storeId).getOrThrow()
    pullAll()
  }

  suspend fun assignUserToStore(storeId: Long, userId: Long): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.assignUserToStore(cfg.serverBaseUrl, cfg.authToken, storeId, userId).getOrThrow()
    pullAll()
  }

  suspend fun removeUserFromStore(storeId: Long, userId: Long): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.removeUserFromStore(cfg.serverBaseUrl, cfg.authToken, storeId, userId).getOrThrow()
    pullAll()
  }

  // Users & Avatars
  suspend fun createUser(
    username: String,
    displayName: String,
    password: String,
    roleCode: String,
    assignedStoreIds: List<Long> = emptyList(),
    avatarBase64: String? = null,
  ): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.createUser(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      username = username,
      displayName = displayName,
      password = password,
      roleCode = roleCode,
      assignedStoreIds = assignedStoreIds,
      avatarBase64 = avatarBase64,
    ).getOrThrow()
    apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken, includeInactive = false).onSuccess { users ->
      val visible = users.filterNot { it.isBootstrap }
      _serverUsers.value = visible
      repository.upsertSyncedUsers(visible)
    }
    apiClient.getStores(cfg.serverBaseUrl, cfg.authToken).onSuccess {
      syncStoresAndRegisters(it)
    }
  }

  suspend fun updateUser(
    userId: Long,
    displayName: String? = null,
    username: String? = null,
    roleCode: String? = null,
    isActive: Boolean? = null,
    assignedStoreIds: List<Long>? = null,
  ): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.updateUser(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      userId = userId,
      displayName = displayName,
      username = username,
      roleCode = roleCode,
      isActive = isActive,
      assignedStoreIds = assignedStoreIds,
    ).getOrThrow()
    pullAll()
  }

  suspend fun deleteUser(userId: Long): Result<String> = runCatching {
    val cfg = serverPreferences.getConfig()
    val msg = apiClient.deleteUser(cfg.serverBaseUrl, cfg.authToken, userId).getOrThrow()
    pullAll()
    msg
  }

  suspend fun uploadUserAvatar(userId: Long, imageBase64: String): Result<String?> = runCatching {
    val cfg = serverPreferences.getConfig()
    val avatarUrl = apiClient.uploadUserAvatar(cfg.serverBaseUrl, cfg.authToken, userId, imageBase64).getOrThrow()
    pullAll()
    avatarUrl
  }

  suspend fun updateUserRole(userId: Long, roleCode: String): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.updateUserRole(cfg.serverBaseUrl, cfg.authToken, userId, roleCode).getOrThrow()
    pullAll().getOrElse {
      apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken).onSuccess { users ->
        val visible = users.filterNot { it.isBootstrap }
        _serverUsers.value = visible
        repository.upsertSyncedUsers(visible)
      }
    }
  }

  suspend fun resetUserCredentials(userId: Long, newPassword: String): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.resetUserCredentials(cfg.serverBaseUrl, cfg.authToken, userId, newPassword).getOrThrow()
    apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken).onSuccess { users ->
      val visible = users.filterNot { it.isBootstrap }
      _serverUsers.value = visible
      repository.upsertSyncedUsers(visible)
    }
  }

  suspend fun changeOwnPassword(currentPassword: String, newPassword: String): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.changeOwnPassword(cfg.serverBaseUrl, cfg.authToken, currentPassword, newPassword).getOrThrow()
  }

  suspend fun createCashRegister(
    name: String,
    location: String,
    openingFloatCents: Long,
  ): Result<Long> = runCatching {
    val cfg = serverPreferences.getConfig()
    val created = apiClient.createStore(cfg.serverBaseUrl, cfg.authToken, name, location = location).getOrElse {
      val id = apiClient.createCashRegister(cfg.serverBaseUrl, cfg.authToken, name, location, openingFloatCents).getOrThrow()
      apiClient.getCashRegisters(cfg.serverBaseUrl, cfg.authToken).onSuccess { _cashRegisters.value = it }
      return@runCatching id
    }
    apiClient.getStores(cfg.serverBaseUrl, cfg.authToken).onSuccess { syncStoresAndRegisters(it) }
    created.id
  }

  suspend fun authorizeUserOnRegister(registerId: Long, userId: Long): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.assignUserToStore(cfg.serverBaseUrl, cfg.authToken, registerId, userId).recoverCatching {
      apiClient.authorizeUserOnRegister(cfg.serverBaseUrl, cfg.authToken, registerId, userId).getOrThrow()
    }.getOrThrow()
  }

  suspend fun updateRolePermissions(roleId: Long, permissions: List<String>): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.updateRolePermissions(cfg.serverBaseUrl, cfg.authToken, roleId, permissions).getOrThrow()
    pullAll()
  }

  // Onboarding
  suspend fun completeOnboardingAccount(
    displayName: String,
    newUsername: String,
    newPassword: String,
    currentAdminPassword: String = "",
  ): Result<ServerUserDto> = runCatching {
    val cfg = serverPreferences.getConfig()
    if (!cfg.isAuthenticated) throw IllegalStateException("Debes iniciar sesión primero en el servidor.")
    val cleanDisplay = displayName.trim()
    val cleanUser = newUsername.trim().lowercase()
    if (cleanDisplay.isBlank()) throw IllegalArgumentException("Ingresa tu nombre completo.")
    if (cleanUser.length < 3) throw IllegalArgumentException("El usuario debe tener al menos 3 caracteres.")
    if (cleanUser.any { it.isWhitespace() }) throw IllegalArgumentException("El usuario no puede contener espacios.")
    if (newPassword.length < 8) throw IllegalArgumentException("La contraseña debe tener al menos 8 caracteres.")
    if (newPassword == "12345678") throw IllegalArgumentException("Elige una contraseña distinta a 12345678.")

    val bootstrapPwd = currentAdminPassword.ifBlank { lastBootstrapPassword ?: "12345678" }
    val meBefore = apiClient.getMe(cfg.serverBaseUrl, cfg.authToken).getOrNull()
    val needsPasswordUnlock =
      meBefore?.mustChangePassword == true ||
        cleanUser.equals(cfg.username, ignoreCase = true) ||
        bootstrapPwd == "12345678" ||
        lastBootstrapPassword != null

    var activeToken = cfg.authToken
    var activeUser = meBefore ?: ServerUserDto(
      id = cfg.userId,
      username = cfg.username,
      displayName = cfg.displayName,
      role = cfg.userRole.ifBlank { "OWNER" },
      roleCode = cfg.userRole.ifBlank { "OWNER" },
      permissions = cfg.permissions,
    )

    if (needsPasswordUnlock && bootstrapPwd != newPassword) {
      val changeRes = apiClient.changeOwnPassword(cfg.serverBaseUrl, activeToken, bootstrapPwd, newPassword)
      if (changeRes.isSuccess) {
        lastBootstrapPassword = newPassword
        val refreshedLogin = apiClient.login(cfg.serverBaseUrl, cfg.username, newPassword).getOrThrow()
        val refreshedMe = apiClient.getMe(cfg.serverBaseUrl, refreshedLogin.accessToken).getOrThrow()
        activeToken = refreshedLogin.accessToken
        activeUser = refreshedMe
        serverPreferences.saveAuthSession(
          token = activeToken,
          userId = refreshedMe.id,
          username = refreshedMe.username,
          displayName = refreshedMe.displayName,
          role = normalizedRole(refreshedMe),
          permissions = refreshedMe.permissions,
          avatarUrl = refreshedMe.avatarUrl,
          assignedStoreIds = refreshedMe.assignedStoreIds,
        )
        repository.syncServerSessionUser(refreshedMe.username, refreshedMe.displayName, normalizedRole(refreshedMe))
      } else {
        val retryLogin = apiClient.login(cfg.serverBaseUrl, cfg.username, newPassword)
        val retryTok = retryLogin.getOrNull()?.accessToken
        val retryMe = retryTok?.let { apiClient.getMe(cfg.serverBaseUrl, it).getOrNull() }
        if (retryTok != null && retryMe != null && !retryMe.mustChangePassword) {
          lastBootstrapPassword = newPassword
          activeToken = retryTok
          activeUser = retryMe
          serverPreferences.saveAuthSession(
            token = activeToken,
            userId = retryMe.id,
            username = retryMe.username,
            displayName = retryMe.displayName,
            role = normalizedRole(retryMe),
            permissions = retryMe.permissions,
            avatarUrl = retryMe.avatarUrl,
            assignedStoreIds = retryMe.assignedStoreIds,
          )
          repository.syncServerSessionUser(retryMe.username, retryMe.displayName, normalizedRole(retryMe))
        } else {
          changeRes.getOrThrow()
        }
      }
    }

    val updatedUser: ServerUserDto
    if (cleanUser.equals(cfg.username, ignoreCase = true)) {
      updatedUser = activeUser
    } else {
      val createRes = apiClient.createUser(
        baseUrl = cfg.serverBaseUrl,
        token = activeToken,
        username = cleanUser,
        displayName = cleanDisplay,
        password = newPassword,
        roleCode = "OWNER",
      )
      if (createRes.isFailure) {
        val err = createRes.exceptionOrNull()
        if (err is ApiHttpException && err.statusCode == 409) {
          apiClient.login(cfg.serverBaseUrl, cleanUser, newPassword).getOrElse { throw err }
        } else {
          throw (err ?: IllegalStateException("No se pudo crear el usuario dueño"))
        }
      }

      val newLogin = apiClient.login(cfg.serverBaseUrl, cleanUser, newPassword).getOrThrow()
      val newToken = newLogin.accessToken
      val newMe = apiClient.getMe(cfg.serverBaseUrl, newToken).getOrThrow()

      // Retire default initial admin/12345678 credential if not already auto-retired by v0.2 server
      if (cfg.username.equals("admin", ignoreCase = true) && cfg.userId > 0L) {
        val randomPwd = "Nexo-${UUID.randomUUID().toString().replace("-", "").take(16)}"
        runCatching {
          apiClient.resetUserCredentials(cfg.serverBaseUrl, newToken, cfg.userId, randomPwd)
        }
      }

      serverPreferences.saveAuthSession(
        token = newToken,
        userId = newMe.id,
        username = newMe.username,
        displayName = newMe.displayName,
        role = normalizedRole(newMe),
        permissions = newMe.permissions,
        avatarUrl = newMe.avatarUrl,
        assignedStoreIds = newMe.assignedStoreIds,
      )
      repository.syncServerSessionUser(newMe.username, newMe.displayName, normalizedRole(newMe))

      // Authorize on any existing stores/registers silently for compatibility
      apiClient.getStores(cfg.serverBaseUrl, newToken).onSuccess { stores ->
        syncStoresAndRegisters(stores)
      }.onFailure {
        apiClient.getCashRegisters(cfg.serverBaseUrl, newToken).onSuccess { regs ->
          _cashRegisters.value = regs
          regs.filter { it.isActive }.forEach { reg ->
            runCatching { apiClient.authorizeUserOnRegister(cfg.serverBaseUrl, newToken, reg.id, newMe.id) }
          }
        }
      }

      updatedUser = newMe
    }

    lastBootstrapPassword = newPassword
    val latestCfg = serverPreferences.getConfig()
    apiClient.getUsers(latestCfg.serverBaseUrl, latestCfg.authToken, includeInactive = false).onSuccess { users ->
      val visible = users.filterNot { it.isBootstrap }
      _serverUsers.value = visible
      repository.upsertSyncedUsers(visible)
    }
    updatedUser
  }

  suspend fun saveOnboardingBusiness(
    businessName: String,
    ownerName: String,
    currencyCode: String,
    currencySymbol: String,
    reportHeaderInfo: String = "",
  ): Result<Unit> = updateBusinessConfig(
    businessName = businessName,
    ownerName = ownerName,
    currencyCode = currencyCode,
    currencySymbol = currencySymbol,
    dateFormatPattern = "dd/MM/yyyy",
    reportHeaderInfo = reportHeaderInfo,
    reportFooterNote = "Gracias por su preferencia",
  )

  suspend fun updateBusinessConfig(
    businessName: String,
    ownerName: String,
    currencyCode: String,
    currencySymbol: String,
    dateFormatPattern: String = "dd/MM/yyyy",
    reportHeaderInfo: String = "",
    reportFooterNote: String = "Gracias por su preferencia",
  ): Result<Unit> = runCatching {
    val cleanBiz = businessName.trim()
    val cleanOwner = ownerName.trim()
    if (cleanBiz.isBlank()) throw IllegalArgumentException("Ingresa el nombre del negocio.")
    if (cleanOwner.isBlank()) throw IllegalArgumentException("Ingresa el nombre del propietario o responsable.")

    repository.ensureServerBusinessConfig(
      businessName = cleanBiz,
      ownerName = cleanOwner,
      currencyCode = currencyCode,
      currencySymbol = currencySymbol,
      dateFormatPattern = dateFormatPattern,
      reportHeaderInfo = reportHeaderInfo,
      reportFooterNote = reportFooterNote,
      forceOverwrite = true,
    )

    val cfg = serverPreferences.getConfig()
    if (cfg.isAuthenticated) {
      val preservedAccounts = localPaymentAccountsAsServerDtos().ifEmpty {
        apiClient.getBusinessConfig(cfg.serverBaseUrl, cfg.authToken).getOrNull()?.paymentAccounts.orEmpty()
      }
      val remoteRes = apiClient.updateBusinessConfig(
        baseUrl = cfg.serverBaseUrl,
        token = cfg.authToken,
        businessName = cleanBiz,
        ownerName = cleanOwner,
        currencyCode = currencyCode,
        currencySymbol = currencySymbol,
        dateFormatPattern = dateFormatPattern,
        reportHeaderInfo = reportHeaderInfo,
        reportFooterNote = reportFooterNote,
        paymentAccounts = preservedAccounts,
      )
      remoteRes.onFailure { err ->
        if (err !is ApiHttpException || (err.statusCode != 404 && err.statusCode != 405)) {
          throw err
        }
      }
    }
  }

  suspend fun createOnboardingWorker(
    displayName: String,
    username: String,
    password: String,
    roleCode: String,
    assignedStoreIds: List<Long> = emptyList(),
  ): Result<ServerUserDto?> = runCatching {
    val cfg = serverPreferences.getConfig()
    if (!cfg.isAuthenticated) throw IllegalStateException("Sesión no válida.")
    val cleanDisplay = displayName.trim()
    val cleanUsername = username.trim().lowercase()
    if (cleanDisplay.isBlank()) throw IllegalArgumentException("Ingresa el nombre del trabajador.")
    if (cleanUsername.length < 3) throw IllegalArgumentException("El usuario debe tener al menos 3 caracteres.")
    if (cleanUsername.any { it.isWhitespace() }) throw IllegalArgumentException("El usuario no puede tener espacios.")
    if (password.length < 8) throw IllegalArgumentException("La contraseña del trabajador debe tener al menos 8 caracteres.")

    apiClient.createUser(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      username = cleanUsername,
      displayName = cleanDisplay,
      password = password,
      roleCode = roleCode,
      assignedStoreIds = assignedStoreIds,
    ).getOrThrow()

    val users = apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken).getOrDefault(emptyList()).filterNot { it.isBootstrap }
    _serverUsers.value = users
    repository.upsertSyncedUsers(users)

    val created = users.firstOrNull { it.username.equals(cleanUsername, ignoreCase = true) }
    if (created != null && assignedStoreIds.isNotEmpty()) {
      assignedStoreIds.forEach { stId ->
        runCatching { apiClient.assignUserToStore(cfg.serverBaseUrl, cfg.authToken, stId, created.id) }
      }
    }
    created
  }

  suspend fun finishOnboarding(): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    serverPreferences.markServerSetupCompleted(cfg.serverBaseUrl)
    lastBootstrapPassword = null
    startPeriodicSyncIfNeeded()
    pullAll()
  }
}

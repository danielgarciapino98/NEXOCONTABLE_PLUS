package com.example.data.remote

import com.example.data.local.PaymentMethod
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
  val serverUsers: List<ServerUserDto> = emptyList(),
  val serverRoles: List<ServerRoleDto> = emptyList(),
  val serverPermissions: List<ServerPermissionDto> = emptyList(),
  val serverAssignments: List<ServerAssignmentDto> = emptyList(),
  val serverOverview: ServerOverviewDto? = null,
  val pendingOpsCount: Int = 0,
  val lastSyncError: String? = null,
)

class NexoSyncManager(
  private val apiClient: NexoApiClient,
  private val lanDiscovery: LanServerDiscovery,
  private val serverPreferences: ServerPreferences,
  private val repository: NexoRepository,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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

  private val _serverUsers = MutableStateFlow<List<ServerUserDto>>(emptyList())
  val serverUsers: StateFlow<List<ServerUserDto>> = _serverUsers.asStateFlow()

  private val _serverRoles = MutableStateFlow<List<ServerRoleDto>>(emptyList())
  val serverRoles: StateFlow<List<ServerRoleDto>> = _serverRoles.asStateFlow()

  private val _serverPermissions = MutableStateFlow<List<ServerPermissionDto>>(emptyList())
  val serverPermissions: StateFlow<List<ServerPermissionDto>> = _serverPermissions.asStateFlow()

  private val _serverAssignments = MutableStateFlow<List<ServerAssignmentDto>>(emptyList())
  val serverAssignments: StateFlow<List<ServerAssignmentDto>> = _serverAssignments.asStateFlow()

  private val _serverOverview = MutableStateFlow<ServerOverviewDto?>(null)
  val serverOverview: StateFlow<ServerOverviewDto?> = _serverOverview.asStateFlow()

  private val _lastSyncError = MutableStateFlow<String?>(null)
  val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

  val pendingOpsFlow: Flow<List<PendingSyncOperation>> = serverPreferences.pendingOperationsFlow

  fun startPeriodicSyncIfNeeded() {
    if (periodicJob?.isActive == true) return
    periodicJob = scope.launch {
      while (isActive) {
        val cfg = serverPreferences.getConfig()
        if (cfg.isAuthenticated && !cfg.localStandaloneMode) {
          pullIncrementalOrFull()
        }
        delay(AUTO_SYNC_INTERVAL_MS)
      }
    }
  }

  companion object {
    const val AUTO_SYNC_INTERVAL_MS = 12_000L
  }

  fun stopPeriodicSync() {
    periodicJob?.cancel()
    periodicJob = null
  }

  suspend fun scanLanServers(): Result<List<DiscoveredLanServer>> = runCatching {
    _isScanningLan.value = true
    try {
      val list = lanDiscovery.discoverServers()
      _discoveredServers.value = list
      list
    } finally {
      _isScanningLan.value = false
    }
  }

  suspend fun probeAndPair(rawInput: String): Result<ServerConnectInfoDto> = runCatching {
    val normalized = ServerJsonParser.normalizeServerUrl(rawInput)
      ?: throw IllegalArgumentException("Dirección inválida. Usa IP:puerto o escanea el QR del servidor.")
    _connectionStatus.value = ServerConnectionStatus.CONNECTING
    val infoResult = apiClient.getConnectInfo(normalized)
    val info = if (infoResult.isSuccess) {
      infoResult.getOrThrow()
    } else {
      val health = apiClient.getHealth(normalized).getOrElse { err ->
        _connectionStatus.value = ServerConnectionStatus.DISCONNECTED
        throw err
      }
      ServerConnectInfoDto(
        service = health.service.ifBlank { "Servidor Nexo Contable Pro" },
        apiVersion = "0.1.0",
        loginEndpoint = "/auth/login",
        requiresIndividualLogin = true,
      )
    }
    serverPreferences.setServerBaseUrl(normalized)
    repository.ensureServerBusinessConfig(info.service.ifBlank { "Nexo Contable Pro" }, "Administrador")
    _connectionStatus.value = ServerConnectionStatus.ONLINE
    _lastSyncError.value = null
    info
  }

  suspend fun enableLocalStandaloneMode() {
    stopPeriodicSync()
    serverPreferences.setLocalStandaloneMode(true)
    _connectionStatus.value = ServerConnectionStatus.DISCONNECTED
    _lastSyncError.value = null
  }

  suspend fun exitLocalStandaloneMode() {
    stopPeriodicSync()
    serverPreferences.setLocalStandaloneMode(false)
    _connectionStatus.value = ServerConnectionStatus.DISCONNECTED
    _lastSyncError.value = null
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
    serverPreferences.saveAuthSession(
      token = loginRes.accessToken,
      userId = me.id,
      username = me.username,
      displayName = me.displayName,
      role = me.role,
      permissions = me.permissions,
    )
    repository.ensureServerBusinessConfig("Nexo Contable Pro", me.displayName)
    repository.syncServerSessionUser(me.username, me.displayName, me.role)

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
    startPeriodicSyncIfNeeded()
    pullAll()
    me
  }

  suspend fun logout() {
    stopPeriodicSync()
    serverPreferences.clearAuthSession()
    repository.clearServerSessionUser()
    _myAssignedStock.value = emptyMap()
    _warehouseStock.value = emptyMap()
    _cashRegisters.value = emptyList()
    _serverUsers.value = emptyList()
    _serverRoles.value = emptyList()
    _serverPermissions.value = emptyList()
    _serverAssignments.value = emptyList()
    _serverOverview.value = null
    _connectionStatus.value = ServerConnectionStatus.DISCONNECTED
    _lastSyncError.value = null
  }

  suspend fun disconnectServer() {
    stopPeriodicSync()
    serverPreferences.disconnectServer()
    repository.clearServerSessionUser()
    _myAssignedStock.value = emptyMap()
    _warehouseStock.value = emptyMap()
    _cashRegisters.value = emptyList()
    _serverUsers.value = emptyList()
    _serverRoles.value = emptyList()
    _serverPermissions.value = emptyList()
    _serverAssignments.value = emptyList()
    _serverOverview.value = null
    _connectionStatus.value = ServerConnectionStatus.DISCONNECTED
    _lastSyncError.value = null
  }

  private fun hasPerm(perms: List<String>, code: String): Boolean {
    return "business.admin" in perms || code in perms
  }

  suspend fun pullAll(): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    if (!cfg.isAuthenticated || cfg.localStandaloneMode) return@runCatching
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
      if (me.role != cfg.userRole || me.permissions != cfg.permissions || me.displayName != cfg.displayName) {
        serverPreferences.saveAuthSession(
          token = cfg.authToken,
          userId = me.id,
          username = me.username,
          displayName = me.displayName,
          role = me.role,
          permissions = me.permissions,
        )
        repository.syncServerSessionUser(me.username, me.displayName, me.role)
      }

      val perms = me.permissions
      val products = apiClient.getAllProducts(cfg.serverBaseUrl, cfg.authToken).getOrThrow()

      var warehouseMap: Map<Long, Double>? = null
      if (hasPerm(perms, "warehouse.read")) {
        apiClient.getWarehouseInventory(cfg.serverBaseUrl, cfg.authToken).onSuccess { items ->
          val map = items.associate { it.productId to it.quantity }
          warehouseMap = map
          _warehouseStock.value = map
        }
      } else {
        _warehouseStock.value = emptyMap()
      }

      val assignedItems = apiClient.getMyInventory(cfg.serverBaseUrl, cfg.authToken).getOrNull()
      if (assignedItems != null) {
        val assignedMap = assignedItems.associate { it.productId to it.quantity }
        _myAssignedStock.value = assignedMap
        if (warehouseMap == null) {
          warehouseMap = assignedMap
        }
      }

      repository.upsertSyncedProducts(
        serverProducts = products,
        warehouseStock = warehouseMap,
        fullReplace = true,
      )

      if (hasPerm(perms, "cash.operate") || hasPerm(perms, "cash.close") || hasPerm(perms, "shifts.close.self")) {
        apiClient.getCashRegisters(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _cashRegisters.value = it
        }
      } else {
        _cashRegisters.value = emptyList()
      }

      if (hasPerm(perms, "reports.read.own") || hasPerm(perms, "reports.read.all")) {
        apiClient.getSales(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          repository.replaceSyncedSales(it)
        }
        apiClient.getExpenses(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          repository.replaceSyncedExpenses(it)
        }
      }

      if (hasPerm(perms, "users.manage")) {
        apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken).onSuccess { users ->
          _serverUsers.value = users
          repository.upsertSyncedUsers(users)
        }
      } else {
        _serverUsers.value = emptyList()
      }

      if (hasPerm(perms, "roles.manage")) {
        apiClient.getRoles(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverRoles.value = it
        }
        apiClient.getPermissions(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverPermissions.value = it
        }
      } else {
        _serverRoles.value = emptyList()
        _serverPermissions.value = emptyList()
      }

      if (hasPerm(perms, "reports.read.all")) {
        apiClient.getOverview(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverOverview.value = it
        }
      } else {
        _serverOverview.value = null
      }

      if (hasPerm(perms, "inventory.assign") || hasPerm(perms, "warehouse.read")) {
        apiClient.getAssignments(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverAssignments.value = it
        }
      } else {
        _serverAssignments.value = emptyList()
      }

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
    if (!cfg.isAuthenticated || cfg.localStandaloneMode) return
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
      val permissionsChanged =
          me.role != cfg.userRole ||
            me.permissions != cfg.permissions ||
            me.displayName != cfg.displayName
      if (permissionsChanged) {
        serverPreferences.saveAuthSession(
          token = cfg.authToken,
          userId = me.id,
          username = me.username,
          displayName = me.displayName,
          role = me.role,
          permissions = me.permissions,
        )
        repository.syncServerSessionUser(me.username, me.displayName, me.role)
      }
      val perms = me.permissions

      val since = (cfg.lastSyncMs - 5_000L).coerceAtLeast(0L)
      val delta = apiClient.syncPull(cfg.serverBaseUrl, cfg.authToken, since).getOrElse { err ->
        if (err is ApiHttpException && err.statusCode == 401) {
          logout()
        } else if (err is IOException) {
          _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        }
        return@runCatching
      }

      if (delta.products.isNotEmpty()) {
        repository.upsertSyncedProducts(delta.products, warehouseStock = null, fullReplace = false)
      }
      if (delta.sellerInventory.isNotEmpty()) {
        val next = _myAssignedStock.value.toMutableMap()
        delta.sellerInventory.forEach { d -> next[d.productId] = d.quantity }
        _myAssignedStock.value = next
      } else if (permissionsChanged) {
        apiClient.getMyInventory(cfg.serverBaseUrl, cfg.authToken).onSuccess { items ->
          _myAssignedStock.value = items.associate { it.productId to it.quantity }
        }
      }

      if (hasPerm(perms, "warehouse.read")) {
        apiClient.getWarehouseInventory(cfg.serverBaseUrl, cfg.authToken).onSuccess { items ->
          val map = items.associate { it.productId to it.quantity }
          _warehouseStock.value = map
          repository.updateLocalProductStockSnapshots(map)
        }
      } else {
        _warehouseStock.value = emptyMap()
      }

      if (hasPerm(perms, "cash.operate") || hasPerm(perms, "cash.close") || hasPerm(perms, "shifts.close.self")) {
        apiClient.getCashRegisters(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _cashRegisters.value = it
        }
      } else {
        _cashRegisters.value = emptyList()
      }

      if (hasPerm(perms, "reports.read.own") || hasPerm(perms, "reports.read.all")) {
        apiClient.getSales(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          repository.replaceSyncedSales(it)
        }
        apiClient.getExpenses(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          repository.replaceSyncedExpenses(it)
        }
      }

      if (hasPerm(perms, "users.manage")) {
        apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken).onSuccess { users ->
          _serverUsers.value = users
          repository.upsertSyncedUsers(users)
        }
      } else {
        _serverUsers.value = emptyList()
      }

      if (hasPerm(perms, "roles.manage")) {
        apiClient.getRoles(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverRoles.value = it
        }
        if (_serverPermissions.value.isEmpty() || permissionsChanged) {
          apiClient.getPermissions(cfg.serverBaseUrl, cfg.authToken).onSuccess {
            _serverPermissions.value = it
          }
        }
      } else {
        _serverRoles.value = emptyList()
        _serverPermissions.value = emptyList()
      }

      if (hasPerm(perms, "reports.read.all")) {
        apiClient.getOverview(cfg.serverBaseUrl, cfg.authToken).onSuccess {
          _serverOverview.value = it
        }
      } else {
        _serverOverview.value = null
      }

      if (hasPerm(perms, "inventory.assign") || hasPerm(perms, "warehouse.read")) {
        if (delta.assignments.isNotEmpty() || permissionsChanged || _serverAssignments.value.isEmpty()) {
          apiClient.getAssignments(cfg.serverBaseUrl, cfg.authToken).onSuccess {
            _serverAssignments.value = it
          }
        }
      } else {
        _serverAssignments.value = emptyList()
      }

      serverPreferences.setLastSyncMs(delta.serverTime)
      _connectionStatus.value = ServerConnectionStatus.ONLINE
      _lastSyncError.value = null
    }
  }

  private suspend fun flushPendingOperationsInternal(cfg: ServerSessionConfig) {
    val ops = serverPreferences.getPendingOperations()
    if (ops.isEmpty()) return
    for (op in ops) {
      val res: Result<Unit> = when (op.operationType) {
        "SALE" -> apiClient.postSaleRaw(cfg.serverBaseUrl, cfg.authToken, op.payloadJson).map { Unit }
        "EXPENSE" -> apiClient.postExpenseRaw(cfg.serverBaseUrl, cfg.authToken, op.payloadJson).map { Unit }
        "WAREHOUSE_RECEIPT" -> apiClient.postWarehouseReceiptRaw(cfg.serverBaseUrl, cfg.authToken, op.payloadJson)
        "ASSIGNMENT" -> apiClient.postAssignmentRaw(cfg.serverBaseUrl, cfg.authToken, op.payloadJson)
        else -> Result.success(Unit)
      }
      if (res.isSuccess) {
        serverPreferences.removePendingOperation(op.operationId)
      } else {
        val err = res.exceptionOrNull()
        if (err is IOException) {
          throw err
        } else if (err is ApiHttpException && err.statusCode in 400..499 && err.statusCode != 401) {
          // Non-retryable client validation error; drop so queue does not block forever
          serverPreferences.removePendingOperation(op.operationId)
        } else if (err != null) {
          throw err
        }
      }
    }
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
  ): Result<Long> = runCatching {
    val cfg = serverPreferences.getConfig()
    val productId = apiClient.createProduct(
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
    ).getOrThrow()
    pullAll()
    productId
  }

  suspend fun postWarehouseReceipt(
    items: List<Pair<Long, Double>>,
    reason: String,
  ): Result<Boolean> = runCatching {
    val cfg = serverPreferences.getConfig()
    val opId = UUID.randomUUID().toString()
    val payload = JSONObject().apply {
      put("operation_id", opId)
      put("reason", reason.ifBlank { "Entrada almacén" })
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
      false // not queued offline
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
        true // queued offline
      } else {
        throw (err ?: IllegalStateException("Error al registrar entrada"))
      }
    }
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

  suspend fun openShift(
    registerId: Long,
    openingCashCents: Long,
    notes: String,
  ): Result<ServerShiftOpenResponse> = runCatching {
    val cfg = serverPreferences.getConfig()
    val resp = apiClient.openShift(
      baseUrl = cfg.serverBaseUrl,
      token = cfg.authToken,
      registerId = registerId,
      openingCashCents = openingCashCents,
      notes = notes,
    ).getOrThrow()
    val now = System.currentTimeMillis()
    serverPreferences.saveActiveShift(resp.shiftId, resp.registerId, now, openingCashCents)
    repository.upsertSyncedWorkShift(
      shiftId = resp.shiftId,
      username = cfg.username,
      openingCashCents = openingCashCents,
      openedAt = now,
      notes = notes,
    )
    if (resp.openingInventory.isNotEmpty()) {
      _myAssignedStock.value = resp.openingInventory
    }
    apiClient.getMyInventory(cfg.serverBaseUrl, cfg.authToken).onSuccess { items ->
      _myAssignedStock.value = items.associate { it.productId to it.quantity }
    }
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

  suspend fun postSale(
    lines: List<SaleCartLine>,
    customerName: String,
    paymentMethod: PaymentMethod,
    amountPaidCents: Long,
    discountCents: Long,
    notes: String,
    paymentAccountId: Long?,
  ): Result<Pair<ServerSaleCreateResponse?, Boolean>> = runCatching {
    val cfg = serverPreferences.getConfig()
    val opId = UUID.randomUUID().toString()
    val payload = JSONObject().apply {
      put("client_operation_id", opId)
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
      apiClient.getMyInventory(cfg.serverBaseUrl, cfg.authToken).onSuccess { items ->
        _myAssignedStock.value = items.associate { it.productId to it.quantity }
      }
      apiClient.getSales(cfg.serverBaseUrl, cfg.authToken).onSuccess {
        repository.replaceSyncedSales(it)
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
            createdAt = System.currentTimeMillis(),
          )
        )
        val next = _myAssignedStock.value.toMutableMap()
        lines.forEach { line ->
          next[line.productId] = ((next[line.productId] ?: 0.0) - line.quantity).coerceAtLeast(0.0)
        }
        _myAssignedStock.value = next
        _connectionStatus.value = ServerConnectionStatus.RECONNECTING
        null to true
      } else {
        throw (err ?: IllegalStateException("No se pudo registrar la venta"))
      }
    }
  }

  suspend fun postExpense(
    category: String,
    concept: String,
    amountCents: Long,
    paymentMethod: PaymentMethod,
    notes: String,
  ): Result<Boolean> = runCatching {
    val cfg = serverPreferences.getConfig()
    val opId = UUID.randomUUID().toString()
    val payload = JSONObject().apply {
      put("client_operation_id", opId)
      put("category", category)
      put("concept", concept.trim())
      put("amount_cents", amountCents)
      put("payment_method", paymentMethod.label)
      put("notes", notes.trim())
    }.toString()

    val res = apiClient.postExpenseRaw(cfg.serverBaseUrl, cfg.authToken, payload)
    if (res.isSuccess) {
      apiClient.getExpenses(cfg.serverBaseUrl, cfg.authToken).onSuccess {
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

  suspend fun createUser(
    username: String,
    displayName: String,
    password: String,
    roleCode: String,
  ): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.createUser(cfg.serverBaseUrl, cfg.authToken, username, displayName, password, roleCode).getOrThrow()
    apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken).onSuccess { users ->
      _serverUsers.value = users
      repository.upsertSyncedUsers(users)
    }
  }

  suspend fun updateUserRole(userId: Long, roleCode: String): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.updateUserRole(cfg.serverBaseUrl, cfg.authToken, userId, roleCode).getOrThrow()
    pullAll().getOrElse {
      apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken).onSuccess { users ->
        _serverUsers.value = users
        repository.upsertSyncedUsers(users)
      }
    }
  }

  suspend fun resetUserCredentials(userId: Long, newPassword: String): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.resetUserCredentials(cfg.serverBaseUrl, cfg.authToken, userId, newPassword).getOrThrow()
    apiClient.getUsers(cfg.serverBaseUrl, cfg.authToken).onSuccess { users ->
      _serverUsers.value = users
      repository.upsertSyncedUsers(users)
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
    val id = apiClient.createCashRegister(cfg.serverBaseUrl, cfg.authToken, name, location, openingFloatCents).getOrThrow()
    apiClient.getCashRegisters(cfg.serverBaseUrl, cfg.authToken).onSuccess {
      _cashRegisters.value = it
    }
    id
  }

  suspend fun authorizeUserOnRegister(registerId: Long, userId: Long): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.authorizeUserOnRegister(cfg.serverBaseUrl, cfg.authToken, registerId, userId).getOrThrow()
  }

  suspend fun updateRolePermissions(roleId: Long, permissions: List<String>): Result<Unit> = runCatching {
    val cfg = serverPreferences.getConfig()
    apiClient.updateRolePermissions(cfg.serverBaseUrl, cfg.authToken, roleId, permissions).getOrThrow()
    pullAll().getOrElse {
      apiClient.getRoles(cfg.serverBaseUrl, cfg.authToken).onSuccess {
        _serverRoles.value = it
      }
    }
  }
}

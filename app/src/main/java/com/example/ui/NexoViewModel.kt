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
import com.example.core.NexoNotificationHelper
import com.example.core.PartialCutDraft
import com.example.core.ServerUiLabels
import com.example.core.TicketPrinter
import com.example.core.LocalImageStore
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
import com.example.data.local.PurchaseEntity
import com.example.data.local.PurchaseItemEntity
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
import com.example.data.remote.ServerCategoryDto
import com.example.data.remote.ServerConnectionStatus
import com.example.data.remote.ServerExpenseDto
import com.example.data.remote.ServerFinalizeCountResponse
import com.example.data.remote.ServerGlobalCycleDto
import com.example.data.remote.ServerGlobalCycleSummaryDto
import com.example.data.remote.ServerLowStockAlertDto
import com.example.data.remote.ServerOverviewDto
import com.example.data.remote.ServerPendingClosingsDto
import com.example.data.remote.ServerPermissionDto
import com.example.data.remote.ServerRoleDto
import com.example.data.remote.ServerSaleDto
import com.example.data.remote.ServerShiftAuditPreviewDto
import com.example.data.remote.ServerStoreDto
import com.example.data.remote.ServerStoreInventoryItemDto
import com.example.data.remote.ServerStoreShiftDto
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
    val avatarUrl: String = "",
    val assignedStoreIds: List<Long> = emptyList(),
    val userId: Long = 0L,
  ) : AuthGateState {
    val roleCode: String
      get() = ServerUiLabels.normalizeRoleCode(role)

    val isOwner: Boolean
      get() = if (isServerMode) roleCode == "OWNER" else !role.equals("SELLER", ignoreCase = true)

    val isWarehouse: Boolean
      get() = isServerMode && roleCode == "WAREHOUSE"

    val isAccountant: Boolean
      get() = isServerMode && roleCode == "ACCOUNTANT"

    val isSeller: Boolean
      get() = if (isServerMode) roleCode == "SELLER" else role.equals("SELLER", ignoreCase = true)

    val isAdmin: Boolean
      get() = isOwner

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
      if (isOwner) return true
      return when (roleCode) {
        "WAREHOUSE" -> code in setOf(
          "catalog.read",
          "catalog.write",
          "warehouse.read",
          "warehouse.write",
          "inventory.assign",
          "sync.use",
        )
        "SELLER" -> code in setOf(
          "catalog.read",
          "sales.create",
          "expenses.create",
          "cash.operate",
          "shifts.close.self",
          "reports.read.own",
          "sync.use",
        )
        "ACCOUNTANT" -> code in setOf(
          "catalog.read",
          "warehouse.read",
          "cash.close",
          "shifts.audit",
          "inventory.shrinkage",
          "sync.use",
        )
        else -> code in permissions
      }
    }
  }
}

data class NexoAppState(
  val authState: AuthGateState = AuthGateState.Loading,
  val config: BusinessConfigEntity? = null,
  val users: List<UserAccountEntity> = emptyList(),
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
  val authToken: String = "",
  val connectionStatus: ServerConnectionStatus = ServerConnectionStatus.DISCONNECTED,
  val isSyncing: Boolean = false,
  val isScanningLan: Boolean = false,
  val discoveredServers: List<DiscoveredLanServer> = emptyList(),
  val pendingSyncCount: Int = 0,
  val warehouseStockByProductId: Map<Long, Double> = emptyMap(),
  val myAssignedStockByProductId: Map<Long, Double> = emptyMap(),
  val cashRegisters: List<ServerCashRegisterDto> = emptyList(),
  val activeRegisterId: Long? = null,
  val stores: List<ServerStoreDto> = emptyList(),
  val activeStoreId: Long? = null,
  val assignedStoreIds: List<Long> = emptyList(),
  val currentAvatarUrl: String = "",
  val currentUserId: Long = 0L,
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
  val serverOverview: ServerOverviewDto? = null,
  val lastSyncError: String? = null,
) {
  private val authUser: AuthGateState.Authenticated? get() = authState as? AuthGateState.Authenticated
  val isSeller: Boolean get() = authUser?.isSeller == true
  val isOwner: Boolean get() = authUser?.isOwner ?: true
  val isWarehouse: Boolean get() = authUser?.isWarehouse == true
  val isAccountant: Boolean get() = authUser?.isAccountant == true
  val isAdmin: Boolean get() = authUser?.isAdmin ?: true
  fun hasPermission(code: String): Boolean = authUser?.hasPermission(code) == true

  val activeStore: ServerStoreDto?
    get() {
      val visible = if (isSeller && assignedStoreIds.isNotEmpty()) {
        stores.filter { it.id in assignedStoreIds }
      } else {
        stores
      }
      return visible.firstOrNull { it.id == activeStoreId }
        ?: visible.firstOrNull { it.isActive }
        ?: visible.firstOrNull()
    }

  val activeStoreStockByProductId: Map<Long, Double>
    get() {
      val stId = activeStore?.id ?: activeStoreId
      return if (stId != null) {
        storeInventoryByStoreId[stId] ?: myAssignedStockByProductId
      } else {
        myAssignedStockByProductId
      }
    }

  val canSell: Boolean get() = if (isServerMode) isOwner || isSeller else hasPermission("sales.create")
  val canCreateExpense: Boolean get() = if (isServerMode) isOwner || isSeller else hasPermission("expenses.create")
  val canOperateCash: Boolean get() = if (isServerMode) isOwner || isSeller else hasPermission("cash.operate")
  val canCloseSelfShift: Boolean get() = if (isServerMode) isOwner || isSeller || isAccountant else (!isServerMode && isAdmin)
  val canCloseGlobal: Boolean get() = if (isServerMode) isOwner else (!isServerMode && isAdmin)
  val canAuditClosing: Boolean get() = isServerMode && (isOwner || isAccountant)
  val canManageStores: Boolean get() = if (isServerMode) isOwner else isAdmin
  val canReadCatalog: Boolean get() = if (isServerMode) authUser != null else true
  val canManageCatalog: Boolean get() = if (isServerMode) isOwner || isWarehouse else (!isServerMode && isAdmin)
  val canReadWarehouse: Boolean get() = if (isServerMode) isOwner || isWarehouse || isAccountant else (!isServerMode && isAdmin)
  val canWriteWarehouse: Boolean get() = if (isServerMode) isOwner || isWarehouse else (!isServerMode && isAdmin)
  val canAssignInventory: Boolean get() = if (isServerMode) isOwner || isWarehouse else (!isServerMode && isAdmin)
  val canRecordShrinkage: Boolean get() = if (isServerMode) (isOwner || isWarehouse || isAccountant) else (!isServerMode && isAdmin)
  val canManageUsers: Boolean get() = if (isServerMode) isOwner else (!isServerMode && isAdmin)
  val canManageRoles: Boolean get() = false
  val canReadAllReports: Boolean get() = if (isServerMode) isOwner else (!isServerMode && isAdmin)
  val canViewInventoryTab: Boolean get() = if (isServerMode) isOwner || isWarehouse else (!isServerMode && isAdmin)
  val canViewFinanceTab: Boolean get() = if (isServerMode) isOwner || isWarehouse || isSeller else true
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
  private val pdfGenerator: PdfGenerator,
  private val imageStore: LocalImageStore,
  private val appUpdateManager: AppUpdateManager? = null,
  private val syncManager: NexoSyncManager? = null,
) : ViewModel() {

  init {
    viewModelScope.launch {
      runCatching { repository.syncObservedTime() }
      syncManager?.let { manager ->
        val cfg = runCatching { manager.sessionFlow.first() }.getOrNull()
        if (cfg != null && cfg.isAuthenticated && !cfg.pendingInitialSetup) {
          manager.startPeriodicSyncIfNeeded()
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

  private val alertPrefsCombinedFlow = combine(
    repository.alertPrefsStateFlow,
    repository.systemNotificationsEnabledFlow,
    repository.notificationPermissionRequestedFlow,
    repository.workShiftsFlow,
  ) { alertPrefs, sysNotifEnabled, permRequested, shifts ->
    Quad(alertPrefs, sysNotifEnabled, permRequested, shifts)
  }

  private val runtimeMetaFlow = combine(
    repository.archivedProductsFlow,
    repository.alertedLowStockIdsFlow,
    alertPrefsCombinedFlow,
  ) { archived, alertedIds, alertQuad ->
    Quad(
      archived,
      alertedIds,
      alertQuad.first,
      Triple(alertQuad.second, alertQuad.third, alertQuad.fourth),
    )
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
      Penta(wh, mine, regs, ops, err)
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
    val v2StoresAndStock = combine(
      syncManager.stores,
      syncManager.serverCategories,
      syncManager.storeInventoryByStoreId,
      syncManager.lowStockAlerts,
    ) { stores, cats, storeInv, lowStock ->
      Quad(stores, cats, storeInv, lowStock)
    }
    val v2CyclesAndClosing = combine(
      syncManager.currentCycle,
      syncManager.currentStoreShift,
      syncManager.pendingClosings,
      syncManager.lastClosedCycleSummary,
    ) { cycle, shift, pending, summary ->
      Quad(cycle, shift, pending, summary)
    }
    val v2Ledger = combine(
      syncManager.serverSales,
      syncManager.serverExpenses,
      syncManager.serverPurchases,
    ) { sales, expenses, purchases ->
      Triple(sales, expenses, purchases)
    }
    val v2CyclesAndLedger = combine(v2CyclesAndClosing, v2Ledger) { cycles, ledger ->
      cycles to ledger
    }
    combine(core, stockAndCash, adminData, v2StoresAndStock, v2CyclesAndLedger) { c, sc, ad, v2s, v2cl ->
      val v2c = v2cl.first
      val v2l = v2cl.second
      c.copy(
        warehouseStockByProductId = sc.first,
        myAssignedStockByProductId = sc.second,
        cashRegisters = sc.third,
        pendingOpsCount = sc.fourth.size,
        pendingOperations = sc.fourth,
        lastSyncError = sc.fifth,
        serverUsers = ad.first,
        serverRoles = ad.second,
        serverPermissions = ad.third,
        serverAssignments = ad.fourth,
        serverOverview = ad.fifth,
        stores = v2s.first,
        serverCategories = v2s.second,
        storeInventoryByStoreId = v2s.third,
        lowStockAlerts = v2s.fourth,
        currentCycle = v2c.first,
        currentStoreShift = v2c.second,
        pendingClosings = v2c.third,
        lastClosedCycleSummary = v2c.fourth,
        serverSales = v2l.first,
        serverExpenses = v2l.second,
        serverPurchases = v2l.third,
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
          avatarUrl = session.avatarUrl,
          assignedStoreIds = session.assignedStoreIds,
          userId = session.userId,
        )
      }
    } else {
      val activeAccount = loggedUser?.let { uname ->
        users.firstOrNull { it.username.equals(uname, ignoreCase = true) && it.isActive }
      }
      val loginHint = users.firstOrNull {
        (it.role.equals("OWNER", ignoreCase = true) || it.role.equals("ADMIN", ignoreCase = true)) && it.isActive
      }?.username
        ?: users.firstOrNull { it.isActive }?.username
        ?: "admin"
      when {
        loggedUser.isNullOrBlank() || activeAccount == null ->
          AuthGateState.NeedsLogin(
            businessName = config?.businessName ?: "Nexo Contable Pro",
            ownerName = config?.ownerName ?: "",
            usernameHint = loginHint,
          )
        else -> AuthGateState.Authenticated(
          username = activeAccount.username,
          role = activeAccount.role,
          displayName = activeAccount.displayName.ifBlank { activeAccount.username },
          permissions = emptyList(),
          isServerMode = false,
        )
      }
    }

    val cashSummary = repository.computeCashSummary(fin.fourth)
    val mergedSales = if (inServerMode && srv.pendingOperations.isNotEmpty()) {
      val productsById = base.third.associateBy { it.id }
      val syncedOpIds = fin.first.map { it.sale.clientOperationId }.toSet()
      val currencyCode = config?.currencyCode ?: "CUP"
      val currencySymbol = config?.currencySymbol ?: "CUP "
      val pendingSales = srv.pendingOperations.mapNotNull { op ->
        if (op.operationType != "SALE" || op.operationId in syncedOpIds) return@mapNotNull null
        val obj = runCatching { org.json.JSONObject(op.payloadJson) }.getOrNull() ?: return@mapNotNull null
        val syntheticSaleId = -kotlin.math.abs(op.operationId.hashCode().toLong()).let { if (it == 0L) 1L else it }
        val discount = obj.optLong("discount_cents", 0L)
        val paid = obj.optLong("amount_paid_cents", 0L)
        val method = obj.optString("payment_method", PaymentMethod.CASH.label)
        val cust = obj.optString("customer_name", "")
        val notes = obj.optString("notes", "")
        val rawItems = obj.optJSONArray("items")
        val itemsList = buildList {
          if (rawItems != null) {
            for (idx in 0 until rawItems.length()) {
              val itemObj = rawItems.optJSONObject(idx) ?: continue
              val pid = itemObj.optLong("product_id", 0L)
              val qty = itemObj.optDouble("quantity", 0.0)
              val prod = productsById[pid]
              val unitPrice = prod?.salePriceCents ?: 0L
              val unitCost = prod?.costPriceCents ?: 0L
              add(
                SaleItemEntity(
                  id = syntheticSaleId * 100L - (idx + 1L),
                  saleId = syntheticSaleId,
                  productId = pid,
                  productCodeSnapshot = prod?.code ?: "#$pid",
                  productNameSnapshot = prod?.name ?: "Producto #$pid",
                  quantity = qty,
                  unitPriceCents = unitPrice,
                  unitCostCents = unitCost,
                  lineTotalCents = kotlin.math.round(unitPrice * qty).toLong(),
                  lineCostCents = kotlin.math.round(unitCost * qty).toLong(),
                )
              )
            }
          }
        }
        val subtotal = itemsList.sumOf { it.lineTotalCents }
        val totalCost = itemsList.sumOf { it.lineCostCents }
        val total = (subtotal - discount).coerceAtLeast(0L)
        val change = (paid - total).coerceAtLeast(0L)
        SaleWithItems(
          sale = SaleEntity(
            id = syntheticSaleId,
            receiptNumber = "PENDIENTE-${op.operationId.take(6).uppercase()}",
            clientOperationId = op.operationId,
            customerName = cust,
            currencyCode = currencyCode,
            currencySymbol = currencySymbol,
            subtotalCents = subtotal,
            discountCents = discount,
            totalCents = total,
            totalCostCents = totalCost,
            grossProfitCents = total - totalCost,
            paymentMethod = method,
            paymentAccountId = obj.optLong("payment_account_id", 0L).takeIf { it > 0L },
            amountPaidCents = paid,
            changeCents = change,
            notes = ("[Pendiente de sincronizar] $notes").trim(),
            performedBy = session.username,
            timestamp = op.createdAt,
            shiftId = session.activeShiftId,
          ),
          items = itemsList,
        )
      }
      pendingSales + fin.first
    } else {
      fin.first
    }

    NexoAppState(
      authState = authState,
      config = config,
      users = users,
      products = base.third,
      movements = base.fourth,
      sales = mergedSales,
      purchases = if (inServerMode) srv.serverPurchases else fin.second,
      expenses = fin.third,
      cashMovements = fin.fourth,
      cashSummary = cashSummary,
      paymentAccounts = aud.first,
      cashDenominations = aud.second,
      cashAudits = aud.third,
      inventoryAudits = aud.fourth,
      savedCategories = aud.fifth,
      archivedProducts = runtimeMeta.first,
      alertedLowStockIds = runtimeMeta.second,
      alertPrefsState = runtimeMeta.third,
      systemNotificationsEnabled = runtimeMeta.fourth.first,
      notificationPermissionRequested = runtimeMeta.fourth.second,
      workShifts = runtimeMeta.fourth.third,
      isServerMode = inServerMode,
      serverBaseUrl = session.serverBaseUrl,
      authToken = session.authToken,
      connectionStatus = srv.connectionStatus,
      isSyncing = srv.isSyncing,
      isScanningLan = srv.isScanningLan,
      discoveredServers = srv.discoveredServers,
      pendingSyncCount = srv.pendingOpsCount,
      warehouseStockByProductId = srv.warehouseStockByProductId,
      myAssignedStockByProductId = srv.myAssignedStockByProductId,
      cashRegisters = srv.cashRegisters,
      activeRegisterId = session.activeRegisterId,
      stores = srv.stores,
      activeStoreId = session.activeStoreId,
      assignedStoreIds = session.assignedStoreIds,
      currentAvatarUrl = session.avatarUrl,
      currentUserId = session.userId,
      serverCategories = srv.serverCategories,
      storeInventoryByStoreId = srv.storeInventoryByStoreId,
      lowStockAlerts = srv.lowStockAlerts,
      currentCycle = srv.currentCycle,
      currentStoreShift = srv.currentStoreShift,
      pendingClosings = srv.pendingClosings,
      lastClosedCycleSummary = srv.lastClosedCycleSummary,
      serverUsers = srv.serverUsers,
      serverRoles = srv.serverRoles,
      serverPermissions = srv.serverPermissions,
      serverAssignments = srv.serverAssignments,
      serverSales = srv.serverSales,
      serverExpenses = srv.serverExpenses,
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
  private var transferDialogOpen: Boolean = false

  private val _scannedTransferCode = MutableStateFlow<String?>(null)
  val scannedTransferCode: StateFlow<String?> = _scannedTransferCode.asStateFlow()

  fun setPurchaseEntryDialogOpen(open: Boolean) {
    purchaseEntryDialogOpen = open
    if (!open) _scannedProductCode.value = null
  }

  fun setTransferDialogOpen(open: Boolean) {
    transferDialogOpen = open
    if (!open) _scannedTransferCode.value = null
  }

  fun clearScannedProductCode() {
    _scannedProductCode.value = null
  }

  fun clearScannedTransferCode() {
    _scannedTransferCode.value = null
  }

  fun setCurrentRoute(route: String) {
    currentRoute = route
  }

  /** Procesa un código leído por la pistola OTG (HID). */
  fun handleHardwareScan(code: String) {
    val st = appState.value
    if (st.authState !is AuthGateState.Authenticated) return
    val cleanCode = code.trim()
    if (cleanCode.isEmpty()) return
    val product = st.products.firstOrNull {
      it.code.equals(cleanCode, ignoreCase = true)
    }
    if (product != null) {
      when (currentRoute) {
        "sales" -> {
          if (st.canSell || !st.isServerMode) {
            notify("Producto: ${product.name}")
            addToSaleCart(product)
          }
        }
        "inventory" -> {
          if (transferDialogOpen) {
            notify("Transferir: ${product.name}")
            _scannedTransferCode.value = cleanCode
          } else if (st.canViewInventoryTab || st.canManageCatalog || !st.isServerMode) {
            notify("Producto: ${product.name}")
            _scannedInventoryProduct.value = product
          }
        }
        "shift_close" -> {
          if (st.canCloseSelfShift || st.canAuditClosing || !st.isServerMode) {
            notify("Producto: ${product.name}")
            _scannedCloseProduct.value = product
          }
        }
        "finance" -> {
          if (purchaseEntryDialogOpen) {
            notify("Producto: ${product.name}")
            _scannedProductCode.value = cleanCode
          }
        }
      }
    } else {
      when (currentRoute) {
        "finance" -> {
          if (purchaseEntryDialogOpen) {
            _scannedProductCode.value = cleanCode
          }
        }
        "inventory" -> {
          if (transferDialogOpen) {
            _scannedTransferCode.value = cleanCode
          } else {
            notify("Código $cleanCode no encontrado")
          }
        }
        else -> notify("Código $cleanCode no encontrado")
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

  private val _lastCompletedTransfer = MutableStateFlow<ServerAssignmentDto?>(null)
  val lastCompletedTransfer: StateFlow<ServerAssignmentDto?> = _lastCompletedTransfer.asStateFlow()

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

  fun onNetworkAvailable() {
    val manager = syncManager ?: return
    if (!appState.value.isServerMode) return
    viewModelScope.launch {
      manager.onNetworkAvailable()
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
    assignedStoreIds: List<Long> = emptyList(),
    onSuccess: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.createOnboardingWorker(displayName, username, password, roleCode, assignedStoreIds)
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
    if (!appState.value.isAdmin) {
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
    assignedStoreIds: List<Long> = emptyList(),
    onDone: () -> Unit = {},
  ) {
    if (!requirePermission("users.manage", "Crear usuarios")) return
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          syncManager.createUser(username, displayName, password, roleCode, assignedStoreIds)
            .onSuccess {
              notify("Usuario $displayName (${ServerUiLabels.roleSpanishName(roleCode)}) creado")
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

  fun updateServerUser(
    userId: Long,
    displayName: String? = null,
    username: String? = null,
    roleCode: String? = null,
    isActive: Boolean? = null,
    assignedStoreIds: List<Long>? = null,
    onDone: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (!appState.value.canManageUsers) {
      notify("Solo el dueño puede modificar usuarios.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.updateUser(userId, displayName, username, roleCode, isActive, assignedStoreIds)
          .onSuccess {
            notify("Usuario actualizado")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo actualizar el usuario") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun deleteServerUser(userId: Long, onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.canManageUsers) {
      notify("Solo el dueño puede eliminar usuarios.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.deleteUser(userId)
          .onSuccess { msg ->
            notify(msg)
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo eliminar el usuario") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun uploadUserAvatarFromUri(userId: Long, uri: Uri, onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val base64 = imageStore.encodeUriToAvatarBase64(uri).getOrElse {
          notify(it.message ?: "No se pudo procesar la foto")
          return@launch
        }
        manager.uploadUserAvatar(userId, base64)
          .onSuccess {
            notify("Foto de perfil actualizada")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo subir la foto") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun updateServerUserRole(userId: Long, roleCode: String, onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.canManageUsers) return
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
    if (!appState.value.canManageCatalog && !appState.value.isAdmin) {
      notify("No tienes permiso para gestionar categorías.")
      return
    }
    val caller = currentAuthUsername()
    viewModelScope.launch {
      if (appState.value.isServerMode && syncManager != null) {
        syncManager.createCategory(name)
          .onSuccess {
            notify("Categoría '${it.name}' guardada")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo crear la categoría") }
      } else {
        repository.addSavedCategory(name, callerUsername = caller)
          .onSuccess {
            notify("Categoría '${name.trim()}' guardada")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo crear la categoría") }
      }
    }
  }

  fun renameCategory(oldName: String, newName: String, onDone: () -> Unit = {}) {
    if (!appState.value.canManageCatalog && !appState.value.isAdmin) {
      notify("No tienes permiso para gestionar categorías.")
      return
    }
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
    if (!appState.value.canManageCatalog && !appState.value.isAdmin) {
      notify("No tienes permiso para gestionar categorías.")
      return
    }
    if (_isBusy.value) return
    val caller = currentAuthUsername()
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          val cat = appState.value.serverCategories.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
          if (cat != null && cat.id > 0L) {
            syncManager.deleteCategory(cat.id)
              .onSuccess { notify("Categoría eliminada"); onDone() }
              .onFailure { notify(it.message ?: "No se pudo eliminar la categoría") }
          } else {
            repository.removeCategory(name, callerUsername = caller)
              .onSuccess { notify("Categoría eliminada"); onDone() }
              .onFailure { notify(it.message ?: "No se pudo eliminar la categoría") }
          }
        } else {
          repository.removeCategory(name, callerUsername = caller)
            .onSuccess { notify("Categoría eliminada (productos movidos a General)"); onDone() }
            .onFailure { notify(it.message ?: "No se pudo eliminar la categoría") }
        }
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
    if (!appState.value.canManageCatalog) {
      notify("No tienes permiso para gestionar productos.")
      return
    }
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          val localFilePath = imagePath?.takeIf { it.isNotBlank() && File(it).exists() && File(it).isFile }
          val imgBytes = localFilePath?.let { imageStore.readFileBytes(it) }
          val imgB64 = localFilePath?.let { imageStore.encodeFileToBase64(it) }
          if (existingId != null) {
            val removeImg = imagePath == null && !keepExistingImageWhenNull
            syncManager.updateProduct(
              productId = existingId,
              code = code,
              name = name,
              description = description,
              category = category,
              costPriceCents = costPriceCents,
              salePriceCents = salePriceCents,
              minStock = minStock,
              localImagePath = localFilePath ?: imagePath,
              imageBytes = imgBytes,
              imageBase64 = imgB64,
              removeImage = removeImg,
            ).onSuccess {
              notify("Producto actualizado en el servidor")
              onSaved()
            }.onFailure {
              notify(it.message ?: "Error actualizando producto en servidor")
            }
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
              localImagePath = localFilePath ?: imagePath,
              imageBytes = imgBytes,
              imageBase64 = imgB64,
            ).onSuccess {
              notify("Producto registrado en Almacén General")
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
    if (!appState.value.canAssignInventory) {
      notify("No tienes permiso para transferir inventario.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.postAssignment(sellerUserId, items, notes)
          .onSuccess { queuedOffline ->
            notify(if (queuedOffline) "Asignación guardada en cola offline" else "Inventario asignado")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo asignar el inventario") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun postInventoryTransfer(
    fromStoreId: Long?,
    toStoreId: Long,
    items: List<Pair<Long, Double>>,
    notes: String,
    onDone: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (!appState.value.canAssignInventory) {
      notify("No tienes permiso para transferir mercancía.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.postTransfer(fromStoreId, toStoreId, items, notes)
          .onSuccess { (assignment, queuedOffline) ->
            if (assignment != null) {
              _lastCompletedTransfer.value = assignment
            }
            notify(if (queuedOffline) "Transferencia guardada sin conexión (pendiente)" else "Mercancía transferida correctamente")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo completar la transferencia") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun openTransferReceipt(assignment: ServerAssignmentDto) {
    _lastCompletedTransfer.value = assignment
  }

  fun dismissTransferReceipt() {
    _lastCompletedTransfer.value = null
  }

  fun printTransferTicket(assignment: ServerAssignmentDto) {
    val st = appState.value
    val config = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        TicketPrinter(mac, widthMm, encoding).printTransfer(
          assignment = assignment,
          config = config,
          products = st.products,
          stores = st.stores,
        )
          .onSuccess { notify("Ticket de transferencia enviado a la impresora") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun shareTransferPdf(assignment: ServerAssignmentDto) {
    val st = appState.value
    val cfg = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateTransferReceiptPdf(assignment, st.stores, st.products, cfg)
          pdfGenerator.sharePdf(file, "Compartir transferencia #${assignment.id}")
        }.onFailure { notify("No se pudo generar el PDF de transferencia: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveTransferPdfToUri(context: Context, uri: Uri, assignment: ServerAssignmentDto) {
    val st = appState.value
    val cfg = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val file = pdfGenerator.generateTransferReceiptPdf(assignment, st.stores, st.products, cfg)
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
          } ?: error("No se pudo abrir la ubicación elegida")
        }
        notify("PDF de transferencia guardado correctamente")
      } catch (e: Exception) {
        notify("No se pudo guardar el PDF: ${e.message}")
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printTransferPdf(activityContext: Context, assignment: ServerAssignmentDto) {
    val st = appState.value
    val cfg = st.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateTransferReceiptPdf(assignment, st.stores, st.products, cfg)
          pdfGenerator.printPdf(activityContext, file, "Transferencia #${assignment.id}")
        }.onFailure { notify("No se pudo imprimir el PDF: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun postInventoryShrinkage(
    storeId: Long?,
    productId: Long,
    quantity: Double,
    reason: String,
    shiftId: Long? = null,
    onDone: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (!appState.value.canRecordShrinkage) {
      notify("No tienes permiso para registrar mermas.")
      return
    }
    if (_isBusy.value) return
    val resolvedShiftId = shiftId
      ?: manager.currentStoreShift.value?.takeIf { storeId == null || it.storeId == storeId }?.id
      ?: manager.pendingClosings.value?.shifts?.firstOrNull { storeId == null || it.storeId == storeId }?.id
      ?: activeShift.value?.id
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.postShrinkage(storeId, productId, quantity, reason, shiftId = resolvedShiftId)
          .onSuccess {
            val targetLabel = storeId?.let { id ->
              appState.value.stores.firstOrNull { it.id == id }?.name ?: "Tienda #$id"
            } ?: "Almacén General"
            notify("Merma registrada en $targetLabel")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo registrar la merma") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun selectActiveStore(storeId: Long) {
    val manager = syncManager ?: return
    viewModelScope.launch {
      manager.selectActiveStore(storeId)
        .onSuccess {
          val updatedStock = appState.value.storeInventoryByStoreId[storeId] ?: emptyMap()
          reconcileSaleCartsWithStock(updatedStock)
        }
        .onFailure { notify(it.message ?: "No se pudo cambiar de tienda") }
    }
  }

  fun createStore(name: String, code: String = "", location: String = "", onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.canManageStores) {
      notify("Solo el dueño puede crear tiendas.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.createStore(name, code, location)
          .onSuccess {
            notify("Tienda '${it.name}' creada")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo crear la tienda") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun updateStore(
    storeId: Long,
    name: String? = null,
    code: String? = null,
    location: String? = null,
    isActive: Boolean? = null,
    onDone: () -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (!appState.value.canManageStores) {
      notify("Solo el dueño puede editar tiendas.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.updateStore(storeId, name, code, location, isActive)
          .onSuccess {
            notify("Tienda actualizada")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo actualizar la tienda") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun deleteStore(storeId: Long, onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.canManageStores) {
      notify("Solo el dueño puede eliminar tiendas.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.deleteStore(storeId)
          .onSuccess {
            notify("Tienda eliminada")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo eliminar la tienda") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun assignUserToStore(storeId: Long, userId: Long, onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.canManageStores) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.assignUserToStore(storeId, userId)
          .onSuccess {
            notify("Vendedor asignado a la tienda")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo asignar el vendedor") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun removeUserFromStore(storeId: Long, userId: Long, onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.canManageStores) return
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.removeUserFromStore(storeId, userId)
          .onSuccess {
            notify("Vendedor quitado de la tienda")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo quitar el vendedor") }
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
    if (!appState.value.canManageCatalog && !appState.value.isAdmin) {
      notify("No tienes permiso para crear productos.")
      return
    }
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          val localFilePath = imagePath?.takeIf { it.isNotBlank() && File(it).exists() && File(it).isFile }
          val imgBytes = localFilePath?.let { imageStore.readFileBytes(it) }
          val imgB64 = localFilePath?.let { imageStore.encodeFileToBase64(it) }
          syncManager.createProduct(
            code = code,
            name = name,
            description = description,
            category = category,
            costPriceCents = costPriceCents,
            salePriceCents = salePriceCents,
            minStock = minStock,
            initialQuantity = initialStock,
            localImagePath = localFilePath ?: imagePath,
            imageBytes = imgBytes,
            imageBase64 = imgB64,
          ).onSuccess { createdId ->
            val created = appState.value.products.firstOrNull {
              it.id == createdId || it.code.equals(code.trim(), ignoreCase = true)
            }
            if (created != null) {
              addToPurchaseCart(created, 1.0, created.costPriceCents)
              notify("Producto ${created.code} creado y agregado a la entrada")
              onCreated(created)
            } else {
              notify("Producto registrado en servidor")
            }
          }.onFailure {
            notify(it.message ?: "No se pudo crear el producto en el servidor")
          }
        } else {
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
    if (!appState.value.isAdmin && !appState.value.canManageCatalog) {
      notify("Cambiar precios solo está disponible para el administrador o almacenero.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canManageCatalog) {
      notify("Archivar o reactivar productos solo está disponible para el administrador o almacenero.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canWriteWarehouse) {
      notify("Ajustar inventario solo está disponible para el administrador o almacenero.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canAuditClosing) {
      notify("Registrar bajas solo está disponible para el administrador o contador.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canWriteWarehouse) {
      notify("Movimientos de inventario solo está disponible para el administrador o almacenero.")
      return
    }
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
    shiftIds: Set<Long> = emptySet(),
  ) {
    viewModelScope.launch {
      repository.markAlertsSeen(outIds, lowIds, shiftIds)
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

  fun dismissShiftAlert(shiftIds: Set<Long>, context: Context? = null) {
    viewModelScope.launch {
      repository.dismissShiftAlerts(shiftIds)
      context?.let { NexoNotificationHelper.cancelAlert(it, NexoNotificationHelper.NOTIF_ID_SHIFT_DISCREPANCY) }
    }
  }

  fun dismissAllDashboardAlerts(
    outIds: Set<Long>,
    lowIds: Set<Long>,
    shiftIds: Set<Long> = emptySet(),
    context: Context? = null,
  ) {
    viewModelScope.launch {
      repository.dismissAllAlerts(outIds, lowIds, shiftIds)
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

  private var lastNotifiedCycleAlertKey: String? = null
  private var lastNotifiedPendingCountKey: String? = null
  private var lastNotifiedServerLowStockKey: String? = null

  fun syncSystemNotifications(context: Context) {
    val st = appState.value
    if (st.authState !is AuthGateState.Authenticated || st.config == null) return
    val outProducts = st.products.filter { it.stock <= 0.0 }
    val lowProducts = st.products.filter { it.stock > 0.0 && it.stock <= it.minStock }
    val activeOutIds = outProducts.map { it.id }.toSet()
    val activeLowIds = lowProducts.map { it.id }.toSet()
    val shiftAlerts = if (st.isAdmin) extractDiscrepantShiftAlerts(st.workShifts, st.users) else emptyList()
    val activeShiftIds = shiftAlerts.map { it.shiftId }.toSet()

    val cycle = st.currentCycle
    val storeShift = st.currentStoreShift
    val isCycleClosing = st.isServerMode && (
      cycle?.status.equals("CLOSING", ignoreCase = true) ||
        storeShift?.status.equals("CLOSING_GRACE", ignoreCase = true)
      )
    val waitingShifts = if (st.isServerMode && (st.isAccountant || st.isOwner)) {
      st.pendingClosings?.shifts.orEmpty().filter { it.status.equals("WAITING_COUNT", ignoreCase = true) }
    } else {
      emptyList()
    }
    val serverLow = if (st.isServerMode && (st.isOwner || st.isWarehouse)) st.lowStockAlerts else emptyList()

    viewModelScope.launch {
      repository.pruneRecoveredAlertStates(activeOutIds, activeLowIds, activeShiftIds)
      if (activeOutIds.isEmpty()) {
        NexoNotificationHelper.cancelAlert(context, NexoNotificationHelper.NOTIF_ID_OUT_OF_STOCK)
      }
      if (activeLowIds.isEmpty() && serverLow.isEmpty()) {
        lastNotifiedServerLowStockKey = null
        NexoNotificationHelper.cancelAlert(context, NexoNotificationHelper.NOTIF_ID_LOW_STOCK)
      }
      if (activeShiftIds.isEmpty() || st.isSeller) {
        NexoNotificationHelper.cancelAlert(context, NexoNotificationHelper.NOTIF_ID_SHIFT_DISCREPANCY)
      }
      if (!isCycleClosing) {
        lastNotifiedCycleAlertKey = null
        NexoNotificationHelper.cancelAlert(context, NexoNotificationHelper.NOTIF_ID_CYCLE_CLOSING)
      }
      if (waitingShifts.isEmpty()) {
        lastNotifiedPendingCountKey = null
        NexoNotificationHelper.cancelAlert(context, NexoNotificationHelper.NOTIF_ID_PENDING_COUNTS)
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
      } else if (activeLowIds.isEmpty() && serverLow.isNotEmpty()) {
        val key = serverLow.map { "${it.storeId}:${it.productId}:${it.quantity}" }.sorted().joinToString("|")
        if (key != lastNotifiedServerLowStockKey) {
          lastNotifiedServerLowStockKey = key
          val sample = serverLow.take(3).joinToString(", ") { "${it.name} en ${it.storeName}" }
          val extra = if (serverLow.size > 3) " y ${serverLow.size - 3} más" else ""
          NexoNotificationHelper.postAlert(
            context = context,
            notificationId = NexoNotificationHelper.NOTIF_ID_LOW_STOCK,
            title = "${serverLow.size} producto(s) con stock bajo en tiendas",
            message = "$sample$extra.",
          )
        }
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
      if (isCycleClosing) {
        val cycleKey = "${cycle?.id}:${cycle?.status}:${storeShift?.id}:${storeShift?.status}"
        if (cycleKey != lastNotifiedCycleAlertKey) {
          lastNotifiedCycleAlertKey = cycleKey
          val msg = if (storeShift?.status.equals("CLOSING_GRACE", ignoreCase = true)) {
            "Tienes 5 minutos de gracia para terminar tus ventas en ${storeShift?.storeName?.ifBlank { "tu tienda" } ?: "tu tienda"} antes del conteo físico."
          } else {
            "La jornada #${cycle?.id ?: ""} entró en cierre. Completa los cobros pendientes."
          }
          NexoNotificationHelper.postAlert(
            context = context,
            notificationId = NexoNotificationHelper.NOTIF_ID_CYCLE_CLOSING,
            title = "Cierre de jornada en curso",
            message = msg,
          )
        }
      }
      if (waitingShifts.isNotEmpty()) {
        val pendingKey = waitingShifts.map { it.id }.sorted().joinToString(",")
        if (pendingKey != lastNotifiedPendingCountKey) {
          lastNotifiedPendingCountKey = pendingKey
          val storesText = waitingShifts.take(3).joinToString(", ") {
            it.storeName.ifBlank { "Tienda #${it.storeId}" }
          }
          val extra = if (waitingShifts.size > 3) " y ${waitingShifts.size - 3} más" else ""
          NexoNotificationHelper.postAlert(
            context = context,
            notificationId = NexoNotificationHelper.NOTIF_ID_PENDING_COUNTS,
            title = "${waitingShifts.size} tienda(s) esperando conteo físico",
            message = "$storesText$extra. Entra a Conteos para finalizar el cuadre.",
          )
        }
      }
      if (changed) {
        repository.updateNotifiedAlertSnapshot(activeOutIds, activeLowIds, activeShiftIds)
      }
    }
  }

  private fun effectiveSaleStock(product: ProductEntity): Double {
    return if (appState.value.isServerMode) {
      appState.value.activeStoreStockByProductId[product.id] ?: 0.0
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
            storeId = appState.value.activeStore?.id ?: appState.value.activeStoreId,
          ).onSuccess { (resp, queuedOffline) ->
            if (_saleCartTabs.value.size > 1) {
              closeSaleCart(_activeSaleCartIndex.value)
            } else {
              closeSaleCart(0)
            }
            val receiptNum = resp?.receiptNumber ?: "PENDIENTE-${now % 100000}"
            val resolvedTotal = resp?.totalCents ?: (subtotal - discountCents).coerceAtLeast(0L)
            val resolvedChange = resp?.changeCents ?: (amountPaidCents - resolvedTotal).coerceAtLeast(0L)
            val syncedServerSale = resp?.saleId?.let { createdId ->
              syncManager.serverSales.value.firstOrNull { it.id == createdId }
            }
            val syntheticSale = if (syncedServerSale != null) {
              SaleWithItems(
                sale = SaleEntity(
                  id = syncedServerSale.id,
                  receiptNumber = syncedServerSale.receiptNumber,
                  clientOperationId = syncedServerSale.clientOperationId,
                  customerName = syncedServerSale.customerName,
                  currencyCode = syncedServerSale.currencyCode,
                  currencySymbol = syncedServerSale.currencySymbol,
                  subtotalCents = syncedServerSale.subtotalCents,
                  discountCents = syncedServerSale.discountCents,
                  totalCents = syncedServerSale.totalCents,
                  totalCostCents = syncedServerSale.totalCostCents,
                  grossProfitCents = syncedServerSale.grossProfitCents,
                  paymentMethod = syncedServerSale.paymentMethod,
                  paymentAccountId = syncedServerSale.paymentAccountId,
                  paymentAccountLabel = syncedServerSale.paymentAccountLabel,
                  amountPaidCents = syncedServerSale.amountPaidCents,
                  changeCents = syncedServerSale.changeCents,
                  notes = syncedServerSale.notes,
                  performedBy = syncedServerSale.performedBy,
                  timestamp = syncedServerSale.timestamp,
                  shiftId = syncedServerSale.shiftId,
                  returnedCents = syncedServerSale.returnedCents,
                  returnedCostCents = syncedServerSale.returnedCostCents,
                  returnNotes = syncedServerSale.returnNotes,
                ),
                items = syncedServerSale.items.mapIndexed { idx, it ->
                  SaleItemEntity(
                    id = if (it.id > 0L) it.id else -(idx + 1L),
                    saleId = syncedServerSale.id,
                    productId = it.productId,
                    productCodeSnapshot = it.productCodeSnapshot,
                    productNameSnapshot = it.productNameSnapshot,
                    quantity = it.quantity,
                    unitPriceCents = it.unitPriceCents,
                    unitCostCents = it.unitCostCents,
                    lineTotalCents = it.lineTotalCents,
                    lineCostCents = it.lineCostCents,
                    returnedQuantity = it.returnedQuantity,
                  )
                },
              )
            } else {
              SaleWithItems(
                sale = SaleEntity(
                  id = resp?.saleId ?: -now,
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
                items = cartSnapshot.mapIndexed { idx, entry ->
                  val lineTot = kotlin.math.round(entry.product.salePriceCents * entry.quantity).toLong()
                  val lineCost = kotlin.math.round(entry.product.costPriceCents * entry.quantity).toLong()
                  SaleItemEntity(
                    id = -(idx + 1L),
                    saleId = resp?.saleId ?: -now,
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
            }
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
        if (appState.value.isServerMode && syncManager != null) {
          val saleWithItems = appState.value.sales.firstOrNull { it.sale.id == saleId }
            ?: _lastCompletedSale.value?.takeIf { it.sale.id == saleId }
          if (saleId <= 0L || saleWithItems?.sale?.receiptNumber?.startsWith("PENDIENTE-") == true) {
            notify("Esta venta está pendiente de sincronizar. Conéctate a la red primero.")
            return@launch
          }
          val serverSaleDto = syncManager.serverSales.value.firstOrNull { it.id == saleId }
          val serverItemIdsByPid = serverSaleDto?.items
            ?.filter { it.id > 0L && it.productId > 0L }
            ?.associate { it.productId to it.id }
            .orEmpty()
          val productsList = appState.value.products
          val itemsMap = saleWithItems?.items?.associateBy { it.id }.orEmpty()
          val itemsByProduct = saleWithItems?.items?.associateBy { it.productId }.orEmpty()
          val saleItemIdsByPid = mutableMapOf<Long, Long>()
          val mappedItems = returnLines.mapNotNull { line ->
            val matched = itemsMap[line.saleItemId] ?: itemsByProduct[line.saleItemId]
            val resolvedProductId = matched?.productId?.takeIf { it > 0L }
              ?: matched?.let { item ->
                productsList.firstOrNull { p ->
                  (item.productCodeSnapshot.isNotBlank() && p.code.equals(item.productCodeSnapshot, ignoreCase = true)) ||
                    (item.productNameSnapshot.isNotBlank() && p.name.equals(item.productNameSnapshot, ignoreCase = true))
                }?.id
              }
              ?: line.saleItemId.takeIf { it > 0L }
              ?: 0L
            if (resolvedProductId > 0L) {
              serverItemIdsByPid[resolvedProductId]?.let { authenticItemId ->
                saleItemIdsByPid[resolvedProductId] = authenticItemId
              }
            }
            if (resolvedProductId > 0L && line.quantity > 0.0) Triple(resolvedProductId, line.quantity, line.restockToSellable) else null
          }
          if (mappedItems.isEmpty()) {
            notify("Selecciona al menos un producto válido para devolver")
            return@launch
          }
          val resolvedStoreId = serverSaleDto?.storeId
            ?: appState.value.activeStore?.id
            ?: appState.value.activeStoreId
          syncManager.postSaleReturnWithRestock(
            saleId = saleId,
            itemsWithRestock = mappedItems,
            refundMethod = refundMethod.label,
            reason = reason,
            storeId = resolvedStoreId,
            saleItemIdsByProductId = saleItemIdsByPid,
          ).onSuccess {
            val refreshed = syncManager.serverSales.value.firstOrNull { it.id == saleId }
            if (refreshed != null && _lastCompletedSale.value?.sale?.id == saleId) {
              _lastCompletedSale.value = mapServerSaleToWithItems(refreshed)
            }
            notify("Devolución registrada en la tienda")
            onDone()
          }.onFailure {
            notify(it.message ?: "Error al registrar devolución en servidor")
          }
        } else {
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
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  private fun mapServerSaleToWithItems(refreshed: ServerSaleDto): SaleWithItems = SaleWithItems(
    sale = SaleEntity(
      id = refreshed.id,
      receiptNumber = refreshed.receiptNumber,
      clientOperationId = refreshed.clientOperationId,
      customerName = refreshed.customerName,
      currencyCode = refreshed.currencyCode,
      currencySymbol = refreshed.currencySymbol,
      subtotalCents = refreshed.subtotalCents,
      discountCents = refreshed.discountCents,
      totalCents = refreshed.totalCents,
      totalCostCents = refreshed.totalCostCents,
      grossProfitCents = refreshed.grossProfitCents,
      paymentMethod = refreshed.paymentMethod,
      paymentAccountId = refreshed.paymentAccountId,
      paymentAccountLabel = refreshed.paymentAccountLabel,
      amountPaidCents = refreshed.amountPaidCents,
      changeCents = refreshed.changeCents,
      notes = refreshed.notes,
      performedBy = refreshed.performedBy,
      timestamp = refreshed.timestamp,
      shiftId = refreshed.shiftId,
      returnedCents = refreshed.returnedCents,
      returnedCostCents = refreshed.returnedCostCents,
      returnNotes = refreshed.returnNotes,
    ),
    items = refreshed.items.mapIndexed { idx, it ->
      SaleItemEntity(
        id = if (it.id > 0L) it.id else (refreshed.id * 1000L + idx + 1L),
        saleId = refreshed.id,
        productId = it.productId,
        productCodeSnapshot = it.productCodeSnapshot,
        productNameSnapshot = it.productNameSnapshot,
        quantity = it.quantity,
        unitPriceCents = it.unitPriceCents,
        unitCostCents = it.unitCostCents,
        lineTotalCents = it.lineTotalCents,
        lineCostCents = it.lineCostCents,
        returnedQuantity = it.returnedQuantity,
      )
    },
  )

  fun dismissReceiptDialog() {
    _lastCompletedSale.value = null
  }

  fun openReceipt(sale: SaleWithItems) {
    _lastCompletedSale.value = sale
    if (appState.value.isServerMode && syncManager != null && sale.items.isEmpty() && sale.sale.id > 0L) {
      reloadSaleDetail(sale.sale.id)
    }
  }

  fun reloadSaleDetail(saleId: Long, onLoaded: (SaleWithItems?) -> Unit = {}) {
    val manager = syncManager ?: run {
      onLoaded(null)
      return
    }
    if (saleId <= 0L) {
      onLoaded(null)
      return
    }
    viewModelScope.launch {
      manager.loadSaleDetail(saleId)
        .onSuccess { detail ->
          if (detail != null) {
            val mapped = mapServerSaleToWithItems(detail)
            if (_lastCompletedSale.value?.sale?.id == saleId) {
              _lastCompletedSale.value = mapped
            }
            onLoaded(mapped)
          } else {
            notify("El servidor no devolvió líneas de productos para esta venta.")
            onLoaded(null)
          }
        }
        .onFailure {
          notify(it.message ?: "No se pudo cargar el detalle de la venta")
          onLoaded(null)
        }
    }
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
    if (!appState.value.canWriteWarehouse && !appState.value.isAdmin) {
      notify("No tienes permiso para registrar entradas de almacén.")
      return
    }
    if (_isBusy.value) return
    val cartSnapshot = _purchaseCart.value
    val lines = cartSnapshot.map { PurchaseCartLine(it.product.id, it.quantity, it.unitCostCents) }
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          if (lines.isEmpty()) {
            notify("Agrega al menos un producto a la entrada.")
            return@launch
          }
          val reasonText = buildString {
            val cleanSup = supplierName.trim()
            if (cleanSup.isNotEmpty()) append("Proveedor: $cleanSup")
            val cleanNotes = notes.trim()
            if (cleanNotes.isNotEmpty()) {
              if (isNotEmpty()) append(" • ")
              append(cleanNotes)
            }
            if (isEmpty()) append("Entrada de almacén general")
          }
          syncManager.postWarehouseReceipt(
            items = lines.map { it.productId to it.quantity },
            reason = reasonText,
          ).onSuccess { queuedOffline ->
            val now = System.currentTimeMillis()
            val syntheticTotal = cartSnapshot.sumOf { kotlin.math.round(it.unitCostCents * it.quantity).toLong() }
            val syntheticPurchase = PurchaseWithItems(
              purchase = PurchaseEntity(
                id = now,
                invoiceNumber = "ENT-${now % 100000}",
                clientOperationId = "srv-ent-$now",
                supplierName = supplierName.trim().ifBlank { "Almacén General" },
                totalCents = syntheticTotal,
                paymentMethod = paymentMethod.label,
                isPaid = true,
                notes = notes.trim(),
                performedBy = user,
                purchaseDate = purchaseDate,
                createdAt = now,
              ),
              items = cartSnapshot.mapIndexed { index, entry ->
                PurchaseItemEntity(
                  id = now + index + 1L,
                  purchaseId = now,
                  productId = entry.product.id,
                  productCodeSnapshot = entry.product.code,
                  productNameSnapshot = entry.product.name,
                  quantity = entry.quantity,
                  unitCostCents = entry.unitCostCents,
                  lineTotalCents = kotlin.math.round(entry.unitCostCents * entry.quantity).toLong(),
                )
              },
            )
            syncManager.recordServerPurchasePreview(syntheticPurchase)
            _lastCompletedPurchase.value = syntheticPurchase
            _purchaseCart.value = emptyList()
            notify(
              if (queuedOffline) "Entrada guardada sin conexión (pendiente de sincronizar)"
              else "Entrada al Almacén General registrada"
            )
            onDone()
          }.onFailure {
            notify(it.message ?: "No se pudo registrar la entrada en el servidor")
          }
        } else {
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
    scope: String = "STORE",
    storeId: Long? = null,
    onDone: () -> Unit,
  ) {
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          if (!appState.value.canCreateExpense && !appState.value.canAuditClosing) {
            notify("No tienes permiso para registrar gastos.")
            return@launch
          }
          val resolvedScope = if (appState.value.isOwner) scope else "STORE"
          val resolvedStoreId = if (resolvedScope == "STORE") {
            storeId ?: appState.value.activeStore?.id ?: appState.value.activeStoreId
          } else null
          syncManager.postExpense(
            category = category.label,
            concept = concept,
            amountCents = amountCents,
            paymentMethod = paymentMethod,
            notes = notes,
            scope = resolvedScope,
            storeId = resolvedStoreId,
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
    val defaultStoreId = appState.value.activeStore?.id
      ?: appState.value.stores.firstOrNull { it.isActive }?.id
      ?: appState.value.cashRegisters.firstOrNull { it.isActive }?.id
      ?: 1L
    openServerShift(defaultStoreId, openingCashCents, notes, onDone)
  }

  fun openServerShift(registerId: Long, openingCashCents: Long, notes: String, onDone: () -> Unit) {
    if (appState.value.isServerMode && !appState.value.isOwner) {
      notify("Solo el dueño puede abrir el turno de la tienda.")
      return
    }
    if (_isBusy.value) return
    val user = (appState.value.authState as? AuthGateState.Authenticated)?.username ?: "admin"
    viewModelScope.launch {
      _isBusy.value = true
      try {
        if (appState.value.isServerMode && syncManager != null) {
          syncManager.openShift(registerId, openingCashCents, notes)
            .onSuccess {
              val storeLabel = appState.value.stores.firstOrNull { st -> st.id == it.storeId }?.name ?: "Tienda #${it.storeId}"
              val msg = if (it.reused) {
                "Turno #${it.shiftId} continuado en $storeLabel (relevo activo)"
              } else {
                "Turno #${it.shiftId} abierto en $storeLabel"
              }
              notify(msg)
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

  fun openGlobalCycle(notes: String = "", onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.isOwner) {
      notify("Solo el dueño puede abrir el turno global.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.openCycle(notes)
          .onSuccess {
            notify("Turno global #${it?.id ?: 1} abierto")
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo abrir el turno global") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun closeGlobalCycle(cycleId: Long, notes: String = "", onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.isOwner) {
      notify("Solo el dueño puede iniciar el cierre global.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.closeCycle(cycleId, notes)
          .onSuccess { cycle ->
            val msg = if (cycle?.status.equals("CLOSING", ignoreCase = true)) {
              "Cierre global iniciado: vendedores tienen 5 minutos de gracia"
            } else {
              "Cierre global procesado"
            }
            notify(msg)
            onDone()
          }
          .onFailure { notify(it.message ?: "No se pudo iniciar el cierre global") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun closeCurrentStoreShift(shiftId: Long, notes: String = "", onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.canCloseSelfShift) {
      notify("No tienes permiso para cerrar el turno.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      var closedOk = false
      try {
        manager.closeStoreShift(shiftId, notes)
          .onSuccess { resp ->
            reconcileSaleCartsWithStock(syncManager.myAssignedStock.value)
            notify("Turno #${resp.shiftId} cerrado • En espera de conteo por el Contador")
            closedOk = true
          }
          .onFailure { notify(it.message ?: "No se pudo cerrar el turno") }
      } finally {
        _isBusy.value = false
      }
      if (closedOk) onDone()
    }
  }

  fun closeCurrentStoreShiftAndAudit(
    shiftId: Long,
    notes: String = "",
    onAuditLoaded: (ServerShiftAuditPreviewDto) -> Unit,
  ) {
    val manager = syncManager ?: return
    if (!appState.value.canAuditClosing) {
      notify("Solo el contador o el dueño puede cerrar y contar.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      var loadedAudit: ServerShiftAuditPreviewDto? = null
      try {
        val closeResult = manager.closeStoreShift(shiftId, notes)
        val resp = closeResult.getOrNull()
        if (resp == null) {
          notify(closeResult.exceptionOrNull()?.message ?: "No se pudo cerrar el turno")
          return@launch
        }
        reconcileSaleCartsWithStock(syncManager.myAssignedStock.value)
        manager.loadShiftAuditPreview(shiftId)
          .onSuccess { loadedAudit = it }
          .onFailure {
            notify("Turno #${resp.shiftId} cerrado. Toca Contar para abrir el cuadre.")
          }
      } finally {
        _isBusy.value = false
      }
      loadedAudit?.let(onAuditLoaded)
    }
  }

  fun loadShiftAuditPreview(shiftId: Long, onLoaded: (ServerShiftAuditPreviewDto) -> Unit) {
    val manager = syncManager ?: return
    if (!appState.value.canAuditClosing) {
      notify("Solo el contador o el dueño puede realizar el conteo.")
      return
    }
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.loadShiftAuditPreview(shiftId)
          .onSuccess(onLoaded)
          .onFailure { notify(it.message ?: "No se pudo cargar el detalle del turno") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun finalizeShiftCount(
    shiftId: Long,
    countedCashCents: Long,
    countedTransferCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String = "",
    onDone: (ServerFinalizeCountResponse) -> Unit = {},
  ) {
    val manager = syncManager ?: return
    if (!appState.value.canAuditClosing) {
      notify("Solo el contador o el dueño puede finalizar el conteo.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.finalizeShiftCount(
          shiftId = shiftId,
          countedCashCents = countedCashCents,
          countedTransferCents = countedTransferCents,
          physicalInventory = physicalInventory,
          notes = notes,
        ).onSuccess { resp ->
          val msg = if (resp.cycleClosed) {
            "Conteo finalizado • Ciclo global cerrado (cuadre consolidado listo)"
          } else {
            "Tienda contabilizada correctamente"
          }
          notify(msg)
          onDone(resp)
        }.onFailure {
          notify(it.message ?: "No se pudo finalizar el conteo")
        }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun loadGlobalCycleSummary(cycleId: Long, onLoaded: (ServerGlobalCycleSummaryDto) -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.isOwner) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.loadGlobalCycleSummary(cycleId)
          .onSuccess(onLoaded)
          .onFailure { notify(it.message ?: "No se pudo cargar el cuadre consolidado") }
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
          syncManager.closeStoreShift(shiftId, notes)
            .onSuccess { resp ->
              reconcileSaleCartsWithStock(syncManager.myAssignedStock.value)
              notify("Turno #${resp.shiftId} cerrado • En espera de conteo")
              onDone()
            }
            .onFailure { notify(it.message ?: "No se pudo cerrar el turno en servidor") }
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
    if (!appState.value.isOwner) return
    val activeCycle = appState.value.currentCycle
    if (activeCycle != null) {
      closeGlobalCycle(activeCycle.id, notes, onDone)
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.postGlobalClose(countedByRegister, treasuryCountedCents, notes)
          .onSuccess {
            notify("Cierre global #${it.closingId} completado")
            onDone()
          }
          .onFailure { notify(it.message ?: "Error al ejecutar el cierre global") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printGlobalCycleSummaryTicket(summary: ServerGlobalCycleSummaryDto) {
    val config = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        TicketPrinter(mac, widthMm, encoding).printGlobalCycleSummary(summary, config)
          .onSuccess { notify("Ticket de cuadre global enviado a la impresora") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun shareGlobalCycleSummaryPdf(summary: ServerGlobalCycleSummaryDto) {
    val cfg = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateGlobalCycleSummaryPdf(summary, cfg)
          pdfGenerator.sharePdf(file, "Compartir Cuadre Global #${summary.cycleId}")
        }.onFailure { notify("No se pudo generar el PDF global: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveGlobalCycleSummaryPdfToUri(context: Context, uri: Uri, summary: ServerGlobalCycleSummaryDto) {
    val cfg = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val file = pdfGenerator.generateGlobalCycleSummaryPdf(summary, cfg)
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
          } ?: error("No se pudo abrir la ubicación elegida")
        }
        notify("PDF de cuadre global guardado correctamente")
      } catch (e: Exception) {
        notify("No se pudo guardar el PDF: ${e.message}")
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printGlobalCycleSummaryPdf(activityContext: Context, summary: ServerGlobalCycleSummaryDto) {
    val cfg = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        runCatching {
          val file = pdfGenerator.generateGlobalCycleSummaryPdf(summary, cfg)
          pdfGenerator.printPdf(activityContext, file, "Cuadre Global #${summary.cycleId}")
        }.onFailure { notify("No se pudo imprimir el PDF global: ${it.message}") }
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
    createStore(name = name, code = "", location = location, onDone = onDone)
  }

  fun authorizeUserOnRegister(registerId: Long, userId: Long, onDone: () -> Unit = {}) {
    assignUserToStore(storeId = registerId, userId = userId, onDone = onDone)
  }

  fun reopenLastShift(shiftId: Long, onDone: () -> Unit = {}) {
    if (!appState.value.isOwner && !appState.value.isAdmin && !appState.value.isAccountant) {
      notify("Reabrir turnos solo está disponible para el dueño o contador.")
      return
    }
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

  fun reopenServerShift(shiftId: Long, notes: String = "", onDone: () -> Unit = {}) {
    val manager = syncManager ?: return
    if (!appState.value.canAuditClosing) {
      notify("Solo el contador o el dueño puede reabrir turnos.")
      return
    }
    if (_isBusy.value) return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        manager.reopenStoreShift(shiftId, notes)
          .onSuccess {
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

  // Settings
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

  // PDF Generation, Sharing, Printing & Saving
  fun buildReportPayload(
    type: ReportType,
    fromMs: Long,
    toMs: Long,
    storeIdFilter: Long? = null,
  ): ReportPayload? {
    if (appState.value.isSeller) return null
    val state = appState.value
    val cfg = state.config ?: return null
    val storeLabel = storeIdFilter?.let { sid ->
      state.stores.firstOrNull { it.id == sid }?.name ?: "Tienda #$sid"
    }
    val prodById = state.products.associateBy { it.id }
    val storeInvItems = state.storeInventoryByStoreId.flatMap { (sid, qtyMap) ->
      qtyMap.mapNotNull { (pid, qty) ->
        val prod = prodById[pid]
        ServerStoreInventoryItemDto(
          storeId = sid,
          productId = pid,
          code = prod?.code ?: "#$pid",
          name = prod?.name ?: "Producto #$pid",
          category = prod?.category ?: "General",
          salePriceCents = prod?.salePriceCents ?: 0L,
          minStock = prod?.minStock ?: 0.0,
          quantity = qty,
        )
      }
    }
    val serverShifts = (state.pendingClosings?.shifts.orEmpty() +
      state.currentCycle?.storeShifts.orEmpty()).distinctBy { it.id }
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
      storeIdFilter = storeIdFilter,
      storeLabel = storeLabel,
      serverSales = state.serverSales,
      serverExpenses = state.serverExpenses,
      serverShifts = serverShifts,
      workShifts = state.workShifts,
      users = state.users,
      serverUsers = state.serverUsers,
      storeInventoryItems = storeInvItems,
      stores = state.stores,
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
    if (!appState.value.isAdmin && !appState.value.canWriteWarehouse && !appState.value.canReadWarehouse) {
      notify("Entradas de mercancía solo está disponible para el administrador o almacenero.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canWriteWarehouse && !appState.value.canReadWarehouse) {
      notify("Entradas de mercancía solo está disponible para el administrador o almacenero.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canWriteWarehouse && !appState.value.canReadWarehouse) {
      notify("Entradas de mercancía solo está disponible para el administrador o almacenero.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canWriteWarehouse && !appState.value.canReadWarehouse) {
      notify("Entradas de mercancía solo está disponible para el administrador o almacenero.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canAuditClosing) {
      notify("Cierre de turno solo está disponible para el administrador o contador.")
      return
    }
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

  fun printServerShiftTicket(
    audit: ServerShiftAuditPreviewDto,
    countedCashCents: Long,
    countedTransferCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String = "",
  ) {
    val config = appState.value.config ?: return
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        TicketPrinter(mac, widthMm, encoding).printServerShiftAudit(
          audit = audit,
          countedCashCents = countedCashCents,
          countedTransferCents = countedTransferCents,
          countedMap = physicalInventory,
          notes = notes,
          valuationMethod = config.inventoryValuationMethod,
          config = config,
        )
          .onSuccess { notify("Ticket de cuadre enviado a la impresora") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun printClosedServerShiftTicket(shift: ServerStoreShiftDto) {
    val config = appState.value.config ?: return
    val manager = syncManager
    viewModelScope.launch {
      _isBusy.value = true
      try {
        val mac = repository.getTicketPrinterMac()
        val widthMm = repository.getPrinterPaperWidthMm()
        val encoding = repository.getPrinterEncoding()
        val printer = TicketPrinter(mac, widthMm, encoding)
        val audit = if (manager != null) manager.loadShiftAuditPreview(shift.id).getOrNull() else null
        val res = if (audit != null) {
          printer.printServerShiftAudit(
            audit = audit,
            countedCashCents = shift.countedCashCents ?: audit.expectedCashCents,
            countedTransferCents = shift.countedTransferCents ?: audit.expectedTransferCents,
            countedMap = audit.inventory.associate {
              it.productId to (it.countedQuantity ?: it.expectedQuantity)
            },
            notes = shift.notes,
            valuationMethod = config.inventoryValuationMethod,
            config = config,
          )
        } else {
          printer.printClosedServerShift(shift, config)
        }
        res
          .onSuccess { notify("Ticket de cierre enviado a la impresora") }
          .onFailure { notify("No se pudo imprimir: ${it.message}") }
      } finally {
        _isBusy.value = false
      }
    }
  }

  fun saveShiftPdfToUri(context: Context, uri: Uri, shiftId: Long) {
    if (!appState.value.isAdmin && !appState.value.canAuditClosing) {
      notify("Cierre de turno solo está disponible para el administrador o contador.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canAuditClosing) {
      notify("Cierre de turno solo está disponible para el administrador o contador.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canReadWarehouse && !appState.value.canWriteWarehouse) {
      notify("Inventario solo está disponible para el administrador, almacenero o contador.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canReadWarehouse && !appState.value.canWriteWarehouse) {
      notify("Inventario solo está disponible para el administrador, almacenero o contador.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canReadWarehouse && !appState.value.canWriteWarehouse) {
      notify("Inventario solo está disponible para el administrador, almacenero o contador.")
      return
    }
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
    if (!appState.value.isAdmin && !appState.value.canReadWarehouse && !appState.value.canWriteWarehouse) {
      notify("Inventario solo está disponible para el administrador, almacenero o contador.")
      return
    }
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
        if (appState.value.isServerMode && syncManager != null) {
          val localQrFile = qrImagePath?.takeIf { it.isNotBlank() && File(it).exists() && File(it).isFile }
          val qrBytes = localQrFile?.let { imageStore.readFileBytes(it) }
          val qrB64 = localQrFile?.let { imageStore.encodeFileToBase64(it) }
          syncManager.savePaymentAccount(
            existingId = existingId,
            holderName = holderName,
            bankName = bankName,
            accountOrCardNumber = accountOrCardNumber,
            phoneNumber = phoneNumber,
            currencyCode = currencyCode,
            qrImagePath = localQrFile ?: qrImagePath,
            qrBytes = qrBytes,
            qrBase64 = qrB64,
            supportsTransfer = supportsTransfer,
            supportsTransfermovil = supportsTransfermovil,
            keepExistingQrWhenNull = keepExistingQrWhenNull,
            callerUsername = caller,
          ).onSuccess {
            notify("Cuenta de cobro guardada en el servidor")
            onDone()
          }.onFailure {
            notify(it.message ?: "Error al guardar cuenta en el servidor")
          }
        } else {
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
        if (appState.value.isServerMode && syncManager != null) {
          syncManager.deletePaymentAccount(id, callerUsername = caller)
            .onSuccess { notify("Cuenta eliminada del servidor") }
            .onFailure { notify(it.message ?: "Error al eliminar cuenta") }
        } else {
          repository.deletePaymentAccount(id, callerUsername = caller)
            .onSuccess { notify("Cuenta eliminada") }
            .onFailure { notify(it.message ?: "Error al eliminar cuenta") }
        }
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
        val missingUnits = json.optDouble("missingUnits", 0.0)
        val eval = com.example.core.evaluateShiftCuadre(
          cashDiffCents = cashDiff,
          transferDiffCents = transferDiff,
          stockValueCents = stockDiff,
          valuationMethod = effectiveValuation,
          excessUnits = excessUnits,
          missingUnits = missingUnits,
        )
        if (eval.isBalanced) return@mapNotNull null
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

    fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return NexoViewModel(
          repository = container.repository,
          pdfGenerator = container.pdfGenerator,
          imageStore = container.imageStore,
          appUpdateManager = container.appUpdateManager,
          syncManager = container.syncManager,
        ) as T
      }
    }
  }
}

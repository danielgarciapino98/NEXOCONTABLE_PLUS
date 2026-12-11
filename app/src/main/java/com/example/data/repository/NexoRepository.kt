package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.DEFAULT_CUP_DENOMINATIONS
import com.example.core.Formatters
import com.example.core.PasswordHasher
import com.example.core.evaluateShiftCuadre
import com.example.data.local.AlertPrefsState
import com.example.data.local.BusinessConfigEntity
import com.example.data.local.CashAuditEntity
import com.example.data.local.CashDenominationEntity
import com.example.data.local.CashMovementEntity
import com.example.data.local.CashMovementType
import com.example.data.local.ExpenseCategory
import com.example.data.local.ExpenseEntity
import com.example.data.local.InventoryAuditEntity
import com.example.data.local.InventoryAuditItemEntity
import com.example.data.local.InventoryAuditWithItems
import com.example.data.local.InventoryMovementEntity
import com.example.data.local.MovementType
import com.example.data.local.NexoDatabase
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
import com.example.data.local.SessionPreferences
import com.example.data.local.UserAccountEntity
import com.example.data.local.WorkShiftEntity
import com.example.data.remote.ServerExpenseDto
import com.example.data.remote.ServerJsonParser
import com.example.data.remote.ServerPaymentAccountDto
import com.example.data.remote.ServerProductDto
import com.example.data.remote.ServerSaleDto
import com.example.data.remote.ServerUserDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.UUID
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToLong

data class SaleCartLine(
  val productId: Long,
  val quantity: Double,
)

data class SaleReturnLine(
  val saleItemId: Long,
  val quantity: Double,
  val restockToSellable: Boolean,
)

data class ShiftStockAdjustment(
  val productId: Long,
  val realStock: Double,
)

data class PurchaseCartLine(
  val productId: Long,
  val quantity: Double,
  val unitCostCents: Long,
)

data class CashSummary(
  val initialBalanceCents: Long,
  val collectedSalesCents: Long,
  val manualInflowsCents: Long,
  val purchasePaymentsCents: Long,
  val expensesCents: Long,
  val manualOutflowsCents: Long,
  val physicalCashBalanceCents: Long = 0L,
  val bankTransferBalanceCents: Long = 0L,
  val cardBalanceCents: Long = 0L,
) {
  val totalInflowsCents: Long get() = collectedSalesCents + manualInflowsCents
  val totalOutflowsCents: Long get() = purchasePaymentsCents + expensesCents + manualOutflowsCents
  val availableBalanceCents: Long get() = initialBalanceCents + totalInflowsCents - totalOutflowsCents
  val digitalAndBankBalanceCents: Long get() = bankTransferBalanceCents + cardBalanceCents
}

data class CashAuditSnapshot(
  val openingBalanceCents: Long,
  val cashSalesCents: Long,
  val transferSalesCents: Long,
  val transfermovilSalesCents: Long,
  val otherPaymentSalesCents: Long,
  val otherInflowsCents: Long,
  val cashExpensesCents: Long,
  val cashPurchasePaymentsCents: Long,
  val otherOutflowsCents: Long,
  val expectedPhysicalCashCents: Long,
  val totalAllChannelsBalanceCents: Long,
)

data class InventoryAuditDraftLine(
  val productId: Long,
  val code: String,
  val name: String,
  val initialStock: Double,
  val purchasesQty: Double = 0.0,
  val returnsInQty: Double = 0.0,
  val otherEntriesQty: Double = 0.0,
  val entriesAndPurchases: Double,
  val salesQty: Double = 0.0,
  val returnsOutQty: Double = 0.0,
  val otherExitsQty: Double = 0.0,
  val salesAndExits: Double,
  val adjustments: Double,
  val expectedStock: Double,
  val actualStock: Double,
) {
  val difference: Double get() = actualStock - expectedStock
}

class BusinessRuleException(message: String) : IllegalStateException(message)

class NexoRepository(
  private val db: NexoDatabase,
  private val sessionPreferences: SessionPreferences,
) {
  private val configDao = db.businessConfigDao()
  private val userDao = db.userAccountDao()
  private val productDao = db.productDao()
  private val movementDao = db.inventoryMovementDao()
  private val saleDao = db.saleDao()
  private val purchaseDao = db.purchaseDao()
  private val expenseDao = db.expenseDao()
  private val cashDao = db.cashMovementDao()
  private val paymentAccountDao = db.paymentAccountDao()
  private val denominationDao = db.cashDenominationDao()
  private val cashAuditDao = db.cashAuditDao()
  private val invAuditDao = db.inventoryAuditDao()
  private val workShiftDao = db.workShiftDao()

  val businessConfigFlow: Flow<BusinessConfigEntity?> = configDao.observeConfig()
  val usersFlow = userDao.observeAllUsers()
  val productsFlow: Flow<List<ProductEntity>> = productDao.observeActiveProducts()
  val archivedProductsFlow: Flow<List<ProductEntity>> = productDao.observeArchivedProducts()
  val movementsFlow: Flow<List<InventoryMovementEntity>> = movementDao.observeAll()
  val salesFlow: Flow<List<SaleWithItems>> = saleDao.observeSalesWithItems()
  val purchasesFlow: Flow<List<PurchaseWithItems>> = purchaseDao.observePurchasesWithItems()
  val expensesFlow: Flow<List<ExpenseEntity>> = expenseDao.observeAll()
  val cashMovementsFlow: Flow<List<CashMovementEntity>> = cashDao.observeAll()
  val paymentAccountsFlow: Flow<List<PaymentAccountEntity>> = paymentAccountDao.observeActiveAccounts()
  val cashDenominationsFlow: Flow<List<CashDenominationEntity>> = denominationDao.observeActiveDenominations()
  val cashAuditsFlow: Flow<List<CashAuditEntity>> = cashAuditDao.observeAll()
  val inventoryAuditsFlow: Flow<List<InventoryAuditWithItems>> = invAuditDao.observeAllWithItems()
  val activeShiftFlow: Flow<WorkShiftEntity?> = workShiftDao.observeActive()
  val workShiftsFlow: Flow<List<WorkShiftEntity>> = workShiftDao.observeAll()
  val loggedInUsernameFlow: Flow<String?> = sessionPreferences.loggedInUsername
  val maxObservedTimeMsFlow: Flow<Long> = sessionPreferences.maxObservedTimeMs
  val savedCategoriesFlow: Flow<List<String>> = sessionPreferences.savedCategories
  val alertedLowStockIdsFlow: Flow<Set<Long>> = sessionPreferences.alertedLowStockProductIds
  val systemNotificationsEnabledFlow: Flow<Boolean> = sessionPreferences.systemNotificationsEnabled
  val notificationPermissionRequestedFlow: Flow<Boolean> = sessionPreferences.notificationPermissionRequested
  val alertPrefsStateFlow: Flow<AlertPrefsState> = sessionPreferences.alertPrefsState

  suspend fun getInstallationId(): String = sessionPreferences.getOrCreateInstallationId()

  suspend fun syncObservedTime() {
    val now = System.currentTimeMillis()
    sessionPreferences.recordObservedTimestamp(now)
    val cfg = configDao.getConfig()
    if (cfg != null && now > cfg.maxSeenTimestampMs) {
      configDao.upsertConfig(cfg.copy(maxSeenTimestampMs = now))
    }
  }

  private suspend fun currentShiftId(): Long? = workShiftDao.getActive()?.id

  private suspend fun ensureShiftOpen() {
    if (workShiftDao.getActive() == null) {
      throw BusinessRuleException("Abre un turno en Inicio antes de registrar operaciones.")
    }
  }

  private fun isOwnerOrAdminRole(role: String?): Boolean =
    role.equals("OWNER", ignoreCase = true) || role.equals("ADMIN", ignoreCase = true)

  private fun isOwnerAdminOrAccountantRole(role: String?): Boolean =
    isOwnerOrAdminRole(role) || role.equals("ACCOUNTANT", ignoreCase = true)

  private fun isCatalogOrWarehouseRole(role: String?): Boolean =
    isOwnerOrAdminRole(role) || role.equals("WAREHOUSE", ignoreCase = true)

  private suspend fun requireAdminCaller(explicitCaller: String? = null) {
    val allUsers = userDao.getAllUsers()
    if (allUsers.isEmpty()) return // Bootstrap before initial business setup
    val candidate = explicitCaller?.trim()?.takeIf { it.isNotEmpty() }
    val resolvedUser = candidate?.let { userDao.findAnyByUsername(it) }
      ?: sessionPreferences.loggedInUsername.first()?.let { userDao.findAnyByUsername(it) }
    if (resolvedUser != null) {
      if (!resolvedUser.isActive || !isOwnerOrAdminRole(resolvedUser.role)) {
        throw BusinessRuleException("Solo el dueño o administrador puede realizar esta operación.")
      }
    }
  }

  private suspend fun requireAdminOrAccountantCaller(explicitCaller: String? = null) {
    val allUsers = userDao.getAllUsers()
    if (allUsers.isEmpty()) return
    val candidate = explicitCaller?.trim()?.takeIf { it.isNotEmpty() }
    val resolvedUser = candidate?.let { userDao.findAnyByUsername(it) }
      ?: sessionPreferences.loggedInUsername.first()?.let { userDao.findAnyByUsername(it) }
    if (resolvedUser != null) {
      if (!resolvedUser.isActive || !isOwnerAdminOrAccountantRole(resolvedUser.role)) {
        throw BusinessRuleException("Solo el dueño, administrador o contador puede realizar esta operación.")
      }
    }
  }

  private suspend fun requireCatalogOrWarehouseCaller(explicitCaller: String? = null) {
    val allUsers = userDao.getAllUsers()
    if (allUsers.isEmpty()) return
    val candidate = explicitCaller?.trim()?.takeIf { it.isNotEmpty() }
    val resolvedUser = candidate?.let { userDao.findAnyByUsername(it) }
      ?: sessionPreferences.loggedInUsername.first()?.let { userDao.findAnyByUsername(it) }
    if (resolvedUser != null) {
      if (!resolvedUser.isActive || !isCatalogOrWarehouseRole(resolvedUser.role)) {
        throw BusinessRuleException("No tienes permiso para gestionar inventario, categorías o entradas.")
      }
    }
  }

  suspend fun openShift(openingCashCents: Long, notes: String, username: String): Result<Long> = runCatching {
    if (openingCashCents < 0L) throw BusinessRuleException("El efectivo inicial no puede ser negativo.")
    if (workShiftDao.getActive() != null) throw BusinessRuleException("Ya hay un turno abierto. Ciérralo antes de abrir otro.")
    val now = System.currentTimeMillis()
    db.withTransaction {
      workShiftDao.insert(
        WorkShiftEntity(
          openedAt = now,
          username = username,
          openingCashCents = openingCashCents,
          notes = notes.trim(),
        )
      )
    }
  }

  suspend fun closeShift(
    shiftId: Long,
    countedCashCents: Long,
    breakdownJson: String,
    notes: String,
    username: String,
    stockDifferenceCents: Long = 0L,
    reportedTransferCents: Long = 0L,
    stockAdjustments: List<ShiftStockAdjustment> = emptyList(),
  ): Result<Long> = runCatching {
    requireAdminCaller(username)
    val shift = workShiftDao.getById(shiftId) ?: throw BusinessRuleException("Turno no encontrado.")
    if (shift.closedAt != null) throw BusinessRuleException("El turno ya está cerrado.")
    if (countedCashCents < 0L) throw BusinessRuleException("El efectivo contado no puede ser negativo.")
    if (reportedTransferCents < 0L) throw BusinessRuleException("El monto de transferencias no puede ser negativo.")

    val sales = saleDao.getAllSales().filter { it.shiftId == shiftId }
    val expenses = expenseDao.getAll().filter { it.shiftId == shiftId }
    val cash = cashDao.getAll().filter { it.shiftId == shiftId }
    val purchases = purchaseDao.getAllPurchases().filter { it.shiftId == shiftId }
    val salesCash = sales.filter { it.paymentMethod == PaymentMethod.CASH.label }.sumOf { it.totalCents }
    val salesTransfer = sales.filter { it.paymentMethod == PaymentMethod.TRANSFER.label }.sumOf { it.totalCents }
    val salesTransfermovil = sales.filter { it.paymentMethod == PaymentMethod.TRANSFERMOVIL.label }.sumOf { it.totalCents }
    val salesCard = sales.filter { it.paymentMethod == PaymentMethod.CARD.label }.sumOf { it.totalCents }
    val expensesCash = expenses.filter { it.paymentMethod == PaymentMethod.CASH.label }.sumOf { it.amountCents }
    val manualIn = cash.filter {
      it.type == CashMovementType.MANUAL_IN && it.paymentChannel == PaymentMethod.CASH.label
    }.sumOf { it.amountCents }
    val manualOut = cash.filter {
      it.type == CashMovementType.MANUAL_OUT && it.paymentChannel == PaymentMethod.CASH.label
    }.sumOf { it.amountCents }
    val purchasePaymentsCash = cash.filter {
      it.type == CashMovementType.PURCHASE_PAYMENT && it.paymentChannel == PaymentMethod.CASH.label
    }.sumOf { it.amountCents }
    val returnsCash = cash.filter {
      it.type == CashMovementType.SALE_RETURN && it.paymentChannel == PaymentMethod.CASH.label
    }.sumOf { it.amountCents }
    val returnsTransfer = cash.filter {
      it.type == CashMovementType.SALE_RETURN && (
        it.paymentChannel == PaymentMethod.TRANSFER.label ||
          it.paymentChannel == PaymentMethod.TRANSFERMOVIL.label
        )
    }.sumOf { it.amountCents }
    val expected = shift.openingCashCents + salesCash + manualIn - expensesCash - manualOut - purchasePaymentsCash - returnsCash
    val transfersInRaw = cash.filter {
      it.isIncome && (
        it.paymentChannel == PaymentMethod.TRANSFER.label ||
          it.paymentChannel == PaymentMethod.TRANSFERMOVIL.label
        )
    }.sumOf { it.amountCents }
    val transfersIn = transfersInRaw - returnsTransfer
    // Diferencia pura de efectivo físico en caja (sin mezclar transferencias ni valor de inventario).
    val cashDifference = countedCashCents - expected
    val transferDifference = reportedTransferCents - transfersIn

    val now = System.currentTimeMillis()
    db.withTransaction {
      var excessUnits = 0.0
      var missingUnits = 0.0
      if (stockAdjustments.isNotEmpty()) {
        for (adj in stockAdjustments) {
          val product = productDao.getById(adj.productId) ?: continue
          if (adj.realStock < -0.0001) {
            throw BusinessRuleException("El conteo físico de ${product.name} no puede ser negativo.")
          }
          val delta = adj.realStock - product.stock
          if (abs(delta) < 0.0001) continue
          if (delta > 0.0001) excessUnits += delta else missingUnits += -delta
          val cleanFinal = if (abs(adj.realStock) < 0.0001) 0.0 else adj.realStock
          val movementType = if (delta < 0.0) MovementType.LOSS else MovementType.ADJUSTMENT
          val movementReason = if (delta < 0.0) {
            "Baja en cierre de turno #$shiftId"
          } else {
            "Ajuste por conteo en cierre de turno #$shiftId"
          }
          productDao.update(product.copy(stock = cleanFinal, updatedAt = now))
          movementDao.insert(
            InventoryMovementEntity(
              productId = product.id,
              productCodeSnapshot = product.code,
              productNameSnapshot = product.name,
              type = movementType,
              quantityDelta = delta,
              previousStock = product.stock,
              newStock = cleanFinal,
              unitCostCents = product.costPriceCents,
              reason = movementReason,
              referenceType = "CUADRE_TURNO",
              referenceId = shiftId,
              performedBy = username,
              timestamp = now,
            )
          )
        }
      }

      val valuationMethod = configDao.getConfig()?.inventoryValuationMethod ?: "SALE_PRICE"
      val useSaleValuation = valuationMethod != "COST_PRICE"
      val allProductsAfter = productDao.getAllProducts()
      val productsById = allProductsAfter.associateBy { it.id }
      val writeOffMovements = movementDao.getAll().filter { mv ->
        mv.quantityDelta < 0.0 && (
          (mv.referenceType == "CUADRE_TURNO" && mv.referenceId == shiftId) ||
            ((mv.type == MovementType.LOSS || mv.type == MovementType.DAMAGED) && mv.timestamp in shift.openedAt..now)
          )
      }
      fun valuedUnitCents(mv: InventoryMovementEntity): Long {
        return if (useSaleValuation) {
          productsById[mv.productId]?.salePriceCents ?: mv.unitCostCents
        } else {
          mv.unitCostCents
        }
      }
      val writeOffCents = writeOffMovements.sumOf { mv ->
        (-mv.quantityDelta * valuedUnitCents(mv).toDouble()).roundToLong()
      }
      val writeOffUnits = writeOffMovements.sumOf { -it.quantityDelta }
      val writeOffDetailsArr = JSONArray().apply {
        writeOffMovements.forEach { mv ->
          val valued = (-mv.quantityDelta * valuedUnitCents(mv).toDouble()).roundToLong()
          val rawCost = (-mv.quantityDelta * mv.unitCostCents.toDouble()).roundToLong()
          put(
            JSONObject().apply {
              put("code", mv.productCodeSnapshot)
              put("name", mv.productNameSnapshot)
              put("qty", -mv.quantityDelta)
              put("reason", mv.reason)
              put("valueCents", valued)
              put("costCents", valued)
              put("rawCostCents", rawCost)
            }
          )
        }
      }
      val prevAlertedIds = sessionPreferences.getAlertedLowStockProductIds()
      val activeLowStockAll = allProductsAfter.filter { it.isActive && it.stock <= it.minStock }
      val stillLowIds = activeLowStockAll.map { it.id }.toSet()
      val newlyLowStock = activeLowStockAll.filter { it.id !in prevAlertedIds }
      val outOfStockTotalCount = allProductsAfter.count { it.isActive && it.stock <= 0.0 }
      val lowStockArr = JSONArray().apply {
        newlyLowStock.forEach { p ->
          put(
            JSONObject().apply {
              put("productId", p.id)
              put("code", p.code)
              put("name", p.name)
              put("stock", p.stock)
              put("minStock", p.minStock)
            }
          )
        }
      }

      val cuadreEval = evaluateShiftCuadre(
        cashDiffCents = cashDifference,
        transferDiffCents = transferDifference,
        stockValueCents = stockDifferenceCents,
        valuationMethod = valuationMethod,
        excessUnits = excessUnits,
        missingUnits = missingUnits,
      )

      val summary = JSONObject().apply {
        put("salesCashCents", salesCash)
        put("salesTransferCents", salesTransfer)
        put("salesTransfermovilCents", salesTransfermovil)
        put("salesCardCents", salesCard)
        put("expensesCents", expenses.sumOf { it.amountCents })
        put("expensesCashCents", expensesCash)
        put("manualInCents", manualIn)
        put("manualOutCents", manualOut)
        put("salesCount", sales.size)
        put("expensesCount", expenses.size)
        put("entriesCount", purchases.size)
        put("entriesTotalCents", purchases.sumOf { it.totalCents })
        put("transfersCents", transfersIn)
        put("reportedTransferCents", reportedTransferCents)
        put("transferDifferenceCents", transferDifference)
        put("purchasePaymentsCents", purchasePaymentsCash)
        put("returnsCashCents", returnsCash)
        put("returnsTransferCents", returnsTransfer)
        put("valuationMethod", valuationMethod)
        put("stockDifferenceCents", stockDifferenceCents)
        put("excessUnits", excessUnits)
        put("missingUnits", missingUnits)
        put("netBalanceCents", cuadreEval.netBalanceCents)
        put("isCompensated", cuadreEval.isCompensated)
        put("writeOffCents", writeOffCents)
        put("writeOffCount", writeOffMovements.size)
        put("writeOffUnits", writeOffUnits)
        put("writeOffDetails", writeOffDetailsArr)
        put("lowStockProducts", lowStockArr)
        put("lowStockTotalCount", activeLowStockAll.size)
        put("outOfStockTotalCount", outOfStockTotalCount)
        put("differenceCents", cashDifference)
      }.toString()

      workShiftDao.update(
        shift.copy(
          closedAt = now,
          expectedCashCents = expected,
          countedCashCents = countedCashCents,
          differenceCents = cashDifference,
          notes = if (notes.isBlank()) shift.notes else "${shift.notes} ${notes.trim()}".trim(),
          summaryJson = summary,
          denominationBreakdownJson = breakdownJson,
        )
      )
      cashAuditDao.insert(
        CashAuditEntity(
          auditDate = now,
          openingBalanceCents = shift.openingCashCents,
          cashSalesCents = salesCash,
          transferSalesCents = salesTransfer,
          transfermovilSalesCents = salesTransfermovil,
          otherPaymentSalesCents = salesCard,
          otherInflowsCents = manualIn,
          expensesCents = expensesCash,
          purchasePaymentsCents = purchasePaymentsCash,
          otherOutflowsCents = manualOut,
          expectedCashCents = expected,
          countedCashCents = countedCashCents,
          differenceCents = cashDifference,
          denominationBreakdownJson = breakdownJson,
          notes = notes.trim(),
          performedBy = username,
          createdAt = now,
        )
      )
      (prevAlertedIds.intersect(stillLowIds)) + newlyLowStock.map { it.id }
    }.let { updatedAlertedIds ->
      sessionPreferences.setAlertedLowStockProductIds(updatedAlertedIds)
    }
    shiftId
  }

  suspend fun reopenLastShift(shiftId: Long, performedBy: String): Result<Long> = runCatching {
    requireAdminOrAccountantCaller(performedBy)
    if (workShiftDao.getActive() != null) {
      throw BusinessRuleException("Ya hay un turno abierto. Ciérralo antes de reabrir el anterior.")
    }
    val latestClosed = workShiftDao.getLatestClosed()
      ?: throw BusinessRuleException("No hay ningún turno cerrado para reabrir.")
    if (latestClosed.id != shiftId) {
      throw BusinessRuleException("Solo se puede reabrir el último turno cerrado (#${latestClosed.id}).")
    }
    val closedAt = latestClosed.closedAt
      ?: throw BusinessRuleException("El turno seleccionado ya está abierto.")

    val alertedIdsFromReopenedShift = runCatching {
      val arr = JSONObject(latestClosed.summaryJson).optJSONArray("lowStockProducts") ?: return@runCatching emptyList<Long>()
      (0 until arr.length()).mapNotNull { idx ->
        arr.optJSONObject(idx)?.optLong("productId", -1L)?.takeIf { it > 0L }
      }
    }.getOrDefault(emptyList())

    db.withTransaction {
      val closingMovements = movementDao.getAll().filter {
        it.referenceType == "CUADRE_TURNO" &&
          it.referenceId == shiftId &&
          it.timestamp == closedAt
      }
      val now = System.currentTimeMillis()
      for (mv in closingMovements) {
        val product = productDao.getById(mv.productId) ?: continue
        val restoredStock = (product.stock - mv.quantityDelta).coerceAtLeast(0.0)
        val cleanStock = if (abs(restoredStock) < 0.0001) 0.0 else restoredStock
        productDao.update(product.copy(stock = cleanStock, updatedAt = now))
      }
      if (closingMovements.isNotEmpty()) {
        movementDao.deleteShiftClosingMovements(shiftId, closedAt)
      }
      cashAuditDao.deleteByTimestamp(closedAt)

      val reopenedNote = if (latestClosed.notes.isBlank()) {
        ""
      } else {
        latestClosed.notes
      }
      workShiftDao.update(
        latestClosed.copy(
          closedAt = null,
          expectedCashCents = null,
          countedCashCents = null,
          differenceCents = null,
          summaryJson = "{}",
          denominationBreakdownJson = "[]",
          notes = reopenedNote,
        )
      )
    }
    if (alertedIdsFromReopenedShift.isNotEmpty()) {
      sessionPreferences.clearAlertedLowStockProductIds(alertedIdsFromReopenedShift)
    }
    shiftId
  }

  suspend fun getBusinessConfig(): BusinessConfigEntity? = configDao.getConfig()

  val ticketPrinterMacFlow: Flow<String?> = sessionPreferences.ticketPrinterMac

  suspend fun getTicketPrinterMac(): String? = sessionPreferences.ticketPrinterMac.first()

  suspend fun setTicketPrinterMac(mac: String?) = sessionPreferences.setTicketPrinterMac(mac)

  val printerPaperWidthMmFlow: Flow<Int> = sessionPreferences.printerPaperWidthMm

  suspend fun getPrinterPaperWidthMm(): Int = sessionPreferences.printerPaperWidthMm.first()

  suspend fun setPrinterPaperWidthMm(widthMm: Int) = sessionPreferences.setPrinterPaperWidthMm(widthMm)

  val printerEncodingFlow: Flow<PrinterTextEncoding> = sessionPreferences.printerEncoding

  suspend fun getPrinterEncoding(): PrinterTextEncoding = sessionPreferences.printerEncoding.first()

  suspend fun setPrinterEncoding(encoding: PrinterTextEncoding) = sessionPreferences.setPrinterEncoding(encoding)

  suspend fun setSystemNotificationsEnabled(enabled: Boolean) =
    sessionPreferences.setSystemNotificationsEnabled(enabled)

  suspend fun setNotificationPermissionRequested() =
    sessionPreferences.setNotificationPermissionRequested()

  suspend fun markAlertsSeen(
    outIds: Set<Long>,
    lowIds: Set<Long>,
    shiftIds: Set<Long> = emptySet(),
  ) = sessionPreferences.markAlertsSeen(outIds, lowIds, shiftIds)

  suspend fun dismissOutOfStockAlerts(outIds: Set<Long>) =
    sessionPreferences.dismissOutOfStockAlerts(outIds)

  suspend fun dismissLowStockAlerts(lowIds: Set<Long>) =
    sessionPreferences.dismissLowStockAlerts(lowIds)

  suspend fun dismissShiftAlerts(shiftIds: Set<Long>) =
    sessionPreferences.dismissShiftAlerts(shiftIds)

  suspend fun dismissAllAlerts(
    outIds: Set<Long>,
    lowIds: Set<Long>,
    shiftIds: Set<Long> = emptySet(),
  ) = sessionPreferences.dismissAllAlerts(outIds, lowIds, shiftIds)

  suspend fun updateNotifiedAlertSnapshot(
    outIds: Set<Long>,
    lowIds: Set<Long>,
    shiftIds: Set<Long> = emptySet(),
  ) = sessionPreferences.updateNotifiedAlertSnapshot(outIds, lowIds, shiftIds)

  suspend fun pruneRecoveredAlertStates(
    activeOutIds: Set<Long>,
    activeLowIds: Set<Long>,
    activeShiftIds: Set<Long> = emptySet(),
  ) = sessionPreferences.pruneRecoveredAlertStates(activeOutIds, activeLowIds, activeShiftIds)

  suspend fun getPurchaseWithItems(id: Long): PurchaseWithItems? = purchaseDao.getPurchaseWithItems(id)

  suspend fun getShift(id: Long): WorkShiftEntity? = workShiftDao.getById(id)

  suspend fun hasAnyMovements(): Boolean {
    return saleDao.getAllSales().isNotEmpty() ||
      purchaseDao.getAllPurchases().isNotEmpty() ||
      expenseDao.getAll().isNotEmpty() ||
      movementDao.getAll().isNotEmpty() ||
      cashDao.getAll().isNotEmpty()
  }

  suspend fun setupBusinessAndAdmin(
    businessName: String,
    ownerName: String,
    username: String,
    password: String,
    currencyCode: String,
    currencySymbol: String,
    initialCashCents: Long = 0L,
  ): Result<UserAccountEntity> = runCatching {
    val cleanBiz = businessName.trim()
    val cleanOwner = ownerName.trim()
    val cleanUser = username.trim()
    if (cleanBiz.isEmpty()) throw BusinessRuleException("Ingresa el nombre del negocio.")
    if (cleanOwner.isEmpty()) throw BusinessRuleException("Ingresa el nombre del propietario.")
    if (cleanUser.length < 3) throw BusinessRuleException("El usuario debe tener al menos 3 caracteres.")
    if (password.length < 4) throw BusinessRuleException("La contraseña o PIN debe tener al menos 4 caracteres.")
    if (initialCashCents < 0L) throw BusinessRuleException("El saldo inicial de caja no puede ser negativo.")

    val installId = sessionPreferences.getOrCreateInstallationId()
    val now = System.currentTimeMillis()
    val hashed = withContext(Dispatchers.Default) { PasswordHasher.hash(password) }

    val createdUser = db.withTransaction {
      if (configDao.getConfig() != null || userDao.getPrimaryAdmin() != null) {
        throw BusinessRuleException("El negocio ya fue configurado inicialmente.")
      }
      configDao.upsertConfig(
        BusinessConfigEntity(
          id = 1,
          businessName = cleanBiz,
          ownerName = cleanOwner,
          currencyCode = currencyCode,
          currencySymbol = currencySymbol,
          dateFormatPattern = "dd/MM/yyyy",
          reportHeaderInfo = "",
          reportFooterNote = "Gracias por su preferencia",
          initialCashBalanceCents = initialCashCents,
          installationId = installId,
          trialStartedAt = now,
          activeLicenseToken = null,
          licenseEffectiveExpiresAt = null,
          maxSeenTimestampMs = now,
          updatedAt = now,
        )
      )
      val user = UserAccountEntity(
        username = cleanUser,
        displayName = cleanOwner,
        role = "ADMIN",
        passwordHash = hashed.hashBase64,
        passwordSalt = hashed.saltBase64,
        isActive = true,
        createdAt = now,
      )
      val id = userDao.insert(user)
      if (initialCashCents > 0L) {
        cashDao.insert(
          CashMovementEntity(
            type = CashMovementType.OPENING,
            amountCents = initialCashCents,
            isIncome = true,
            paymentChannel = PaymentMethod.CASH.label,
            description = "Saldo inicial de caja al configurar negocio",
            performedBy = cleanUser,
            timestamp = now,
          )
        )
      }
      seedDefaultDenominationsIfEmpty(currencyCode)
      user.copy(id = id)
    }
    sessionPreferences.clearSavedCategories()
    sessionPreferences.recordObservedTimestamp(now)
    sessionPreferences.setLoggedInUser(createdUser.username)
    createdUser
  }

  private suspend fun seedDefaultDenominationsIfEmpty(currencyCode: String) {
    val cleanCode = currencyCode.trim().uppercase().ifEmpty { "CUP" }
    if (denominationDao.getForCurrency(cleanCode).isNotEmpty()) return
    val values = when (cleanCode) {
      "CUP" -> DEFAULT_CUP_DENOMINATIONS
      "USD" -> listOf(100L, 500L, 1_000L, 2_000L, 5_000L, 10_000L)
      else -> listOf(100L, 500L, 1_000L, 2_000L, 5_000L, 10_000L)
    }
    val entities = values.mapIndexed { idx, valueCents ->
      val isCoin = valueCents <= 500L && cleanCode == "CUP"
      CashDenominationEntity(
        currencyCode = cleanCode,
        valueCents = valueCents,
        label = "${Formatters.formatQuantity(valueCents / 100.0)} $cleanCode",
        isCoin = isCoin,
        sortOrder = idx,
        isActive = true,
      )
    }
    denominationDao.insertAll(entities)
  }

  suspend fun login(username: String, password: String): Result<UserAccountEntity> = runCatching {
    val cleanUser = username.trim()
    if (cleanUser.isEmpty() || password.isEmpty()) {
      throw BusinessRuleException("Ingresa usuario y contraseña o PIN.")
    }
    val user = userDao.findAnyByUsername(cleanUser)
      ?: throw BusinessRuleException("Usuario o contraseña incorrectos.")
    val valid = withContext(Dispatchers.Default) {
      PasswordHasher.verify(password, user.passwordHash, user.passwordSalt)
    }
    if (!valid) throw BusinessRuleException("Usuario o contraseña incorrectos.")
    if (!user.isActive) {
      throw BusinessRuleException("Esta cuenta está desactivada. Pide al administrador que la reactive.")
    }
    sessionPreferences.setLoggedInUser(user.username)
    user
  }

  suspend fun logout() {
    sessionPreferences.setLoggedInUser(null)
  }

  suspend fun verifyAdminPassword(password: String): Boolean {
    val admin = userDao.getPrimaryAdmin() ?: return false
    return withContext(Dispatchers.Default) {
      PasswordHasher.verify(password, admin.passwordHash, admin.passwordSalt)
    }
  }

  suspend fun changeAdminPassword(
    currentPassword: String,
    newPassword: String,
    callerUsername: String? = null,
  ): Result<Unit> = runCatching {
    requireAdminCaller(callerUsername)
    if (newPassword.length < 4) {
      throw BusinessRuleException("La nueva contraseña o PIN debe tener al menos 4 caracteres.")
    }
    val admin = userDao.getPrimaryAdmin()
      ?: throw BusinessRuleException("No se encontró la cuenta administradora.")
    val valid = withContext(Dispatchers.Default) {
      PasswordHasher.verify(currentPassword, admin.passwordHash, admin.passwordSalt)
    }
    if (!valid) throw BusinessRuleException("La contraseña actual es incorrecta.")
    val hashed = withContext(Dispatchers.Default) { PasswordHasher.hash(newPassword) }
    userDao.update(admin.copy(passwordHash = hashed.hashBase64, passwordSalt = hashed.saltBase64))
  }

  suspend fun createSellerUser(
    displayName: String,
    username: String,
    password: String,
    callerUsername: String? = null,
  ): Result<UserAccountEntity> = runCatching {
    requireAdminCaller(callerUsername)
    val cleanName = displayName.trim()
    val cleanUser = username.trim()
    if (cleanName.isEmpty()) throw BusinessRuleException("Ingresa el nombre del vendedor.")
    if (cleanUser.length < 3) throw BusinessRuleException("El usuario debe tener al menos 3 caracteres.")
    if (cleanUser.any { it.isWhitespace() }) {
      throw BusinessRuleException("El nombre de usuario no debe contener espacios.")
    }
    if (password.length < 4) {
      throw BusinessRuleException("La contraseña o PIN debe tener al menos 4 caracteres.")
    }
    if (userDao.findAnyByUsername(cleanUser) != null) {
      throw BusinessRuleException("Ya existe una cuenta con el usuario $cleanUser.")
    }
    val hashed = withContext(Dispatchers.Default) { PasswordHasher.hash(password) }
    val now = System.currentTimeMillis()
    val entity = UserAccountEntity(
      username = cleanUser,
      displayName = cleanName,
      role = "SELLER",
      passwordHash = hashed.hashBase64,
      passwordSalt = hashed.saltBase64,
      isActive = true,
      createdAt = now,
    )
    val id = userDao.insert(entity)
    entity.copy(id = id)
  }

  suspend fun setUserActive(
    userId: Long,
    active: Boolean,
    callerUsername: String? = null,
  ): Result<Unit> = runCatching {
    requireAdminCaller(callerUsername)
    val user = userDao.getById(userId) ?: throw BusinessRuleException("Usuario no encontrado.")
    if (isOwnerOrAdminRole(user.role)) {
      throw BusinessRuleException("No se puede desactivar la cuenta del dueño o administrador.")
    }
    userDao.update(user.copy(isActive = active))
  }

  suspend fun resetUserPassword(
    userId: Long,
    newPassword: String,
    callerUsername: String? = null,
  ): Result<Unit> = runCatching {
    requireAdminCaller(callerUsername)
    if (newPassword.length < 4) {
      throw BusinessRuleException("La nueva contraseña o PIN debe tener al menos 4 caracteres.")
    }
    val user = userDao.getById(userId) ?: throw BusinessRuleException("Usuario no encontrado.")
    val hashed = withContext(Dispatchers.Default) { PasswordHasher.hash(newPassword) }
    userDao.update(user.copy(passwordHash = hashed.hashBase64, passwordSalt = hashed.saltBase64))
  }

  suspend fun getStockSnapshot(): Map<Long, Double> =
    productDao.getAllProducts().associate { it.id to it.stock }

  suspend fun updateBusinessSettings(
    businessName: String,
    ownerName: String,
    currencyCode: String,
    currencySymbol: String,
    dateFormatPattern: String,
    reportHeaderInfo: String,
    reportFooterNote: String,
    inventoryValuationMethod: String,
    callerUsername: String? = null,
  ): Result<Unit> = runCatching {
    requireAdminCaller(callerUsername)
    val cleanBiz = businessName.trim()
    val cleanOwner = ownerName.trim()
    if (cleanBiz.isEmpty()) throw BusinessRuleException("El nombre del negocio no puede quedar vacío.")
    if (cleanOwner.isEmpty()) throw BusinessRuleException("El nombre del propietario no puede quedar vacío.")
    db.withTransaction {
      val existing = configDao.getConfig() ?: throw BusinessRuleException("Configuración no inicializada.")
      configDao.upsertConfig(
        existing.copy(
          businessName = cleanBiz,
          ownerName = cleanOwner,
          currencyCode = currencyCode,
          currencySymbol = currencySymbol,
          dateFormatPattern = dateFormatPattern,
          reportHeaderInfo = reportHeaderInfo.trim(),
          reportFooterNote = reportFooterNote.trim(),
          inventoryValuationMethod = if (inventoryValuationMethod == "COST_PRICE") "COST_PRICE" else "SALE_PRICE",
          updatedAt = System.currentTimeMillis(),
        )
      )
      seedDefaultDenominationsIfEmpty(currencyCode)
    }
  }

  suspend fun saveProduct(
    existingId: Long?,
    code: String,
    name: String,
    description: String,
    category: String,
    costPriceCents: Long,
    salePriceCents: Long,
    initialStock: Double,
    minStock: Double,
    performedBy: String,
    imagePath: String? = null,
    keepExistingImageWhenNull: Boolean = true,
  ): Result<ProductEntity> = runCatching {
    requireCatalogOrWarehouseCaller(performedBy)
    val cleanCode = code.trim().uppercase()
    val cleanName = name.trim()
    val cleanCategory = category.trim().ifEmpty { "General" }
    if (cleanCode.isEmpty()) throw BusinessRuleException("El código del producto es obligatorio.")
    if (cleanName.isEmpty()) throw BusinessRuleException("El nombre del producto es obligatorio.")
    if (costPriceCents < 0L || salePriceCents < 0L) {
      throw BusinessRuleException("Los precios no pueden ser negativos.")
    }
    if (minStock < 0.0) throw BusinessRuleException("El inventario mínimo no puede ser negativo.")
    if (existingId == null && initialStock < 0.0) {
      throw BusinessRuleException("Las existencias iniciales no pueden ser negativas.")
    }

    val now = System.currentTimeMillis()
    db.withTransaction {
      val duplicate = productDao.getByCode(cleanCode)
      if (duplicate != null && duplicate.id != existingId) {
        throw BusinessRuleException("Ya existe otro producto con el código $cleanCode.")
      }

      if (existingId == null) {
        val entity = ProductEntity(
          code = cleanCode,
          name = cleanName,
          description = description.trim(),
          category = cleanCategory,
          costPriceCents = costPriceCents,
          salePriceCents = salePriceCents,
          stock = initialStock,
          minStock = minStock,
          imagePath = imagePath,
          isActive = true,
          createdAt = now,
          updatedAt = now,
        )
        val newId = productDao.insert(entity)
        if (initialStock > 0.0) {
          movementDao.insert(
            InventoryMovementEntity(
              productId = newId,
              productCodeSnapshot = cleanCode,
              productNameSnapshot = cleanName,
              type = MovementType.ENTRY,
              quantityDelta = initialStock,
              previousStock = 0.0,
              newStock = initialStock,
              unitCostCents = costPriceCents,
              reason = "Existencia inicial al crear producto",
              referenceType = "PRODUCT_INIT",
              referenceId = newId,
              performedBy = performedBy,
              timestamp = now,
            )
          )
        }
        entity.copy(id = newId)
      } else {
        val current = productDao.getById(existingId)
          ?: throw BusinessRuleException("Producto no encontrado.")
        val resolvedImage = when {
          imagePath != null -> imagePath
          keepExistingImageWhenNull -> current.imagePath
          else -> null
        }
        val updated = current.copy(
          code = cleanCode,
          name = cleanName,
          description = description.trim(),
          category = cleanCategory,
          costPriceCents = costPriceCents,
          salePriceCents = salePriceCents,
          minStock = minStock,
          imagePath = resolvedImage,
          updatedAt = now,
        )
        productDao.update(updated)
        updated
      }
    }.also { saved ->
      if (!cleanCategory.equals("General", ignoreCase = true)) {
        sessionPreferences.addSavedCategory(cleanCategory)
      }
      if (saved.stock > saved.minStock) {
        sessionPreferences.clearAlertedLowStockProductIds(listOf(saved.id))
      }
    }
  }

  suspend fun setProductActive(
    productId: Long,
    active: Boolean,
    callerUsername: String? = null,
  ): Result<Unit> = runCatching {
    requireAdminCaller(callerUsername)
    val now = System.currentTimeMillis()
    db.withTransaction {
      val product = productDao.getById(productId) ?: throw BusinessRuleException("Producto no encontrado.")
      if (active == product.isActive) return@withTransaction
      if (!active && product.stock > 0.0001) {
        throw BusinessRuleException(
          "El producto tiene stock (${Formatters.formatQuantity(product.stock)}). Ajusta su existencia a 0 antes de archivarlo."
        )
      }
      productDao.update(product.copy(isActive = active, updatedAt = now))
    }
    if (!active) {
      sessionPreferences.clearAlertedLowStockProductIds(listOf(productId))
    }
  }

  suspend fun addSavedCategory(name: String, callerUsername: String? = null): Result<Unit> = runCatching {
    requireCatalogOrWarehouseCaller(callerUsername)
    val clean = name.trim()
    if (clean.isEmpty()) throw BusinessRuleException("Ingresa un nombre de categoría.")
    sessionPreferences.addSavedCategory(clean)
  }

  suspend fun renameCategory(
    oldName: String,
    newName: String,
    callerUsername: String? = null,
  ): Result<Unit> = runCatching {
    requireCatalogOrWarehouseCaller(callerUsername)
    val cleanOld = oldName.trim()
    val cleanNew = newName.trim()
    if (cleanOld.isEmpty() || cleanNew.isEmpty()) throw BusinessRuleException("Nombre de categoría inválido.")
    if (cleanOld.equals("General", ignoreCase = true)) {
      throw BusinessRuleException("La categoría General no se puede renombrar.")
    }
    db.withTransaction {
      productDao.renameCategory(cleanOld, cleanNew, System.currentTimeMillis())
    }
    sessionPreferences.renameSavedCategory(cleanOld, cleanNew)
  }

  suspend fun removeCategory(name: String, callerUsername: String? = null): Result<Unit> = runCatching {
    requireCatalogOrWarehouseCaller(callerUsername)
    val clean = name.trim()
    if (clean.equals("General", ignoreCase = true)) {
      throw BusinessRuleException("La categoría General no se puede eliminar.")
    }
    db.withTransaction {
      productDao.renameCategory(clean, "General", System.currentTimeMillis())
    }
    sessionPreferences.removeSavedCategory(clean)
  }

  suspend fun updateProductSalePrice(
    productId: Long,
    newSalePriceCents: Long,
    callerUsername: String? = null,
  ): Result<ProductEntity> = runCatching {
    requireCatalogOrWarehouseCaller(callerUsername)
    if (newSalePriceCents < 0L) throw BusinessRuleException("El precio de venta no puede ser negativo.")
    db.withTransaction {
      val current = productDao.getById(productId) ?: throw BusinessRuleException("Producto no encontrado.")
      val updated = current.copy(salePriceCents = newSalePriceCents, updatedAt = System.currentTimeMillis())
      productDao.update(updated)
      updated
    }
  }

  suspend fun recordInventoryMovement(
    productId: Long,
    type: MovementType,
    quantity: Double,
    reason: String,
    performedBy: String,
    allowNegativeAuthorized: Boolean = false,
    unitCostCents: Long? = null,
    timestamp: Long? = null,
    referenceType: String? = null,
    referenceId: Long? = null,
    newSalePriceCents: Long? = null,
  ): Result<Unit> = runCatching {
    requireAdminCaller(performedBy)
    ensureShiftOpen()
    if (quantity <= 0.0 && type != MovementType.ADJUSTMENT) {
      throw BusinessRuleException("La cantidad debe ser mayor a cero.")
    }
    if (type == MovementType.ADJUSTMENT && quantity == 0.0) {
      throw BusinessRuleException("El ajuste de cantidad no puede ser cero.")
    }
    if (newSalePriceCents != null && newSalePriceCents < 0L) {
      throw BusinessRuleException("El precio de venta no puede ser negativo.")
    }
    val rawReason = reason.trim()
    val cleanReason = if (rawReason.isEmpty() && type == MovementType.ENTRY) {
      "Entrada manual de inventario"
    } else {
      rawReason
    }
    if (cleanReason.isEmpty()) {
      throw BusinessRuleException("Indica el motivo del movimiento de inventario.")
    }

    val delta = when (type) {
      MovementType.ENTRY, MovementType.PURCHASE, MovementType.RETURN_IN -> abs(quantity)
      MovementType.EXIT, MovementType.SALE, MovementType.RETURN_OUT, MovementType.LOSS, MovementType.DAMAGED -> -abs(quantity)
      MovementType.ADJUSTMENT -> quantity
    }

    val now = timestamp ?: System.currentTimeMillis()
    db.withTransaction {
      val product = productDao.getById(productId)
        ?: throw BusinessRuleException("Producto no encontrado.")
      val newStock = product.stock + delta
      val effectiveCost = unitCostCents ?: product.costPriceCents
      val newCost = if (delta > 0.0 && unitCostCents != null) {
        val currentStock = product.stock.coerceAtLeast(0.0)
        if (currentStock + delta > 0.0) {
          ((currentStock * product.costPriceCents.toDouble() + delta * unitCostCents.toDouble()) /
            (currentStock + delta)).roundToLong()
        } else {
          unitCostCents
        }
      } else {
        product.costPriceCents
      }
      if (newStock < -0.0001 && !allowNegativeAuthorized) {
        throw BusinessRuleException(
          "Existencias insuficientes para ${product.name} (disponible: ${product.stock}). Requiere autorización expresa del administrador para quedar en negativo."
        )
      }
      val finalReason = if (newStock < 0.0 && allowNegativeAuthorized) {
        "$cleanReason [Autorización expresa de inventario negativo]"
      } else {
        cleanReason
      }
      productDao.update(
        product.copy(
          stock = newStock,
          costPriceCents = newCost,
          salePriceCents = newSalePriceCents ?: product.salePriceCents,
          updatedAt = now,
        )
      )
      movementDao.insert(
        InventoryMovementEntity(
          productId = product.id,
          productCodeSnapshot = product.code,
          productNameSnapshot = product.name,
          type = type,
          quantityDelta = delta,
          previousStock = product.stock,
          newStock = newStock,
          unitCostCents = effectiveCost,
          reason = finalReason,
          referenceType = referenceType ?: "MANUAL",
          referenceId = referenceId,
          performedBy = performedBy,
          timestamp = now,
        )
      )
      newStock > product.minStock
    }.let { recoveredAboveMin ->
      if (recoveredAboveMin) {
        sessionPreferences.clearAlertedLowStockProductIds(listOf(productId))
      }
    }
  }

  suspend fun confirmSale(
    lines: List<SaleCartLine>,
    discountCents: Long,
    paymentMethod: PaymentMethod,
    amountPaidCents: Long,
    notes: String,
    performedBy: String,
    customerName: String = "",
    paymentAccountId: Long? = null,
    clientOperationId: String = UUID.randomUUID().toString(),
  ): Result<SaleWithItems> = runCatching {
    ensureShiftOpen()
    if (lines.isEmpty()) throw BusinessRuleException("Agrega al menos un producto a la venta.")
    if (discountCents < 0L) throw BusinessRuleException("El descuento no puede ser negativo.")

    val now = System.currentTimeMillis()
    val saleId = db.withTransaction {
      val existingOp = saleDao.findByOperationId(clientOperationId)
      if (existingOp != null) {
        return@withTransaction existingOp.id
      }

      var subtotalCents = 0L
      var totalCostCents = 0L
      val itemsToInsert = mutableListOf<SaleItemEntity>()
      val movementsToInsert = mutableListOf<InventoryMovementEntity>()

      for (line in lines) {
        if (line.quantity <= 0.0) throw BusinessRuleException("Todas las cantidades deben ser mayores a cero.")
        val product = productDao.getById(line.productId)
          ?: throw BusinessRuleException("Producto no encontrado.")
        val newStock = product.stock - line.quantity
        if (newStock < -0.0001) {
          throw BusinessRuleException("Stock insuficiente para ${product.name} (disponible: ${product.stock}).")
        }
        val cleanNewStock = if (abs(newStock) < 0.0001) 0.0 else newStock
        val lineTotal = (product.salePriceCents.toDouble() * line.quantity).roundToLong()
        val lineCost = (product.costPriceCents.toDouble() * line.quantity).roundToLong()

        subtotalCents += lineTotal
        totalCostCents += lineCost

        productDao.update(product.copy(stock = cleanNewStock, updatedAt = now))
        itemsToInsert.add(
          SaleItemEntity(
            saleId = 0L,
            productId = product.id,
            productCodeSnapshot = product.code,
            productNameSnapshot = product.name,
            quantity = line.quantity,
            unitPriceCents = product.salePriceCents,
            unitCostCents = product.costPriceCents,
            lineTotalCents = lineTotal,
            lineCostCents = lineCost,
          )
        )
        movementsToInsert.add(
          InventoryMovementEntity(
            productId = product.id,
            productCodeSnapshot = product.code,
            productNameSnapshot = product.name,
            type = MovementType.SALE,
            quantityDelta = -line.quantity,
            previousStock = product.stock,
            newStock = cleanNewStock,
            unitCostCents = product.costPriceCents,
            reason = "Venta POS",
            referenceType = "SALE",
            performedBy = performedBy,
            timestamp = now,
          )
        )
      }

      if (discountCents > subtotalCents) {
        throw BusinessRuleException("El descuento no puede superar el subtotal de la venta.")
      }
      val totalCents = subtotalCents - discountCents
      val effectivePaid = if (paymentMethod == PaymentMethod.CASH) amountPaidCents else totalCents
      if (effectivePaid < totalCents) {
        throw BusinessRuleException("El monto recibido es menor al total a cobrar.")
      }
      val changeCents = effectivePaid - totalCents
      val grossProfitCents = totalCents - totalCostCents
      val receiptNum = "V-${(now % 100_000_000L).toString().padStart(8, '0')}"
      val cfg = configDao.getConfig()
      val account = paymentAccountId?.let { paymentAccountDao.getById(it) }
      val accountLabel = account?.let { "${it.bankName} • ****${it.lastFourDigits}" } ?: ""

      val newSaleId = saleDao.insertSale(
        SaleEntity(
          receiptNumber = receiptNum,
          clientOperationId = clientOperationId,
          customerName = customerName.trim(),
          currencyCode = cfg?.currencyCode ?: "CUP",
          currencySymbol = cfg?.currencySymbol ?: "CUP ",
          subtotalCents = subtotalCents,
          discountCents = discountCents,
          totalCents = totalCents,
          totalCostCents = totalCostCents,
          grossProfitCents = grossProfitCents,
          paymentMethod = paymentMethod.label,
          paymentAccountId = account?.id,
          paymentAccountLabel = accountLabel,
          amountPaidCents = effectivePaid,
          changeCents = changeCents,
          notes = notes.trim(),
          performedBy = performedBy,
          timestamp = now,
          shiftId = currentShiftId(),
        )
      )

      saleDao.insertItems(itemsToInsert.map { it.copy(saleId = newSaleId) })
      for (mv in movementsToInsert) {
        movementDao.insert(mv.copy(referenceId = newSaleId, reason = "Venta $receiptNum"))
      }

      if (totalCents > 0L && paymentMethod != PaymentMethod.CREDIT && paymentMethod != PaymentMethod.OWNER) {
        cashDao.insert(
          CashMovementEntity(
            type = CashMovementType.SALE_INCOME,
            amountCents = totalCents,
            isIncome = true,
            paymentChannel = paymentMethod.label,
            description = "Cobro venta $receiptNum (${paymentMethod.label})",
            referenceType = "SALE",
            referenceId = newSaleId,
            performedBy = performedBy,
            timestamp = now,
            shiftId = currentShiftId(),
          )
        )
      }
      newSaleId
    }

    saleDao.getSaleWithItems(saleId)
      ?: throw BusinessRuleException("No se pudo recuperar el comprobante de venta.")
  }

  suspend fun processSaleReturn(
    saleId: Long,
    returnLines: List<SaleReturnLine>,
    refundMethod: PaymentMethod,
    reason: String,
    performedBy: String,
  ): Result<SaleWithItems> = runCatching {
    ensureShiftOpen()
    if (refundMethod != PaymentMethod.CASH &&
      refundMethod != PaymentMethod.TRANSFER &&
      refundMethod != PaymentMethod.TRANSFERMOVIL
    ) {
      throw BusinessRuleException("El reembolso debe ser en Efectivo o Transferencia.")
    }
    val validLines = returnLines.filter { it.quantity > 0.0001 }
    if (validLines.isEmpty()) {
      throw BusinessRuleException("Selecciona al menos un producto y cantidad a devolver.")
    }
    val cleanReason = reason.trim().ifEmpty { "Devolución de cliente" }
    val now = System.currentTimeMillis()
    val cfg = configDao.getConfig()
    val sym = cfg?.currencySymbol ?: "CUP "

    val recoveredIds = mutableListOf<Long>()
    db.withTransaction {
      val activeShift = workShiftDao.getActive()
        ?: throw BusinessRuleException("Abre un turno antes de registrar una devolución.")
      val saleWithItems = saleDao.getSaleWithItems(saleId)
        ?: throw BusinessRuleException("Venta no encontrada.")
      val sale = saleWithItems.sale
      if (sale.isFullyReturned) {
        throw BusinessRuleException("Esta venta ya fue devuelta en su totalidad.")
      }

      val itemsById = saleWithItems.items.associateBy { it.id }.toMutableMap()
      val updatedItemIds = linkedSetOf<Long>()
      var rawReturnSubtotalCents = 0L
      var returnCostCents = 0L
      val itemSummaries = mutableListOf<String>()

      for (req in validLines) {
        val item = itemsById[req.saleItemId]
          ?: throw BusinessRuleException("Artículo de venta no encontrado.")
        val remaining = item.remainingReturnableQuantity
        if (req.quantity > remaining + 0.0001) {
          throw BusinessRuleException(
            "La cantidad a devolver de ${item.productNameSnapshot} supera lo disponible (${Formatters.formatQuantity(remaining)})."
          )
        }
        val cleanQty = req.quantity.coerceAtMost(remaining)
        val rawLineRefund = if (abs(cleanQty - item.quantity) < 0.0001) {
          item.lineTotalCents
        } else {
          (item.unitPriceCents.toDouble() * cleanQty).roundToLong()
        }
        val itemCost = (item.unitCostCents.toDouble() * cleanQty).roundToLong()
        rawReturnSubtotalCents += rawLineRefund
        returnCostCents += itemCost

        val nextReturnedQty = (item.returnedQuantity + cleanQty).coerceAtMost(item.quantity)
        itemsById[item.id] = item.copy(returnedQuantity = nextReturnedQty)
        updatedItemIds += item.id

        val product = productDao.getById(item.productId)
        if (product != null) {
          if (req.restockToSellable) {
            val newStock = product.stock + cleanQty
            productDao.update(product.copy(stock = newStock, updatedAt = now))
            if (newStock > product.minStock) recoveredIds += product.id
            movementDao.insert(
              InventoryMovementEntity(
                productId = product.id,
                productCodeSnapshot = product.code,
                productNameSnapshot = product.name,
                type = MovementType.RETURN_IN,
                quantityDelta = cleanQty,
                previousStock = product.stock,
                newStock = newStock,
                unitCostCents = item.unitCostCents,
                reason = "Devolución venta ${sale.receiptNumber}: $cleanReason",
                referenceType = "SALE_RETURN",
                referenceId = sale.id,
                performedBy = performedBy,
                timestamp = now,
              )
            )
            itemSummaries += "${Formatters.formatQuantity(cleanQty)}x ${item.productNameSnapshot} (al stock)"
          } else {
            // Entra como devolución del cliente y sale inmediatamente como producto dañado/defectuoso sin reponer stock vendible.
            val intermediateStock = product.stock + cleanQty
            movementDao.insert(
              InventoryMovementEntity(
                productId = product.id,
                productCodeSnapshot = product.code,
                productNameSnapshot = product.name,
                type = MovementType.RETURN_IN,
                quantityDelta = cleanQty,
                previousStock = product.stock,
                newStock = intermediateStock,
                unitCostCents = item.unitCostCents,
                reason = "Devolución defectuosa ${sale.receiptNumber}: $cleanReason",
                referenceType = "SALE_RETURN",
                referenceId = sale.id,
                performedBy = performedBy,
                timestamp = now,
              )
            )
            movementDao.insert(
              InventoryMovementEntity(
                productId = product.id,
                productCodeSnapshot = product.code,
                productNameSnapshot = product.name,
                type = MovementType.DAMAGED,
                quantityDelta = -cleanQty,
                previousStock = intermediateStock,
                newStock = product.stock,
                unitCostCents = item.unitCostCents,
                reason = "Defectuoso en devolución ${sale.receiptNumber}: $cleanReason",
                referenceType = "SALE_RETURN_DEFECTIVE",
                referenceId = sale.id,
                performedBy = performedBy,
                timestamp = now,
              )
            )
            itemSummaries += "${Formatters.formatQuantity(cleanQty)}x ${item.productNameSnapshot} (defectuoso)"
          }
        }
      }

      val finalUpdatedItems = updatedItemIds.mapNotNull { itemsById[it] }
      val allItemsAfter = saleWithItems.items.map { orig ->
        itemsById[orig.id] ?: orig
      }
      val allReturnedAfter = allItemsAfter.all { it.remainingReturnableQuantity <= 0.0001 }
      val maxRefundRemaining = sale.netTotalCents
      val refundCents = if (allReturnedAfter) {
        maxRefundRemaining
      } else {
        val ratio = if (sale.subtotalCents > 0L) {
          sale.totalCents.toDouble() / sale.subtotalCents.toDouble()
        } else {
          1.0
        }
        (rawReturnSubtotalCents.toDouble() * ratio).roundToLong().coerceIn(0L, maxRefundRemaining)
      }

      val shiftCashMovements = cashDao.getAll().filter { it.shiftId == activeShift.id }
      val (cashAvail, transferAvail) = computeCurrentShiftChannelBalances(activeShift, shiftCashMovements)
      val avail = if (refundMethod == PaymentMethod.CASH) cashAvail else transferAvail
      val channelPortion = minOf(refundCents, avail).coerceAtLeast(0L)
      val ownerPortion = (refundCents - channelPortion).coerceAtLeast(0L)

      val paymentDetail = when {
        ownerPortion > 0L && channelPortion > 0L ->
          "${refundMethod.label} (${Formatters.formatMoney(channelPortion, sym)}) + Capital+ (${Formatters.formatMoney(ownerPortion, sym)})"
        ownerPortion > 0L -> "Capital+ (${Formatters.formatMoney(ownerPortion, sym)})"
        else -> refundMethod.label
      }

      val noteEntry = "${Formatters.formatDateTime(now, cfg?.dateFormatPattern ?: "dd/MM/yyyy")}: " +
        "${itemSummaries.joinToString(", ")} • Reembolso ${Formatters.formatMoney(refundCents, sym)} ($paymentDetail) • $cleanReason"
      val combinedNotes = listOf(sale.returnNotes.trim(), noteEntry).filter { it.isNotEmpty() }.joinToString("\n")

      saleDao.updateSaleItems(finalUpdatedItems)
      saleDao.updateSale(
        sale.copy(
          returnedCents = (sale.returnedCents + refundCents).coerceAtMost(sale.totalCents),
          returnedCostCents = (sale.returnedCostCents + returnCostCents).coerceAtMost(sale.totalCostCents),
          returnNotes = combinedNotes,
        )
      )

      if (channelPortion > 0L) {
        cashDao.insert(
          CashMovementEntity(
            type = CashMovementType.SALE_RETURN,
            amountCents = channelPortion,
            isIncome = false,
            paymentChannel = refundMethod.label,
            description = "Devolución venta ${sale.receiptNumber} ($paymentDetail) - $cleanReason",
            referenceType = "SALE_RETURN",
            referenceId = sale.id,
            performedBy = performedBy,
            timestamp = now,
            shiftId = activeShift.id,
          )
        )
      }
    }
    if (recoveredIds.isNotEmpty()) {
      sessionPreferences.clearAlertedLowStockProductIds(recoveredIds)
    }

    saleDao.getSaleWithItems(saleId)
      ?: throw BusinessRuleException("No se pudo recuperar la venta actualizada.")
  }

  suspend fun confirmPurchase(
    supplierName: String,
    purchaseDate: Long,
    lines: List<PurchaseCartLine>,
    paymentMethod: PaymentMethod,
    notes: String,
    performedBy: String,
    clientOperationId: String = UUID.randomUUID().toString(),
  ): Result<Long> = runCatching {
    requireCatalogOrWarehouseCaller(performedBy)
    if (paymentMethod != PaymentMethod.CASH &&
      paymentMethod != PaymentMethod.TRANSFER &&
      paymentMethod != PaymentMethod.TRANSFERMOVIL &&
      paymentMethod != PaymentMethod.OWNER
    ) {
      throw BusinessRuleException("Las entradas de inventario solo permiten Efectivo, Transfermóvil o Capital+.")
    }
    val cleanSupplier = supplierName.trim()
    if (cleanSupplier.isEmpty()) throw BusinessRuleException("Ingresa el nombre del proveedor.")
    if (lines.isEmpty()) throw BusinessRuleException("Agrega al menos un producto a la compra.")

    val now = System.currentTimeMillis()
    val cfg = configDao.getConfig()
    val sym = cfg?.currencySymbol ?: "CUP "

    db.withTransaction {
      val existingOp = purchaseDao.findByOperationId(clientOperationId)
      if (existingOp != null) return@withTransaction existingOp.id to emptyList()

      val activeShift = workShiftDao.getActive()
      if (activeShift == null && paymentMethod != PaymentMethod.OWNER) {
        throw BusinessRuleException("Con el turno cerrado solo puedes registrar entradas desde Capital+.")
      }

      var totalCents = 0L
      val itemsToInsert = mutableListOf<PurchaseItemEntity>()
      val movementsToInsert = mutableListOf<InventoryMovementEntity>()

      for (line in lines) {
        if (line.quantity <= 0.0) throw BusinessRuleException("Todas las cantidades deben ser mayores a cero.")
        if (line.unitCostCents < 0L) throw BusinessRuleException("El costo unitario no puede ser negativo.")

        val product = productDao.getById(line.productId)
          ?: throw BusinessRuleException("Producto no encontrado.")
        val lineTotal = (line.unitCostCents.toDouble() * line.quantity).roundToLong()
        totalCents += lineTotal

        // Weighted Average Cost (Costo Promedio Ponderado)
        val currentPositiveStock = product.stock.coerceAtLeast(0.0)
        val totalStockAfter = currentPositiveStock + line.quantity
        val weightedCostCents = if (totalStockAfter > 0.0) {
          val oldInventoryValue = currentPositiveStock * product.costPriceCents.toDouble()
          val incomingValue = line.quantity * line.unitCostCents.toDouble()
          ((oldInventoryValue + incomingValue) / totalStockAfter).roundToLong()
        } else {
          line.unitCostCents
        }

        val newStock = product.stock + line.quantity
        productDao.update(
          product.copy(
            stock = newStock,
            costPriceCents = weightedCostCents,
            updatedAt = now,
          )
        )

        itemsToInsert.add(
          PurchaseItemEntity(
            purchaseId = 0L,
            productId = product.id,
            productCodeSnapshot = product.code,
            productNameSnapshot = product.name,
            quantity = line.quantity,
            unitCostCents = line.unitCostCents,
            lineTotalCents = lineTotal,
          )
        )

        movementsToInsert.add(
          InventoryMovementEntity(
            productId = product.id,
            productCodeSnapshot = product.code,
            productNameSnapshot = product.name,
            type = MovementType.PURCHASE,
            quantityDelta = line.quantity,
            previousStock = product.stock,
            newStock = newStock,
            unitCostCents = line.unitCostCents,
            reason = "Compra a $cleanSupplier",
            referenceType = "PURCHASE",
            performedBy = performedBy,
            timestamp = purchaseDate,
          )
        )
      }

      val (channelPortion, ownerPortion) = if (activeShift == null || paymentMethod == PaymentMethod.OWNER) {
        0L to totalCents
      } else {
        val shiftCashMovements = cashDao.getAll().filter { it.shiftId == activeShift.id }
        val (cashAvail, transferAvail) = computeCurrentShiftChannelBalances(activeShift, shiftCashMovements)
        val available = if (paymentMethod == PaymentMethod.CASH) cashAvail else transferAvail
        val deducted = minOf(totalCents, available).coerceAtLeast(0L)
        val remainderOwner = (totalCents - deducted).coerceAtLeast(0L)
        deducted to remainderOwner
      }

      val paymentLabel = when {
        paymentMethod == PaymentMethod.OWNER || (channelPortion == 0L && ownerPortion > 0L) ->
          PaymentMethod.OWNER.label
        ownerPortion > 0L && channelPortion > 0L ->
          "${paymentMethod.label} (${Formatters.formatMoney(channelPortion, sym)}) + Capital+ (${Formatters.formatMoney(ownerPortion, sym)})"
        else -> paymentMethod.label
      }

      val invoiceNum = "C-${(now % 100_000_000L).toString().padStart(8, '0')}"
      val purchaseId = purchaseDao.insertPurchase(
        PurchaseEntity(
          invoiceNumber = invoiceNum,
          clientOperationId = clientOperationId,
          supplierName = cleanSupplier,
          totalCents = totalCents,
          paymentMethod = paymentLabel,
          isPaid = true,
          notes = notes.trim(),
          performedBy = performedBy,
          purchaseDate = purchaseDate,
          createdAt = now,
          shiftId = activeShift?.id,
        )
      )

      purchaseDao.insertItems(itemsToInsert.map { it.copy(purchaseId = purchaseId) })
      for (mv in movementsToInsert) {
        movementDao.insert(mv.copy(referenceId = purchaseId, reason = "Compra $invoiceNum - $cleanSupplier"))
      }

      if (activeShift != null && channelPortion > 0L && paymentMethod != PaymentMethod.OWNER) {
        cashDao.insert(
          CashMovementEntity(
            type = CashMovementType.PURCHASE_PAYMENT,
            amountCents = channelPortion,
            isIncome = false,
            paymentChannel = paymentMethod.label,
            description = "Pago compra $invoiceNum ($cleanSupplier - $paymentLabel)",
            referenceType = "PURCHASE",
            referenceId = purchaseId,
            performedBy = performedBy,
            timestamp = purchaseDate,
            shiftId = activeShift.id,
          )
        )
      }
      val purchasedRecoveredIds = lines.mapNotNull { line ->
        val p = productDao.getById(line.productId)
        if (p != null && p.stock > p.minStock) p.id else null
      }
      purchaseId to purchasedRecoveredIds
    }.let { (purchaseId, recoveredIds) ->
      if (recoveredIds.isNotEmpty()) {
        sessionPreferences.clearAlertedLowStockProductIds(recoveredIds)
      }
      purchaseId
    }
  }

  suspend fun markPurchaseAsPaid(purchaseId: Long, paymentMethod: PaymentMethod, performedBy: String): Result<Unit> = runCatching {
    requireAdminCaller(performedBy)
    ensureShiftOpen()
    if (paymentMethod != PaymentMethod.CASH &&
      paymentMethod != PaymentMethod.TRANSFER &&
      paymentMethod != PaymentMethod.TRANSFERMOVIL &&
      paymentMethod != PaymentMethod.OWNER
    ) {
      throw BusinessRuleException("Las entradas solo permiten Efectivo, Transfermóvil o Aporte del dueño.")
    }
    val now = System.currentTimeMillis()
    db.withTransaction {
      val purchase = purchaseDao.getById(purchaseId) ?: throw BusinessRuleException("Compra no encontrada.")
      if (purchase.isPaid) throw BusinessRuleException("Esta compra ya fue pagada.")
      purchaseDao.updatePurchase(purchase.copy(isPaid = true, paymentMethod = paymentMethod.label))
      if (purchase.totalCents > 0L && paymentMethod != PaymentMethod.OWNER) {
        cashDao.insert(
          CashMovementEntity(
            type = CashMovementType.PURCHASE_PAYMENT,
            amountCents = purchase.totalCents,
            isIncome = false,
            paymentChannel = paymentMethod.label,
            description = "Liquidación compra ${purchase.invoiceNumber} (${purchase.supplierName} - ${paymentMethod.label})",
            referenceType = "PURCHASE",
            referenceId = purchase.id,
            performedBy = performedBy,
            timestamp = now,
            shiftId = currentShiftId(),
          )
        )
      }
    }
  }

  suspend fun recordExpense(
    category: ExpenseCategory,
    concept: String,
    amountCents: Long,
    expenseDate: Long,
    paymentMethod: PaymentMethod,
    notes: String,
    performedBy: String,
    clientOperationId: String = UUID.randomUUID().toString(),
  ): Result<Long> = runCatching {
    ensureShiftOpen()
    if (paymentMethod != PaymentMethod.CASH &&
      paymentMethod != PaymentMethod.TRANSFER &&
      paymentMethod != PaymentMethod.TRANSFERMOVIL
    ) {
      throw BusinessRuleException("Los gastos solo pueden pagarse en efectivo o Transfermóvil.")
    }
    val cleanConcept = concept.trim()
    if (cleanConcept.isEmpty()) throw BusinessRuleException("Ingresa el concepto del gasto.")
    if (amountCents <= 0L) throw BusinessRuleException("El importe del gasto debe ser mayor a cero.")

    val now = System.currentTimeMillis()
    db.withTransaction {
      val existingOp = expenseDao.findByOperationId(clientOperationId)
      if (existingOp != null) return@withTransaction existingOp.id

      val expenseId = expenseDao.insert(
        ExpenseEntity(
          clientOperationId = clientOperationId,
          category = category.label,
          concept = cleanConcept,
          amountCents = amountCents,
          paymentMethod = paymentMethod.label,
          notes = notes.trim(),
          performedBy = performedBy,
          expenseDate = expenseDate,
          createdAt = now,
          shiftId = currentShiftId(),
        )
      )

      cashDao.insert(
        CashMovementEntity(
          type = CashMovementType.EXPENSE,
          amountCents = amountCents,
          isIncome = false,
          paymentChannel = paymentMethod.label,
          description = "Gasto (${category.label}): $cleanConcept (${paymentMethod.label})",
          referenceType = "EXPENSE",
          referenceId = expenseId,
          performedBy = performedBy,
          timestamp = expenseDate,
          shiftId = currentShiftId(),
        )
      )
      expenseId
    }
  }

  private suspend fun validateExpenseMutationAllowed(
    existing: ExpenseEntity,
    callerUsername: String,
  ) {
    val cleanCaller = callerUsername.trim()
    val caller = userDao.findAnyByUsername(cleanCaller)
      ?: sessionPreferences.loggedInUsername.first()?.let { userDao.findAnyByUsername(it) }
    val isSeller = caller?.role.equals("SELLER", ignoreCase = true)

    val shift = existing.shiftId?.let { workShiftDao.getById(it) }
    if (shift != null && shift.closedAt != null) {
      throw BusinessRuleException(
        "Este gasto pertenece al turno cerrado #${shift.id}. Reabre ese turno para editarlo o eliminarlo."
      )
    }
    if (isSeller) {
      val activeShift = workShiftDao.getActive()
        ?: throw BusinessRuleException("Solo puedes modificar gastos mientras haya un turno abierto.")
      if (existing.shiftId != activeShift.id) {
        throw BusinessRuleException("El vendedor solo puede modificar gastos del turno abierto actual.")
      }
      val ownerActor = caller?.username ?: cleanCaller
      if (!existing.performedBy.equals(ownerActor, ignoreCase = true)) {
        throw BusinessRuleException("Solo puedes modificar los gastos que registraste en tu sesión.")
      }
    }
  }

  suspend fun updateExpense(
    expenseId: Long,
    category: ExpenseCategory,
    concept: String,
    amountCents: Long,
    expenseDate: Long,
    paymentMethod: PaymentMethod,
    notes: String,
    callerUsername: String,
  ): Result<ExpenseEntity> = runCatching {
    if (paymentMethod != PaymentMethod.CASH &&
      paymentMethod != PaymentMethod.TRANSFER &&
      paymentMethod != PaymentMethod.TRANSFERMOVIL
    ) {
      throw BusinessRuleException("Los gastos solo pueden pagarse en efectivo o Transfermóvil.")
    }
    val cleanConcept = concept.trim()
    if (cleanConcept.isEmpty()) throw BusinessRuleException("Ingresa el concepto del gasto.")
    if (amountCents <= 0L) throw BusinessRuleException("El importe del gasto debe ser mayor a cero.")

    db.withTransaction {
      val existing = expenseDao.getById(expenseId)
        ?: throw BusinessRuleException("Gasto no encontrado.")
      validateExpenseMutationAllowed(existing, callerUsername)
      val updated = existing.copy(
        category = category.label,
        concept = cleanConcept,
        amountCents = amountCents,
        paymentMethod = paymentMethod.label,
        notes = notes.trim(),
        expenseDate = expenseDate,
      )
      expenseDao.update(updated)
      val existingCash = cashDao.findByReference("EXPENSE", expenseId)
      val desc = "Gasto (${category.label}): $cleanConcept (${paymentMethod.label})"
      if (existingCash != null) {
        cashDao.update(
          existingCash.copy(
            amountCents = amountCents,
            paymentChannel = paymentMethod.label,
            description = desc,
            timestamp = expenseDate,
          )
        )
      } else {
        cashDao.insert(
          CashMovementEntity(
            type = CashMovementType.EXPENSE,
            amountCents = amountCents,
            isIncome = false,
            paymentChannel = paymentMethod.label,
            description = desc,
            referenceType = "EXPENSE",
            referenceId = expenseId,
            performedBy = existing.performedBy,
            timestamp = expenseDate,
            shiftId = existing.shiftId,
          )
        )
      }
      updated
    }
  }

  suspend fun deleteExpense(
    expenseId: Long,
    callerUsername: String,
  ): Result<Unit> = runCatching {
    db.withTransaction {
      val existing = expenseDao.getById(expenseId)
        ?: throw BusinessRuleException("Gasto no encontrado.")
      validateExpenseMutationAllowed(existing, callerUsername)
      cashDao.deleteByReference("EXPENSE", expenseId)
      expenseDao.deleteById(expenseId)
    }
  }

  suspend fun recordManualCashMovement(
    isIncome: Boolean,
    amountCents: Long,
    description: String,
    performedBy: String,
    paymentMethod: PaymentMethod = PaymentMethod.CASH,
  ): Result<Unit> = runCatching {
    requireAdminCaller(performedBy)
    ensureShiftOpen()
    if (paymentMethod == PaymentMethod.CREDIT) {
      throw BusinessRuleException("Selecciona Efectivo, Transfermóvil, Transferencia o Tarjeta.")
    }
    if (isIncome && paymentMethod == PaymentMethod.CARD) {
      throw BusinessRuleException("Las entradas de dinero solo permiten Efectivo, Transfermóvil o Transferencia.")
    }
    if (amountCents <= 0L) throw BusinessRuleException("El monto debe ser mayor a cero.")
    val cleanDesc = description.trim()
    if (cleanDesc.isEmpty()) throw BusinessRuleException("Ingresa una descripción del movimiento de caja.")

    cashDao.insert(
      CashMovementEntity(
        type = if (isIncome) CashMovementType.MANUAL_IN else CashMovementType.MANUAL_OUT,
        amountCents = amountCents,
        isIncome = isIncome,
        paymentChannel = paymentMethod.label,
        description = if (paymentMethod == PaymentMethod.CASH) cleanDesc else "$cleanDesc (${paymentMethod.label})",
        referenceType = "MANUAL_CASH",
        performedBy = performedBy,
        timestamp = System.currentTimeMillis(),
        shiftId = currentShiftId(),
      )
    )
  }

  suspend fun setOpeningCashBalance(newBalanceCents: Long, performedBy: String): Result<Unit> = runCatching {
    requireAdminCaller(performedBy)
    if (newBalanceCents < 0L) throw BusinessRuleException("El saldo inicial no puede ser negativo.")
    val now = System.currentTimeMillis()
    db.withTransaction {
      val config = configDao.getConfig() ?: throw BusinessRuleException("Negocio no configurado.")
      val delta = newBalanceCents - config.initialCashBalanceCents
      configDao.upsertConfig(config.copy(initialCashBalanceCents = newBalanceCents, updatedAt = now))
      if (delta != 0L) {
        cashDao.insert(
          CashMovementEntity(
            type = CashMovementType.OPENING,
            amountCents = abs(delta),
            isIncome = delta > 0L,
            paymentChannel = PaymentMethod.CASH.label,
            description = "Ajuste administrativo de saldo inicial",
            referenceType = "OPENING_ADJUST",
            performedBy = performedBy,
            timestamp = now,
          )
        )
      }
    }
  }

  fun computeCashSummary(movements: List<CashMovementEntity>): CashSummary {
    var opening = 0L
    var sales = 0L
    var manualIn = 0L
    var purchases = 0L
    var expenses = 0L
    var manualOut = 0L

    var physicalCash = 0L
    var bankTransfer = 0L
    var cardBalance = 0L

    for (m in movements) {
      val signed = if (m.isIncome) m.amountCents else -m.amountCents
      when (m.type) {
        CashMovementType.OPENING -> opening += signed
        CashMovementType.SALE_INCOME -> sales += m.amountCents
        CashMovementType.MANUAL_IN -> manualIn += m.amountCents
        CashMovementType.PURCHASE_PAYMENT -> purchases += m.amountCents
        CashMovementType.EXPENSE -> expenses += m.amountCents
        CashMovementType.MANUAL_OUT, CashMovementType.SALE_RETURN -> manualOut += m.amountCents
      }
      when (m.paymentChannel) {
        PaymentMethod.TRANSFER.label,
        PaymentMethod.TRANSFERMOVIL.label,
        -> bankTransfer += signed
        PaymentMethod.CARD.label -> cardBalance += signed
        else -> physicalCash += signed
      }
    }
    return CashSummary(
      initialBalanceCents = opening,
      collectedSalesCents = sales,
      manualInflowsCents = manualIn,
      purchasePaymentsCents = purchases,
      expensesCents = expenses,
      manualOutflowsCents = manualOut,
      physicalCashBalanceCents = physicalCash,
      bankTransferBalanceCents = bankTransfer,
      cardBalanceCents = cardBalance,
    )
  }

  /**
   * Saldo generado únicamente dentro del turno abierto actual para Efectivo físico y Transferencias.
   */
  fun computeCurrentShiftChannelBalances(
    activeShift: WorkShiftEntity?,
    cashMovements: List<CashMovementEntity>,
  ): Pair<Long, Long> {
    if (activeShift == null) return 0L to 0L
    val shiftMovements = cashMovements.filter { it.shiftId == activeShift.id }
    var cashBalance = activeShift.openingCashCents
    var transferBalance = 0L
    for (m in shiftMovements) {
      val signed = if (m.isIncome) m.amountCents else -m.amountCents
      when (m.paymentChannel) {
        PaymentMethod.CASH.label -> cashBalance += signed
        PaymentMethod.TRANSFER.label,
        PaymentMethod.TRANSFERMOVIL.label,
        -> transferBalance += signed
      }
    }
    return cashBalance.coerceAtLeast(0L) to transferBalance.coerceAtLeast(0L)
  }

  fun computeCashAuditSnapshot(
    sales: List<SaleWithItems>,
    purchases: List<PurchaseWithItems>,
    expenses: List<ExpenseEntity>,
    cashMovements: List<CashMovementEntity>,
  ): CashAuditSnapshot {
    var opening = 0L
    var otherInflows = 0L
    var otherOutflows = 0L

    for (m in cashMovements) {
      when (m.type) {
        CashMovementType.OPENING -> opening += if (m.isIncome) m.amountCents else -m.amountCents
        CashMovementType.MANUAL_IN -> if (m.paymentChannel == PaymentMethod.CASH.label) otherInflows += m.amountCents
        CashMovementType.MANUAL_OUT, CashMovementType.SALE_RETURN ->
          if (m.paymentChannel == PaymentMethod.CASH.label) otherOutflows += m.amountCents
        else -> Unit
      }
    }

    var cashSales = 0L
    var transferSales = 0L
    var transfermovilSales = 0L
    var otherSales = 0L

    for (s in sales) {
      val total = s.sale.totalCents
      when (s.sale.paymentMethod) {
        PaymentMethod.CASH.label -> cashSales += total
        PaymentMethod.TRANSFER.label -> transferSales += total
        PaymentMethod.TRANSFERMOVIL.label -> transfermovilSales += total
        else -> otherSales += total
      }
    }

    val cashExpenses = expenses
      .filter { it.paymentMethod == PaymentMethod.CASH.label }
      .sumOf { it.amountCents }

    val cashPurchasePayments = purchases
      .filter { it.purchase.isPaid && it.purchase.paymentMethod == PaymentMethod.CASH.label }
      .sumOf { it.purchase.totalCents }

    val expectedPhysicalCash = opening + cashSales + otherInflows - cashExpenses - cashPurchasePayments - otherOutflows
    val totalAllChannels = computeCashSummary(cashMovements).availableBalanceCents

    return CashAuditSnapshot(
      openingBalanceCents = opening,
      cashSalesCents = cashSales,
      transferSalesCents = transferSales,
      transfermovilSalesCents = transfermovilSales,
      otherPaymentSalesCents = otherSales,
      otherInflowsCents = otherInflows,
      cashExpensesCents = cashExpenses,
      cashPurchasePaymentsCents = cashPurchasePayments,
      otherOutflowsCents = otherOutflows,
      expectedPhysicalCashCents = expectedPhysicalCash,
      totalAllChannelsBalanceCents = totalAllChannels,
    )
  }

  suspend fun saveCashDenomination(
    existingId: Long?,
    currencyCode: String,
    valueCents: Long,
    label: String,
    isCoin: Boolean,
    callerUsername: String? = null,
  ): Result<Unit> = runCatching {
    requireAdminCaller(callerUsername)
    if (valueCents <= 0L) throw BusinessRuleException("El valor nominal debe ser mayor a cero.")
    val cleanCode = currencyCode.trim().uppercase().ifEmpty { "CUP" }
    val cleanLabel = label.trim().ifEmpty { "${Formatters.formatQuantity(valueCents / 100.0)} $cleanCode" }
    val entity = CashDenominationEntity(
      id = existingId ?: 0L,
      currencyCode = cleanCode,
      valueCents = valueCents,
      label = cleanLabel,
      isCoin = isCoin,
      sortOrder = 0,
      isActive = true,
    )
    if (existingId == null) {
      denominationDao.insert(entity)
    } else {
      denominationDao.update(entity)
    }
  }

  suspend fun deleteCashDenomination(id: Long, callerUsername: String? = null): Result<Unit> = runCatching {
    requireAdminCaller(callerUsername)
    denominationDao.deleteById(id)
  }

  suspend fun saveCashAudit(
    snapshot: CashAuditSnapshot,
    countedCashCents: Long,
    denominationBreakdownJson: String,
    notes: String,
    performedBy: String,
  ): Result<Long> = runCatching {
    requireAdminCaller(performedBy)
    if (countedCashCents < 0L) throw BusinessRuleException("El monto contado no puede ser negativo.")
    val now = System.currentTimeMillis()
    val diff = countedCashCents - snapshot.expectedPhysicalCashCents
    cashAuditDao.insert(
      CashAuditEntity(
        auditDate = now,
        openingBalanceCents = snapshot.openingBalanceCents,
        cashSalesCents = snapshot.cashSalesCents,
        transferSalesCents = snapshot.transferSalesCents,
        transfermovilSalesCents = snapshot.transfermovilSalesCents,
        otherPaymentSalesCents = snapshot.otherPaymentSalesCents,
        otherInflowsCents = snapshot.otherInflowsCents,
        expensesCents = snapshot.cashExpensesCents,
        purchasePaymentsCents = snapshot.cashPurchasePaymentsCents,
        otherOutflowsCents = snapshot.otherOutflowsCents,
        expectedCashCents = snapshot.expectedPhysicalCashCents,
        countedCashCents = countedCashCents,
        differenceCents = diff,
        denominationBreakdownJson = denominationBreakdownJson,
        notes = notes.trim(),
        performedBy = performedBy,
        createdAt = now,
      )
    )
  }

  fun buildInventoryAuditDraft(
    products: List<ProductEntity>,
    movements: List<InventoryMovementEntity>,
  ): List<InventoryAuditDraftLine> {
    val byProduct = movements.groupBy { it.productId }
    return products.map { p ->
      val mvs = byProduct[p.id].orEmpty()
      val initial = mvs.filter { it.referenceType == "PRODUCT_INIT" }.sumOf { it.quantityDelta }
      val purchases = mvs.filter { it.type == MovementType.PURCHASE }.sumOf { it.quantityDelta }
      val returnsIn = mvs.filter { it.type == MovementType.RETURN_IN }.sumOf { it.quantityDelta }
      val otherEntries = mvs.filter { it.referenceType != "PRODUCT_INIT" && it.type == MovementType.ENTRY }.sumOf { it.quantityDelta }
      val entries = purchases + returnsIn + otherEntries

      val sales = mvs.filter { it.type == MovementType.SALE }.sumOf { abs(it.quantityDelta) }
      val returnsOut = mvs.filter { it.type == MovementType.RETURN_OUT }.sumOf { abs(it.quantityDelta) }
      val otherExits = mvs.filter {
        it.type in setOf(MovementType.EXIT, MovementType.LOSS, MovementType.DAMAGED)
      }.sumOf { abs(it.quantityDelta) }
      val exits = sales + returnsOut + otherExits

      val adjustments = mvs.filter { it.type == MovementType.ADJUSTMENT }.sumOf { it.quantityDelta }
      InventoryAuditDraftLine(
        productId = p.id,
        code = p.code,
        name = p.name,
        initialStock = initial,
        purchasesQty = purchases,
        returnsInQty = returnsIn,
        otherEntriesQty = otherEntries,
        entriesAndPurchases = entries,
        salesQty = sales,
        returnsOutQty = returnsOut,
        otherExitsQty = otherExits,
        salesAndExits = exits,
        adjustments = adjustments,
        expectedStock = initial + entries - exits + adjustments,
        actualStock = p.stock,
      )
    }
  }

  suspend fun saveInventoryAudit(
    lines: List<InventoryAuditDraftLine>,
    applyAdjustments: Boolean,
    notes: String,
    performedBy: String,
  ): Result<Long> = runCatching {
    requireAdminCaller(performedBy)
    if (lines.isEmpty()) throw BusinessRuleException("No hay productos para auditar.")
    val now = System.currentTimeMillis()
    val discrepancies = lines.count { abs(it.difference) > 0.0001 }
    val cleanNotes = notes.trim()

    db.withTransaction {
      val auditId = invAuditDao.insertAudit(
        InventoryAuditEntity(
          auditDate = now,
          totalProductsCount = lines.size,
          discrepanciesCount = discrepancies,
          notes = cleanNotes,
          performedBy = performedBy,
          createdAt = now,
        )
      )

      val itemEntities = mutableListOf<InventoryAuditItemEntity>()
      for (line in lines) {
        val diff = line.difference
        val shouldAdjust = applyAdjustments && abs(diff) > 0.0001
        if (shouldAdjust) {
          val prod = productDao.getById(line.productId)
          if (prod != null) {
            val prevStock = prod.stock
            val targetStock = line.actualStock.coerceAtLeast(0.0)
            productDao.update(prod.copy(stock = targetStock, updatedAt = now))
            movementDao.insert(
              InventoryMovementEntity(
                productId = prod.id,
                productCodeSnapshot = prod.code,
                productNameSnapshot = prod.name,
                type = MovementType.ADJUSTMENT,
                quantityDelta = targetStock - prevStock,
                previousStock = prevStock,
                newStock = targetStock,
                unitCostCents = prod.costPriceCents,
                reason = if (cleanNotes.isNotBlank()) "Cuadre de inventario: $cleanNotes" else "Ajuste por cuadre físico de inventario",
                referenceType = "INV_AUDIT",
                referenceId = auditId,
                performedBy = performedBy,
                timestamp = now,
              )
            )
          }
        }
        itemEntities.add(
          InventoryAuditItemEntity(
            auditId = auditId,
            productId = line.productId,
            productCodeSnapshot = line.code,
            productNameSnapshot = line.name,
            initialStock = line.initialStock,
            purchasesQty = line.purchasesQty,
            returnsInQty = line.returnsInQty,
            entriesAndPurchases = line.entriesAndPurchases,
            salesQty = line.salesQty,
            returnsOutQty = line.returnsOutQty,
            salesAndExits = line.salesAndExits,
            adjustments = line.adjustments,
            expectedStock = line.expectedStock,
            actualStock = line.actualStock,
            difference = diff,
            adjustmentApplied = shouldAdjust,
          )
        )
      }
      invAuditDao.insertItems(itemEntities)
      val recoveredIds = lines.mapNotNull { line ->
        val p = productDao.getById(line.productId)
        if (p != null && p.stock > p.minStock) p.id else null
      }
      auditId to recoveredIds
    }.let { (auditId, recoveredIds) ->
      if (recoveredIds.isNotEmpty()) {
        sessionPreferences.clearAlertedLowStockProductIds(recoveredIds)
      }
      auditId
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
    supportsTransfer: Boolean,
    supportsTransfermovil: Boolean,
    keepExistingQrWhenNull: Boolean = true,
    callerUsername: String? = null,
  ): Result<PaymentAccountEntity> = runCatching {
    requireAdminCaller(callerUsername)
    val cleanHolder = holderName.trim()
    val cleanBank = bankName.trim()
    val cleanNumber = accountOrCardNumber.trim()
    if (cleanHolder.isEmpty()) throw BusinessRuleException("Indica el titular de la cuenta.")
    if (cleanBank.isEmpty()) throw BusinessRuleException("Indica el banco.")
    if (cleanNumber.length < 4) throw BusinessRuleException("Ingresa al menos 4 dígitos de la cuenta o tarjeta.")

    val digitsOnly = cleanNumber.filter { it.isDigit() }
    val lastFour = if (digitsOnly.length >= 4) digitsOnly.takeLast(4) else cleanNumber.takeLast(4)
    val now = System.currentTimeMillis()

    if (existingId == null) {
      val entity = PaymentAccountEntity(
        holderName = cleanHolder,
        bankName = cleanBank,
        accountOrCardNumber = cleanNumber,
        lastFourDigits = lastFour,
        phoneNumber = phoneNumber.trim(),
        currencyCode = currencyCode.trim().uppercase().ifEmpty { "CUP" },
        qrImagePath = qrImagePath,
        supportsTransfer = supportsTransfer,
        supportsTransfermovil = supportsTransfermovil,
        isActive = true,
        createdAt = now,
      )
      val id = paymentAccountDao.insert(entity)
      entity.copy(id = id)
    } else {
      val current = paymentAccountDao.getById(existingId)
        ?: throw BusinessRuleException("Cuenta de cobro no encontrada.")
      val resolvedQr = when {
        qrImagePath != null -> qrImagePath
        keepExistingQrWhenNull -> current.qrImagePath
        else -> null
      }
      val updated = current.copy(
        holderName = cleanHolder,
        bankName = cleanBank,
        accountOrCardNumber = cleanNumber,
        lastFourDigits = lastFour,
        phoneNumber = phoneNumber.trim(),
        currencyCode = currencyCode.trim().uppercase().ifEmpty { "CUP" },
        qrImagePath = resolvedQr,
        supportsTransfer = supportsTransfer,
        supportsTransfermovil = supportsTransfermovil,
      )
      paymentAccountDao.update(updated)
      updated
    }
  }

  suspend fun deletePaymentAccount(id: Long, callerUsername: String? = null): Result<Unit> = runCatching {
    requireAdminCaller(callerUsername)
    paymentAccountDao.deleteById(id)
  }

  suspend fun getUpdateCheckPrefs() = sessionPreferences.getUpdateCheckPrefs()

  suspend fun recordSuccessfulUpdateCheck(timestampMs: Long, etag: String?) =
    sessionPreferences.recordSuccessfulUpdateCheck(timestampMs, etag)

  suspend fun markUpdateVersionNotified(versionCode: Int) =
    sessionPreferences.markUpdateVersionNotified(versionCode)

  suspend fun markUpdateVersionPostponed(versionCode: Int) =
    sessionPreferences.markUpdateVersionPostponed(versionCode)

  // Server synchronization local cache helpers
  suspend fun ensureServerBusinessConfig(
    businessName: String,
    ownerName: String,
    currencyCode: String = "CUP",
    currencySymbol: String = "CUP ",
    dateFormatPattern: String = "dd/MM/yyyy",
    reportHeaderInfo: String = "",
    reportFooterNote: String = "Gracias por su preferencia",
    forceOverwrite: Boolean = false,
  ) {
    val cleanBiz = businessName.trim().ifEmpty { "Nexo Contable Pro" }
    val cleanOwner = ownerName.trim().ifEmpty { "Propietario" }
    val cleanCode = currencyCode.trim().uppercase().ifEmpty { "CUP" }
    val cleanSymbol = currencySymbol.ifBlank { "$cleanCode " }
    val cleanDateFmt = dateFormatPattern.trim().ifEmpty { "dd/MM/yyyy" }
    val cleanFooter = reportFooterNote.trim().ifEmpty { "Gracias por su preferencia" }
    val installId = sessionPreferences.getOrCreateInstallationId()
    val now = System.currentTimeMillis()
    db.withTransaction {
      val existing = configDao.getConfig()
      if (existing == null) {
        configDao.upsertConfig(
          BusinessConfigEntity(
            id = 1,
            businessName = cleanBiz,
            ownerName = cleanOwner,
            currencyCode = cleanCode,
            currencySymbol = cleanSymbol,
            dateFormatPattern = cleanDateFmt,
            reportHeaderInfo = reportHeaderInfo.trim(),
            reportFooterNote = cleanFooter,
            initialCashBalanceCents = 0L,
            installationId = installId,
            trialStartedAt = now,
            maxSeenTimestampMs = now,
            updatedAt = now,
          )
        )
        seedDefaultDenominationsIfEmpty(cleanCode)
      } else if (forceOverwrite) {
        configDao.upsertConfig(
          existing.copy(
            businessName = cleanBiz,
            ownerName = cleanOwner,
            currencyCode = cleanCode,
            currencySymbol = cleanSymbol,
            dateFormatPattern = cleanDateFmt,
            reportHeaderInfo = reportHeaderInfo.trim().ifEmpty { existing.reportHeaderInfo },
            reportFooterNote = cleanFooter,
            updatedAt = now,
          )
        )
        seedDefaultDenominationsIfEmpty(cleanCode)
      }
    }
  }

  suspend fun syncServerSessionUser(
    username: String,
    displayName: String,
    role: String,
  ) {
    val cleanUser = username.trim()
    val cleanName = displayName.trim().ifEmpty { cleanUser }
    val cleanRole = role.trim().ifEmpty { "SELLER" }
    val now = System.currentTimeMillis()
    db.withTransaction {
      val existing = userDao.findAnyByUsername(cleanUser)
      if (existing != null) {
        userDao.update(
          existing.copy(
            displayName = cleanName,
            role = cleanRole,
            isActive = true,
          )
        )
      } else {
        userDao.insert(
          UserAccountEntity(
            username = cleanUser,
            displayName = cleanName,
            role = cleanRole,
            passwordHash = "server-auth",
            passwordSalt = "server-auth",
            isActive = true,
            createdAt = now,
          )
        )
      }
    }
    sessionPreferences.setLoggedInUser(cleanUser)
  }

  suspend fun clearServerSessionUser() {
    sessionPreferences.setLoggedInUser(null)
  }

  suspend fun upsertSyncedUsers(serverUsers: List<ServerUserDto>) {
    if (serverUsers.isEmpty()) return
    db.withTransaction {
      for (su in serverUsers) {
        val existing = userDao.findAnyByUsername(su.username)
        if (existing != null) {
          userDao.update(
            existing.copy(
              displayName = su.displayName.ifBlank { su.username },
              role = su.role,
              isActive = su.isActive,
            )
          )
        } else {
          userDao.insert(
            UserAccountEntity(
              username = su.username,
              displayName = su.displayName.ifBlank { su.username },
              role = su.role,
              passwordHash = "server-auth",
              passwordSalt = "server-auth",
              isActive = su.isActive,
              createdAt = su.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
            )
          )
        }
      }
    }
  }

  suspend fun replaceSyncedCategories(categoryNames: List<String>) {
    sessionPreferences.replaceSavedCategories(categoryNames)
  }

  suspend fun updateProductImagePath(
    productId: Long,
    imagePath: String?,
    clear: Boolean = false,
  ) {
    db.withTransaction {
      val current = productDao.getById(productId) ?: return@withTransaction
      val nextPath = when {
        clear -> null
        !imagePath.isNullOrBlank() -> imagePath
        else -> current.imagePath
      }
      productDao.update(current.copy(imagePath = nextPath, updatedAt = System.currentTimeMillis()))
    }
  }

  suspend fun upsertSyncedProducts(
    serverProducts: List<ServerProductDto>,
    warehouseStock: Map<Long, Double>? = null,
    fullReplace: Boolean = false,
    serverBaseUrl: String = "",
  ) {
    db.withTransaction {
      val existingList = productDao.getAllProducts()
      val byId = existingList.associateBy { it.id }
      val byCode = existingList.associateBy { it.code.lowercase() }
      val mapped = serverProducts.map { sp ->
        val existing = byId[sp.id] ?: byCode[sp.code.lowercase()]
        val resolvedStock = warehouseStock?.get(sp.id)
          ?: sp.stock
          ?: existing?.stock
          ?: 0.0
        val remoteImg = sp.imageUrl?.takeIf { it.startsWith("data:", ignoreCase = true) }
          ?: ServerJsonParser.resolveMediaUrl(serverBaseUrl, sp.imageUrl)
        val localExisting = existing?.imagePath?.takeIf { path ->
          !path.startsWith("http://", ignoreCase = true) &&
            !path.startsWith("https://", ignoreCase = true) &&
            !path.startsWith("data:", ignoreCase = true) &&
            File(path).exists()
        }
        val resolvedImagePath = remoteImg ?: localExisting
        val resolvedUpdatedAt = if (!resolvedImagePath.isNullOrBlank() && (resolvedImagePath != existing?.imagePath || sp.updatedAt > (existing?.updatedAt ?: 0L))) {
          maxOf(sp.updatedAt, existing?.updatedAt ?: 0L, System.currentTimeMillis())
        } else {
          sp.updatedAt
        }
        ProductEntity(
          id = sp.id,
          code = sp.code.trim().uppercase(),
          name = sp.name.trim(),
          description = sp.description,
          category = sp.category.ifBlank { "General" },
          costPriceCents = sp.costPriceCents,
          salePriceCents = sp.salePriceCents,
          stock = resolvedStock,
          minStock = sp.minStock,
          imagePath = resolvedImagePath,
          isActive = sp.isActive,
          createdAt = existing?.createdAt ?: sp.updatedAt,
          updatedAt = resolvedUpdatedAt,
        )
      }
      if (fullReplace) {
        productDao.deleteAll()
        if (mapped.isNotEmpty()) {
          productDao.insertAll(mapped)
        }
      } else if (mapped.isNotEmpty()) {
        productDao.insertAll(mapped)
      }
    }
  }

  suspend fun replaceSyncedPaymentAccounts(
    serverAccounts: List<ServerPaymentAccountDto>,
    serverBaseUrl: String = "",
  ) {
    db.withTransaction {
      val existingById = paymentAccountDao.getAll().associateBy { it.id }
      val mapped = serverAccounts.map { acc ->
        val existing = existingById[acc.id]
        val remoteQr = ServerJsonParser.resolveMediaUrl(serverBaseUrl, acc.qrUrl)
        val base64Qr = acc.qrBase64?.takeIf { it.isNotBlank() }?.let { raw ->
          if (raw.startsWith("data:", ignoreCase = true)) raw else "data:image/png;base64,$raw"
        }
        val localExistingQr = existing?.qrImagePath?.takeIf { path ->
          !path.startsWith("http://", ignoreCase = true) &&
            !path.startsWith("https://", ignoreCase = true) &&
            !path.startsWith("data:", ignoreCase = true) &&
            File(path).exists()
        }
        val digits = acc.accountOrCardNumber.filter { it.isDigit() }
        val lastFour = acc.lastFourDigits.ifBlank {
          if (digits.length >= 4) digits.takeLast(4) else acc.accountOrCardNumber.takeLast(4)
        }
        PaymentAccountEntity(
          id = acc.id,
          holderName = acc.holderName.trim(),
          bankName = acc.bankName.trim(),
          accountOrCardNumber = acc.accountOrCardNumber.trim(),
          lastFourDigits = lastFour,
          phoneNumber = acc.phoneNumber.trim(),
          currencyCode = acc.currencyCode.trim().uppercase().ifEmpty { "CUP" },
          qrImagePath = remoteQr ?: base64Qr ?: localExistingQr,
          supportsTransfer = acc.supportsTransfer,
          supportsTransfermovil = acc.supportsTransfermovil,
          isActive = acc.isActive,
          createdAt = acc.createdAt,
        )
      }
      paymentAccountDao.deleteAll()
      if (mapped.isNotEmpty()) {
        paymentAccountDao.insertAll(mapped)
      }
    }
  }

  suspend fun updateLocalProductStockSnapshots(stockByProductId: Map<Long, Double>) {
    if (stockByProductId.isEmpty()) return
    db.withTransaction {
      val now = System.currentTimeMillis()
      for ((pid, qty) in stockByProductId) {
        val existing = productDao.getById(pid) ?: continue
        if (abs(existing.stock - qty) > 0.0001) {
          productDao.update(existing.copy(stock = qty, updatedAt = now))
        }
      }
    }
  }

  suspend fun replaceSyncedSales(serverSales: List<ServerSaleDto>) {
    db.withTransaction {
      val prevSalesById = saleDao.getAllSales().associateBy { it.id }
      val prevItemsBySaleId = saleDao.getAllSaleItems().groupBy { it.saleId }
      saleDao.deleteAllItems()
      saleDao.deleteAllSales()
      if (serverSales.isNotEmpty()) {
        saleDao.insertAllSales(
          serverSales.map { s ->
            SaleEntity(
              id = s.id,
              receiptNumber = s.receiptNumber,
              clientOperationId = s.clientOperationId,
              customerName = s.customerName,
              currencyCode = s.currencyCode,
              currencySymbol = s.currencySymbol,
              subtotalCents = s.subtotalCents,
              discountCents = s.discountCents,
              totalCents = s.totalCents,
              totalCostCents = s.totalCostCents,
              grossProfitCents = s.grossProfitCents,
              paymentMethod = s.paymentMethod,
              paymentAccountId = s.paymentAccountId,
              paymentAccountLabel = s.paymentAccountLabel,
              amountPaidCents = s.amountPaidCents,
              changeCents = s.changeCents,
              notes = s.notes,
              performedBy = s.performedBy,
              timestamp = s.timestamp,
              shiftId = s.shiftId,
              returnedCents = s.returnedCents,
              returnedCostCents = s.returnedCostCents,
              returnNotes = s.returnNotes,
            )
          }
        )
        val syncedItems = serverSales.flatMap { s ->
          if (s.items.isNotEmpty()) {
            s.items.mapIndexed { idx, it ->
              SaleItemEntity(
                id = if (it.id > 0L) it.id else (s.id * 1000L + idx + 1L),
                saleId = s.id,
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
            }
          } else {
            val prevSale = prevSalesById[s.id]
            val prevItems = prevItemsBySaleId[s.id].orEmpty()
            if (prevSale != null && prevItems.isNotEmpty() && prevSale.returnedCents == s.returnedCents) {
              prevItems
            } else {
              emptyList()
            }
          }
        }
        if (syncedItems.isNotEmpty()) {
          saleDao.insertAllSaleItems(syncedItems)
        }
      }
    }
  }

  suspend fun upsertSyncedSaleDetail(detail: ServerSaleDto) {
    db.withTransaction {
      saleDao.insertAllSales(
        listOf(
          SaleEntity(
            id = detail.id,
            receiptNumber = detail.receiptNumber,
            clientOperationId = detail.clientOperationId,
            customerName = detail.customerName,
            currencyCode = detail.currencyCode,
            currencySymbol = detail.currencySymbol,
            subtotalCents = detail.subtotalCents,
            discountCents = detail.discountCents,
            totalCents = detail.totalCents,
            totalCostCents = detail.totalCostCents,
            grossProfitCents = detail.grossProfitCents,
            paymentMethod = detail.paymentMethod,
            paymentAccountId = detail.paymentAccountId,
            paymentAccountLabel = detail.paymentAccountLabel,
            amountPaidCents = detail.amountPaidCents,
            changeCents = detail.changeCents,
            notes = detail.notes,
            performedBy = detail.performedBy,
            timestamp = detail.timestamp,
            shiftId = detail.shiftId,
            returnedCents = detail.returnedCents,
            returnedCostCents = detail.returnedCostCents,
            returnNotes = detail.returnNotes,
          )
        )
      )
      if (detail.items.isNotEmpty()) {
        saleDao.deleteItemsForSale(detail.id)
        saleDao.insertAllSaleItems(
          detail.items.mapIndexed { idx, it ->
            SaleItemEntity(
              id = if (it.id > 0L) it.id else (detail.id * 1000L + idx + 1L),
              saleId = detail.id,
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
          }
        )
      }
    }
  }

  suspend fun replaceSyncedExpenses(serverExpenses: List<ServerExpenseDto>) {
    db.withTransaction {
      expenseDao.deleteAll()
      if (serverExpenses.isNotEmpty()) {
        expenseDao.insertAll(
          serverExpenses.map { e ->
            ExpenseEntity(
              id = e.id,
              clientOperationId = e.clientOperationId,
              category = e.category,
              concept = e.concept,
              amountCents = e.amountCents,
              paymentMethod = e.paymentMethod,
              notes = e.notes,
              performedBy = e.performedBy,
              expenseDate = e.expenseDate,
              createdAt = e.createdAt,
              shiftId = e.shiftId,
            )
          }
        )
      }
    }
  }

  suspend fun upsertSyncedWorkShift(
    shiftId: Long,
    username: String,
    openingCashCents: Long,
    openedAt: Long,
    notes: String,
  ) {
    db.withTransaction {
      val existing = workShiftDao.getById(shiftId)
      if (existing == null) {
        workShiftDao.insertAll(
          listOf(
            WorkShiftEntity(
              id = shiftId,
              openedAt = openedAt,
              closedAt = null,
              username = username,
              openingCashCents = openingCashCents,
              notes = notes,
            )
          )
        )
      }
    }
  }

  suspend fun closeSyncedWorkShift(
    shiftId: Long,
    expectedCashCents: Long,
    countedCashCents: Long,
    differenceCashCents: Long,
    summaryJson: String,
    breakdownJson: String,
  ) {
    db.withTransaction {
      val existing = workShiftDao.getById(shiftId) ?: return@withTransaction
      workShiftDao.update(
        existing.copy(
          closedAt = System.currentTimeMillis(),
          expectedCashCents = expectedCashCents,
          countedCashCents = countedCashCents,
          differenceCents = differenceCashCents,
          summaryJson = summaryJson,
          denominationBreakdownJson = breakdownJson,
        )
      )
    }
  }
}
package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.DashboardPeriod
import com.example.core.Formatters
import com.example.core.NexoNotificationHelper
import com.example.core.ServerUiLabels
import com.example.core.TicketPrinter
import com.example.data.local.CashMovementType
import com.example.data.local.PaymentMethod
import com.example.data.local.WorkShiftEntity
import com.example.data.remote.ServerAssignmentDto
import com.example.data.remote.ServerConnectionStatus
import com.example.data.remote.ServerGlobalCycleSummaryDto
import com.example.ui.AuthGateState
import com.example.ui.NexoAppState
import com.example.ui.NexoViewModel
import com.example.ui.components.AutoShrinkSingleLineText
import com.example.ui.components.BarChartDatum
import com.example.ui.components.DonutSegment
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.KpiCard
import com.example.ui.components.NativeBarChart
import com.example.ui.components.NativeDonutBreakdownCard
import com.example.ui.components.NexoLogoImage
import com.example.ui.components.StatusPill
import com.example.ui.components.StoreSelectorChips
import com.example.ui.components.UserAvatar
import com.example.ui.components.rememberBluetoothPrintController
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalNexoColors
import kotlinx.coroutines.delay

private data class RecentOperationItem(
  val title: String,
  val subtitle: String,
  val amountFormatted: String,
  val color: Color,
  val timestamp: Long,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
  state: NexoAppState,
  period: DashboardPeriod,
  activeShift: WorkShiftEntity?,
  workShifts: List<WorkShiftEntity>,
  onOpenShift: (openingCashCents: Long, notes: String, onDone: () -> Unit) -> Unit,
  onCloseShiftRequested: () -> Unit,
  onSelectPeriod: (DashboardPeriod) -> Unit,
  onNavigateToLowStock: () -> Unit,
  onNavigateToOutOfStock: () -> Unit = onNavigateToLowStock,
  onNavigateToReports: () -> Unit,
  onLogout: () -> Unit,
  onMarkAlertsSeen: (Set<Long>, Set<Long>, Set<Long>) -> Unit = { _, _, _ -> },
  onDismissOutOfStockAlert: (Set<Long>, Context) -> Unit = { _, _ -> },
  onDismissLowStockAlert: (Set<Long>, Context) -> Unit = { _, _ -> },
  onDismissShiftAlert: (Set<Long>, Context) -> Unit = { _, _ -> },
  onDismissAllAlerts: (Set<Long>, Set<Long>, Set<Long>, Context) -> Unit = { _, _, _, _ -> },
  onEnableSystemNotifications: (Boolean, Context) -> Unit = { _, _ -> },
  onNavigateToSales: () -> Unit = {},
  onNavigateToExpenses: () -> Unit = {},
  onNavigateToInventory: () -> Unit = {},
  onNavigateToStoresSettings: () -> Unit = {},
  onSyncNow: () -> Unit = {},
  onSelectActiveStore: (Long) -> Unit = {},
  onOpenServerShift: (registerId: Long, openingCashCents: Long, notes: String, onDone: () -> Unit) -> Unit = { _, cash, n, cb ->
    onOpenShift(cash, n, cb)
  },
  onOpenGlobalCycle: (notes: String, onDone: () -> Unit) -> Unit = { _, cb -> cb() },
  onCloseGlobalCycle: (cycleId: Long, notes: String, onDone: () -> Unit) -> Unit = { _, _, cb -> cb() },
  onPostGlobalClose: (countedByRegister: Map<Long, Long>, treasuryCountedCents: Long, notes: String, onDone: () -> Unit) -> Unit = { _, _, _, cb -> cb() },
  onCreateCashRegister: (name: String, location: String, openingFloatCents: Long, onDone: () -> Unit) -> Unit = { _, _, _, cb -> cb() },
  onAuthorizeUserOnRegister: (registerId: Long, userId: Long, onDone: () -> Unit) -> Unit = { _, _, cb -> cb() },
  printerPaperWidthMm: Int = 58,
  onPrintTransferTicket: (ServerAssignmentDto) -> Unit = {},
  onSaveTransferPdf: (Context, Uri, ServerAssignmentDto) -> Unit = { _, _, _ -> },
  onShareTransferPdf: (ServerAssignmentDto) -> Unit = {},
  onPrintTransferPdf: (Context, ServerAssignmentDto) -> Unit = { _, _ -> },
  onPrintCycleSummaryTicket: (ServerGlobalCycleSummaryDto) -> Unit = {},
  onSaveCycleSummaryPdf: (Context, Uri, ServerGlobalCycleSummaryDto) -> Unit = { _, _, _ -> },
  onShareCycleSummaryPdf: (ServerGlobalCycleSummaryDto) -> Unit = {},
  onPrintCycleSummaryPdf: (Context, ServerGlobalCycleSummaryDto) -> Unit = { _, _ -> },
  onMessage: (String) -> Unit = {},
) {
  val nexo = LocalNexoColors.current
  val context = LocalContext.current
  val config = state.config ?: return
  val sym = config.currencySymbol
  val df = config.dateFormatPattern
  val authAccount = state.authState as? AuthGateState.Authenticated
  val activeUser = authAccount?.username ?: config.ownerName
  val activeDisplayName = authAccount?.displayName?.ifBlank { activeUser } ?: config.ownerName
  val roleLabel = if (state.isServerMode) {
    ServerUiLabels.roleSpanishName(authAccount?.role.orEmpty())
  } else {
    if (state.isSeller) "Vendedor" else "Administrador"
  }
  var showOpenShift by remember { mutableStateOf(false) }
  var showAlertsDialog by remember { mutableStateOf(false) }
  var showCycleSummaryDialog by remember { mutableStateOf<ServerGlobalCycleSummaryDto?>(null) }
  var ownerScopeStoreId by remember(state.isServerMode, state.isOwner, state.stores) {
    mutableStateOf<Long?>(null)
  }
  var selectedTransferForReceipt by remember { mutableStateOf<ServerAssignmentDto?>(null) }

  val visibleStores = remember(state.stores, state.isSeller, state.assignedStoreIds) {
    val active = state.stores.filter { it.isActive }
    if (state.isSeller && state.assignedStoreIds.isNotEmpty()) {
      active.filter { it.id in state.assignedStoreIds }
    } else {
      active
    }
  }

  var notifPermissionTick by remember { mutableStateOf(0) }
  val notifPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    notifPermissionTick++
    if (granted) {
      onEnableSystemNotifications(true, context)
    }
  }

  val (fromMs, toMs) = remember(period) { Formatters.rangeForPeriod(period) }

  val effectiveScopeStoreId = if (state.isServerMode && state.isOwner) ownerScopeStoreId else null
  val activeScopeStore = remember(effectiveScopeStoreId, visibleStores) {
    effectiveScopeStoreId?.let { id -> visibleStores.firstOrNull { it.id == id } }
  }
  val serverSaleById = remember(state.serverSales) { state.serverSales.associateBy { it.id } }
  val serverSaleByReceipt = remember(state.serverSales) { state.serverSales.associateBy { it.receiptNumber } }
  val serverExpenseById = remember(state.serverExpenses) { state.serverExpenses.associateBy { it.id } }

  val scopedSalesAll = remember(state.sales, serverSaleById, serverSaleByReceipt, effectiveScopeStoreId) {
    if (effectiveScopeStoreId == null) state.sales
    else state.sales.filter { s ->
      (serverSaleById[s.sale.id] ?: serverSaleByReceipt[s.sale.receiptNumber])?.storeId == effectiveScopeStoreId
    }
  }
  val scopedExpensesAll = remember(state.expenses, serverExpenseById, effectiveScopeStoreId) {
    if (effectiveScopeStoreId == null) state.expenses
    else state.expenses.filter { e -> serverExpenseById[e.id]?.storeId == effectiveScopeStoreId }
  }
  val scopedPurchasesAll = remember(state.purchases, effectiveScopeStoreId) {
    if (effectiveScopeStoreId == null) state.purchases else emptyList()
  }
  val scopedProducts = remember(state.products, state.storeInventoryByStoreId, effectiveScopeStoreId) {
    if (effectiveScopeStoreId == null) {
      state.products
    } else {
      val qtyMap = state.storeInventoryByStoreId[effectiveScopeStoreId].orEmpty()
      val byId = state.products.associateBy { it.id }
      qtyMap.mapNotNull { (pid, qty) -> byId[pid]?.copy(stock = qty) }
    }
  }

  val periodSales = remember(scopedSalesAll, fromMs, toMs) {
    scopedSalesAll.filter { it.sale.timestamp in fromMs..toMs }
  }
  val periodPurchases = remember(scopedPurchasesAll, fromMs, toMs) {
    scopedPurchasesAll.filter { it.purchase.purchaseDate in fromMs..toMs }
  }
  val periodExpenses = remember(scopedExpensesAll, fromMs, toMs) {
    scopedExpensesAll.filter { it.expenseDate in fromMs..toMs }
  }

  val salesTotal = remember(periodSales) { periodSales.sumOf { it.sale.netTotalCents } }
  val grossProfit = remember(periodSales) { periodSales.sumOf { it.sale.netGrossProfitCents } }
  val purchasesTotal = remember(periodPurchases) { periodPurchases.sumOf { it.purchase.totalCents } }
  val expensesTotal = remember(periodExpenses) { periodExpenses.sumOf { it.amountCents } }
  val estimatedProfit = grossProfit - expensesTotal

  val scopedCashMetrics = remember(
    effectiveScopeStoreId,
    state.cashSummary,
    scopedSalesAll,
    scopedExpensesAll,
    state.pendingClosings,
    state.currentCycle,
    activeScopeStore,
  ) {
    if (effectiveScopeStoreId == null) {
      Triple(
        state.cashSummary.availableBalanceCents,
        state.cashSummary.physicalCashBalanceCents,
        state.cashSummary.digitalAndBankBalanceCents,
      )
    } else {
      val storeAllCashSales = scopedSalesAll.filter { it.sale.paymentMethod == PaymentMethod.CASH.label }.sumOf { it.sale.netTotalCents }
      val storeAllBankSales = scopedSalesAll.filter {
        it.sale.paymentMethod == PaymentMethod.TRANSFER.label || it.sale.paymentMethod == PaymentMethod.TRANSFERMOVIL.label
      }.sumOf { it.sale.netTotalCents }
      val storeAllCardSales = scopedSalesAll.filter { it.sale.paymentMethod == PaymentMethod.CARD.label }.sumOf { it.sale.netTotalCents }
      val storeCashExp = scopedExpensesAll.filter { it.paymentMethod == PaymentMethod.CASH.label }.sumOf { it.amountCents }
      val storeBankExp = scopedExpensesAll.filter { it.paymentMethod != PaymentMethod.CASH.label }.sumOf { it.amountCents }
      val allShifts = (state.pendingClosings?.shifts.orEmpty() + state.currentCycle?.storeShifts.orEmpty()).distinctBy { it.id }
      val storeOpening = allShifts.filter { it.storeId == effectiveScopeStoreId }.maxByOrNull { it.openedAt }?.openingCashCents ?: 0L
      val phys = storeOpening + storeAllCashSales - storeCashExp
      val bank = storeAllBankSales - storeBankExp
      val avail = activeScopeStore?.currentBalanceCents?.takeIf { it != 0L } ?: (phys + bank + storeAllCardSales)
      Triple(avail, phys, bank)
    }
  }
  val availableCash = scopedCashMetrics.first
  val physicalCash = scopedCashMetrics.second
  val digitalAndBank = scopedCashMetrics.third
  val accountsPayableAll = remember(scopedPurchasesAll) {
    scopedPurchasesAll.filter { !it.purchase.isPaid }.sumOf { it.purchase.totalCents }
  }

  val productSnapshot = remember(scopedProducts) {
    val outOfStock = mutableListOf<com.example.data.local.ProductEntity>()
    val lowStockOnly = mutableListOf<com.example.data.local.ProductEntity>()
    var costTotal = 0L
    for (p in scopedProducts) {
      costTotal += (p.stock.coerceAtLeast(0.0) * p.costPriceCents.toDouble()).toLong()
      if (p.stock <= 0.0) {
        outOfStock += p
      } else if (p.stock <= p.minStock) {
        lowStockOnly += p
      }
    }
    outOfStock.sortBy { it.name.lowercase() }
    lowStockOnly.sortBy { it.name.lowercase() }
    Triple(outOfStock.toList(), lowStockOnly.toList(), costTotal)
  }
  val outOfStockProducts = productSnapshot.first
  val lowStockOnlyProducts = productSnapshot.second
  val inventoryCostTotal = productSnapshot.third
  val activeOutIds = remember(outOfStockProducts) { outOfStockProducts.map { it.id }.toSet() }
  val activeLowIds = remember(lowStockOnlyProducts) { lowStockOnlyProducts.map { it.id }.toSet() }
  val shiftAlerts = remember(workShifts, state.users, state.isSeller) {
    if (state.isSeller) emptyList()
    else NexoViewModel.extractDiscrepantShiftAlerts(workShifts, state.users)
  }
  val activeShiftIds = remember(shiftAlerts) { shiftAlerts.map { it.shiftId }.toSet() }
  val alertPrefs = state.alertPrefsState
  val visibleOutProducts = remember(outOfStockProducts, alertPrefs.dismissedOutOfStockIds) {
    outOfStockProducts.filter { it.id !in alertPrefs.dismissedOutOfStockIds }
  }
  val visibleLowProducts = remember(lowStockOnlyProducts, alertPrefs.dismissedLowStockAlertIds) {
    lowStockOnlyProducts.filter { it.id !in alertPrefs.dismissedLowStockAlertIds }
  }
  val visibleShiftAlerts = remember(shiftAlerts, alertPrefs.dismissedShiftAlertIds) {
    shiftAlerts.filter { it.shiftId !in alertPrefs.dismissedShiftAlertIds }
  }
  val serverLowStockAlerts = remember(state.lowStockAlerts, state.isServerMode, state.isOwner, state.isWarehouse) {
    if (state.isServerMode && (state.isOwner || state.isWarehouse)) state.lowStockAlerts else emptyList()
  }
  var seenServerAlertKey by remember { mutableStateOf<String?>(null) }
  val currentServerAlertKey = remember(serverLowStockAlerts) {
    serverLowStockAlerts.joinToString("|") { "${it.storeId}:${it.productId}:${it.quantity}" }
  }
  val showOutAlertCard = visibleOutProducts.isNotEmpty()
  val showLowAlertCard = visibleLowProducts.isNotEmpty()
  val visibleAlertCount = (if (showOutAlertCard) 1 else 0) +
    (if (showLowAlertCard) 1 else 0) +
    visibleShiftAlerts.size +
    serverLowStockAlerts.size
  val unreadAlertCount = (
    if (showOutAlertCard && visibleOutProducts.any { it.id !in alertPrefs.seenOutOfStockIds }) 1 else 0
    ) + (
    if (showLowAlertCard && visibleLowProducts.any { it.id !in alertPrefs.seenLowStockAlertIds }) 1 else 0
    ) + visibleShiftAlerts.count { it.shiftId !in alertPrefs.seenShiftAlertIds } +
    if (serverLowStockAlerts.isNotEmpty() && seenServerAlertKey != currentServerAlertKey) 1 else 0

  val expensePalette = listOf(
    nexo.loss,
    nexo.warning,
    nexo.mediumBlue,
    MaterialTheme.colorScheme.tertiary,
    Color(0xFF7C3AED),
    Color(0xFF0D9488),
    Color(0xFF64748B),
  )

  val expenseSegments = remember(periodExpenses, sym) {
    periodExpenses.groupBy { it.category }
      .entries
      .map { (cat, list) -> cat to list.sumOf { it.amountCents } }
      .sortedByDescending { it.second }
      .mapIndexed { idx, (cat, total) ->
        DonutSegment(
          label = cat,
          value = total,
          color = expensePalette[idx % expensePalette.size],
          formattedValue = Formatters.formatMoney(total, sym),
        )
      }
  }

  val recentOps = remember(scopedSalesAll, scopedPurchasesAll, scopedExpensesAll, sym, df) {
    val ops = mutableListOf<RecentOperationItem>()
    scopedSalesAll.take(6).forEach { s ->
      val retTag = when {
        s.sale.isFullyReturned -> " • Devuelta"
        s.sale.hasReturns -> " • Dev. parcial"
        else -> ""
      }
      ops.add(
        RecentOperationItem(
          title = "Venta ${s.sale.receiptNumber}$retTag",
          subtitle = "${s.items.size} prod. • ${s.sale.paymentMethod} • ${Formatters.formatDateTime(s.sale.timestamp, df)}",
          amountFormatted = Formatters.formatMoney(s.sale.netTotalCents, sym, includeSign = true),
          color = if (s.sale.isFullyReturned) nexo.warning else nexo.profit,
          timestamp = s.sale.timestamp,
        )
      )
    }
    scopedPurchasesAll.take(5).forEach { p ->
      ops.add(
        RecentOperationItem(
          title = "Compra ${p.purchase.invoiceNumber}",
          subtitle = "${p.purchase.supplierName} • ${Formatters.formatDate(p.purchase.purchaseDate, df)}",
          amountFormatted = "-${Formatters.formatMoney(p.purchase.totalCents, sym)}",
          color = nexo.mediumBlue,
          timestamp = p.purchase.createdAt,
        )
      )
    }
    scopedExpensesAll.take(5).forEach { e ->
      ops.add(
        RecentOperationItem(
          title = "Gasto: ${e.concept}",
          subtitle = "${e.category} • ${Formatters.formatDate(e.expenseDate, df)}",
          amountFormatted = "-${Formatters.formatMoney(e.amountCents, sym)}",
          color = nexo.loss,
          timestamp = e.createdAt,
        )
      )
    }
    ops.sortedByDescending { it.timestamp }.take(10)
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // Top Brand + Business Header (two-tier layout so business name & user stay fully legible)
    item {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = nexo.navy,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              NexoLogoImage(size = 34.dp)
              Spacer(Modifier.width(8.dp))
              Text(
                text = "Nexo Contable Pro",
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFFBFDBFE),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
              IconButton(
                onClick = {
                  onMarkAlertsSeen(activeOutIds, activeLowIds, activeShiftIds)
                  seenServerAlertKey = currentServerAlertKey
                  showAlertsDialog = true
                },
                modifier = Modifier.testTag("dashboard_alerts_bell"),
              ) {
                BadgedBox(
                  badge = {
                    if (unreadAlertCount > 0) {
                      Badge(
                        containerColor = if (
                          visibleOutProducts.isNotEmpty() ||
                          visibleShiftAlerts.any { !it.isSurplus }
                        ) {
                          nexo.loss
                        } else {
                          nexo.warning
                        },
                        contentColor = Color.White,
                        modifier = Modifier.testTag("dashboard_alerts_badge"),
                      ) {
                        Text(unreadAlertCount.toString())
                      }
                    }
                  },
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Notifications,
                    contentDescription = if (unreadAlertCount > 0) {
                      "Alertas importantes ($unreadAlertCount sin leer)"
                    } else {
                      "Alertas importantes"
                    },
                    tint = Color.White,
                  )
                }
              }
              if (state.isServerMode) {
                IconButton(
                  onClick = onSyncNow,
                  enabled = !state.isSyncing,
                  modifier = Modifier.testTag("dashboard_header_refresh_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Sync,
                    contentDescription = "Actualizar datos y permisos",
                    tint = Color.White,
                  )
                }
              }
              if (state.canReadAllReports) {
                IconButton(
                  onClick = onNavigateToReports,
                  modifier = Modifier.testTag("dashboard_reports_button"),
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                    contentDescription = "Informes y PDF",
                    tint = Color.White,
                  )
                }
              }
              IconButton(
                onClick = onLogout,
                modifier = Modifier.testTag("dashboard_logout_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Outlined.Logout,
                  contentDescription = "Cerrar sesión",
                  tint = Color.White,
                )
              }
            }
          }

          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = config.businessName,
              style = MaterialTheme.typography.titleLarge,
              color = Color.White,
              fontWeight = FontWeight.Bold,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("dashboard_business_name"),
            )
            val userDisplay = if (activeDisplayName.equals(activeUser, ignoreCase = true)) {
              activeUser
            } else {
              "$activeDisplayName ($activeUser)"
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              if (state.isServerMode) {
                UserAvatar(
                  avatarUrl = state.currentAvatarUrl,
                  serverBaseUrl = state.serverBaseUrl,
                  displayName = activeDisplayName,
                  size = 36.dp,
                  authToken = state.authToken,
                )
              }
              Text(
                text = "Usuario: $userDisplay • ${config.currencyCode}",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFE2E8F0),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).testTag("dashboard_active_user"),
              )
              StatusPill(
                text = roleLabel,
                color = if (state.isSeller) Color(0xFF0F172A) else Color(0xFF064E3B),
                containerColor = if (state.isSeller) Color(0xFFFDE68A) else nexo.profitContainer,
                modifier = Modifier.testTag("dashboard_role_pill"),
              )
            }
          }

        }
      }
    }

    if (state.isServerMode && state.isSeller && visibleStores.size > 1) {
      item {
        StoreSelectorChips(
          stores = visibleStores,
          activeStoreId = state.activeStore?.id ?: state.activeStoreId,
          onSelectStore = onSelectActiveStore,
        )
      }
    }

    // Server LAN Sync Status Card
    if (state.isServerMode) {
      item {
        val (statusText, statusColor, statusBg) = when (state.connectionStatus) {
          ServerConnectionStatus.ONLINE -> Triple("En línea", Color(0xFF064E3B), nexo.profitContainer)
          ServerConnectionStatus.CONNECTING -> Triple("Sincronizando...", nexo.navy, Color(0xFFDBEAFE))
          ServerConnectionStatus.RECONNECTING -> Triple("Reconectando", nexo.warning, nexo.warningContainer)
          ServerConnectionStatus.DISCONNECTED -> Triple("Sin conexión", nexo.loss, nexo.lossContainer)
        }
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, nexo.cardBorder),
          modifier = Modifier.fillMaxWidth().testTag("dashboard_server_sync_card"),
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.Dns, contentDescription = null, tint = nexo.mediumBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                  Text(
                    text = "Servidor LAN conectado",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Text(
                    text = state.serverBaseUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
              StatusPill(text = statusText, color = statusColor, containerColor = statusBg)
            }
            if (state.pendingSyncCount > 0) {
              Text(
                text = "${state.pendingSyncCount} operación(es) pendientes de enviar al servidor.",
                style = MaterialTheme.typography.labelSmall,
                color = nexo.warning,
                fontWeight = FontWeight.SemiBold,
              )
            }
            if (!state.lastSyncError.isNullOrBlank()) {
              Text(
                text = state.lastSyncError,
                style = MaterialTheme.typography.labelSmall,
                color = nexo.loss,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
            state.serverOverview?.let { ov ->
              Text(
                text = "${ov.products} prod. • Almacén ${Formatters.formatQuantity(ov.warehouseUnits)} u. • Turnos activos: ${ov.openShifts}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              text = "Actualización automática cada 12 s (datos y permisos)",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
              onClick = onSyncNow,
              enabled = !state.isSyncing,
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("dashboard_sync_now_button"),
            ) {
              Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text(
                text = if (state.isSyncing) "Actualizando..." else "Actualizar ahora",
                maxLines = 2,
                textAlign = TextAlign.Center,
              )
            }
          }
        }
      }
    }

    // Compact Work Shift Card directly below top header
    if (!state.isServerMode || !state.isAccountant) {
      item {
        val srvShift = if (state.isServerMode) state.currentStoreShift else null
        val isOpenHere = if (state.isServerMode) {
          srvShift != null && srvShift.status.uppercase() in setOf("OPEN", "CLOSING_GRACE")
        } else {
          activeShift != null
        }
        val pillLabel = when {
          state.isServerMode && srvShift != null -> ServerUiLabels.shiftStatusSpanish(srvShift.status)
          activeShift != null -> "Abierto"
          else -> "Cerrado"
        }
        val pillBg = when {
          state.isServerMode && srvShift?.status.equals("CLOSING_GRACE", ignoreCase = true) -> nexo.warningContainer
          isOpenHere -> nexo.profitContainer
          else -> MaterialTheme.colorScheme.surface
        }
        val pillFg = when {
          state.isServerMode && srvShift?.status.equals("CLOSING_GRACE", ignoreCase = true) -> nexo.warning
          isOpenHere -> nexo.profit
          else -> MaterialTheme.colorScheme.onSurfaceVariant
        }

        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
          modifier = Modifier.testTag("dashboard_shift_card"),
        ) {
          Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = if (state.isServerMode) "Turno de tienda" else "Turno de trabajo",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
              )
              StatusPill(text = pillLabel, color = pillFg, containerColor = pillBg)
            }
            if (state.isServerMode && srvShift != null) {
              val storeName = srvShift.storeName.ifBlank { state.activeStore?.name ?: "Tienda #${srvShift.storeId}" }
              Text(
                text = buildString {
                  append("$storeName • Turno #${srvShift.id}")
                  if (srvShift.openedAt > 0L) append(" • ${Formatters.formatDateTime(srvShift.openedAt, df)}")
                  if (!state.isSeller) append(" • Fondo: ${Formatters.formatMoney(srvShift.openingCashCents, sym)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (state.canCloseSelfShift && srvShift.status.uppercase() in setOf("OPEN", "CLOSING_GRACE")) {
                Button(
                  onClick = onCloseShiftRequested,
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                  modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("dashboard_close_shift_button"),
                ) {
                  Text(
                    text = "Cerrar turno de tienda",
                    fontSize = 13.sp,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                  )
                }
              }
            } else if (!state.isServerMode && activeShift != null) {
              Text(
                text = buildString {
                  append("Turno #${activeShift.id}")
                  append(" • ${Formatters.formatDateTime(activeShift.openedAt, df)}")
                  if (!state.isSeller) append(" • Fondo: ${Formatters.formatMoney(activeShift.openingCashCents, sym)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (!state.isSeller) {
                Button(
                  onClick = onCloseShiftRequested,
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                  modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("dashboard_close_shift_button"),
                ) {
                  Text("Cerrar turno", fontSize = 13.sp, maxLines = 2, textAlign = TextAlign.Center)
                }
              }
            } else {
              val canOpenHere = if (state.isServerMode) (state.isOwner || state.canOperateCash) && state.stores.any { it.isActive } else true
              Text(
                text = when {
                  state.isServerMode && canOpenHere -> "Abre el turno de una tienda para comenzar a vender o cobrar."
                  state.isServerMode -> "Esperando que el dueño abra el turno de tu tienda."
                  else -> "Abre un turno para registrar ventas y gastos."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              val hasClosedHistory = !state.isServerMode && !state.isSeller && workShifts.any { it.closedAt != null }
              FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 2,
              ) {
                if (canOpenHere) {
                  Button(
                    onClick = { showOpenShift = true },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 132.dp).heightIn(min = 48.dp).testTag("dashboard_open_shift_button"),
                  ) {
                    Text(
                      text = if (state.isServerMode) "Abrir turno tienda" else "Abrir turno",
                      fontSize = 12.sp,
                      lineHeight = 15.sp,
                      maxLines = 2,
                      textAlign = TextAlign.Center,
                    )
                  }
                } else if (state.isServerMode) {
                  OutlinedButton(
                    onClick = onSyncNow,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 132.dp).heightIn(min = 48.dp).testTag("dashboard_refresh_shift_button"),
                  ) {
                    Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Actualizar", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center)
                  }
                }
                if (hasClosedHistory) {
                  OutlinedButton(
                    onClick = onCloseShiftRequested,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 132.dp).heightIn(min = 48.dp).testTag("dashboard_shift_history_button"),
                  ) {
                    Text("Historial", fontSize = 12.sp, maxLines = 2, textAlign = TextAlign.Center)
                  }
                }
              }
            }
          }
        }
      }
    }

    if (state.isServerMode && state.isOwner) {
      val activeStores = state.stores.filter { it.isActive }
      val openStoresCount = activeStores.count { it.openShiftStatus?.uppercase() in setOf("OPEN", "CLOSING_GRACE") }
      val closedStores = activeStores.filter { it.openShiftStatus.isNullOrBlank() || it.openShiftStatus.equals("CLOSED", ignoreCase = true) || it.openShiftStatus.equals("COUNTED", ignoreCase = true) }
      val pendingCount = state.pendingClosings?.shifts?.count {
        it.status.uppercase() in setOf("WAITING_COUNT", "CLOSING_GRACE", "OPEN")
      } ?: openStoresCount
      item {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, nexo.cardBorder),
          modifier = Modifier.fillMaxWidth().testTag("dashboard_owner_stores_shifts_card"),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("Turnos de tiendas", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
              val pillText = if (activeStores.isEmpty()) "Sin tiendas" else "$openStoresCount/${activeStores.size} abiertas"
              StatusPill(
                text = pillText,
                color = if (openStoresCount > 0) nexo.profit else MaterialTheme.colorScheme.onSurfaceVariant,
                containerColor = if (openStoresCount > 0) nexo.profitContainer else MaterialTheme.colorScheme.surfaceVariant,
              )
            }
            if (activeStores.isEmpty()) {
              Text(
                text = "Crea al menos una tienda en Configuración para asignar vendedores y abrir turnos.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              activeStores.forEach { st ->
                val statusUp = st.openShiftStatus?.uppercase().orEmpty()
                val isOpen = statusUp == "OPEN" || statusUp == "CLOSING_GRACE"
                val isWaitingCount = statusUp == "WAITING_COUNT"
                Row(
                  modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = st.name,
                      style = MaterialTheme.typography.bodySmall,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                      Text(
                        text = if (st.openShiftStatus.isNullOrBlank()) "Cerrado" else ServerUiLabels.shiftStatusSpanish(st.openShiftStatus),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isOpen) nexo.profit else if (isWaitingCount) nexo.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                      Text(
                        text = "• ${Formatters.formatMoney(st.currentBalanceCents, sym)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = nexo.mediumBlue,
                      )
                    }
                  }
                  when {
                    isOpen -> {
                      OutlinedButton(
                        onClick = {
                          onSelectActiveStore(st.id)
                          onCloseShiftRequested()
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 40.dp).testTag("dashboard_close_store_${st.id}"),
                      ) {
                        Text("Cerrar", fontSize = 12.sp, maxLines = 1)
                      }
                    }
                    isWaitingCount -> {
                      OutlinedButton(
                        onClick = onCloseShiftRequested,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 40.dp).testTag("dashboard_count_store_${st.id}"),
                      ) {
                        Text("Contar", fontSize = 12.sp, maxLines = 1)
                      }
                    }
                    else -> {
                      Button(
                        onClick = { onOpenServerShift(st.id, 0L, "") {} },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 40.dp).testTag("dashboard_open_store_${st.id}"),
                      ) {
                        Text("Abrir", fontSize = 12.sp, maxLines = 1)
                      }
                    }
                  }
                }
              }
            }
            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
              maxItemsInEachRow = 3,
            ) {
              if (closedStores.isNotEmpty()) {
                Button(
                  onClick = {
                    closedStores.forEach { st ->
                      onOpenServerShift(st.id, 0L, "") {}
                    }
                  },
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                  modifier = Modifier.weight(1f).widthIn(min = 104.dp).heightIn(min = 48.dp).testTag("dashboard_open_all_stores_button"),
                ) {
                  Text(
                    text = if (closedStores.size == 1) "Abrir tienda" else "Abrir todas",
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                  )
                }
              }
              OutlinedButton(
                onClick = onCloseShiftRequested,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f).widthIn(min = 104.dp).heightIn(min = 48.dp).testTag("dashboard_pending_counts_button"),
              ) {
                Text(
                  text = "Conteos ($pendingCount)",
                  fontSize = 12.sp,
                  lineHeight = 15.sp,
                  maxLines = 2,
                  textAlign = TextAlign.Center,
                )
              }
              OutlinedButton(
                onClick = onNavigateToStoresSettings,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f).widthIn(min = 90.dp).heightIn(min = 48.dp).testTag("dashboard_manage_stores_button"),
              ) {
                Text(
                  text = "Tiendas",
                  fontSize = 12.sp,
                  lineHeight = 15.sp,
                  maxLines = 2,
                  textAlign = TextAlign.Center,
                )
              }
            }
            state.lastClosedCycleSummary?.let { summary ->
              OutlinedButton(
                onClick = { showCycleSummaryDialog = summary },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("dashboard_last_cycle_summary_button"),
              ) {
                Text(
                  text = "Ver último cuadre consolidado",
                  fontSize = 12.sp,
                  lineHeight = 15.sp,
                  maxLines = 2,
                  textAlign = TextAlign.Center,
                )
              }
            }
          }
        }
      }
    }

    if (state.isServerMode && state.isAccountant) {
      val pendingList = state.pendingClosings?.shifts.orEmpty()
      val waitingCount = pendingList.count { it.status.equals("WAITING_COUNT", ignoreCase = true) }
      item {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, nexo.cardBorder),
          modifier = Modifier.fillMaxWidth().testTag("accountant_home_card"),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("Auditoría y Conteos Físicos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              StatusPill(
                text = "$waitingCount por contar",
                color = if (waitingCount > 0) nexo.warning else nexo.profit,
                containerColor = if (waitingCount > 0) nexo.warningContainer else nexo.profitContainer,
              )
            }
            Text(
              text = if (pendingList.isEmpty()) {
                "No hay tiendas abiertas o esperando conteo en este momento."
              } else {
                "Hay ${pendingList.size} tienda(s) activas/pendientes en el turno global. Verifica efectivo, transferencias y mercancía física."
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
              onClick = onCloseShiftRequested,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("accountant_go_counts_button"),
            ) {
              Text("Ir a Conteos")
            }
          }
        }
      }
    } else if (!state.canReadAllReports) {
      val shiftSalesCount = if (state.isServerMode) {
        state.currentStoreShift?.salesCount ?: 0
      } else {
        activeShift?.let { sh -> state.sales.count { it.sale.shiftId == sh.id } } ?: 0
      }
      val shiftExpensesCount = activeShift?.let { sh -> state.expenses.count { it.shiftId == sh.id } } ?: 0
      item {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, nexo.cardBorder),
          modifier = Modifier.testTag("seller_home_summary_card"),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              text = if (state.canSell) "Operaciones del turno" else "Operaciones de almacén",
              style = MaterialTheme.typography.titleMedium,
            )
            if (state.canSell) {
              Text(
                text = if (state.isServerMode && state.currentStoreShift != null) {
                  "${state.currentStoreShift.salesCount} ventas registradas en ${state.currentStoreShift.storeName}."
                } else if (!state.isServerMode && activeShift != null) {
                  "$shiftSalesCount ventas y $shiftExpensesCount gastos registrados en el turno actual."
                } else {
                  "Abre el turno de tu tienda arriba para comenzar a vender o registrar gastos."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              Text(
                text = "Gestiona el Almacén General, entradas de mercancía, transferencias entre tiendas y mermas.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
              maxItemsInEachRow = 2,
            ) {
              if (state.canSell) {
                Button(
                  onClick = onNavigateToSales,
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                  modifier = Modifier.weight(1f).widthIn(min = 136.dp).heightIn(min = 48.dp).testTag("seller_quick_sales_button"),
                ) {
                  Icon(Icons.Outlined.PointOfSale, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Ir a Ventas", fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, textAlign = TextAlign.Center)
                }
              }
              if (state.canViewInventoryTab) {
                Button(
                  onClick = onNavigateToInventory,
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                  modifier = Modifier.weight(1f).widthIn(min = 136.dp).heightIn(min = 48.dp).testTag("operator_quick_inventory_button"),
                ) {
                  Icon(Icons.Outlined.Inventory2, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Inventario", fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, textAlign = TextAlign.Center)
                }
              }
              if (state.canCreateExpense) {
                OutlinedButton(
                  onClick = onNavigateToExpenses,
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                  modifier = Modifier.weight(1f).widthIn(min = 136.dp).heightIn(min = 48.dp).testTag("seller_quick_expenses_button"),
                ) {
                  Icon(Icons.AutoMirrored.Outlined.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Gastos", fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, textAlign = TextAlign.Center)
                }
              }
            }
          }
        }
      }
      if (state.isServerMode && state.isSeller) {
        item {
          val myStoreIds = remember(visibleStores, state.activeStore) {
            buildSet {
              state.activeStore?.id?.let(::add)
              visibleStores.forEach { add(it.id) }
            }
          }
          val sellerTransfers = remember(state.serverAssignments, state.currentUserId, myStoreIds) {
            state.serverAssignments.filter { a ->
              a.sellerUserId == state.currentUserId || (a.toStoreId != null && a.toStoreId in myStoreIds)
            }.take(8)
          }
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
            modifier = Modifier.fillMaxWidth().testTag("seller_transfers_card"),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = nexo.mediumBlue, modifier = Modifier.size(18.dp))
                  Text("Transferencias recibidas", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                StatusPill(
                  text = "${sellerTransfers.size}",
                  color = nexo.mediumBlue,
                  containerColor = Color(0xFFDBEAFE),
                )
              }
              if (sellerTransfers.isEmpty()) {
                Text(
                  text = "Aún no hay traslados de mercancía registrados para tu tienda.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              } else {
                sellerTransfers.forEach { tr ->
                  val totalQty = tr.items.sumOf { it.quantity }
                  val fromName = if (tr.fromStoreId == null) "Almacén General"
                  else state.stores.firstOrNull { it.id == tr.fromStoreId }?.name ?: "Tienda #${tr.fromStoreId}"
                  val toName = tr.toStoreId?.let { tid -> state.stores.firstOrNull { it.id == tid }?.name } ?: tr.sellerUsername ?: "Tienda"
                  Card(
                    onClick = { selectedTransferForReceipt = tr },
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                  ) {
                    Row(
                      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Column(modifier = Modifier.weight(1f)) {
                        Text(
                          text = "#${tr.id} • $fromName → $toName",
                          style = MaterialTheme.typography.labelMedium,
                          fontWeight = FontWeight.SemiBold,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                          text = "${tr.items.size} prod. • ${Formatters.formatQuantity(totalQty)} u. • ${Formatters.formatDateTime(tr.createdAt, df)}",
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                      IconButton(
                        onClick = { selectedTransferForReceipt = tr },
                        modifier = Modifier.size(48.dp).testTag("seller_transfer_ticket_${tr.id}"),
                      ) {
                        Icon(Icons.Outlined.Print, contentDescription = "Ver o imprimir ticket de transferencia #${tr.id}", tint = nexo.mediumBlue)
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    } else {

    if (state.isServerMode && state.isOwner && visibleStores.isNotEmpty()) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Ámbito:",
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onBackground,
            )
            FilterChip(
              selected = ownerScopeStoreId == null,
              onClick = { ownerScopeStoreId = null },
              label = { Text("Global (Todas)") },
              colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = nexo.navy,
                selectedLabelColor = Color.White,
              ),
              modifier = Modifier.testTag("dashboard_owner_scope_global"),
            )
            visibleStores.forEach { st ->
              FilterChip(
                selected = ownerScopeStoreId == st.id,
                onClick = { ownerScopeStoreId = st.id },
                label = { Text(st.name, maxLines = 1) },
                colors = FilterChipDefaults.filterChipColors(
                  selectedContainerColor = nexo.navy,
                  selectedLabelColor = Color.White,
                ),
                modifier = Modifier.testTag("dashboard_owner_scope_store_${st.id}"),
              )
            }
          }
          activeScopeStore?.let { st ->
            OutlinedButton(
              onClick = {
                onSelectActiveStore(st.id)
                onNavigateToSales()
              },
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("dashboard_sell_in_scoped_store"),
            ) {
              Icon(Icons.Outlined.PointOfSale, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text(
                text = "Ir a vender en ${st.name}",
                fontSize = 12.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                textAlign = TextAlign.Center,
              )
            }
          }
        }
      }
    }

    // Period Filter Chips
    item {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Resumen:",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onBackground,
        )
        DashboardPeriod.entries.forEach { option ->
          FilterChip(
            selected = period == option,
            onClick = { onSelectPeriod(option) },
            label = { Text(option.label, maxLines = 1) },
            colors = FilterChipDefaults.filterChipColors(
              selectedContainerColor = nexo.mediumBlue,
              selectedLabelColor = Color.White,
            ),
            modifier = Modifier.testTag("period_chip_${option.name.lowercase()}"),
          )
        }
      }
    }

    // Main Financial KPIs
    item {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          KpiCard(
            title = "Ventas (${period.label})",
            value = Formatters.formatMoney(salesTotal, sym),
            subtitle = "${periodSales.size} operaciones",
            icon = Icons.Outlined.PointOfSale,
            accentColor = nexo.mediumBlue,
            modifier = Modifier.weight(1f),
          )
          KpiCard(
            title = "Ganancia estimada",
            value = Formatters.formatMoney(estimatedProfit, sym),
            subtitle = "Bruta ${Formatters.formatMoney(grossProfit, sym)} - gastos",
            icon = Icons.AutoMirrored.Outlined.TrendingUp,
            accentColor = if (estimatedProfit >= 0L) nexo.profit else nexo.loss,
            modifier = Modifier.weight(1f),
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          KpiCard(
            title = "Compras (${period.label})",
            value = Formatters.formatMoney(purchasesTotal, sym),
            subtitle = "${periodPurchases.size} registros",
            icon = Icons.Outlined.ShoppingBag,
            accentColor = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f),
          )
          KpiCard(
            title = "Gastos (${period.label})",
            value = Formatters.formatMoney(expensesTotal, sym),
            subtitle = "${periodExpenses.size} egresos",
            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
            accentColor = nexo.loss,
            modifier = Modifier.weight(1f),
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          KpiCard(
            title = "Dinero disponible",
            value = Formatters.formatMoney(availableCash, sym),
            subtitle = "Físico ${Formatters.formatMoney(physicalCash, sym)} • Bancos ${Formatters.formatMoney(digitalAndBank, sym)}",
            icon = Icons.Outlined.AccountBalanceWallet,
            accentColor = if (availableCash >= 0L) nexo.profit else nexo.loss,
            modifier = Modifier.weight(1f).testTag("dashboard_cash_kpi"),
          )
          KpiCard(
            title = if (activeScopeStore == null) "Productos (${scopedProducts.size})" else "Stock ${activeScopeStore.name} (${scopedProducts.size})",
            value = Formatters.formatMoney(inventoryCostTotal, sym),
            subtitle = if (activeScopeStore == null) "Valor en almacén (costo)" else "Valor asignado en tienda",
            icon = Icons.Outlined.Inventory2,
            accentColor = nexo.mediumBlue,
            modifier = Modifier.weight(1f).clickable {
              onNavigateToLowStock()
            },
          )
        }
        if (digitalAndBank != 0L || accountsPayableAll > 0L) {
          Card(
            shape = MaterialTheme.shapes.small,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Top,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  "Efectivo físico",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                AutoShrinkSingleLineText(
                  text = Formatters.formatMoney(physicalCash, sym),
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.Bold,
                  color = if (physicalCash >= 0L) nexo.profit else nexo.loss,
                  minFontSize = 9.sp,
                )
              }
              Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                  "Bancos / TM",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                AutoShrinkSingleLineText(
                  text = Formatters.formatMoney(digitalAndBank, sym),
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.Bold,
                  color = nexo.mediumBlue,
                  minFontSize = 9.sp,
                )
              }
              if (accountsPayableAll > 0L) {
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                  Text(
                    "Por pagar",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  AutoShrinkSingleLineText(
                    text = Formatters.formatMoney(accountsPayableAll, sym),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = nexo.loss,
                    minFontSize = 9.sp,
                  )
                }
              }
            }
          }
        }
      }
    }

    // Native Canvas Charts
    item {
      NativeBarChart(
        title = "Balance Operativo (${period.label})",
        data = listOf(
          BarChartDatum("Ventas", salesTotal, nexo.mediumBlue, Formatters.formatMoney(salesTotal, sym)),
          BarChartDatum("Compras", purchasesTotal, MaterialTheme.colorScheme.tertiary, Formatters.formatMoney(purchasesTotal, sym)),
          BarChartDatum("Gastos", expensesTotal, nexo.loss, Formatters.formatMoney(expensesTotal, sym)),
          BarChartDatum(
            "Ganancia",
            estimatedProfit.coerceAtLeast(0L),
            nexo.profit,
            Formatters.formatMoney(estimatedProfit, sym),
          ),
        ),
      )
    }

    item {
      NativeDonutBreakdownCard(
        title = "Gastos por Categoría (${period.label})",
        segments = expenseSegments,
      )
    }

    // Recent Operations
    item {
      Text(
        text = "Últimas Operaciones",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
    }

    if (recentOps.isEmpty()) {
      item {
        EmptyStateCard(
          icon = Icons.AutoMirrored.Outlined.ReceiptLong,
          title = "Sin operaciones aún",
          description = "Agrega productos en Inventario y registra tu primera venta, compra o gasto.",
        )
      }
    } else {
      items(recentOps) { op ->
        Card(
          shape = MaterialTheme.shapes.small,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, nexo.cardBorder),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = op.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = op.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Spacer(Modifier.width(8.dp))
            Text(
              text = op.amountFormatted,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = op.color,
            )
          }
        }
      }
    }
    } // end else (Admin dashboard)

    item {
      HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
      Text(
        text = "Herramienta de control interno administrativo. No constituye un sistema de contabilidad fiscal oficial.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
      )
    }
  }

  if (showOpenShift) {
    val openableStores = remember(visibleStores) { visibleStores }
    var selectedStoreId by remember(showOpenShift, openableStores, state.activeStoreId) {
      mutableStateOf(
        state.activeStore?.id?.takeIf { id -> openableStores.any { it.id == id } }
          ?: openableStores.firstOrNull()?.id
      )
    }
    var cashInput by remember(showOpenShift) { mutableStateOf("0") }
    var notesInput by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
      onDismissRequest = { showOpenShift = false },
      title = { Text(if (state.isServerMode) "Abrir turno de tienda" else "Abrir turno") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (state.isServerMode) {
            Text("Tienda:", style = MaterialTheme.typography.labelMedium)
            if (openableStores.isEmpty()) {
              Text(
                text = "No tienes tiendas asignadas. Pide al dueño asignarte a una tienda.",
                style = MaterialTheme.typography.bodySmall,
                color = nexo.loss,
              )
            } else {
              Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                openableStores.forEach { st ->
                  FilterChip(
                    selected = selectedStoreId == st.id,
                    onClick = { selectedStoreId = st.id; error = null },
                    label = { Text(st.name, maxLines = 1) },
                  )
                }
              }
            }
          }
          OutlinedTextField(
            value = cashInput,
            onValueChange = { cashInput = it; error = null },
            label = { Text("Fondo de caja inicial (0 si no hay)") },
            prefix = { Text(sym) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = notesInput,
            onValueChange = { notesInput = it },
            label = { Text("Observaciones (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      },
      confirmButton = {
        Button(
          onClick = {
            val amount = Formatters.parseMoneyToCents(cashInput)
            when {
              amount == null || amount < 0L -> error = "Monto inválido."
              state.isServerMode && selectedStoreId == null -> error = "Selecciona una tienda."
              state.isServerMode -> onOpenServerShift(selectedStoreId!!, amount, notesInput) { showOpenShift = false }
              else -> onOpenShift(amount, notesInput) { showOpenShift = false }
            }
          },
          enabled = !state.isServerMode || openableStores.isNotEmpty(),
        ) { Text("Abrir turno") }
      },
      dismissButton = { TextButton(onClick = { showOpenShift = false }) { Text("Cancelar") } },
    )
  }

  showCycleSummaryDialog?.let { summary ->
    val bluetoothPrint = rememberBluetoothPrintController { permanentlyDenied ->
      onMessage(
        if (permanentlyDenied) {
          "Permiso de Bluetooth desactivado. Actívalo en Ajustes -> Aplicaciones para imprimir."
        } else {
          "Permiso de Bluetooth requerido para imprimir el ticket."
        }
      )
    }
    val saveCyclePdfLauncher = rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
      if (uri != null) {
        onSaveCycleSummaryPdf(context, uri, summary)
      }
    }
    AlertDialog(
      onDismissRequest = { showCycleSummaryDialog = null },
      title = { Text("Cuadre Global #${summary.cycleId}") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text("Ventas totales: ${Formatters.formatMoney(summary.totalSalesCents, sym)}", fontWeight = FontWeight.Bold)
          Text(
            text = "Efectivo esperado: ${Formatters.formatMoney(summary.totalCashExpectedCents, sym)} • Contado: ${Formatters.formatMoney(summary.totalCashCountedCents, sym)}",
            style = MaterialTheme.typography.bodySmall,
          )
          Text(
            text = "Diferencia efectivo: ${Formatters.formatMoney(summary.totalCashDifferenceCents, sym, includeSign = true)}",
            style = MaterialTheme.typography.bodySmall,
            color = if (summary.totalCashDifferenceCents < 0L) nexo.loss else nexo.profit,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Gastos tiendas: ${Formatters.formatMoney(summary.totalStoreExpensesCents, sym)} • Generales: ${Formatters.formatMoney(summary.totalGeneralExpensesCents, sym)}",
            style = MaterialTheme.typography.bodySmall,
          )
          if (summary.totalShrinkageCents > 0L) {
            Text("Mermas: ${Formatters.formatMoney(summary.totalShrinkageCents, sym)}", style = MaterialTheme.typography.bodySmall)
          }
          Text(
            text = "Utilidad neta: ${Formatters.formatMoney(summary.totalNetProfitCents, sym)}",
            style = MaterialTheme.typography.titleSmall,
            color = if (summary.totalNetProfitCents < 0L) nexo.loss else nexo.profit,
            fontWeight = FontWeight.Bold,
          )
          if (summary.stores.isNotEmpty()) {
            HorizontalDivider()
            Text("Desglose por tienda:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            summary.stores.forEach { st ->
              Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
              ) {
                Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text("${st.storeName} (${ServerUiLabels.shiftStatusSpanish(st.status)})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                  Text("Ventas: ${Formatters.formatMoney(st.salesTotalCents, sym)} • Neto: ${Formatters.formatMoney(st.netProfitCents, sym)}", style = MaterialTheme.typography.bodySmall)
                  if (st.cashDifferenceCents != 0L || st.inventoryDifferenceCents != 0L) {
                    Text(
                      text = "Dif. ef.: ${Formatters.formatMoney(st.cashDifferenceCents, sym, includeSign = true)} • Dif. inv.: ${Formatters.formatMoney(st.inventoryDifferenceCents, sym, includeSign = true)}",
                      style = MaterialTheme.typography.labelSmall,
                      color = nexo.loss,
                    )
                  }
                }
              }
            }
          }
          HorizontalDivider()
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { bluetoothPrint.requestOrRun { onPrintCycleSummaryTicket(summary) } },
              enabled = !state.isSyncing,
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cycle_summary_print_ticket"),
            ) {
              Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Imprimir ticket ($printerPaperWidthMm mm)")
            }
            OutlinedButton(
              onClick = { saveCyclePdfLauncher.launch("cuadre_global_${summary.cycleId}.pdf") },
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cycle_summary_save_pdf"),
            ) {
              Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Guardar PDF")
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { onShareCycleSummaryPdf(summary) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cycle_summary_share_pdf"),
              ) {
                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Compartir", maxLines = 1)
              }
              OutlinedButton(
                onClick = { onPrintCycleSummaryPdf(context, summary) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cycle_summary_print_pdf"),
              ) {
                Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("PDF sistema", maxLines = 1)
              }
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = { showCycleSummaryDialog = null }) { Text("Cerrar") } },
    )
  }

  if (showAlertsDialog) {
    val hasSysNotifPerm = remember(notifPermissionTick) {
      NexoNotificationHelper.hasPermission(context)
    }
    AlertDialog(
      onDismissRequest = { showAlertsDialog = false },
      modifier = Modifier.testTag("dashboard_alerts_dialog"),
      title = { Text("Alertas importantes") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (visibleAlertCount == 0) {
            Text(
              text = "Todo en orden. No hay alertas pendientes por revisar.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (showOutAlertCard) {
            Card(
              onClick = {
                if (!state.isSeller) {
                  showAlertsDialog = false
                  onNavigateToOutOfStock()
                }
              },
              colors = CardDefaults.cardColors(containerColor = nexo.lossContainer),
              border = BorderStroke(1.dp, nexo.loss.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth().testTag("alert_item_out_of_stock"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(
                    text = "${visibleOutProducts.size} productos agotados (stock 0)",
                    style = MaterialTheme.typography.titleSmall,
                    color = nexo.loss,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = visibleOutProducts.take(4).joinToString(", ") { it.name } +
                      if (visibleOutProducts.size > 4) " y ${visibleOutProducts.size - 4} más" else "",
                    style = MaterialTheme.typography.bodySmall,
                  )
                  if (!state.isSeller) {
                    Text("Toca para ver agotados en Inventario", style = MaterialTheme.typography.labelSmall, color = nexo.mediumBlue)
                  }
                }
                IconButton(
                  onClick = { onDismissOutOfStockAlert(activeOutIds, context) },
                  modifier = Modifier.size(36.dp).testTag("alert_dismiss_out_of_stock"),
                ) {
                  Icon(Icons.Outlined.DeleteOutline, contentDescription = "Eliminar alerta de agotados", tint = nexo.loss, modifier = Modifier.size(18.dp))
                }
              }
            }
          }
          if (showLowAlertCard) {
            Card(
              onClick = {
                if (!state.isSeller) {
                  showAlertsDialog = false
                  onNavigateToLowStock()
                }
              },
              colors = CardDefaults.cardColors(containerColor = nexo.warningContainer),
              border = BorderStroke(1.dp, nexo.warning.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth().testTag("alert_item_low_stock"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(
                    text = "${visibleLowProducts.size} productos con stock bajo",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = visibleLowProducts.take(4).joinToString(", ") { "${it.name} (${Formatters.formatQuantity(it.stock)})" } +
                      if (visibleLowProducts.size > 4) " y ${visibleLowProducts.size - 4} más" else "",
                    style = MaterialTheme.typography.bodySmall,
                  )
                  if (!state.isSeller) {
                    Text("Toca para revisar en Inventario", style = MaterialTheme.typography.labelSmall, color = nexo.mediumBlue)
                  }
                }
                IconButton(
                  onClick = { onDismissLowStockAlert(activeLowIds, context) },
                  modifier = Modifier.size(36.dp).testTag("alert_dismiss_low_stock"),
                ) {
                  Icon(Icons.Outlined.DeleteOutline, contentDescription = "Eliminar alerta de stock bajo", tint = nexo.loss, modifier = Modifier.size(18.dp))
                }
              }
            }
          }
          visibleShiftAlerts.forEach { shiftAlert ->
            val isSurplus = shiftAlert.isSurplus
            val netAbs = kotlin.math.abs(shiftAlert.netBalanceCents)
            val accentColor = if (isSurplus) nexo.mediumBlue else nexo.loss
            val containerColor = if (isSurplus) Color(0xFFDBEAFE) else nexo.lossContainer
            Card(
              onClick = {
                showAlertsDialog = false
                onCloseShiftRequested()
              },
              colors = CardDefaults.cardColors(containerColor = containerColor),
              border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
              modifier = Modifier.fillMaxWidth().testTag("alert_item_shift_${shiftAlert.shiftId}"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(
                    text = "Turno #${shiftAlert.shiftId} • ${shiftAlert.displayName}",
                    style = MaterialTheme.typography.titleSmall,
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = "${if (isSurplus) "Sobrante real" else "Faltante real"}: ${Formatters.formatMoney(netAbs, sym)} (${shiftAlert.valuationLabel})",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Text(
                    text = "Cerrado: ${Formatters.formatDateTime(shiftAlert.closedAtMs, df)} • Toca para ver turnos",
                    style = MaterialTheme.typography.labelSmall,
                    color = nexo.mediumBlue,
                  )
                }
                IconButton(
                  onClick = { onDismissShiftAlert(setOf(shiftAlert.shiftId), context) },
                  modifier = Modifier.size(36.dp).testTag("alert_dismiss_shift_${shiftAlert.shiftId}"),
                ) {
                  Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = "Eliminar alerta de turno #${shiftAlert.shiftId}",
                    tint = accentColor,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }
          serverLowStockAlerts.forEach { al ->
            Card(
              onClick = {
                showAlertsDialog = false
                onNavigateToLowStock()
              },
              colors = CardDefaults.cardColors(containerColor = nexo.warningContainer),
              border = BorderStroke(1.dp, nexo.warning.copy(alpha = 0.45f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = "Stock bajo en ${al.storeName}: ${al.name}",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = "Cód: ${al.code} • Actual: ${Formatters.formatQuantity(al.quantity)} (mín. ${Formatters.formatQuantity(al.minStock)})",
                  style = MaterialTheme.typography.bodySmall,
                )
              }
            }
          }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasSysNotifPerm) {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
              border = BorderStroke(1.dp, nexo.mediumBlue.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth().testTag("alert_enable_system_notifications_card"),
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = nexo.mediumBlue, modifier = Modifier.size(18.dp))
                  Text(
                    text = "Recibe estos avisos en tu teléfono",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                  )
                }
                Text(
                  text = "Activa las notificaciones del sistema para enterarte al instante si un producto se agota o hay diferencias en turnos.",
                  style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(
                  onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                  modifier = Modifier.fillMaxWidth().testTag("alert_grant_notifications_button"),
                ) {
                  Text("Permitir notificaciones")
                }
              }
            }
          }
        }
      },
      dismissButton = {
        if (visibleAlertCount > 0) {
          TextButton(
            onClick = { onDismissAllAlerts(activeOutIds, activeLowIds, activeShiftIds, context) },
            modifier = Modifier.testTag("alert_dismiss_all_button"),
          ) {
            Text("Limpiar todo", color = nexo.loss)
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showAlertsDialog = false }) { Text("Cerrar") }
      },
    )
  }

  selectedTransferForReceipt?.let { tr ->
    TransferReceiptDialog(
      assignment = tr,
      config = config,
      products = state.products,
      stores = state.stores,
      printerPaperWidthMm = printerPaperWidthMm,
      isBusy = state.isSyncing,
      onDismiss = { selectedTransferForReceipt = null },
      onPrintTicket = onPrintTransferTicket,
      onSavePdf = onSaveTransferPdf,
      onSharePdf = onShareTransferPdf,
      onPrintPdf = onPrintTransferPdf,
      onMessage = onMessage,
    )
  }

}
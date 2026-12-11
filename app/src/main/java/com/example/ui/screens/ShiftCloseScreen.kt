package com.example.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.Formatters
import com.example.core.ServerUiLabels
import com.example.core.ShiftCuadreStatus
import com.example.core.TicketPrinter
import com.example.core.evaluateShiftCuadre
import com.example.data.local.CashMovementType
import com.example.data.local.ExpenseCategory
import com.example.data.local.MovementType
import com.example.data.local.PaymentMethod
import com.example.data.local.ProductEntity
import com.example.data.local.WorkShiftEntity
import com.example.data.remote.ServerFinalizeCountResponse
import com.example.data.remote.ServerShiftAuditPreviewDto
import com.example.data.remote.ServerStoreShiftDto
import com.example.data.repository.ShiftStockAdjustment
import com.example.ui.NexoAppState
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.BillCounterSection
import com.example.ui.components.ClearTextButton
import com.example.ui.components.CuadreResultBanner
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.InventoryCountToolbar
import com.example.ui.components.ShiftQuickExpenseDialog
import com.example.ui.components.ShiftQuickShrinkageDialog
import com.example.ui.components.ShiftShrinkageCandidate
import com.example.ui.components.StatusPill
import com.example.ui.components.rememberBluetoothPrintController
import com.example.ui.theme.LocalNexoColors
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToLong

private data class WriteOffReasonOption(val code: String, val label: String)

private val WRITE_OFF_REASONS = listOf(
  WriteOffReasonOption("MERMA", "Merma"),
  WriteOffReasonOption("DETERIORO", "Deterioro"),
  WriteOffReasonOption("RETIRO_DUENO", "Retiro dueño"),
  WriteOffReasonOption("CONSUMO_TRABAJADOR", "Consumo trabajador"),
  WriteOffReasonOption("ERROR_CONTEO", "Error conteo"),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShiftCloseScreen(
  state: NexoAppState,
  isBusy: Boolean,
  activeShift: WorkShiftEntity?,
  workShifts: List<WorkShiftEntity>,
  printerPaperWidthMm: Int = 58,
  scannedProduct: ProductEntity? = null,
  onClearScannedProduct: () -> Unit = {},
  onScanResult: (String) -> Unit = {},
  onRecordExpense: (
    category: ExpenseCategory,
    concept: String,
    amountCents: Long,
    dateMs: Long,
    method: PaymentMethod,
    notes: String,
    onDone: () -> Unit,
  ) -> Unit = { _, _, _, _, _, _, _ -> },
  onAdjustStock: (Long, Double, String, String, () -> Unit) -> Unit = { _, _, _, _, _ -> },
  onRecordWriteOff: (Long, Long, Double, String, String, () -> Unit) -> Unit = { _, _, _, _, _, _ -> },
  onDownloadPdf: (Context, Uri, Long) -> Unit = { _, _, _ -> },
  onBack: () -> Unit,
  onCloseShift: (
    shiftId: Long,
    countedCashCents: Long,
    breakdownJson: String,
    notes: String,
    stockDifferenceCents: Long,
    reportedTransferCents: Long,
    stockAdjustments: List<ShiftStockAdjustment>,
    onDone: () -> Unit,
  ) -> Unit,
  onReopenShift: (shiftId: Long, onDone: () -> Unit) -> Unit = { _, _ -> },
  onReopenServerShift: (shiftId: Long, notes: String, onDone: () -> Unit) -> Unit = { _, _, cb -> cb() },
  onPrintTicket: (Long) -> Unit,
  onSharePdf: (Long) -> Unit,
  onCloseCurrentStoreShift: (shiftId: Long, notes: String, onDone: () -> Unit) -> Unit = { _, _, cb -> cb() },
  onCloseAndAuditStoreShift: (shiftId: Long, notes: String, onLoaded: (ServerShiftAuditPreviewDto) -> Unit) -> Unit = { _, _, _ -> },
  onLoadShiftAuditPreview: (shiftId: Long, onLoaded: (ServerShiftAuditPreviewDto) -> Unit) -> Unit = { _, _ -> },
  onFinalizeShiftCount: (
    shiftId: Long,
    countedCashCents: Long,
    countedTransferCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String,
    onDone: (ServerFinalizeCountResponse) -> Unit,
  ) -> Unit = { _, _, _, _, _, _ -> },
  onSyncNow: () -> Unit = {},
  onPostShrinkage: (storeId: Long?, productId: Long, quantity: Double, reason: String, shiftId: Long?, onDone: () -> Unit) -> Unit = { _, _, _, _, _, cb -> cb() },
  onRecordServerShiftExpense: (
    category: ExpenseCategory,
    concept: String,
    amountCents: Long,
    dateMs: Long,
    method: PaymentMethod,
    notes: String,
    storeId: Long?,
    onDone: () -> Unit,
  ) -> Unit = { _, _, _, _, _, _, _, cb -> cb() },
  onPrintServerShiftTicket: (
    audit: ServerShiftAuditPreviewDto,
    countedCashCents: Long,
    countedTransferCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String,
  ) -> Unit = { _, _, _, _, _ -> },
  onPrintClosedServerShiftTicket: (ServerStoreShiftDto) -> Unit = {},
  onMessage: (String) -> Unit = {},
) {
  if (state.isServerMode) {
    ServerShiftClosingScreen(
      state = state,
      isBusy = isBusy,
      printerPaperWidthMm = printerPaperWidthMm,
      scannedProduct = scannedProduct,
      onClearScannedProduct = onClearScannedProduct,
      onScanResult = onScanResult,
      onBack = onBack,
      onCloseCurrentStoreShift = onCloseCurrentStoreShift,
      onCloseAndAuditStoreShift = onCloseAndAuditStoreShift,
      onLoadShiftAuditPreview = onLoadShiftAuditPreview,
      onFinalizeShiftCount = onFinalizeShiftCount,
      onReopenServerShift = onReopenServerShift,
      onPostShrinkage = onPostShrinkage,
      onRecordExpense = onRecordServerShiftExpense,
      onPrintServerShiftTicket = onPrintServerShiftTicket,
      onPrintClosedServerShiftTicket = onPrintClosedServerShiftTicket,
      onSyncNow = onSyncNow,
      onMessage = onMessage,
    )
    return
  }

  val nexo = LocalNexoColors.current
  val context = androidx.compose.ui.platform.LocalContext.current
  val sym = state.config?.currencySymbol ?: "CUP "
  val df = state.config?.dateFormatPattern ?: "dd/MM/yyyy"

  var cashInput by remember { mutableStateOf("0") }
  var transferInput by remember { mutableStateOf("0") }
  var notes by remember { mutableStateOf("") }
  var useBillCounter by remember { mutableStateOf(false) }
  var applyInventoryAdjustments by remember { mutableStateOf(true) }
  var productSearch by remember { mutableStateOf("") }
  var showPreview by remember { mutableStateOf(false) }
  var showCameraScanner by remember { mutableStateOf(false) }
  var showExpenseDialog by remember { mutableStateOf(false) }
  var showAdjustDialog by remember { mutableStateOf(false) }
  var showAllProducts by remember { mutableStateOf(false) }
  var showOnlyDiscrepancies by remember { mutableStateOf(false) }
  var showDiscrepancyConfirm by remember { mutableStateOf(false) }
  var pendingReopenShiftId by remember { mutableStateOf<Long?>(null) }
  var closedShiftId by remember { mutableStateOf<Long?>(null) }
  var selectedCardProduct by remember { mutableStateOf<ProductEntity?>(null) }
  var selectedCardInitialMode by remember { mutableStateOf(0) }
  val listState = rememberLazyListState()
  val scope = rememberCoroutineScope()

  fun shiftSystemStock(p: ProductEntity): Double =
    if (state.isServerMode) state.myAssignedStockByProductId[p.id] ?: 0.0 else p.stock

  val sortedProducts = remember(state.products, state.isServerMode, state.myAssignedStockByProductId) {
    val base = if (state.isServerMode) {
      state.products.filter { (state.myAssignedStockByProductId[it.id] ?: 0.0) > 0.0 || it.isActive }
        .sortedByDescending { state.myAssignedStockByProductId[it.id] ?: 0.0 }
    } else {
      state.products
    }
    base.sortedWith(compareByDescending<ProductEntity> { if (state.isServerMode) (state.myAssignedStockByProductId[it.id] ?: 0.0) > 0.0 else false }.thenBy { it.name.lowercase() })
  }

  val downloadLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/pdf"),
  ) { uri ->
    val targetId = closedShiftId ?: workShifts.firstOrNull { it.closedAt != null }?.id
    if (uri != null && targetId != null) onDownloadPdf(context, uri, targetId)
  }

  val counts = remember { mutableStateMapOf<Long, Int>() }
  val physicalCounts = remember { mutableStateMapOf<Long, String>() }

  fun setFinalFromValue(p: ProductEntity, value: Double) {
    physicalCounts[p.id] = Formatters.formatQuantity(value)
  }

  val focusRequester = remember { FocusRequester() }

  if (showPreview && closedShiftId != null) {
    val id = closedShiftId!!
    val closed = workShifts.firstOrNull { it.id == id }
    AlertDialog(
      onDismissRequest = { showPreview = false },
      title = { Text("Turno cerrado #$id") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = if (closed != null) {
              TicketPrinter.shiftPreview(
                shift = closed,
                symbol = sym,
                dateFormat = df,
                paperWidthMm = printerPaperWidthMm,
                businessName = state.config?.businessName.orEmpty(),
                sales = state.sales,
                purchases = state.purchases,
                expenses = state.expenses,
                writeOffMovements = state.movements,
                lowStockProducts = if (closed.closedAt == null) {
                  sortedProducts.filter { it.isActive && it.stock <= it.minStock && it.id !in state.alertedLowStockIds }
                } else {
                  sortedProducts.filter { it.isActive && it.stock <= it.minStock }
                },
                cashMovements = state.cashMovements,
                valuationMethod = state.config?.inventoryValuationMethod ?: "SALE_PRICE",
                products = state.products,
              )
            } else {
              "Cierre guardado correctamente."
            },
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
          )
          Text("Elige qué hacer con el comprobante del cierre:")
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 3,
          ) {
            OutlinedButton(
              onClick = { onPrintTicket(id) },
              enabled = !isBusy,
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
              modifier = Modifier.weight(1f).widthIn(min = 84.dp).heightIn(min = 48.dp),
            ) { Text("Imprimir", fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
            OutlinedButton(
              onClick = { downloadLauncher.launch("balance_turno_$id.pdf") },
              enabled = !isBusy,
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
              modifier = Modifier.weight(1f).widthIn(min = 84.dp).heightIn(min = 48.dp),
            ) { Text("PDF", fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
            OutlinedButton(
              onClick = { onSharePdf(id) },
              enabled = !isBusy,
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
              modifier = Modifier.weight(1f).widthIn(min = 84.dp).heightIn(min = 48.dp),
            ) { Text("Compartir", fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
          }
        }
      },
      confirmButton = {
        Button(onClick = { showPreview = false }) { Text("Cerrar") }
      },
    )
  }

  pendingReopenShiftId?.let { reopenId ->
    AlertDialog(
      onDismissRequest = { pendingReopenShiftId = null },
      title = { Text("¿Reabrir turno #$reopenId?") },
      text = {
        Text(
          "El último turno cerrado volverá a estar activo para corregir ventas, gastos, conteos o bajas pendientes. " +
            "Si al cerrarlo se aplicaron ajustes de inventario, se revertirán automáticamente."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onReopenShift(reopenId) {
              pendingReopenShiftId = null
              showPreview = false
            }
          },
          enabled = !isBusy,
          modifier = Modifier.testTag("shift_reopen_confirm_button"),
        ) { Text("Sí, reabrir turno") }
      },
      dismissButton = {
        TextButton(onClick = { pendingReopenShiftId = null }) { Text("Cancelar") }
      },
    )
  }

  if (activeShift == null) {
    val recentClosed = remember(workShifts) {
      workShifts.filter { it.closedAt != null }
        .sortedByDescending { it.closedAt ?: it.openedAt }
        .take(10)
    }
    Scaffold(
      contentWindowInsets = WindowInsets(0),
      topBar = {
        TopAppBar(
          windowInsets = WindowInsets(0),
          title = { Text("Cerrar turno") },
          navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.testTag("shift_close_back_button")) {
              Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Volver")
            }
          },
        )
      },
    ) { padding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(padding)
          .padding(16.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text("No hay ningún turno abierto.", style = MaterialTheme.typography.titleMedium)
        Text(
          text = "Abre un turno desde Inicio para registrar ventas, gastos y generar su cierre.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onBack, modifier = Modifier.fillMaxWidth().height(48.dp)) {
          Text("Volver a Inicio")
        }

        if (recentClosed.isNotEmpty()) {
          HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
          Text("Últimos cierres de turno", style = MaterialTheme.typography.titleMedium)
          recentClosed.forEachIndexed { index, past ->
            Card(
              shape = MaterialTheme.shapes.small,
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              border = BorderStroke(1.dp, nexo.cardBorder),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                  text = "Turno #${past.id} • ${Formatters.formatDateTime(past.closedAt ?: past.openedAt, df)}",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = "Esperado: ${Formatters.formatMoney(past.expectedCashCents ?: 0L, sym)} • Contado: ${Formatters.formatMoney(past.countedCashCents ?: 0L, sym)}",
                  style = MaterialTheme.typography.bodySmall,
                )
                val pastDiff = past.differenceCents ?: 0L
                val pastJson = remember(past.summaryJson) {
                  runCatching { JSONObject(past.summaryJson) }.getOrNull()
                }
                val pastTransferDiff = pastJson?.optLong("transferDifferenceCents", 0L) ?: 0L
                val pastStockDiff = pastJson?.optLong("stockDifferenceCents", 0L) ?: 0L
                val pastMissing = pastJson?.optDouble("missingUnits", 0.0) ?: 0.0
                val pastExcess = pastJson?.optDouble("excessUnits", 0.0) ?: 0.0
                val hasPastDiscrepancy = pastDiff != 0L || pastTransferDiff != 0L || pastStockDiff != 0L ||
                  pastMissing > 0.0001 || pastExcess > 0.0001
                Text(
                  text = if (hasPastDiscrepancy) {
                    buildString {
                      append("Descuadre • Ef.: ")
                      append(Formatters.formatMoney(pastDiff, sym, includeSign = true))
                      if (pastMissing > 0.0001 || pastExcess > 0.0001) {
                        append(" • Merc.: -${Formatters.formatQuantity(pastMissing)} / +${Formatters.formatQuantity(pastExcess)} u.")
                      }
                    }
                  } else {
                    "Turno cuadrado"
                  },
                  style = MaterialTheme.typography.labelMedium,
                  color = if (hasPastDiscrepancy) nexo.loss else nexo.profit,
                  fontWeight = FontWeight.Bold,
                )
                FlowRow(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                  maxItemsInEachRow = 3,
                ) {
                  OutlinedButton(
                    onClick = { onPrintTicket(past.id) },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 90.dp).heightIn(min = 48.dp),
                  ) {
                    Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Imprimir", fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                  }
                  OutlinedButton(
                    onClick = {
                      closedShiftId = past.id
                      downloadLauncher.launch("balance_turno_${past.id}.pdf")
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 90.dp).heightIn(min = 48.dp),
                  ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("PDF", fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                  }
                  OutlinedButton(
                    onClick = { onSharePdf(past.id) },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 90.dp).heightIn(min = 48.dp),
                  ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Compartir", fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                  }
                }
                if (!state.isServerMode && index == 0) {
                  OutlinedButton(
                    onClick = { pendingReopenShiftId = past.id },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("shift_reopen_last_button"),
                  ) {
                    Text("Reabrir último turno", textAlign = TextAlign.Center)
                  }
                }
              }
            }
          }
        }
      }
    }
    return
  }

  val shift = activeShift
  val shiftSales = remember(state.sales, shift.id) { state.sales.filter { it.sale.shiftId == shift.id } }
  val shiftExpenses = remember(state.expenses, shift.id) { state.expenses.filter { it.shiftId == shift.id } }
  val shiftCash = remember(state.cashMovements, shift.id) { state.cashMovements.filter { it.shiftId == shift.id } }
  val shiftPurchases = remember(state.purchases, shift.id) { state.purchases.filter { it.purchase.shiftId == shift.id } }
  val shiftWriteOffMovements = remember(state.movements, shift.id, shift.openedAt) {
    state.movements.filter { mv ->
      mv.quantityDelta < 0.0 && (
        (mv.referenceType == "CUADRE_TURNO" && mv.referenceId == shift.id) ||
          ((mv.type == MovementType.LOSS || mv.type == MovementType.DAMAGED) && mv.timestamp >= shift.openedAt)
        )
    }
  }
  val useSaleValuation = (state.config?.inventoryValuationMethod ?: "SALE_PRICE") != "COST_PRICE"
  val valuationLabel = if (useSaleValuation) "a p. venta" else "al costo"
  val productMap = remember(state.products) { state.products.associateBy { it.id } }
  val shiftWriteOffUnits = shiftWriteOffMovements.sumOf { -it.quantityDelta }
  val shiftWriteOffValuedCents = shiftWriteOffMovements.sumOf { mv ->
    val unitVal = if (useSaleValuation) productMap[mv.productId]?.salePriceCents ?: mv.unitCostCents else mv.unitCostCents
    (-mv.quantityDelta * unitVal.toDouble()).roundToLong()
  }

  val salesCash = shiftSales.filter { it.sale.paymentMethod == PaymentMethod.CASH.label }.sumOf { it.sale.totalCents }
  val salesTransfer = shiftSales.filter {
    it.sale.paymentMethod == PaymentMethod.TRANSFER.label ||
      it.sale.paymentMethod == PaymentMethod.TRANSFERMOVIL.label
  }.sumOf { it.sale.totalCents }
  val salesCard = shiftSales.filter { it.sale.paymentMethod == PaymentMethod.CARD.label }.sumOf { it.sale.totalCents }
  val expensesCash = shiftExpenses.filter { it.paymentMethod == PaymentMethod.CASH.label }.sumOf { it.amountCents }
  val purchasePaymentsCash = shiftCash.filter {
    it.type == CashMovementType.PURCHASE_PAYMENT && it.paymentChannel == PaymentMethod.CASH.label
  }.sumOf { it.amountCents }
  val manualIn = shiftCash.filter {
    it.type == CashMovementType.MANUAL_IN && it.paymentChannel == PaymentMethod.CASH.label
  }.sumOf { it.amountCents }
  val manualOut = shiftCash.filter {
    it.type == CashMovementType.MANUAL_OUT && it.paymentChannel == PaymentMethod.CASH.label
  }.sumOf { it.amountCents }
  val returnsCash = shiftCash.filter {
    it.type == CashMovementType.SALE_RETURN && it.paymentChannel == PaymentMethod.CASH.label
  }.sumOf { it.amountCents }
  val returnsTransfer = shiftCash.filter {
    it.type == CashMovementType.SALE_RETURN && (
      it.paymentChannel == PaymentMethod.TRANSFER.label ||
        it.paymentChannel == PaymentMethod.TRANSFERMOVIL.label
      )
  }.sumOf { it.amountCents }
  val expectedCash = shift.openingCashCents + salesCash + manualIn - expensesCash - manualOut - purchasePaymentsCash - returnsCash
  val expectedTransfers = (shiftCash.filter {
    it.isIncome && (
      it.paymentChannel == PaymentMethod.TRANSFER.label ||
        it.paymentChannel == PaymentMethod.TRANSFERMOVIL.label
      )
  }.sumOf { it.amountCents } - returnsTransfer).coerceAtLeast(0L)

  val denoms = remember(state.cashDenominations, state.config?.currencyCode) {
    state.cashDenominations
      .filter { it.currencyCode.equals(state.config?.currencyCode, ignoreCase = true) }
      .ifEmpty { state.cashDenominations }
      .distinctBy { it.id }
  }
  val cashCents = Formatters.parseMoneyToCents(cashInput) ?: 0L
  val transferCents = Formatters.parseMoneyToCents(transferInput) ?: 0L
  val counted = if (useBillCounter) {
    denoms.sumOf { it.valueCents * (counts[it.id] ?: 0).toLong() }
  } else {
    cashCents
  }

  val stockDiffs by remember(productMap, state.isServerMode, state.myAssignedStockByProductId) {
    derivedStateOf {
      physicalCounts.entries.mapNotNull { (productId, typed) ->
        val p = productMap[productId] ?: return@mapNotNull null
        val real = Formatters.parseQuantity(typed) ?: return@mapNotNull null
        val systemStock = shiftSystemStock(p)
        val delta = real - systemStock
        if (abs(delta) < 0.0001) null else Triple(p, real, delta)
      }
    }
  }
  val missingUnits = remember(stockDiffs) { stockDiffs.filter { it.third < 0.0 }.sumOf { -it.third } }
  val excessUnits = remember(stockDiffs) { stockDiffs.filter { it.third > 0.0 }.sumOf { it.third } }
  val stockValueCents = remember(stockDiffs, useSaleValuation) {
    stockDiffs.sumOf { (p, _, delta) ->
      val unitVal = if (useSaleValuation) p.salePriceCents else p.costPriceCents
      (delta * unitVal.toDouble()).roundToLong()
    }
  }

  // Diferencia de efectivo pura (sin sumar transferencias ni mercancía).
  val cashDiff = counted - expectedCash
  val transferDiff = transferCents - expectedTransfers
  val valuationMethod = state.config?.inventoryValuationMethod ?: "SALE_PRICE"
  val cuadreEval = remember(cashDiff, transferDiff, stockValueCents, valuationMethod, excessUnits, missingUnits) {
    evaluateShiftCuadre(
      cashDiffCents = cashDiff,
      transferDiffCents = transferDiff,
      stockValueCents = stockValueCents,
      valuationMethod = valuationMethod,
      excessUnits = excessUnits,
      missingUnits = missingUnits,
    )
  }

  val diffProductIds = remember(stockDiffs) { stockDiffs.map { it.first.id }.toSet() }
  LaunchedEffect(diffProductIds.isEmpty()) {
    if (diffProductIds.isEmpty() && showOnlyDiscrepancies) {
      showOnlyDiscrepancies = false
    }
  }

  val filteredProducts = remember(sortedProducts, productSearch, showAllProducts, showOnlyDiscrepancies, diffProductIds) {
    val q = productSearch.trim().lowercase()
    val base = if (showOnlyDiscrepancies && diffProductIds.isNotEmpty()) {
      sortedProducts.filter { it.id in diffProductIds }
    } else {
      sortedProducts
    }
    val matches = if (q.isEmpty()) {
      base
    } else {
      base.filter { p -> p.code.lowercase().contains(q) || p.name.lowercase().contains(q) }
    }
    if (showAllProducts || showOnlyDiscrepancies || q.isNotEmpty()) matches else matches.take(10)
  }

  val hasDetailsCard = shiftExpenses.isNotEmpty() || shiftWriteOffMovements.isNotEmpty() || returnsCash > 0L || returnsTransfer > 0L
  val inventoryControlsIndex = if (hasDetailsCard) 4 else 3

  fun submitCloseShift() {
    val breakdown = JSONArray().apply {
      denoms.forEach { d ->
        val n = counts[d.id] ?: 0
        if (n > 0) {
          put(JSONObject().apply {
            put("label", d.label)
            put("valueCents", d.valueCents)
            put("qty", n)
          })
        }
      }
    }.toString()
    val adjustmentsToApply = if (applyInventoryAdjustments) {
      stockDiffs.map { (p, realStock, _) -> ShiftStockAdjustment(productId = p.id, realStock = realStock) }
    } else {
      emptyList()
    }
    onCloseShift(
      shift.id,
      counted,
      breakdown,
      notes,
      stockValueCents,
      transferCents,
      adjustmentsToApply,
    ) {
      closedShiftId = shift.id
      showPreview = true
    }
  }

  val discrepancyLines = remember(cashDiff, expectedTransfers, transferCents, transferDiff, missingUnits, excessUnits, sym) {
    buildList {
      if (cashDiff < 0L) add("• Efectivo: Faltante de ${Formatters.formatMoney(abs(cashDiff), sym)}")
      if (cashDiff > 0L) add("• Efectivo: Sobrante de ${Formatters.formatMoney(cashDiff, sym)}")
      if ((expectedTransfers > 0L || transferCents > 0L) && transferDiff != 0L) {
        val lbl = if (transferDiff < 0L) "Faltante" else "Sobrante"
        add("• Transferencias: $lbl de ${Formatters.formatMoney(abs(transferDiff), sym)}")
      }
      if (missingUnits > 0.0001) add("• Mercancía: Faltante de ${Formatters.formatQuantity(missingUnits)} unidades")
      if (excessUnits > 0.0001) add("• Mercancía: Sobrante de ${Formatters.formatQuantity(excessUnits)} unidades")
    }
  }

  Scaffold(
    contentWindowInsets = WindowInsets(0),
    topBar = {
      TopAppBar(
        windowInsets = WindowInsets(0),
        title = { Text("Cerrar turno #${shift.id}") },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("shift_close_back_button")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Volver")
          }
        },
      )
    },
    bottomBar = {
      Surface(
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surface,
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val hasUnitDiscrepancy = missingUnits > 0.0001 || excessUnits > 0.0001
            Text(
              text = when {
                cuadreEval.status == ShiftCuadreStatus.EXACT -> "Cuadre: Exacto"
                cuadreEval.status == ShiftCuadreStatus.COMPENSATED -> "Cuadre: Conteo físico"
                cashDiff != 0L -> "Descuadre ef.: ${Formatters.formatMoney(cashDiff, sym, includeSign = true)}"
                transferDiff != 0L -> "Descuadre transf.: ${Formatters.formatMoney(transferDiff, sym, includeSign = true)}"
                else -> "Descuadre de mercancía"
              },
              style = MaterialTheme.typography.labelMedium,
              color = when {
                cuadreEval.isBalanced -> nexo.profit
                cashDiff < 0L || transferDiff < 0L || missingUnits > 0.0001 -> nexo.loss
                else -> nexo.warning
              },
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = if (stockDiffs.isEmpty()) "Conteo: sin dif." else "${stockDiffs.size} dif. stock",
              style = MaterialTheme.typography.labelMedium,
              color = if (cuadreEval.isBalanced) nexo.profit else if (hasUnitDiscrepancy) nexo.loss else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Button(
            onClick = {
              if (!cuadreEval.isBalanced && discrepancyLines.isNotEmpty()) {
                showDiscrepancyConfirm = true
              } else {
                submitCloseShift()
              }
            },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("shift_confirm_close_button"),
          ) { Text("Confirmar cierre") }
        }
      }
    },
  ) { padding ->
    LazyColumn(
      state = listState,
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
        .testTag("shift_close_list"),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item(key = "shift_summary_card") {
        Card(
          colors = CardDefaults.cardColors(containerColor = nexo.navy),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("RESUMEN DEL TURNO", color = Color.White, fontWeight = FontWeight.Bold)
            Text("Fondo inicial: ${Formatters.formatMoney(shift.openingCashCents, sym)}", color = Color.White, style = MaterialTheme.typography.bodySmall)
            Text("Ventas efectivo: ${Formatters.formatMoney(salesCash, sym)}", color = Color.White, style = MaterialTheme.typography.bodySmall)
            if (manualIn > 0L) {
              Text("Entradas caja: ${Formatters.formatMoney(manualIn, sym)}", color = Color.White, style = MaterialTheme.typography.bodySmall)
            }
            Text("Gastos del turno: ${Formatters.formatMoney(shiftExpenses.sumOf { it.amountCents }, sym)} (efectivo ${Formatters.formatMoney(expensesCash, sym)})", color = Color.White, style = MaterialTheme.typography.bodySmall)
            if (purchasePaymentsCash > 0L) {
              Text("Compras en efectivo: ${Formatters.formatMoney(purchasePaymentsCash, sym)}", color = Color.White, style = MaterialTheme.typography.bodySmall)
            }
            if (returnsCash > 0L) {
              Text("Devoluciones en efectivo: -${Formatters.formatMoney(returnsCash, sym)}", color = Color(0xFFFCA5A5), style = MaterialTheme.typography.bodySmall)
            }
            if (manualOut > 0L) {
              Text("Salidas caja: ${Formatters.formatMoney(manualOut, sym)}", color = Color.White, style = MaterialTheme.typography.bodySmall)
            }
            Text("Efectivo esperado en caja: ${Formatters.formatMoney(expectedCash, sym)}", color = Color.White, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            Text(
              text = "DIFERENCIA EFECTIVO: ${if (cashDiff == 0L) "Cuadrado" else if (cashDiff > 0L) "Sobrante ${Formatters.formatMoney(cashDiff, sym)}" else "Faltante ${Formatters.formatMoney(cashDiff, sym)}"}",
              color = if (cashDiff < 0L) Color(0xFFFCA5A5) else if (cashDiff > 0L) Color(0xFFFDE68A) else nexo.profitContainer,
              fontWeight = FontWeight.Bold,
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.18f), modifier = Modifier.padding(vertical = 4.dp))
            Text("Ventas Transferencia / Transfermóvil: ${Formatters.formatMoney(salesTransfer, sym)}", color = Color(0xFFBFDBFE), style = MaterialTheme.typography.bodySmall)
            if (returnsTransfer > 0L) {
              Text("Devoluciones por transferencia: -${Formatters.formatMoney(returnsTransfer, sym)}", color = Color(0xFFFCA5A5), style = MaterialTheme.typography.bodySmall)
            }
            if (salesCard > 0L) {
              Text("Ventas Tarjeta: ${Formatters.formatMoney(salesCard, sym)}", color = Color(0xFFBFDBFE), style = MaterialTheme.typography.bodySmall)
            }
            if (expectedTransfers > 0L || transferCents > 0L || transferDiff != 0L) {
              Text(
                text = "DIF. TRANSFERENCIAS: ${if (transferDiff == 0L) "Cuadrado" else Formatters.formatMoney(transferDiff, sym, includeSign = true)}",
                color = if (transferDiff < 0L) Color(0xFFFCA5A5) else Color(0xFFBFDBFE),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
              )
            }
            Text("Entradas de mercancía: ${shiftPurchases.size} (${Formatters.formatMoney(shiftPurchases.sumOf { it.purchase.totalCents }, sym)})", color = Color.White, style = MaterialTheme.typography.bodySmall)
            if (shiftWriteOffUnits > 0.0) {
              Text(
                text = "Bajas / mermas / consumos ($valuationLabel): -${Formatters.formatQuantity(shiftWriteOffUnits)} u. (-${Formatters.formatMoney(shiftWriteOffValuedCents, sym)})",
                color = Color(0xFFFCA5A5),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
              )
            }
            Text(
              text = when {
                missingUnits > 0.0001 || excessUnits > 0.0001 ->
                  "MERCANCÍA ($valuationLabel): faltan ${Formatters.formatQuantity(missingUnits)} u. • sobran ${Formatters.formatQuantity(excessUnits)} u. • impacto ${Formatters.formatMoney(stockValueCents, sym, includeSign = true)}"
                shiftWriteOffUnits > 0.0 ->
                  "MERCANCÍA ($valuationLabel): Cuadrada (${Formatters.formatQuantity(shiftWriteOffUnits)} mermas registradas)"
                else -> "MERCANCÍA: Cuadrada"
              },
              color = if (missingUnits > 0.0001 || excessUnits > 0.0001) Color(0xFFFCA5A5) else nexo.profitContainer,
              fontWeight = FontWeight.Bold,
              style = MaterialTheme.typography.labelMedium,
            )
            if (cuadreEval.status == ShiftCuadreStatus.COMPENSATED) {
              Text(
                text = "ESTADO: CUADRE POR CONTEO FÍSICO (salida = efectivo + transf. + gastos + mermas)",
                color = nexo.profitContainer,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelSmall,
              )
            } else if (!cuadreEval.isBalanced) {
              Text(
                text = "ESTADO: DESCUADRE • Balance neto ($valuationLabel): ${Formatters.formatMoney(cuadreEval.netBalanceCents, sym, includeSign = true)}",
                color = if (cuadreEval.netBalanceCents < 0L) Color(0xFFFCA5A5) else Color(0xFFFDE68A),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelSmall,
              )
            } else {
              Text(
                text = "ESTADO: CUADRE EXACTO (salida = efectivo + gastos + mermas)",
                color = nexo.profitContainer,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelSmall,
              )
            }
          }
        }
      }

      if (shiftExpenses.isNotEmpty() || shiftWriteOffMovements.isNotEmpty() || returnsCash > 0L || returnsTransfer > 0L) {
        item(key = "shift_details_card") {
          Card(
            modifier = Modifier.fillMaxWidth().testTag("shift_expenses_writeoffs_detail_card"),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("Detalle de gastos, devoluciones y bajas del turno", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              if (shiftExpenses.isNotEmpty()) {
                Text("Gastos (${shiftExpenses.size}):", style = MaterialTheme.typography.labelMedium, color = nexo.loss, fontWeight = FontWeight.SemiBold)
                shiftExpenses.forEach { exp ->
                  Text(
                    text = "• ${exp.concept} (${exp.category} • ${exp.paymentMethod}): -${Formatters.formatMoney(exp.amountCents, sym)}",
                    style = MaterialTheme.typography.bodySmall,
                  )
                }
              }
              if (returnsCash > 0L || returnsTransfer > 0L) {
                Text(
                  text = "Devoluciones en turno: Efectivo -${Formatters.formatMoney(returnsCash, sym)} • Transf. -${Formatters.formatMoney(returnsTransfer, sym)}",
                  style = MaterialTheme.typography.bodySmall,
                  color = nexo.loss,
                )
              }
              if (shiftWriteOffMovements.isNotEmpty()) {
                Text("Bajas, mermas y consumos (${shiftWriteOffMovements.size} • $valuationLabel):", style = MaterialTheme.typography.labelMedium, color = nexo.loss, fontWeight = FontWeight.SemiBold)
                val productNameMap = remember(sortedProducts) { sortedProducts.associate { it.id to it.name } }
                shiftWriteOffMovements.forEach { mv ->
                  val pName = productNameMap[mv.productId] ?: "#${mv.productId}"
                  val unitVal = if (useSaleValuation) productMap[mv.productId]?.salePriceCents ?: mv.unitCostCents else mv.unitCostCents
                  val valuedImpact = (-mv.quantityDelta * unitVal.toDouble()).roundToLong()
                  Text(
                    text = "• $pName: -${Formatters.formatQuantity(-mv.quantityDelta)} u. (${mv.reason}) • -${Formatters.formatMoney(valuedImpact, sym)}",
                    style = MaterialTheme.typography.bodySmall,
                  )
                }
              }
            }
          }
        }
      }

      item(key = "shift_quick_actions") {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Movimientos rápidos del turno", style = MaterialTheme.typography.titleMedium)
            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
              maxItemsInEachRow = 2,
            ) {
              OutlinedButton(
                onClick = { showExpenseDialog = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).widthIn(min = 136.dp).heightIn(min = 48.dp).testTag("shift_expense_button"),
              ) { Text("Registrar gasto", fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
              OutlinedButton(
                onClick = { showAdjustDialog = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).widthIn(min = 136.dp).heightIn(min = 48.dp).testTag("shift_writeoff_dialog_button"),
              ) { Text("Baja / ajuste", fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
          }
        }
      }

      item(key = "shift_cash_transfers") {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Efectivo y transferencias", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
              value = if (useBillCounter) Formatters.centsToInputString(counted) else cashInput,
              onValueChange = { if (!useBillCounter) cashInput = it },
              enabled = !useBillCounter,
              label = { Text(if (useBillCounter) "Efectivo contado (desde billetes)" else "Efectivo contado en caja") },
              prefix = { Text(sym) },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("shift_cash_counted_input"),
            )
            OutlinedTextField(
              value = transferInput,
              onValueChange = { transferInput = it },
              label = { Text("Transferencias recibidas (verificadas)") },
              supportingText = { Text("Sistema: ${Formatters.formatMoney(expectedTransfers, sym)}") },
              prefix = { Text(sym) },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("shift_transfer_input"),
            )
            BillCounterSection(
              denominations = denoms,
              counts = counts,
              currencySymbol = sym,
              useBillCounter = useBillCounter,
              onToggleBillCounter = { useBillCounter = it },
            )
          }
        }
      }

      item(key = "shift_cuadre_banner") {
        CuadreResultBanner(
          evaluation = cuadreEval,
          currencySymbol = sym,
          valuationLabel = valuationLabel,
          missingUnits = missingUnits,
          excessUnits = excessUnits,
        )
      }

      item(key = "shift_inventory_controls") {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Conteo físico de mercancía y bajas", style = MaterialTheme.typography.titleMedium)
            InventoryCountToolbar(
              searchQuery = productSearch,
              onSearchChange = { productSearch = it },
              onSubmitExactSearch = { query ->
                val exact = sortedProducts.firstOrNull { it.code.equals(query, ignoreCase = true) }
                if (exact != null) onScanResult(exact.code)
              },
              onOpenCameraScanner = { showCameraScanner = true },
              showAllProducts = showAllProducts,
              onToggleShowAll = { showAllProducts = !showAllProducts },
              totalProductsCount = sortedProducts.size,
              diffsCount = stockDiffs.size,
              showOnlyDiscrepancies = showOnlyDiscrepancies,
              onToggleOnlyDiscrepancies = { showOnlyDiscrepancies = !showOnlyDiscrepancies },
              searchModifier = Modifier.focusRequester(focusRequester),
            )
            Text(
              text = "Toca cualquier producto para registrar una baja, merma o consumo (dueño/trabajador), o escribe directo lo que hay en existencia. La pistola lectora también abre el conteo.",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Ajustar diferencias de conteo al cerrar", style = MaterialTheme.typography.bodyMedium)
                Text(
                  text = if (stockDiffs.isEmpty()) "Sin diferencias pendientes." else "${stockDiffs.size} producto(s) se actualizarán en inventario.",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = applyInventoryAdjustments,
                onCheckedChange = { applyInventoryAdjustments = it },
                modifier = Modifier.testTag("shift_apply_adjustments_switch"),
              )
            }
          }
        }
      }

      items(filteredProducts, key = { "shift_p_${it.id}" }) { p ->
        val sysStock = shiftSystemStock(p)
        val finalText = physicalCounts[p.id] ?: Formatters.formatQuantity(sysStock)
        val real = Formatters.parseQuantity(finalText) ?: sysStock
        val d = real - sysStock
        val hasDiff = abs(d) >= 0.0001

        Card(
          shape = MaterialTheme.shapes.small,
          colors = CardDefaults.cardColors(
            containerColor = if (hasDiff) nexo.warningContainer.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface,
          ),
          border = BorderStroke(
            width = if (hasDiff) 1.5.dp else 1.dp,
            color = if (hasDiff) (if (d < 0.0) nexo.loss else nexo.mediumBlue) else nexo.cardBorder,
          ),
          modifier = Modifier
            .fillMaxWidth()
            .clickable {
              selectedCardInitialMode = 1
              selectedCardProduct = p
            }
            .testTag("shift_product_card_${p.id}"),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "${p.name} • ${p.code}",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = "${if (state.isServerMode) "Asignado" else "Sistema"}: ${Formatters.formatQuantity(sysStock)} • Dif: ${Formatters.formatQuantity(d)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (d < -0.0001) nexo.loss else if (d > 0.0001) nexo.mediumBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              TextButton(
                onClick = {
                  selectedCardInitialMode = 1
                  selectedCardProduct = p
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
              ) {
                Text("Baja / consumo", fontSize = 12.sp)
              }
            }
            OutlinedTextField(
              value = finalText,
              onValueChange = { raw ->
                physicalCounts[p.id] = raw
              },
              label = { Text("En existencia (conteo físico)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("shift_final_stock_${p.id}"),
            )
          }
        }
      }

      if (!showAllProducts && productSearch.isBlank() && sortedProducts.size > filteredProducts.size) {
        item(key = "shift_show_all_hint") {
          OutlinedButton(
            onClick = { showAllProducts = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          ) {
            Text("Mostrar todos los productos (${sortedProducts.size})")
          }
        }
      }

      item(key = "shift_notes_field") {
        OutlinedTextField(
          value = notes,
          onValueChange = { notes = it },
          label = { Text("Observaciones del cierre (opcional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      item(key = "shift_bottom_spacer") {
        Spacer(Modifier.height(8.dp))
      }
    }
  }

  if (showDiscrepancyConfirm) {
    AlertDialog(
      onDismissRequest = { showDiscrepancyConfirm = false },
      title = { Text("¿Estás seguro que deseas cerrar?") },
      text = {
        Text(
          "Hay un faltante o un sobrante en el cuadre:\n\n" +
            discrepancyLines.joinToString("\n") +
            "\n\n¿Deseas confirmar el cierre de turno de todas formas?"
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showDiscrepancyConfirm = false
            submitCloseShift()
          },
          enabled = !isBusy,
          modifier = Modifier.testTag("shift_discrepancy_confirm_button"),
        ) { Text("Sí, cerrar turno") }
      },
      dismissButton = {
        TextButton(
          onClick = {
            showDiscrepancyConfirm = false
            if (stockDiffs.isNotEmpty()) {
              showOnlyDiscrepancies = true
              showAllProducts = true
            }
            scope.launch { listState.animateScrollToItem(inventoryControlsIndex) }
          },
          modifier = Modifier.testTag("shift_discrepancy_review_button"),
        ) { Text("Revisar productos") }
      },
    )
  }

  if (showCameraScanner) {
    BarcodeScannerDialog(
      title = "Escanear producto para contar",
      onDismiss = { showCameraScanner = false },
      onCodeScanned = { code ->
        showCameraScanner = false
        onScanResult(code)
      },
    )
  }

  val scanned = scannedProduct
  if (scanned != null) {
    val scannedSys = shiftSystemStock(scanned)
    val existingTyped = physicalCounts[scanned.id] ?: Formatters.formatQuantity(scannedSys)
    var qtyInput by remember(scanned.id) { mutableStateOf(existingTyped) }
    var scanError by remember(scanned.id) { mutableStateOf<String?>(null) }
    AlertDialog(
      onDismissRequest = onClearScannedProduct,
      title = { Text("Producto leído") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("${scanned.code} • ${scanned.name}", style = MaterialTheme.typography.titleSmall)
          Text("Existencia teórica: ${Formatters.formatQuantity(scannedSys)}", style = MaterialTheme.typography.bodySmall)
          OutlinedTextField(
            value = qtyInput,
            onValueChange = { qtyInput = it; scanError = null },
            label = { Text("Cantidad física contada") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (scanError != null) {
            Text(scanError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        TextButton(onClick = {
          val qty = Formatters.parseQuantity(qtyInput)
          if (qty == null || qty < 0.0) {
            scanError = "Ingresa una cantidad válida."
          } else {
            setFinalFromValue(scanned, qty)
            onClearScannedProduct()
          }
        }) { Text("Guardar conteo") }
      },
      dismissButton = { TextButton(onClick = onClearScannedProduct) { Text("Cancelar") } },
    )
  }

  if (showExpenseDialog) {
    ShiftQuickExpenseDialog(
      currencySymbol = sym,
      isBusy = isBusy,
      onDismiss = { showExpenseDialog = false },
      onSave = { category, concept, amount, method ->
        onRecordExpense(category, concept, amount, System.currentTimeMillis(), method, "") {
          showExpenseDialog = false
        }
      },
    )
  }

  selectedCardProduct?.let { prod ->
    val prodSysStock = shiftSystemStock(prod)
    var mode by remember(prod.id, selectedCardInitialMode) { mutableStateOf(selectedCardInitialMode) }
    val existingTyped = physicalCounts[prod.id] ?: Formatters.formatQuantity(prodSysStock)
    var countInput by remember(prod.id) { mutableStateOf(existingTyped) }
    var writeOffQtyInput by remember(prod.id) { mutableStateOf("") }
    var reason by remember(prod.id) { mutableStateOf(WRITE_OFF_REASONS.first().code) }
    var writeOffNote by remember(prod.id) { mutableStateOf("") }
    var dialogError by remember(prod.id) { mutableStateOf<String?>(null) }

    AlertDialog(
      onDismissRequest = { selectedCardProduct = null },
      title = { Text(prod.name) },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = "${prod.code} • Stock en sistema: ${Formatters.formatQuantity(prodSysStock)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = mode == 0,
              onClick = { mode = 0; dialogError = null },
              label = { Text("Conteo físico") },
              modifier = Modifier.testTag("shift_product_mode_count"),
            )
            FilterChip(
              selected = mode == 1,
              onClick = { mode = 1; dialogError = null },
              label = { Text("Baja / consumo") },
              modifier = Modifier.testTag("shift_product_mode_writeoff"),
            )
          }
          if (mode == 0) {
            OutlinedTextField(
              value = countInput,
              onValueChange = { countInput = it; dialogError = null },
              label = { Text("En existencia (conteo físico)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("shift_product_modal_count_input"),
            )
          } else {
            OutlinedTextField(
              value = writeOffQtyInput,
              onValueChange = { writeOffQtyInput = it; dialogError = null },
              label = { Text("Cantidad a dar de baja") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("shift_product_modal_writeoff_qty"),
            )
            Text("Motivo:", style = MaterialTheme.typography.labelLarge)
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              WRITE_OFF_REASONS.forEach { opt ->
                FilterChip(
                  selected = reason == opt.code,
                  onClick = { reason = opt.code },
                  label = { Text(opt.label) },
                )
              }
            }
            OutlinedTextField(
              value = writeOffNote,
              onValueChange = { writeOffNote = it },
              label = { Text("Detalle / quién consume (opcional)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          if (dialogError != null) {
            Text(dialogError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (mode == 0) {
              val qty = Formatters.parseQuantity(countInput)
              if (qty == null || qty < 0.0) {
                dialogError = "Ingresa una cantidad válida."
              } else {
                setFinalFromValue(prod, qty)
                selectedCardProduct = null
              }
            } else {
              val qty = Formatters.parseQuantity(writeOffQtyInput)
              when {
                qty == null || qty <= 0.0 -> dialogError = "Ingresa una cantidad mayor a cero."
                qty > prodSysStock + 0.0001 -> dialogError = "La baja no puede superar el stock actual (${Formatters.formatQuantity(prodSysStock)})."
                else -> {
                  onRecordWriteOff(shift.id, prod.id, qty, reason, writeOffNote) {
                    physicalCounts.remove(prod.id)
                    selectedCardProduct = null
                  }
                }
              }
            }
          },
          enabled = !isBusy,
          modifier = Modifier.testTag("shift_product_modal_save"),
        ) {
          Text(if (mode == 0) "Guardar conteo" else "Registrar baja")
        }
      },
      dismissButton = {
        TextButton(onClick = { selectedCardProduct = null }) { Text("Cancelar") }
      },
    )
  }

  if (showAdjustDialog) {
    var selectedProduct by remember { mutableStateOf(sortedProducts.firstOrNull { shiftSystemStock(it) > 0.0 } ?: sortedProducts.firstOrNull()) }
    var productPickerOpen by remember { mutableStateOf(false) }
    var pickerSearch by remember { mutableStateOf("") }
    var qtyInput by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf(WRITE_OFF_REASONS.first().code) }
    var note by remember { mutableStateOf("") }
    var writeOffError by remember { mutableStateOf<String?>(null) }
    val pickerMatches = remember(sortedProducts, pickerSearch) {
      val q = pickerSearch.trim().lowercase()
      if (q.isEmpty()) sortedProducts else sortedProducts.filter {
        it.name.lowercase().contains(q) || it.code.lowercase().contains(q)
      }
    }

    AlertDialog(
      onDismissRequest = { showAdjustDialog = false },
      title = { Text("Baja, merma o consumo") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedTextField(
            value = selectedProduct?.let { "${it.name} • ${it.code} (Stock: ${Formatters.formatQuantity(shiftSystemStock(it))})" } ?: "Seleccionar producto",
            onValueChange = {},
            readOnly = true,
            label = { Text("Producto") },
            trailingIcon = {
              TextButton(onClick = { productPickerOpen = !productPickerOpen }) {
                Text(if (productPickerOpen) "Listo" else "Cambiar")
              }
            },
            modifier = Modifier
              .fillMaxWidth()
              .clickable { productPickerOpen = !productPickerOpen }
              .testTag("shift_writeoff_product_dropdown"),
          )

          if (productPickerOpen) {
            OutlinedTextField(
              value = pickerSearch,
              onValueChange = { pickerSearch = it },
              placeholder = { Text("Filtrar producto por nombre o código...") },
              leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
              trailingIcon = { ClearTextButton(value = pickerSearch, onClear = { pickerSearch = "" }) },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              items(pickerMatches, key = { "pick_wo_${it.id}" }) { prod ->
                Card(
                  onClick = {
                    selectedProduct = prod
                    productPickerOpen = false
                    pickerSearch = ""
                    writeOffError = null
                  },
                  colors = CardDefaults.cardColors(
                    containerColor = if (selectedProduct?.id == prod.id) {
                      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    } else {
                      MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                    },
                  ),
                ) {
                  Text(
                    text = "${prod.name} • ${prod.code} (${Formatters.formatQuantity(shiftSystemStock(prod))})",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                  )
                }
              }
            }
          }

          OutlinedTextField(
            value = qtyInput,
            onValueChange = { qtyInput = it; writeOffError = null },
            label = { Text("Cantidad a dar de baja") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("shift_writeoff_dialog_qty"),
          )

          Text("Motivo:", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            WRITE_OFF_REASONS.forEach { opt ->
              FilterChip(
                selected = reason == opt.code,
                onClick = { reason = opt.code },
                label = { Text(opt.label) },
              )
            }
          }

          OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            label = { Text("Observación / quién consume (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          if (writeOffError != null) {
            Text(writeOffError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        TextButton(
          onClick = {
            val p = selectedProduct
            val pSysStock = p?.let { shiftSystemStock(it) } ?: 0.0
            val qty = Formatters.parseQuantity(qtyInput)
            when {
              p == null -> writeOffError = "Selecciona un producto."
              qty == null || qty <= 0.0 -> writeOffError = "Ingresa una cantidad mayor a cero."
              qty > pSysStock + 0.0001 -> writeOffError = "La baja no puede superar el stock actual (${Formatters.formatQuantity(pSysStock)})."
              else -> {
                onRecordWriteOff(shift.id, p.id, qty, reason, note) {
                  physicalCounts.remove(p.id)
                  showAdjustDialog = false
                }
              }
            }
          },
          enabled = !isBusy,
          modifier = Modifier.testTag("shift_writeoff_dialog_save"),
        ) { Text("Guardar baja") }
      },
      dismissButton = { TextButton(onClick = { showAdjustDialog = false }) { Text("Cancelar") } },
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ServerShiftClosingScreen(
  state: NexoAppState,
  isBusy: Boolean,
  printerPaperWidthMm: Int,
  scannedProduct: ProductEntity?,
  onClearScannedProduct: () -> Unit,
  onScanResult: (String) -> Unit,
  onBack: () -> Unit,
  onCloseCurrentStoreShift: (shiftId: Long, notes: String, onDone: () -> Unit) -> Unit,
  onCloseAndAuditStoreShift: (shiftId: Long, notes: String, onLoaded: (ServerShiftAuditPreviewDto) -> Unit) -> Unit,
  onLoadShiftAuditPreview: (shiftId: Long, onLoaded: (ServerShiftAuditPreviewDto) -> Unit) -> Unit,
  onFinalizeShiftCount: (
    shiftId: Long,
    countedCashCents: Long,
    countedTransferCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String,
    onDone: (ServerFinalizeCountResponse) -> Unit,
  ) -> Unit,
  onReopenServerShift: (shiftId: Long, notes: String, onDone: () -> Unit) -> Unit,
  onPostShrinkage: (storeId: Long?, productId: Long, quantity: Double, reason: String, shiftId: Long?, onDone: () -> Unit) -> Unit,
  onRecordExpense: (
    category: ExpenseCategory,
    concept: String,
    amountCents: Long,
    dateMs: Long,
    method: PaymentMethod,
    notes: String,
    storeId: Long?,
    onDone: () -> Unit,
  ) -> Unit,
  onPrintServerShiftTicket: (
    audit: ServerShiftAuditPreviewDto,
    countedCashCents: Long,
    countedTransferCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String,
  ) -> Unit,
  onPrintClosedServerShiftTicket: (ServerStoreShiftDto) -> Unit,
  onSyncNow: () -> Unit,
  onMessage: (String) -> Unit,
) {
  val nexo = LocalNexoColors.current
  val sym = state.config?.currencySymbol ?: "CUP "
  val df = state.config?.dateFormatPattern ?: "dd/MM/yyyy"
  val valuationMethod = state.config?.inventoryValuationMethod ?: "SALE_PRICE"
  val useSaleValuation = valuationMethod != "COST_PRICE"
  val valuationLabel = if (useSaleValuation) "a p. venta" else "al costo"
  val btController = rememberBluetoothPrintController { permanentlyDenied ->
    onMessage(
      if (permanentlyDenied) {
        "Permiso de Bluetooth desactivado. Actívalo en Ajustes -> Aplicaciones para imprimir."
      } else {
        "Permiso de Bluetooth requerido para imprimir el ticket."
      }
    )
  }

  var selectedAudit by remember { mutableStateOf<ServerShiftAuditPreviewDto?>(null) }
  var completedAuditResult by remember {
    mutableStateOf<Triple<ServerShiftAuditPreviewDto, Pair<Long, Long>, Map<Long, Double>>?>(null)
  }
  var showFinalConfirm by remember { mutableStateOf(false) }
  var pendingReopenShift by remember { mutableStateOf<ServerStoreShiftDto?>(null) }
  var reopenNotes by remember { mutableStateOf("") }

  LaunchedEffect(state.canAuditClosing) {
    if (state.canAuditClosing) {
      onSyncNow()
    }
  }

  if (selectedAudit != null) {
    BackHandler {
      selectedAudit = null
    }
  }

  completedAuditResult?.let { (doneAudit, moneyPair, invSnapshot) ->
    val (doneCashCents, doneTransferCents) = moneyPair
    val previewText = remember(doneAudit, doneCashCents, doneTransferCents, invSnapshot, state.config, printerPaperWidthMm) {
      state.config?.let { cfg ->
        TicketPrinter.serverShiftAuditPreview(
          audit = doneAudit,
          countedCashCents = doneCashCents,
          countedTransferCents = doneTransferCents,
          countedMap = invSnapshot,
          notes = "",
          valuationMethod = cfg.inventoryValuationMethod,
          config = cfg,
          paperWidthMm = printerPaperWidthMm,
        )
      }.orEmpty()
    }
    AlertDialog(
      onDismissRequest = { completedAuditResult = null },
      title = { Text("Conteo finalizado: ${doneAudit.storeName}") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = previewText,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
          )
          OutlinedButton(
            onClick = {
              btController.requestOrRun {
                onPrintServerShiftTicket(doneAudit, doneCashCents, doneTransferCents, invSnapshot, "")
              }
            },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("server_shift_result_print_ticket"),
          ) {
            Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Imprimir ticket ($printerPaperWidthMm mm)")
          }
        }
      },
      confirmButton = {
        Button(onClick = { completedAuditResult = null }) { Text("Cerrar") }
      },
    )
  }

  val audit = selectedAudit
  if (audit != null) {
    var countedCashInput by remember(audit.shift.id) { mutableStateOf("") }
    var countedTransferInput by remember(audit.shift.id) { mutableStateOf("") }
    var useBillCounter by remember(audit.shift.id) { mutableStateOf(false) }
    val counts = remember(audit.shift.id) { mutableStateMapOf<Long, Int>() }
    var auditNotes by remember(audit.shift.id) { mutableStateOf("") }
    var auditSearch by remember(audit.shift.id) { mutableStateOf("") }
    var showAllAuditItems by remember(audit.shift.id) { mutableStateOf(true) }
    var showOnlyDiscrepancies by remember(audit.shift.id) { mutableStateOf(false) }
    var showCameraScanner by remember(audit.shift.id) { mutableStateOf(false) }
    var showExpenseDialog by remember(audit.shift.id) { mutableStateOf(false) }
    var showShrinkageDialog by remember(audit.shift.id) { mutableStateOf(false) }
    var shrinkagePreselectId by remember(audit.shift.id) { mutableStateOf<Long?>(null) }
    var formError by remember(audit.shift.id) { mutableStateOf<String?>(null) }

    val physicalInputs = remember(audit.shift.id) {
      mutableStateMapOf<Long, String>().apply {
        audit.inventory.forEach { line ->
          put(line.productId, Formatters.formatQuantity(line.countedQuantity ?: line.expectedQuantity))
        }
      }
    }
    LaunchedEffect(audit.inventory) {
      audit.inventory.forEach { line ->
        if (line.productId !in physicalInputs) {
          physicalInputs[line.productId] = Formatters.formatQuantity(line.countedQuantity ?: line.expectedQuantity)
        }
      }
    }

    val denoms = remember(state.cashDenominations, state.config?.currencyCode) {
      state.cashDenominations
        .filter { it.currencyCode.equals(state.config?.currencyCode, ignoreCase = true) }
        .ifEmpty { state.cashDenominations }
        .distinctBy { it.id }
    }
    val cashCents = if (useBillCounter) {
      denoms.sumOf { it.valueCents * (counts[it.id] ?: 0).toLong() }
    } else {
      Formatters.parseMoneyToCents(countedCashInput)
    }
    val transferCents = if (countedTransferInput.isBlank()) 0L else Formatters.parseMoneyToCents(countedTransferInput)
    val effectiveCashCents = cashCents ?: 0L
    val effectiveTransferCents = transferCents ?: 0L
    val cashDiff = effectiveCashCents - audit.expectedCashCents
    val transferDiff = effectiveTransferCents - audit.expectedTransferCents

    val invSummary = remember(audit.inventory, physicalInputs.toMap(), useSaleValuation) {
      var diffCount = 0
      var missingUnits = 0.0
      var excessUnits = 0.0
      var stockValueCents = 0L
      val diffIds = mutableSetOf<Long>()
      audit.inventory.forEach { line ->
        val entered = Formatters.parseQuantity(physicalInputs[line.productId].orEmpty()) ?: line.expectedQuantity
        val delta = entered - line.expectedQuantity
        if (abs(delta) >= 0.0001) {
          diffCount++
          diffIds += line.productId
          if (delta < 0.0) missingUnits += -delta else excessUnits += delta
          val unitVal = if (useSaleValuation) line.salePriceCents else line.costPriceCents
          stockValueCents += (delta * unitVal.toDouble()).roundToLong()
        }
      }
      QuadSummary(diffCount, missingUnits, excessUnits, stockValueCents, diffIds)
    }

    val cuadreEval = remember(
      cashDiff,
      transferDiff,
      invSummary.stockValueCents,
      valuationMethod,
      invSummary.excessUnits,
      invSummary.missingUnits,
    ) {
      evaluateShiftCuadre(
        cashDiffCents = cashDiff,
        transferDiffCents = transferDiff,
        stockValueCents = invSummary.stockValueCents,
        valuationMethod = valuationMethod,
        excessUnits = invSummary.excessUnits,
        missingUnits = invSummary.missingUnits,
      )
    }

    LaunchedEffect(invSummary.diffIds.isEmpty()) {
      if (invSummary.diffIds.isEmpty() && showOnlyDiscrepancies) {
        showOnlyDiscrepancies = false
      }
    }

    val filteredLines = remember(audit.inventory, auditSearch, showOnlyDiscrepancies, invSummary.diffIds) {
      val q = auditSearch.trim().lowercase()
      val base = if (showOnlyDiscrepancies && invSummary.diffIds.isNotEmpty()) {
        audit.inventory.filter { it.productId in invSummary.diffIds }
      } else {
        audit.inventory
      }
      if (q.isEmpty()) base else base.filter {
        it.name.lowercase().contains(q) || it.code.lowercase().contains(q)
      }
    }

    fun reloadAuditPreviewAndResetLine(targetProductId: Long? = null) {
      onLoadShiftAuditPreview(audit.shift.id) { refreshed ->
        selectedAudit = refreshed
        refreshed.inventory.forEach { line ->
          if (targetProductId == null || line.productId == targetProductId) {
            physicalInputs[line.productId] = Formatters.formatQuantity(line.countedQuantity ?: line.expectedQuantity)
          }
        }
      }
    }

    Scaffold(
      topBar = {
        TopAppBar(
          title = {
            Text(
              text = "Conteo: ${audit.storeName}",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          },
          navigationIcon = {
            IconButton(onClick = { selectedAudit = null }) {
              Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Volver a tiendas")
            }
          },
          actions = {
            IconButton(
              onClick = {
                val invMap = audit.inventory.associate { line ->
                  line.productId to (Formatters.parseQuantity(physicalInputs[line.productId].orEmpty()) ?: line.expectedQuantity)
                }
                btController.requestOrRun {
                  onPrintServerShiftTicket(audit, effectiveCashCents, effectiveTransferCents, invMap, auditNotes.trim())
                }
              },
              enabled = !isBusy,
              modifier = Modifier.testTag("server_shift_top_print_btn"),
            ) {
              Icon(Icons.Outlined.Print, contentDescription = "Imprimir ticket de cuadre")
            }
          },
          windowInsets = WindowInsets(0, 0, 0, 0),
        )
      },
      bottomBar = {
        Surface(tonalElevation = 4.dp, shadowElevation = 4.dp) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (formError != null) {
              Text(formError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = when {
                  cuadreEval.status == ShiftCuadreStatus.EXACT -> "Cuadre neto: Exacto"
                  cuadreEval.status == ShiftCuadreStatus.COMPENSATED -> "Cuadre: Conteo físico exacto"
                  else -> "Descuadre neto: ${Formatters.formatMoney(cuadreEval.netBalanceCents, sym, includeSign = true)}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (cuadreEval.isBalanced) nexo.profit else if (cuadreEval.netBalanceCents < 0L) nexo.loss else nexo.warning,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = if (invSummary.diffCount == 0) "Inventario sin dif." else "${invSummary.diffCount} dif. stock",
                style = MaterialTheme.typography.labelMedium,
                color = if (cuadreEval.isBalanced) nexo.profit else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Button(
              onClick = {
                val parsedCash = if (useBillCounter) effectiveCashCents else Formatters.parseMoneyToCents(countedCashInput)
                val parsedTransfer = if (countedTransferInput.isBlank()) 0L else Formatters.parseMoneyToCents(countedTransferInput)
                val invalidLine = audit.inventory.firstOrNull { line ->
                  val q = Formatters.parseQuantity(physicalInputs[line.productId].orEmpty())
                  q == null || q < 0.0
                }
                when {
                  parsedCash == null || parsedCash < 0L -> formError = "Ingresa el efectivo contado."
                  parsedTransfer == null || parsedTransfer < 0L -> formError = "Transferencia contada inválida."
                  invalidLine != null -> formError = "Cantidad física inválida en ${invalidLine.name}."
                  else -> {
                    formError = null
                    val hasDiscrepancy = !cuadreEval.isBalanced
                    if (hasDiscrepancy) {
                      showFinalConfirm = true
                    } else {
                      val invMap = audit.inventory.associate { line ->
                        line.productId to (Formatters.parseQuantity(physicalInputs[line.productId].orEmpty()) ?: line.expectedQuantity)
                      }
                      onFinalizeShiftCount(audit.shift.id, parsedCash, parsedTransfer, invMap, auditNotes.trim()) {
                        completedAuditResult = Triple(audit, parsedCash to parsedTransfer, invMap)
                        selectedAudit = null
                      }
                    }
                  }
                }
              },
              enabled = !isBusy,
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("audit_finalize_button"),
            ) {
              Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text(
                text = "Finalizar conteo y cerrar tienda",
                fontSize = 12.sp,
                lineHeight = 14.sp,
                maxLines = 2,
                textAlign = TextAlign.Center,
              )
            }
          }
        }
      },
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { innerPadding ->
      LazyColumn(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        item {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = nexo.navy),
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                text = "Resumen esperado del sistema (${audit.salesCount} ventas)",
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = "Fondo inicial: ${Formatters.formatMoney(audit.openingCashCents, sym)} • Ventas: ${Formatters.formatMoney(audit.salesTotalCents, sym)}",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFCBD5E1),
              )
              if (audit.returnsTotalCents > 0L) {
                Text(
                  text = "Devoluciones: -${Formatters.formatMoney(audit.returnsTotalCents, sym)}",
                  style = MaterialTheme.typography.bodySmall,
                  color = Color(0xFFFCA5A5),
                )
              }
              Text(
                text = "Efectivo esperado: ${Formatters.formatMoney(audit.expectedCashCents, sym)}",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = "Transferencias esperadas: ${Formatters.formatMoney(audit.expectedTransferCents, sym)} • Gastos: ${Formatters.formatMoney(audit.expensesTotalCents, sym)}",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFCBD5E1),
              )
            }
          }
        }

        item {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("Ajustes del cierre de tienda", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 2,
              ) {
                OutlinedButton(
                  onClick = { showExpenseDialog = true },
                  enabled = !isBusy,
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                  modifier = Modifier.weight(1f).widthIn(min = 120.dp).heightIn(min = 48.dp).testTag("server_shift_expense_btn"),
                ) { Text("Registrar gasto", fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                OutlinedButton(
                  onClick = {
                    shrinkagePreselectId = null
                    showShrinkageDialog = true
                  },
                  enabled = !isBusy && audit.inventory.isNotEmpty(),
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                  modifier = Modifier.weight(1f).widthIn(min = 120.dp).heightIn(min = 48.dp).testTag("server_shift_shrinkage_btn"),
                ) { Text("Merma / baja", fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
              }
            }
          }
        }

        item {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("Conteo de dinero y billetes", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              OutlinedTextField(
                value = if (useBillCounter) Formatters.centsToInputString(effectiveCashCents) else countedCashInput,
                onValueChange = { if (!useBillCounter) { countedCashInput = it; formError = null } },
                enabled = !useBillCounter,
                label = { Text(if (useBillCounter) "Efectivo contado (desde billetes)" else "Efectivo físico contado") },
                prefix = { Text(sym) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("audit_counted_cash_input"),
              )
              if (useBillCounter || cashCents != null) {
                Text(
                  text = "Diferencia efectivo: ${Formatters.formatMoney(cashDiff, sym, includeSign = true)}",
                  style = MaterialTheme.typography.labelMedium,
                  color = when {
                    cashDiff < 0L -> nexo.loss
                    cashDiff > 0L -> nexo.mediumBlue
                    else -> nexo.profit
                  },
                )
              }
              OutlinedTextField(
                value = countedTransferInput,
                onValueChange = { countedTransferInput = it; formError = null },
                label = { Text("Transferencias verificadas") },
                prefix = { Text(sym) },
                placeholder = { Text(Formatters.centsToInputString(audit.expectedTransferCents)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("audit_counted_transfer_input"),
              )
              if (transferCents != null) {
                Text(
                  text = "Diferencia transferencias: ${Formatters.formatMoney(transferDiff, sym, includeSign = true)}",
                  style = MaterialTheme.typography.labelMedium,
                  color = when {
                    transferDiff < 0L -> nexo.loss
                    transferDiff > 0L -> nexo.mediumBlue
                    else -> nexo.profit
                  },
                )
              }
              BillCounterSection(
                denominations = denoms,
                counts = counts,
                currencySymbol = sym,
                useBillCounter = useBillCounter,
                onToggleBillCounter = { useBillCounter = it; formError = null },
              )
            }
          }
        }

        item {
          CuadreResultBanner(
            evaluation = cuadreEval,
            currencySymbol = sym,
            valuationLabel = valuationLabel,
            missingUnits = invSummary.missingUnits,
            excessUnits = invSummary.excessUnits,
          )
        }

        item {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("Conteo físico de tienda", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              InventoryCountToolbar(
                searchQuery = auditSearch,
                onSearchChange = { auditSearch = it },
                onSubmitExactSearch = { q ->
                  val exact = audit.inventory.firstOrNull { it.code.equals(q, ignoreCase = true) }
                  if (exact != null) onScanResult(exact.code)
                },
                onOpenCameraScanner = { showCameraScanner = true },
                showAllProducts = showAllAuditItems,
                onToggleShowAll = null,
                totalProductsCount = audit.inventory.size,
                diffsCount = invSummary.diffCount,
                showOnlyDiscrepancies = showOnlyDiscrepancies,
                onToggleOnlyDiscrepancies = { showOnlyDiscrepancies = !showOnlyDiscrepancies },
              )
            }
          }
        }

        items(filteredLines, key = { "audit_inv_${it.productId}" }) { line ->
          val txt = physicalInputs[line.productId].orEmpty()
          val parsed = Formatters.parseQuantity(txt)
          val diff = (parsed ?: line.expectedQuantity) - line.expectedQuantity
          val hasDiff = parsed == null || abs(diff) >= 0.0001
          Card(
            shape = MaterialTheme.shapes.small,
            colors = CardDefaults.cardColors(
              containerColor = if (hasDiff) nexo.warningContainer.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface,
            ),
            border = BorderStroke(1.dp, if (diff < -0.0001) nexo.loss else if (diff > 0.0001) nexo.mediumBlue else nexo.cardBorder),
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(line.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                  Text(
                    text = "${line.code} • Esperado: ${Formatters.formatQuantity(line.expectedQuantity)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                  TextButton(
                    onClick = {
                      shrinkagePreselectId = line.productId
                      showShrinkageDialog = true
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                  ) { Text("Merma", fontSize = 11.sp, maxLines = 1) }
                  Text(
                    text = if (abs(diff) < 0.0001) "OK" else String.format(java.util.Locale.US, "%+.2f", diff),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = when {
                      diff < -0.0001 -> nexo.loss
                      diff > 0.0001 -> nexo.mediumBlue
                      else -> nexo.profit
                    },
                  )
                }
              }
              OutlinedTextField(
                value = txt,
                onValueChange = { raw ->
                  physicalInputs[line.productId] = raw
                  formError = null
                },
                label = { Text("Conteo físico observado") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("audit_inv_input_${line.productId}"),
              )
            }
          }
        }

        item {
          OutlinedTextField(
            value = auditNotes,
            onValueChange = { auditNotes = it },
            label = { Text("Observaciones del conteo (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }

    if (showCameraScanner) {
      BarcodeScannerDialog(
        title = "Escanear producto en tienda",
        onDismiss = { showCameraScanner = false },
        onCodeScanned = { code ->
          showCameraScanner = false
          val directLine = audit.inventory.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }
          if (directLine != null) {
            onScanResult(directLine.code)
          } else {
            auditSearch = code.trim()
            onScanResult(code.trim())
          }
        },
      )
    }

    val scanned = scannedProduct
    if (scanned != null) {
      val line = audit.inventory.firstOrNull {
        it.productId == scanned.id || it.code.equals(scanned.code, ignoreCase = true)
      }
      if (line != null) {
        val currentTyped = physicalInputs[line.productId] ?: Formatters.formatQuantity(line.expectedQuantity)
        var qtyInput by remember(line.productId) { mutableStateOf(currentTyped) }
        var scanError by remember(line.productId) { mutableStateOf<String?>(null) }
        AlertDialog(
          onDismissRequest = onClearScannedProduct,
          title = { Text("Producto leído") },
          text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("${line.code} • ${line.name}", style = MaterialTheme.typography.titleSmall)
              Text("Esperado en tienda: ${Formatters.formatQuantity(line.expectedQuantity)}", style = MaterialTheme.typography.bodySmall)
              OutlinedTextField(
                value = qtyInput,
                onValueChange = { qtyInput = it; scanError = null },
                label = { Text("Conteo físico observado") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
              if (scanError != null) {
                Text(scanError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
              }
            }
          },
          confirmButton = {
            TextButton(onClick = {
              val qty = Formatters.parseQuantity(qtyInput)
              if (qty == null || qty < 0.0) {
                scanError = "Ingresa una cantidad válida."
              } else {
                physicalInputs[line.productId] = Formatters.formatQuantity(qty)
                auditSearch = ""
                onClearScannedProduct()
              }
            }) { Text("Guardar conteo") }
          },
          dismissButton = { TextButton(onClick = onClearScannedProduct) { Text("Cancelar") } },
        )
      }
    }

    if (showExpenseDialog) {
      ShiftQuickExpenseDialog(
        currencySymbol = sym,
        isBusy = isBusy,
        onDismiss = { showExpenseDialog = false },
        onSave = { category, concept, amount, method ->
          onRecordExpense(category, concept, amount, System.currentTimeMillis(), method, "Gasto en cierre de tienda", audit.shift.storeId) {
            showExpenseDialog = false
            reloadAuditPreviewAndResetLine()
          }
        },
      )
    }

    if (showShrinkageDialog) {
      val candidates = remember(audit.inventory) {
        audit.inventory.map { line ->
          ShiftShrinkageCandidate(
            productId = line.productId,
            code = line.code,
            name = line.name,
            availableStock = line.expectedQuantity,
          )
        }
      }
      ShiftQuickShrinkageDialog(
        candidates = candidates,
        preselectedProductId = shrinkagePreselectId,
        isBusy = isBusy,
        onDismiss = { showShrinkageDialog = false },
        onConfirm = { productId, qty, reason ->
          onPostShrinkage(audit.shift.storeId, productId, qty, reason, audit.shift.id) {
            showShrinkageDialog = false
            reloadAuditPreviewAndResetLine(productId)
          }
        },
      )
    }

    if (showFinalConfirm) {
      AlertDialog(
        onDismissRequest = { showFinalConfirm = false },
        title = {
          Text("Confirmar cierre con diferencias")
        },
        text = {
          Text(
            "Diferencia efectivo: ${Formatters.formatMoney(cashDiff, sym, includeSign = true)}\n" +
              "Diferencia transferencias: ${Formatters.formatMoney(transferDiff, sym, includeSign = true)}\n" +
              "Productos con diferencia: ${invSummary.diffCount}\n" +
              "Balance neto ($valuationLabel): ${Formatters.formatMoney(cuadreEval.netBalanceCents, sym, includeSign = true)}\n\n" +
              "¿Deseas registrar el cierre contable de ${audit.storeName}?"
          )
        },
        confirmButton = {
          Button(
            onClick = {
              val parsedCash = if (useBillCounter) effectiveCashCents else (Formatters.parseMoneyToCents(countedCashInput) ?: 0L)
              val parsedTransfer = if (countedTransferInput.isBlank()) 0L else (Formatters.parseMoneyToCents(countedTransferInput) ?: 0L)
              val invMap = audit.inventory.associate { line ->
                line.productId to (Formatters.parseQuantity(physicalInputs[line.productId].orEmpty()) ?: line.expectedQuantity)
              }
              showFinalConfirm = false
              onFinalizeShiftCount(audit.shift.id, parsedCash, parsedTransfer, invMap, auditNotes.trim()) {
                completedAuditResult = Triple(audit, parsedCash to parsedTransfer, invMap)
                selectedAudit = null
              }
            },
            enabled = !isBusy,
          ) { Text("Confirmar") }
        },
        dismissButton = {
          TextButton(onClick = { showFinalConfirm = false }) { Text("Revisar") }
        },
      )
    }
    return
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Text(if (state.canAuditClosing) "Conteos y Cierres" else "Cerrar Turno de Tienda")
        },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Volver")
          }
        },
        actions = {
          IconButton(onClick = onSyncNow, enabled = !isBusy) {
            Icon(Icons.Outlined.Refresh, contentDescription = "Actualizar")
          }
        },
        windowInsets = WindowInsets(0, 0, 0, 0),
      )
    },
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
  ) { innerPadding ->
    if (state.canAuditClosing) {
      val shifts = remember(state.pendingClosings, state.currentCycle, state.stores, state.currentStoreShift) {
        val byId = linkedMapOf<Long, ServerStoreShiftDto>()
        state.pendingClosings?.shifts.orEmpty().forEach { byId[it.id] = it }
        state.currentCycle?.storeShifts.orEmpty().forEach { sh ->
          if (sh.id !in byId) byId[sh.id] = sh
        }
        state.currentStoreShift?.let { cur ->
          if (cur.id > 0L && cur.id !in byId) byId[cur.id] = cur
        }
        state.stores.filter { it.isActive && it.openShiftId != null && it.openShiftId > 0L }.forEach { st ->
          val sid = st.openShiftId!!
          if (sid !in byId) {
            byId[sid] = ServerStoreShiftDto(
              id = sid,
              storeId = st.id,
              storeName = st.name,
              status = st.openShiftStatus ?: "OPEN",
            )
          }
        }
        byId.values.toList()
      }
      LazyColumn(
        modifier = Modifier.fillMaxSize().padding(innerPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (shifts.isEmpty()) {
          item {
            EmptyStateCard(
              icon = Icons.Outlined.AssignmentTurnedIn,
              title = "Sin turnos pendientes de conteo",
              description = "Cuando las tiendas abran y cierren su turno aparecerán aquí para auditar.",
            )
          }
        } else {
          items(shifts, key = { "pending_shift_${it.id}" }) { sh ->
            val statusUp = sh.status.uppercase()
            val canCount = statusUp == "WAITING_COUNT"
            val isOpenShift = statusUp == "OPEN" || statusUp == "CLOSING_GRACE"
            Card(
              shape = MaterialTheme.shapes.medium,
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              border = BorderStroke(1.dp, nexo.cardBorder),
            ) {
              Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Storefront, contentDescription = null, modifier = Modifier.size(18.dp), tint = nexo.mediumBlue)
                    Spacer(Modifier.width(6.dp))
                    Text(
                      text = sh.storeName.ifBlank { "Tienda #${sh.storeId}" },
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.Bold,
                    )
                  }
                  StatusPill(
                    text = ServerUiLabels.shiftStatusSpanish(sh.status),
                    color = if (canCount) nexo.warning else if (statusUp == "COUNTED") nexo.profit else nexo.mediumBlue,
                    containerColor = if (canCount) nexo.warningContainer else if (statusUp == "COUNTED") nexo.profitContainer else MaterialTheme.colorScheme.surfaceVariant,
                  )
                }
                Text(
                  text = "${sh.salesCount} ventas • Fondo: ${Formatters.formatMoney(sh.openingCashCents, sym)} • Ventas: ${Formatters.formatMoney(sh.salesTotalCents, sym)}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (sh.openedBy.isNotBlank()) {
                  Text(
                    text = "Abrió: ${sh.openedBy} • ${Formatters.formatDateTime(sh.openedAt, df)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                if (canCount) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Button(
                      onClick = { onLoadShiftAuditPreview(sh.id) { loaded -> selectedAudit = loaded } },
                      enabled = !isBusy,
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                      modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("audit_open_store_${sh.id}"),
                    ) {
                      Text("Contar y cuadrar", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center)
                    }
                    OutlinedButton(
                      onClick = {
                        reopenNotes = ""
                        pendingReopenShift = sh
                      },
                      enabled = !isBusy,
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                      modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("audit_reopen_shift_${sh.id}"),
                    ) {
                      Text("Reabrir", fontSize = 12.sp, maxLines = 1)
                    }
                  }
                } else if (statusUp == "COUNTED") {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    OutlinedButton(
                      onClick = {
                        btController.requestOrRun {
                          onPrintClosedServerShiftTicket(sh)
                        }
                      },
                      enabled = !isBusy,
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                      modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("audit_print_counted_${sh.id}"),
                    ) {
                      Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(6.dp))
                      Text("Imprimir ticket", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center)
                    }
                    OutlinedButton(
                      onClick = {
                        reopenNotes = ""
                        pendingReopenShift = sh
                      },
                      enabled = !isBusy,
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                      modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("audit_reopen_shift_${sh.id}"),
                    ) {
                      Text("Reabrir", fontSize = 12.sp, maxLines = 1)
                    }
                  }
                } else if (isOpenShift) {
                  Text(
                    text = "Turno activo. Puedes cerrarlo ahora para pasar al conteo físico.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Button(
                      onClick = {
                        onCloseAndAuditStoreShift(sh.id, "") { loaded -> selectedAudit = loaded }
                      },
                      enabled = !isBusy,
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                      modifier = Modifier.weight(1.35f).heightIn(min = 48.dp).testTag("audit_close_and_count_${sh.id}"),
                    ) {
                      Text("Cerrar y contar", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center)
                    }
                    OutlinedButton(
                      onClick = { onCloseCurrentStoreShift(sh.id, "") {} },
                      enabled = !isBusy,
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                      modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("audit_close_only_${sh.id}"),
                    ) {
                      Text("Solo cerrar", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center)
                    }
                  }
                }
              }
            }
          }
        }
      }
      pendingReopenShift?.let { shiftToReopen ->
        AlertDialog(
          onDismissRequest = { pendingReopenShift = null },
          title = { Text("Reabrir turno #${shiftToReopen.id}") },
          text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                text = "El turno de ${shiftToReopen.storeName.ifBlank { "Tienda #${shiftToReopen.storeId}" }} volverá a estado ABIERTO para continuar o corregir ventas, inventario y conteo.",
                style = MaterialTheme.typography.bodySmall,
              )
              OutlinedTextField(
                value = reopenNotes,
                onValueChange = { reopenNotes = it },
                label = { Text("Motivo de reapertura (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("audit_reopen_notes_input"),
              )
            }
          },
          confirmButton = {
            Button(
              onClick = {
                val targetId = shiftToReopen.id
                val reason = reopenNotes.trim()
                pendingReopenShift = null
                onReopenServerShift(targetId, reason) {
                  reopenNotes = ""
                }
              },
              enabled = !isBusy,
              modifier = Modifier.testTag("audit_reopen_confirm_button"),
            ) {
              Text("Sí, reabrir")
            }
          },
          dismissButton = {
            TextButton(onClick = { pendingReopenShift = null }) {
              Text("Cancelar")
            }
          },
        )
      }
    } else {
      val currentShift = state.currentStoreShift
        ?: state.currentCycle?.storeShifts?.firstOrNull { sh ->
          sh.status.uppercase() in setOf("OPEN", "CLOSING_GRACE") &&
            (state.activeStore == null || sh.storeId == state.activeStore?.id)
        }
        ?: state.activeStore?.let { st ->
          val sid = st.openShiftId
          val stStatus = st.openShiftStatus?.uppercase()
          if (sid != null && sid > 0L && stStatus in setOf("OPEN", "CLOSING_GRACE")) {
            ServerStoreShiftDto(id = sid, storeId = st.id, storeName = st.name, status = stStatus ?: "OPEN")
          } else {
            null
          }
        }
      var sellerNotes by remember { mutableStateOf("") }
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(16.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        if (currentShift == null) {
          EmptyStateCard(
            icon = Icons.Outlined.Storefront,
            title = "Sin turno activo en la tienda",
            description = "No hay un turno abierto pendiente de cerrar.",
          )
        } else {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = currentShift.storeName.ifBlank { state.activeStore?.name ?: "Tienda" },
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
                StatusPill(
                  text = ServerUiLabels.shiftStatusSpanish(currentShift.status),
                  color = nexo.mediumBlue,
                  containerColor = MaterialTheme.colorScheme.primaryContainer,
                )
              }
              Text(
                text = "Fondo inicial: ${Formatters.formatMoney(currentShift.openingCashCents, sym)}",
                style = MaterialTheme.typography.bodyMedium,
              )
              Text(
                text = "Ventas en turno: ${currentShift.salesCount}",
                style = MaterialTheme.typography.bodyMedium,
              )
              Text(
                text = "Al cerrar el turno, las existencias permanecen en la tienda y el contador realizará el conteo físico.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          OutlinedTextField(
            value = sellerNotes,
            onValueChange = { sellerNotes = it },
            label = { Text("Observaciones (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          Button(
            onClick = {
              onCloseCurrentStoreShift(currentShift.id, sellerNotes.trim()) {
                onBack()
              }
            },
            enabled = !isBusy && (currentShift.status == "OPEN" || currentShift.status == "CLOSING_GRACE"),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("seller_close_store_shift_button"),
          ) {
            Text("Cerrar turno de tienda")
          }
        }
      }
    }
  }
}

private data class QuadSummary(
  val diffCount: Int,
  val missingUnits: Double,
  val excessUnits: Double,
  val stockValueCents: Long,
  val diffIds: Set<Long>,
)

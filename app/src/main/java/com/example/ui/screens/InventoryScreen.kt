package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.TextButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.Formatters
import com.example.core.ProductMetadataCodec
import com.example.core.ServerUiLabels
import com.example.core.TicketPrinter
import com.example.data.local.MovementType
import com.example.data.local.ProductEntity
import com.example.data.remote.ServerAssignmentDto
import com.example.ui.NexoAppState
import com.example.ui.components.AutoShrinkSingleLineText
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.ClearTextButton
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ProductThumbnail
import com.example.ui.components.StatusPill
import com.example.ui.components.rememberBluetoothPrintController
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoColors
import java.io.File

enum class InventoryFilterMode {
  ALL,
  LOW_STOCK,
  OUT_OF_STOCK,
  ARCHIVED,
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun InventoryScreen(
  state: NexoAppState,
  isBusy: Boolean,
  initialFilterMode: InventoryFilterMode = InventoryFilterMode.ALL,
  externalNewProductCode: String? = null,
  onClearExternalNewProductCode: () -> Unit = {},
  scannedProduct: ProductEntity? = null,
  onClearScannedProduct: () -> Unit = {},
  onAdjustStock: (Long, Double, String, String, () -> Unit) -> Unit = { _, _, _, _, _ -> },
  onScanResult: (String) -> Unit = {},
  onCreateTempCameraUri: () -> Pair<Uri, File>? = { null },
  onSaveProductImageUri: (Uri, (String) -> Unit) -> Unit = { _, _ -> },
  onSaveProductImageFile: (File, (String) -> Unit) -> Unit = { _, _ -> },
  onSaveProduct: (
    existingId: Long?,
    code: String,
    name: String,
    description: String,
    category: String,
    costPriceCents: Long,
    salePriceCents: Long,
    initialStock: Double,
    minStock: Double,
    imagePath: String?,
    keepExistingImageWhenNull: Boolean,
    onSaved: () -> Unit,
  ) -> Unit,
  onRecordMovement: (
    productId: Long,
    type: MovementType,
    quantity: Double,
    reason: String,
    allowNegativeAuthorized: Boolean,
    unitCostCents: Long?,
    timestamp: Long?,
    newSalePriceCents: Long?,
    onDone: () -> Unit,
  ) -> Unit,
  onVerifyAdminPassword: suspend (String) -> Boolean,
  onDecodeCropBitmapFromUri: (suspend (Uri) -> Result<Bitmap>)? = null,
  onDecodeCropBitmapFromFile: (suspend (File) -> Result<Bitmap>)? = null,
  onSaveCroppedBitmap: ((Bitmap, (String) -> Unit) -> Unit)? = null,
  onAddCategory: (String, () -> Unit) -> Unit = { _, cb -> cb() },
  onRenameCategory: (String, String, () -> Unit) -> Unit = { _, _, cb -> cb() },
  onRemoveCategory: (String, () -> Unit) -> Unit = { _, cb -> cb() },
  printerPaperWidthMm: Int = 58,
  onPrintAvailableInventoryTicket: () -> Unit = {},
  onSaveAvailableInventoryPdf: (Context, Uri) -> Unit = { _, _ -> },
  onShareAvailableInventoryPdf: () -> Unit = {},
  onPrintAvailableInventoryPdf: (Context) -> Unit = {},
  onSetProductActive: (Long, Boolean, () -> Unit) -> Unit = { _, _, cb -> cb() },
  onPostInventoryAssignment: (sellerUserId: Long, items: List<Pair<Long, Double>>, notes: String, onDone: () -> Unit) -> Unit = { _, _, _, cb -> cb() },
  onPostInventoryTransfer: (fromStoreId: Long?, toStoreId: Long, items: List<Pair<Long, Double>>, notes: String, onDone: () -> Unit) -> Unit = { _, _, _, _, cb -> cb() },
  onPostInventoryShrinkage: (storeId: Long?, productId: Long, quantity: Double, reason: String, onDone: () -> Unit) -> Unit = { _, _, _, _, cb -> cb() },
  lastCompletedTransfer: ServerAssignmentDto? = null,
  onDismissTransferReceipt: () -> Unit = {},
  onPrintTransferTicket: (ServerAssignmentDto) -> Unit = {},
  onSaveTransferPdf: (Context, Uri, ServerAssignmentDto) -> Unit = { _, _, _ -> },
  onShareTransferPdf: (ServerAssignmentDto) -> Unit = {},
  onPrintTransferPdf: (Context, ServerAssignmentDto) -> Unit = { _, _ -> },
  scannedTransferCode: String? = null,
  onClearScannedTransferCode: () -> Unit = {},
  onTransferDialogVisibilityChanged: (Boolean) -> Unit = {},
  onMessage: (String) -> Unit = {},
) {
  val nexo = LocalNexoColors.current
  val sym = state.config?.currencySymbol ?: "CUP "
  val df = state.config?.dateFormatPattern ?: "dd/MM/yyyy"
  val canWrite = if (state.isServerMode) state.canManageCatalog else true
  val context = LocalContext.current
  val saveAvailablePdfLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/pdf"),
  ) { uri ->
    if (uri != null) onSaveAvailableInventoryPdf(context, uri)
  }
  val btController = rememberBluetoothPrintController { permanentlyDenied ->
    onMessage(
      if (permanentlyDenied) {
        "Permiso de Bluetooth desactivado. Actívalo en Ajustes -> Aplicaciones para imprimir."
      } else {
        "Permiso de Bluetooth requerido para imprimir el ticket."
      },
    )
  }

  var selectedTab by remember { mutableIntStateOf(0) }
  var searchQuery by remember { mutableStateOf("") }
  val searchFocusRequester = remember { FocusRequester() }
  var selectedCategory by remember { mutableStateOf("Todas") }
  var filterMode by remember { mutableStateOf(initialFilterMode) }
  LaunchedEffect(initialFilterMode) {
    filterMode = initialFilterMode
  }

  var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
  var showCreateDialog by remember { mutableStateOf(false) }
  var prefillCodeForNew by remember { mutableStateOf("") }
  var movementTargetProduct by remember { mutableStateOf<ProductEntity?>(null) }
  var adjustTargetProduct by remember { mutableStateOf<ProductEntity?>(null) }
  var menuProduct by remember { mutableStateOf<ProductEntity?>(null) }
  var showSearchScanner by remember { mutableStateOf(false) }
  var showCategoriesDialog by remember { mutableStateOf(false) }
  var showAvailableExportDialog by remember { mutableStateOf(false) }
  var hideScannedDialog by remember { mutableStateOf(false) }
  val activeStores = remember(state.stores) { state.stores.filter { it.isActive } }
  var selectedPoolStoreId by remember(state.isServerMode, state.canReadWarehouse, state.activeStore?.id) {
    mutableStateOf(
      if (state.isServerMode && !state.canReadWarehouse) state.activeStore?.id else null
    )
  }
  var selectedReceiptTransfer by remember { mutableStateOf<ServerAssignmentDto?>(null) }
  var showTransferDialog by remember { mutableStateOf(false) }
  LaunchedEffect(showTransferDialog) {
    onTransferDialogVisibilityChanged(showTransferDialog)
  }
  androidx.compose.runtime.DisposableEffect(Unit) {
    onDispose { onTransferDialogVisibilityChanged(false) }
  }
  var showShrinkageDialog by remember { mutableStateOf(false) }
  var preselectedShrinkageProduct by remember { mutableStateOf<ProductEntity?>(null) }

  fun displayedStockFor(p: ProductEntity): Double = if (state.isServerMode) {
    val sid = selectedPoolStoreId
    if (sid == null) {
      state.warehouseStockByProductId[p.id] ?: p.stock
    } else {
      state.storeInventoryByStoreId[sid]?.get(p.id) ?: 0.0
    }
  } else {
    p.stock
  }

  val (availableStockCount, outOfStockCount, lowStockCount) = remember(
    state.products,
    state.isServerMode,
    selectedPoolStoreId,
    state.warehouseStockByProductId,
    state.storeInventoryByStoreId,
  ) {
    var avail = 0
    var out = 0
    var low = 0
    for (p in state.products) {
      val st = displayedStockFor(p)
      if (p.isActive && st > 0.0) avail++
      if (st <= 0.0) out++
      if (st <= p.minStock) low++
    }
    Triple(avail, out, low)
  }
  LaunchedEffect(scannedProduct) {
    if (scannedProduct != null) hideScannedDialog = false
  }

  LaunchedEffect(externalNewProductCode) {
    if (!externalNewProductCode.isNullOrBlank()) {
      selectedTab = 0
      editingProduct = null
      prefillCodeForNew = externalNewProductCode
      showCreateDialog = true
      onClearExternalNewProductCode()
    }
  }

  val serverCategoryNames = remember(state.serverCategories) {
    state.serverCategories.map { it.name.trim() }.filter { it.isNotEmpty() }
  }

  val mergedCategoryNames = remember(state.savedCategories, serverCategoryNames, state.products) {
    (state.savedCategories + serverCategoryNames + state.products.map { it.category })
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .distinctBy { it.lowercase() }
      .sortedWith(
        compareBy<String> { !it.equals("General", ignoreCase = true) }
          .thenBy { it.lowercase() }
      )
  }

  val categories = remember(mergedCategoryNames, state.products) {
    val nonGeneral = mergedCategoryNames.filterNot { it.equals("General", ignoreCase = true) }
    val hasGeneralProducts = state.products.any { it.category.equals("General", ignoreCase = true) }
    val visible = when {
      nonGeneral.isEmpty() -> emptyList()
      hasGeneralProducts -> mergedCategoryNames
      else -> nonGeneral
    }
    listOf("Todas") + visible
  }
  LaunchedEffect(categories) {
    if (selectedCategory !in categories) {
      selectedCategory = "Todas"
    }
  }

  val filteredProducts = remember(
    state.products,
    state.archivedProducts,
    searchQuery,
    selectedCategory,
    filterMode,
    state.isServerMode,
    selectedPoolStoreId,
    state.warehouseStockByProductId,
    state.storeInventoryByStoreId,
  ) {
    val q = searchQuery.trim().lowercase()
    val source = if (filterMode == InventoryFilterMode.ARCHIVED) state.archivedProducts else state.products
    source.filter { p ->
      val st = displayedStockFor(p)
      val matchQuery = q.isEmpty() ||
        p.name.lowercase().contains(q) ||
        p.code.lowercase().contains(q) ||
        p.category.lowercase().contains(q)
      val matchCat = selectedCategory == "Todas" || p.category.equals(selectedCategory, ignoreCase = true)
      val matchMode = when (filterMode) {
        InventoryFilterMode.ALL, InventoryFilterMode.ARCHIVED -> true
        InventoryFilterMode.LOW_STOCK -> st <= p.minStock
        InventoryFilterMode.OUT_OF_STOCK -> st <= 0.0
      }
      matchQuery && matchCat && matchMode
    }.sortedBy { it.name.lowercase() }
  }

  val totalCostValue = remember(
    state.products,
    state.isServerMode,
    selectedPoolStoreId,
    state.warehouseStockByProductId,
    state.storeInventoryByStoreId,
  ) {
    state.products.sumOf { (displayedStockFor(it).coerceAtLeast(0.0) * it.costPriceCents.toDouble()).toLong() }
  }
  val totalSaleValue = remember(
    state.products,
    state.isServerMode,
    selectedPoolStoreId,
    state.warehouseStockByProductId,
    state.storeInventoryByStoreId,
  ) {
    state.products.sumOf { (displayedStockFor(it).coerceAtLeast(0.0) * it.salePriceCents.toDouble()).toLong() }
  }

  Scaffold(
    floatingActionButton = {
      if (selectedTab == 0 && (canWrite || (state.config != null && availableStockCount > 0))) {
        Column(
          horizontalAlignment = Alignment.End,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (state.config != null && availableStockCount > 0) {
            SmallFloatingActionButton(
              onClick = { showAvailableExportDialog = true },
              containerColor = MaterialTheme.colorScheme.secondaryContainer,
              contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("inventory_export_available_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Print,
                contentDescription = "Exportar o imprimir disponible ($availableStockCount)",
              )
            }
          }
          if (canWrite) {
            FloatingActionButton(
              onClick = {
                editingProduct = null
                prefillCodeForNew = ""
                showCreateDialog = true
              },
              containerColor = MaterialTheme.colorScheme.primary,
              modifier = Modifier.testTag("add_product_fab"),
            ) {
              Icon(Icons.Outlined.Add, contentDescription = "Nuevo producto")
            }
          }
        }
      }
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      TabRow(selectedTabIndex = selectedTab) {
        Tab(
          selected = selectedTab == 0,
          onClick = { selectedTab = 0 },
          text = { Text("Productos (${state.products.size})") },
          modifier = Modifier.testTag("inventory_tab_products"),
        )
        Tab(
          selected = selectedTab == 1,
          onClick = { selectedTab = 1 },
          text = {
            Text(
              if (state.isServerMode) "Asignaciones (${state.serverAssignments.size})"
              else "Movimientos (${state.movements.size})"
            )
          },
          modifier = Modifier.testTag("inventory_tab_movements"),
        )
      }

      if (selectedTab == 0) {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 128.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          item {
            Card(
              shape = RoundedCornerShape(10.dp),
              colors = CardDefaults.cardColors(containerColor = nexo.navy),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Valor Costo",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = Color(0xFFCBD5E1),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  AutoShrinkSingleLineText(
                    text = Formatters.formatMoney(totalCostValue, sym),
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    minFontSize = 10.sp,
                  )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                  Text(
                    text = "Valor Venta",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = Color(0xFFCBD5E1),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  AutoShrinkSingleLineText(
                    text = Formatters.formatMoney(totalSaleValue, sym),
                    style = MaterialTheme.typography.titleSmall,
                    color = nexo.profitContainer,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                    minFontSize = 10.sp,
                  )
                }
              }
            }
          }

          item {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.surface,
              border = BorderStroke(1.dp, nexo.cardBorder),
              modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Search,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(18.dp),
                )
                Box(
                  modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                  contentAlignment = Alignment.CenterStart,
                ) {
                  if (searchQuery.isEmpty()) {
                    Text(
                      text = "Buscar código, nombre o categoría...",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(
                      color = MaterialTheme.colorScheme.onSurface,
                      fontSize = 13.sp,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                      .fillMaxWidth()
                      .focusRequester(searchFocusRequester)
                      .testTag("product_search_input"),
                  )
                }
                ClearTextButton(value = searchQuery, onClear = { searchQuery = "" })
                IconButton(
                  onClick = { showSearchScanner = true },
                  modifier = Modifier.size(40.dp).minimumInteractiveComponentSize().testTag("inventory_scan_search_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.QrCodeScanner,
                    contentDescription = "Escanear código",
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }

          item {
            val categoryCounts = remember(state.products) {
              state.products.groupingBy { it.category.trim().ifEmpty { "General" }.lowercase() }.eachCount()
            }
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (canWrite) {
                FilterChip(
                  selected = false,
                  onClick = { showCategoriesDialog = true },
                  leadingIcon = {
                    Icon(
                      Icons.Outlined.Category,
                      contentDescription = "Gestionar categorías",
                      modifier = Modifier.size(14.dp),
                    )
                  },
                  label = { Text("Categorías", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                  modifier = Modifier.heightIn(min = 32.dp).testTag("inventory_manage_categories_button"),
                )
              }
              categories.forEach { cat ->
                val count = if (cat == "Todas") state.products.size else (categoryCounts[cat.lowercase()] ?: 0)
                FilterChip(
                  selected = selectedCategory == cat && filterMode == InventoryFilterMode.ALL,
                  onClick = {
                    selectedCategory = cat
                    if (filterMode == InventoryFilterMode.ARCHIVED) filterMode = InventoryFilterMode.ALL
                  },
                  label = { Text("$cat ($count)", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                  modifier = Modifier.heightIn(min = 32.dp).testTag("inventory_category_chip_$cat"),
                )
              }
              FilterChip(
                selected = filterMode == InventoryFilterMode.OUT_OF_STOCK,
                onClick = {
                  filterMode = if (filterMode == InventoryFilterMode.OUT_OF_STOCK) {
                    InventoryFilterMode.ALL
                  } else {
                    InventoryFilterMode.OUT_OF_STOCK
                  }
                },
                label = { Text("Agotados ($outOfStockCount)", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                modifier = Modifier.heightIn(min = 32.dp).testTag("inventory_filter_out_of_stock"),
              )
              FilterChip(
                selected = filterMode == InventoryFilterMode.LOW_STOCK,
                onClick = {
                  filterMode = if (filterMode == InventoryFilterMode.LOW_STOCK) {
                    InventoryFilterMode.ALL
                  } else {
                    InventoryFilterMode.LOW_STOCK
                  }
                },
                label = { Text("Bajo ($lowStockCount)", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                modifier = Modifier.heightIn(min = 32.dp).testTag("inventory_filter_low_stock"),
              )
              if (state.archivedProducts.isNotEmpty() || filterMode == InventoryFilterMode.ARCHIVED) {
                FilterChip(
                  selected = filterMode == InventoryFilterMode.ARCHIVED,
                  onClick = {
                    filterMode = if (filterMode == InventoryFilterMode.ARCHIVED) {
                      InventoryFilterMode.ALL
                    } else {
                      InventoryFilterMode.ARCHIVED
                    }
                  },
                  leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(14.dp)) },
                  label = { Text("Archivados (${state.archivedProducts.size})", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                  modifier = Modifier.heightIn(min = 32.dp).testTag("inventory_filter_archived"),
                )
              }
            }
          }

          if (state.isServerMode) {
            item {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(
                  modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  if (state.canReadWarehouse || state.canManageCatalog) {
                    FilterChip(
                      selected = selectedPoolStoreId == null,
                      onClick = { selectedPoolStoreId = null },
                      label = { Text("Almacén", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                      modifier = Modifier.heightIn(min = 32.dp).testTag("inventory_pool_warehouse"),
                    )
                  }
                  activeStores.forEach { store ->
                    FilterChip(
                      selected = selectedPoolStoreId == store.id,
                      onClick = { selectedPoolStoreId = store.id },
                      leadingIcon = {
                        Icon(Icons.Outlined.Storefront, contentDescription = null, modifier = Modifier.size(14.dp))
                      },
                      label = { Text(store.name, fontSize = 11.sp, maxLines = 1, softWrap = false) },
                      modifier = Modifier.heightIn(min = 32.dp).testTag("inventory_pool_store_${store.id}"),
                    )
                  }
                }
                if (state.canAssignInventory) {
                  Button(
                    onClick = { showTransferDialog = true },
                    enabled = !isBusy && state.products.isNotEmpty() && activeStores.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 36.dp).minimumInteractiveComponentSize().testTag("inventory_transfer_btn"),
                  ) {
                    Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Transferir", fontSize = 11.sp, maxLines = 1, softWrap = false)
                  }
                }
              }
            }
          }

          if (filteredProducts.isEmpty()) {
            item {
              EmptyStateCard(
                icon = Icons.Outlined.Inventory2,
                title = "Sin productos que mostrar",
                description = if (filterMode == InventoryFilterMode.ARCHIVED) {
                  "No tienes productos archivados."
                } else {
                  "Toca el botón + para registrar productos en el catálogo."
                },
              )
            }
          } else {
            items(filteredProducts, key = { it.id }) { product ->
              val currentStock = displayedStockFor(product)
              val isOutOfStock = currentStock <= 0.0
              val isLow = currentStock <= product.minStock
              val isNegative = currentStock < 0.0
              Card(
                modifier = Modifier.fillMaxWidth().combinedClickable(
                  onClick = {},
                  onLongClick = { if (canWrite || state.canWriteWarehouse || state.canAssignInventory || state.canRecordShrinkage) menuProduct = product },
                ),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                  1.dp,
                  if (isNegative || isOutOfStock) nexo.loss else if (isLow) nexo.warning else nexo.cardBorder,
                ),
              ) {
                Column(modifier = Modifier.padding(14.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    ProductThumbnail(
                      imagePath = product.imagePath,
                      contentDescription = "Foto de ${product.name}",
                      size = 52.dp,
                      serverBaseUrl = state.serverBaseUrl,
                      authToken = state.authToken,
                      cacheKeyHint = product.updatedAt,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      val (unitLabel, cleanNotes) = ProductMetadataCodec.extractUnitAndDescription(product.description)
                      Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                          text = product.code,
                          style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                          color = nexo.mediumBlue,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                          text = "${product.category} • $unitLabel",
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                      Text(
                        text = product.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      if (cleanNotes.isNotBlank()) {
                        Text(
                          text = cleanNotes,
                          style = MaterialTheme.typography.bodySmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                      }
                    }

                    Spacer(Modifier.width(6.dp))
                    StatusPill(
                      text = when {
                        isOutOfStock -> "Agotado (${Formatters.formatQuantity(currentStock)})"
                        else -> "Stock: ${Formatters.formatQuantity(currentStock)}"
                      },
                      color = when {
                        isNegative || isOutOfStock -> nexo.loss
                        isLow -> nexo.warning
                        else -> nexo.profit
                      },
                      containerColor = when {
                        isNegative || isOutOfStock -> nexo.lossContainer
                        isLow -> nexo.warningContainer
                        else -> nexo.profitContainer
                      },
                    )
                  }

                  Spacer(Modifier.height(10.dp))
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = if (state.canReadAllReports || state.canManageCatalog || !state.isServerMode) {
                          "Costo: ${Formatters.formatMoney(product.costPriceCents, sym)}  •  Venta: ${Formatters.formatMoney(product.salePriceCents, sym)}"
                        } else {
                          "Precio venta: ${Formatters.formatMoney(product.salePriceCents, sym)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                      )
                      if (state.isServerMode) {
                        val whQty = state.warehouseStockByProductId[product.id] ?: product.stock
                        val selectedStoreName = activeStores.firstOrNull { it.id == selectedPoolStoreId }?.name
                        val storesTotal = activeStores.sumOf { state.storeInventoryByStoreId[it.id]?.get(product.id) ?: 0.0 }
                        Text(
                          text = if (selectedStoreName != null) {
                            "Almacén: ${Formatters.formatQuantity(whQty)}  •  $selectedStoreName: ${Formatters.formatQuantity(currentStock)}"
                          } else {
                            "Almacén: ${Formatters.formatQuantity(whQty)}  •  En tiendas: ${Formatters.formatQuantity(storesTotal)}"
                          },
                          style = MaterialTheme.typography.labelSmall,
                          color = nexo.mediumBlue,
                        )
                      }
                      Text(
                        text = "Mínimo: ${Formatters.formatQuantity(product.minStock)}" +
                          when {
                            !product.isActive -> "  •  Archivado"
                            isOutOfStock -> "  •  Sin stock disponible"
                            else -> ""
                          },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (!product.isActive || isOutOfStock) nexo.loss else MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    if (product.isActive && canWrite) {
                      Spacer(Modifier.width(4.dp))
                      IconButton(
                        onClick = {
                          if (state.isServerMode) {
                            showCreateDialog = false
                            prefillCodeForNew = ""
                            editingProduct = product
                          } else {
                            menuProduct = product
                          }
                        },
                        modifier = Modifier.size(48.dp).testTag("edit_product_${product.id}"),
                      ) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Editar ${product.name}", tint = nexo.mediumBlue)
                      }
                    }
                    if (!product.isActive && canWrite) {
                      Spacer(Modifier.width(8.dp))
                      TextButton(
                        onClick = { onSetProductActive(product.id, true) {} },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("reactivate_product_${product.id}"),
                      ) {
                        Icon(Icons.Outlined.Unarchive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reactivar")
                      }
                    }
                  }
                }
              }
            }
          }
          item { Spacer(Modifier.height(72.dp)) }
        }
      } else if (state.isServerMode) {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (state.canAssignInventory) {
            item {
              Button(
                onClick = { showTransferDialog = true },
                enabled = !isBusy && state.products.isNotEmpty() && activeStores.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("inventory_assignments_new_transfer_btn"),
              ) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                  text = "Nueva transferencia de mercancía",
                  fontSize = 12.sp,
                  lineHeight = 14.sp,
                  maxLines = 2,
                  textAlign = TextAlign.Center,
                )
              }
            }
          }
          if (state.serverAssignments.isEmpty()) {
            item {
              EmptyStateCard(
                icon = Icons.Outlined.SwapVert,
                title = "Sin transferencias registradas",
                description = "Aquí aparecen las transferencias desde Almacén general o entre tiendas.",
              )
            }
          } else {
            items(state.serverAssignments, key = { it.id }) { a ->
              val totalQty = a.items.sumOf { it.quantity }
              Card(
                onClick = { selectedReceiptTransfer = a },
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, nexo.cardBorder),
              ) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  val fromLabel = a.fromStoreId?.let { fid ->
                    state.stores.firstOrNull { it.id == fid }?.name ?: "Tienda #$fid"
                  } ?: "Almacén general"
                  val toLabel = a.toStoreId?.let { tid ->
                    state.stores.firstOrNull { it.id == tid }?.name ?: "Tienda #$tid"
                  } ?: (a.sellerUsername ?: "Tienda")
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                      text = "$fromLabel -> $toLabel",
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                      text = ServerUiLabels.assignmentStatusSpanish(a.status),
                      color = nexo.profit,
                      containerColor = nexo.profitContainer,
                    )
                  }
                  Text(
                    text = "${a.items.size} prod. • ${Formatters.formatQuantity(totalQty)} u." +
                      if (!a.assignedByName.isNullOrBlank()) " • Por ${a.assignedByName}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  if (a.notes.isNotBlank()) {
                    Text(a.notes, style = MaterialTheme.typography.labelSmall)
                  }
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = Formatters.formatDateTime(a.createdAt, df),
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                      onClick = { selectedReceiptTransfer = a },
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                      modifier = Modifier.heightIn(min = 36.dp).testTag("assignment_ticket_btn_${a.id}"),
                    ) {
                      Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Ticket", style = MaterialTheme.typography.labelMedium)
                    }
                  }
                }
              }
            }
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (state.movements.isEmpty()) {
            item {
              EmptyStateCard(
                icon = Icons.Outlined.SwapVert,
                title = "Sin movimientos registrados",
                description = "Cada venta, compra, entrada, pérdida o ajuste queda registrado aquí.",
              )
            }
          } else {
            items(state.movements, key = { it.id }) { mv ->
              val positive = mv.quantityDelta >= 0.0
              Card(
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, nexo.cardBorder),
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "${mv.productNameSnapshot} (${mv.productCodeSnapshot})",
                      style = MaterialTheme.typography.titleSmall,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "${mv.type.label} • ${mv.reason}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                      text = "${Formatters.formatDateTime(mv.timestamp, df)} • Stock: ${Formatters.formatQuantity(mv.previousStock)} -> ${Formatters.formatQuantity(mv.newStock)}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Spacer(Modifier.width(8.dp))
                  Text(
                    text = "${if (positive) "+" else ""}${Formatters.formatQuantity(mv.quantityDelta)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (positive) nexo.profit else nexo.loss,
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  if (showSearchScanner) {
    BarcodeScannerDialog(
      title = "Buscar Producto por Código",
      onDismiss = { showSearchScanner = false },
      onCodeScanned = { scanned ->
        showSearchScanner = false
        onScanResult(scanned)
      },
    )
  }

  if (showCreateDialog || editingProduct != null) {
    key(editingProduct?.id ?: -1L) {
    ProductFormDialog(
      existing = editingProduct,
      prefillCode = prefillCodeForNew,
      existingProducts = state.products,
      currencySymbol = sym,
      isBusy = isBusy,
      activeProductsCount = state.products.size,
      serverBaseUrl = state.serverBaseUrl,
      authToken = state.authToken,
      canRecordShrinkage = state.isServerMode && state.canRecordShrinkage && editingProduct != null,
      onRequestShrinkage = editingProduct?.let { prod ->
        {
          editingProduct = null
          preselectedShrinkageProduct = prod
          showShrinkageDialog = true
        }
      },
      onCreateTempCameraUri = onCreateTempCameraUri,
      onSaveProductImageUri = onSaveProductImageUri,
      onSaveProductImageFile = onSaveProductImageFile,
      availableCategories = mergedCategoryNames,
      onCreateCategory = onAddCategory,
      onDecodeCropBitmapFromUri = onDecodeCropBitmapFromUri,
      onDecodeCropBitmapFromFile = onDecodeCropBitmapFromFile,
      onSaveCroppedBitmap = onSaveCroppedBitmap,
      onDismiss = {
        showCreateDialog = false
        editingProduct = null
        prefillCodeForNew = ""
      },
      onSave = { code, name, desc, cat, costCents, saleCents, stock, minStock, imagePath, keepExisting ->
        onSaveProduct(
          editingProduct?.id,
          code,
          name,
          desc,
          cat,
          costCents,
          saleCents,
          stock,
          minStock,
          imagePath,
          keepExisting,
        ) {
          showCreateDialog = false
          editingProduct = null
          prefillCodeForNew = ""
        }
      },
    )
    }
  }

  if (showCategoriesDialog) {
    ManageCategoriesDialog(
      categories = (state.savedCategories + serverCategoryNames).distinctBy { it.lowercase() },
      products = state.products,
      isBusy = isBusy,
      onAddCategory = onAddCategory,
      onRenameCategory = { oldName, newName, done ->
        onRenameCategory(oldName, newName) {
          if (selectedCategory.equals(oldName, ignoreCase = true)) {
            selectedCategory = newName
          }
          done()
        }
      },
      onRemoveCategory = { catName, done ->
        onRemoveCategory(catName) {
          if (selectedCategory.equals(catName, ignoreCase = true)) {
            selectedCategory = "Todas"
          }
          done()
        }
      },
      onDismiss = { showCategoriesDialog = false },
    )
  }

  movementTargetProduct?.let { target ->
    InventoryMovementDialog(
      product = target,
      currencySymbol = sym,
      isBusy = isBusy,
      onDismiss = { movementTargetProduct = null },
      onConfirm = { type, qty, reason, allowNeg, cost, dateMs, newSalePriceCents ->
        onRecordMovement(target.id, type, qty, reason, allowNeg, cost, dateMs, newSalePriceCents) {
          movementTargetProduct = null
        }
      },
      onVerifyAdminPassword = onVerifyAdminPassword,
    )
  }

  scannedProduct?.takeIf { !hideScannedDialog }?.let { product ->
    AlertDialog(
      onDismissRequest = onClearScannedProduct,
      title = { Text("Producto leído") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("${product.code} • ${product.name}", style = MaterialTheme.typography.titleSmall)
          Text("Existencias: ${Formatters.formatQuantity(product.stock)}", style = MaterialTheme.typography.bodySmall)
          Text("Costo: ${Formatters.formatMoney(product.costPriceCents, sym)} • Venta: ${Formatters.formatMoney(product.salePriceCents, sym)}", style = MaterialTheme.typography.bodySmall)
        }
      },
      confirmButton = {
        Button(onClick = {
          hideScannedDialog = true
          editingProduct = product
          onClearScannedProduct()
        }) { Text("Editar producto") }
      },
      dismissButton = {
        TextButton(onClick = {
          hideScannedDialog = true
          movementTargetProduct = product
          onClearScannedProduct()
        }) { Text("Ajustar existencias") }
      },
    )
  }

  adjustTargetProduct?.let { target ->
    var newQtyInput by remember(target.id) { mutableStateOf(Formatters.formatQuantity(target.stock)) }
    var selectedReason by remember(target.id) { mutableStateOf("MERMA") }
    var reasonNote by remember(target.id) { mutableStateOf("") }
    val reasons = listOf(
      "MERMA" to "Merma",
      "DETERIORO" to "Deterioro",
      "RETIRO_DUENO" to "Retiro del dueño",
      "ERROR_CONTEO" to "Error de conteo",
      "OTRO" to "Otro",
    )
    AlertDialog(
      onDismissRequest = { adjustTargetProduct = null },
      title = { Text("Ajustar existencias: ${target.name}") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text("Existencia actual: ${Formatters.formatQuantity(target.stock)}", style = MaterialTheme.typography.bodySmall)
          OutlinedTextField(
            value = newQtyInput,
            onValueChange = { newQtyInput = it },
            label = { Text("Nueva existencia real") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            reasons.forEach { (value, label) ->
              FilterChip(
                selected = selectedReason == value,
                onClick = { selectedReason = value },
                label = { Text(label, maxLines = 1) },
              )
            }
          }
          OutlinedTextField(
            value = reasonNote,
            onValueChange = { reasonNote = it },
            label = { Text("Observación (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        TextButton(onClick = {
          val qty = Formatters.parseQuantity(newQtyInput)
          if (qty != null && qty >= 0.0) {
            val label = reasons.first { it.first == selectedReason }.second
            onAdjustStock(target.id, qty, label, reasonNote) { adjustTargetProduct = null }
          }
        }) { Text("Guardar ajuste") }
      },
      dismissButton = { TextButton(onClick = { adjustTargetProduct = null }) { Text("Cancelar") } },
    )
  }

  if (menuProduct != null) {
    val p = menuProduct!!
    AlertDialog(
      onDismissRequest = { menuProduct = null },
      title = { Text(p.name) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Elige una acción:")
          if (p.isActive) {
            if (canWrite) {
              Button(onClick = {
                showCreateDialog = false
                prefillCodeForNew = ""
                editingProduct = p
                menuProduct = null
              }, modifier = Modifier.fillMaxWidth()) { Text("Editar producto") }
            }
            if (!state.isServerMode) {
              Button(onClick = {
                movementTargetProduct = p
                menuProduct = null
              }, modifier = Modifier.fillMaxWidth()) { Text("Movimientos", fontSize = 12.sp) }
              Button(onClick = {
                adjustTargetProduct = p
                menuProduct = null
              }, modifier = Modifier.fillMaxWidth()) { Text("Ajustar") }
              HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
              OutlinedButton(
                onClick = {
                  onSetProductActive(p.id, false) { menuProduct = null }
                },
                enabled = !isBusy && p.stock <= 0.0001,
                modifier = Modifier.fillMaxWidth().testTag("archive_product_menu_button"),
              ) {
                Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Archivar (liberar cupo)")
              }
              if (p.stock > 0.0001) {
                Text(
                  text = "Solo puedes archivar productos con stock en 0.",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          } else {
            Button(
              onClick = {
                onSetProductActive(p.id, true) { menuProduct = null }
              },
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth().testTag("reactivate_product_menu_button"),
            ) {
              Icon(Icons.Outlined.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Reactivar en catálogo activo")
            }
          }
        }
      },
      confirmButton = {},
      dismissButton = {
        TextButton(onClick = { menuProduct = null }) { Text("Cerrar") }
      },
    )
  }

  if (showAvailableExportDialog && state.config != null) {
    val cfg = state.config
    val preview = remember(state.products, cfg, printerPaperWidthMm) {
      TicketPrinter.inventoryStockPreview(state.products, cfg, printerPaperWidthMm)
    }
    val criterionLabel = if (cfg.inventoryValuationMethod == "COST_PRICE") "al costo" else "a precio de venta"
    AlertDialog(
      onDismissRequest = { showAvailableExportDialog = false },
      title = { Text("Inventario disponible ($availableStockCount)") },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp)
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "Solo incluye productos activos con stock > 0, ordenados alfabéticamente y valorados $criterionLabel.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            border = BorderStroke(1.dp, nexo.cardBorder),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = preview,
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
              modifier = Modifier.padding(10.dp),
            )
          }
          HorizontalDivider()
          Button(
            onClick = {
              showAvailableExportDialog = false
              btController.requestOrRun {
                onPrintAvailableInventoryTicket()
              }
            },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("inventory_export_print_ticket_button"),
          ) {
            Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Imprimir ticket ($printerPaperWidthMm mm)")
          }
          OutlinedButton(
            onClick = { saveAvailablePdfLauncher.launch("Nexo_Inventario_Disponible.pdf") },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("inventory_export_save_pdf_button"),
          ) {
            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Guardar PDF")
          }
          OutlinedButton(
            onClick = { onShareAvailableInventoryPdf() },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("inventory_export_share_pdf_button"),
          ) {
            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Compartir PDF")
          }
          OutlinedButton(
            onClick = { onPrintAvailableInventoryPdf(context) },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("inventory_export_print_pdf_button"),
          ) {
            Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Imprimir PDF")
          }
        }
      },
      confirmButton = {},
      dismissButton = {
        TextButton(onClick = { showAvailableExportDialog = false }) { Text("Cerrar") }
      },
    )
  }

  if (showTransferDialog) {
    BulkInventoryTransferDialog(
      state = state,
      activeStores = activeStores,
      isBusy = isBusy,
      scannedTransferCode = scannedTransferCode,
      onClearScannedTransferCode = onClearScannedTransferCode,
      onDismiss = { showTransferDialog = false },
      onConfirmTransfer = { fromStoreId, toStoreId, items, notes ->
        onPostInventoryTransfer(fromStoreId, toStoreId, items, notes) {
          showTransferDialog = false
        }
      },
    )
  }

  val activeTransferReceipt = selectedReceiptTransfer ?: lastCompletedTransfer
  if (activeTransferReceipt != null && state.config != null) {
    TransferReceiptDialog(
      assignment = activeTransferReceipt,
      config = state.config,
      products = state.products,
      stores = state.stores,
      printerPaperWidthMm = printerPaperWidthMm,
      isBusy = isBusy,
      onDismiss = {
        selectedReceiptTransfer = null
        onDismissTransferReceipt()
      },
      onPrintTicket = onPrintTransferTicket,
      onSavePdf = onSaveTransferPdf,
      onSharePdf = onShareTransferPdf,
      onPrintPdf = onPrintTransferPdf,
      onMessage = onMessage,
    )
  }

  if (showShrinkageDialog) {
    val activeCatalog = remember(state.products) { state.products.sortedBy { it.name.lowercase() } }
    var shrinkageStoreId by remember(preselectedShrinkageProduct?.id, selectedPoolStoreId) {
      mutableStateOf(if (state.isOwner) selectedPoolStoreId else null)
    }
    var search by remember { mutableStateOf("") }
    fun poolStock(p: ProductEntity): Double = if (shrinkageStoreId == null) {
      state.warehouseStockByProductId[p.id] ?: p.stock
    } else {
      state.storeInventoryByStoreId[shrinkageStoreId]?.get(p.id) ?: 0.0
    }
    var selectedProduct by remember(preselectedShrinkageProduct?.id) {
      mutableStateOf(
        preselectedShrinkageProduct
          ?: activeCatalog.firstOrNull { poolStock(it) > 0.0 }
          ?: activeCatalog.firstOrNull()
      )
    }
    var qtyInput by remember { mutableStateOf("1") }
    var reasonInput by remember { mutableStateOf("Merma / deterioro") }
    var dialogErr by remember { mutableStateOf<String?>(null) }
    val matches = remember(activeCatalog, search) {
      val q = search.trim().lowercase()
      if (q.isEmpty()) activeCatalog else activeCatalog.filter {
        it.name.lowercase().contains(q) || it.code.lowercase().contains(q)
      }
    }

    AlertDialog(
      onDismissRequest = {
        showShrinkageDialog = false
        preselectedShrinkageProduct = null
      },
      title = { Text("Registrar merma") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (state.isOwner && activeStores.isNotEmpty()) {
            Text("Ubicación:", style = MaterialTheme.typography.labelMedium)
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              FilterChip(
                selected = shrinkageStoreId == null,
                onClick = { shrinkageStoreId = null; dialogErr = null },
                label = { Text("Almacén general", maxLines = 1, softWrap = false) },
              )
              activeStores.forEach { st ->
                FilterChip(
                  selected = shrinkageStoreId == st.id,
                  onClick = { shrinkageStoreId = st.id; dialogErr = null },
                  label = { Text(st.name, maxLines = 1, softWrap = false) },
                )
              }
            }
          } else {
            Text(
              "Las mermas de almacén se descuentan del Almacén general.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("Buscar producto") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            items(matches, key = { "shrink_pick_${it.id}" }) { p ->
              val isSel = selectedProduct?.id == p.id
              val avail = poolStock(p)
              Card(
                onClick = { selectedProduct = p; dialogErr = null },
                colors = CardDefaults.cardColors(
                  containerColor = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                  else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                ),
              ) {
                Text(
                  text = "${p.name} (${p.code}) • Disp.: ${Formatters.formatQuantity(avail)}",
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                )
              }
            }
          }
          OutlinedTextField(
            value = qtyInput,
            onValueChange = { qtyInput = it; dialogErr = null },
            label = { Text("Cantidad de merma") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = reasonInput,
            onValueChange = { reasonInput = it; dialogErr = null },
            label = { Text("Motivo") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (dialogErr != null) {
            Text(dialogErr!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            val target = selectedProduct
            val qty = Formatters.parseQuantity(qtyInput)
            val avail = target?.let { poolStock(it) } ?: 0.0
            val reason = reasonInput.trim()
            when {
              target == null -> dialogErr = "Selecciona un producto."
              qty == null || qty <= 0.0 -> dialogErr = "Ingresa una cantidad mayor a cero."
              qty > avail + 0.0001 -> dialogErr = "Supera el disponible (${Formatters.formatQuantity(avail)})."
              reason.isEmpty() -> dialogErr = "Indica el motivo de la merma."
              else -> onPostInventoryShrinkage(shrinkageStoreId, target.id, qty, reason) {
                showShrinkageDialog = false
                preselectedShrinkageProduct = null
              }
            }
          },
          enabled = !isBusy,
        ) { Text("Registrar merma") }
      },
      dismissButton = {
        TextButton(onClick = {
          showShrinkageDialog = false
          preselectedShrinkageProduct = null
        }) { Text("Cancelar") }
      },
    )
  }
}

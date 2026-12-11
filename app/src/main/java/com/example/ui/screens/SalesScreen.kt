package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.Formatters
import com.example.core.PartialCutDraft
import com.example.core.TicketPrinter
import com.example.data.local.PaymentMethod
import com.example.data.local.ProductEntity
import com.example.data.local.SaleWithItems
import com.example.data.local.WorkShiftEntity
import com.example.data.repository.SaleReturnLine
import com.example.ui.NexoAppState
import com.example.ui.NexoViewModel
import com.example.ui.SaleCartEntry
import com.example.ui.SaleCartTab
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.ClearTextButton
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ProductThumbnail
import com.example.ui.components.StatusPill
import com.example.ui.components.StoreSelectorChips
import com.example.ui.components.rememberBluetoothPrintController
import com.example.ui.components.rememberNexoImageRequest
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoColors
import kotlinx.coroutines.delay
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SalesScreen(
  state: NexoAppState,
  cart: List<SaleCartEntry>,
  lastCompletedSale: SaleWithItems?,
  isBusy: Boolean,
  saleCartTabs: List<SaleCartTab> = emptyList(),
  activeSaleCartIndex: Int = 0,
  printerPaperWidthMm: Int = 58,
  onSelectSaleCart: (Int) -> Unit = {},
  onCreateSaleCart: () -> Unit = {},
  onCloseSaleCart: (Int) -> Unit = {},
  onAddToCart: (ProductEntity) -> Unit,
  onAddToCartWithQty: (ProductEntity, Double) -> Boolean = { p, _ -> onAddToCart(p); true },
  onUpdateCartQty: (Long, Double) -> Unit,
  onRemoveFromCart: (Long) -> Unit,
  onClearCart: () -> Unit,
  onConfirmSale: (
    discountCents: Long,
    paymentMethod: PaymentMethod,
    amountPaidCents: Long,
    notes: String,
    customerName: String,
    paymentAccountId: Long?,
    onDone: () -> Unit,
  ) -> Unit,
  onOpenReceipt: (SaleWithItems) -> Unit,
  onDismissReceipt: () -> Unit,
  onShareReceiptPdf: (SaleWithItems) -> Unit,
  onPrintReceiptPdf: (Context, SaleWithItems) -> Unit,
  onPrintTicket: (SaleWithItems) -> Unit,
  onReloadSaleDetail: (Long, (SaleWithItems?) -> Unit) -> Unit = { _, _ -> },
  onBarcodeNotFoundCreateProduct: (String) -> Unit = {},
  onMessage: (String) -> Unit = {},
  activeShift: WorkShiftEntity? = null,
  onProcessSaleReturn: (
    saleId: Long,
    returnLines: List<SaleReturnLine>,
    refundMethod: PaymentMethod,
    reason: String,
    onDone: () -> Unit,
  ) -> Unit = { _, _, _, _, _ -> },
  onPrintPartialCut: (PartialCutDraft) -> Unit = {},
  onVerifyAdminPassword: suspend (String) -> Boolean = { false },
  onSelectActiveStore: (Long) -> Unit = {},
  onOpenServerShift: (Long, Long, String, () -> Unit) -> Unit = { _, _, _, _ -> },
) {
  val nexo = LocalNexoColors.current
  val isSeller = state.isSeller
  val hideCosts = isSeller || (state.isServerMode && !state.canReadAllReports)
  val sym = state.config?.currencySymbol ?: "CUP "
  val df = state.config?.dateFormatPattern ?: "dd/MM/yyyy"
  val canWrite = if (state.isServerMode) state.canSell else true
  val context = LocalContext.current
  val btController = rememberBluetoothPrintController { permanentlyDenied ->
    onMessage(
      if (permanentlyDenied) {
        "Permiso de Bluetooth desactivado. Actívalo en Ajustes -> Aplicaciones para imprimir tickets."
      } else {
        "Permiso de Bluetooth necesario para imprimir el ticket."
      },
    )
  }

  val visibleStores = remember(state.stores, isSeller, state.assignedStoreIds) {
    val active = state.stores.filter { it.isActive }
    if (isSeller && state.assignedStoreIds.isNotEmpty()) {
      active.filter { it.id in state.assignedStoreIds }
    } else {
      active
    }
  }
  val storeStockMap = state.activeStoreStockByProductId

  val isStoreShiftOpen = !state.isServerMode ||
    activeShift != null ||
    state.currentStoreShift?.status?.uppercase() in setOf("OPEN", "CLOSING_GRACE")
  val effectiveShiftId = if (state.isServerMode) {
    state.currentStoreShift?.id ?: activeShift?.id
  } else {
    activeShift?.id
  }

  var selectedTab by remember { mutableIntStateOf(0) }
  var productSearch by remember { mutableStateOf("") }
  var showCheckoutDialog by remember { mutableStateOf(false) }
  var showCartSheet by remember { mutableStateOf(false) }
  var editingQtyEntry by remember { mutableStateOf<SaleCartEntry?>(null) }
  var showPosScanner by remember { mutableStateOf(false) }
  var showTicketPreview by remember { mutableStateOf(false) }
  var showPartialCutDialog by remember { mutableStateOf(false) }
  var showOutOfStockDialog by remember { mutableStateOf(false) }
  var showTransfermovilAccountsDialog by remember { mutableStateOf(false) }
  var returnDialogSaleId by remember { mutableStateOf<Long?>(null) }
  var returnDialogFallback by remember { mutableStateOf<SaleWithItems?>(null) }
  var reloadingReturnSaleId by remember { mutableStateOf<Long?>(null) }
  val activeTransfermovilAccounts = remember(state.paymentAccounts) {
    state.paymentAccounts.filter { it.isActive }.distinctBy { it.id }
  }

  fun availStockFor(p: ProductEntity): Double = if (state.isServerMode) {
    storeStockMap[p.id] ?: 0.0
  } else {
    p.stock
  }

  val (shiftCashAvailableCents, shiftTransferAvailableCents) = remember(activeShift, state.cashMovements) {
    if (activeShift == null) {
      0L to 0L
    } else {
      var cashAvail = activeShift.openingCashCents
      var transferAvail = 0L
      for (m in state.cashMovements) {
        if (m.shiftId == activeShift.id) {
          val signed = if (m.isIncome) m.amountCents else -m.amountCents
          when (m.paymentChannel) {
            PaymentMethod.CASH.label -> cashAvail += signed
            PaymentMethod.TRANSFER.label, PaymentMethod.TRANSFERMOVIL.label -> transferAvail += signed
          }
        }
      }
      cashAvail.coerceAtLeast(0L) to transferAvail.coerceAtLeast(0L)
    }
  }

  val outOfStockProducts = remember(state.products, state.isServerMode, storeStockMap) {
    state.products.filter { availStockFor(it) <= 0.0 }.sortedBy { it.name.lowercase() }
  }

  val filteredProducts = remember(state.products, productSearch, state.isServerMode, storeStockMap) {
    val q = productSearch.trim().lowercase()
    state.products.filter { p ->
      availStockFor(p) > 0.0 && (q.isEmpty() || p.name.lowercase().contains(q) || p.code.lowercase().contains(q))
    }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
  }

  val cartSubtotalCents = remember(cart) {
    cart.sumOf { (it.product.salePriceCents.toDouble() * it.quantity).roundToLong() }
  }
  val cartCostCents = remember(cart) {
    cart.sumOf { (it.product.costPriceCents.toDouble() * it.quantity).roundToLong() }
  }

  val visibleSales = remember(state.sales, isSeller, effectiveShiftId) {
    if (!isSeller) state.sales
    else state.sales.filter { item ->
      (effectiveShiftId != null && item.sale.shiftId == effectiveShiftId) ||
        item.sale.id < 0L ||
        item.sale.shiftId == null
    }
  }

  Column(modifier = Modifier.fillMaxSize()) {
    TabRow(selectedTabIndex = selectedTab) {
      Tab(
        selected = selectedTab == 0,
        onClick = { selectedTab = 0 },
        text = { Text("Nueva Venta") },
        modifier = Modifier.testTag("sales_tab_pos"),
      )
      Tab(
        selected = selectedTab == 1,
        onClick = { selectedTab = 1 },
        text = { Text("Historial (${visibleSales.size})") },
        modifier = Modifier.testTag("sales_tab_history"),
      )
    }

    if (selectedTab == 0) {
      Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = if (cart.isNotEmpty()) 112.dp else 16.dp,
          ),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (saleCartTabs.isNotEmpty()) {
            item {
              LazyRow(
                modifier = Modifier.fillMaxWidth().testTag("pos_cart_tabs_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                itemsIndexed(saleCartTabs, key = { _, tab -> tab.id }) { index, tab ->
                  val isActive = index == activeSaleCartIndex
                  val itemCount = tab.items.size
                  FilterChip(
                    selected = isActive,
                    onClick = { onSelectSaleCart(index) },
                    label = {
                      Text(
                        text = if (itemCount > 0) "${tab.label} ($itemCount)" else tab.label,
                        maxLines = 1,
                        softWrap = false,
                      )
                    },
                    trailingIcon = if (saleCartTabs.size > 1) {
                      {
                        IconButton(
                          onClick = { onCloseSaleCart(index) },
                          modifier = Modifier.size(20.dp),
                        ) {
                          Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Cerrar ${tab.label}",
                            modifier = Modifier.size(14.dp),
                          )
                        }
                      }
                    } else null,
                    colors = FilterChipDefaults.filterChipColors(
                      selectedContainerColor = nexo.mediumBlue,
                      selectedLabelColor = androidx.compose.ui.graphics.Color.White,
                      selectedTrailingIconColor = androidx.compose.ui.graphics.Color.White,
                    ),
                    modifier = Modifier.testTag("pos_cart_tab_$index"),
                  )
                }
                if (saleCartTabs.size < NexoViewModel.MAX_SALE_CARTS) {
                  item {
                    OutlinedButton(
                      onClick = onCreateSaleCart,
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                      modifier = Modifier.height(36.dp).testTag("pos_add_cart_button"),
                    ) {
                      Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Nuevo", maxLines = 1, softWrap = false)
                    }
                  }
                }
              }
            }
          }

          item {
            OutlinedTextField(
              value = productSearch,
              onValueChange = { productSearch = it },
              placeholder = { Text("Buscar producto por nombre o código...") },
              leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
              trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  ClearTextButton(value = productSearch, onClear = { productSearch = "" })
                  IconButton(
                    onClick = { showPosScanner = true },
                    modifier = Modifier.testTag("pos_scan_barcode_button"),
                  ) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Escanear código de barras")
                  }
                }
              },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("pos_product_search"),
            )
          }

          if (state.isServerMode && visibleStores.size > 1) {
            item {
              StoreSelectorChips(
                stores = visibleStores,
                activeStoreId = state.activeStore?.id,
                onSelectStore = onSelectActiveStore,
              )
            }
          }

          if (state.isServerMode && !isStoreShiftOpen) {
            item {
              val targetStore = state.activeStore ?: visibleStores.firstOrNull()
              Card(
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = nexo.warningContainer),
                border = BorderStroke(1.dp, nexo.warning.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().testTag("sales_no_shift_warning"),
              ) {
                Column(
                  modifier = Modifier.padding(12.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Text(
                    text = if (state.isOwner) {
                      "El turno de ${targetStore?.name ?: "la tienda"} está cerrado. Ábrelo ahora para vender."
                    } else {
                      "Esperando que el dueño abra el turno de ${targetStore?.name ?: "la tienda"} para cobrar ventas."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                  )
                  if (state.isOwner && targetStore != null) {
                    Button(
                      onClick = { onOpenServerShift(targetStore.id, 0L, "") {} },
                      enabled = !isBusy,
                      shape = RoundedCornerShape(10.dp),
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                      modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sales_open_shift_inline_button"),
                    ) {
                      Text(
                        text = "Abrir turno en ${targetStore.name}",
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                      )
                    }
                  }
                }
              }
            }
          }

          if ((activeShift != null && state.config != null) || activeTransfermovilAccounts.isNotEmpty()) {
            item {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                if (activeShift != null && state.config != null) {
                  Text(
                    text = "Turno #${effectiveShiftId ?: activeShift.id} abierto",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                  )
                } else {
                  Spacer(Modifier.weight(1f))
                }
                if (activeTransfermovilAccounts.isNotEmpty()) {
                  OutlinedButton(
                    onClick = { showTransfermovilAccountsDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 40.dp).testTag("sales_transfermovil_cards_button"),
                  ) {
                    Icon(Icons.Outlined.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("QR (${activeTransfermovilAccounts.size})", fontSize = 11.sp, maxLines = 1, softWrap = false)
                  }
                }
                if (activeShift != null && state.config != null) {
                  OutlinedButton(
                    onClick = { showPartialCutDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 40.dp).testTag("sales_partial_cut_button"),
                  ) {
                    Icon(Icons.Outlined.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Corte (%)", fontSize = 11.sp, maxLines = 1, softWrap = false)
                  }
                }
              }
            }
          }

          item {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Catálogo disponible (${filteredProducts.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
              )
              if (outOfStockProducts.isNotEmpty()) {
                OutlinedButton(
                  onClick = { showOutOfStockDialog = true },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  modifier = Modifier.heightIn(min = 36.dp).testTag("sales_out_of_stock_button"),
                ) {
                  Text(
                    text = "${outOfStockProducts.size} agotados",
                    color = nexo.loss,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                  )
                }
              }
            }
          }

          if (filteredProducts.isEmpty()) {
            item {
              EmptyStateCard(
                icon = Icons.Outlined.ShoppingCart,
                title = "Sin productos con existencias",
                description = if (state.isServerMode) {
                  "No hay existencias disponibles en ${state.activeStore?.name ?: "esta tienda"}. Solicita al almacén que transfiera mercancía."
                } else {
                  "Los productos agotados se muestran en Inventario hasta que repongas stock."
                },
              )
            }
          } else {
            items(filteredProducts, key = { it.id }) { product ->
              val prodStock = availStockFor(product)
              val hasStock = prodStock > 0.0
              val inActiveCartQty = cart.firstOrNull { it.product.id == product.id }?.quantity ?: 0.0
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
                  ProductThumbnail(
                    imagePath = product.imagePath,
                    contentDescription = "Foto de ${product.name}",
                    size = 46.dp,
                    serverBaseUrl = state.serverBaseUrl,
                    authToken = state.authToken,
                    cacheKeyHint = product.updatedAt,
                  )
                  Spacer(Modifier.width(10.dp))
                  Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                  ) {
                    Text(
                      text = product.name,
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = product.code,
                      style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                      color = nexo.mediumBlue,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "Precio: ${Formatters.formatMoney(product.salePriceCents, sym)} • Stock: ${Formatters.formatQuantity(prodStock)}" +
                        if (inActiveCartQty > 0.0) " • En carrito: ${Formatters.formatQuantity(inActiveCartQty)}" else "",
                      style = MaterialTheme.typography.bodySmall,
                      color = if (hasStock) MaterialTheme.colorScheme.onSurfaceVariant else nexo.loss,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  Spacer(Modifier.width(8.dp))
                  Button(
                    onClick = { onAddToCart(product) },
                    enabled = canWrite && hasStock,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("add_to_cart_${product.code}"),
                  ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Agregar", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  }
                }
              }
            }
          }
        }

        // Floating Bottom Cart Bar (keeps full catalog scrollable and unobstructed)
        if (cart.isNotEmpty()) {
          Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.mediumBlue.copy(alpha = 0.35f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
            modifier = Modifier
              .align(Alignment.BottomCenter)
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 10.dp),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = { showCartSheet = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("pos_open_cart_button"),
              ) {
                Icon(Icons.Outlined.ShoppingCart, contentDescription = "Ver carrito", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Carrito (${cart.size})",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = Formatters.formatMoney(cartSubtotalCents, sym),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
              Button(
                onClick = { showCheckoutDialog = true },
                enabled = canWrite && !isBusy && isStoreShiftOpen,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("pos_checkout_button"),
              ) {
                Icon(Icons.Outlined.PointOfSale, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Cobrar", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
          }
        }
      }
    } else {
      // Past Sales History
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (visibleSales.isEmpty()) {
          item {
            EmptyStateCard(
              icon = Icons.Outlined.ReceiptLong,
              title = "Sin ventas registradas",
              description = if (isSeller) {
                "Las ventas del turno actual aparecerán aquí para consultar o devolver."
              } else {
                "Las ventas confirmadas y sus comprobantes aparecerán aquí."
              },
            )
          }
        } else {
          items(visibleSales, key = { it.sale.id }) { saleWithItems ->
            val s = saleWithItems.sale
            val saleSym = s.currencySymbol.ifBlank { sym }
            Card(
              onClick = { onOpenReceipt(saleWithItems) },
              shape = MaterialTheme.shapes.medium,
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              border = BorderStroke(1.dp, nexo.cardBorder),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = s.receiptNumber + if (s.customerName.isNotBlank()) " • ${s.customerName}" else "",
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = nexo.mediumBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  Spacer(Modifier.width(8.dp))
                  Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (s.hasReturns) {
                      StatusPill(
                        text = if (s.isFullyReturned) "Devuelta" else "Dev. parcial",
                        color = nexo.loss,
                        containerColor = nexo.lossContainer,
                      )
                    }
                    StatusPill(
                      text = s.paymentMethod,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                  }
                }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = "${saleWithItems.items.size} productos • ${Formatters.formatDateTime(s.timestamp, df)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Column(horizontalAlignment = Alignment.End) {
                    Text(
                      text = Formatters.formatMoney(s.netTotalCents, saleSym),
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.Bold,
                    )
                    if (s.hasReturns) {
                      Text(
                        text = "Orig: ${Formatters.formatMoney(s.totalCents, saleSym)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = nexo.loss,
                      )
                    }
                  }
                }
                if (!hideCosts) {
                  Text(
                    text = "Costo: ${Formatters.formatMoney(s.netCostCents, saleSym)}  •  Ganancia bruta: ${Formatters.formatMoney(s.netGrossProfitCents, saleSym)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (s.netGrossProfitCents >= 0L) nexo.profit else nexo.loss,
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  if (showPosScanner) {
    BarcodeScannerDialog(
      title = "Escáner Continuo POS",
      onDismiss = { showPosScanner = false },
      onCodeScanned = { /* Handled inline inside continuous scanner */ },
      continuousPosMode = true,
      products = state.products,
      cart = cart,
      currencySymbol = sym,
      onAddScannedToCart = { product, qty ->
        val added = onAddToCartWithQty(product, qty)
        if (added) {
          onMessage("${Formatters.formatQuantity(qty)}x ${product.name} agregado al carrito")
        }
        added
      },
      onCreateMissingProduct = { missingCode ->
        showPosScanner = false
        if (isSeller) {
          onMessage("Producto $missingCode no encontrado en catálogo.")
        } else {
          onBarcodeNotFoundCreateProduct(missingCode)
        }
      },
    )
  }

  if (showCheckoutDialog) {
    val activeCurrencyCode = state.config?.currencyCode ?: "CUP"
    val matchingDenominations = remember(state.cashDenominations, activeCurrencyCode) {
      state.cashDenominations
        .filter { it.currencyCode.equals(activeCurrencyCode, ignoreCase = true) }
        .ifEmpty { state.cashDenominations }
        .distinctBy { it.id }
    }
    CheckoutSaleDialog(
      subtotalCents = cartSubtotalCents,
      currencySymbol = sym,
      paymentAccounts = state.paymentAccounts,
      cashDenominations = matchingDenominations,
      serverBaseUrl = state.serverBaseUrl,
      authToken = state.authToken,
      isBusy = isBusy,
      requireAdminForDiscount = isSeller,
      onVerifyAdminPassword = onVerifyAdminPassword,
      onDismiss = { showCheckoutDialog = false },
      onConfirm = { discountCents, method, amountPaidCents, notes, customerName, paymentAccountId ->
        onConfirmSale(discountCents, method, amountPaidCents, notes, customerName, paymentAccountId) {
          showCheckoutDialog = false
        }
      },
    )
  }

  if (showCartSheet && cart.isNotEmpty()) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val activeLabel = saleCartTabs.getOrNull(activeSaleCartIndex)?.label ?: "Carrito"
    val estGross = cartSubtotalCents - cartCostCents
    ModalBottomSheet(
      onDismissRequest = { showCartSheet = false },
      sheetState = sheetState,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "$activeLabel (${cart.size} productos)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          TextButton(
            onClick = {
              onClearCart()
              showCartSheet = false
            },
          ) { Text("Vaciar") }
        }
        LazyColumn(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(cart, key = { it.product.id }) { entry ->
            val lineTotal = (entry.product.salePriceCents.toDouble() * entry.quantity).roundToLong()
            Card(
              shape = MaterialTheme.shapes.small,
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
              border = BorderStroke(1.dp, nexo.cardBorder),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = entry.product.name,
                      style = MaterialTheme.typography.bodyMedium,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = entry.product.code,
                      style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                      color = nexo.mediumBlue,
                    )
                  }
                  IconButton(
                    onClick = {
                      onRemoveFromCart(entry.product.id)
                      if (cart.size <= 1) showCartSheet = false
                    },
                    modifier = Modifier.size(40.dp),
                  ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Quitar", tint = nexo.loss)
                  }
                }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = "${Formatters.formatMoney(entry.product.salePriceCents, sym)} c/u • ${Formatters.formatMoney(lineTotal, sym)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                  )
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                      onClick = {
                        onUpdateCartQty(entry.product.id, entry.quantity - 1.0)
                        if (entry.quantity <= 1.0 && cart.size <= 1) showCartSheet = false
                      },
                      modifier = Modifier.size(40.dp),
                    ) {
                      Icon(Icons.Outlined.Remove, contentDescription = "Restar cantidad")
                    }
                    Surface(
                      onClick = { editingQtyEntry = entry },
                      shape = MaterialTheme.shapes.extraSmall,
                      color = MaterialTheme.colorScheme.surface,
                      border = BorderStroke(1.dp, nexo.cardBorder),
                    ) {
                      Text(
                        text = Formatters.formatQuantity(entry.quantity),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                      )
                    }
                    IconButton(
                      onClick = { onUpdateCartQty(entry.product.id, entry.quantity + 1.0) },
                      modifier = Modifier.size(40.dp),
                    ) {
                      Icon(Icons.Outlined.Add, contentDescription = "Sumar cantidad")
                    }
                  }
                }
              }
            }
          }
        }
        HorizontalDivider()
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column {
            Text(
              text = "Subtotal: ${Formatters.formatMoney(cartSubtotalCents, sym)}",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            if (!hideCosts) {
              Text(
                text = "Ganancia bruta est.: ${Formatters.formatMoney(estGross, sym)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (estGross >= 0L) nexo.profit else nexo.loss,
              )
            }
          }
          Button(
            onClick = {
              showCartSheet = false
              showCheckoutDialog = true
            },
            enabled = canWrite && !isBusy && isStoreShiftOpen,
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Icon(Icons.Outlined.PointOfSale, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Cobrar", fontSize = 13.sp)
          }
        }
        Spacer(Modifier.height(12.dp))
      }
    }
  }

  val activeReturnTarget = returnDialogSaleId?.let { targetId ->
    state.sales.firstOrNull { it.sale.id == targetId }
      ?: lastCompletedSale?.takeIf { it.sale.id == targetId && it.items.isNotEmpty() }
      ?: returnDialogFallback
      ?: lastCompletedSale?.takeIf { it.sale.id == targetId }
  }
  LaunchedEffect(returnDialogSaleId) {
    val targetId = returnDialogSaleId ?: return@LaunchedEffect
    if (state.isServerMode && targetId > 0L && activeReturnTarget?.items?.isEmpty() != false) {
      reloadingReturnSaleId = targetId
      onReloadSaleDetail(targetId) { updated ->
        if (updated != null) returnDialogFallback = updated
        if (reloadingReturnSaleId == targetId) reloadingReturnSaleId = null
      }
    }
  }
  LaunchedEffect(activeReturnTarget?.items?.size) {
    if (activeReturnTarget != null && activeReturnTarget.items.isNotEmpty() && reloadingReturnSaleId == activeReturnTarget.sale.id) {
      reloadingReturnSaleId = null
    }
  }
  if (activeReturnTarget != null) {
    val saleStoreId = activeReturnTarget.sale.id.let { sid ->
      state.serverSales.firstOrNull { it.id == sid }?.storeId
    } ?: state.activeStore?.id
    val targetStoreShiftOpen = !state.isServerMode ||
      isStoreShiftOpen ||
      (saleStoreId != null && state.stores.any {
        it.id == saleStoreId && it.openShiftStatus?.uppercase() in setOf("OPEN", "CLOSING_GRACE")
      }) ||
      state.isOwner
    SaleReturnDialog(
      saleWithItems = activeReturnTarget,
      currencySymbol = sym,
      isShiftOpen = targetStoreShiftOpen,
      shiftCashAvailableCents = shiftCashAvailableCents,
      shiftTransferAvailableCents = shiftTransferAvailableCents,
      isBusy = isBusy,
      isLoadingItems = reloadingReturnSaleId == activeReturnTarget.sale.id,
      showShiftBalanceWarning = !state.isServerMode,
      onReloadItems = if (state.isServerMode) {
        {
          val targetId = activeReturnTarget.sale.id
          reloadingReturnSaleId = targetId
          onReloadSaleDetail(targetId) { updated ->
            if (updated != null) returnDialogFallback = updated
            if (reloadingReturnSaleId == targetId) reloadingReturnSaleId = null
          }
        }
      } else {
        null
      },
      onDismiss = {
        returnDialogSaleId = null
        returnDialogFallback = null
        reloadingReturnSaleId = null
      },
      onConfirmReturn = { lines, method, reason ->
        onProcessSaleReturn(activeReturnTarget.sale.id, lines, method, reason) {
          returnDialogSaleId = null
          returnDialogFallback = null
          reloadingReturnSaleId = null
        }
      },
    )
  } else {
    lastCompletedSale?.let { sale ->
      val attendedByLabel = remember(sale.sale.performedBy, state.users) {
        val uname = sale.sale.performedBy.trim()
        state.users.firstOrNull { it.username.equals(uname, ignoreCase = true) }
          ?.displayName?.takeIf { it.isNotBlank() } ?: uname
      }
      SaleReceiptDialog(
        saleWithItems = sale,
        currencySymbol = sym,
        dateFormat = df,
        businessName = state.config?.businessName ?: "Nexo Contable Pro",
        onDismiss = onDismissReceipt,
        onSharePdf = { onShareReceiptPdf(sale) },
        onPrintPdf = { onPrintReceiptPdf(context, sale) },
        onPrintTicket = { showTicketPreview = true },
        canRecordReturn = canWrite,
        onRequestReturn = {
          returnDialogFallback = sale
          returnDialogSaleId = sale.sale.id
        },
        hideProfit = hideCosts,
        attendedByLabel = attendedByLabel,
      )
    }
  }

  if (showPartialCutDialog && activeShift != null && state.config != null) {
    val shiftSales = remember(activeShift.id, state.sales) {
      state.sales.filter { it.sale.shiftId == activeShift.id }
    }
    ShiftPartialCutDialog(
      shift = activeShift,
      shiftSales = shiftSales,
      config = state.config,
      printerPaperWidthMm = printerPaperWidthMm,
      isBusy = isBusy,
      onDismiss = { showPartialCutDialog = false },
      onPrintCut = { draft ->
        showPartialCutDialog = false
        btController.requestOrRun {
          onPrintPartialCut(draft)
        }
      },
    )
  }

  lastCompletedSale?.takeIf { showTicketPreview }?.let { sale ->
    val config = state.config
    val attendedByLabel = remember(sale.sale.performedBy, state.users) {
      val uname = sale.sale.performedBy.trim()
      state.users.firstOrNull { it.username.equals(uname, ignoreCase = true) }
        ?.displayName?.takeIf { it.isNotBlank() } ?: uname
    }
    AlertDialog(
      onDismissRequest = { showTicketPreview = false },
      title = { Text("Vista previa del ticket (${printerPaperWidthMm} mm)") },
      text = {
        Text(
          text = if (config != null) {
            TicketPrinter.salePreview(sale, config, printerPaperWidthMm, attendedByLabel = attendedByLabel)
          } else "Sin configuración de negocio",
          style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
          modifier = Modifier.verticalScroll(rememberScrollState()),
        )
      },
      confirmButton = {
        TextButton(onClick = {
          showTicketPreview = false
          btController.requestOrRun {
            onPrintTicket(sale)
          }
        }) { Text("Imprimir") }
      },
      dismissButton = { TextButton(onClick = { showTicketPreview = false }) { Text("Cancelar") } },
    )
  }

  editingQtyEntry?.let { entry ->
    val entryMaxStock = availStockFor(entry.product)
    var qtyText by remember(entry) { mutableStateOf(Formatters.formatQuantity(entry.quantity)) }
    var qtyError by remember { mutableStateOf<String?>(null) }
    AlertDialog(
      onDismissRequest = { editingQtyEntry = null },
      title = { Text("Cantidad: ${entry.product.name}") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "Disponible en inventario: ${Formatters.formatQuantity(entryMaxStock)}",
            style = MaterialTheme.typography.bodySmall,
          )
          OutlinedTextField(
            value = qtyText,
            onValueChange = { qtyText = it; qtyError = null },
            label = { Text("Cantidad") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("pos_exact_qty_input"),
          )
          if (qtyError != null) {
            Text(qtyError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        Button(onClick = {
          val parsed = Formatters.parseQuantity(qtyText)
          when {
            parsed == null || parsed <= 0.0 -> qtyError = "Ingresa una cantidad mayor a cero."
            parsed > entryMaxStock -> qtyError = "Supera el stock disponible."
            else -> {
              onUpdateCartQty(entry.product.id, parsed)
              editingQtyEntry = null
            }
          }
        }) { Text("Aplicar") }
      },
      dismissButton = {
        TextButton(onClick = { editingQtyEntry = null }) { Text("Cancelar") }
      },
    )
  }

  if (showOutOfStockDialog) {
    AlertDialog(
      onDismissRequest = { showOutOfStockDialog = false },
      title = { Text("Productos agotados (${outOfStockProducts.size})") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "Estos productos tienen stock 0 y permanecen ocultos en Ventas hasta reponer existencias en Inventario o Nueva Entrada.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            items(outOfStockProducts, key = { it.id }) { item ->
              Card(
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = nexo.lossContainer.copy(alpha = 0.45f)),
                border = BorderStroke(1.dp, nexo.loss.copy(alpha = 0.25f)),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                      text = item.name,
                      style = MaterialTheme.typography.bodyMedium,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "${item.code} • Mín: ${Formatters.formatQuantity(item.minStock)}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Text(
                    text = "Stock 0",
                    style = MaterialTheme.typography.labelMedium,
                    color = nexo.loss,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showOutOfStockDialog = false }) { Text("Cerrar") }
      },
    )
  }

  if (showTransfermovilAccountsDialog) {
    AlertDialog(
      onDismissRequest = { showTransfermovilAccountsDialog = false },
      title = { Text("Tarjetas Transfermóvil") },
      text = {
        if (activeTransfermovilAccounts.isEmpty()) {
          Text(
            text = "No hay tarjetas Transfermóvil registradas todavía.",
            style = MaterialTheme.typography.bodySmall,
          )
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            items(activeTransfermovilAccounts, key = { "pos_qr_${it.id}" }) { acc ->
              val qrReq = rememberNexoImageRequest(
                pathOrUrl = acc.qrImagePath,
                serverBaseUrl = state.serverBaseUrl,
                authToken = state.authToken,
                sizePx = 384,
                cacheKeyHint = acc.createdAt + (acc.qrImagePath?.hashCode()?.toLong() ?: 0L),
              )
              Card(
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                border = BorderStroke(1.dp, nexo.cardBorder),
              ) {
                Column(
                  modifier = Modifier.fillMaxWidth().padding(12.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Text(
                    text = "${acc.bankName} • ${acc.currencyCode}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = "Tarjeta: ${acc.accountOrCardNumber}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Text(
                    text = buildString {
                      append("Titular: ${acc.holderName}")
                      if (acc.phoneNumber.isNotBlank()) append(" • Tel: ${acc.phoneNumber}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                  )
                  if (qrReq != null) {
                    AsyncImage(
                      model = qrReq,
                      contentDescription = "QR de ${acc.holderName}",
                      contentScale = ContentScale.Fit,
                      modifier = Modifier
                        .size(180.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .padding(6.dp),
                    )
                  }
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showTransfermovilAccountsDialog = false }) { Text("Cerrar") }
      },
    )
  }
}

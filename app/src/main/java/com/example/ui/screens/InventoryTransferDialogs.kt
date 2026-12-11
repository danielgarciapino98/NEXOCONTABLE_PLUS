package com.example.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.Formatters
import com.example.core.TicketPrinter
import com.example.data.local.BusinessConfigEntity
import com.example.data.local.ProductEntity
import com.example.data.remote.ServerAssignmentDto
import com.example.data.remote.ServerStoreDto
import com.example.ui.NexoAppState
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.ClearTextButton
import com.example.ui.components.rememberBluetoothPrintController
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoColors

private data class TransferCartDraftLine(
  val product: ProductEntity,
  val quantity: Double,
)

@Composable
fun BulkInventoryTransferDialog(
  state: NexoAppState,
  activeStores: List<ServerStoreDto>,
  isBusy: Boolean,
  scannedTransferCode: String? = null,
  onClearScannedTransferCode: () -> Unit = {},
  onDismiss: () -> Unit,
  onConfirmTransfer: (fromStoreId: Long?, toStoreId: Long, items: List<Pair<Long, Double>>, notes: String) -> Unit,
) {
  val nexo = LocalNexoColors.current
  val catalog = remember(state.products) { state.products.sortedBy { it.name.lowercase() } }

  var fromStoreId by remember { mutableStateOf<Long?>(null) }
  var toStoreId by remember(activeStores) {
    mutableStateOf(activeStores.firstOrNull { it.id != fromStoreId }?.id ?: activeStores.firstOrNull()?.id)
  }
  var showOriginMenu by remember { mutableStateOf(false) }
  var showDestMenu by remember { mutableStateOf(false) }
  var search by remember { mutableStateOf("") }
  var showScanner by remember { mutableStateOf(false) }

  fun originStock(p: ProductEntity): Double = if (fromStoreId == null) {
    state.warehouseStockByProductId[p.id] ?: p.stock
  } else {
    state.storeInventoryByStoreId[fromStoreId]?.get(p.id) ?: 0.0
  }

  val cartLines = remember { mutableStateListOf<TransferCartDraftLine>() }
  var selectedProduct by remember(fromStoreId, catalog) {
    mutableStateOf(catalog.firstOrNull { originStock(it) > 0.0 } ?: catalog.firstOrNull())
  }
  var qtyInput by remember { mutableStateOf("1") }
  var notesInput by remember { mutableStateOf("") }
  var formError by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(scannedTransferCode, catalog) {
    val raw = scannedTransferCode?.trim()
    if (!raw.isNullOrBlank()) {
      val found = catalog.firstOrNull { it.code.equals(raw, ignoreCase = true) }
      if (found != null) {
        selectedProduct = found
        search = found.code
        formError = null
      } else {
        formError = "Producto con código $raw no encontrado."
      }
      onClearScannedTransferCode()
    }
  }

  val matches = remember(catalog, search, fromStoreId, state.warehouseStockByProductId, state.storeInventoryByStoreId) {
    val q = search.trim().lowercase()
    val filtered = if (q.isEmpty()) catalog else catalog.filter {
      it.name.lowercase().contains(q) || it.code.lowercase().contains(q) || it.category.lowercase().contains(q)
    }
    filtered.sortedWith(
      compareByDescending<ProductEntity> { originStock(it) > 0.0 }.thenBy { it.name.lowercase() }
    )
  }

  val totalUnits = cartLines.sumOf { it.quantity }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.background,
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        Surface(color = nexo.navy) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Transferencia de mercancía",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = "${cartLines.size} productos • ${Formatters.formatQuantity(totalUnits)} unidades en lote",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFCBD5E1),
              )
            }
            IconButton(
              onClick = onDismiss,
              modifier = Modifier.size(48.dp).testTag("transfer_dialog_close"),
            ) {
              Icon(Icons.Outlined.Close, contentDescription = "Cerrar", tint = Color.White)
            }
          }
        }

        Column(
          modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          val originLabel = fromStoreId?.let { id -> activeStores.firstOrNull { it.id == id }?.name ?: "Tienda #$id" }
            ?: "Almacén general"
          val destCandidates = activeStores.filter { it.id != fromStoreId }
          val destLabel = toStoreId?.let { id -> destCandidates.firstOrNull { it.id == id }?.name }
            ?: destCandidates.firstOrNull()?.name
            ?: "Sin tienda"

          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, nexo.cardBorder),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Box(modifier = Modifier.weight(1f)) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(enabled = activeStores.size > 1) { showOriginMenu = true }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "Origen",
                      style = MaterialTheme.typography.labelSmall,
                      fontSize = 10.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                      text = originLabel,
                      style = MaterialTheme.typography.bodySmall,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  if (activeStores.size > 1) {
                    Icon(Icons.Outlined.ArrowDropDown, contentDescription = "Cambiar origen", modifier = Modifier.size(18.dp))
                  }
                }
                DropdownMenu(expanded = showOriginMenu, onDismissRequest = { showOriginMenu = false }) {
                  DropdownMenuItem(
                    text = { Text("Almacén general") },
                    onClick = {
                      showOriginMenu = false
                      fromStoreId = null
                      if (toStoreId == null) toStoreId = activeStores.firstOrNull()?.id
                      cartLines.clear()
                      formError = null
                    },
                  )
                  activeStores.forEach { st ->
                    DropdownMenuItem(
                      text = { Text(st.name) },
                      onClick = {
                        showOriginMenu = false
                        fromStoreId = st.id
                        if (toStoreId == st.id) {
                          toStoreId = activeStores.firstOrNull { it.id != st.id }?.id
                        }
                        cartLines.clear()
                        formError = null
                      },
                    )
                  }
                }
              }

              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = null,
                tint = nexo.mediumBlue,
                modifier = Modifier.size(16.dp),
              )

              Box(modifier = Modifier.weight(1f)) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(enabled = destCandidates.size > 1) { showDestMenu = true }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "Destino",
                      style = MaterialTheme.typography.labelSmall,
                      fontSize = 10.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                      text = destLabel,
                      style = MaterialTheme.typography.bodySmall,
                      fontWeight = FontWeight.SemiBold,
                      color = if (destCandidates.isEmpty()) nexo.loss else MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  if (destCandidates.size > 1) {
                    Icon(Icons.Outlined.ArrowDropDown, contentDescription = "Cambiar destino", modifier = Modifier.size(18.dp))
                  }
                }
                DropdownMenu(expanded = showDestMenu, onDismissRequest = { showDestMenu = false }) {
                  destCandidates.forEach { st ->
                    DropdownMenuItem(
                      text = { Text(st.name) },
                      onClick = {
                        showDestMenu = false
                        toStoreId = st.id
                        formError = null
                      },
                    )
                  }
                }
              }
            }
          }

          if (destCandidates.isEmpty()) {
            Text(
              text = "Crea al menos una tienda activa distinta al origen para transferir.",
              style = MaterialTheme.typography.bodySmall,
              color = nexo.loss,
            )
          }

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
                if (search.isEmpty()) {
                  Text(
                    text = "Buscar o escanear producto...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                BasicTextField(
                  value = search,
                  onValueChange = { search = it },
                  singleLine = true,
                  textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                  ),
                  cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                  modifier = Modifier.fillMaxWidth().testTag("transfer_search_input"),
                )
              }
              ClearTextButton(value = search, onClear = { search = "" })
              IconButton(
                onClick = { showScanner = true },
                modifier = Modifier.size(40.dp).minimumInteractiveComponentSize().testTag("transfer_scan_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.QrCodeScanner,
                  contentDescription = "Escanear producto",
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }

          LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 170.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            items(matches.take(30), key = { "bulk_pick_${it.id}" }) { p ->
              val isSel = selectedProduct?.id == p.id
              val avail = originStock(p)
              val alreadyInCart = cartLines.firstOrNull { it.product.id == p.id }?.quantity ?: 0.0
              Card(
                onClick = {
                  selectedProduct = p
                  formError = null
                },
                colors = CardDefaults.cardColors(
                  containerColor = if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                  else MaterialTheme.colorScheme.surface,
                ),
                border = BorderStroke(
                  1.dp,
                  if (isSel) MaterialTheme.colorScheme.primary else nexo.cardBorder,
                ),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "${p.name} (${p.code})",
                      style = MaterialTheme.typography.bodySmall,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "Disp.: ${Formatters.formatQuantity(avail)}" +
                        if (alreadyInCart > 0.0) " • En lote: ${Formatters.formatQuantity(alreadyInCart)}" else "",
                      style = MaterialTheme.typography.labelSmall,
                      color = if (avail <= 0.0) nexo.loss else nexo.profit,
                    )
                  }
                }
              }
            }
          }

          selectedProduct?.let { target ->
            val available = originStock(target)
            Card(
              shape = MaterialTheme.shapes.small,
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
              border = BorderStroke(1.dp, nexo.cardBorder),
            ) {
              Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                  text = "${target.name} • Disp. en origen: ${Formatters.formatQuantity(available)}",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.SemiBold,
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  OutlinedTextField(
                    value = qtyInput,
                    onValueChange = { qtyInput = it; formError = null },
                    label = { Text("Cantidad") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("transfer_line_qty_input"),
                  )
                  Button(
                    onClick = {
                      val qty = Formatters.parseQuantity(qtyInput)
                      when {
                        qty == null || qty <= 0.0 -> formError = "Ingresa una cantidad válida."
                        else -> {
                          val existingIdx = cartLines.indexOfFirst { it.product.id == target.id }
                          val nextQty = if (existingIdx >= 0) cartLines[existingIdx].quantity + qty else qty
                          if (nextQty > available + 0.0001) {
                            formError = "La suma (${Formatters.formatQuantity(nextQty)}) supera el disponible (${Formatters.formatQuantity(available)})."
                          } else {
                            if (existingIdx >= 0) {
                              cartLines[existingIdx] = TransferCartDraftLine(target, nextQty)
                            } else {
                              cartLines.add(TransferCartDraftLine(target, nextQty))
                            }
                            qtyInput = "1"
                            formError = null
                          }
                        }
                      }
                    },
                    enabled = available > 0.0,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("transfer_add_line_button"),
                  ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Agregar")
                  }
                }
              }
            }
          }

          if (cartLines.isNotEmpty()) {
            HorizontalDivider()
            Text(
              text = "Productos en la transferencia (${cartLines.size})",
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
            )
            cartLines.forEach { line ->
              Card(
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, nexo.cardBorder),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = line.product.name,
                      style = MaterialTheme.typography.bodyMedium,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "${line.product.code} • Cantidad: ${Formatters.formatQuantity(line.quantity)}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  IconButton(
                    onClick = { cartLines.removeAll { it.product.id == line.product.id } },
                    modifier = Modifier.size(48.dp),
                  ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Quitar ${line.product.name}", tint = nexo.loss)
                  }
                }
              }
            }
          }

          OutlinedTextField(
            value = notesInput,
            onValueChange = { notesInput = it },
            label = { Text("Notas / guía de envío (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("transfer_notes_input"),
          )

          if (formError != null) {
            Text(formError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }

        Surface(tonalElevation = 3.dp) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            TextButton(
              onClick = onDismiss,
              modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
              Text("Cancelar")
            }
            Button(
              onClick = {
                val dest = toStoreId
                when {
                  dest == null -> formError = "Selecciona la tienda destino."
                  dest == fromStoreId -> formError = "Origen y destino deben ser distintos."
                  cartLines.isEmpty() -> formError = "Agrega al menos un producto a la transferencia."
                  else -> onConfirmTransfer(
                    fromStoreId,
                    dest,
                    cartLines.map { it.product.id to it.quantity },
                    notesInput.trim(),
                  )
                }
              },
              enabled = !isBusy && toStoreId != null && cartLines.isNotEmpty(),
              modifier = Modifier.weight(2f).heightIn(min = 48.dp).testTag("transfer_confirm_bulk_button"),
            ) {
              Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Transferir (${cartLines.size})")
            }
          }
        }
      }
    }
  }

  if (showScanner) {
    BarcodeScannerDialog(
      title = "Escanear producto para transferir",
      onDismiss = { showScanner = false },
      onCodeScanned = { code ->
        showScanner = false
        val found = catalog.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }
        if (found != null) {
          selectedProduct = found
          search = found.code
          formError = null
        } else {
          search = code.trim()
          formError = "No se encontró el código $code en el catálogo."
        }
      },
    )
  }
}

@Composable
fun TransferReceiptDialog(
  assignment: ServerAssignmentDto,
  config: BusinessConfigEntity,
  products: List<ProductEntity>,
  stores: List<ServerStoreDto>,
  printerPaperWidthMm: Int,
  isBusy: Boolean,
  onDismiss: () -> Unit,
  onPrintTicket: (ServerAssignmentDto) -> Unit,
  onSavePdf: (Context, Uri, ServerAssignmentDto) -> Unit = { _, _, _ -> },
  onSharePdf: (ServerAssignmentDto) -> Unit = {},
  onPrintPdf: (Context, ServerAssignmentDto) -> Unit = { _, _ -> },
  onMessage: (String) -> Unit,
) {
  val context = LocalContext.current
  val savePdfLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/pdf"),
  ) { uri ->
    if (uri != null) onSavePdf(context, uri, assignment)
  }
  val btController = rememberBluetoothPrintController { permanentlyDenied ->
    onMessage(
      if (permanentlyDenied) {
        "Permiso de Bluetooth desactivado. Actívalo en Ajustes -> Aplicaciones para imprimir."
      } else {
        "Permiso de Bluetooth requerido para imprimir el ticket."
      }
    )
  }
  val preview = remember(assignment, config, products, stores, printerPaperWidthMm) {
    TicketPrinter.transferPreview(
      assignment = assignment,
      config = config,
      products = products,
      stores = stores,
      paperWidthMm = printerPaperWidthMm,
    )
  }
  val totalUnits = remember(assignment.items) { assignment.items.sumOf { it.quantity } }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Comprobante de Transferencia #${assignment.id}") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "Productos distintos: ${assignment.items.size} • Unidades: ${Formatters.formatQuantity(totalUnits)}",
          style = MaterialTheme.typography.bodySmall,
          fontWeight = FontWeight.SemiBold,
        )
        HorizontalDivider()
        Text(
          text = preview,
          style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
        )
        HorizontalDivider()
        Button(
          onClick = {
            btController.requestOrRun {
              onPrintTicket(assignment)
            }
          },
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("transfer_receipt_print_ticket"),
        ) {
          Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Imprimir ticket ($printerPaperWidthMm mm)")
        }
        OutlinedButton(
          onClick = { savePdfLauncher.launch("Nexo_Transferencia_${assignment.id}.pdf") },
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("transfer_receipt_save_pdf"),
        ) {
          Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Guardar PDF")
        }
        OutlinedButton(
          onClick = { onSharePdf(assignment) },
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("transfer_receipt_share_pdf"),
        ) {
          Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Compartir PDF")
        }
        OutlinedButton(
          onClick = { onPrintPdf(context, assignment) },
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("transfer_receipt_print_pdf"),
        ) {
          Icon(Icons.Outlined.Print, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Imprimir PDF")
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Cerrar") }
    },
  )
}

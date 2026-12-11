package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.Formatters
import com.example.core.ShiftBalanceEvaluation
import com.example.core.ShiftCuadreStatus
import com.example.core.buildShiftInconsistencies
import com.example.data.local.CashDenominationEntity
import com.example.data.local.ExpenseCategory
import com.example.data.local.PaymentMethod
import com.example.ui.theme.LocalNexoColors
import kotlin.math.abs

data class ShiftShrinkageCandidate(
  val productId: Long,
  val code: String,
  val name: String,
  val availableStock: Double,
)

private val SHARED_SHRINKAGE_REASONS = listOf(
  "MERMA" to "Merma",
  "DETERIORO" to "Deterioro",
  "RETIRO_DUENO" to "Retiro dueño",
  "CONSUMO_TRABAJADOR" to "Consumo trabajador",
  "ERROR_CONTEO" to "Error conteo",
)

@Composable
fun BillCounterSection(
  denominations: List<CashDenominationEntity>,
  counts: MutableMap<Long, Int>,
  currencySymbol: String,
  useBillCounter: Boolean,
  onToggleBillCounter: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        text = "Usar contador de billetes",
        modifier = Modifier.weight(1f),
        style = MaterialTheme.typography.bodyMedium,
      )
      Switch(
        checked = useBillCounter,
        onCheckedChange = onToggleBillCounter,
        modifier = Modifier.testTag("shift_bill_counter_switch"),
      )
    }
    if (useBillCounter) {
      if (denominations.isEmpty()) {
        Text(
          text = "No hay denominaciones activas para la moneda actual.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        denominations.forEach { d ->
          val q = counts[d.id] ?: 0
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(d.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
              Text(
                text = Formatters.formatMoney(d.valueCents * q.toLong(), currencySymbol),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            IconButton(
              onClick = { counts[d.id] = (q - 1).coerceAtLeast(0) },
              modifier = Modifier.size(48.dp),
            ) {
              Icon(Icons.Outlined.Remove, contentDescription = "Restar ${d.label}")
            }
            OutlinedTextField(
              value = if (q == 0) "" else q.toString(),
              onValueChange = { raw ->
                counts[d.id] = (raw.filter { it.isDigit() }.toIntOrNull() ?: 0).coerceIn(0, 99_999)
              },
              placeholder = { Text("0") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              singleLine = true,
              modifier = Modifier.width(68.dp),
            )
            IconButton(
              onClick = { counts[d.id] = q + 1 },
              modifier = Modifier.size(48.dp),
            ) {
              Icon(Icons.Outlined.Add, contentDescription = "Sumar ${d.label}")
            }
          }
        }
      }
    }
  }
}

@Composable
fun CuadreResultBanner(
  evaluation: ShiftBalanceEvaluation,
  currencySymbol: String,
  valuationLabel: String,
  missingUnits: Double,
  excessUnits: Double,
  registeredSalesCents: Long? = null,
  countedTotalMoneyCents: Long? = null,
  modifier: Modifier = Modifier,
) {
  val nexo = LocalNexoColors.current
  val hasUnitDiff = missingUnits > 0.0001 || excessUnits > 0.0001
  val inconsistencies = remember(
    evaluation.cashDiffCents,
    evaluation.transferDiffCents,
    missingUnits,
    excessUnits,
    evaluation.stockValueCents,
    currencySymbol,
  ) {
    buildShiftInconsistencies(
      cashDiffCents = evaluation.cashDiffCents,
      transferDiffCents = evaluation.transferDiffCents,
      missingUnits = missingUnits,
      excessUnits = excessUnits,
      stockValueCents = evaluation.stockValueCents,
      currencySymbol = currencySymbol,
    )
  }
  val isExact = evaluation.status == ShiftCuadreStatus.EXACT && inconsistencies.isEmpty()
  val isPhysicalCuadre = evaluation.status == ShiftCuadreStatus.COMPENSATED &&
    evaluation.isBalanced &&
    excessUnits <= 0.0001 &&
    abs(evaluation.netBalanceCents) <= 1L
  val containerColor = when {
    isExact || isPhysicalCuadre -> nexo.profitContainer
    evaluation.netBalanceCents < 0L -> nexo.lossContainer
    else -> nexo.warningContainer
  }
  val accentColor = when {
    isExact || isPhysicalCuadre -> nexo.profit
    evaluation.netBalanceCents < 0L -> nexo.loss
    else -> nexo.warning
  }
  val unregisteredMissingSalesCents = if (
    evaluation.isStockEvaluatedAtSalePrice &&
    excessUnits <= 0.0001 &&
    missingUnits > 0.0001 &&
    evaluation.stockValueCents < 0L
  ) {
    -evaluation.stockValueCents
  } else {
    0L
  }
  val recalculatedSalesCents = registeredSalesCents?.let { it + unregisteredMissingSalesCents }
  Card(
    shape = MaterialTheme.shapes.small,
    colors = CardDefaults.cardColors(containerColor = containerColor),
    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
    modifier = modifier.fillMaxWidth().testTag("cuadre_result_banner"),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Text(
        text = when {
          isExact -> "CUADRE EXACTO"
          isPhysicalCuadre && inconsistencies.isNotEmpty() -> "CUADRE NETO EN EQUILIBRIO (CON INCONSISTENCIAS)"
          isPhysicalCuadre -> "CUADRE POR CONTEO FÍSICO"
          evaluation.netBalanceCents < 0L -> "DESCUADRE: FALTANTE NETO ($valuationLabel)"
          evaluation.netBalanceCents > 0L -> "DESCUADRE: SOBRANTE NETO ($valuationLabel)"
          else -> "DESCUADRE EN CONTEO ($valuationLabel)"
        },
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = accentColor,
      )
      if (recalculatedSalesCents != null) {
        Text(
          text = if (unregisteredMissingSalesCents > 0L) {
            "Venta esperada recalculada: ${Formatters.formatMoney(recalculatedSalesCents, currencySymbol)} " +
              "(POS ${Formatters.formatMoney(registeredSalesCents, currencySymbol)} + faltante sin baja ${Formatters.formatMoney(unregisteredMissingSalesCents, currencySymbol)})"
          } else {
            "Venta esperada del turno: ${Formatters.formatMoney(recalculatedSalesCents, currencySymbol)}"
          },
          style = MaterialTheme.typography.bodySmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
      if (countedTotalMoneyCents != null) {
        Text(
          text = "Dinero contado total (Efectivo + Transf.): ${Formatters.formatMoney(countedTotalMoneyCents, currencySymbol)}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
      if (evaluation.reason.isNotBlank()) {
        Text(
          text = evaluation.reason,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
      if (inconsistencies.isNotEmpty()) {
        Text(
          text = "Inconsistencias registradas (${inconsistencies.size}):",
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.Bold,
          color = if (isPhysicalCuadre) nexo.warning else accentColor,
        )
        inconsistencies.forEach { inc ->
          Text(
            text = "• $inc",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
      Text(
        text = "Balance neto ($valuationLabel): ${Formatters.formatMoney(evaluation.netBalanceCents, currencySymbol, includeSign = true)}",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = accentColor,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InventoryCountToolbar(
  searchQuery: String,
  onSearchChange: (String) -> Unit,
  onSubmitExactSearch: (String) -> Unit,
  onOpenCameraScanner: () -> Unit,
  showAllProducts: Boolean,
  onToggleShowAll: (() -> Unit)?,
  totalProductsCount: Int,
  diffsCount: Int,
  showOnlyDiscrepancies: Boolean,
  onToggleOnlyDiscrepancies: () -> Unit,
  searchModifier: Modifier = Modifier,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedTextField(
      value = searchQuery,
      onValueChange = onSearchChange,
      label = { Text("Buscar producto ($totalProductsCount)") },
      placeholder = { Text("Pistola, cámara o código manual") },
      leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
      trailingIcon = { ClearTextButton(value = searchQuery, onClear = { onSearchChange("") }) },
      keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
      keyboardActions = KeyboardActions(
        onSearch = {
          val q = searchQuery.trim()
          if (q.isNotEmpty()) onSubmitExactSearch(q)
        },
      ),
      singleLine = true,
      modifier = searchModifier.fillMaxWidth(),
    )
    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
      maxItemsInEachRow = 2,
    ) {
      OutlinedButton(
        onClick = onOpenCameraScanner,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = Modifier.weight(1f).widthIn(min = 130.dp).heightIn(min = 48.dp).testTag("shift_camera_scan_button"),
      ) {
        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Escanear", fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
      }
      if (onToggleShowAll != null) {
        OutlinedButton(
          onClick = onToggleShowAll,
          shape = RoundedCornerShape(12.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
          modifier = Modifier.weight(1f).widthIn(min = 130.dp).heightIn(min = 48.dp).testTag("shift_toggle_all_products_button"),
        ) {
          Text(
            text = if (showAllProducts) "Ver menos (10)" else "Ver todos ($totalProductsCount)",
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
    if (diffsCount > 0) {
      FilterChip(
        selected = showOnlyDiscrepancies,
        onClick = onToggleOnlyDiscrepancies,
        label = { Text("Solo diferencias ($diffsCount)") },
        modifier = Modifier.testTag("shift_only_discrepancies_chip"),
      )
    }
  }
}

@Composable
fun ShiftQuickExpenseDialog(
  currencySymbol: String,
  isBusy: Boolean,
  onDismiss: () -> Unit,
  onSave: (category: ExpenseCategory, concept: String, amountCents: Long, method: PaymentMethod) -> Unit,
) {
  var concept by remember { mutableStateOf("") }
  var amountInput by remember { mutableStateOf("") }
  var method by remember { mutableStateOf(PaymentMethod.CASH) }
  var expenseError by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Gasto del turno") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = concept,
          onValueChange = { concept = it; expenseError = null },
          label = { Text("Concepto") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("shift_expense_concept_input"),
        )
        OutlinedTextField(
          value = amountInput,
          onValueChange = { amountInput = it; expenseError = null },
          label = { Text("Importe") },
          prefix = { Text(currencySymbol) },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("shift_expense_amount_input"),
        )
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(PaymentMethod.CASH, PaymentMethod.TRANSFER).forEach { m ->
            FilterChip(
              selected = method == m,
              onClick = { method = m },
              label = { Text(m.label) },
            )
          }
        }
        if (expenseError != null) {
          Text(expenseError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          val amount = Formatters.parseMoneyToCents(amountInput)
          if (concept.isBlank() || amount == null || amount <= 0L) {
            expenseError = "Ingresa un concepto e importe válidos."
          } else {
            onSave(ExpenseCategory.OTHER, concept.trim(), amount, method)
          }
        },
        enabled = !isBusy,
        modifier = Modifier.testTag("shift_expense_save_button"),
      ) { Text("Guardar") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
    },
  )
}

@Composable
fun ShiftQuickShrinkageDialog(
  candidates: List<ShiftShrinkageCandidate>,
  preselectedProductId: Long? = null,
  isBusy: Boolean,
  onDismiss: () -> Unit,
  onConfirm: (productId: Long, quantity: Double, reasonLabel: String) -> Unit,
) {
  var selected by remember(preselectedProductId, candidates) {
    mutableStateOf(
      candidates.firstOrNull { it.productId == preselectedProductId }
        ?: candidates.firstOrNull { it.availableStock > 0.0 }
        ?: candidates.firstOrNull()
    )
  }
  var pickerOpen by remember { mutableStateOf(false) }
  var pickerSearch by remember { mutableStateOf("") }
  var qtyInput by remember { mutableStateOf("1") }
  var reasonCode by remember { mutableStateOf(SHARED_SHRINKAGE_REASONS.first().first) }
  var noteInput by remember { mutableStateOf("") }
  var errorMsg by remember { mutableStateOf<String?>(null) }

  val filtered = remember(candidates, pickerSearch) {
    val q = pickerSearch.trim().lowercase()
    if (q.isEmpty()) candidates else candidates.filter {
      it.name.lowercase().contains(q) || it.code.lowercase().contains(q)
    }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Merma / baja en tienda") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = selected?.let { "${it.name} • ${it.code} (${Formatters.formatQuantity(it.availableStock)})" }
            ?: "Seleccionar producto",
          onValueChange = {},
          readOnly = true,
          label = { Text("Producto") },
          trailingIcon = {
            TextButton(onClick = { pickerOpen = !pickerOpen }) {
              Text(if (pickerOpen) "Listo" else "Cambiar")
            }
          },
          modifier = Modifier.fillMaxWidth().clickable { pickerOpen = !pickerOpen },
        )

        if (pickerOpen) {
          OutlinedTextField(
            value = pickerSearch,
            onValueChange = { pickerSearch = it },
            placeholder = { Text("Filtrar producto...") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = { ClearTextButton(value = pickerSearch, onClear = { pickerSearch = "" }) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 170.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            items(filtered, key = { "srv_pick_wo_${it.productId}" }) { item ->
              Card(
                onClick = {
                  selected = item
                  pickerOpen = false
                  pickerSearch = ""
                  errorMsg = null
                },
                colors = CardDefaults.cardColors(
                  containerColor = if (selected?.productId == item.productId) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                  } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                  },
                ),
              ) {
                Text(
                  text = "${item.name} • ${item.code} (${Formatters.formatQuantity(item.availableStock)})",
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                )
              }
            }
          }
        }

        OutlinedTextField(
          value = qtyInput,
          onValueChange = { qtyInput = it; errorMsg = null },
          label = { Text("Cantidad de merma") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("shift_shrinkage_qty_input"),
        )

        Text("Motivo:", style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          SHARED_SHRINKAGE_REASONS.forEach { (code, label) ->
            FilterChip(
              selected = reasonCode == code,
              onClick = { reasonCode = code },
              label = { Text(label) },
            )
          }
        }

        OutlinedTextField(
          value = noteInput,
          onValueChange = { noteInput = it },
          label = { Text("Detalle (opcional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        if (errorMsg != null) {
          Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val target = selected
          val qty = Formatters.parseQuantity(qtyInput)
          when {
            target == null -> errorMsg = "Selecciona un producto."
            qty == null || qty <= 0.0 -> errorMsg = "Ingresa una cantidad mayor a cero."
            qty > target.availableStock + 0.0001 ->
              errorMsg = "Supera lo disponible (${Formatters.formatQuantity(target.availableStock)})."
            else -> {
              val label = SHARED_SHRINKAGE_REASONS.firstOrNull { it.first == reasonCode }?.second ?: "Merma"
              val fullReason = if (noteInput.isBlank()) label else "$label - ${noteInput.trim()}"
              onConfirm(target.productId, qty, fullReason)
            }
          }
        },
        enabled = !isBusy,
        modifier = Modifier.testTag("shift_shrinkage_save_button"),
      ) { Text("Registrar merma") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
    },
  )
}

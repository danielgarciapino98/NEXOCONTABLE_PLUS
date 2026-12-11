package com.example.core

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import com.example.data.local.BusinessConfigEntity
import com.example.data.local.CashMovementEntity
import com.example.data.local.CashMovementType
import com.example.data.local.ExpenseEntity
import com.example.data.local.InventoryMovementEntity
import com.example.data.local.MovementType
import com.example.data.local.PaymentMethod
import com.example.data.local.PrinterTextEncoding
import com.example.data.local.ProductEntity
import com.example.data.local.PurchaseWithItems
import com.example.data.local.SaleWithItems
import com.example.data.local.WorkShiftEntity
import com.example.data.remote.ServerAssignmentDto
import com.example.data.remote.ServerShiftAuditPreviewDto
import com.example.data.remote.ServerStoreDto
import com.example.data.remote.ServerStoreShiftDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

data class PartialCutLine(
  val id: String,
  val productCode: String,
  val productName: String,
  val quantity: Double,
  val unitPriceCents: Long,
) {
  val lineTotalCents: Long get() = (quantity * unitPriceCents.toDouble()).roundToLong()
}

data class PartialCutDraft(
  val percent: Double,
  val realSalesTotalCents: Long,
  val lines: List<PartialCutLine>,
  val cashSalesCents: Long,
  val transferSalesCents: Long,
  val cardSalesCents: Long,
  val notes: String = "",
) {
  val totalCents: Long
    get() = if (lines.isNotEmpty()) {
      lines.sumOf { it.lineTotalCents }
    } else {
      cashSalesCents + transferSalesCents + cardSalesCents
    }
}

/** Impresión ESC/POS sobre impresora Bluetooth SPP clásica (58 mm / 80 mm). */
class TicketPrinter(
  private val macAddress: String?,
  private val paperWidthMm: Int = 58,
  private val encoding: PrinterTextEncoding = PrinterTextEncoding.PC858,
) {

  private val columns: Int = columnsForWidth(paperWidthMm)

  companion object {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private val PC858_CHAR_MAP: Map<Char, Byte> = mapOf(
      'á' to 0xA0.toByte(),
      'é' to 0x82.toByte(),
      'í' to 0xA1.toByte(),
      'ó' to 0xA2.toByte(),
      'ú' to 0xA3.toByte(),
      'Á' to 0xB5.toByte(),
      'É' to 0x90.toByte(),
      'Í' to 0xD6.toByte(),
      'Ó' to 0xE0.toByte(),
      'Ú' to 0xE9.toByte(),
      'ñ' to 0xA4.toByte(),
      'Ñ' to 0xA5.toByte(),
      'ü' to 0x81.toByte(),
      'Ü' to 0x9A.toByte(),
      '¿' to 0xA8.toByte(),
      '¡' to 0xAD.toByte(),
      '€' to 0xD5.toByte(),
      '°' to 0xF8.toByte(),
      'º' to 0xA7.toByte(),
      'ª' to 0xA6.toByte(),
      '•' to '*'.code.toByte(),
    )

    private val PC850_CHAR_MAP: Map<Char, Byte> = mapOf(
      'á' to 0xA0.toByte(),
      'é' to 0x82.toByte(),
      'í' to 0xA1.toByte(),
      'ó' to 0xA2.toByte(),
      'ú' to 0xA3.toByte(),
      'Á' to 0xB5.toByte(),
      'É' to 0x90.toByte(),
      'Í' to 0xD6.toByte(),
      'Ó' to 0xE0.toByte(),
      'Ú' to 0xE9.toByte(),
      'ñ' to 0xA4.toByte(),
      'Ñ' to 0xA5.toByte(),
      'ü' to 0x81.toByte(),
      'Ü' to 0x9A.toByte(),
      '¿' to 0xA8.toByte(),
      '¡' to 0xAD.toByte(),
      '€' to 'E'.code.toByte(),
      '°' to 0xF8.toByte(),
      'º' to 0xA7.toByte(),
      'ª' to 0xA6.toByte(),
      '•' to '*'.code.toByte(),
    )

    private val WPC1252_CHAR_MAP: Map<Char, Byte> = mapOf(
      'á' to 0xE1.toByte(),
      'é' to 0xE9.toByte(),
      'í' to 0xED.toByte(),
      'ó' to 0xF3.toByte(),
      'ú' to 0xFA.toByte(),
      'Á' to 0xC1.toByte(),
      'É' to 0xC9.toByte(),
      'Í' to 0xCD.toByte(),
      'Ó' to 0xD3.toByte(),
      'Ú' to 0xDA.toByte(),
      'ñ' to 0xF1.toByte(),
      'Ñ' to 0xD1.toByte(),
      'ü' to 0xFC.toByte(),
      'Ü' to 0xDC.toByte(),
      '¿' to 0xBF.toByte(),
      '¡' to 0xA1.toByte(),
      '€' to 0x80.toByte(),
      '°' to 0xB0.toByte(),
      'º' to 0xBA.toByte(),
      'ª' to 0xAA.toByte(),
      '•' to '*'.code.toByte(),
    )

    fun escPosSelectCodePage(encoding: PrinterTextEncoding): ByteArray {
      return when (encoding) {
        PrinterTextEncoding.UTF8 -> byteArrayOf(0x1C, 0x2E) // FS . desactiva modo multibyte asiático sin cambiar tabla
        else -> byteArrayOf(0x1B, 0x74, encoding.escTCode.toByte())
      }
    }

    fun stripSpanishAccents(text: String): String {
      val replaced = text
        .replace('ñ', 'n')
        .replace('Ñ', 'N')
        .replace('¿', '?')
        .replace('¡', '!')
        .replace('•', '*')
        .replace('°', 'o')
        .replace('º', 'o')
        .replace('ª', 'a')
      val decomposed = Normalizer.normalize(replaced, Normalizer.Form.NFD)
      return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    fun encodeLineBytes(text: String, encoding: PrinterTextEncoding): ByteArray {
      if (encoding == PrinterTextEncoding.ASCII) {
        val clean = stripSpanishAccents(text)
        return ByteArray(clean.length) { i ->
          val code = clean[i].code
          if (code in 0x20..0x7E) code.toByte() else '?'.code.toByte()
        }
      }
      if (encoding == PrinterTextEncoding.UTF8) {
        return text.replace('•', '*').toByteArray(StandardCharsets.UTF_8)
      }
      val table = when (encoding) {
        PrinterTextEncoding.WPC1252 -> WPC1252_CHAR_MAP
        PrinterTextEncoding.PC850 -> PC850_CHAR_MAP
        else -> PC858_CHAR_MAP
      }
      val out = ArrayList<Byte>(text.length)
      for (ch in text) {
        val code = ch.code
        when {
          code in 0x20..0x7E -> out += code.toByte()
          table.containsKey(ch) -> out += table.getValue(ch)
          else -> {
            val fallback = stripSpanishAccents(ch.toString())
            for (fc in fallback) {
              val fCode = fc.code
              out += if (fCode in 0x20..0x7E) fCode.toByte() else '?'.code.toByte()
            }
          }
        }
      }
      return out.toByteArray()
    }

    fun columnsForWidth(paperWidthMm: Int): Int = if (paperWidthMm >= 80) 48 else 32

    fun separator(cols: Int = 32): String = "-".repeat(cols.coerceAtLeast(16))

    fun formatRow(left: String, right: String, cols: Int = 32): List<String> {
      val cleanLeft = left.trim()
      val cleanRight = right.trim()
      if (cleanRight.isEmpty()) return wrapLine(cleanLeft, cols)
      if (cleanLeft.length + 1 + cleanRight.length <= cols) {
        val spaces = (cols - cleanLeft.length - cleanRight.length).coerceAtLeast(1)
        return listOf(cleanLeft + " ".repeat(spaces) + cleanRight)
      }
      val wrapped = wrapLine(cleanLeft, cols).toMutableList()
      if (cleanRight.length <= cols) {
        wrapped += " ".repeat(cols - cleanRight.length) + cleanRight
      } else {
        wrapped += wrapLine(cleanRight, cols)
      }
      return wrapped
    }

    fun wrapLine(text: String, cols: Int = 32): List<String> {
      val width = cols.coerceAtLeast(16)
      if (text.isEmpty()) return listOf("")
      if (text.length <= width) return listOf(text)
      val out = mutableListOf<String>()
      var remaining = text
      while (remaining.length > width) {
        val slice = remaining.substring(0, width)
        val breakAt = slice.lastIndexOf(' ').takeIf { it > width / 3 } ?: width
        out += remaining.substring(0, breakAt).trimEnd()
        remaining = remaining.substring(breakAt).trimStart()
      }
      if (remaining.isNotEmpty()) out += remaining
      return out
    }

    fun testPreview(config: BusinessConfigEntity, paperWidthMm: Int = 58): String {
      val cols = columnsForWidth(paperWidthMm)
      return buildString {
        wrapLine(config.businessName, cols).forEach { appendLine(it) }
        appendLine("Prueba de impresión (${if (paperWidthMm >= 80) "80 mm" else "58 mm"})")
        appendLine("Nexo Contable Pro • $cols columnas")
        appendLine("Acentos: áéíóú ÁÉÍÓÚ ñÑ üÜ ¿¡")
        appendLine(separator(cols))
        formatRow("Ejemplo monto:", Formatters.formatMoney(123456789L, config.currencySymbol), cols).forEach { appendLine(it) }
        appendLine(separator(cols))
      }
    }

    private data class AggregatedSoldItem(
      val id: String,
      val code: String,
      val name: String,
      val unitPriceCents: Long,
      val realQty: Double,
    )

    fun buildScaledSalesCutDraft(
      shiftSales: List<SaleWithItems>,
      percent: Double,
    ): PartialCutDraft {
      val clampedPct = percent.coerceIn(1.0, 100.0)
      val factor = clampedPct / 100.0

      val realSalesTotalCents = shiftSales.sumOf { it.sale.netTotalCents }
      val realCashCents = shiftSales
        .filter { it.sale.paymentMethod == PaymentMethod.CASH.label }
        .sumOf { it.sale.netTotalCents }
      val realTransferCents = shiftSales
        .filter {
          it.sale.paymentMethod == PaymentMethod.TRANSFER.label ||
            it.sale.paymentMethod == PaymentMethod.TRANSFERMOVIL.label
        }
        .sumOf { it.sale.netTotalCents }
      val realCardCents = shiftSales
        .filter { it.sale.paymentMethod == PaymentMethod.CARD.label }
        .sumOf { it.sale.netTotalCents }

      val grouped = linkedMapOf<String, AggregatedSoldItem>()
      for (saleWithItems in shiftSales) {
        for (item in saleWithItems.items) {
          val netQty = (item.quantity - item.returnedQuantity).coerceAtLeast(0.0)
          if (netQty <= 0.0001) continue
          val key = "${item.productId}_${item.unitPriceCents}"
          val prev = grouped[key]
          grouped[key] = if (prev == null) {
            AggregatedSoldItem(
              id = key,
              code = item.productCodeSnapshot,
              name = item.productNameSnapshot,
              unitPriceCents = item.unitPriceCents,
              realQty = netQty,
            )
          } else {
            prev.copy(realQty = prev.realQty + netQty)
          }
        }
      }

      val candidates = grouped.values.toList()
      if (candidates.isEmpty() || realSalesTotalCents <= 0L) {
        return PartialCutDraft(
          percent = clampedPct,
          realSalesTotalCents = realSalesTotalCents,
          lines = emptyList(),
          cashSalesCents = (realCashCents * factor).roundToLong(),
          transferSalesCents = (realTransferCents * factor).roundToLong(),
          cardSalesCents = (realCardCents * factor).roundToLong(),
        )
      }

      val scaledLines = if (clampedPct >= 99.99) {
        candidates.map { c ->
          PartialCutLine(
            id = c.id,
            productCode = c.code,
            productName = c.name,
            quantity = c.realQty,
            unitPriceCents = c.unitPriceCents,
          )
        }
      } else {
        val targetCents = (realSalesTotalCents.toDouble() * factor).roundToLong()
        val workingQtys = DoubleArray(candidates.size) { idx ->
          val c = candidates[idx]
          val raw = c.realQty * factor
          val isWholeUnit = abs(c.realQty - c.realQty.roundToLong().toDouble()) < 0.001
          if (isWholeUnit) floor(raw) else ((raw * 100.0).roundToLong() / 100.0)
        }

        fun currentSum(): Long {
          var s = 0L
          for (i in candidates.indices) {
            s += (workingQtys[i] * candidates[i].unitPriceCents.toDouble()).roundToLong()
          }
          return s
        }

        // Greedy pass to bring sum as close as possible to targetCents without exceeding realQty
        var bestSum = currentSum()
        if (bestSum < targetCents) {
          val orderByPriceDesc = candidates.indices.sortedByDescending { candidates[it].unitPriceCents }
          for (idx in orderByPriceDesc) {
            val c = candidates[idx]
            val step = if (abs(c.realQty - c.realQty.roundToLong().toDouble()) < 0.001) 1.0 else 0.5
            while (workingQtys[idx] + step <= c.realQty + 0.0001) {
              val nextTotal = bestSum + (step * c.unitPriceCents.toDouble()).roundToLong()
              if (abs(nextTotal - targetCents) <= abs(bestSum - targetCents)) {
                workingQtys[idx] += step
                bestSum = nextTotal
              } else {
                break
              }
            }
          }
        }

        val picked = candidates.indices.mapNotNull { idx ->
          val q = workingQtys[idx]
          if (q <= 0.0001) null
          else {
            val c = candidates[idx]
            PartialCutLine(
              id = c.id,
              productCode = c.code,
              productName = c.name,
              quantity = q,
              unitPriceCents = c.unitPriceCents,
            )
          }
        }
        if (picked.isEmpty()) {
          val closest = candidates.minByOrNull { abs(it.unitPriceCents - targetCents) } ?: candidates.first()
          val q = if (closest.realQty >= 1.0) 1.0 else closest.realQty
          listOf(
            PartialCutLine(
              id = closest.id,
              productCode = closest.code,
              productName = closest.name,
              quantity = q,
              unitPriceCents = closest.unitPriceCents,
            )
          )
        } else {
          picked
        }
      }

      val draftTotal = scaledLines.sumOf { it.lineTotalCents }
      val realPaymentSum = (realCashCents + realTransferCents + realCardCents).coerceAtLeast(1L)
      val scaledCash = (draftTotal.toDouble() * (realCashCents.toDouble() / realPaymentSum.toDouble())).roundToLong()
      val scaledTransfer = (draftTotal.toDouble() * (realTransferCents.toDouble() / realPaymentSum.toDouble())).roundToLong()
      val scaledCard = (draftTotal - scaledCash - scaledTransfer).coerceAtLeast(0L)

      return PartialCutDraft(
        percent = clampedPct,
        realSalesTotalCents = realSalesTotalCents,
        lines = scaledLines,
        cashSalesCents = scaledCash,
        transferSalesCents = scaledTransfer,
        cardSalesCents = scaledCard,
      )
    }

    fun partialSalesCutPreview(
      draft: PartialCutDraft,
      shift: WorkShiftEntity?,
      config: BusinessConfigEntity,
      paperWidthMm: Int = 58,
      timestampMs: Long = System.currentTimeMillis(),
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val sym = config.currencySymbol
      val out = mutableListOf<String>()
      out += wrapLine(config.businessName, cols)
      out += "CORTE DE VENTAS"
      if (shift != null) {
        out += wrapLine("Turno #${shift.id} • ${shift.username}", cols)
      }
      out += wrapLine("Fecha: ${Formatters.formatDateTime(timestampMs, config.dateFormatPattern)}", cols)
      out += separator(cols)
      if (draft.lines.isEmpty()) {
        out += "Sin productos en este corte."
      } else {
        draft.lines.forEach { line ->
          out += wrapLine("${line.productCode} ${line.productName}", cols)
          out += formatRow(
            "  ${Formatters.formatQuantity(line.quantity)} x ${Formatters.formatMoney(line.unitPriceCents, sym)}",
            Formatters.formatMoney(line.lineTotalCents, sym),
            cols,
          )
        }
      }
      out += separator(cols)
      out += formatRow("TOTAL CORTE:", Formatters.formatMoney(draft.totalCents, sym), cols)
      if (draft.cashSalesCents > 0L) {
        out += formatRow("  Efectivo:", Formatters.formatMoney(draft.cashSalesCents, sym), cols)
      }
      if (draft.transferSalesCents > 0L) {
        out += formatRow("  Transferencia:", Formatters.formatMoney(draft.transferSalesCents, sym), cols)
      }
      if (draft.cardSalesCents > 0L) {
        out += formatRow("  Tarjeta:", Formatters.formatMoney(draft.cardSalesCents, sym), cols)
      }
      if (draft.notes.isNotBlank()) {
        out += wrapLine("Notas: ${draft.notes}", cols)
      }
      out += separator(cols)
      return out.joinToString("\n")
    }

    fun inventoryStockPreview(
      products: List<ProductEntity>,
      config: BusinessConfigEntity,
      paperWidthMm: Int = 58,
      timestampMs: Long = System.currentTimeMillis(),
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val sym = config.currencySymbol
      val useCost = config.inventoryValuationMethod == "COST_PRICE"
      val valLabel = if (useCost) "Costo" else "P. venta"
      val available = products
        .filter { it.isActive && it.stock > 0.0 }
        .sortedBy { it.name.lowercase() }

      val totalUnits = available.sumOf { it.stock }
      val totalValCents = available.sumOf { p ->
        val unitVal = if (useCost) p.costPriceCents else p.salePriceCents
        (p.stock * unitVal.toDouble()).roundToLong()
      }

      val out = mutableListOf<String>()
      out += wrapLine(config.businessName, cols)
      out += "INVENTARIO DISPONIBLE"
      out += wrapLine("Fecha: ${Formatters.formatDateTime(timestampMs, config.dateFormatPattern)}", cols)
      out += wrapLine("Criterio: $valLabel (stock > 0)", cols)
      out += separator(cols)
      if (available.isEmpty()) {
        out += "Sin productos con stock > 0."
      } else {
        available.forEach { p ->
          val unitVal = if (useCost) p.costPriceCents else p.salePriceCents
          val lineVal = (p.stock * unitVal.toDouble()).roundToLong()
          out += wrapLine("${p.code} ${p.name}", cols)
          out += formatRow(
            "  ${Formatters.formatQuantity(p.stock)} x ${Formatters.formatMoney(unitVal, sym)}",
            Formatters.formatMoney(lineVal, sym),
            cols,
          )
        }
        out += separator(cols)
        out += formatRow("Productos:", "${available.size}", cols)
        out += formatRow("Unidades totales:", Formatters.formatQuantity(totalUnits), cols)
        out += formatRow("TOTAL ($valLabel):", Formatters.formatMoney(totalValCents, sym), cols)
      }
      out += separator(cols)
      return out.joinToString("\n")
    }

    fun shiftPreview(
      shift: WorkShiftEntity,
      symbol: String,
      dateFormat: String,
      paperWidthMm: Int = 58,
      businessName: String = "",
      sales: List<SaleWithItems> = emptyList(),
      purchases: List<PurchaseWithItems> = emptyList(),
      expenses: List<ExpenseEntity> = emptyList(),
      writeOffMovements: List<InventoryMovementEntity> = emptyList(),
      lowStockProducts: List<ProductEntity> = emptyList(),
      cashMovements: List<CashMovementEntity> = emptyList(),
      valuationMethod: String = "SALE_PRICE",
      products: List<ProductEntity> = emptyList(),
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val lines = mutableListOf<String>()
      if (businessName.isNotBlank()) lines += wrapLine(businessName, cols)
      lines += "CIERRE DE TURNO #${shift.id}"
      lines += wrapLine("Usuario: ${shift.username}", cols)
      lines += wrapLine("Abierto: ${Formatters.formatDateTime(shift.openedAt, dateFormat)}", cols)
      shift.closedAt?.let { lines += wrapLine("Cerrado: ${Formatters.formatDateTime(it, dateFormat)}", cols) }
      lines += separator(cols)

      val json = runCatching { JSONObject(shift.summaryJson) }.getOrNull()
      val effectiveValuation = json?.optString("valuationMethod")?.takeIf { it.isNotBlank() } ?: valuationMethod
      val useSaleValuation = effectiveValuation != "COST_PRICE"
      val valLabel = if (useSaleValuation) "P. venta" else "Costo"
      val productMap = products.associateBy { it.id }

      val shiftSales = sales.filter { it.sale.shiftId == shift.id }
      val shiftPurchases = purchases.filter { it.purchase.shiftId == shift.id }
      val shiftExpenses = expenses.filter { it.shiftId == shift.id }
      val shiftCash = cashMovements.filter { it.shiftId == shift.id }

      val salesCash = json?.optLong("salesCashCents", -1L)?.takeIf { it >= 0L }
        ?: shiftSales.filter { it.sale.paymentMethod == PaymentMethod.CASH.label }.sumOf { it.sale.totalCents }
      val salesTransfer = json?.optLong("salesTransferCents", -1L)?.takeIf { it >= 0L }
        ?: shiftSales.filter { it.sale.paymentMethod == PaymentMethod.TRANSFER.label }.sumOf { it.sale.totalCents }
      val salesTm = json?.optLong("salesTransfermovilCents", -1L)?.takeIf { it >= 0L }
        ?: shiftSales.filter { it.sale.paymentMethod == PaymentMethod.TRANSFERMOVIL.label }.sumOf { it.sale.totalCents }
      val salesCard = json?.optLong("salesCardCents", -1L)?.takeIf { it >= 0L }
        ?: shiftSales.filter { it.sale.paymentMethod == PaymentMethod.CARD.label }.sumOf { it.sale.totalCents }
      val totalDigital = salesTransfer + salesTm
      val totalSalesAll = salesCash + totalDigital + salesCard
      val salesCount = json?.optInt("salesCount", -1)?.takeIf { it >= 0 } ?: shiftSales.size

      val expensesTotal = json?.optLong("expensesCents", -1L)?.takeIf { it >= 0L }
        ?: shiftExpenses.sumOf { it.amountCents }
      val expensesCash = json?.optLong("expensesCashCents", -1L)?.takeIf { it >= 0L }
        ?: shiftExpenses.filter { it.paymentMethod == PaymentMethod.CASH.label }.sumOf { it.amountCents }
      val expensesCount = json?.optInt("expensesCount", -1)?.takeIf { it >= 0 } ?: shiftExpenses.size

      val entriesCount = json?.optInt("entriesCount", -1)?.takeIf { it >= 0 } ?: shiftPurchases.size
      val entriesTotal = json?.optLong("entriesTotalCents", -1L)?.takeIf { it >= 0L }
        ?: shiftPurchases.sumOf { it.purchase.totalCents }
      val purchaseCash = json?.optLong("purchasePaymentsCents", 0L) ?: 0L
      val returnsCash = json?.optLong("returnsCashCents", -1L)?.takeIf { it >= 0L }
        ?: shiftCash.filter {
          it.type == CashMovementType.SALE_RETURN && it.paymentChannel == PaymentMethod.CASH.label
        }.sumOf { it.amountCents }
      val returnsTransfer = json?.optLong("returnsTransferCents", -1L)?.takeIf { it >= 0L }
        ?: shiftCash.filter {
          it.type == CashMovementType.SALE_RETURN && (
            it.paymentChannel == PaymentMethod.TRANSFER.label ||
              it.paymentChannel == PaymentMethod.TRANSFERMOVIL.label
            )
        }.sumOf { it.amountCents }
      val manualIn = json?.optLong("manualInCents", 0L) ?: 0L
      val manualOut = json?.optLong("manualOutCents", 0L) ?: 0L

      val expectedTransf = json?.optLong("transfersCents", totalDigital - returnsTransfer)
        ?: (totalDigital - returnsTransfer)
      val reportedTransf = json?.optLong("reportedTransferCents", 0L) ?: 0L
      val transferDiff = json?.optLong("transferDifferenceCents", reportedTransf - expectedTransf)
        ?: (reportedTransf - expectedTransf)

      val expectedCash = shift.expectedCashCents ?: 0L
      val countedCash = shift.countedCashCents ?: 0L
      val cashDiff = shift.differenceCents ?: (countedCash - expectedCash)
      val writeOffCents = json?.optLong("writeOffCents", 0L) ?: 0L
      val stockDiffCents = json?.optLong("stockDifferenceCents", 0L) ?: 0L

      lines += formatRow("Fondo inicial:", Formatters.formatMoney(shift.openingCashCents, symbol), cols)
      lines += formatRow("Total ventas ($salesCount):", Formatters.formatMoney(totalSalesAll, symbol), cols)
      lines += formatRow("  Efectivo:", Formatters.formatMoney(salesCash, symbol), cols)
      if (totalDigital > 0L || reportedTransf > 0L) {
        lines += formatRow("  Transf./TM sist.:", Formatters.formatMoney(expectedTransf, symbol), cols)
        lines += formatRow("  Transf. report.:", Formatters.formatMoney(reportedTransf, symbol), cols)
      }
      if (salesCard > 0L) {
        lines += formatRow("  Tarjeta:", Formatters.formatMoney(salesCard, symbol), cols)
      }
      if (returnsCash > 0L) {
        lines += formatRow("Devoluciones ef.:", "-${Formatters.formatMoney(returnsCash, symbol)}", cols)
      }
      if (returnsTransfer > 0L) {
        lines += formatRow("Devol. transf.:", "-${Formatters.formatMoney(returnsTransfer, symbol)}", cols)
      }
      lines += formatRow("Entradas turno ($entriesCount):", Formatters.formatMoney(entriesTotal, symbol), cols)
      if (purchaseCash > 0L) {
        lines += formatRow("  Pagos efect.:", Formatters.formatMoney(purchaseCash, symbol), cols)
      }
      lines += formatRow("Gastos turno ($expensesCount):", Formatters.formatMoney(expensesTotal, symbol), cols)
      if (expensesCash != expensesTotal) {
        lines += formatRow("  Gastos efect.:", Formatters.formatMoney(expensesCash, symbol), cols)
      }
      shiftExpenses.forEach { exp ->
        lines += formatRow("  • ${exp.concept}", Formatters.formatMoney(exp.amountCents, symbol), cols)
        lines += wrapLine("    ${exp.category} • ${exp.paymentMethod}", cols)
      }
      if (manualIn > 0L) lines += formatRow("Entradas caja:", Formatters.formatMoney(manualIn, symbol), cols)
      if (manualOut > 0L) lines += formatRow("Salidas caja:", Formatters.formatMoney(manualOut, symbol), cols)

      lines += separator(cols)
      val writeOffDetailsJson = json?.optJSONArray("writeOffDetails")
      val liveWriteOffs = writeOffMovements.filter { mv ->
        mv.quantityDelta < 0.0 && (
          (mv.referenceType == "CUADRE_TURNO" && mv.referenceId == shift.id) ||
            ((mv.type == MovementType.LOSS || mv.type == MovementType.DAMAGED) &&
              mv.timestamp >= shift.openedAt && (shift.closedAt == null || mv.timestamp <= shift.closedAt))
          )
      }
      if (writeOffDetailsJson != null && writeOffDetailsJson.length() > 0) {
        lines += formatRow("Bajas ($valLabel):", "-${Formatters.formatMoney(writeOffCents, symbol)}", cols)
        for (i in 0 until writeOffDetailsJson.length()) {
          val o = writeOffDetailsJson.optJSONObject(i) ?: continue
          val name = o.optString("name", o.optString("code", ""))
          val qty = Formatters.formatQuantity(o.optDouble("qty", 0.0))
          val reason = o.optString("reason", "")
          val valued = o.optLong("valueCents", o.optLong("costCents", 0L))
          lines += formatRow("  -$qty $name", Formatters.formatMoney(valued, symbol), cols)
          if (reason.isNotBlank()) lines += wrapLine("    Motivo: $reason", cols)
        }
      } else if (liveWriteOffs.isNotEmpty() || writeOffCents > 0L) {
        fun mvValuedCents(mv: InventoryMovementEntity): Long {
          val unitVal = if (useSaleValuation) {
            productMap[mv.productId]?.salePriceCents ?: mv.unitCostCents
          } else {
            mv.unitCostCents
          }
          return (-mv.quantityDelta * unitVal.toDouble()).roundToLong()
        }
        val computedWriteOffCents = if (writeOffCents > 0L) writeOffCents else liveWriteOffs.sumOf(::mvValuedCents)
        lines += formatRow("Bajas ($valLabel):", "-${Formatters.formatMoney(computedWriteOffCents, symbol)}", cols)
        liveWriteOffs.forEach { mv ->
          val qty = Formatters.formatQuantity(-mv.quantityDelta)
          val valStr = Formatters.formatMoney(mvValuedCents(mv), symbol)
          lines += formatRow("  -$qty ${mv.productNameSnapshot}", valStr, cols)
          if (mv.reason.isNotBlank()) lines += wrapLine("    Motivo: ${mv.reason}", cols)
        }
      } else {
        lines += formatRow("Bajas / Mermas:", "Sin registros", cols)
      }

      if (stockDiffCents != 0L) {
        lines += formatRow("Dif. conteo ($valLabel):", Formatters.formatMoney(stockDiffCents, symbol, includeSign = true), cols)
      }

      val lowStockJson: JSONArray? = json?.optJSONArray("lowStockProducts")
      if (shift.closedAt != null && lowStockJson != null) {
        if (lowStockJson.length() > 0) {
          lines += "Stock bajo nuevo (${lowStockJson.length()}):"
          for (i in 0 until lowStockJson.length()) {
            val o = lowStockJson.optJSONObject(i) ?: continue
            val name = o.optString("name", o.optString("code", ""))
            val stVal = o.optDouble("stock", 0.0)
            val st = Formatters.formatQuantity(stVal)
            val min = Formatters.formatQuantity(o.optDouble("minStock", 0.0))
            val tag = if (stVal <= 0.0) " [0]" else ""
            lines += formatRow("  $name$tag", "$st/$min", cols)
          }
        } else {
          lines += "Stock bajo nuevo: Ninguno"
        }
      } else if (lowStockProducts.isNotEmpty()) {
        lines += "Stock bajo al cierre (${lowStockProducts.size}):"
        lowStockProducts.forEach { p ->
          val tag = if (p.stock <= 0.0) " [0]" else ""
          lines += formatRow("  ${p.name}$tag", "${Formatters.formatQuantity(p.stock)}/${Formatters.formatQuantity(p.minStock)}", cols)
        }
      } else {
        lines += "Stock bajo al cierre: Ninguno"
      }

      val excessUnitsStored = json?.optDouble("excessUnits", 0.0) ?: 0.0
      val missingUnitsStored = json?.optDouble("missingUnits", 0.0) ?: 0.0
      val cuadreEval = evaluateShiftCuadre(
        cashDiffCents = cashDiff,
        transferDiffCents = transferDiff,
        stockValueCents = stockDiffCents,
        valuationMethod = effectiveValuation,
        excessUnits = excessUnitsStored,
        missingUnits = missingUnitsStored,
      )

      lines += separator(cols)
      lines += formatRow("Efectivo esperado:", Formatters.formatMoney(expectedCash, symbol), cols)
      lines += formatRow("Efectivo recogido:", Formatters.formatMoney(countedCash, symbol), cols)
      lines += formatRow("Dif. efectivo:", Formatters.formatMoney(cashDiff, symbol, includeSign = true), cols)
      if (totalDigital > 0L || reportedTransf > 0L) {
        lines += formatRow("Dif. transfer.:", Formatters.formatMoney(transferDiff, symbol, includeSign = true), cols)
      }

      val statusSummary = buildList {
        when {
          cashDiff == 0L -> add("Efectivo CUADRADO")
          cashDiff < 0L -> add("FALTANTE EFECT.: ${Formatters.formatMoney(-cashDiff, symbol)}")
          else -> add("SOBRANTE EFECT.: +${Formatters.formatMoney(cashDiff, symbol)}")
        }
        if (transferDiff < 0L) add("FALTANTE TRANSF.: ${Formatters.formatMoney(-transferDiff, symbol)}")
        else if (transferDiff > 0L) add("SOBRANTE TRANSF.: +${Formatters.formatMoney(transferDiff, symbol)}")
        if (missingUnitsStored > 0.0001) add("FALTANTE MERC.: ${Formatters.formatQuantity(missingUnitsStored)} u.")
        if (excessUnitsStored > 0.0001) add("SOBRANTE MERC.: +${Formatters.formatQuantity(excessUnitsStored)} u.")
        if (stockDiffCents < 0L) add("VAL. FALT. MERC.: ${Formatters.formatMoney(-stockDiffCents, symbol)}")
        else if (stockDiffCents > 0L) add("VAL. SOBR. MERC.: +${Formatters.formatMoney(stockDiffCents, symbol)}")
      }
      lines += separator(cols)
      if (cuadreEval.status == ShiftCuadreStatus.EXACT) {
        lines += "RESULTADO: TURNO CUADRADO"
      } else if (cuadreEval.status == ShiftCuadreStatus.COMPENSATED) {
        lines += "RESULTADO: CUADRE POR CONTEO FISICO"
        if (missingUnitsStored > 0.0001) {
          lines += wrapLine("Salida sin POS: ${Formatters.formatQuantity(missingUnitsStored)} u. (${Formatters.formatMoney(-stockDiffCents, symbol)})", cols)
        }
        lines += formatRow("Dinero respaldo:", Formatters.formatMoney(cuadreEval.moneyDiffCents, symbol, includeSign = true), cols)
        lines += formatRow("Balance neto ($valLabel):", Formatters.formatMoney(cuadreEval.netBalanceCents, symbol, includeSign = true), cols)
      } else {
        lines += "RESULTADO: DESCUADRE"
        statusSummary.forEach { lines += wrapLine(it, cols) }
        lines += formatRow("Balance neto ($valLabel):", Formatters.formatMoney(cuadreEval.netBalanceCents, symbol, includeSign = true), cols)
      }
      val ticketInconsistencies = buildShiftInconsistencies(
        cashDiffCents = cashDiff,
        transferDiffCents = transferDiff,
        missingUnits = missingUnitsStored,
        excessUnits = excessUnitsStored,
        stockValueCents = stockDiffCents,
        currencySymbol = symbol,
      )
      if (ticketInconsistencies.isNotEmpty()) {
        lines += "INCONSISTENCIAS:"
        ticketInconsistencies.forEach { lines += wrapLine("  - $it", cols) }
      }
      if (shift.notes.isNotBlank()) lines += wrapLine("Notas: ${shift.notes}", cols)
      lines += separator(cols)
      return lines.joinToString("\n")
    }

    fun salePreview(
      sale: SaleWithItems,
      config: BusinessConfigEntity,
      paperWidthMm: Int = 58,
      attendedByLabel: String? = null,
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val s = sale.sale
      val sym = s.currencySymbol.ifBlank { config.currencySymbol }
      val sellerLabel = attendedByLabel?.takeIf { it.isNotBlank() } ?: s.performedBy
      val lines = mutableListOf<String>()
      lines += wrapLine(config.businessName, cols)
      lines += wrapLine("Comprobante ${s.receiptNumber}", cols)
      lines += wrapLine(Formatters.formatDateTime(s.timestamp, config.dateFormatPattern), cols)
      if (sellerLabel.isNotBlank()) lines += wrapLine("Atendido por: $sellerLabel", cols)
      if (s.customerName.isNotBlank()) lines += wrapLine("Cliente: ${s.customerName}", cols)
      lines += separator(cols)
      sale.items.forEach { item ->
        lines += wrapLine("${item.productCodeSnapshot} ${item.productNameSnapshot}", cols)
        lines += formatRow(
          "  ${Formatters.formatQuantity(item.quantity)} x ${Formatters.formatMoney(item.unitPriceCents, sym)}",
          Formatters.formatMoney(item.lineTotalCents, sym),
          cols,
        )
        if (item.returnedQuantity > 0.0001) {
          lines += wrapLine("  (Devuelto: ${Formatters.formatQuantity(item.returnedQuantity)} u.)", cols)
        }
      }
      lines += separator(cols)
      lines += formatRow("Subtotal:", Formatters.formatMoney(s.subtotalCents, sym), cols)
      if (s.discountCents > 0L) lines += formatRow("Descuento:", "-${Formatters.formatMoney(s.discountCents, sym)}", cols)
      lines += formatRow("TOTAL:", Formatters.formatMoney(s.totalCents, sym), cols)
      if (s.hasReturns) {
        lines += formatRow("Devuelto:", "-${Formatters.formatMoney(s.returnedCents, sym)}", cols)
        lines += formatRow("TOTAL NETO:", Formatters.formatMoney(s.netTotalCents, sym), cols)
      }
      lines += formatRow("Recibido:", Formatters.formatMoney(s.amountPaidCents, sym), cols)
      lines += formatRow("Cambio:", Formatters.formatMoney(s.changeCents, sym), cols)
      if (s.returnNotes.isNotBlank()) {
        lines += separator(cols)
        lines += "Devoluciones:"
        s.returnNotes.lines().forEach { note ->
          if (note.isNotBlank()) lines += wrapLine("  $note", cols)
        }
      }
      if (config.reportFooterNote.isNotBlank()) lines += wrapLine(config.reportFooterNote, cols)
      return lines.joinToString("\n")
    }

    fun purchasePreview(
      purchase: PurchaseWithItems,
      config: BusinessConfigEntity,
      paperWidthMm: Int = 58,
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val p = purchase.purchase
      val sym = config.currencySymbol
      val totalUnits = purchase.items.sumOf { it.quantity }
      val lines = mutableListOf<String>()
      lines += wrapLine(config.businessName, cols)
      lines += "ENTRADA DE INVENTARIO"
      lines += wrapLine("Folio: ${p.invoiceNumber}", cols)
      lines += wrapLine("Fecha: ${Formatters.formatDateTime(p.purchaseDate, config.dateFormatPattern)}", cols)
      lines += wrapLine("Proveedor: ${p.supplierName}", cols)
      lines += wrapLine("Pago: ${p.paymentMethod}", cols)
      lines += separator(cols)
      purchase.items.forEach { item ->
        lines += wrapLine("${item.productCodeSnapshot} ${item.productNameSnapshot}", cols)
        lines += formatRow(
          "  ${Formatters.formatQuantity(item.quantity)} x ${Formatters.formatMoney(item.unitCostCents, sym)}",
          Formatters.formatMoney(item.lineTotalCents, sym),
          cols,
        )
      }
      lines += separator(cols)
      lines += formatRow("Productos distintos:", "${purchase.items.size}", cols)
      lines += formatRow("Unidades totales:", Formatters.formatQuantity(totalUnits), cols)
      lines += formatRow("COSTO TOTAL:", Formatters.formatMoney(p.totalCents, sym), cols)
      if (p.notes.isNotBlank()) lines += wrapLine("Notas: ${p.notes}", cols)
      lines += separator(cols)
      return lines.joinToString("\n")
    }

    fun expensePreview(
      expense: ExpenseEntity,
      config: BusinessConfigEntity,
      paperWidthMm: Int = 58,
      performedByLabel: String? = null,
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val sym = config.currencySymbol
      val actorLabel = performedByLabel?.takeIf { it.isNotBlank() } ?: expense.performedBy
      val lines = mutableListOf<String>()
      lines += wrapLine(config.businessName, cols)
      lines += "COMPROBANTE DE GASTO"
      lines += wrapLine("Gasto #${expense.id}", cols)
      lines += wrapLine("Fecha: ${Formatters.formatDateTime(expense.expenseDate, config.dateFormatPattern)}", cols)
      if (actorLabel.isNotBlank()) lines += wrapLine("Registrado por: $actorLabel", cols)
      lines += separator(cols)
      lines += wrapLine("Categoría: ${expense.category}", cols)
      lines += wrapLine("Concepto: ${expense.concept}", cols)
      lines += wrapLine("Pago: ${expense.paymentMethod}", cols)
      if (expense.shiftId != null) lines += wrapLine("Turno: #${expense.shiftId}", cols)
      lines += separator(cols)
      lines += formatRow("MONTO GASTO:", Formatters.formatMoney(expense.amountCents, sym), cols)
      if (expense.notes.isNotBlank()) lines += wrapLine("Notas: ${expense.notes}", cols)
      lines += separator(cols)
      return lines.joinToString("\n")
    }

    fun transferPreview(
      assignment: ServerAssignmentDto,
      stores: List<ServerStoreDto>,
      products: List<ProductEntity>,
      config: BusinessConfigEntity,
      paperWidthMm: Int = 58,
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val storeById = stores.associateBy { it.id }
      val prodById = products.associateBy { it.id }
      val originName = assignment.fromStoreId?.let { storeById[it]?.name ?: "Tienda #$it" } ?: "Almacén General"
      val destName = when {
        assignment.toStoreId != null -> storeById[assignment.toStoreId]?.name ?: "Tienda #${assignment.toStoreId}"
        !assignment.sellerUsername.isNullOrBlank() -> "Vendedor: ${assignment.sellerUsername}"
        else -> "Tienda destino"
      }
      val totalUnits = assignment.items.sumOf { it.quantity }
      val lines = mutableListOf<String>()
      lines += wrapLine(config.businessName, cols)
      lines += "TICKET DE TRANSFERENCIA"
      if (assignment.id > 0L) lines += wrapLine("Folio: TRF-${assignment.id}", cols)
      if (assignment.createdAt > 0L) {
        lines += wrapLine("Fecha: ${Formatters.formatDateTime(assignment.createdAt, config.dateFormatPattern)}", cols)
      }
      lines += wrapLine("Origen: $originName", cols)
      lines += wrapLine("Destino: $destName", cols)
      assignment.assignedByName?.takeIf { it.isNotBlank() }?.let {
        lines += wrapLine("Autorizó: $it", cols)
      }
      lines += separator(cols)
      assignment.items.forEach { item ->
        val p = prodById[item.productId]
        val label = p?.let { "${it.code} ${it.name}" } ?: "Producto #${item.productId}"
        lines += wrapLine(label, cols)
        lines += formatRow("  Cantidad:", "${Formatters.formatQuantity(item.quantity)} u.", cols)
      }
      lines += separator(cols)
      lines += formatRow("Productos:", "${assignment.items.size}", cols)
      lines += formatRow("Total unidades:", Formatters.formatQuantity(totalUnits), cols)
      if (assignment.notes.isNotBlank()) lines += wrapLine("Notas: ${assignment.notes}", cols)
      lines += separator(cols)
      return lines.joinToString("\n")
    }

    fun serverShiftAuditPreview(
      audit: ServerShiftAuditPreviewDto,
      countedCashCents: Long,
      countedTransferCents: Long,
      countedMap: Map<Long, Double>,
      notes: String,
      valuationMethod: String,
      config: BusinessConfigEntity,
      paperWidthMm: Int = 58,
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val sym = config.currencySymbol
      val df = config.dateFormatPattern
      val useCost = valuationMethod == "COST_PRICE"
      val lines = mutableListOf<String>()
      lines += wrapLine(config.businessName, cols)
      lines += "CONTEO DE TURNO #${audit.shift.id}"
      lines += wrapLine("Tienda: ${audit.storeName}", cols)
      if (audit.shift.openedBy.isNotBlank()) lines += wrapLine("Abrió: ${audit.shift.openedBy}", cols)
      lines += wrapLine("Fecha: ${Formatters.formatDateTime(System.currentTimeMillis(), df)}", cols)
      lines += separator(cols)
      lines += formatRow("Fondo inicial:", Formatters.formatMoney(audit.openingCashCents, sym), cols)
      lines += formatRow("Ventas (${audit.salesCount}):", Formatters.formatMoney(audit.salesTotalCents, sym), cols)
      if (audit.returnsTotalCents > 0L) {
        lines += formatRow("Devoluciones:", Formatters.formatMoney(-audit.returnsTotalCents, sym, includeSign = true), cols)
      }
      lines += formatRow("Gastos (${audit.expensesCount}):", Formatters.formatMoney(audit.expensesTotalCents, sym), cols)
      lines += separator(cols)
      lines += formatRow("Efectivo esp.:", Formatters.formatMoney(audit.expectedCashCents, sym), cols)
      lines += formatRow("Efectivo cont.:", Formatters.formatMoney(countedCashCents, sym), cols)
      lines += formatRow("Dif. efectivo:", Formatters.formatMoney(countedCashCents - audit.expectedCashCents, sym, includeSign = true), cols)
      lines += formatRow("Transf. esp.:", Formatters.formatMoney(audit.expectedTransferCents, sym), cols)
      lines += formatRow("Transf. verif.:", Formatters.formatMoney(countedTransferCents, sym), cols)
      lines += formatRow("Dif. transf.:", Formatters.formatMoney(countedTransferCents - audit.expectedTransferCents, sym, includeSign = true), cols)
      var stockDiffCents = 0L
      val diffLines = audit.inventory.mapNotNull { line ->
        val real = countedMap[line.productId] ?: line.countedQuantity ?: line.expectedQuantity
        val d = real - line.expectedQuantity
        if (abs(d) < 0.0001) return@mapNotNull null
        val unitVal = if (useCost) line.costPriceCents else line.salePriceCents
        val cents = (d * unitVal.toDouble()).roundToLong()
        stockDiffCents += cents
        Triple(line, d, cents)
      }
      val excessU = diffLines.filter { it.second > 0.0001 }.sumOf { it.second }
      val missingU = diffLines.filter { it.second < -0.0001 }.sumOf { -it.second }
      val cuadre = evaluateShiftCuadre(
        cashDiffCents = countedCashCents - audit.expectedCashCents,
        transferDiffCents = countedTransferCents - audit.expectedTransferCents,
        stockValueCents = stockDiffCents,
        valuationMethod = valuationMethod,
        excessUnits = excessU,
        missingUnits = missingU,
      )
      val unregisteredSalesCents = if (!useCost && excessU <= 0.0001 && missingU > 0.0001 && stockDiffCents < 0L) -stockDiffCents else 0L
      val serverInconsistencies = buildShiftInconsistencies(
        cashDiffCents = countedCashCents - audit.expectedCashCents,
        transferDiffCents = countedTransferCents - audit.expectedTransferCents,
        missingUnits = missingU,
        excessUnits = excessU,
        stockValueCents = stockDiffCents,
        currencySymbol = sym,
      )
      lines += separator(cols)
      lines += formatRow("Venta esp. recalc.:", Formatters.formatMoney(audit.salesTotalCents + unregisteredSalesCents, sym), cols)
      lines += formatRow("Dif. mercancía:", Formatters.formatMoney(stockDiffCents, sym, includeSign = true), cols)
      lines += formatRow("BALANCE NETO:", Formatters.formatMoney(cuadre.netBalanceCents, sym, includeSign = true), cols)
      val statusTxt = when {
        cuadre.status == ShiftCuadreStatus.EXACT -> "CUADRE EXACTO"
        cuadre.status == ShiftCuadreStatus.COMPENSATED -> "CUADRE POR CONTEO FISICO"
        cuadre.netBalanceCents < 0L -> "DESCUADRE (FALTANTE)"
        cuadre.netBalanceCents > 0L -> "DESCUADRE (SOBRANTE)"
        else -> "DESCUADRE EN CONTEO"
      }
      lines += "Estado: $statusTxt"
      if (serverInconsistencies.isNotEmpty()) {
        lines += separator(cols)
        lines += "INCONSISTENCIAS:"
        serverInconsistencies.forEach { lines += wrapLine("  - $it", cols) }
      }
      if (diffLines.isNotEmpty()) {
        lines += separator(cols)
        lines += "PRODUCTOS CON DIFERENCIA:"
        diffLines.forEach { (line, delta, cents) ->
          val sign = if (delta > 0) "+" else ""
          lines += wrapLine("${line.code} ${line.name}", cols)
          lines += formatRow("  ${sign}${Formatters.formatQuantity(delta)} u.", Formatters.formatMoney(cents, sym, includeSign = true), cols)
        }
      }
      if (notes.isNotBlank()) {
        lines += separator(cols)
        lines += wrapLine("Notas: $notes", cols)
      }
      lines += separator(cols)
      return lines.joinToString("\n")
    }

    fun closedServerShiftPreview(
      shift: ServerStoreShiftDto,
      config: BusinessConfigEntity,
      paperWidthMm: Int = 58,
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val sym = config.currencySymbol
      val df = config.dateFormatPattern
      val lines = mutableListOf<String>()
      lines += wrapLine(config.businessName, cols)
      lines += "CIERRE DE TURNO #${shift.id}"
      lines += wrapLine("Tienda: ${shift.storeName.ifBlank { "#${shift.storeId}" }}", cols)
      if (shift.openedBy.isNotBlank()) lines += wrapLine("Abrió: ${shift.openedBy}", cols)
      if (shift.openedAt > 0L) lines += wrapLine("Abierto: ${Formatters.formatDateTime(shift.openedAt, df)}", cols)
      shift.closedAt?.let { lines += wrapLine("Cerrado: ${Formatters.formatDateTime(it, df)}", cols) }
      lines += separator(cols)
      lines += formatRow("Fondo inicial:", Formatters.formatMoney(shift.openingCashCents, sym), cols)
      lines += formatRow("Ventas (${shift.salesCount}):", Formatters.formatMoney(shift.salesTotalCents, sym), cols)
      lines += formatRow("Gastos:", Formatters.formatMoney(shift.expensesTotalCents, sym), cols)
      lines += formatRow("Efectivo esp.:", Formatters.formatMoney(shift.expectedCashCents, sym), cols)
      shift.countedCashCents?.let { c ->
        lines += formatRow("Efectivo cont.:", Formatters.formatMoney(c, sym), cols)
        lines += formatRow("Dif. efectivo:", Formatters.formatMoney(c - shift.expectedCashCents, sym, includeSign = true), cols)
      }
      lines += formatRow("Transf. esp.:", Formatters.formatMoney(shift.expectedTransferCents, sym), cols)
      shift.countedTransferCents?.let { t ->
        lines += formatRow("Transf. cont.:", Formatters.formatMoney(t, sym), cols)
        lines += formatRow("Dif. transf.:", Formatters.formatMoney(t - shift.expectedTransferCents, sym, includeSign = true), cols)
      }
      if (shift.notes.isNotBlank()) {
        lines += separator(cols)
        lines += wrapLine("Notas: ${shift.notes}", cols)
      }
      lines += separator(cols)
      return lines.joinToString("\n")
    }

    fun globalCycleSummaryPreview(
      summary: com.example.data.remote.ServerGlobalCycleSummaryDto,
      config: BusinessConfigEntity,
      paperWidthMm: Int = 58,
    ): String {
      val cols = columnsForWidth(paperWidthMm)
      val sym = config.currencySymbol
      val df = config.dateFormatPattern
      val lines = mutableListOf<String>()
      lines += wrapLine(config.businessName, cols)
      lines += "CUADRE GLOBAL #${summary.cycleId}"
      lines += wrapLine("Estado: ${ServerUiLabels.shiftStatusSpanish(summary.status)}", cols)
      if (summary.openedAt > 0L) lines += wrapLine("Inicio: ${Formatters.formatDateTime(summary.openedAt, df)}", cols)
      summary.closedAt?.let { lines += wrapLine("Cierre: ${Formatters.formatDateTime(it, df)}", cols) }
      lines += separator(cols)
      lines += formatRow("Ventas totales:", Formatters.formatMoney(summary.totalSalesCents, sym), cols)
      lines += formatRow("Efectivo esp.:", Formatters.formatMoney(summary.totalCashExpectedCents, sym), cols)
      lines += formatRow("Efectivo cont.:", Formatters.formatMoney(summary.totalCashCountedCents, sym), cols)
      lines += formatRow("Dif. efectivo:", Formatters.formatMoney(summary.totalCashDifferenceCents, sym, includeSign = true), cols)
      lines += formatRow("Transf. esp.:", Formatters.formatMoney(summary.totalTransferExpectedCents, sym), cols)
      lines += formatRow("Transf. verif.:", Formatters.formatMoney(summary.totalTransferCountedCents, sym), cols)
      lines += formatRow("Gastos tiendas:", Formatters.formatMoney(summary.totalStoreExpensesCents, sym), cols)
      lines += formatRow("Gastos grales.:", Formatters.formatMoney(summary.totalGeneralExpensesCents, sym), cols)
      if (summary.totalReturnsCents > 0L) {
        lines += formatRow("Devoluciones:", Formatters.formatMoney(summary.totalReturnsCents, sym), cols)
      }
      if (summary.totalShrinkageCents > 0L) {
        lines += formatRow("Mermas:", Formatters.formatMoney(summary.totalShrinkageCents, sym), cols)
      }
      lines += separator(cols)
      lines += formatRow("UTILIDAD NETA:", Formatters.formatMoney(summary.totalNetProfitCents, sym), cols)
      if (summary.stores.isNotEmpty()) {
        lines += separator(cols)
        lines += "DESGLOSE POR TIENDA:"
        summary.stores.forEach { st ->
          lines += wrapLine("${st.storeName} (${ServerUiLabels.shiftStatusSpanish(st.status)})", cols)
          lines += formatRow("  Ventas:", Formatters.formatMoney(st.salesTotalCents, sym), cols)
          lines += formatRow("  Neto:", Formatters.formatMoney(st.netProfitCents, sym), cols)
          if (st.cashDifferenceCents != 0L || st.inventoryDifferenceCents != 0L) {
            lines += formatRow("  Dif. ef.:", Formatters.formatMoney(st.cashDifferenceCents, sym, includeSign = true), cols)
            lines += formatRow("  Dif. inv.:", Formatters.formatMoney(st.inventoryDifferenceCents, sym, includeSign = true), cols)
          }
        }
      }
      lines += separator(cols)
      return lines.joinToString("\n")
    }
  }

  suspend fun printText(lines: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching { send(lines) }
  }

  suspend fun printTest(config: BusinessConfigEntity): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      sendMultiEncodingTest(config)
    }
  }

  suspend fun printSale(
    sale: SaleWithItems,
    config: BusinessConfigEntity,
    attendedByLabel: String? = null,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val lines = salePreview(sale, config, paperWidthMm, attendedByLabel).lines() + " "
      send(lines)
    }
  }

  suspend fun printPurchase(purchase: PurchaseWithItems, config: BusinessConfigEntity): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val lines = purchasePreview(purchase, config, paperWidthMm).lines() + " "
      send(lines)
    }
  }

  suspend fun printExpense(
    expense: ExpenseEntity,
    config: BusinessConfigEntity,
    performedByLabel: String? = null,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val lines = expensePreview(expense, config, paperWidthMm, performedByLabel).lines() + " "
      send(lines)
    }
  }

  suspend fun printTransfer(
    assignment: ServerAssignmentDto,
    stores: List<ServerStoreDto>,
    products: List<ProductEntity>,
    config: BusinessConfigEntity,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val lines = transferPreview(assignment, stores, products, config, paperWidthMm).lines() + " "
      send(lines)
    }
  }

  suspend fun printServerShiftAudit(
    audit: ServerShiftAuditPreviewDto,
    countedCashCents: Long,
    countedTransferCents: Long,
    countedMap: Map<Long, Double>,
    notes: String,
    valuationMethod: String,
    config: BusinessConfigEntity,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val lines = serverShiftAuditPreview(
        audit = audit,
        countedCashCents = countedCashCents,
        countedTransferCents = countedTransferCents,
        countedMap = countedMap,
        notes = notes,
        valuationMethod = valuationMethod,
        config = config,
        paperWidthMm = paperWidthMm,
      ).lines() + " "
      send(lines)
    }
  }

  suspend fun printClosedServerShift(
    shift: ServerStoreShiftDto,
    config: BusinessConfigEntity,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val lines = closedServerShiftPreview(shift, config, paperWidthMm).lines() + " "
      send(lines)
    }
  }

  suspend fun printGlobalCycleSummary(
    summary: com.example.data.remote.ServerGlobalCycleSummaryDto,
    config: BusinessConfigEntity,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val lines = globalCycleSummaryPreview(summary, config, paperWidthMm).lines() + " "
      send(lines)
    }
  }

  private fun initPrinter(out: OutputStream, codePageEncoding: PrinterTextEncoding) {
    out.write(byteArrayOf(0x1B, 0x40)) // ESC @ init
    out.write(byteArrayOf(0x1C, 0x2E)) // FS . cancela modo chino multibyte (causante de comer tildes/ñ)
    out.write(escPosSelectCodePage(codePageEncoding)) // ESC t n - tabla de caracteres
    out.write(byteArrayOf(0x1B, 0x4D, 0x00)) // ESC M 0 - fuente A
    out.write(byteArrayOf(0x1D, 0x21, 0x00)) // GS ! 0 - tamaño normal
    out.write(byteArrayOf(0x1B, 0x61, 0x00)) // ESC a 0 - alinear izquierda
  }

  private fun finishPrint(out: OutputStream) {
    out.write(byteArrayOf(0x1B, 0x64, 0x02)) // ESC d 2 - avanzar 2 líneas
    out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00)) // GS V B - corte parcial
    out.flush()
    // Pequeña espera para vaciar buffer RFCOMM antes de cerrar el socket en impresoras térmicas portátiles
    Thread.sleep(280L)
  }

  private fun openConnectedSocket(): BluetoothSocket {
    val address = macAddress?.takeIf { it.isNotBlank() }
      ?: throw IllegalStateException("Configura una impresora en Ajustes.")
    val adapter = BluetoothAdapter.getDefaultAdapter()
      ?: throw IllegalStateException("Este dispositivo no tiene Bluetooth.")
    if (!adapter.isEnabled) {
      throw IllegalStateException("El Bluetooth está apagado. Enciéndelo e inténtalo de nuevo.")
    }
    if (!BluetoothAdapter.checkBluetoothAddress(address)) {
      throw IllegalStateException("Dirección MAC de impresora inválida ($address). Vuelve a seleccionarla en Ajustes.")
    }
    val device: BluetoothDevice = adapter.getRemoteDevice(address)
    try {
      if (adapter.isDiscovering) {
        adapter.cancelDiscovery()
        Thread.sleep(180L)
      } else {
        adapter.cancelDiscovery()
      }
    } catch (se: SecurityException) {
      throw IllegalStateException("Falta el permiso de Dispositivos cercanos (Bluetooth) para imprimir.", se)
    }

    val creators: List<() -> BluetoothSocket> = listOf(
      { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
      { device.createRfcommSocketToServiceRecord(SPP_UUID) },
      {
        val method = device.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType)
        method.invoke(device, 1) as BluetoothSocket
      },
      {
        val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
        method.invoke(device, 1) as BluetoothSocket
      },
    )

    var lastFailure: Throwable? = null
    for ((idx, createSocket) in creators.withIndex()) {
      var candidate: BluetoothSocket? = null
      try {
        candidate = createSocket()
        candidate.connect()
        return candidate
      } catch (se: SecurityException) {
        runCatching { candidate?.close() }
        throw IllegalStateException("Falta el permiso de Dispositivos cercanos (Bluetooth) para conectar con la impresora.", se)
      } catch (t: Throwable) {
        lastFailure = t
        runCatching { candidate?.close() }
        if (idx < creators.lastIndex) {
          runCatching { Thread.sleep(140L) }
        }
      }
    }
    val reason = lastFailure?.message?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
    throw IllegalStateException(
      "No se pudo conectar con la impresora Bluetooth $address$reason. Verifica que esté encendida, con papel y emparejada en Ajustes > Bluetooth.",
      lastFailure,
    )
  }

  private suspend fun sendMultiEncodingTest(config: BusinessConfigEntity) {
    val socket = openConnectedSocket()
    try {
      val out: OutputStream = socket.outputStream
      initPrinter(out, encoding)
      testPreview(config, paperWidthMm).lines().flatMap { wrapLine(it, columns) }.forEach { line ->
        out.write(encodeLineBytes(line, encoding))
        out.write(0x0A)
        out.flush()
        Thread.sleep(20L)
      }
      val header = encodeLineBytes("PRUEBA DE TILDES Y ENIE:", PrinterTextEncoding.ASCII)
      out.write(header)
      out.write(0x0A)
      val testOrder = listOf(
        PrinterTextEncoding.PC850,
        PrinterTextEncoding.PC858,
        PrinterTextEncoding.WPC1252,
        PrinterTextEncoding.UTF8,
        PrinterTextEncoding.ASCII,
      )
      for (enc in testOrder) {
        out.write(byteArrayOf(0x1C, 0x2E))
        out.write(escPosSelectCodePage(enc))
        val tag = when (enc) {
          PrinterTextEncoding.PC850 -> "PC850(t2)"
          PrinterTextEncoding.PC858 -> "PC858(t19)"
          PrinterTextEncoding.WPC1252 -> "W1252(t16)"
          PrinterTextEncoding.UTF8 -> "UTF-8"
          PrinterTextEncoding.ASCII -> "ASCII"
        }
        val sampleLine = "$tag: áéíóú ñÑ ¿¡"
        out.write(encodeLineBytes(sampleLine, enc))
        out.write(0x0A)
        out.flush()
        Thread.sleep(25L)
      }
      out.write(escPosSelectCodePage(encoding))
      out.write(encodeLineBytes(separator(columns), encoding))
      out.write(0x0A)
      out.write(encodeLineBytes("Elige la opcion legible en Ajustes.", encoding))
      out.write(0x0A)
      finishPrint(out)
    } finally {
      runCatching { socket.close() }
    }
  }

  private suspend fun send(lines: List<String>) {
    val socket = openConnectedSocket()
    try {
      val out: OutputStream = socket.outputStream
      initPrinter(out, encoding)
      lines.flatMap { wrapLine(it, columns) }.forEach { line ->
        out.write(encodeLineBytes(line, encoding))
        out.write(0x0A)
        out.flush()
        Thread.sleep(20L)
      }
      finishPrint(out)
    } finally {
      runCatching { socket.close() }
    }
  }
}

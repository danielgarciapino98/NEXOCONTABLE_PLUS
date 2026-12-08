package com.example.data.remote

import org.json.JSONArray
import org.json.JSONObject

class ApiHttpException(
  val statusCode: Int,
  override val message: String,
) : Exception(message)

enum class ServerConnectionStatus {
  DISCONNECTED,
  CONNECTING,
  ONLINE,
  RECONNECTING,
}

data class ServerHealthDto(
  val status: String,
  val service: String,
  val database: String,
  val timestamp: Long,
  val productsCount: Int,
  val needsSetup: Boolean = false,
  val businessName: String? = null,
)

data class ServerConnectInfoDto(
  val service: String,
  val apiVersion: String,
  val loginEndpoint: String,
  val requiresIndividualLogin: Boolean,
  val needsSetup: Boolean = false,
  val businessName: String? = null,
)

data class ServerUserDto(
  val id: Long,
  val username: String,
  val displayName: String,
  val role: String = "SELLER",
  val isActive: Boolean = true,
  val createdAt: Long = 0L,
  val permissions: List<String> = emptyList(),
  val mustChangePassword: Boolean = false,
)

data class ServerLoginResponse(
  val accessToken: String,
  val expiresAt: Long,
  val user: ServerUserDto,
)

data class ServerBusinessConfigDto(
  val businessName: String,
  val ownerName: String,
  val currencyCode: String = "CUP",
  val currencySymbol: String = "CUP ",
  val dateFormatPattern: String = "dd/MM/yyyy",
  val reportHeaderInfo: String = "",
  val reportFooterNote: String = "Gracias por su preferencia",
)

data class ServerRoleDto(
  val id: Long,
  val code: String,
  val name: String,
  val description: String,
  val isSystem: Boolean,
  val permissions: List<String>,
)

data class ServerPermissionDto(
  val code: String,
  val description: String,
)

data class ServerProductDto(
  val id: Long,
  val code: String,
  val name: String,
  val description: String,
  val category: String,
  val costPriceCents: Long,
  val salePriceCents: Long,
  val stock: Double?,
  val minStock: Double,
  val isActive: Boolean,
  val updatedAt: Long,
)

data class ServerWarehouseItemDto(
  val productId: Long,
  val code: String,
  val name: String,
  val warehouse: String,
  val quantity: Double,
)

data class ServerMyInventoryItemDto(
  val productId: Long,
  val code: String,
  val name: String,
  val salePriceCents: Long,
  val quantity: Double,
)

data class ServerAssignmentItemDto(
  val productId: Long,
  val quantity: Double,
)

data class ServerAssignmentDto(
  val id: Long,
  val operationId: String,
  val sellerUserId: Long?,
  val sellerUsername: String?,
  val assignedByName: String?,
  val status: String,
  val notes: String,
  val createdAt: Long,
  val items: List<ServerAssignmentItemDto> = emptyList(),
)

data class ServerCashRegisterDto(
  val id: Long,
  val name: String,
  val location: String,
  val openingFloatCents: Long,
  val currentBalanceCents: Long,
  val isActive: Boolean,
)

data class ServerShiftOpenResponse(
  val shiftId: Long,
  val registerId: Long,
  val openingInventory: Map<Long, Double>,
)

data class ServerShiftCloseResponse(
  val shiftId: Long,
  val summaryJson: String,
  val expectedCashCents: Long,
  val countedCashCents: Long,
  val differenceCashCents: Long,
  val inventoryRemainsAssigned: Boolean,
  val cashRegisterBalanceCents: Long,
)

data class ServerGlobalCloseResponse(
  val closingId: Long,
  val registersExpectedCents: Long,
  val sellerDeliveriesExpectedCents: Long,
  val expectedCents: Long,
  val countedCents: Long,
  val differenceCents: Long,
  val registersResetToZero: Boolean,
)

data class ServerSaleCreateResponse(
  val saleId: Long,
  val receiptNumber: String,
  val subtotalCents: Long,
  val discountCents: Long,
  val totalCents: Long,
  val changeCents: Long,
  val currencyCode: String,
  val duplicate: Boolean,
)

data class ServerSaleDto(
  val id: Long,
  val receiptNumber: String,
  val clientOperationId: String,
  val customerName: String,
  val currencyCode: String,
  val currencySymbol: String,
  val subtotalCents: Long,
  val discountCents: Long,
  val totalCents: Long,
  val totalCostCents: Long,
  val grossProfitCents: Long,
  val paymentMethod: String,
  val paymentAccountId: Long?,
  val paymentAccountLabel: String,
  val amountPaidCents: Long,
  val changeCents: Long,
  val notes: String,
  val performedBy: String,
  val timestamp: Long,
  val shiftId: Long?,
  val returnedCents: Long,
  val returnedCostCents: Long,
  val returnNotes: String,
)

data class ServerExpenseDto(
  val id: Long,
  val clientOperationId: String,
  val category: String,
  val concept: String,
  val amountCents: Long,
  val paymentMethod: String,
  val notes: String,
  val performedBy: String,
  val expenseDate: Long,
  val createdAt: Long,
  val shiftId: Long?,
)

data class ServerSellerStockDelta(
  val productId: Long,
  val quantity: Double,
  val updatedAt: Long,
)

data class ServerSyncPullResponse(
  val serverTime: Long,
  val products: List<ServerProductDto>,
  val sellerInventory: List<ServerSellerStockDelta>,
  val assignments: List<ServerAssignmentDto>,
)

data class ServerOverviewDto(
  val products: Int,
  val warehouseUnits: Double,
  val sellerUnits: Double,
  val activeSellers: Int,
  val openShifts: Int,
  val activeRegisters: Int,
)

data class PendingSyncOperation(
  val operationId: String,
  val operationType: String, // "SALE", "EXPENSE", "WAREHOUSE_RECEIPT", "ASSIGNMENT"
  val payloadJson: String,
  val createdAt: Long,
)

object ServerJsonParser {
  const val DEFAULT_PORT = 8765

  fun normalizeServerUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    if (trimmed.startsWith("{")) {
      return runCatching {
        val obj = JSONObject(trimmed)
        val url = obj.optString("url").trim()
        if (url.isNotEmpty()) return@runCatching normalizeServerUrl(url)
        val host = obj.optString("host").trim()
        if (host.isEmpty()) return@runCatching null
        val port = obj.optInt("port", DEFAULT_PORT)
        "http://$host:$port"
      }.getOrNull()
    }

    val withScheme = when {
      trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed
      trimmed.contains("://") -> return null
      else -> "http://$trimmed"
    }

    return runCatching {
      val uri = java.net.URI(withScheme)
      val scheme = uri.scheme?.lowercase() ?: "http"
      if (scheme != "http" && scheme != "https") return@runCatching null
      val host = uri.host?.takeIf { it.isNotBlank() } ?: return@runCatching null
      val port = if (uri.port > 0) uri.port else DEFAULT_PORT
      "$scheme://$host:$port"
    }.getOrNull()
  }

  private fun jsonBool(obj: JSONObject, key: String, default: Boolean): Boolean {
    if (!obj.has(key) || obj.isNull(key)) return default
    return when (val v = obj.opt(key)) {
      is Boolean -> v
      is Number -> v.toInt() != 0
      is String -> v.equals("true", ignoreCase = true) || v == "1"
      else -> default
    }
  }

  private fun jsonLongOrNull(obj: JSONObject, key: String): Long? {
    if (!obj.has(key) || obj.isNull(key)) return null
    val v = obj.opt(key)
    return if (v is Number) v.toLong() else obj.optString(key).toLongOrNull()
  }

  fun parseErrorMessage(rawBody: String, statusCode: Int): String {
    if (rawBody.isBlank()) return "Error del servidor (HTTP $statusCode)"
    return runCatching {
      val obj = JSONObject(rawBody)
      val detail = obj.opt("detail")
      when (detail) {
        is String -> detail.ifBlank { "Error del servidor (HTTP $statusCode)" }
        is JSONArray -> {
          val first = detail.optJSONObject(0)
          first?.optString("msg")?.takeIf { it.isNotBlank() } ?: rawBody
        }
        is JSONObject -> detail.toString()
        else -> obj.optString("error").ifBlank { obj.optString("message") }
          .ifBlank { "Error del servidor (HTTP $statusCode)" }
      }
    }.getOrElse { "Error del servidor (HTTP $statusCode)" }
  }

  fun parseHealth(json: String): ServerHealthDto {
    val obj = JSONObject(json)
    return ServerHealthDto(
      status = obj.optString("status", "ok"),
      service = obj.optString("service", ""),
      database = obj.optString("database", "ok"),
      timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
      productsCount = obj.optInt("products", 0),
      needsSetup = jsonBool(obj, "needs_setup", false) ||
        jsonBool(obj, "requires_setup", false) ||
        jsonBool(obj, "is_initial_setup", false),
      businessName = obj.optString("business_name").takeIf { it.isNotBlank() },
    )
  }

  fun parseConnectInfo(json: String): ServerConnectInfoDto {
    val obj = JSONObject(json)
    return ServerConnectInfoDto(
      service = obj.optString("service", "Nexo Contable Pro Server"),
      apiVersion = obj.optString("api_version", "0.1.0"),
      loginEndpoint = obj.optString("login_endpoint", "/auth/login"),
      requiresIndividualLogin = obj.optBoolean("requires_individual_login", true),
      needsSetup = jsonBool(obj, "needs_setup", false) ||
        jsonBool(obj, "requires_setup", false) ||
        jsonBool(obj, "is_initial_setup", false),
      businessName = obj.optString("business_name").takeIf { it.isNotBlank() },
    )
  }

  fun parseLogin(json: String): ServerLoginResponse {
    val obj = JSONObject(json)
    val userObj = obj.getJSONObject("user")
    val mustChange = jsonBool(obj, "must_change_password", false) ||
      jsonBool(obj, "requires_setup", false) ||
      jsonBool(userObj, "must_change_password", false) ||
      jsonBool(userObj, "needs_password_change", false) ||
      jsonBool(userObj, "is_default_password", false)
    return ServerLoginResponse(
      accessToken = obj.getString("access_token"),
      expiresAt = obj.optLong("expires_at", 0L),
      user = ServerUserDto(
        id = userObj.getLong("id"),
        username = userObj.getString("username"),
        displayName = userObj.optString("display_name", userObj.getString("username")),
        mustChangePassword = mustChange,
      ),
    )
  }

  fun parseMe(json: String): ServerUserDto {
    val obj = JSONObject(json)
    val permsArr = obj.optJSONArray("permissions") ?: JSONArray()
    val perms = buildList {
      for (i in 0 until permsArr.length()) {
        val p = permsArr.optString(i)
        if (p.isNotBlank()) add(p)
      }
    }
    val mustChange = jsonBool(obj, "must_change_password", false) ||
      jsonBool(obj, "needs_password_change", false) ||
      jsonBool(obj, "is_default_password", false)
    return ServerUserDto(
      id = obj.getLong("id"),
      username = obj.getString("username"),
      displayName = obj.optString("display_name", obj.getString("username")),
      role = obj.optString("role", "SELLER"),
      isActive = jsonBool(obj, "active", true),
      permissions = perms,
      mustChangePassword = mustChange,
    )
  }

  fun parseBusinessConfig(json: String): ServerBusinessConfigDto {
    val obj = JSONObject(json)
    val bizName = obj.optString("business_name").ifBlank { obj.optString("businessName") }
    val owner = obj.optString("owner_name").ifBlank { obj.optString("ownerName") }
    val currCode = obj.optString("currency_code").ifBlank { obj.optString("currencyCode", "CUP") }.ifBlank { "CUP" }
    val currSymbol = obj.optString("currency_symbol").ifBlank { obj.optString("currencySymbol", "$currCode ") }
    val dateFmt = obj.optString("date_format_pattern").ifBlank { obj.optString("dateFormatPattern", "dd/MM/yyyy") }.ifBlank { "dd/MM/yyyy" }
    val header = obj.optString("report_header_info").ifBlank { obj.optString("reportHeaderInfo") }
    val footer = obj.optString("report_footer_note").ifBlank { obj.optString("reportFooterNote", "Gracias por su preferencia") }
    return ServerBusinessConfigDto(
      businessName = bizName,
      ownerName = owner,
      currencyCode = currCode,
      currencySymbol = currSymbol,
      dateFormatPattern = dateFmt,
      reportHeaderInfo = header,
      reportFooterNote = footer,
    )
  }

  fun parseUsers(json: String): List<ServerUserDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        add(
          ServerUserDto(
            id = obj.getLong("id"),
            username = obj.getString("username"),
            displayName = obj.optString("display_name", obj.getString("username")),
            role = obj.optString("role", "SELLER"),
            isActive = jsonBool(obj, "active", true),
            createdAt = obj.optLong("created_at", 0L),
          )
        )
      }
    }
  }

  fun parseRoles(json: String): List<ServerRoleDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        val permsArr = obj.optJSONArray("permissions") ?: JSONArray()
        val perms = buildList {
          for (j in 0 until permsArr.length()) {
            val p = permsArr.optString(j)
            if (p.isNotBlank()) add(p)
          }
        }
        add(
          ServerRoleDto(
            id = obj.getLong("id"),
            code = obj.getString("code"),
            name = obj.optString("name", obj.getString("code")),
            description = obj.optString("description", ""),
            isSystem = jsonBool(obj, "is_system", false),
            permissions = perms,
          )
        )
      }
    }
  }

  fun parsePermissions(json: String): List<ServerPermissionDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        add(
          ServerPermissionDto(
            code = obj.getString("code"),
            description = obj.optString("description", ""),
          )
        )
      }
    }
  }

  fun parseProductObject(obj: JSONObject): ServerProductDto {
    val hasStock = obj.has("stock") && !obj.isNull("stock")
    return ServerProductDto(
      id = obj.getLong("id"),
      code = obj.getString("code"),
      name = obj.getString("name"),
      description = obj.optString("description", ""),
      category = obj.optString("category", "General").ifBlank { "General" },
      costPriceCents = obj.optLong("costPriceCents", 0L),
      salePriceCents = obj.optLong("salePriceCents", 0L),
      stock = if (hasStock) obj.optDouble("stock", 0.0) else null,
      minStock = obj.optDouble("minStock", 0.0),
      isActive = jsonBool(obj, "isActive", true),
      updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
    )
  }

  fun parseProducts(json: String): List<ServerProductDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        add(parseProductObject(arr.getJSONObject(i)))
      }
    }
  }

  fun parseWarehouseInventory(json: String): List<ServerWarehouseItemDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        add(
          ServerWarehouseItemDto(
            productId = obj.getLong("product_id"),
            code = obj.optString("code", ""),
            name = obj.optString("name", ""),
            warehouse = obj.optString("warehouse", "Almacén general"),
            quantity = obj.optDouble("quantity", 0.0),
          )
        )
      }
    }
  }

  fun parseMyInventory(json: String): List<ServerMyInventoryItemDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        add(
          ServerMyInventoryItemDto(
            productId = obj.getLong("product_id"),
            code = obj.optString("code", ""),
            name = obj.optString("name", ""),
            salePriceCents = obj.optLong("salePriceCents", 0L),
            quantity = obj.optDouble("quantity", 0.0),
          )
        )
      }
    }
  }

  fun parseAssignmentObject(obj: JSONObject): ServerAssignmentDto {
    val itemsArr = obj.optJSONArray("items")
    val items = if (itemsArr != null) {
      buildList {
        for (i in 0 until itemsArr.length()) {
          val itObj = itemsArr.getJSONObject(i)
          add(
            ServerAssignmentItemDto(
              productId = itObj.getLong("product_id"),
              quantity = itObj.optDouble("quantity", 0.0),
            )
          )
        }
      }
    } else emptyList()

    return ServerAssignmentDto(
      id = obj.getLong("id"),
      operationId = obj.optString("operation_id", ""),
      sellerUserId = jsonLongOrNull(obj, "seller_user_id"),
      sellerUsername = obj.optString("seller").takeIf { it.isNotBlank() },
      assignedByName = obj.optString("assigned_by_name").takeIf { it.isNotBlank() },
      status = obj.optString("status", "POSTED"),
      notes = obj.optString("notes", ""),
      createdAt = obj.optLong("created_at", 0L),
      items = items,
    )
  }

  fun parseAssignments(json: String): List<ServerAssignmentDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        add(parseAssignmentObject(arr.getJSONObject(i)))
      }
    }
  }

  fun parseCashRegisters(json: String): List<ServerCashRegisterDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        add(
          ServerCashRegisterDto(
            id = obj.getLong("id"),
            name = obj.optString("name", "Caja"),
            location = obj.optString("location", ""),
            openingFloatCents = obj.optLong("opening_float_cents", 0L),
            currentBalanceCents = obj.optLong("current_balance_cents", 0L),
            isActive = jsonBool(obj, "active", true),
          )
        )
      }
    }
  }

  fun parseShiftOpen(json: String): ServerShiftOpenResponse {
    val obj = JSONObject(json)
    val invObj = obj.optJSONObject("opening_inventory") ?: JSONObject()
    val inv = buildMap {
      val keys = invObj.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        val pid = k.toLongOrNull() ?: continue
        put(pid, invObj.optDouble(k, 0.0))
      }
    }
    return ServerShiftOpenResponse(
      shiftId = obj.getLong("shift_id"),
      registerId = obj.optLong("register_id", 1L),
      openingInventory = inv,
    )
  }

  fun parseShiftClose(json: String): ServerShiftCloseResponse {
    val obj = JSONObject(json)
    val summary = obj.optJSONObject("summary") ?: JSONObject()
    return ServerShiftCloseResponse(
      shiftId = obj.getLong("shift_id"),
      summaryJson = summary.toString(),
      expectedCashCents = summary.optLong("cash_expected_cents", 0L),
      countedCashCents = summary.optLong("cash_counted_cents", 0L),
      differenceCashCents = summary.optLong("cash_difference_cents", 0L),
      inventoryRemainsAssigned = obj.optBoolean("inventory_remains_assigned", true),
      cashRegisterBalanceCents = obj.optLong("cash_register_balance_cents", 0L),
    )
  }

  fun parseGlobalClose(json: String): ServerGlobalCloseResponse {
    val obj = JSONObject(json)
    return ServerGlobalCloseResponse(
      closingId = obj.getLong("closing_id"),
      registersExpectedCents = obj.optLong("registers_expected_cents", 0L),
      sellerDeliveriesExpectedCents = obj.optLong("seller_deliveries_expected_cents", 0L),
      expectedCents = obj.optLong("expected_cents", 0L),
      countedCents = obj.optLong("counted_cents", 0L),
      differenceCents = obj.optLong("difference_cents", 0L),
      registersResetToZero = obj.optBoolean("registers_reset_to_zero", true),
    )
  }

  fun parseSaleCreate(json: String): ServerSaleCreateResponse {
    val obj = JSONObject(json)
    return ServerSaleCreateResponse(
      saleId = obj.getLong("sale_id"),
      receiptNumber = obj.optString("receipt_number", ""),
      subtotalCents = obj.optLong("subtotal_cents", 0L),
      discountCents = obj.optLong("discount_cents", 0L),
      totalCents = obj.optLong("total_cents", 0L),
      changeCents = obj.optLong("change_cents", 0L),
      currencyCode = obj.optString("currency_code", "CUP"),
      duplicate = obj.optBoolean("duplicate", false),
    )
  }

  fun parseSales(json: String): List<ServerSaleDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        add(
          ServerSaleDto(
            id = obj.getLong("id"),
            receiptNumber = obj.optString("receiptNumber", ""),
            clientOperationId = obj.optString("clientOperationId", "srv-sale-${obj.getLong("id")}"),
            customerName = obj.optString("customerName", ""),
            currencyCode = obj.optString("currencyCode", "CUP"),
            currencySymbol = obj.optString("currencySymbol", "CUP "),
            subtotalCents = obj.optLong("subtotalCents", 0L),
            discountCents = obj.optLong("discountCents", 0L),
            totalCents = obj.optLong("totalCents", 0L),
            totalCostCents = obj.optLong("totalCostCents", 0L),
            grossProfitCents = obj.optLong("grossProfitCents", 0L),
            paymentMethod = obj.optString("paymentMethod", "Efectivo"),
            paymentAccountId = jsonLongOrNull(obj, "paymentAccountId"),
            paymentAccountLabel = obj.optString("paymentAccountLabel", ""),
            amountPaidCents = obj.optLong("amountPaidCents", 0L),
            changeCents = obj.optLong("changeCents", 0L),
            notes = obj.optString("notes", ""),
            performedBy = obj.optString("performedBy", ""),
            timestamp = obj.optLong("timestamp", 0L),
            shiftId = jsonLongOrNull(obj, "shiftId"),
            returnedCents = obj.optLong("returnedCents", 0L),
            returnedCostCents = obj.optLong("returnedCostCents", 0L),
            returnNotes = obj.optString("returnNotes", ""),
          )
        )
      }
    }
  }

  fun parseExpenses(json: String): List<ServerExpenseDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        add(
          ServerExpenseDto(
            id = obj.getLong("id"),
            clientOperationId = obj.optString("clientOperationId", "srv-exp-${obj.getLong("id")}"),
            category = obj.optString("category", "Otros gastos"),
            concept = obj.optString("concept", ""),
            amountCents = obj.optLong("amountCents", 0L),
            paymentMethod = obj.optString("paymentMethod", "Efectivo"),
            notes = obj.optString("notes", ""),
            performedBy = obj.optString("performedBy", ""),
            expenseDate = obj.optLong("expenseDate", 0L),
            createdAt = obj.optLong("createdAt", 0L),
            shiftId = jsonLongOrNull(obj, "shiftId"),
          )
        )
      }
    }
  }

  fun parseSyncPull(json: String): ServerSyncPullResponse {
    val obj = JSONObject(json)
    val prodsArr = obj.optJSONArray("products") ?: JSONArray()
    val prods = buildList {
      for (i in 0 until prodsArr.length()) {
        add(parseProductObject(prodsArr.getJSONObject(i)))
      }
    }
    val stockArr = obj.optJSONArray("seller_inventory") ?: JSONArray()
    val stock = buildList {
      for (i in 0 until stockArr.length()) {
        val sObj = stockArr.getJSONObject(i)
        add(
          ServerSellerStockDelta(
            productId = sObj.getLong("product_id"),
            quantity = sObj.optDouble("quantity", 0.0),
            updatedAt = sObj.optLong("updated_at", 0L),
          )
        )
      }
    }
    val assignArr = obj.optJSONArray("assignments") ?: JSONArray()
    val assigns = buildList {
      for (i in 0 until assignArr.length()) {
        add(parseAssignmentObject(assignArr.getJSONObject(i)))
      }
    }
    return ServerSyncPullResponse(
      serverTime = obj.optLong("server_time", System.currentTimeMillis()),
      products = prods,
      sellerInventory = stock,
      assignments = assigns,
    )
  }

  fun parseOverview(json: String): ServerOverviewDto {
    val obj = JSONObject(json)
    return ServerOverviewDto(
      products = obj.optInt("products", 0),
      warehouseUnits = obj.optDouble("warehouse_units", 0.0),
      sellerUnits = obj.optDouble("seller_units", 0.0),
      activeSellers = obj.optInt("active_sellers", 0),
      openShifts = obj.optInt("open_shifts", 0),
      activeRegisters = obj.optInt("active_registers", 0),
    )
  }
}

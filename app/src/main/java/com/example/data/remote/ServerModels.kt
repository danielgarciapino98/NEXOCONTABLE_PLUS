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
  val roleCode: String = role,
  val isActive: Boolean = true,
  val createdAt: Long = 0L,
  val permissions: List<String> = emptyList(),
  val mustChangePassword: Boolean = false,
  val avatarPath: String? = null,
  val avatarUrl: String? = null,
  val assignedStoreIds: List<Long> = emptyList(),
  val isBootstrap: Boolean = false,
)

data class ServerLoginResponse(
  val accessToken: String,
  val expiresAt: Long,
  val user: ServerUserDto,
)

data class ServerPaymentAccountDto(
  val id: Long,
  val holderName: String,
  val bankName: String,
  val accountOrCardNumber: String,
  val lastFourDigits: String = "",
  val phoneNumber: String = "",
  val currencyCode: String = "CUP",
  val qrUrl: String? = null,
  val qrBase64: String? = null,
  val supportsTransfer: Boolean = true,
  val supportsTransfermovil: Boolean = true,
  val isActive: Boolean = true,
  val createdAt: Long = System.currentTimeMillis(),
)

data class ServerBusinessConfigDto(
  val businessName: String,
  val ownerName: String,
  val currencyCode: String = "CUP",
  val currencySymbol: String = "CUP ",
  val dateFormatPattern: String = "dd/MM/yyyy",
  val reportHeaderInfo: String = "",
  val reportFooterNote: String = "Gracias por su preferencia",
  val paymentAccounts: List<ServerPaymentAccountDto> = emptyList(),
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

data class ServerStoreDto(
  val id: Long,
  val name: String,
  val code: String = "",
  val location: String = "",
  val isActive: Boolean = true,
  val settingsJson: String = "{}",
  val assignedUserIds: List<Long> = emptyList(),
  val currentBalanceCents: Long = 0L,
  val openShiftId: Long? = null,
  val openShiftStatus: String? = null,
)

data class ServerCategoryDto(
  val id: Long,
  val name: String,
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
  val imageUrl: String? = null,
)

data class ServerWarehouseItemDto(
  val productId: Long,
  val code: String,
  val name: String,
  val warehouse: String,
  val quantity: Double,
)

data class ServerStoreInventoryItemDto(
  val storeId: Long,
  val productId: Long,
  val code: String,
  val name: String,
  val category: String = "General",
  val salePriceCents: Long = 0L,
  val minStock: Double = 0.0,
  val quantity: Double = 0.0,
)

data class ServerLowStockAlertDto(
  val storeId: Long?,
  val storeName: String,
  val productId: Long,
  val code: String,
  val name: String,
  val quantity: Double,
  val minStock: Double,
)

data class ServerMyInventoryItemDto(
  val productId: Long,
  val code: String,
  val name: String,
  val salePriceCents: Long,
  val quantity: Double,
  val storeId: Long? = null,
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
  val fromStoreId: Long? = null,
  val toStoreId: Long? = null,
)

data class ServerCashRegisterDto(
  val id: Long,
  val name: String,
  val location: String,
  val openingFloatCents: Long,
  val currentBalanceCents: Long,
  val isActive: Boolean,
)

data class ServerGlobalCycleDto(
  val id: Long,
  val status: String, // "OPEN", "CLOSING", "CLOSED"
  val openedAt: Long = 0L,
  val closedAt: Long? = null,
  val graceEndsAt: Long? = null,
  val openedBy: String = "",
  val notes: String = "",
  val storeShifts: List<ServerStoreShiftDto> = emptyList(),
)

data class ServerStoreShiftDto(
  val id: Long,
  val cycleId: Long? = null,
  val storeId: Long,
  val storeName: String = "",
  val status: String = "OPEN", // "OPEN", "CLOSING_GRACE", "WAITING_COUNT", "COUNTED", "SKIPPED"
  val openingCashCents: Long = 0L,
  val openedAt: Long = 0L,
  val openedBy: String = "",
  val closedAt: Long? = null,
  val graceEndsAt: Long? = null,
  val expectedCashCents: Long = 0L,
  val expectedTransferCents: Long = 0L,
  val countedCashCents: Long? = null,
  val countedTransferCents: Long? = null,
  val salesCount: Int = 0,
  val salesTotalCents: Long = 0L,
  val expensesTotalCents: Long = 0L,
  val inventoryDifferenceCents: Long = 0L,
  val netBalanceCents: Long? = null,
  val notes: String = "",
)

data class ServerShiftOpenResponse(
  val shiftId: Long,
  val registerId: Long,
  val storeId: Long = registerId,
  val cycleId: Long? = null,
  val status: String = "OPEN",
  val reused: Boolean = false,
  val graceEndsAt: Long? = null,
  val openingInventory: Map<Long, Double> = emptyMap(),
)

data class ServerShiftCloseResponse(
  val shiftId: Long,
  val status: String = "WAITING_COUNT",
  val summaryJson: String,
  val expectedCashCents: Long,
  val expectedTransferCents: Long = 0L,
  val countedCashCents: Long,
  val differenceCashCents: Long,
  val inventoryRemainsAssigned: Boolean,
  val cashRegisterBalanceCents: Long,
)

data class ServerPendingClosingsDto(
  val cycleId: Long?,
  val cycleStatus: String?,
  val graceEndsAt: Long? = null,
  val shifts: List<ServerStoreShiftDto> = emptyList(),
)

data class ServerAuditInventoryLineDto(
  val productId: Long,
  val code: String,
  val name: String,
  val expectedQuantity: Double,
  val countedQuantity: Double? = null,
  val salePriceCents: Long = 0L,
  val costPriceCents: Long = 0L,
)

data class ServerShiftAuditPreviewDto(
  val shift: ServerStoreShiftDto,
  val storeCode: String = "",
  val storeName: String = "",
  val expectedCashCents: Long = 0L,
  val expectedTransferCents: Long = 0L,
  val openingCashCents: Long = 0L,
  val salesTotalCents: Long = 0L,
  val cashSalesCents: Long = 0L,
  val transferSalesCents: Long = 0L,
  val returnsTotalCents: Long = 0L,
  val expensesTotalCents: Long = 0L,
  val cashExpensesCents: Long = 0L,
  val transferExpensesCents: Long = 0L,
  val salesCount: Int = 0,
  val expensesCount: Int = 0,
  val inventory: List<ServerAuditInventoryLineDto> = emptyList(),
)

data class ServerFinalizeCountResponse(
  val shift: ServerStoreShiftDto,
  val cycleClosed: Boolean = false,
  val cycleId: Long? = null,
  val summaryJson: String = "{}",
)

data class ServerGlobalCycleStoreSummaryDto(
  val storeId: Long,
  val storeName: String,
  val shiftId: Long? = null,
  val status: String = "",
  val salesTotalCents: Long = 0L,
  val cashExpectedCents: Long = 0L,
  val cashCountedCents: Long = 0L,
  val cashDifferenceCents: Long = 0L,
  val transferExpectedCents: Long = 0L,
  val transferCountedCents: Long = 0L,
  val transferDifferenceCents: Long = 0L,
  val expensesTotalCents: Long = 0L,
  val returnsTotalCents: Long = 0L,
  val inventoryDifferenceCents: Long = 0L,
  val grossProfitCents: Long = 0L,
  val netProfitCents: Long = 0L,
)

data class ServerGlobalCycleSummaryDto(
  val cycleId: Long,
  val status: String,
  val openedAt: Long = 0L,
  val closedAt: Long? = null,
  val stores: List<ServerGlobalCycleStoreSummaryDto> = emptyList(),
  val totalSalesCents: Long = 0L,
  val totalCashExpectedCents: Long = 0L,
  val totalCashCountedCents: Long = 0L,
  val totalCashDifferenceCents: Long = 0L,
  val totalTransferExpectedCents: Long = 0L,
  val totalTransferCountedCents: Long = 0L,
  val totalStoreExpensesCents: Long = 0L,
  val totalGeneralExpensesCents: Long = 0L,
  val totalReturnsCents: Long = 0L,
  val totalShrinkageCents: Long = 0L,
  val totalGrossProfitCents: Long = 0L,
  val totalNetProfitCents: Long = 0L,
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
  val storeId: Long? = null,
  val storeShiftId: Long? = null,
  val attendedBy: String = "",
  val sellerUserId: Long? = null,
)

data class ServerSaleItemDto(
  val id: Long = 0L,
  val saleId: Long = 0L,
  val productId: Long,
  val productCodeSnapshot: String = "",
  val productNameSnapshot: String = "",
  val quantity: Double = 0.0,
  val unitPriceCents: Long = 0L,
  val unitCostCents: Long = 0L,
  val lineTotalCents: Long = 0L,
  val lineCostCents: Long = 0L,
  val returnedQuantity: Double = 0.0,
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
  val storeId: Long? = null,
  val sellerUserId: Long? = null,
  val items: List<ServerSaleItemDto> = emptyList(),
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
  val scope: String = "STORE",
  val storeId: Long? = null,
)

data class ServerSellerStockDelta(
  val productId: Long,
  val quantity: Double,
  val updatedAt: Long,
  val storeId: Long? = null,
)

data class ServerSyncPullResponse(
  val serverTime: Long,
  val products: List<ServerProductDto>,
  val sellerInventory: List<ServerSellerStockDelta>,
  val assignments: List<ServerAssignmentDto>,
  val categories: List<ServerCategoryDto> = emptyList(),
  val stores: List<ServerStoreDto> = emptyList(),
  val storeInventory: List<ServerStoreInventoryItemDto> = emptyList(),
  val currentCycle: ServerGlobalCycleDto? = null,
  val currentShift: ServerStoreShiftDto? = null,
  val paymentAccounts: List<ServerPaymentAccountDto> = emptyList(),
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
  val operationType: String, // "SALE", "EXPENSE", "WAREHOUSE_RECEIPT", "ASSIGNMENT", "TRANSFER"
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

    val cleaned = trimmed.replace(',', '.')

    val withScheme = when {
      cleaned.startsWith("http://", ignoreCase = true) ||
        cleaned.startsWith("https://", ignoreCase = true) -> cleaned
      cleaned.contains("://") -> return null
      else -> "http://$cleaned"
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

  private fun jsonDoubleOrNull(obj: JSONObject, key: String): Double? {
    if (!obj.has(key) || obj.isNull(key)) return null
    val v = obj.opt(key)
    return if (v is Number) v.toDouble() else obj.optString(key).toDoubleOrNull()
  }

  private fun parseLongArray(arr: JSONArray?): List<Long> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val v = arr.opt(i)
        val parsed = when (v) {
          is Number -> v.toLong()
          is String -> v.toLongOrNull()
          is JSONObject -> jsonLongOrNull(v, "id") ?: jsonLongOrNull(v, "store_id") ?: jsonLongOrNull(v, "user_id")
          else -> null
        }
        if (parsed != null && parsed > 0L) add(parsed)
      }
    }
  }

  private fun parseStringArray(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val s = arr.optString(i).trim()
        if (s.isNotEmpty()) add(s)
      }
    }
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
        is JSONObject -> detail.optString("message").ifBlank { detail.toString() }
        else -> obj.optString("error").ifBlank { obj.optString("message") }
          .ifBlank { "Error del servidor (HTTP $statusCode)" }
      }
    }.getOrElse { "Error del servidor (HTTP $statusCode)" }
  }

  fun parseHealth(json: String): ServerHealthDto {
    val obj = JSONObject(json)
    val count = if (obj.has("products")) obj.optInt("products", 0) else obj.optInt("products_count", 0)
    return ServerHealthDto(
      status = obj.optString("status", "ok"),
      service = obj.optString("service", ""),
      database = obj.optString("database", "ok"),
      timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
      productsCount = count,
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
      apiVersion = obj.optString("api_version", "0.2.0"),
      loginEndpoint = obj.optString("login_endpoint", "/auth/login"),
      requiresIndividualLogin = obj.optBoolean("requires_individual_login", true),
      needsSetup = jsonBool(obj, "needs_setup", false) ||
        jsonBool(obj, "requires_setup", false) ||
        jsonBool(obj, "is_initial_setup", false),
      businessName = obj.optString("business_name").takeIf { it.isNotBlank() },
    )
  }

  fun parseUserObject(obj: JSONObject, forceMustChange: Boolean = false): ServerUserDto {
    val perms = parseStringArray(obj.optJSONArray("permissions"))
    val rawRole = obj.optString("role_code")
      .ifBlank { obj.optString("role") }
      .ifBlank { "SELLER" }
    val mustChange = forceMustChange ||
      jsonBool(obj, "must_change_password", false) ||
      jsonBool(obj, "needs_password_change", false) ||
      jsonBool(obj, "is_default_password", false)
    val storeIds = parseLongArray(obj.optJSONArray("assigned_store_ids") ?: obj.optJSONArray("stores"))
    return ServerUserDto(
      id = obj.getLong("id"),
      username = obj.getString("username"),
      displayName = obj.optString("display_name", obj.getString("username")),
      role = rawRole,
      roleCode = rawRole,
      isActive = jsonBool(obj, "active", jsonBool(obj, "is_active", true)),
      createdAt = obj.optLong("created_at", 0L),
      permissions = perms,
      mustChangePassword = mustChange,
      avatarPath = obj.optString("avatar_path").takeIf { it.isNotBlank() && it != "null" },
      avatarUrl = obj.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" },
      assignedStoreIds = storeIds,
      isBootstrap = jsonBool(obj, "is_bootstrap", false),
    )
  }

  fun parseLogin(json: String): ServerLoginResponse {
    val obj = JSONObject(json)
    val userObj = obj.getJSONObject("user")
    val mustChange = jsonBool(obj, "must_change_password", false) ||
      jsonBool(obj, "requires_setup", false)
    return ServerLoginResponse(
      accessToken = obj.getString("access_token"),
      expiresAt = obj.optLong("expires_at", 0L),
      user = parseUserObject(userObj, forceMustChange = mustChange),
    )
  }

  fun parseMe(json: String): ServerUserDto = parseUserObject(JSONObject(json))

  private fun cleanOptionalString(obj: JSONObject, vararg keys: String): String? {
    for (k in keys) {
      val v = obj.optString(k, "").trim()
      if (v.isNotEmpty() && !v.equals("null", ignoreCase = true)) return v
    }
    return null
  }

  fun resolveMediaUrl(baseUrl: String, pathOrUrl: String?): String? {
    val raw = pathOrUrl?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) } ?: return null
    if (
      raw.startsWith("file://", ignoreCase = true) ||
      raw.startsWith("content://", ignoreCase = true) ||
      raw.startsWith("/data/", ignoreCase = true) ||
      raw.startsWith("/storage/", ignoreCase = true) ||
      raw.startsWith("/cache/", ignoreCase = true)
    ) {
      return null
    }
    if (raw.startsWith("data:", ignoreCase = true)) {
      return raw
    }
    val cleanBase = baseUrl.trim().trimEnd('/')
    if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
      val parsed = runCatching { java.net.URI(raw) }.getOrNull()
      val host = parsed?.host?.lowercase().orEmpty()
      if (cleanBase.isNotEmpty() && host in setOf("127.0.0.1", "localhost", "0.0.0.0", "::1", "[::1]")) {
        val path = parsed?.rawPath.orEmpty()
        val query = parsed?.rawQuery?.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
        return "$cleanBase$path$query"
      }
      return raw
    }
    if (raw.startsWith("/")) {
      return if (cleanBase.isNotEmpty()) "$cleanBase$raw" else raw
    }
    if (raw.startsWith("media/", ignoreCase = true)) {
      return if (cleanBase.isNotEmpty()) "$cleanBase/$raw" else "/$raw"
    }
    return if (cleanBase.isNotEmpty()) "$cleanBase/media/$raw" else "/media/$raw"
  }

  fun parsePaymentAccountObject(obj: JSONObject): ServerPaymentAccountDto {
    val accountNum = cleanOptionalString(
      obj,
      "accountOrCardNumber",
      "account_or_card_number",
      "card_number",
      "account_number",
    ).orEmpty()
    val digits = accountNum.filter { it.isDigit() }
    val fallbackLast4 = if (digits.length >= 4) digits.takeLast(4) else accountNum.takeLast(4)
    val rawQr = cleanOptionalString(
      obj,
      "qrUrl",
      "qr_url",
      "qrImageUrl",
      "qr_image_url",
      "qrImagePath",
      "qr_image_path",
      "qrImageName",
      "qr_image_name",
    )
    return ServerPaymentAccountDto(
      id = obj.optLong("id", 0L),
      holderName = cleanOptionalString(obj, "holderName", "holder_name").orEmpty(),
      bankName = cleanOptionalString(obj, "bankName", "bank_name").orEmpty(),
      accountOrCardNumber = accountNum,
      lastFourDigits = cleanOptionalString(obj, "lastFourDigits", "last_four_digits") ?: fallbackLast4,
      phoneNumber = cleanOptionalString(obj, "phoneNumber", "phone_number").orEmpty(),
      currencyCode = (cleanOptionalString(obj, "currencyCode", "currency_code") ?: "CUP").uppercase(),
      qrUrl = rawQr,
      qrBase64 = cleanOptionalString(obj, "qrBase64", "qr_base64"),
      supportsTransfer = jsonBool(obj, "supportsTransfer", jsonBool(obj, "supports_transfer", true)),
      supportsTransfermovil = jsonBool(obj, "supportsTransfermovil", jsonBool(obj, "supports_transfermovil", true)),
      isActive = jsonBool(obj, "isActive", jsonBool(obj, "is_active", true)),
      createdAt = obj.optLong("createdAt", obj.optLong("created_at", System.currentTimeMillis())),
    )
  }

  fun parsePaymentAccounts(json: String): List<ServerPaymentAccountDto> {
    val trimmed = json.trim()
    if (trimmed.isEmpty() || trimmed == "null") return emptyList()
    val arr = if (trimmed.startsWith("[")) {
      JSONArray(trimmed)
    } else {
      val obj = JSONObject(trimmed)
      obj.optJSONArray("payment_accounts")
        ?: obj.optJSONArray("paymentAccounts")
        ?: obj.optJSONArray("accounts")
        ?: obj.optJSONArray("items")
        ?: JSONArray()
    }
    return buildList {
      for (i in 0 until arr.length()) {
        arr.optJSONObject(i)?.let { add(parsePaymentAccountObject(it)) }
      }
    }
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
    val accountsArr = obj.optJSONArray("payment_accounts") ?: obj.optJSONArray("paymentAccounts")
    val accounts = if (accountsArr != null) parsePaymentAccounts(accountsArr.toString()) else emptyList()
    return ServerBusinessConfigDto(
      businessName = bizName,
      ownerName = owner,
      currencyCode = currCode,
      currencySymbol = currSymbol,
      dateFormatPattern = dateFmt,
      reportHeaderInfo = header,
      reportFooterNote = footer,
      paymentAccounts = accounts,
    )
  }

  fun parseUsers(json: String): List<ServerUserDto> {
    val trimmed = json.trim()
    val arr = if (trimmed.startsWith("[")) JSONArray(trimmed)
    else JSONObject(trimmed).optJSONArray("users") ?: JSONObject(trimmed).optJSONArray("items") ?: JSONArray()
    return buildList {
      for (i in 0 until arr.length()) {
        add(parseUserObject(arr.getJSONObject(i)))
      }
    }
  }

  fun parseRoles(json: String): List<ServerRoleDto> {
    val arr = JSONArray(json)
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        add(
          ServerRoleDto(
            id = obj.getLong("id"),
            code = obj.getString("code"),
            name = obj.optString("name", obj.getString("code")),
            description = obj.optString("description", ""),
            isSystem = jsonBool(obj, "is_system", false),
            permissions = parseStringArray(obj.optJSONArray("permissions")),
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

  fun parseStoreObject(obj: JSONObject): ServerStoreDto {
    val userIds = parseLongArray(obj.optJSONArray("assigned_user_ids") ?: obj.optJSONArray("user_ids"))
    val openShiftObj = obj.optJSONObject("open_shift") ?: obj.optJSONObject("current_shift")
    return ServerStoreDto(
      id = obj.getLong("id"),
      name = obj.optString("name", "Tienda ${obj.optLong("id")}"),
      code = obj.optString("code", ""),
      location = obj.optString("location", ""),
      isActive = jsonBool(obj, "is_active", jsonBool(obj, "active", true)),
      settingsJson = obj.optJSONObject("settings")?.toString() ?: obj.optString("settings", "{}"),
      assignedUserIds = userIds,
      currentBalanceCents = obj.optLong("current_balance_cents", obj.optLong("cash_balance_cents", 0L)),
      openShiftId = jsonLongOrNull(obj, "open_shift_id") ?: openShiftObj?.let { jsonLongOrNull(it, "id") ?: jsonLongOrNull(it, "shift_id") },
      openShiftStatus = obj.optString("open_shift_status").ifBlank { openShiftObj?.optString("status").orEmpty() }.takeIf { it.isNotBlank() },
    )
  }

  fun parseStores(json: String): List<ServerStoreDto> {
    val trimmed = json.trim()
    val arr = if (trimmed.startsWith("[")) JSONArray(trimmed)
    else JSONObject(trimmed).optJSONArray("stores") ?: JSONObject(trimmed).optJSONArray("items") ?: JSONArray()
    return buildList {
      for (i in 0 until arr.length()) {
        add(parseStoreObject(arr.getJSONObject(i)))
      }
    }
  }

  fun parseCategories(json: String): List<ServerCategoryDto> {
    val trimmed = json.trim()
    val arr = if (trimmed.startsWith("[")) JSONArray(trimmed)
    else JSONObject(trimmed).optJSONArray("categories") ?: JSONArray()
    return buildList {
      for (i in 0 until arr.length()) {
        val item = arr.opt(i)
        when (item) {
          is JSONObject -> {
            val name = item.optString("name").trim()
            if (name.isNotEmpty()) {
              add(ServerCategoryDto(id = item.optLong("id", 0L), name = name))
            }
          }
          is String -> {
            val name = item.trim()
            if (name.isNotEmpty()) add(ServerCategoryDto(id = 0L, name = name))
          }
        }
      }
    }
  }

  fun parseProductObject(obj: JSONObject): ServerProductDto {
    val hasStock = obj.has("stock") && !obj.isNull("stock")
    val rawImgUrl = cleanOptionalString(
      obj,
      "imageUrl",
      "image_url",
      "imagePath",
      "image_path",
      "photoUrl",
      "photo_url",
      "mediaUrl",
      "media_url",
      "fileUrl",
      "file_url",
      "thumbnailUrl",
      "thumbnail_url",
      "avatarUrl",
      "avatar_url",
    ) ?: obj.optJSONObject("image")?.let { imgObj ->
      cleanOptionalString(imgObj, "url", "image_url", "path")
    } ?: cleanOptionalString(obj, "image")?.takeIf {
      it.startsWith("/") || it.startsWith("http", ignoreCase = true) || it.startsWith("data:", ignoreCase = true)
    } ?: cleanOptionalString(obj, "imageName", "image_name")?.let { imgName ->
      if (imgName.startsWith("/") || imgName.startsWith("http", ignoreCase = true)) imgName else "/media/$imgName"
    } ?: cleanOptionalString(obj, "image_base64", "imageBase64")?.let { b64 ->
      if (b64.startsWith("data:", ignoreCase = true)) b64 else "data:image/jpeg;base64,$b64"
    }
    return ServerProductDto(
      id = obj.getLong("id"),
      code = obj.getString("code"),
      name = obj.getString("name"),
      description = obj.optString("description", ""),
      category = obj.optString("category", "General").ifBlank { "General" },
      costPriceCents = obj.optLong("costPriceCents", obj.optLong("cost_price_cents", 0L)),
      salePriceCents = obj.optLong("salePriceCents", obj.optLong("sale_price_cents", 0L)),
      stock = if (hasStock) obj.optDouble("stock", 0.0) else null,
      minStock = obj.optDouble("minStock", obj.optDouble("min_stock", 0.0)),
      isActive = jsonBool(obj, "isActive", jsonBool(obj, "is_active", true)),
      updatedAt = obj.optLong("updatedAt", obj.optLong("updated_at", System.currentTimeMillis())),
      imageUrl = rawImgUrl,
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

  fun parseStoreInventoryItem(obj: JSONObject, fallbackStoreId: Long = 0L): ServerStoreInventoryItemDto {
    return ServerStoreInventoryItemDto(
      storeId = obj.optLong("store_id", fallbackStoreId),
      productId = obj.optLong("product_id", obj.optLong("id", 0L)),
      code = obj.optString("code", ""),
      name = obj.optString("name", ""),
      category = obj.optString("category", "General").ifBlank { "General" },
      salePriceCents = obj.optLong("salePriceCents", obj.optLong("sale_price_cents", 0L)),
      minStock = obj.optDouble("minStock", obj.optDouble("min_stock", 0.0)),
      quantity = obj.optDouble("quantity", obj.optDouble("stock", 0.0)),
    )
  }

  fun parseStoreInventory(json: String, storeId: Long = 0L): List<ServerStoreInventoryItemDto> {
    val trimmed = json.trim()
    val arr = if (trimmed.startsWith("[")) JSONArray(trimmed)
    else JSONObject(trimmed).optJSONArray("items") ?: JSONObject(trimmed).optJSONArray("inventory") ?: JSONArray()
    return buildList {
      for (i in 0 until arr.length()) {
        val item = parseStoreInventoryItem(arr.getJSONObject(i), storeId)
        if (item.productId > 0L) add(item)
      }
    }
  }

  fun parseLowStockAlerts(json: String): List<ServerLowStockAlertDto> {
    val trimmed = json.trim()
    val arr = if (trimmed.startsWith("[")) JSONArray(trimmed)
    else JSONObject(trimmed).optJSONArray("items") ?: JSONObject(trimmed).optJSONArray("alerts") ?: JSONArray()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        add(
          ServerLowStockAlertDto(
            storeId = jsonLongOrNull(obj, "store_id"),
            storeName = obj.optString("store_name").ifBlank {
              if (jsonLongOrNull(obj, "store_id") == null) "Almacén General" else "Tienda #${obj.optLong("store_id")}"
            },
            productId = obj.optLong("product_id", obj.optLong("id", 0L)),
            code = obj.optString("code", ""),
            name = obj.optString("name", ""),
            quantity = obj.optDouble("quantity", obj.optDouble("stock", 0.0)),
            minStock = obj.optDouble("min_stock", obj.optDouble("minStock", 0.0)),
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
            salePriceCents = obj.optLong("salePriceCents", obj.optLong("sale_price_cents", 0L)),
            quantity = obj.optDouble("quantity", 0.0),
            storeId = jsonLongOrNull(obj, "store_id"),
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
      fromStoreId = jsonLongOrNull(obj, "from_store_id"),
      toStoreId = jsonLongOrNull(obj, "to_store_id"),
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
            name = obj.optString("name", "Tienda"),
            location = obj.optString("location", ""),
            openingFloatCents = obj.optLong("opening_float_cents", 0L),
            currentBalanceCents = obj.optLong("current_balance_cents", 0L),
            isActive = jsonBool(obj, "active", jsonBool(obj, "is_active", true)),
          )
        )
      }
    }
  }

  fun parseStoreShiftObject(obj: JSONObject): ServerStoreShiftDto {
    val summaryObj = obj.optJSONObject("summary")
    return ServerStoreShiftDto(
      id = jsonLongOrNull(obj, "shift_id") ?: obj.optLong("id", 0L),
      cycleId = jsonLongOrNull(obj, "cycle_id"),
      storeId = jsonLongOrNull(obj, "store_id") ?: obj.optLong("register_id", 0L),
      storeName = obj.optString("store_name").ifBlank { obj.optString("name") },
      status = obj.optString("status", "OPEN"),
      openingCashCents = obj.optLong("opening_cash_cents", 0L),
      openedAt = obj.optLong("opened_at", 0L),
      openedBy = obj.optString("opened_by", obj.optString("username", "")),
      closedAt = jsonLongOrNull(obj, "closed_at"),
      graceEndsAt = jsonLongOrNull(obj, "grace_ends_at"),
      expectedCashCents = obj.optLong("expected_cash_cents", obj.optLong("cash_expected_cents", 0L)),
      expectedTransferCents = obj.optLong("expected_transfer_cents", obj.optLong("transfer_expected_cents", 0L)),
      countedCashCents = jsonLongOrNull(obj, "counted_cash_cents"),
      countedTransferCents = jsonLongOrNull(obj, "counted_transfer_cents"),
      salesCount = obj.optInt("sales_count", 0),
      salesTotalCents = obj.optLong("sales_total_cents", 0L),
      expensesTotalCents = obj.optLong("expenses_total_cents", 0L),
      inventoryDifferenceCents = jsonLongOrNull(obj, "inventory_difference_cents")
        ?: jsonLongOrNull(obj, "stock_difference_cents")
        ?: summaryObj?.let { jsonLongOrNull(it, "inventory_difference_cents") ?: jsonLongOrNull(it, "stock_diff_cents") }
        ?: 0L,
      netBalanceCents = jsonLongOrNull(obj, "net_balance_cents")
        ?: summaryObj?.let { jsonLongOrNull(it, "net_balance_cents") },
      notes = obj.optString("notes", ""),
    )
  }

  fun parseGlobalCycle(json: String): ServerGlobalCycleDto? {
    val trimmed = json.trim()
    if (trimmed.isEmpty() || trimmed == "null" || trimmed == "{}") return null
    val obj = JSONObject(trimmed)
    val root = obj.optJSONObject("cycle") ?: obj
    val id = jsonLongOrNull(root, "cycle_id") ?: jsonLongOrNull(root, "id") ?: return null
    val shiftsArr = obj.optJSONArray("shifts")
      ?: obj.optJSONArray("store_shifts")
      ?: root.optJSONArray("shifts")
      ?: root.optJSONArray("store_shifts")
      ?: JSONArray()
    val shifts = buildList {
      for (i in 0 until shiftsArr.length()) {
        val s = parseStoreShiftObject(shiftsArr.getJSONObject(i))
        if (s.id > 0L || s.storeId > 0L) add(s)
      }
    }
    return ServerGlobalCycleDto(
      id = id,
      status = root.optString("status", "OPEN"),
      openedAt = root.optLong("opened_at", 0L),
      closedAt = jsonLongOrNull(root, "closed_at"),
      graceEndsAt = jsonLongOrNull(root, "grace_ends_at") ?: jsonLongOrNull(obj, "grace_ends_at"),
      openedBy = root.optString("opened_by", ""),
      notes = root.optString("notes", ""),
      storeShifts = shifts,
    )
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
    val sid = obj.optLong("shift_id", obj.optLong("id", 0L))
    val stId = jsonLongOrNull(obj, "store_id") ?: obj.optLong("register_id", 1L)
    return ServerShiftOpenResponse(
      shiftId = sid,
      registerId = obj.optLong("register_id", stId),
      storeId = stId,
      cycleId = jsonLongOrNull(obj, "cycle_id"),
      status = obj.optString("status", "OPEN"),
      reused = jsonBool(obj, "reused", false),
      graceEndsAt = jsonLongOrNull(obj, "grace_ends_at"),
      openingInventory = inv,
    )
  }

  fun parseShiftClose(json: String): ServerShiftCloseResponse {
    val obj = JSONObject(json)
    val summary = obj.optJSONObject("summary") ?: JSONObject()
    val expCash = jsonLongOrNull(obj, "expected_cash_cents")
      ?: summary.optLong("cash_expected_cents", summary.optLong("expected_cash_cents", 0L))
    val expTransfer = jsonLongOrNull(obj, "expected_transfer_cents")
      ?: summary.optLong("transfer_expected_cents", summary.optLong("expected_transfer_cents", 0L))
    return ServerShiftCloseResponse(
      shiftId = obj.optLong("shift_id", obj.optLong("id", 0L)),
      status = obj.optString("status", "WAITING_COUNT"),
      summaryJson = summary.toString(),
      expectedCashCents = expCash,
      expectedTransferCents = expTransfer,
      countedCashCents = summary.optLong("cash_counted_cents", 0L),
      differenceCashCents = summary.optLong("cash_difference_cents", 0L),
      inventoryRemainsAssigned = obj.optBoolean("inventory_remains_assigned", true),
      cashRegisterBalanceCents = obj.optLong("cash_register_balance_cents", 0L),
    )
  }

  fun parsePendingClosings(json: String): ServerPendingClosingsDto {
    val obj = JSONObject(json)
    val arr = obj.optJSONArray("shifts") ?: JSONArray()
    val shifts = buildList {
      for (i in 0 until arr.length()) {
        add(parseStoreShiftObject(arr.getJSONObject(i)))
      }
    }
    return ServerPendingClosingsDto(
      cycleId = jsonLongOrNull(obj, "cycle_id"),
      cycleStatus = obj.optString("cycle_status").ifBlank { obj.optString("status") }.takeIf { it.isNotBlank() },
      graceEndsAt = jsonLongOrNull(obj, "grace_ends_at"),
      shifts = shifts,
    )
  }

  fun parseShiftAuditPreview(json: String): ServerShiftAuditPreviewDto {
    val obj = JSONObject(json)
    val shiftObj = obj.optJSONObject("shift") ?: obj
    val shift = parseStoreShiftObject(shiftObj)
    val expected = obj.optJSONObject("expected") ?: obj
    val invArr = obj.optJSONArray("inventory") ?: JSONArray()
    val inv = buildList {
      for (i in 0 until invArr.length()) {
        val item = invArr.getJSONObject(i)
        val pid = jsonLongOrNull(item, "product_id") ?: jsonLongOrNull(item, "id") ?: continue
        add(
          ServerAuditInventoryLineDto(
            productId = pid,
            code = item.optString("code", ""),
            name = item.optString("name", ""),
            expectedQuantity = item.optDouble("expected_quantity", item.optDouble("quantity", item.optDouble("stock", 0.0))),
            countedQuantity = jsonDoubleOrNull(item, "counted_quantity"),
            salePriceCents = item.optLong("sale_price_cents", item.optLong("salePriceCents", 0L)),
            costPriceCents = item.optLong("cost_price_cents", item.optLong("costPriceCents", 0L)),
          )
        )
      }
    }
    val salesArr = obj.optJSONArray("sales")
    val expArr = obj.optJSONArray("expenses")
    return ServerShiftAuditPreviewDto(
      shift = shift,
      storeCode = obj.optString("store_code", ""),
      storeName = obj.optString("store_name", shift.storeName),
      expectedCashCents = expected.optLong("cash_expected_cents", expected.optLong("expected_cash_cents", shift.expectedCashCents)),
      expectedTransferCents = expected.optLong("transfer_expected_cents", expected.optLong("expected_transfer_cents", shift.expectedTransferCents)),
      openingCashCents = expected.optLong("opening_cash_cents", shift.openingCashCents),
      salesTotalCents = expected.optLong("sales_total_cents", shift.salesTotalCents),
      cashSalesCents = expected.optLong("cash_sales_cents", 0L),
      transferSalesCents = expected.optLong("transfer_sales_cents", 0L),
      returnsTotalCents = expected.optLong("returns_total_cents", 0L),
      expensesTotalCents = expected.optLong("expenses_total_cents", shift.expensesTotalCents),
      cashExpensesCents = expected.optLong("cash_expenses_cents", 0L),
      transferExpensesCents = expected.optLong("transfer_expenses_cents", 0L),
      salesCount = expected.optInt("sales_count", salesArr?.length() ?: shift.salesCount),
      expensesCount = expected.optInt("expenses_count", expArr?.length() ?: 0),
      inventory = inv,
    )
  }

  fun parseFinalizeCount(json: String): ServerFinalizeCountResponse {
    val obj = JSONObject(json)
    val shiftObj = obj.optJSONObject("shift") ?: obj
    return ServerFinalizeCountResponse(
      shift = parseStoreShiftObject(shiftObj),
      cycleClosed = jsonBool(obj, "cycle_closed", false),
      cycleId = jsonLongOrNull(obj, "cycle_id"),
      summaryJson = obj.optJSONObject("summary")?.toString() ?: "{}",
    )
  }

  fun parseGlobalCycleSummary(json: String): ServerGlobalCycleSummaryDto {
    val obj = JSONObject(json)
    val totals = obj.optJSONObject("totals") ?: obj
    val storesArr = obj.optJSONArray("stores") ?: JSONArray()
    val stores = buildList {
      for (i in 0 until storesArr.length()) {
        val sObj = storesArr.getJSONObject(i)
        add(
          ServerGlobalCycleStoreSummaryDto(
            storeId = sObj.optLong("store_id", sObj.optLong("id", 0L)),
            storeName = sObj.optString("store_name", sObj.optString("name", "Tienda")),
            shiftId = jsonLongOrNull(sObj, "shift_id"),
            status = sObj.optString("status", ""),
            salesTotalCents = sObj.optLong("sales_total_cents", 0L),
            cashExpectedCents = sObj.optLong("cash_expected_cents", 0L),
            cashCountedCents = sObj.optLong("cash_counted_cents", 0L),
            cashDifferenceCents = sObj.optLong("cash_difference_cents", 0L),
            transferExpectedCents = sObj.optLong("transfer_expected_cents", 0L),
            transferCountedCents = sObj.optLong("transfer_counted_cents", 0L),
            transferDifferenceCents = sObj.optLong("transfer_difference_cents", 0L),
            expensesTotalCents = sObj.optLong("expenses_total_cents", 0L),
            returnsTotalCents = sObj.optLong("returns_total_cents", 0L),
            inventoryDifferenceCents = sObj.optLong("inventory_difference_cents", 0L),
            grossProfitCents = sObj.optLong("gross_profit_cents", 0L),
            netProfitCents = sObj.optLong("net_profit_cents", 0L),
          )
        )
      }
    }
    return ServerGlobalCycleSummaryDto(
      cycleId = obj.optLong("cycle_id", obj.optLong("id", 0L)),
      status = obj.optString("status", "CLOSED"),
      openedAt = obj.optLong("opened_at", 0L),
      closedAt = jsonLongOrNull(obj, "closed_at"),
      stores = stores,
      totalSalesCents = totals.optLong("sales_total_cents", totals.optLong("total_sales_cents", 0L)),
      totalCashExpectedCents = totals.optLong("cash_expected_cents", 0L),
      totalCashCountedCents = totals.optLong("cash_counted_cents", 0L),
      totalCashDifferenceCents = totals.optLong("cash_difference_cents", 0L),
      totalTransferExpectedCents = totals.optLong("transfer_expected_cents", 0L),
      totalTransferCountedCents = totals.optLong("transfer_counted_cents", 0L),
      totalStoreExpensesCents = totals.optLong("store_expenses_cents", totals.optLong("expenses_store_cents", 0L)),
      totalGeneralExpensesCents = totals.optLong("general_expenses_cents", totals.optLong("expenses_general_cents", 0L)),
      totalReturnsCents = totals.optLong("returns_total_cents", 0L),
      totalShrinkageCents = totals.optLong("shrinkage_cents", 0L),
      totalGrossProfitCents = totals.optLong("gross_profit_cents", 0L),
      totalNetProfitCents = totals.optLong("net_profit_cents", totals.optLong("profit_cents", 0L)),
    )
  }

  fun parseGlobalClose(json: String): ServerGlobalCloseResponse {
    val obj = JSONObject(json)
    return ServerGlobalCloseResponse(
      closingId = obj.optLong("closing_id", obj.optLong("cycle_id", 0L)),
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
      storeId = jsonLongOrNull(obj, "store_id"),
      storeShiftId = jsonLongOrNull(obj, "store_shift_id"),
      attendedBy = obj.optString("attended_by", ""),
      sellerUserId = jsonLongOrNull(obj, "seller_user_id"),
    )
  }

  fun parseSales(json: String): List<ServerSaleDto> {
    val trimmed = json.trim()
    val arr = if (trimmed.startsWith("[")) {
      JSONArray(trimmed)
    } else {
      val root = JSONObject(trimmed)
      root.optJSONArray("sales") ?: root.optJSONArray("items") ?: JSONArray()
    }
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        parseSaleObject(obj)?.let(::add)
      }
    }
  }

  fun parseSaleDetail(json: String): ServerSaleDto? {
    val trimmed = json.trim()
    if (trimmed.isEmpty() || trimmed == "null" || trimmed == "{}") return null
    val root = JSONObject(trimmed)
    val saleObj = root.optJSONObject("sale") ?: root.optJSONObject("data") ?: root
    val rootItems = root.optJSONArray("items")
      ?: root.optJSONArray("sale_items")
      ?: root.optJSONArray("saleItems")
      ?: root.optJSONArray("lines")
      ?: root.optJSONArray("sale_lines")
    val parsed = parseSaleObject(saleObj) ?: return null
    return if (parsed.items.isEmpty() && rootItems != null && rootItems.length() > 0) {
      parsed.copy(items = parseSaleItemsArray(parsed.id, rootItems))
    } else {
      parsed
    }
  }

  fun parseSaleItemsResponse(saleId: Long, json: String): List<ServerSaleItemDto> {
    val trimmed = json.trim()
    if (trimmed.isEmpty() || trimmed == "null" || trimmed == "{}") return emptyList()
    val arr = if (trimmed.startsWith("[")) {
      JSONArray(trimmed)
    } else {
      val root = JSONObject(trimmed)
      val inner = root.optJSONObject("sale") ?: root.optJSONObject("data") ?: root
      inner.optJSONArray("items")
        ?: inner.optJSONArray("sale_items")
        ?: inner.optJSONArray("saleItems")
        ?: inner.optJSONArray("lines")
        ?: inner.optJSONArray("sale_lines")
        ?: JSONArray()
    }
    return parseSaleItemsArray(saleId, arr)
  }

  private fun jsonMoneyAsCents(obj: JSONObject, centsKeys: List<String>, decimalKeys: List<String>): Long? {
    for (k in centsKeys) {
      jsonLongOrNull(obj, k)?.let { return it }
    }
    for (k in decimalKeys) {
      if (obj.has(k) && !obj.isNull(k)) {
        val raw = obj.opt(k)
        val dbl = when (raw) {
          is Number -> raw.toDouble()
          is String -> raw.trim().replace(",", ".").toDoubleOrNull()
          else -> null
        }
        if (dbl != null && dbl.isFinite()) return kotlin.math.round(dbl * 100.0).toLong()
      }
    }
    return null
  }

  private fun parseSaleItemsArray(saleId: Long, itemsArr: JSONArray): List<ServerSaleItemDto> = buildList {
    for (j in 0 until itemsArr.length()) {
      val it = itemsArr.optJSONObject(j) ?: continue
      val nestedProduct = it.optJSONObject("product")
      val pid = jsonLongOrNull(it, "product_id")
        ?: jsonLongOrNull(it, "productId")
        ?: jsonLongOrNull(it, "id_product")
        ?: nestedProduct?.let { jsonLongOrNull(it, "id") ?: jsonLongOrNull(it, "product_id") }
        ?: 0L
      val itemId = jsonLongOrNull(it, "id") ?: jsonLongOrNull(it, "sale_item_id") ?: 0L
      val codeSnap = cleanOptionalString(
        it,
        "productCodeSnapshot",
        "product_code_snapshot",
        "code",
        "product_code",
      ) ?: nestedProduct?.let { cleanOptionalString(it, "code", "product_code") }.orEmpty()
      val nameSnap = cleanOptionalString(
        it,
        "productNameSnapshot",
        "product_name_snapshot",
        "name",
        "product_name",
      ) ?: nestedProduct?.let { cleanOptionalString(it, "name", "product_name") }.orEmpty()
      if (pid <= 0L && codeSnap.isBlank() && nameSnap.isBlank() && itemId <= 0L) continue
      val qty = it.optDouble("quantity", it.optDouble("qty", 0.0))
      val retQty = it.optDouble(
        "returnedQuantity",
        it.optDouble("returned_quantity", it.optDouble("qty_returned", 0.0)),
      )
      val unitPrice = jsonMoneyAsCents(
        it,
        centsKeys = listOf("unitPriceCents", "unit_price_cents", "price_cents"),
        decimalKeys = listOf("unit_price", "unitPrice", "price"),
      ) ?: 0L
      val unitCost = jsonMoneyAsCents(
        it,
        centsKeys = listOf("unitCostCents", "unit_cost_cents", "cost_cents"),
        decimalKeys = listOf("unit_cost", "unitCost", "cost"),
      ) ?: 0L
      val lineTotal = jsonMoneyAsCents(
        it,
        centsKeys = listOf("lineTotalCents", "line_total_cents", "total_cents"),
        decimalKeys = listOf("line_total", "lineTotal", "total", "subtotal"),
      ) ?: kotlin.math.round(unitPrice * qty).toLong()
      val lineCost = jsonMoneyAsCents(
        it,
        centsKeys = listOf("lineCostCents", "line_cost_cents", "cost_total_cents"),
        decimalKeys = listOf("line_cost", "lineCost"),
      ) ?: kotlin.math.round(unitCost * qty).toLong()
      add(
        ServerSaleItemDto(
          id = itemId,
          saleId = saleId,
          productId = pid,
          productCodeSnapshot = codeSnap,
          productNameSnapshot = nameSnap.ifBlank { codeSnap.ifBlank { "Producto #$pid" } },
          quantity = qty,
          unitPriceCents = unitPrice,
          unitCostCents = unitCost,
          lineTotalCents = lineTotal,
          lineCostCents = lineCost,
          returnedQuantity = retQty,
        )
      )
    }
  }

  private fun parseSaleObject(obj: JSONObject): ServerSaleDto? {
    val saleId = jsonLongOrNull(obj, "id") ?: jsonLongOrNull(obj, "sale_id") ?: return null
    val itemsArr = obj.optJSONArray("items")
      ?: obj.optJSONArray("sale_items")
      ?: obj.optJSONArray("saleItems")
      ?: obj.optJSONArray("lines")
      ?: obj.optJSONArray("sale_lines")
      ?: obj.optJSONArray("saleLines")
      ?: obj.optJSONArray("details")
      ?: obj.optJSONArray("products")
    val parsedItems = if (itemsArr != null) parseSaleItemsArray(saleId, itemsArr) else emptyList()
    val rawMethod = cleanOptionalString(obj, "paymentMethod", "payment_method") ?: "Efectivo"
    val normalizedMethod = when (rawMethod.trim().uppercase()) {
      "CASH", "EFECTIVO" -> "Efectivo"
      "TRANSFERMOVIL", "TRANSFERMÓVIL", "TRANSFER", "TRANSFERENCIA", "TARJETA", "CARD" -> "Transfermóvil"
      else -> rawMethod
    }
    return ServerSaleDto(
      id = saleId,
      receiptNumber = cleanOptionalString(obj, "receiptNumber", "receipt_number").orEmpty(),
      clientOperationId = cleanOptionalString(obj, "clientOperationId", "client_operation_id", "operation_id")
        ?: "srv-sale-$saleId",
      customerName = cleanOptionalString(obj, "customerName", "customer_name").orEmpty(),
      currencyCode = cleanOptionalString(obj, "currencyCode", "currency_code") ?: "CUP",
      currencySymbol = cleanOptionalString(obj, "currencySymbol", "currency_symbol") ?: "CUP ",
      subtotalCents = jsonLongOrNull(obj, "subtotalCents") ?: obj.optLong("subtotal_cents", 0L),
      discountCents = jsonLongOrNull(obj, "discountCents") ?: obj.optLong("discount_cents", 0L),
      totalCents = jsonLongOrNull(obj, "totalCents") ?: obj.optLong("total_cents", 0L),
      totalCostCents = jsonLongOrNull(obj, "totalCostCents") ?: obj.optLong("total_cost_cents", 0L),
      grossProfitCents = jsonLongOrNull(obj, "grossProfitCents") ?: obj.optLong("gross_profit_cents", 0L),
      paymentMethod = normalizedMethod,
      paymentAccountId = jsonLongOrNull(obj, "paymentAccountId") ?: jsonLongOrNull(obj, "payment_account_id"),
      paymentAccountLabel = cleanOptionalString(obj, "paymentAccountLabel", "payment_account_label").orEmpty(),
      amountPaidCents = jsonLongOrNull(obj, "amountPaidCents") ?: obj.optLong("amount_paid_cents", 0L),
      changeCents = jsonLongOrNull(obj, "changeCents") ?: obj.optLong("change_cents", 0L),
      notes = cleanOptionalString(obj, "notes").orEmpty(),
      performedBy = cleanOptionalString(
        obj,
        "performedBy",
        "performed_by",
        "attended_by",
        "seller_username",
        "username",
      ).orEmpty(),
      timestamp = jsonLongOrNull(obj, "timestamp")
        ?: jsonLongOrNull(obj, "created_at")
        ?: jsonLongOrNull(obj, "createdAt")
        ?: 0L,
      shiftId = jsonLongOrNull(obj, "shiftId")
        ?: jsonLongOrNull(obj, "store_shift_id")
        ?: jsonLongOrNull(obj, "shift_id"),
      returnedCents = jsonLongOrNull(obj, "returnedCents") ?: obj.optLong("returned_cents", 0L),
      returnedCostCents = jsonLongOrNull(obj, "returnedCostCents") ?: obj.optLong("returned_cost_cents", 0L),
      returnNotes = cleanOptionalString(obj, "returnNotes", "return_notes").orEmpty(),
      storeId = jsonLongOrNull(obj, "storeId")
        ?: jsonLongOrNull(obj, "store_id")
        ?: obj.optJSONObject("store")?.let { jsonLongOrNull(it, "id") },
      sellerUserId = jsonLongOrNull(obj, "sellerUserId") ?: jsonLongOrNull(obj, "seller_user_id"),
      items = parsedItems,
    )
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
            shiftId = jsonLongOrNull(obj, "shiftId") ?: jsonLongOrNull(obj, "store_shift_id"),
            scope = obj.optString("scope", if (jsonLongOrNull(obj, "storeId") != null || jsonLongOrNull(obj, "store_id") != null) "STORE" else "GENERAL"),
            storeId = jsonLongOrNull(obj, "storeId") ?: jsonLongOrNull(obj, "store_id"),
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
            storeId = jsonLongOrNull(sObj, "store_id"),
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
    val catsArr = obj.optJSONArray("categories")
    val cats = if (catsArr != null) parseCategories(catsArr.toString()) else emptyList()
    val storesArr = obj.optJSONArray("stores")
    val stores = if (storesArr != null) parseStores(storesArr.toString()) else emptyList()
    val storeInvArr = obj.optJSONArray("store_inventory")
    val storeInv = if (storeInvArr != null) parseStoreInventory(storeInvArr.toString()) else emptyList()
    val cycleObj = obj.optJSONObject("current_cycle")
    val currentCycle = cycleObj?.let { parseGlobalCycle(it.toString()) }
    val shiftObj = obj.optJSONObject("shiftStatus") ?: obj.optJSONObject("current_shift")
    val currentShift = shiftObj?.let { parseStoreShiftObject(it) }?.takeIf { it.id > 0L }
    val paymentAccArr = obj.optJSONArray("payment_accounts") ?: obj.optJSONArray("paymentAccounts")
    val paymentAccounts = if (paymentAccArr != null) parsePaymentAccounts(paymentAccArr.toString()) else emptyList()

    return ServerSyncPullResponse(
      serverTime = obj.optLong("server_time", System.currentTimeMillis()),
      products = prods,
      sellerInventory = stock,
      assignments = assigns,
      categories = cats,
      stores = stores,
      storeInventory = storeInv,
      currentCycle = currentCycle,
      currentShift = currentShift,
      paymentAccounts = paymentAccounts,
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

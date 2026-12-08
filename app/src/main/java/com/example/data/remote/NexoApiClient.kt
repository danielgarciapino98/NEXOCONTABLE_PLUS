package com.example.data.remote

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class NexoApiClient(
  private val httpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .build(),
) {
  private val jsonMedia = "application/json; charset=utf-8".toMediaType()

  suspend fun getHealth(baseUrl: String): Result<ServerHealthDto> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/health", token = null, bodyJson = null)
      ServerJsonParser.parseHealth(raw)
    }
  }

  suspend fun getConnectInfo(baseUrl: String): Result<ServerConnectInfoDto> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/connect", token = null, bodyJson = null)
      ServerJsonParser.parseConnectInfo(raw)
    }
  }

  suspend fun login(
    baseUrl: String,
    username: String,
    password: String,
    deviceName: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" },
  ): Result<ServerLoginResponse> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("username", username.trim())
        put("password", password)
        put("device_name", deviceName)
      }.toString()
      val raw = execute("POST", baseUrl, "/auth/login", token = null, bodyJson = body)
      ServerJsonParser.parseLogin(raw)
    }
  }

  suspend fun getMe(baseUrl: String, token: String): Result<ServerUserDto> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/auth/me", token = token, bodyJson = null)
      ServerJsonParser.parseMe(raw)
    }
  }

  suspend fun changeOwnPassword(
    baseUrl: String,
    token: String,
    currentPassword: String,
    newPassword: String,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("current_password", currentPassword)
        put("new_password", newPassword)
      }.toString()
      execute("POST", baseUrl, "/auth/change-password", token = token, bodyJson = body)
      Unit
    }
  }

  suspend fun getUsers(baseUrl: String, token: String): Result<List<ServerUserDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/users", token = token, bodyJson = null)
      ServerJsonParser.parseUsers(raw)
    }
  }

  suspend fun createUser(
    baseUrl: String,
    token: String,
    username: String,
    displayName: String,
    password: String,
    roleCode: String,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("username", username.trim().lowercase())
        put("display_name", displayName.trim())
        put("password", password)
        put("role_code", roleCode.trim().uppercase())
      }.toString()
      execute("POST", baseUrl, "/users", token = token, bodyJson = body)
      Unit
    }
  }

  suspend fun getBusinessConfig(
    baseUrl: String,
    token: String,
  ): Result<ServerBusinessConfigDto> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/business", token = token, bodyJson = null)
      ServerJsonParser.parseBusinessConfig(raw)
    }
  }

  suspend fun updateBusinessConfig(
    baseUrl: String,
    token: String,
    businessName: String,
    ownerName: String,
    currencyCode: String,
    currencySymbol: String,
    dateFormatPattern: String = "dd/MM/yyyy",
    reportHeaderInfo: String = "",
    reportFooterNote: String = "Gracias por su preferencia",
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("business_name", businessName.trim())
        put("owner_name", ownerName.trim())
        put("currency_code", currencyCode.trim().uppercase().ifEmpty { "CUP" })
        put("currency_symbol", currencySymbol)
        put("date_format_pattern", dateFormatPattern)
        put("report_header_info", reportHeaderInfo.trim())
        put("report_footer_note", reportFooterNote.trim())
      }.toString()
      execute("PUT", baseUrl, "/business", token = token, bodyJson = body)
      Unit
    }
  }

  suspend fun updateUserRole(
    baseUrl: String,
    token: String,
    userId: Long,
    roleCode: String,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("role_code", roleCode.trim().uppercase())
      }.toString()
      execute("PATCH", baseUrl, "/users/$userId/role", token = token, bodyJson = body)
      Unit
    }
  }

  suspend fun resetUserCredentials(
    baseUrl: String,
    token: String,
    userId: Long,
    newPassword: String,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("password", newPassword)
      }.toString()
      execute("PUT", baseUrl, "/users/$userId/credentials", token = token, bodyJson = body)
      Unit
    }
  }

  suspend fun getRoles(baseUrl: String, token: String): Result<List<ServerRoleDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/roles", token = token, bodyJson = null)
      ServerJsonParser.parseRoles(raw)
    }
  }

  suspend fun getPermissions(baseUrl: String, token: String): Result<List<ServerPermissionDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/permissions", token = token, bodyJson = null)
      ServerJsonParser.parsePermissions(raw)
    }
  }

  suspend fun updateRolePermissions(
    baseUrl: String,
    token: String,
    roleId: Long,
    permissions: List<String>,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("permissions", JSONArray().apply { permissions.forEach { put(it) } })
      }.toString()
      execute("PUT", baseUrl, "/roles/$roleId/permissions", token = token, bodyJson = body)
      Unit
    }
  }

  suspend fun getAllProducts(baseUrl: String, token: String): Result<List<ServerProductDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val all = mutableListOf<ServerProductDto>()
      var offset = 0
      val pageSize = 1000
      while (true) {
        val raw = execute("GET", baseUrl, "/products?active=false&limit=$pageSize&offset=$offset", token = token, bodyJson = null)
        val page = ServerJsonParser.parseProducts(raw)
        all.addAll(page)
        if (page.size < pageSize) break
        offset += pageSize
      }
      all.toList()
    }
  }

  suspend fun createProduct(
    baseUrl: String,
    token: String,
    code: String,
    name: String,
    description: String,
    category: String,
    costPriceCents: Long,
    salePriceCents: Long,
    minStock: Double,
    initialQuantity: Double,
  ): Result<Long> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("code", code.trim())
        put("name", name.trim())
        put("description", description.trim())
        put("category", category.trim().ifEmpty { "General" })
        put("cost_price_cents", costPriceCents)
        put("sale_price_cents", salePriceCents)
        put("min_stock", minStock)
        put("initial_quantity", initialQuantity)
      }.toString()
      val raw = execute("POST", baseUrl, "/products", token = token, bodyJson = body)
      JSONObject(raw).getLong("product_id")
    }
  }

  suspend fun getWarehouseInventory(baseUrl: String, token: String): Result<List<ServerWarehouseItemDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/inventory/warehouse", token = token, bodyJson = null)
      ServerJsonParser.parseWarehouseInventory(raw)
    }
  }

  suspend fun postWarehouseReceiptRaw(baseUrl: String, token: String, payloadJson: String): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      execute("POST", baseUrl, "/inventory/warehouse/receipts", token = token, bodyJson = payloadJson)
      Unit
    }
  }

  suspend fun getMyInventory(baseUrl: String, token: String): Result<List<ServerMyInventoryItemDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/inventory/mine", token = token, bodyJson = null)
      ServerJsonParser.parseMyInventory(raw)
    }
  }

  suspend fun postAssignmentRaw(baseUrl: String, token: String, payloadJson: String): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      execute("POST", baseUrl, "/inventory/assignments", token = token, bodyJson = payloadJson)
      Unit
    }
  }

  suspend fun getAssignments(baseUrl: String, token: String, sellerUserId: Long? = null): Result<List<ServerAssignmentDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val path = if (sellerUserId != null) "/inventory/assignments?seller_user_id=$sellerUserId" else "/inventory/assignments"
      val raw = execute("GET", baseUrl, path, token = token, bodyJson = null)
      ServerJsonParser.parseAssignments(raw)
    }
  }

  suspend fun getCashRegisters(baseUrl: String, token: String): Result<List<ServerCashRegisterDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/cash/registers", token = token, bodyJson = null)
      ServerJsonParser.parseCashRegisters(raw)
    }
  }

  suspend fun createCashRegister(
    baseUrl: String,
    token: String,
    name: String,
    location: String,
    openingFloatCents: Long,
  ): Result<Long> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("name", name.trim())
        put("location", location.trim())
        put("opening_float_cents", openingFloatCents)
      }.toString()
      val raw = execute("POST", baseUrl, "/cash/registers", token = token, bodyJson = body)
      JSONObject(raw).getLong("id")
    }
  }

  suspend fun authorizeUserOnRegister(
    baseUrl: String,
    token: String,
    registerId: Long,
    userId: Long,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      execute("POST", baseUrl, "/cash/registers/$registerId/users/$userId", token = token, bodyJson = "{}")
      Unit
    }
  }

  suspend fun openShift(
    baseUrl: String,
    token: String,
    registerId: Long,
    openingCashCents: Long,
    notes: String,
  ): Result<ServerShiftOpenResponse> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("register_id", registerId)
        put("opening_cash_cents", openingCashCents)
        put("notes", notes)
      }.toString()
      val raw = execute("POST", baseUrl, "/shifts/open", token = token, bodyJson = body)
      ServerJsonParser.parseShiftOpen(raw)
    }
  }

  suspend fun closeShift(
    baseUrl: String,
    token: String,
    shiftId: Long,
    countedCashCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String,
    denominationBreakdown: Map<String, Int>,
  ): Result<ServerShiftCloseResponse> = withContext(Dispatchers.IO) {
    runCatching {
      val physJson = JSONObject().apply {
        physicalInventory.forEach { (pid, qty) -> put(pid.toString(), qty) }
      }
      val denomJson = JSONObject().apply {
        denominationBreakdown.forEach { (label, count) -> put(label, count) }
      }
      val body = JSONObject().apply {
        put("counted_cash_cents", countedCashCents)
        put("physical_inventory", physJson)
        put("notes", notes)
        put("denomination_breakdown", denomJson)
      }.toString()
      val raw = execute("POST", baseUrl, "/shifts/$shiftId/close", token = token, bodyJson = body)
      ServerJsonParser.parseShiftClose(raw)
    }
  }

  suspend fun closeGlobal(
    baseUrl: String,
    token: String,
    countedByRegister: Map<Long, Long>,
    treasuryCountedCents: Long,
    notes: String,
  ): Result<ServerGlobalCloseResponse> = withContext(Dispatchers.IO) {
    runCatching {
      val byReg = JSONObject().apply {
        countedByRegister.forEach { (regId, cents) -> put(regId.toString(), cents) }
      }
      val body = JSONObject().apply {
        put("counted_by_register", byReg)
        put("treasury_counted_cents", treasuryCountedCents)
        put("notes", notes)
      }.toString()
      val raw = execute("POST", baseUrl, "/closings/global", token = token, bodyJson = body)
      ServerJsonParser.parseGlobalClose(raw)
    }
  }

  suspend fun postSaleRaw(baseUrl: String, token: String, payloadJson: String): Result<ServerSaleCreateResponse> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("POST", baseUrl, "/sales", token = token, bodyJson = payloadJson)
      ServerJsonParser.parseSaleCreate(raw)
    }
  }

  suspend fun getSales(baseUrl: String, token: String, limit: Int = 500): Result<List<ServerSaleDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/sales?limit=$limit", token = token, bodyJson = null)
      ServerJsonParser.parseSales(raw)
    }
  }

  suspend fun postExpenseRaw(baseUrl: String, token: String, payloadJson: String): Result<Long> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("POST", baseUrl, "/expenses", token = token, bodyJson = payloadJson)
      JSONObject(raw).getLong("expense_id")
    }
  }

  suspend fun getExpenses(baseUrl: String, token: String, limit: Int = 500): Result<List<ServerExpenseDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/expenses?limit=$limit", token = token, bodyJson = null)
      ServerJsonParser.parseExpenses(raw)
    }
  }

  suspend fun syncPull(baseUrl: String, token: String, sinceMs: Long): Result<ServerSyncPullResponse> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/sync/pull?since=$sinceMs", token = token, bodyJson = null)
      ServerJsonParser.parseSyncPull(raw)
    }
  }

  suspend fun getOverview(baseUrl: String, token: String): Result<ServerOverviewDto> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/reports/overview", token = token, bodyJson = null)
      ServerJsonParser.parseOverview(raw)
    }
  }

  private fun execute(
    method: String,
    baseUrl: String,
    path: String,
    token: String?,
    bodyJson: String?,
  ): String {
    val cleanBase = baseUrl.trimEnd('/')
    val builder = Request.Builder().url("$cleanBase$path")
    if (!token.isNullOrBlank()) {
      builder.addHeader("Authorization", "Bearer $token")
    }
    val reqBody = bodyJson?.toRequestBody(jsonMedia)
    when (method) {
      "GET" -> builder.get()
      "POST" -> builder.post(reqBody ?: "{}".toRequestBody(jsonMedia))
      "PUT" -> builder.put(reqBody ?: "{}".toRequestBody(jsonMedia))
      "PATCH" -> builder.patch(reqBody ?: "{}".toRequestBody(jsonMedia))
      else -> builder.method(method, reqBody)
    }
    httpClient.newCall(builder.build()).execute().use { resp ->
      val text = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw ApiHttpException(resp.code, ServerJsonParser.parseErrorMessage(text, resp.code))
      }
      return text
    }
  }
}

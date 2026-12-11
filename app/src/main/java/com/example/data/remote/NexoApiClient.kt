package com.example.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.net.URL
import java.util.concurrent.TimeUnit

class NexoApiClient(
  private val httpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .build(),
  private val context: Context? = null,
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

  suspend fun getUsers(
    baseUrl: String,
    token: String,
    includeInactive: Boolean = false,
  ): Result<List<ServerUserDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val path = if (includeInactive) "/users?include_inactive=true" else "/users"
      val raw = execute("GET", baseUrl, path, token = token, bodyJson = null)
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
    assignedStoreIds: List<Long> = emptyList(),
    avatarBase64: String? = null,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("username", username.trim().lowercase())
        put("display_name", displayName.trim())
        put("password", password)
        put("role_code", roleCode.trim().uppercase())
        if (assignedStoreIds.isNotEmpty()) {
          put("assigned_store_ids", JSONArray().apply { assignedStoreIds.forEach { put(it) } })
        }
        if (!avatarBase64.isNullOrBlank()) {
          put("avatar_base64", avatarBase64)
        }
      }.toString()
      execute("POST", baseUrl, "/users", token = token, bodyJson = body)
      Unit
    }
  }

  suspend fun updateUser(
    baseUrl: String,
    token: String,
    userId: Long,
    displayName: String? = null,
    username: String? = null,
    roleCode: String? = null,
    isActive: Boolean? = null,
    assignedStoreIds: List<Long>? = null,
  ): Result<ServerUserDto> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        if (displayName != null) put("display_name", displayName.trim())
        if (username != null) put("username", username.trim().lowercase())
        if (roleCode != null) put("role_code", roleCode.trim().uppercase())
        if (isActive != null) put("is_active", isActive)
        if (assignedStoreIds != null) {
          put("assigned_store_ids", JSONArray().apply { assignedStoreIds.forEach { put(it) } })
        }
      }.toString()
      val raw = execute("PATCH", baseUrl, "/users/$userId", token = token, bodyJson = body)
      val obj = JSONObject(raw)
      if (obj.has("user")) ServerJsonParser.parseUserObject(obj.getJSONObject("user"))
      else ServerJsonParser.parseUserObject(obj)
    }
  }

  suspend fun deleteUser(baseUrl: String, token: String, userId: Long): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("DELETE", baseUrl, "/users/$userId", token = token, bodyJson = null)
      runCatching { JSONObject(raw).optString("message") }.getOrDefault("").ifBlank { "Usuario actualizado" }
    }
  }

  suspend fun uploadUserAvatar(
    baseUrl: String,
    token: String,
    userId: Long,
    imageBase64: String,
  ): Result<String?> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("image_base64", imageBase64)
      }.toString()
      val raw = execute("POST", baseUrl, "/users/$userId/avatar", token = token, bodyJson = body)
      JSONObject(raw).optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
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
    paymentAccounts: List<ServerPaymentAccountDto>? = null,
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
        if (paymentAccounts != null) {
          put("payment_accounts", serializePaymentAccountsArray(paymentAccounts))
        }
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

  suspend fun getCategories(baseUrl: String, token: String): Result<List<ServerCategoryDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/categories", token = token, bodyJson = null)
      ServerJsonParser.parseCategories(raw)
    }
  }

  suspend fun createCategory(baseUrl: String, token: String, name: String): Result<ServerCategoryDto> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply { put("name", name.trim()) }.toString()
      val raw = execute("POST", baseUrl, "/categories", token = token, bodyJson = body)
      val obj = JSONObject(raw)
      ServerCategoryDto(
        id = obj.optLong("id", 0L),
        name = obj.optString("name", name.trim()),
      )
    }
  }

  suspend fun deleteCategory(baseUrl: String, token: String, categoryId: Long): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      execute("DELETE", baseUrl, "/categories/$categoryId", token = token, bodyJson = null)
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
    imageBase64: String? = null,
  ): Result<Pair<Long, String?>> = withContext(Dispatchers.IO) {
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
        if (!imageBase64.isNullOrBlank()) {
          put("image_base64", imageBase64)
        }
      }.toString()
      val raw = execute("POST", baseUrl, "/products", token = token, bodyJson = body)
      val obj = JSONObject(raw)
      val id = if (obj.has("product_id")) obj.getLong("product_id") else obj.getLong("id")
      id to extractUploadedImageUrl(raw)
    }
  }

  suspend fun updateProduct(
    baseUrl: String,
    token: String,
    productId: Long,
    code: String? = null,
    name: String? = null,
    description: String? = null,
    category: String? = null,
    costPriceCents: Long? = null,
    salePriceCents: Long? = null,
    minStock: Double? = null,
    isActive: Boolean? = null,
    imageBase64: String? = null,
    removeImage: Boolean = false,
  ): Result<String?> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        if (code != null) put("code", code.trim())
        if (name != null) put("name", name.trim())
        if (description != null) put("description", description.trim())
        if (category != null) put("category", category.trim().ifEmpty { "General" })
        if (costPriceCents != null) put("cost_price_cents", costPriceCents)
        if (salePriceCents != null) put("sale_price_cents", salePriceCents)
        if (minStock != null) put("min_stock", minStock)
        if (isActive != null) put("is_active", isActive)
        if (!imageBase64.isNullOrBlank()) {
          put("image_base64", imageBase64)
        } else if (removeImage) {
          put("remove_image", true)
          put("image_url", JSONObject.NULL)
        }
      }.toString()
      val raw = execute("PATCH", baseUrl, "/products/$productId", token = token, bodyJson = body)
      extractUploadedImageUrl(raw)
    }
  }

  private fun extractUploadedImageUrl(raw: String): String? {
    val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    val candidates = listOfNotNull(
      root,
      root.optJSONObject("product"),
      root.optJSONObject("data"),
    )
    for (obj in candidates) {
      val found = listOf(
        "image_url",
        "imageUrl",
        "image_path",
        "imagePath",
        "photo_url",
        "photoUrl",
        "media_url",
        "mediaUrl",
        "file_url",
        "fileUrl",
        "url",
      ).firstNotNullOfOrNull { key ->
        obj.optString(key, "").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
      }
      if (found != null) return found
    }
    return null
  }

  suspend fun uploadProductImage(
    baseUrl: String,
    token: String,
    productId: Long,
    imageBytes: ByteArray,
    imageBase64: String? = null,
  ): Result<String?> = withContext(Dispatchers.IO) {
    runCatching {
      val (ext, mime) = detectImageMeta(imageBytes, defaultExt = "jpg", defaultMime = "image/jpeg")
      val paths = listOf("/products/$productId/image", "/api/products/$productId/image")
      val fieldNames = listOf("image", "file")
      var lastErr: Throwable? = null
      for (path in paths) {
        for (fieldName in fieldNames) {
          try {
            val raw = executeMultipartFile(
              baseUrl = baseUrl,
              path = path,
              token = token,
              fieldName = fieldName,
              fileName = "product_$productId.$ext",
              mimeType = mime,
              bytes = imageBytes,
            )
            return@runCatching extractUploadedImageUrl(raw)
          } catch (err: ApiHttpException) {
            lastErr = err
            if (err.statusCode !in setOf(400, 404, 405, 413, 415, 422)) {
              throw err
            }
          }
        }
      }
      val resolvedBase64 = imageBase64?.takeIf { it.isNotBlank() }
        ?: android.util.Base64.encodeToString(imageBytes, android.util.Base64.NO_WRAP)
      if (resolvedBase64.isNotBlank()) {
        val base64Payloads = buildList {
          add(JSONObject().apply { put("image_base64", resolvedBase64) }.toString())
          if (!resolvedBase64.startsWith("data:", ignoreCase = true)) {
            add(JSONObject().apply { put("image_base64", "data:$mime;base64,$resolvedBase64") }.toString())
          }
        }
        for (jsonBody in base64Payloads) {
          for (path in paths) {
            try {
              val raw = execute("POST", baseUrl, path, token = token, bodyJson = jsonBody)
              return@runCatching extractUploadedImageUrl(raw)
            } catch (err: ApiHttpException) {
              lastErr = err
              if (err.statusCode !in setOf(400, 404, 405, 413, 415, 422)) {
                throw err
              }
            }
          }
        }
        var productPatchSucceeded = false
        for (method in listOf("PATCH", "PUT")) {
          for (jsonBody in base64Payloads) {
            try {
              val raw = execute(method, baseUrl, "/products/$productId", token = token, bodyJson = jsonBody)
              productPatchSucceeded = true
              val url = extractUploadedImageUrl(raw)
              if (url != null) return@runCatching url
            } catch (_: ApiHttpException) {
            }
          }
        }
        if (productPatchSucceeded) return@runCatching null
      }
      if (lastErr != null) throw lastErr
      null
    }
  }

  suspend fun deleteProductImage(baseUrl: String, token: String, productId: Long): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      for (path in listOf("/products/$productId/image", "/api/products/$productId/image")) {
        try {
          execute("DELETE", baseUrl, path, token = token, bodyJson = null)
          return@runCatching
        } catch (err: ApiHttpException) {
          if (err.statusCode != 404 && err.statusCode != 405) throw err
        }
      }
    }
  }

  suspend fun getPaymentAccounts(baseUrl: String, token: String): Result<List<ServerPaymentAccountDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val paths = listOf("/payment-accounts", "/api/payment-accounts")
      var lastErr: ApiHttpException? = null
      for (path in paths) {
        try {
          val raw = execute("GET", baseUrl, path, token = token, bodyJson = null)
          return@runCatching ServerJsonParser.parsePaymentAccounts(raw)
        } catch (err: ApiHttpException) {
          lastErr = err
          if (err.statusCode != 404 && err.statusCode != 405) throw err
        }
      }
      if (lastErr != null) throw lastErr
      emptyList()
    }
  }

  suspend fun upsertPaymentAccount(
    baseUrl: String,
    token: String,
    existingId: Long?,
    holderName: String,
    bankName: String,
    accountOrCardNumber: String,
    phoneNumber: String,
    currencyCode: String,
    supportsTransfer: Boolean,
    supportsTransfermovil: Boolean,
    qrBase64: String? = null,
    removeQr: Boolean = false,
  ): Result<ServerPaymentAccountDto> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("holder_name", holderName.trim())
        put("bank_name", bankName.trim())
        put("account_or_card_number", accountOrCardNumber.trim())
        put("phone_number", phoneNumber.trim())
        put("currency_code", currencyCode.trim().uppercase().ifEmpty { "CUP" })
        put("supports_transfer", supportsTransfer)
        put("supports_transfermovil", supportsTransfermovil)
        if (!qrBase64.isNullOrBlank()) {
          put("qr_base64", qrBase64)
        } else if (removeQr) {
          put("remove_qr", true)
          put("qr_url", JSONObject.NULL)
        }
      }.toString()
      val candidates = if (existingId != null && existingId > 0L) {
        listOf(
          "PATCH" to "/payment-accounts/$existingId",
          "PUT" to "/payment-accounts/$existingId",
          "PATCH" to "/api/payment-accounts/$existingId",
          "PUT" to "/api/payment-accounts/$existingId",
          "POST" to "/payment-accounts",
          "POST" to "/api/payment-accounts",
        )
      } else {
        listOf(
          "POST" to "/payment-accounts",
          "POST" to "/api/payment-accounts",
        )
      }
      var lastErr: ApiHttpException? = null
      for ((method, path) in candidates) {
        try {
          val raw = execute(method, baseUrl, path, token = token, bodyJson = body)
          val obj = JSONObject(raw)
          val inner = obj.optJSONObject("account") ?: obj.optJSONObject("payment_account") ?: obj
          return@runCatching ServerJsonParser.parsePaymentAccountObject(inner)
        } catch (err: ApiHttpException) {
          lastErr = err
          if (err.statusCode != 404 && err.statusCode != 405) throw err
        }
      }
      throw (lastErr ?: ApiHttpException(404, "Endpoint /payment-accounts no disponible"))
    }
  }

  suspend fun uploadPaymentAccountQr(
    baseUrl: String,
    token: String,
    accountId: Long,
    qrBytes: ByteArray,
    qrBase64: String? = null,
  ): Result<String?> = withContext(Dispatchers.IO) {
    runCatching {
      val (ext, mime) = detectImageMeta(qrBytes, defaultExt = "png", defaultMime = "image/png")
      val paths = listOf("/payment-accounts/$accountId/qr", "/api/payment-accounts/$accountId/qr")
      val fieldNames = listOf("image", "file")
      var lastErr: Throwable? = null
      for (path in paths) {
        for (fieldName in fieldNames) {
          try {
            val raw = executeMultipartFile(
              baseUrl = baseUrl,
              path = path,
              token = token,
              fieldName = fieldName,
              fileName = "qr_$accountId.$ext",
              mimeType = mime,
              bytes = qrBytes,
            )
            val obj = runCatching { JSONObject(raw) }.getOrNull()
            val url = obj?.let {
              it.optString("qr_url")
                .ifBlank { it.optString("qrUrl") }
                .ifBlank { it.optString("qr_image_url") }
                .ifBlank { it.optString("url") }
            }?.takeIf { it.isNotBlank() && it != "null" }
            return@runCatching url
          } catch (err: ApiHttpException) {
            lastErr = err
            if (err.statusCode != 404 && err.statusCode != 405 && err.statusCode != 415 && err.statusCode != 422) {
              throw err
            }
          }
        }
      }
      if (!qrBase64.isNullOrBlank()) {
        val jsonBody = JSONObject().apply { put("qr_base64", qrBase64) }.toString()
        for (path in paths) {
          try {
            val raw = execute("POST", baseUrl, path, token = token, bodyJson = jsonBody)
            val obj = runCatching { JSONObject(raw) }.getOrNull()
            val url = obj?.let {
              it.optString("qr_url")
                .ifBlank { it.optString("qrUrl") }
                .ifBlank { it.optString("qr_image_url") }
                .ifBlank { it.optString("url") }
            }?.takeIf { it.isNotBlank() && it != "null" }
            return@runCatching url
          } catch (err: ApiHttpException) {
            lastErr = err
            if (err.statusCode != 404 && err.statusCode != 405 && err.statusCode != 415 && err.statusCode != 422) {
              throw err
            }
          }
        }
      }
      if (lastErr != null) throw lastErr
      null
    }
  }

  suspend fun deletePaymentAccount(baseUrl: String, token: String, accountId: Long): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val paths = listOf("/payment-accounts/$accountId", "/api/payment-accounts/$accountId")
      var lastErr: ApiHttpException? = null
      for (path in paths) {
        try {
          execute("DELETE", baseUrl, path, token = token, bodyJson = null)
          return@runCatching
        } catch (err: ApiHttpException) {
          lastErr = err
          if (err.statusCode != 404 && err.statusCode != 405) throw err
        }
      }
      if (lastErr != null) throw lastErr
    }
  }

  suspend fun deleteProduct(baseUrl: String, token: String, productId: Long): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      execute("DELETE", baseUrl, "/products/$productId", token = token, bodyJson = null)
      Unit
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

  suspend fun getStoreInventory(baseUrl: String, token: String, storeId: Long): Result<List<ServerStoreInventoryItemDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/inventory/store/$storeId", token = token, bodyJson = null)
      ServerJsonParser.parseStoreInventory(raw, storeId)
    }
  }

  suspend fun getLowStockAlerts(baseUrl: String, token: String): Result<List<ServerLowStockAlertDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/inventory/low-stock", token = token, bodyJson = null)
      ServerJsonParser.parseLowStockAlerts(raw)
    }
  }

  suspend fun getMyInventory(baseUrl: String, token: String): Result<List<ServerMyInventoryItemDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/inventory/mine", token = token, bodyJson = null)
      ServerJsonParser.parseMyInventory(raw)
    }
  }

  suspend fun postTransferRaw(baseUrl: String, token: String, payloadJson: String): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      execute("POST", baseUrl, "/inventory/transfers", token = token, bodyJson = payloadJson)
      Unit
    }
  }

  suspend fun postShrinkage(
    baseUrl: String,
    token: String,
    operationId: String,
    storeId: Long?,
    productId: Long,
    quantity: Double,
    reason: String,
    shiftId: Long? = null,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("operation_id", operationId)
        if (storeId != null && storeId > 0L) put("store_id", storeId) else put("store_id", JSONObject.NULL)
        put("product_id", productId)
        put("quantity", quantity)
        put("items", JSONArray().apply {
          put(JSONObject().apply {
            put("product_id", productId)
            put("quantity", quantity)
          })
        })
        put("reason", reason.trim())
      }.toString()
      try {
        execute("POST", baseUrl, "/inventory/shrinkage", token = token, bodyJson = body)
      } catch (err: ApiHttpException) {
        if ((err.statusCode == 403 || err.statusCode == 404) && shiftId != null && shiftId > 0L) {
          execute("POST", baseUrl, "/closings/store-shifts/$shiftId/shrinkage", token = token, bodyJson = body)
        } else {
          throw err
        }
      }
      Unit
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

  suspend fun getStores(baseUrl: String, token: String): Result<List<ServerStoreDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/stores", token = token, bodyJson = null)
      ServerJsonParser.parseStores(raw)
    }
  }

  suspend fun createStore(
    baseUrl: String,
    token: String,
    name: String,
    code: String = "",
    location: String = "",
    settings: Map<String, Any> = emptyMap(),
  ): Result<ServerStoreDto> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        put("name", name.trim())
        if (code.isNotBlank()) put("code", code.trim().uppercase())
        if (location.isNotBlank()) put("location", location.trim())
        if (settings.isNotEmpty()) put("settings", JSONObject(settings))
      }.toString()
      val raw = execute("POST", baseUrl, "/stores", token = token, bodyJson = body)
      val obj = JSONObject(raw)
      if (obj.has("store")) ServerJsonParser.parseStoreObject(obj.getJSONObject("store"))
      else ServerJsonParser.parseStoreObject(obj)
    }
  }

  suspend fun updateStore(
    baseUrl: String,
    token: String,
    storeId: Long,
    name: String? = null,
    code: String? = null,
    location: String? = null,
    isActive: Boolean? = null,
    settings: JSONObject? = null,
  ): Result<ServerStoreDto> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        if (name != null) put("name", name.trim())
        if (code != null) put("code", code.trim().uppercase())
        if (location != null) put("location", location.trim())
        if (isActive != null) put("is_active", isActive)
        if (settings != null) put("settings", settings)
      }.toString()
      val raw = execute("PATCH", baseUrl, "/stores/$storeId", token = token, bodyJson = body)
      val obj = JSONObject(raw)
      if (obj.has("store")) ServerJsonParser.parseStoreObject(obj.getJSONObject("store"))
      else ServerJsonParser.parseStoreObject(obj)
    }
  }

  suspend fun deleteStore(baseUrl: String, token: String, storeId: Long): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      execute("DELETE", baseUrl, "/stores/$storeId", token = token, bodyJson = null)
      Unit
    }
  }

  suspend fun assignUserToStore(baseUrl: String, token: String, storeId: Long, userId: Long): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      execute("POST", baseUrl, "/stores/$storeId/users/$userId", token = token, bodyJson = "{}")
      Unit
    }
  }

  suspend fun removeUserFromStore(baseUrl: String, token: String, storeId: Long, userId: Long): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      execute("DELETE", baseUrl, "/stores/$storeId/users/$userId", token = token, bodyJson = null)
      Unit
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

  suspend fun openCycle(baseUrl: String, token: String, notes: String = ""): Result<ServerGlobalCycleDto?> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply { put("notes", notes.trim()) }.toString()
      val raw = execute("POST", baseUrl, "/cycles/open", token = token, bodyJson = body)
      ServerJsonParser.parseGlobalCycle(raw)
    }
  }

  suspend fun getCurrentCycle(baseUrl: String, token: String): Result<ServerGlobalCycleDto?> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/cycles/current", token = token, bodyJson = null)
      ServerJsonParser.parseGlobalCycle(raw)
    }
  }

  suspend fun closeCycle(baseUrl: String, token: String, cycleId: Long, notes: String = ""): Result<ServerGlobalCycleDto?> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply { put("notes", notes.trim()) }.toString()
      val raw = execute("POST", baseUrl, "/cycles/$cycleId/close", token = token, bodyJson = body)
      ServerJsonParser.parseGlobalCycle(raw)
    }
  }

  suspend fun getCurrentShift(baseUrl: String, token: String, storeId: Long? = null): Result<ServerStoreShiftDto?> = withContext(Dispatchers.IO) {
    runCatching {
      val path = if (storeId != null && storeId > 0L) "/shifts/current?store_id=$storeId" else "/shifts/current"
      val raw = execute("GET", baseUrl, path, token = token, bodyJson = null)
      val trimmed = raw.trim()
      if (trimmed.isEmpty() || trimmed == "null" || trimmed == "{}") return@runCatching null
      val obj = JSONObject(trimmed)
      val inner = obj.optJSONObject("shift") ?: obj
      ServerJsonParser.parseStoreShiftObject(inner).takeIf { it.id > 0L }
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
        put("store_id", registerId)
        put("register_id", registerId)
        put("opening_cash_cents", openingCashCents)
        put("notes", notes)
      }.toString()
      val raw = execute("POST", baseUrl, "/shifts/open", token = token, bodyJson = body)
      ServerJsonParser.parseShiftOpen(raw)
    }
  }

  suspend fun closeStoreShift(
    baseUrl: String,
    token: String,
    shiftId: Long,
    notes: String = "",
  ): Result<ServerShiftCloseResponse> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        if (notes.isNotBlank()) put("notes", notes.trim())
      }.toString()
      val raw = execute("POST", baseUrl, "/shifts/$shiftId/close", token = token, bodyJson = body)
      ServerJsonParser.parseShiftClose(raw)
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

  suspend fun getPendingClosings(baseUrl: String, token: String): Result<ServerPendingClosingsDto> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/closings/pending", token = token, bodyJson = null)
      ServerJsonParser.parsePendingClosings(raw)
    }
  }

  suspend fun getShiftAuditPreview(baseUrl: String, token: String, shiftId: Long): Result<ServerShiftAuditPreviewDto> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/closings/store-shifts/$shiftId/audit-preview", token = token, bodyJson = null)
      ServerJsonParser.parseShiftAuditPreview(raw)
    }
  }

  suspend fun finalizeShiftCount(
    baseUrl: String,
    token: String,
    shiftId: Long,
    countedCashCents: Long,
    countedTransferCents: Long,
    physicalInventory: Map<Long, Double>,
    notes: String = "",
  ): Result<ServerFinalizeCountResponse> = withContext(Dispatchers.IO) {
    runCatching {
      val physJson = JSONObject().apply {
        physicalInventory.forEach { (pid, qty) -> put(pid.toString(), qty) }
      }
      val body = JSONObject().apply {
        put("counted_cash_cents", countedCashCents)
        put("counted_transfer_cents", countedTransferCents)
        put("physical_inventory", physJson)
        put("notes", notes.trim())
      }.toString()
      val raw = execute("POST", baseUrl, "/closings/store-shifts/$shiftId/finalize-count", token = token, bodyJson = body)
      ServerJsonParser.parseFinalizeCount(raw)
    }
  }

  suspend fun reopenStoreShift(
    baseUrl: String,
    token: String,
    shiftId: Long,
    notes: String = "",
  ): Result<ServerStoreShiftDto?> = withContext(Dispatchers.IO) {
    runCatching {
      val body = JSONObject().apply {
        if (notes.isNotBlank()) put("notes", notes.trim())
      }.toString()
      val paths = listOf(
        "/closings/store-shifts/$shiftId/reopen",
        "/shifts/$shiftId/reopen",
        "/closings/store-shifts/$shiftId/reopen-count",
      )
      var lastErr: ApiHttpException? = null
      for (path in paths) {
        try {
          val raw = execute("POST", baseUrl, path, token = token, bodyJson = body)
          val trimmed = raw.trim()
          if (trimmed.isEmpty() || trimmed == "null" || trimmed == "{}") return@runCatching null
          val obj = JSONObject(trimmed)
          val inner = obj.optJSONObject("shift") ?: obj
          return@runCatching ServerJsonParser.parseStoreShiftObject(inner).takeIf { it.id > 0L }
        } catch (err: ApiHttpException) {
          lastErr = err
          if (err.statusCode != 404 && err.statusCode != 405) throw err
        }
      }
      throw (lastErr ?: ApiHttpException(404, "Endpoint de reapertura de turno no disponible en el servidor"))
    }
  }

  suspend fun getGlobalCycleSummary(baseUrl: String, token: String, cycleId: Long): Result<ServerGlobalCycleSummaryDto> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/closings/global/$cycleId/summary", token = token, bodyJson = null)
      ServerJsonParser.parseGlobalCycleSummary(raw)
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

  suspend fun postSaleReturn(
    baseUrl: String,
    token: String,
    saleId: Long,
    operationId: String,
    items: List<Pair<Long, Double>>,
    refundMethod: String,
    reason: String,
    restock: Boolean = true,
    saleItemIdsByProductId: Map<Long, Long> = emptyMap(),
  ): Result<Unit> = postSaleReturnWithRestock(
    baseUrl = baseUrl,
    token = token,
    saleId = saleId,
    operationId = operationId,
    itemsWithRestock = items.map { (pid, qty) -> Triple(pid, qty, restock) },
    refundMethod = refundMethod,
    reason = reason,
    storeId = null,
    saleItemIdsByProductId = saleItemIdsByProductId,
  )

  suspend fun postSaleReturnWithRestock(
    baseUrl: String,
    token: String,
    saleId: Long,
    operationId: String,
    itemsWithRestock: List<Triple<Long, Double, Boolean>>,
    refundMethod: String,
    reason: String,
    storeId: Long? = null,
    saleItemIdsByProductId: Map<Long, Long> = emptyMap(),
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val methodCandidates = when (refundMethod.trim().lowercase()) {
        "transfermóvil", "transfermovil", "transferencia" ->
          listOf(refundMethod, "Transfermóvil", "TRANSFERMOVIL", "Transferencia", "TRANSFER")
        "efectivo", "cash" ->
          listOf(refundMethod, "Efectivo", "CASH")
        else -> listOf(refundMethod)
      }.distinct()
      val paths = listOf(
        "/sales/$saleId/return",
        "/sales/$saleId/returns",
        "/api/sales/$saleId/return",
        "/api/sales/$saleId/returns",
      )
      var lastErr: ApiHttpException? = null
      for ((idx, methodCandidate) in methodCandidates.withIndex()) {
        val body = JSONObject().apply {
          put("operation_id", operationId)
          put("client_operation_id", operationId)
          if (storeId != null && storeId > 0L) put("store_id", storeId)
          put("refund_method", methodCandidate)
          put("payment_method", methodCandidate)
          put("restock", itemsWithRestock.any { it.third })
          put("reason", reason.trim())
          put("items", JSONArray().apply {
            itemsWithRestock.forEach { (pid, qty, lineRestock) ->
              put(JSONObject().apply {
                put("product_id", pid)
                put("quantity", qty)
                put("restock", lineRestock)
                saleItemIdsByProductId[pid]?.takeIf { it > 0L }?.let { itemId ->
                  put("sale_item_id", itemId)
                }
              })
            }
          })
        }.toString()

        var retryWithNextMethod = false
        for (path in paths) {
          try {
            execute("POST", baseUrl, path, token = token, bodyJson = body)
            return@runCatching
          } catch (err: ApiHttpException) {
            lastErr = err
            if (err.statusCode == 404 || err.statusCode == 405) {
              continue
            }
            val msgLower = (err.message ?: "").lowercase()
            val isMethodComplaint = (err.statusCode == 400 || err.statusCode == 422) &&
              idx < methodCandidates.lastIndex &&
              (msgLower.contains("method") || msgLower.contains("método") || msgLower.contains("canal") || msgLower.contains("refund"))
            if (isMethodComplaint) {
              retryWithNextMethod = true
              break
            }
            throw err
          }
        }
        if (!retryWithNextMethod) break
      }
      if (lastErr != null) throw lastErr
      Unit
    }
  }

  suspend fun getSales(baseUrl: String, token: String, limit: Int = 500): Result<List<ServerSaleDto>> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = execute("GET", baseUrl, "/sales?limit=$limit", token = token, bodyJson = null)
      ServerJsonParser.parseSales(raw)
    }
  }

  suspend fun getSaleById(baseUrl: String, token: String, saleId: Long): Result<ServerSaleDto?> = withContext(Dispatchers.IO) {
    runCatching {
      val paths = listOf("/sales/$saleId", "/api/sales/$saleId")
      var lastErr: ApiHttpException? = null
      var detail: ServerSaleDto? = null
      for (path in paths) {
        try {
          val raw = execute("GET", baseUrl, path, token = token, bodyJson = null)
          detail = ServerJsonParser.parseSaleDetail(raw)
          break
        } catch (err: ApiHttpException) {
          lastErr = err
          if (err.statusCode != 404 && err.statusCode != 405) throw err
        }
      }
      var current = detail ?: throw (lastErr ?: ApiHttpException(404, "Detalle de venta no disponible"))
      if (current.items.isEmpty()) {
        val itemPaths = listOf("/sales/$saleId/items", "/api/sales/$saleId/items")
        for (itemPath in itemPaths) {
          try {
            val rawItems = execute("GET", baseUrl, itemPath, token = token, bodyJson = null)
            val parsedItems = ServerJsonParser.parseSaleItemsResponse(saleId, rawItems)
            if (parsedItems.isNotEmpty()) {
              current = current.copy(items = parsedItems)
              break
            }
          } catch (err: ApiHttpException) {
            if (err.statusCode != 404 && err.statusCode != 405) break
          }
        }
      }
      current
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

  suspend fun diagnoseConnection(baseUrl: String): String = withContext(Dispatchers.IO) {
    val cleanBase = baseUrl.trim().trimEnd('/')
    val uri = runCatching { URI(cleanBase) }.getOrNull()
    val host = uri?.host.orEmpty()
    val port = if (uri != null && uri.port > 0) uri.port else ServerJsonParser.DEFAULT_PORT

    val netSummary = runCatching {
      val cm = context?.getSystemService(ConnectivityManager::class.java)
      val active = cm?.activeNetwork
      val caps = if (active != null) cm.getNetworkCapabilities(active) else null
      val transports = buildList {
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) add("Wi-Fi")
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) add("Datos")
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) add("VPN")
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) add("Ethernet")
      }
      val localIps = LanServerDiscovery(context).detectLocalIpv4Addresses()
      val ipText = if (localIps.isNotEmpty()) localIps.joinToString(",") else "sin IP LAN"
      val netName = if (transports.isNotEmpty()) transports.joinToString("+") else "sin red"
      "$netName ($ipText)"
    }.getOrElse { "desconocida" }

    val tcpSummary = if (host.isBlank()) {
      "host vacío"
    } else {
      runCatching {
        Socket().use { sock ->
          sock.connect(InetSocketAddress(host, port), 1500)
        }
        "TCP $host:$port OK"
      }.getOrElse { e ->
        "TCP $host:$port -> ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
      }
    }

    "Red móvil: $netSummary | $tcpSummary"
  }

  private fun execute(
    method: String,
    baseUrl: String,
    path: String,
    token: String?,
    bodyJson: String?,
  ): String {
    val cleanBase = baseUrl.trimEnd('/')
    val fullUrl = "$cleanBase$path"
    val builder = Request.Builder().url(fullUrl)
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
    val request = builder.build()
    val host = runCatching { URI(cleanBase).host }.getOrNull()
    val isPrivateLan = LanNetworkHelper.isPrivateLanIpv4(host)
    val isLocalOrLan = isPrivateLan ||
      host == "127.0.0.1" ||
      host.equals("localhost", ignoreCase = true)
    val baseForTarget = if (isLocalOrLan) {
      httpClient.newBuilder().proxy(Proxy.NO_PROXY).build()
    } else {
      httpClient
    }
    val lanNet = if (isPrivateLan) {
      LanNetworkHelper.findWifiOrEthernetNetwork(context, host)
    } else {
      null
    }

    return try {
      executeWithClient(baseForTarget, request)
    } catch (okErr: IOException) {
      val extraErrors = mutableListOf<IOException>()
      if (isLocalOrLan) {
        try {
          return executeWithClient(httpClient, request)
        } catch (plainOkErr: IOException) {
          extraErrors.add(plainOkErr)
        }
      }
      try {
        executeWithHttpUrlConnection(method, fullUrl, token, bodyJson, network = null, bypassProxy = isLocalOrLan)
      } catch (urlErr: IOException) {
        if (lanNet != null) {
          try {
            executeWithHttpUrlConnection(method, fullUrl, token, bodyJson, network = lanNet, bypassProxy = isLocalOrLan)
          } catch (lanErr: IOException) {
            urlErr.addSuppressed(okErr)
            extraErrors.forEach { urlErr.addSuppressed(it) }
            urlErr.addSuppressed(lanErr)
            throw urlErr
          }
        } else {
          urlErr.addSuppressed(okErr)
          extraErrors.forEach { urlErr.addSuppressed(it) }
          throw urlErr
        }
      }
    }
  }

  private fun executeWithClient(client: OkHttpClient, request: Request): String {
    client.newCall(request).execute().use { resp ->
      val text = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw ApiHttpException(resp.code, ServerJsonParser.parseErrorMessage(text, resp.code))
      }
      return text
    }
  }

  private fun executeWithHttpUrlConnection(
    method: String,
    fullUrl: String,
    token: String?,
    bodyJson: String?,
    network: Network?,
    bypassProxy: Boolean,
  ): String {
    val url = URL(fullUrl)
    val conn = when {
      network != null && bypassProxy -> network.openConnection(url, Proxy.NO_PROXY)
      network != null -> network.openConnection(url)
      bypassProxy -> url.openConnection(Proxy.NO_PROXY)
      else -> url.openConnection()
    } as HttpURLConnection

    return try {
      conn.requestMethod = method
      conn.connectTimeout = 5_000
      conn.readTimeout = 15_000
      conn.useCaches = false
      conn.doInput = true
      if (!token.isNullOrBlank()) {
        conn.setRequestProperty("Authorization", "Bearer $token")
      }
      conn.setRequestProperty("Accept", "application/json")
      if (method == "POST" || method == "PUT" || method == "PATCH") {
        val payload = (bodyJson ?: "{}").toByteArray(Charsets.UTF_8)
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.setFixedLengthStreamingMode(payload.size)
        conn.outputStream.use { it.write(payload) }
      }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
      if (code !in 200..299) {
        throw ApiHttpException(code, ServerJsonParser.parseErrorMessage(text, code))
      }
      text
    } finally {
      conn.disconnect()
    }
  }

  private fun executeMultipartFile(
    baseUrl: String,
    path: String,
    token: String?,
    fieldName: String,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
  ): String {
    val cleanBase = baseUrl.trimEnd('/')
    val fullUrl = "$cleanBase$path"
    val body = MultipartBody.Builder()
      .setType(MultipartBody.FORM)
      .addFormDataPart(fieldName, fileName, bytes.toRequestBody(mimeType.toMediaType()))
      .build()
    val builder = Request.Builder().url(fullUrl).post(body)
    if (!token.isNullOrBlank()) {
      builder.addHeader("Authorization", "Bearer $token")
    }
    val request = builder.build()
    val host = runCatching { URI(cleanBase).host }.getOrNull()
    val isPrivateLan = LanNetworkHelper.isPrivateLanIpv4(host)
    val isLocalOrLan = isPrivateLan ||
      host == "127.0.0.1" ||
      host.equals("localhost", ignoreCase = true)
    val clientToUse = if (isLocalOrLan) {
      httpClient.newBuilder().proxy(Proxy.NO_PROXY).build()
    } else {
      httpClient
    }
    val lanNet = if (isPrivateLan) {
      LanNetworkHelper.findWifiOrEthernetNetwork(context, host)
    } else {
      null
    }
    return try {
      executeWithClient(clientToUse, request)
    } catch (okErr: IOException) {
      if (isLocalOrLan) {
        try {
          return executeWithClient(httpClient, request)
        } catch (_: IOException) {
        }
      }
      if (lanNet != null) {
        try {
          val lanClient = httpClient.newBuilder()
            .proxy(Proxy.NO_PROXY)
            .socketFactory(lanNet.socketFactory)
            .build()
          return executeWithClient(lanClient, request)
        } catch (lanErr: IOException) {
          okErr.addSuppressed(lanErr)
        }
      }
      throw okErr
    }
  }

  private fun serializePaymentAccountsArray(accounts: List<ServerPaymentAccountDto>): JSONArray {
    return JSONArray().apply {
      accounts.forEach { acc ->
        put(JSONObject().apply {
          put("id", acc.id)
          put("holder_name", acc.holderName)
          put("bank_name", acc.bankName)
          put("account_or_card_number", acc.accountOrCardNumber)
          put("last_four_digits", acc.lastFourDigits)
          put("phone_number", acc.phoneNumber)
          put("currency_code", acc.currencyCode)
          if (!acc.qrUrl.isNullOrBlank()) put("qr_url", acc.qrUrl)
          if (!acc.qrBase64.isNullOrBlank()) put("qr_base64", acc.qrBase64)
          put("supports_transfer", acc.supportsTransfer)
          put("supports_transfermovil", acc.supportsTransfermovil)
          put("is_active", acc.isActive)
          put("created_at", acc.createdAt)
        })
      }
    }
  }

  internal fun detectImageMeta(
    bytes: ByteArray,
    defaultExt: String,
    defaultMime: String,
  ): Pair<String, String> {
    if (bytes.size >= 4 &&
      bytes[0] == 0x89.toByte() &&
      bytes[1] == 0x50.toByte() &&
      bytes[2] == 0x4E.toByte() &&
      bytes[3] == 0x47.toByte()
    ) {
      return "png" to "image/png"
    }
    if (bytes.size >= 3 &&
      bytes[0] == 0xFF.toByte() &&
      bytes[1] == 0xD8.toByte() &&
      bytes[2] == 0xFF.toByte()
    ) {
      return "jpg" to "image/jpeg"
    }
    if (bytes.size >= 12 &&
      bytes[0] == 'R'.code.toByte() &&
      bytes[1] == 'I'.code.toByte() &&
      bytes[2] == 'F'.code.toByte() &&
      bytes[3] == 'F'.code.toByte() &&
      bytes[8] == 'W'.code.toByte() &&
      bytes[9] == 'E'.code.toByte() &&
      bytes[10] == 'B'.code.toByte() &&
      bytes[11] == 'P'.code.toByte()
    ) {
      return "webp" to "image/webp"
    }
    if (bytes.size >= 4 &&
      bytes[0] == 'G'.code.toByte() &&
      bytes[1] == 'I'.code.toByte() &&
      bytes[2] == 'F'.code.toByte() &&
      bytes[3] == '8'.code.toByte()
    ) {
      return "gif" to "image/gif"
    }
    return defaultExt to defaultMime
  }
}

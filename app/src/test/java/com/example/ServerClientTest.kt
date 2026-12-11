package com.example

import com.example.core.ServerUiLabels
import com.example.data.remote.ApiHttpException
import com.example.data.remote.NexoApiClient
import com.example.data.remote.NexoSyncManager
import com.example.data.remote.ServerJsonParser
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerClientTest {

  @Test
  fun `normalizeServerUrl parses bare IPs, host-port, connect QR URLs, and JSON payloads`() {
    assertEquals("http://192.168.1.45:8765", ServerJsonParser.normalizeServerUrl("192.168.1.45"))
    assertEquals("http://192.168.1.45:9000", ServerJsonParser.normalizeServerUrl("192.168.1.45:9000"))
    assertEquals("http://192.168.1.45:8765", ServerJsonParser.normalizeServerUrl("http://192.168.1.45:8765/connect"))
    assertEquals("http://192.168.1.45:8765", ServerJsonParser.normalizeServerUrl("""{"host":"192.168.1.45","port":8765}"""))
    assertEquals("http://10.0.2.2:8765", ServerJsonParser.normalizeServerUrl("""{"url":"http://10.0.2.2:8765/connect"}"""))
    assertNull(ServerJsonParser.normalizeServerUrl("   "))
    assertNull(ServerJsonParser.normalizeServerUrl("ftp://192.168.1.45:8765"))
  }

  @Test
  fun `ServerJsonParser parses snake_case and camelCase server DTOs accurately`() {
    val health = ServerJsonParser.parseHealth(
      """{"status":"ok","service":"nexo-contable-pro-server","database":"ok","timestamp":1710000,"products":620}"""
    )
    assertEquals("ok", health.status)
    assertEquals(620, health.productsCount)

    val login = ServerJsonParser.parseLogin(
      """{"access_token":"tok123","expires_at":99999,"user":{"id":2,"username":"vendedor1","display_name":"Carlos"}}"""
    )
    assertEquals("tok123", login.accessToken)
    assertEquals(2L, login.user.id)
    assertEquals("Carlos", login.user.displayName)

    val me = ServerJsonParser.parseMe(
      """{"id":2,"username":"vendedor1","display_name":"Carlos","active":1,"role":"SELLER","permissions":["sales.create","cash.operate"]}"""
    )
    assertTrue(me.isActive)
    assertEquals("SELLER", me.role)
    assertEquals(listOf("sales.create", "cash.operate"), me.permissions)

    val users = ServerJsonParser.parseUsers(
      """[{"id":1,"username":"owner","display_name":"Dueño","active":1,"role":"OWNER","created_at":100},{"id":3,"username":"alm","display_name":"Almacenero","active":0,"role":"WAREHOUSE","created_at":200}]"""
    )
    assertEquals(2, users.size)
    assertTrue(users[0].isActive)
    assertFalse(users[1].isActive)
    assertEquals("WAREHOUSE", users[1].role)

    val products = ServerJsonParser.parseProducts(
      """[{"id":10,"code":"P-10","name":"Arroz","description":"1kg","category":"Granos","costPriceCents":1200,"salePriceCents":1800,"stock":null,"minStock":5.0,"isActive":1,"updatedAt":555}]"""
    )
    assertEquals(1, products.size)
    assertNull(products[0].stock)
    assertTrue(products[0].isActive)
    assertEquals(1800L, products[0].salePriceCents)

    val shiftOpen = ServerJsonParser.parseShiftOpen(
      """{"shift_id":42,"register_id":3,"opening_inventory":{"10":8.5,"11":2}}"""
    )
    assertEquals(42L, shiftOpen.shiftId)
    assertEquals(3L, shiftOpen.registerId)
    assertEquals(8.5, shiftOpen.openingInventory[10L] ?: 0.0, 0.001)

    val shiftClose = ServerJsonParser.parseShiftClose(
      """{"shift_id":42,"summary":{"cash_expected_cents":5000,"cash_counted_cents":4800,"cash_difference_cents":-200},"inventory_remains_assigned":true,"cash_register_balance_cents":9800}"""
    )
    assertEquals(42L, shiftClose.shiftId)
    assertEquals(5000L, shiftClose.expectedCashCents)
    assertEquals(-200L, shiftClose.differenceCashCents)
    assertTrue(shiftClose.inventoryRemainsAssigned)

    val pull = ServerJsonParser.parseSyncPull(
      """{"server_time":7777,"products":[{"id":10,"code":"P-10","name":"Arroz","costPriceCents":1200,"salePriceCents":1800,"minStock":5,"isActive":1,"updatedAt":7770}],"seller_inventory":[{"product_id":10,"quantity":4.0,"updated_at":7775}],"assignments":[]}"""
    )
    assertEquals(7777L, pull.serverTime)
    assertEquals(1, pull.products.size)
    assertEquals(4.0, pull.sellerInventory[0].quantity, 0.001)
  }

  @Test
  fun `NexoApiClient executes HTTP calls with bearer auth and handles FastAPI error details`() = runBlocking {
    val receivedAuth = mutableListOf<String?>()
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/health") { ex ->
      val body = """{"status":"ok","service":"nexo-contable-pro-server","database":"ok","timestamp":1000,"products":1}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/auth/login") { ex ->
      val body = """{"access_token":"secret-tok","expires_at":9999,"user":{"id":1,"username":"owner","display_name":"Dueño"}}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/products") { ex ->
      receivedAuth.add(ex.requestHeaders.getFirst("Authorization"))
      val body = """[{"id":5,"code":"C-5","name":"Café","description":"","category":"Bebidas","costPriceCents":500,"salePriceCents":900,"stock":12,"minStock":2,"isActive":1,"updatedAt":1200}]"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/sales") { ex ->
      receivedAuth.add(ex.requestHeaders.getFirst("Authorization"))
      if (ex.requestMethod == "POST") {
        val body = """{"sale_id":99,"receipt_number":"V-0099","subtotal_cents":900,"discount_cents":0,"total_cents":900,"change_cents":100,"currency_code":"CUP","duplicate":false}"""
        ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
      } else {
        ex.sendResponseHeaders(403, 0)
      }
    }
    server.createContext("/inventory/assignments") { ex ->
      val body = """{"detail":"Stock insuficiente en almacén general"}"""
      ex.sendResponseHeaders(400, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.start()

    try {
      val baseUrl = "http://127.0.0.1:${server.address.port}"
      val client = NexoApiClient()

      val h = client.getHealth(baseUrl).getOrThrow()
      assertEquals("ok", h.status)

      val login = client.login(baseUrl, "owner", "12345678", "Pixel").getOrThrow()
      assertEquals("secret-tok", login.accessToken)

      val products = client.getAllProducts(baseUrl, login.accessToken).getOrThrow()
      assertEquals(1, products.size)
      assertEquals("Café", products[0].name)

      val saleResp = client.postSaleRaw(
        baseUrl,
        login.accessToken,
        """{"client_operation_id":"op-1","shift_id":1,"items":[{"product_id":5,"quantity":1}],"payment_method":"Efectivo","amount_paid_cents":1000}""",
      ).getOrThrow()
      assertEquals(99L, saleResp.saleId)
      assertEquals("V-0099", saleResp.receiptNumber)

      val fail = client.postAssignmentRaw(baseUrl, login.accessToken, """{"operation_id":"a1"}""")
      assertTrue(fail.isFailure)
      val err = fail.exceptionOrNull() as ApiHttpException
      assertEquals(400, err.statusCode)
      assertEquals("Stock insuficiente en almacén general", err.message)

      assertTrue(receivedAuth.all { it == "Bearer secret-tok" })
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun `ServerUiLabels maps all role, permission, and status codes to Spanish and sync interval is 12s`() {
    assertEquals("Dueño", ServerUiLabels.roleSpanishName("OWNER"))
    assertEquals("Dueño", ServerUiLabels.roleSpanishName("ADMIN"))
    assertEquals("Almacenero", ServerUiLabels.roleSpanishName("WAREHOUSE"))
    assertEquals("Vendedor", ServerUiLabels.roleSpanishName("SELLER"))
    assertEquals("Vendedor", ServerUiLabels.roleSpanishName("CASHIER"))
    assertEquals("Contador", ServerUiLabels.roleSpanishName("ACCOUNTANT"))

    assertEquals("Consultar catálogo de productos", ServerUiLabels.permissionSpanishTitle("catalog.read"))
    assertEquals("Registrar ventas", ServerUiLabels.permissionSpanishTitle("sales.create"))
    assertEquals("Cerrar turno de tienda", ServerUiLabels.permissionSpanishTitle("shifts.close.self"))

    assertEquals("Aplicada", ServerUiLabels.assignmentStatusSpanish("POSTED"))
    assertEquals("Pendiente", ServerUiLabels.assignmentStatusSpanish("PENDING"))
    assertEquals("Cancelada", ServerUiLabels.assignmentStatusSpanish("CANCELLED"))

    assertEquals(12_000L, NexoSyncManager.AUTO_SYNC_INTERVAL_MS)
  }

  @Test
  fun `ServerJsonParser parses initial setup and business config DTOs`() {
    val health = ServerJsonParser.parseHealth(
      """{"status":"ok","service":"Nexo","database":"ok","timestamp":1,"products":0,"needs_setup":true,"business_name":"Bodega Nueva"}"""
    )
    assertTrue(health.needsSetup)
    assertEquals("Bodega Nueva", health.businessName)

    val login = ServerJsonParser.parseLogin(
      """{"access_token":"t1","expires_at":999,"must_change_password":1,"user":{"id":1,"username":"admin","display_name":"Administrador"}}"""
    )
    assertTrue(login.user.mustChangePassword)

    val biz = ServerJsonParser.parseBusinessConfig(
      """{"business_name":"Mi Tienda","owner_name":"Carlos","currency_code":"USD","currency_symbol":"$"}"""
    )
    assertEquals("Mi Tienda", biz.businessName)
    assertEquals("Carlos", biz.ownerName)
    assertEquals("USD", biz.currencyCode)
    assertEquals("$", biz.currencySymbol)
  }

  @Test
  fun `NexoSyncManager handles must_change_password 403 server lock cleanly and completes onboarding`() = runBlocking {
    val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<NexoApplication>()
    val serverPrefs = com.example.data.local.ServerPreferences(app)
    serverPrefs.disconnectServer()

    val authorizedCalls = mutableListOf<String>()
    val forbiddenCalls = mutableListOf<String>()
    var adminRotated = false
    var currentBusinessJson: String? = null

    val users = mutableListOf(
      mutableMapOf<String, Any>(
        "id" to 1L,
        "username" to "admin",
        "display_name" to "Administrador",
        "role" to "OWNER",
        "password" to "12345678",
        "must_change_password" to true,
      )
    )
    var tokenSeq = 1
    val activeTokens = mutableMapOf<String, MutableMap<String, Any>>()

    fun userForToken(ex: com.sun.net.httpserver.HttpExchange): MutableMap<String, Any>? {
      val tok = ex.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ")?.trim().orEmpty()
      return activeTokens[tok]
    }

    fun requireUnlocked(ex: com.sun.net.httpserver.HttpExchange): MutableMap<String, Any>? {
      val u = userForToken(ex)
      if (u == null) {
        val err = """{"detail":"Sesión inválida o vencida"}"""
        ex.sendResponseHeaders(401, err.toByteArray().size.toLong())
        ex.responseBody.use { it.write(err.toByteArray()) }
        return null
      }
      if (u["must_change_password"] == true) {
        forbiddenCalls.add("${ex.requestMethod} ${ex.requestURI.path}")
        val err = """{"detail":"Debes cambiar la contraseña inicial antes de operar"}"""
        ex.sendResponseHeaders(403, err.toByteArray().size.toLong())
        ex.responseBody.use { it.write(err.toByteArray()) }
        return null
      }
      return u
    }

    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/connect") { ex ->
      val body = """{"service":"Servidor Nexo","api_version":"0.1.0","login_endpoint":"/auth/login","requires_individual_login":true,"needs_setup":true}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/auth/login") { ex ->
      val req = org.json.JSONObject(ex.requestBody.bufferedReader().readText())
      val u = req.getString("username")
      val p = req.getString("password")
      val found = users.firstOrNull { (it["username"] as String).equals(u, true) && it["password"] == p }
      if (found == null) {
        val err = """{"detail":"Credenciales incorrectas"}"""
        ex.sendResponseHeaders(401, err.toByteArray().size.toLong())
        ex.responseBody.use { it.write(err.toByteArray()) }
      } else {
        val tok = "tok-${found["username"]}-${tokenSeq++}"
        activeTokens[tok] = found
        val mustChange = found["must_change_password"] == true
        val body = """{"access_token":"$tok","expires_at":9999999999,"must_change_password":$mustChange,"user":{"id":${found["id"]},"username":"${found["username"]}","display_name":"${found["display_name"]}","must_change_password":$mustChange}}"""
        ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
      }
    }
    server.createContext("/auth/me") { ex ->
      val found = userForToken(ex)
      if (found == null) {
        val err = """{"detail":"Sesión inválida"}"""
        ex.sendResponseHeaders(401, err.toByteArray().size.toLong())
        ex.responseBody.use { it.write(err.toByteArray()) }
      } else {
        val mustChange = found["must_change_password"] == true
        val body = """{"id":${found["id"]},"username":"${found["username"]}","display_name":"${found["display_name"]}","active":1,"role":"${found["role"]}","must_change_password":$mustChange,"permissions":["business.admin","users.manage","roles.manage","catalog.read","cash.operate","reports.read.all"]}"""
        ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
      }
    }
    server.createContext("/auth/change-password") { ex ->
      val found = userForToken(ex)
      if (found == null) {
        val err = """{"detail":"Sesión inválida"}"""
        ex.sendResponseHeaders(401, err.toByteArray().size.toLong())
        ex.responseBody.use { it.write(err.toByteArray()) }
      } else {
        val req = org.json.JSONObject(ex.requestBody.bufferedReader().readText())
        val curPwd = req.optString("current_password")
        val newPwd = req.optString("new_password")
        if (found["password"] != curPwd) {
          val err = """{"detail":"Contraseña actual incorrecta"}"""
          ex.sendResponseHeaders(400, err.toByteArray().size.toLong())
          ex.responseBody.use { it.write(err.toByteArray()) }
        } else {
          found["password"] = newPwd
          found["must_change_password"] = false
          // Simulate server invalidating old tokens on password change
          activeTokens.entries.removeIf { it.value["id"] == found["id"] }
          val body = """{"ok":true}"""
          ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
          ex.responseBody.use { it.write(body.toByteArray()) }
        }
      }
    }
    server.createContext("/users") { ex ->
      requireUnlocked(ex) ?: return@createContext
      val path = ex.requestURI.path
      if (ex.requestMethod == "PUT" && path.endsWith("/credentials")) {
        val req = org.json.JSONObject(ex.requestBody.bufferedReader().readText())
        users.first { it["id"] == 1L }["password"] = req.getString("password")
        adminRotated = true
        val body = """{"ok":true}"""
        ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
      } else if (ex.requestMethod == "POST") {
        val req = org.json.JSONObject(ex.requestBody.bufferedReader().readText())
        val newId = (users.maxOf { it["id"] as Long }) + 1L
        users.add(
          mutableMapOf(
            "id" to newId,
            "username" to req.getString("username"),
            "display_name" to req.getString("display_name"),
            "role" to req.getString("role_code"),
            "password" to req.getString("password"),
            "must_change_password" to false,
          )
        )
        val body = """{"id":$newId,"username":"${req.getString("username")}","role":"${req.getString("role_code")}"}"""
        ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
      } else {
        val arr = org.json.JSONArray()
        users.forEach { u ->
          arr.put(
            org.json.JSONObject().apply {
              put("id", u["id"])
              put("username", u["username"])
              put("display_name", u["display_name"])
              put("role", u["role"])
              put("active", 1)
            }
          )
        }
        val body = arr.toString()
        ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
      }
    }
    server.createContext("/roles") { ex ->
      requireUnlocked(ex) ?: return@createContext
      val body = """[{"id":1,"code":"OWNER","name":"Dueño","description":"","is_system":1,"permissions":["business.admin"]},{"id":4,"code":"SELLER","name":"Vendedor","description":"","is_system":1,"permissions":["sales.create"]}]"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/permissions") { ex ->
      requireUnlocked(ex) ?: return@createContext
      val body = "[]"
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/products") { ex ->
      requireUnlocked(ex) ?: return@createContext
      val body = "[]"
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/inventory/warehouse") { ex ->
      requireUnlocked(ex) ?: return@createContext
      ex.sendResponseHeaders(200, 2)
      ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/inventory/mine") { ex ->
      requireUnlocked(ex) ?: return@createContext
      ex.sendResponseHeaders(200, 2)
      ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/inventory/assignments") { ex ->
      requireUnlocked(ex) ?: return@createContext
      ex.sendResponseHeaders(200, 2)
      ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/sales") { ex ->
      requireUnlocked(ex) ?: return@createContext
      ex.sendResponseHeaders(200, 2)
      ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/expenses") { ex ->
      requireUnlocked(ex) ?: return@createContext
      ex.sendResponseHeaders(200, 2)
      ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/reports/overview") { ex ->
      requireUnlocked(ex) ?: return@createContext
      val body = """{"products":0,"warehouse_units":0,"seller_units":0,"active_sellers":0,"open_shifts":0,"active_registers":1}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/stores") { ex ->
      requireUnlocked(ex) ?: return@createContext
      if (ex.requestMethod == "POST" && ex.requestURI.path.contains("/users/")) {
        authorizedCalls.add(ex.requestURI.path)
        ex.sendResponseHeaders(200, 11)
        ex.responseBody.use { it.write("""{"ok":true}""".toByteArray()) }
      } else {
        val body = """[{"id":1,"name":"Tienda Principal","code":"T1","location":"","is_active":true}]"""
        ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
      }
    }
    server.createContext("/cash/registers") { ex ->
      requireUnlocked(ex) ?: return@createContext
      if (ex.requestMethod == "POST" && ex.requestURI.path.contains("/users/")) {
        authorizedCalls.add(ex.requestURI.path)
        ex.sendResponseHeaders(200, 11)
        ex.responseBody.use { it.write("""{"ok":true}""".toByteArray()) }
      } else {
        val body = """[{"id":1,"name":"Caja principal","location":"","opening_float_cents":0,"current_balance_cents":0,"active":1}]"""
        ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
      }
    }
    server.createContext("/business") { ex ->
      requireUnlocked(ex) ?: return@createContext
      if (ex.requestMethod == "PUT") {
        currentBusinessJson = ex.requestBody.bufferedReader().readText()
        ex.sendResponseHeaders(200, 11)
        ex.responseBody.use { it.write("""{"ok":true}""".toByteArray()) }
      } else {
        val body = currentBusinessJson ?: """{"business_name":""}"""
        ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
        ex.responseBody.use { it.write(body.toByteArray()) }
      }
    }
    server.start()

    try {
      val baseUrl = "http://127.0.0.1:${server.address.port}"
      val manager = NexoSyncManager(
        apiClient = NexoApiClient(),
        lanDiscovery = com.example.data.remote.LanServerDiscovery(),
        serverPreferences = serverPrefs,
        repository = app.container.repository,
      )

      manager.probeAndPair(baseUrl).getOrThrow()
      manager.login("admin", "12345678").getOrThrow()

      val afterBootstrapLogin = serverPrefs.getConfig()
      assertTrue(afterBootstrapLogin.pendingInitialSetup)
      assertEquals("admin", afterBootstrapLogin.username)
      assertTrue("Expected no 403 calls during initial login, got $forbiddenCalls", forbiddenCalls.isEmpty())

      val newOwner = manager.completeOnboardingAccount(
        displayName = "Carlos Pérez",
        newUsername = "carlos",
        newPassword = "MiClaveSegura99",
      ).getOrThrow()
      assertEquals("carlos", newOwner.username)
      assertTrue(adminRotated)
      assertTrue("Expected no 403 calls during onboarding account creation, got $forbiddenCalls", forbiddenCalls.isEmpty())

      val afterAccountCfg = serverPrefs.getConfig()
      assertEquals("carlos", afterAccountCfg.username)
      assertTrue(afterAccountCfg.pendingInitialSetup)

      manager.saveOnboardingBusiness(
        businessName = "Bodega El Sol",
        ownerName = "Carlos Pérez",
        currencyCode = "CUP",
        currencySymbol = "CUP ",
      ).getOrThrow()

      val worker = manager.createOnboardingWorker(
        displayName = "Ana Ventas",
        username = "ana",
        password = "AnaPassword123",
        roleCode = "SELLER",
        assignedStoreIds = listOf(1L),
      ).getOrThrow()
      assertEquals("ana", worker?.username)
      assertTrue(authorizedCalls.contains("/stores/1/users/${worker?.id}"))

      manager.finishOnboarding().getOrThrow()
      manager.stopPeriodicSync()

      val finalSession = serverPrefs.getConfig()
      assertFalse(finalSession.pendingInitialSetup)
      assertTrue(finalSession.isSetupCompletedFor(baseUrl))
      assertTrue(forbiddenCalls.isEmpty())

      // Re-login with the newly created owner should skip onboarding and keep business name.
      manager.logout()
      manager.login("carlos", "MiClaveSegura99").getOrThrow()
      manager.stopPeriodicSync()
      assertFalse(serverPrefs.getConfig().pendingInitialSetup)
      assertEquals("Bodega El Sol", app.container.repository.businessConfigFlow.first()?.businessName)
    } finally {
      serverPrefs.disconnectServer()
      server.stop(0)
    }
  }

  @Test
  fun `LanServerDiscovery probes delayed server responses and probeAndPair records diagnostic errors`() = runBlocking {
    assertEquals("http://192.168.1.50:8765", ServerJsonParser.normalizeServerUrl("192,168,1,50:8765"))
    assertEquals(15, ServerJsonParser.parseHealth("""{"status":"ok","products_count":15}""").productsCount)

    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/health") { ex ->
      Thread.sleep(420L)
      val body = """{"status":"ok","service":"Nexo Contable Pro Server","database":"ok","timestamp":1000,"products":7}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/connect") { ex ->
      val body = """{"service":"Nexo Contable Pro Server","api_version":"0.1.0","login_endpoint":"/auth/login","requires_individual_login":true}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.start()

    val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<NexoApplication>()
    val discovery = com.example.data.remote.LanServerDiscovery(null)
    val manager = NexoSyncManager(
      apiClient = NexoApiClient(),
      lanDiscovery = discovery,
      serverPreferences = app.container.serverPreferences,
      repository = app.container.repository,
    )

    try {
      val port = server.address.port
      val probed = discovery.probeHealth("http://127.0.0.1:$port")
      assertEquals("http://127.0.0.1:$port", probed?.baseUrl)
      assertEquals(7, probed?.productsCount)

      val unusedSocket = java.net.ServerSocket(0).use { it.localPort }
      val failedPair = manager.probeAndPair("127.0.0.1:$unusedSocket")
      assertTrue(failedPair.isFailure)
      val errMsg = manager.lastSyncError.value.orEmpty()
      assertTrue("Expected Spanish connection refusal message, got: $errMsg", errMsg.contains("127.0.0.1:$unusedSocket"))
      assertTrue("Expected technical detail suffix, got: $errMsg", errMsg.contains("Detalle:"))
      assertTrue("Expected mobile network TCP diagnostic line, got: $errMsg", errMsg.contains("Red móvil:"))

      // Verify broken system HTTP proxy is bypassed for local/LAN servers
      val defaultSelector = java.net.ProxySelector.getDefault()
      val deadProxyPort = java.net.ServerSocket(0).use { it.localPort }
      java.net.ProxySelector.setDefault(object : java.net.ProxySelector() {
        override fun select(uri: java.net.URI?): MutableList<java.net.Proxy> =
          mutableListOf(java.net.Proxy(java.net.Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", deadProxyPort)))
        override fun connectFailed(uri: java.net.URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) = Unit
      })
      try {
        val okPairThroughBrokenProxy = manager.probeAndPair("http://127.0.0.1:$port/connect").getOrThrow()
        assertEquals("Nexo Contable Pro Server", okPairThroughBrokenProxy.service)
        assertNull(manager.lastSyncError.value)
        assertEquals("http://127.0.0.1:$port", discovery.probeHealth("127.0.0.1:$port")?.baseUrl)
      } finally {
        java.net.ProxySelector.setDefault(defaultSelector)
      }

      // Verify ZXing QR encoder/decoder round-trip used by BarcodeScannerDialog
      val qrPayload = "http://192.168.0.102:8765/connect"
      val matrix = com.google.zxing.MultiFormatWriter().encode(
        qrPayload,
        com.google.zxing.BarcodeFormat.QR_CODE,
        180,
        180,
      )
      val yuv = ByteArray(matrix.width * matrix.height) { idx ->
        val x = idx % matrix.width
        val y = idx / matrix.width
        if (matrix.get(x, y)) 10.toByte() else 240.toByte()
      }
      val src = com.google.zxing.PlanarYUVLuminanceSource(yuv, matrix.width, matrix.height, 0, 0, matrix.width, matrix.height, false)
      val decoded = com.google.zxing.MultiFormatReader().decode(
        com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(src))
      )
      assertEquals(qrPayload, decoded.text)
      assertEquals("http://192.168.0.102:8765", ServerJsonParser.normalizeServerUrl(decoded.text))
    } finally {
      app.container.serverPreferences.disconnectServer()
      server.stop(0)
    }
  }

  @Test
  fun `product images, payment accounts persist across wipe, and reopen store shift endpoint works`() = runBlocking {
    assertEquals(
      "http://192.168.1.10:8765/media/products/p5.jpg",
      ServerJsonParser.resolveMediaUrl("http://192.168.1.10:8765", "/media/products/p5.jpg"),
    )
    assertEquals(
      "http://192.168.1.10:8765/media/qr.png",
      ServerJsonParser.resolveMediaUrl("http://192.168.1.10:8765/", "qr.png"),
    )

    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val storedAccounts = mutableListOf<org.json.JSONObject>()
    var reopenedShiftId: Long? = null

    server.createContext("/products/5/image") { ex ->
      val body = """{"image_url":"/media/products/5.jpg"}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/payment-accounts") { ex ->
      if (ex.requestMethod == "POST") {
        val req = org.json.JSONObject(ex.requestBody.bufferedReader().readText())
        val created = org.json.JSONObject().apply {
          put("id", 77L)
          put("holder_name", req.getString("holder_name"))
          put("bank_name", req.getString("bank_name"))
          put("account_or_card_number", req.getString("account_or_card_number"))
          put("phone_number", req.optString("phone_number"))
          put("currency_code", req.optString("currency_code", "CUP"))
          put("supports_transfer", req.optBoolean("supports_transfer", true))
          put("supports_transfermovil", req.optBoolean("supports_transfermovil", true))
          put("qr_url", "/media/qr_77.png")
          put("is_active", true)
        }
        storedAccounts.clear()
        storedAccounts.add(created)
        val raw = created.toString()
        ex.sendResponseHeaders(200, raw.toByteArray().size.toLong())
        ex.responseBody.use { it.write(raw.toByteArray()) }
      } else {
        val arr = org.json.JSONArray()
        storedAccounts.forEach { arr.put(it) }
        val raw = arr.toString()
        ex.sendResponseHeaders(200, raw.toByteArray().size.toLong())
        ex.responseBody.use { it.write(raw.toByteArray()) }
      }
    }
    server.createContext("/closings/store-shifts/19/reopen") { ex ->
      reopenedShiftId = 19L
      val body = """{"id":19,"store_id":1,"store_name":"Tienda 1","status":"OPEN","opened_by_name":"Pedro"}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.start()

    try {
      val baseUrl = "http://127.0.0.1:${server.address.port}"
      val client = NexoApiClient()

      val imgUrl = client.uploadProductImage(baseUrl, "tok", 5L, byteArrayOf(1, 2, 3), null).getOrThrow()
      assertEquals("/media/products/5.jpg", imgUrl)

      val createdAcc = client.upsertPaymentAccount(
        baseUrl = baseUrl,
        token = "tok",
        existingId = null,
        holderName = "Ana López",
        bankName = "BANDEC",
        accountOrCardNumber = "9224123456789012",
        phoneNumber = "52345678",
        currencyCode = "CUP",
        supportsTransfer = true,
        supportsTransfermovil = true,
      ).getOrThrow()
      assertEquals(77L, createdAcc.id)
      assertEquals("9012", createdAcc.lastFourDigits)

      // Simulate reinstall recovery into Repository
      val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<NexoApplication>()
      val repo = app.container.repository
      val pulledAccounts = client.getPaymentAccounts(baseUrl, "tok").getOrThrow()
      repo.replaceSyncedPaymentAccounts(pulledAccounts, baseUrl)
      val savedAccounts = repo.paymentAccountsFlow.first()
      assertEquals(1, savedAccounts.size)
      assertEquals("BANDEC", savedAccounts[0].bankName)
      assertEquals("$baseUrl/media/qr_77.png", savedAccounts[0].qrImagePath)

      val parsedProds = ServerJsonParser.parseProducts(
        """[{"id":5,"code":"P-5","name":"Café","costPriceCents":100,"salePriceCents":200,"stock":10,"minStock":1,"image_url":"/media/products/5.jpg","isActive":1,"updatedAt":100}]"""
      )
      repo.upsertSyncedProducts(parsedProds, serverBaseUrl = baseUrl)
      val savedProd = repo.productsFlow.first().first { it.id == 5L }
      assertEquals("$baseUrl/media/products/5.jpg", savedProd.imagePath)

      val reopened = client.reopenStoreShift(baseUrl, "tok", 19L, "Revisión contable").getOrThrow()
      assertEquals(19L, reopenedShiftId)
      assertEquals("OPEN", reopened?.status)
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun `detectImageMeta and resolveMediaUrl validate image headers and reject local filesystem paths`() {
    val client = NexoApiClient()
    assertEquals("png" to "image/png", client.detectImageMeta(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D), "jpg", "image/jpeg"))
    assertEquals("jpg" to "image/jpeg", client.detectImageMeta(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()), "png", "image/png"))
    assertEquals("webp" to "image/webp", client.detectImageMeta("RIFF1234WEBP".toByteArray(), "jpg", "image/jpeg"))
    assertEquals("gif" to "image/gif", client.detectImageMeta("GIF89a".toByteArray(), "jpg", "image/jpeg"))
    assertEquals("jpg" to "image/jpeg", client.detectImageMeta(byteArrayOf(1, 2, 3, 4), "jpg", "image/jpeg"))

    assertNull(ServerJsonParser.resolveMediaUrl("http://192.168.1.10:8765", "file:///storage/emulated/0/a.jpg"))
    assertNull(ServerJsonParser.resolveMediaUrl("http://192.168.1.10:8765", "content://media/external/images/1"))
    assertNull(ServerJsonParser.resolveMediaUrl("http://192.168.1.10:8765", "/data/user/0/com.example/files/a.jpg"))
    assertNull(ServerJsonParser.resolveMediaUrl("http://192.168.1.10:8765", "/storage/emulated/0/DCIM/a.jpg"))
    assertEquals(
      "http://192.168.1.10:8765/media/products/a.webp",
      ServerJsonParser.resolveMediaUrl("http://192.168.1.10:8765", "/media/products/a.webp"),
    )
  }

  @Test
  fun `parseSales preserves item lines and replaceSyncedSales persists SaleItemEntity rows`() = runBlocking {
    val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<NexoApplication>()
    val repo = app.container.repository
    val parsedProds = ServerJsonParser.parseProducts(
      """[{"id":50,"code":"C-50","name":"Café Molido","costPriceCents":500,"salePriceCents":900,"stock":10,"minStock":1,"isActive":1,"updatedAt":100}]"""
    )
    repo.upsertSyncedProducts(parsedProds, fullReplace = true, serverBaseUrl = "http://127.0.0.1:8765")

    val parsedSales = ServerJsonParser.parseSales(
      """[{
        "id": 901,
        "receipt_number": "V-0901",
        "client_operation_id": "op-901",
        "customer_name": "Cliente Mostrador",
        "currency_code": "CUP",
        "currency_symbol": "CUP ",
        "subtotal_cents": 1800,
        "discount_cents": 0,
        "total_cents": 1800,
        "total_cost_cents": 1000,
        "gross_profit_cents": 800,
        "payment_method": "Efectivo",
        "amount_paid_cents": 2000,
        "change_cents": 200,
        "performed_by": "ana",
        "timestamp": 1710000000000,
        "items": [{
          "id": 101,
          "sale_id": 901,
          "product_id": 50,
          "product_code_snapshot": "C-50",
          "product_name_snapshot": "Café Molido",
          "quantity": 2.0,
          "unit_price_cents": 900,
          "unit_cost_cents": 500,
          "line_total_cents": 1800,
          "line_cost_cents": 1000,
          "returned_quantity": 0.0
        }]
      }]"""
    )
    assertEquals(1, parsedSales.size)
    assertEquals(1, parsedSales[0].items.size)
    assertEquals(50L, parsedSales[0].items[0].productId)

    repo.replaceSyncedSales(parsedSales)
    val syncedSale = repo.salesFlow.first().first { it.sale.id == 901L }
    assertEquals(1, syncedSale.items.size)
    assertEquals("C-50", syncedSale.items[0].productCodeSnapshot)
    assertEquals("Café Molido", syncedSale.items[0].productNameSnapshot)
    assertEquals(2.0, syncedSale.items[0].quantity, 0.001)
    assertEquals(1800L, syncedSale.items[0].lineTotalCents)
  }

  @Test
  fun `upload failures on createProduct updateProduct and savePaymentAccount surface explicit errors`() = runBlocking {
    val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<NexoApplication>()
    val serverPrefs = app.container.serverPreferences
    serverPrefs.disconnectServer()

    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/connect") { ex ->
      val body = """{"service":"Servidor Nexo","api_version":"0.2.0","login_endpoint":"/auth/login","requires_individual_login":true,"needs_setup":false}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/auth/login") { ex ->
      val body = """{"access_token":"owner-tok","expires_at":9999999999,"user":{"id":1,"username":"owner","display_name":"Dueño"}}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/auth/me") { ex ->
      val body = """{"id":1,"username":"owner","display_name":"Dueño","active":1,"role":"OWNER","permissions":["business.admin","catalog.write","catalog.read","reports.read.all"]}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/products") { ex ->
      val path = ex.requestURI.path
      when {
        path.endsWith("/image") -> {
          val err = """{"detail":"Error escribiendo imagen en disco"}"""
          ex.sendResponseHeaders(500, err.toByteArray().size.toLong())
          ex.responseBody.use { it.write(err.toByteArray()) }
        }
        ex.requestMethod == "POST" -> {
          val body = """{"id":5,"code":"P-5","name":"Producto Foto","costPriceCents":100,"salePriceCents":200}"""
          ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
          ex.responseBody.use { it.write(body.toByteArray()) }
        }
        ex.requestMethod == "PATCH" -> {
          val body = """{"id":5,"code":"P-5","name":"Producto Foto","costPriceCents":100,"salePriceCents":200}"""
          ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
          ex.responseBody.use { it.write(body.toByteArray()) }
        }
        else -> {
          val body = """[{"id":5,"code":"P-5","name":"Producto Foto","costPriceCents":100,"salePriceCents":200,"stock":10,"minStock":1,"isActive":1,"updatedAt":100}]"""
          ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
          ex.responseBody.use { it.write(body.toByteArray()) }
        }
      }
    }
    server.createContext("/payment-accounts") { ex ->
      val path = ex.requestURI.path
      when {
        path.endsWith("/qr") -> {
          val err = """{"detail":"Error guardando QR"}"""
          ex.sendResponseHeaders(500, err.toByteArray().size.toLong())
          ex.responseBody.use { it.write(err.toByteArray()) }
        }
        ex.requestMethod == "POST" -> {
          val body = """{"id":77,"holder_name":"Ana","bank_name":"BANDEC","account_or_card_number":"9224123456789012","is_active":true}"""
          ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
          ex.responseBody.use { it.write(body.toByteArray()) }
        }
        else -> {
          val body = """[{"id":77,"holder_name":"Ana","bank_name":"BANDEC","account_or_card_number":"9224123456789012","is_active":true}]"""
          ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
          ex.responseBody.use { it.write(body.toByteArray()) }
        }
      }
    }
    server.createContext("/stores") { ex ->
      val body = """[{"id":1,"name":"Tienda 1","code":"T1","location":"","is_active":true}]"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/cash/registers") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/categories") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/inventory/warehouse") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/inventory/stores/1") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/inventory/alerts/low-stock") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/sales") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/expenses") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/users") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/cycles/current") { ex ->
      ex.sendResponseHeaders(404, 2); ex.responseBody.use { it.write("{}".toByteArray()) }
    }
    server.createContext("/shifts/current") { ex ->
      ex.sendResponseHeaders(404, 2); ex.responseBody.use { it.write("{}".toByteArray()) }
    }
    server.createContext("/closings/pending") { ex ->
      ex.sendResponseHeaders(404, 2); ex.responseBody.use { it.write("{}".toByteArray()) }
    }
    server.createContext("/reports/overview") { ex ->
      val body = """{"products":1,"warehouse_units":0,"seller_units":0,"active_sellers":0,"open_shifts":0,"active_registers":0}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/inventory/assignments") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/business") { ex ->
      val body = """{"business_name":"Bodega Test","owner_name":"Dueño","currency_code":"CUP","currency_symbol":"CUP "}"""
      ex.sendResponseHeaders(200, body.toByteArray().size.toLong())
      ex.responseBody.use { it.write(body.toByteArray()) }
    }
    server.createContext("/roles") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/permissions") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.start()

    try {
      val baseUrl = "http://127.0.0.1:${server.address.port}"
      val manager = NexoSyncManager(
        apiClient = NexoApiClient(),
        lanDiscovery = com.example.data.remote.LanServerDiscovery(),
        serverPreferences = serverPrefs,
        repository = app.container.repository,
      )
      manager.probeAndPair(baseUrl).getOrThrow()
      manager.login("owner", "12345678").getOrThrow()
      manager.stopPeriodicSync()

      val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
      val createRes = manager.createProduct(
        code = "P-5",
        name = "Producto Foto",
        description = "",
        category = "General",
        costPriceCents = 100L,
        salePriceCents = 200L,
        minStock = 1.0,
        initialQuantity = 10.0,
        imageBytes = fakePng,
      )
      assertTrue(createRes.isFailure)
      assertTrue(createRes.exceptionOrNull()?.message.orEmpty().contains("subir su foto", ignoreCase = true))

      val updateRes = manager.updateProduct(
        productId = 5L,
        name = "Producto Foto Edit",
        imageBytes = fakePng,
      )
      assertTrue(updateRes.isFailure)
      assertTrue(updateRes.exceptionOrNull()?.message.orEmpty().contains("subir la foto", ignoreCase = true))

      val qrRes = manager.savePaymentAccount(
        existingId = null,
        holderName = "Ana",
        bankName = "BANDEC",
        accountOrCardNumber = "9224123456789012",
        phoneNumber = "",
        currencyCode = "CUP",
        qrImagePath = null,
        qrBytes = fakePng,
        qrBase64 = null,
        supportsTransfer = true,
        supportsTransfermovil = true,
        keepExistingQrWhenNull = false,
      )
      assertTrue(qrRes.isFailure)
      assertTrue(qrRes.exceptionOrNull()?.message.orEmpty().contains("subir el QR", ignoreCase = true))
    } finally {
      serverPrefs.disconnectServer()
      server.stop(0)
    }
  }

  @Test
  fun `uploadProductImage, postSaleReturn, and postShrinkage handle fallback fields and routes`() = runBlocking {
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    var receivedFileUpload = false
    var receivedReturnPayload = ""
    var receivedShrinkageShiftFallback = false

    server.createContext("/products/12/image") { ex ->
      val bodyBytes = ex.requestBody.readBytes()
      val text = bodyBytes.toString(Charsets.UTF_8)
      if (text.contains("name=\"image\"")) {
        val err = """{"detail":"field image required? try file"}"""
        ex.sendResponseHeaders(422, err.toByteArray().size.toLong())
        ex.responseBody.use { it.write(err.toByteArray()) }
      } else if (text.contains("name=\"file\"")) {
        receivedFileUpload = true
        val ok = """{"image_url":"/media/products/12.png"}"""
        ex.sendResponseHeaders(200, ok.toByteArray().size.toLong())
        ex.responseBody.use { it.write(ok.toByteArray()) }
      } else {
        ex.sendResponseHeaders(400, 0)
      }
    }

    server.createContext("/sales/88/return") { ex ->
      val err = """{"detail":"Not Found"}"""
      ex.sendResponseHeaders(404, err.toByteArray().size.toLong())
      ex.responseBody.use { it.write(err.toByteArray()) }
    }
    server.createContext("/sales/88/returns") { ex ->
      receivedReturnPayload = ex.requestBody.bufferedReader().readText()
      val ok = """{"return_id":7,"refund_cents":500,"duplicate":false}"""
      ex.sendResponseHeaders(200, ok.toByteArray().size.toLong())
      ex.responseBody.use { it.write(ok.toByteArray()) }
    }

    server.createContext("/inventory/shrinkage") { ex ->
      val err = """{"detail":"Permiso requerido"}"""
      ex.sendResponseHeaders(403, err.toByteArray().size.toLong())
      ex.responseBody.use { it.write(err.toByteArray()) }
    }
    server.createContext("/closings/store-shifts/33/shrinkage") { ex ->
      receivedShrinkageShiftFallback = true
      val ok = """{"ok":true,"duplicate":false}"""
      ex.sendResponseHeaders(200, ok.toByteArray().size.toLong())
      ex.responseBody.use { it.write(ok.toByteArray()) }
    }
    server.start()

    try {
      val baseUrl = "http://127.0.0.1:${server.address.port}"
      val client = NexoApiClient()

      val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
      val imgRes = client.uploadProductImage(baseUrl, "tok", 12L, fakePng, null).getOrThrow()
      assertTrue(receivedFileUpload)
      assertEquals("/media/products/12.png", imgRes)

      val retRes = client.postSaleReturn(
        baseUrl = baseUrl,
        token = "tok",
        saleId = 88L,
        operationId = "ret-op-1",
        items = listOf(5L to 1.0),
        refundMethod = "Efectivo",
        reason = "Defectuoso",
        restock = true,
        saleItemIdsByProductId = mapOf(5L to 90L),
      )
      assertTrue(retRes.isSuccess)
      assertTrue(receivedReturnPayload.contains("ret-op-1"))
      assertTrue(receivedReturnPayload.contains("\"restock\":true"))
      assertTrue(receivedReturnPayload.contains("\"sale_item_id\":90"))

      val shrinkRes = client.postShrinkage(
        baseUrl = baseUrl,
        token = "tok",
        operationId = "shr-1",
        storeId = 1L,
        productId = 5L,
        quantity = 2.0,
        reason = "Rotura",
        shiftId = 33L,
      )
      assertTrue(shrinkRes.isSuccess)
      assertTrue(receivedShrinkageShiftFallback)
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun `parseSales normalizes Transferencia to Transfermovil and postSaleReturnWithRestock handles aliases`() = runBlocking {
    val parsed = ServerJsonParser.parseSales(
      """{"sales":[{"sale_id":701,"receipt_number":"V-0701","subtotal_cents":1000,"total_cents":1000,"payment_method":"Transferencia","store_id":2,"store_shift_id":14,"returned_cents":200,"items":[{"id":1,"product_id":5,"product_code":"C-5","product_name":"Café","quantity":2,"unit_price_cents":500,"line_total_cents":1000}]}]}"""
    )
    assertEquals(1, parsed.size)
    assertEquals(701L, parsed[0].id)
    assertEquals("Transfermóvil", parsed[0].paymentMethod)
    assertEquals(2L, parsed[0].storeId)
    assertEquals(200L, parsed[0].returnedCents)
    assertEquals("C-5", parsed[0].items[0].productCodeSnapshot)

    val attemptedRefundMethods = mutableListOf<String>()
    var capturedStoreId = 0L
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/sales/701/return") { ex ->
      val bodyText = ex.requestBody.bufferedReader().readText()
      val req = org.json.JSONObject(bodyText)
      val rm = req.optString("refund_method")
      attemptedRefundMethods.add(rm)
      capturedStoreId = req.optLong("store_id")
      if (rm == "TRANSFERMOVIL") {
        val ok = """{"return_id":15,"refund_cents":500,"duplicate":false}"""
        ex.sendResponseHeaders(200, ok.toByteArray().size.toLong())
        ex.responseBody.use { it.write(ok.toByteArray()) }
      } else {
        val err = """{"detail":"Invalid refund_method"}"""
        ex.sendResponseHeaders(400, err.toByteArray().size.toLong())
        ex.responseBody.use { it.write(err.toByteArray()) }
      }
    }
    server.start()
    try {
      val baseUrl = "http://127.0.0.1:${server.address.port}"
      val res = NexoApiClient().postSaleReturnWithRestock(
        baseUrl = baseUrl,
        token = "tok",
        saleId = 701L,
        operationId = "ret-alias-1",
        itemsWithRestock = listOf(Triple(5L, 1.0, false)),
        refundMethod = "Transfermóvil",
        reason = "Daño",
        storeId = 2L,
        saleItemIdsByProductId = mapOf(5L to 1L),
      )
      assertTrue(res.isSuccess)
      assertEquals(listOf("Transfermóvil", "TRANSFERMOVIL"), attemptedRefundMethods)
      assertEquals(2L, capturedStoreId)
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun `seller preserves payment accounts across sync and offline sale flushes onNetworkAvailable`() = runBlocking {
    val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<NexoApplication>()
    val serverPrefs = app.container.serverPreferences
    serverPrefs.disconnectServer()

    var postedOfflineSale = false
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/connect") { ex ->
      val b = """{"service":"Nexo","api_version":"0.2.0","login_endpoint":"/auth/login","requires_individual_login":true,"needs_setup":false}"""
      ex.sendResponseHeaders(200, b.toByteArray().size.toLong()); ex.responseBody.use { it.write(b.toByteArray()) }
    }
    server.createContext("/auth/login") { ex ->
      val b = """{"access_token":"seller-tok","expires_at":9999999999,"user":{"id":4,"username":"ana","display_name":"Ana"}}"""
      ex.sendResponseHeaders(200, b.toByteArray().size.toLong()); ex.responseBody.use { it.write(b.toByteArray()) }
    }
    server.createContext("/auth/me") { ex ->
      val b = """{"id":4,"username":"ana","display_name":"Ana","active":1,"role":"SELLER","permissions":["sales.create","catalog.read"]}"""
      ex.sendResponseHeaders(200, b.toByteArray().size.toLong()); ex.responseBody.use { it.write(b.toByteArray()) }
    }
    server.createContext("/business") { ex ->
      val err = """{"detail":"Solo dueño"}"""
      ex.sendResponseHeaders(403, err.toByteArray().size.toLong()); ex.responseBody.use { it.write(err.toByteArray()) }
    }
    var returnEmptyPaymentAccounts = false
    server.createContext("/payment-accounts") { ex ->
      val b = if (returnEmptyPaymentAccounts) {
        "[]"
      } else {
        """[{"id":88,"holder_name":"Dueño","bank_name":"BPA","account_or_card_number":"9200123456789012","currency_code":"CUP","supports_transfer":true,"supports_transfermovil":true,"qr_url":"/media/qr_88.png","is_active":true}]"""
      }
      ex.sendResponseHeaders(200, b.toByteArray().size.toLong()); ex.responseBody.use { it.write(b.toByteArray()) }
    }
    server.createContext("/sync/pull") { ex ->
      val b = """{"server_time":5000,"products":[{"id":5,"code":"P-5","name":"Café","costPriceCents":100,"salePriceCents":200,"minStock":1,"isActive":1,"updatedAt":5000}],"payment_accounts":[]}"""
      ex.sendResponseHeaders(200, b.toByteArray().size.toLong()); ex.responseBody.use { it.write(b.toByteArray()) }
    }
    server.createContext("/stores") { ex ->
      val b = """[{"id":1,"name":"Tienda 1","code":"T1","location":"","is_active":true,"open_shift_status":"OPEN"}]"""
      ex.sendResponseHeaders(200, b.toByteArray().size.toLong()); ex.responseBody.use { it.write(b.toByteArray()) }
    }
    server.createContext("/products") { ex ->
      val b = """[{"id":5,"code":"P-5","name":"Café","costPriceCents":100,"salePriceCents":200,"stock":10,"minStock":1,"isActive":1,"updatedAt":5000}]"""
      ex.sendResponseHeaders(200, b.toByteArray().size.toLong()); ex.responseBody.use { it.write(b.toByteArray()) }
    }
    server.createContext("/inventory/stores/1") { ex ->
      val b = """[{"product_id":5,"quantity":10.0}]"""
      ex.sendResponseHeaders(200, b.toByteArray().size.toLong()); ex.responseBody.use { it.write(b.toByteArray()) }
    }
    server.createContext("/inventory/mine") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/inventory/assignments") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/sales") { ex ->
      if (ex.requestMethod == "POST") {
        postedOfflineSale = true
        val b = """{"sale_id":702,"receipt_number":"V-0702","subtotal_cents":200,"discount_cents":0,"total_cents":200,"change_cents":0,"currency_code":"CUP","duplicate":false}"""
        ex.sendResponseHeaders(200, b.toByteArray().size.toLong()); ex.responseBody.use { it.write(b.toByteArray()) }
      } else {
        ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
      }
    }
    server.createContext("/expenses") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/shifts/current") { ex ->
      ex.sendResponseHeaders(404, 2); ex.responseBody.use { it.write("{}".toByteArray()) }
    }
    server.createContext("/categories") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/users") { ex ->
      ex.sendResponseHeaders(403, 2); ex.responseBody.use { it.write("{}".toByteArray()) }
    }
    server.createContext("/cash/registers") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.createContext("/inventory/alerts/low-stock") { ex ->
      ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("[]".toByteArray()) }
    }
    server.start()

    try {
      val baseUrl = "http://127.0.0.1:${server.address.port}"
      val manager = NexoSyncManager(
        apiClient = NexoApiClient(),
        lanDiscovery = com.example.data.remote.LanServerDiscovery(),
        serverPreferences = serverPrefs,
        repository = app.container.repository,
      )
      manager.probeAndPair(baseUrl).getOrThrow()
      manager.login("ana", "12345678").getOrThrow()
      manager.stopPeriodicSync()

      val afterLoginAccounts = app.container.repository.paymentAccountsFlow.first()
      assertEquals(1, afterLoginAccounts.size)
      assertEquals("9012", afterLoginAccounts[0].lastFourDigits)

      // Subsequent pull returning 403 on /business and empty payment_accounts must keep owner's card for Seller
      returnEmptyPaymentAccounts = true
      manager.pullAll().getOrThrow()
      val afterPullAccounts = app.container.repository.paymentAccountsFlow.first()
      assertEquals(1, afterPullAccounts.size)
      assertEquals("BPA", afterPullAccounts[0].bankName)

      // Enqueue an offline sale directly and trigger onNetworkAvailable
      serverPrefs.enqueuePendingOperation(
        com.example.data.remote.PendingSyncOperation(
          operationId = "offline-sale-test-1",
          operationType = "SALE",
          payloadJson = """{"client_operation_id":"offline-sale-test-1","store_id":1,"items":[{"product_id":5,"quantity":1}],"payment_method":"Efectivo","amount_paid_cents":200}""",
          createdAt = System.currentTimeMillis(),
        )
      )
      assertEquals(1, manager.pendingOpsFlow.first().size)
      manager.onNetworkAvailable()
      assertTrue("Expected offline sale to be flushed on reconnect", postedOfflineSale)
      assertEquals(0, manager.pendingOpsFlow.first().size)
    } finally {
      serverPrefs.disconnectServer()
      server.stop(0)
    }
  }

  @Test
  fun `uploadProductImage falls back to image_base64 on 400 and getSaleById parses nested product items`() = runBlocking {
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    var sawJsonBase64 = false
    var hitItemsEndpoint = false

    server.createContext("/products/21/image") { ex ->
      val contentType = ex.requestHeaders.getFirst("Content-Type").orEmpty()
      val bodyText = ex.requestBody.bufferedReader().readText()
      if (contentType.contains("multipart/form-data", ignoreCase = true)) {
        val err = """{"detail":"Expected JSON payload"}"""
        ex.sendResponseHeaders(400, err.toByteArray().size.toLong())
        ex.responseBody.use { it.write(err.toByteArray()) }
      } else if (contentType.contains("application/json", ignoreCase = true) && bodyText.contains("image_base64")) {
        sawJsonBase64 = true
        val ok = """{"image_url":"/media/products/21_b64.jpg"}"""
        ex.sendResponseHeaders(200, ok.toByteArray().size.toLong())
        ex.responseBody.use { it.write(ok.toByteArray()) }
      } else {
        ex.sendResponseHeaders(404, 0)
      }
    }

    server.createContext("/sales/909/items") { ex ->
      hitItemsEndpoint = true
      val itemsJson = """[{"id":11,"product":{"id":33,"code":"MART-01","name":"Martillo"},"quantity":3,"unit_price":15.50,"total":46.50,"returned_quantity":1}]"""
      ex.sendResponseHeaders(200, itemsJson.toByteArray().size.toLong())
      ex.responseBody.use { it.write(itemsJson.toByteArray()) }
    }
    server.createContext("/sales/909") { ex ->
      val saleJson = """{"id":909,"receipt_number":"V-0909","total_cents":4650,"payment_method":"Efectivo","returned_cents":1550}"""
      ex.sendResponseHeaders(200, saleJson.toByteArray().size.toLong())
      ex.responseBody.use { it.write(saleJson.toByteArray()) }
    }
    server.start()

    try {
      val baseUrl = "http://127.0.0.1:${server.address.port}"
      val client = NexoApiClient()
      val fakeJpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
      val uploaded = client.uploadProductImage(baseUrl, "tok", 21L, fakeJpg, null).getOrThrow()
      assertTrue(sawJsonBase64)
      assertEquals("/media/products/21_b64.jpg", uploaded)

      val saleDetail = client.getSaleById(baseUrl, "tok", 909L).getOrThrow()
      assertNotNull(saleDetail)
      assertTrue(hitItemsEndpoint)
      assertEquals(1, saleDetail!!.items.size)
      assertEquals(33L, saleDetail.items[0].productId)
      assertEquals("MART-01", saleDetail.items[0].productCodeSnapshot)
      assertEquals("Martillo", saleDetail.items[0].productNameSnapshot)
      assertEquals(1550L, saleDetail.items[0].unitPriceCents)
      assertEquals(4650L, saleDetail.items[0].lineTotalCents)
      assertEquals(1.0, saleDetail.items[0].returnedQuantity, 0.001)
    } finally {
      server.stop(0)
    }
  }
}

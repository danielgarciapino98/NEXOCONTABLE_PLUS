package com.example

import com.example.core.ServerUiLabels
import com.example.data.remote.ApiHttpException
import com.example.data.remote.NexoApiClient
import com.example.data.remote.NexoSyncManager
import com.example.data.remote.ServerJsonParser
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    assertEquals("Administrador", ServerUiLabels.roleSpanishName("ADMIN"))
    assertEquals("Almacenero", ServerUiLabels.roleSpanishName("WAREHOUSE"))
    assertEquals("Vendedor", ServerUiLabels.roleSpanishName("SELLER"))
    assertEquals("Cajero", ServerUiLabels.roleSpanishName("CASHIER"))

    assertEquals("Consultar catálogo de productos", ServerUiLabels.permissionSpanishTitle("catalog.read"))
    assertEquals("Registrar ventas", ServerUiLabels.permissionSpanishTitle("sales.create"))
    assertEquals("Cerrar turno propio", ServerUiLabels.permissionSpanishTitle("shifts.close.self"))

    assertEquals("Aplicada", ServerUiLabels.assignmentStatusSpanish("POSTED"))
    assertEquals("Pendiente", ServerUiLabels.assignmentStatusSpanish("PENDING"))
    assertEquals("Cancelada", ServerUiLabels.assignmentStatusSpanish("CANCELLED"))

    assertEquals(12_000L, NexoSyncManager.AUTO_SYNC_INTERVAL_MS)
  }
}

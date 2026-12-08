package com.example.core

object ServerUiLabels {
  private val roleNames = mapOf(
    "OWNER" to "Dueño",
    "ADMIN" to "Dueño",
    "WAREHOUSE" to "Almacenero",
    "SELLER" to "Vendedor",
    "ACCOUNTANT" to "Contador",
    "CASHIER" to "Vendedor",
  )

  private val permissionTitles = mapOf(
    "users.manage" to "Administrar usuarios y dispositivos",
    "roles.manage" to "Administrar roles y permisos",
    "catalog.read" to "Consultar catálogo de productos",
    "catalog.write" to "Crear y modificar productos",
    "warehouse.read" to "Consultar almacén general",
    "warehouse.write" to "Registrar entradas de almacén",
    "inventory.assign" to "Transferir mercancía a tiendas",
    "sales.create" to "Registrar ventas",
    "expenses.create" to "Registrar gastos",
    "expenses.approve" to "Autorizar gastos",
    "cash.operate" to "Operar caja de tienda",
    "cash.close" to "Cierre global de ciclo",
    "shifts.close.self" to "Cerrar turno de tienda",
    "reports.read.own" to "Ver reportes de mi tienda",
    "reports.read.all" to "Ver reportes globales y utilidades",
    "sync.use" to "Sincronizar con el servidor",
    "business.admin" to "Administración total del negocio",
  )

  fun normalizeRoleCode(raw: String?): String {
    return when (raw?.trim()?.uppercase().orEmpty()) {
      "OWNER", "ADMIN" -> "OWNER"
      "WAREHOUSE" -> "WAREHOUSE"
      "ACCOUNTANT" -> "ACCOUNTANT"
      "SELLER", "CASHIER", "" -> "SELLER"
      else -> raw!!.trim().uppercase()
    }
  }

  fun roleSpanishName(code: String, fallbackName: String? = null): String {
    val cleanCode = normalizeRoleCode(code)
    roleNames[cleanCode]?.let { return it }
    val cleanFallback = fallbackName?.trim().orEmpty()
    if (cleanFallback.isNotEmpty() && !cleanFallback.equals(cleanCode, ignoreCase = true)) {
      return cleanFallback
    }
    return "Vendedor"
  }

  fun shiftStatusSpanish(status: String): String {
    return when (status.trim().uppercase()) {
      "OPEN" -> "Abierto"
      "CLOSING_GRACE", "CLOSING" -> "Cerrando (5 min)"
      "WAITING_COUNT" -> "En espera de conteo"
      "COUNTED", "CLOSED" -> "Contabilizado"
      "SKIPPED" -> "Omitida (sin turno)"
      else -> status
    }
  }

  fun permissionSpanishTitle(code: String, description: String = ""): String {
    val cleanCode = code.trim().lowercase()
    permissionTitles[cleanCode]?.let { return it }
    val cleanDesc = description.trim()
    if (cleanDesc.isNotEmpty()) return cleanDesc
    return "Permiso personalizado"
  }

  fun assignmentStatusSpanish(status: String): String {
    return when (status.trim().uppercase()) {
      "POSTED", "COMPLETED", "APPLIED" -> "Aplicada"
      "PENDING" -> "Pendiente"
      "CANCELLED", "CANCELED" -> "Cancelada"
      else -> status
    }
  }
}

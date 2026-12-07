package com.example.core

object ServerUiLabels {
  private val roleNames = mapOf(
    "OWNER" to "Dueño",
    "ADMIN" to "Administrador",
    "WAREHOUSE" to "Almacenero",
    "SELLER" to "Vendedor",
    "CASHIER" to "Cajero",
  )

  private val permissionTitles = mapOf(
    "users.manage" to "Administrar usuarios y dispositivos",
    "roles.manage" to "Administrar roles y permisos",
    "catalog.read" to "Consultar catálogo de productos",
    "catalog.write" to "Crear y modificar productos",
    "warehouse.read" to "Consultar almacén general",
    "warehouse.write" to "Registrar entradas de almacén",
    "inventory.assign" to "Asignar mercancía a vendedores",
    "sales.create" to "Registrar ventas",
    "expenses.create" to "Registrar gastos",
    "expenses.approve" to "Autorizar gastos",
    "cash.operate" to "Operar caja registradora",
    "cash.close" to "Cierre global de cajas",
    "shifts.close.self" to "Cerrar turno propio",
    "reports.read.own" to "Ver reportes de mis ventas",
    "reports.read.all" to "Ver reportes globales y utilidades",
    "sync.use" to "Sincronizar con el servidor",
    "business.admin" to "Administración total del negocio",
  )

  fun roleSpanishName(code: String, fallbackName: String? = null): String {
    val cleanCode = code.trim().uppercase()
    roleNames[cleanCode]?.let { return it }
    val cleanFallback = fallbackName?.trim().orEmpty()
    if (cleanFallback.isNotEmpty() && !cleanFallback.equals(cleanCode, ignoreCase = true)) {
      return cleanFallback
    }
    return "Operador"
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

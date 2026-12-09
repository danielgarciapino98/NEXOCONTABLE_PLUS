# Contrato API v0.2 — Nexo Contable Pro Server

Base URL en LAN: `http://IP_DE_LA_PC:8765`

Formato: JSON UTF-8. Dinero siempre en centavos enteros. Cantidades de inventario son `number` y pueden ser fraccionarias. Timestamps se guardan en milisegundos Unix.

## Estado del servidor

`GET /health` es público y no requiere token. Responde `200` con:

```json
{"status":"ok","service":"nexo-contable-pro-server","database":"ok","timestamp":1796734374138,"products":0,"needs_setup":true,"business_name":"Mi negocio"}
```

`needs_setup` es `true` mientras el servidor no tenga un dueño/administrador activo que ya haya cambiado la contraseña inicial. `business_name` contiene el nombre configurado (o `null` si la base no está disponible).

Si la base de datos no se puede abrir o preparar, el servidor **sigue levantado** para permitir diagnosticar y responder `200` con `status:"error"`, `database:"error"` y el motivo en `error`.

`GET /connect` es público y devuelve información para emparejar la app:

```json
{"service":"Nexo Contable Pro Server","api_version":"0.2.0","login_endpoint":"/auth/login","docs":"/docs","requires_individual_login":true,"needs_setup":true,"business_name":"Mi negocio"}
```

## Descubrimiento automático por UDP

La app puede encontrar el servidor sin escanear la red. Envía un único datagrama al puerto **UDP 8788** con el texto:

```text
NEXO_PRO_DISCOVER_V1
```

El servidor responde:

```json
{"app":"NEXO_PRO_SERVER","v":1,"host":"192.168.0.102","port":8765,"service":"Nexo Contable Pro Server"}
```

Si el puerto UDP está ocupado, el servidor HTTP sigue arrancando.

## Autenticación y primer acceso estricto

`POST /auth/login`

```json
{"username":"admin","password":"12345678","device_name":"Samsung A54"}
```

Respuesta: `access_token`, `token_type=bearer`, `expires_at`, `must_change_password` y usuario completo.

Contrato estricto del primer acceso:

1. `POST /auth/login` con `admin/12345678` devuelve `must_change_password: true`.
2. Mientras siga pendiente, **solo** funcionan `GET /auth/me` y `POST /auth/change-password`; el resto responde `403`.
3. `POST /auth/change-password` limpia la marca, actualiza la contraseña e invalida todas las sesiones del usuario.
4. La app debe volver a `POST /auth/login` con la contraseña nueva.

`GET /auth/me` devuelve el usuario con `id`, `username`, `display_name`, `role`, `role_code`, `active`, `must_change_password`, `avatar_path`, `avatar_url`, `assigned_store_ids` y `is_bootstrap`.

`POST /auth/change-password`:

```json
{"current_password":"12345678","new_password":"MiClaveSegura"}
```

Respuesta: `{"ok":true,"re_login_required":true}`.

## Roles fijos (4)

La autorización se hace por **código de rol** (`OWNER`, `WAREHOUSE`, `SELLER`, `ACCOUNTANT`). No se usan los permisos clásicos de v0.1.

| Rol | Alcance |
| --- | --- |
| `OWNER` | Acceso total: dueño, catálogo, almacén, turnos, cierres, ventas, gastos, usuarios, tiendas, cuadre consolidado. |
| `WAREHOUSE` | Catálogo y almacén: ver inventario general/tienda, crear/editar productos y categorías, entradas al Almacén General, transferencias, mermas generales. Sin ventas, turnos, cajas, gastos, balances ni reportes económicos (403). |
| `SELLER` | Solo sus tiendas asignadas: abrir turno (con turno global abierto), vender, gastos por tienda, devoluciones, cerrar turno (→ `WAITING_COUNT`). |
| `ACCOUNTANT` | Solo opera turnos `WAITING_COUNT`: audit-preview, finalize-count, y al cerrar el ciclo el cuadre consolidado queda disponible para `OWNER`. |

Endpoints de autorización por rol:

- `require_owner` (Dueño): ciclos, cierres globales, gestión de usuarios/tiendas/negocio, resumen consolidado.
- `require_roles('SELLER')`: turnos, ventas, devoluciones, gastos, `/shifts/current`.
- `require_roles('WAREHOUSE')`: catálogo, inventario, entradas, transferencias, mermas.
- `require_roles('ACCOUNTANT')`: conteos y audit-preview (también permite `OWNER`).

## Usuarios y avatares

- `GET /users` (`OWNER`): lista activa de usuarios. Query opcional `?include_inactive=true` incluye inactivos.
- `POST /users` (`OWNER`) crea usuario; si el rol es `OWNER` se retira automáticamente el bootstrap `admin` (fantasma) para que no salga en la lista.
- `PATCH /users/{user_id}` (`OWNER`): edita `display_name`, `username`, `role_code`, `is_active` y `assigned_store_ids`.
- `DELETE /users/{id}` (`OWNER`): borra el usuario si no tiene historial; si hay, lo desactiva/archiva y lo oculta de la lista activa.
- `PUT /users/{user_id}/credentials` (`OWNER`): rota la contraseña y revoca sesiones.
- `PATCH /users/{user_id}/role` (`OWNER`): fija el rol (`OWNER`, `WAREHOUSE`, `SELLER`, `ACCOUNTANT`).
- `POST /users/{user_id}/avatar` (`auth`): el usuario actual o el `OWNER` actualiza su foto (JPG/PNG/base64). Guarda en `/media/avatars/...` y devuelve `avatar_url`.

Payload de creación:

```json
{
  "username":"vendedor1",
  "display_name":"Vendedor Uno",
  "password":"Vendedor-123",
  "role_code":"SELLER",
  "assigned_store_ids":[1],
  "avatar_base64":"..."
}
```

## Tiendas (unificación Tienda = Caja = Stock)

- `GET /stores` (`OWNER`, `SELLER`): lista; el vendedor solo ve sus tiendas asignadas.
- `POST /stores` (`OWNER`): crea tienda.
- `PATCH /stores/{id}` (`OWNER`): `name`, `code`, `location`, `is_active`, `settings`.
- `DELETE /stores/{id}` (`OWNER`): no permite borrar con turno abierto ni con stock.
- `POST /stores/{id}/users/{user_id}` y `DELETE /stores/{id}/users/{user_id}` (`OWNER`): relación N:M `user_stores`.
- Compatibilidad: `GET/POST /cash/registers` y `POST /cash/registers/{register_id}/users/{user_id}` se mapean a `stores`.

Payload tienda:

```json
{"name":"Soda El Centro","code":"SODA1","location":"Calle 8","settings":{"turno_global":true}}
```

## Categorías y productos

- `GET /categories` (`auth`): lista real persistente (sin duplicados case-insensitive).
- `POST /categories` (`WAREHOUSE`): crea categoría.
- `DELETE /categories/{id}` (`WAREHOUSE`): elimina la categoría.
- `GET /products` (`auth`): catálogo con `id, code, name, description, category, costPriceCents, salePriceCents, stock, minStock, isActive, updatedAt`.
- `POST /products` (`WAREHOUSE`): crea producto persistiendo categoría y entrando a `initial_quantity` al Almacén General.
- `PATCH /products/{product_id}` (`WAREHOUSE`): edita campos; `category` se persiste.

## Inventario

- `POST /inventory/warehouse/receipts` (`WAREHOUSE`): siempre al **Almacén General**.
- `POST /inventory/transfers` (`WAREHOUSE`): `from_store_id` (null = Almacén General) → `to_store_id`.
- `POST /inventory/shrinkage` (`WAREHOUSE`): merma; solo el Almacén General para el rol `WAREHOUSE`.
- `GET /inventory/warehouse` (`WAREHOUSE`, `ACCOUNTANT`), `GET /inventory/store/{store_id}`, `GET /inventory/mine`, `GET /inventory/low-stock`.

## Ventas, devoluciones y gastos

`POST /sales`:

```json
{
  "client_operation_id":"UUID-unico",
  "store_id":1,
  "customer_name":"Cliente",
  "items":[{"product_id":15,"quantity":2}],
  "payment_method":"Efectivo",
  "amount_paid_cents":120000,
  "discount_cents":0,
  "notes":""
}
```

El vendedor solo puede vender en su tienda asignada; el `attended_by` registra el usuario que cobró. Cada venta guarda `seller_user_id`, `store_id` y `store_shift_id`.

`POST /sales/{sale_id}/return`:

```json
{"operation_id":"UUID-retorno","items":[{"product_id":15,"quantity":1}],"refund_method":"Efectivo","reason":"Cliente devolvió"}
```

Devuelve stock a la tienda donde se vendió.

`POST /expenses`:

```json
{
  "client_operation_id":"UUID-unico",
  "scope":"STORE",
  "store_id":1,
  "category":"Transporte",
  "concept":"Traslado",
  "amount_cents":5000,
  "payment_method":"Efectivo",
  "notes":""
}
```

- `scope:"STORE"` requiere `store_id` (el vendedor opera su tienda) y el turno abierto de esa tienda.
- `scope:"GENERAL"` es exclusivo de `OWNER` y no lleva tienda.

## Ciclos globales, turnos y cierres

- `POST /cycles/open` (`OWNER`): abre ciclo global.
- `GET /cycles/current` (`auth`): ciclo activo y turnos.
- `POST /cycles/{cycle_id}/close` (`OWNER`): inicia cierre global con gracia de 5 minutos.

Cierre global (`POST /cycles/{cycle_id}/close`) responde:

```json
{
  "cycle_id":1,
  "status":"CLOSING",
  "grace_ends_at":1796734400000,
  "already_closing":false
}
```

Los turnos abiertos pasan a `CLOSING_GRACE` con `grace_ends_at = now + 5min`. La tarea en segundo plano (y el propio `GET /shifts/current` / `GET /cycles/current`) autocierra los turnos vencidos a `WAITING_COUNT`.

- `POST /shifts/open` (`SELLER`, `OWNER`): `store_id` (o `register_id` legacy), `opening_cash_cents` (puede ser `0`). Si ya hay turno abierto para la tienda en el ciclo, el vendedor reutiliza el turno (relevo) con `reused:true`.
- `GET /shifts/current` (`SELLER`, `OWNER`).
- `POST /shifts/{shift_id}/close` (`SELLER`, `OWNER`): cierra el turno → `WAITING_COUNT` (el conteo lo hace el Contador).

- `GET /closings/pending` (`ACCOUNTANT`): turnos `WAITING_COUNT` del ciclo actual.
- `GET /closings/store-shifts/{shift_id}/audit-preview` (`ACCOUNTANT`): referencia esperada (`cash_expected_cents`, `transfer_expected_cents`, ventas, gastos, inventario teórico).
- `POST /closings/store-shifts/{shift_id}/finalize-count` (`ACCOUNTANT`): guarda conteo, calcula diferencias y convierte la existencia física contada en stock real de la tienda. Marca el turno `COUNTED`.
- `GET /closings/global/{cycle_id}/summary` (`OWNER`): cuadre consolidado del ciclo.

Cuando todas las tiendas que abrieron turno quedan `COUNTED`, el ciclo pasa a `CLOSED` y se genera el resumen consolidado (ventas totales, efectivo, transferencias, gastos por tienda/general, diferencias de caja/inventario y ganancia).

## Sincronización

- `POST /sync/push` (`auth`).
- `GET /sync/pull?since=<timestamp_ms>` (`auth`): devuelve `server_time`, `products`, `categories`, `stores`, `store_inventory`, `seller_inventory`, `assignments`, `current_cycle` y `shiftStatus`.

## Exportación e importación de base de datos

`GET /db/export`, `POST /db/import`, `POST /db/reset` (solo desde `127.0.0.1`/`::1`).

## Códigos de error

- `401`: token ausente, inválido o expirado.
- `403`: rol sin permiso, falta cambiar la contraseña inicial, o endpoint de BD llamado desde otro equipo.
- `404`: entidad no encontrada.
- `409`: stock/saldo insuficiente, turno duplicado o conflicto idempotente.
- `422`: datos no válidos o archivo de base de datos inválido.

La definición OpenAPI completa está disponible en `/openapi.json` y en `/docs`.

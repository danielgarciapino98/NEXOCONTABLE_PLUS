# Servidor Windows · Nexo Contable Pro

## Arrancar
1. Instala Python 3.11 o superior (marca "Add to PATH").
2. Ejecuta `abrir_firewall.bat` como administrador (una vez). La red de Windows debe ser "Privada".
3. Doble clic en `iniciar_servidor.bat`. La primera vez necesita Internet para instalar librerías.
4. Se abre el panel `http://127.0.0.1:8787/`: crea el negocio o importa un respaldo de la versión clásica.

`crear_exe.bat` genera `dist\NexoServidor.exe`, que no necesita Python.
Datos: `%LOCALAPPDATA%\NexoContablePro` (base `nexo_pro.db` e imágenes en `media`).

## Estructura
`nexo_server/`: `db` (esquema), `services` (reglas), `security`, `licensing`, `backup` (importar/exportar),
`media`, `api` (HTTP y WebSocket), `events`, `network` (UDP/mDNS), `panel`.

## API (JSON; `Authorization: Bearer <token>`; dinero en centavos)
| Método y ruta | Rol |
|---|---|
| GET `/api/health` · POST `/api/auth/login` | público |
| POST `/api/auth/logout` · GET `/api/auth/me`, `/api/license`, `/api/shift`, `/api/media/{nombre}` | todos |
| GET `/api/products?since=&afterId=&limit=` | todos (el vendedor no ve costos) |
| POST/PUT `/api/products`, POST `/api/products/{id}/image` | OWNER |
| GET/POST `/api/users`, PUT `/api/users/{id}`, POST `/api/license`, GET `/api/export` | OWNER |
| GET `/api/payment-accounts` · POST/DELETE y `/{id}/qr` | OWNER, SELLER · OWNER |
| POST `/api/shift/open`, `/api/shift/close` | OWNER |
| POST `/api/shift/boxes/open`, `/api/shift/boxes/{id}/close` | OWNER, SELLER |
| GET/POST `/api/sales`, POST `/api/sales/{id}/returns`, POST `/api/expenses` | OWNER, SELLER |
| POST `/api/inventory/movements` (ENTRY, EXIT, LOSS, DAMAGED, ADJUSTMENT), `/api/purchases` | OWNER, WAREHOUSE |
| WS `/ws`: primer mensaje `{"token": "..."}` | todos |

Turnos, ventas, devoluciones, gastos, compras y movimientos exigen `clientOperationId` (UUID).
Repetir la misma petición devuelve la misma respuesta; reutilizar el id con otros datos da 409.

Eventos: `hello`, `products.changed`, `stock.changed`, `shift.changed`, `accounts.changed`, `resync`, `ping`.
Al recibirlos, el móvil vuelve a pedir los datos (`/api/products?since=<revisión>`).

Descubrimiento: enviar `NEXO_PRO_DISCOVER_V1` por UDP broadcast al puerto 8788, o mDNS `_nexopro._tcp`.
QR: `{"app":"NEXO_PRO_SERVER","v":1,"host":"...","port":8787,"serverId":"..."}`.

## Reglas
- Un turno global; cada vendedor (y el dueño si vende) abre su sub-caja. El turno no cierra con sub-cajas abiertas.
- Compras en efectivo o transferencia salen del fondo central del turno; lo que falte se anota como Capital+.
- Nunca se permite stock negativo.
- Licencia: 7 días de evaluación; luego token `NEXO1` emitido con `tools/license-admin` usando el **ID del servidor**
  como ID de dispositivo. No se aceptan licencias comodín. Vencida: solo lectura y exportación.

## Límites de esta versión
- Conexión HTTP sin cifrar: usar solo en una red Wi-Fi propia y con contraseña, nunca expuesta a Internet.
- Auditorías y denominaciones importadas se conservan, pero aún no hay API para ellas.
- No hay restauración automática del ZIP de `/api/export` (se copia a mano con el servidor cerrado).

## Pruebas
`pip install -r requirements-dev.txt` y `python -m pytest tests`

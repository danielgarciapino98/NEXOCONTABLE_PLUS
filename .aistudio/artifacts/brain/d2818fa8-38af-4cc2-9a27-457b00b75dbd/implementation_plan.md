# Mejoras de Impresión, Cierre, Apertura de Turno e Inventario

Este plan alinea la impresión térmica (tildes y ñ), las reglas de valoración en cierres y la apertura de turno en cero, e incorpora el corte rápido configurable en Ventas junto con la exportación/impresión del inventario disponible.

## User Review & Critical Decisions

> [!IMPORTANT] Todas las preferencias clave quedaron confirmadas; la opción de codificación de impresora incluye nuestra recomendación automática con respaldo seguro.

- **Codificación de impresora Bluetooth (Recomendado)**: Enviar por defecto la tabla de caracteres **PC858 (Europa / Español)** con comandos ESC/POS (`ESC t 19`) más traducción segura para acentos no soportados por la página de códigos, y ofrecer selector en **Ajustes → Impresora** (`PC858 Automático`, `Windows-1252` o `ASCII sin tildes / ñ -> n`) para compatibilidad total con cualquier impresora 58 mm u 80 mm.
- **Valoración de cierre de turno**: Cuando en **Configuración** esté activo **Precio de venta** (o **Costo de compra**), esa regla se aplicará de manera uniforme a **bajas**, **consumos (dueño/trabajador)** y **diferencias de conteo físico**, tanto en pantalla como en ticket térmico y PDF.
- **Apertura de turno en cero**: Al presionar **Abrir turno**, el campo de efectivo inicial iniciará siempre en **0** sin arrastrar el efectivo contado del turno anterior ni reemplazar silenciosamente el monto de apertura.
- **Corte rápido en Ventas (solo turno abierto)**: Botón para generar un ticket editable basado en **productos reales vendidos en el turno** escalados al porcentaje elegido (ej. **10%**, **25%**, **50%**, **100%** o porcentaje manual), con cantidades y totales editables antes de enviar a imprimir, sin modificar los registros contables reales.
- **Estado de Inventario disponible (PDF / Ticket)**: Exportar e imprimir únicamente productos activos con **stock mayor a 0**, ordenados alfabéticamente.

---

## 1. Overview & Core Concept

- **Qué resuelve**: Elimina caracteres perdidos en impresoras térmicas de bajo costo, unifica el criterio contable de pérdidas/ajustes al cierre según la configuración del negocio, evita confusiones al iniciar turno con saldos heredados y agrega dos reportes operativos inmediatos desde la caja y el almacén.
- **Quién lo usa**: Dueños y cajeros que operan turnos diarios con impresora Bluetooth de 58 mm u 80 mm y necesitan emitir resúmenes rápidos o inventarios disponibles en PDF y ticket.
- **Valor principal**: Impresiones limpias y legibles en español, cierres consistentes con la política del negocio y reportes portátiles con un toque.

---

## 2. User Experience & Visual Design

### Flujos Principales

1. **Codificación de impresora térmica (Ajustes → Impresora)**
   - Debajo del selector de ancho (`58 mm` / `80 mm`), se añade una fila compacta de chips de codificación: **PC858 (Recomendado)**, **Latin1 (1252)** y **ASCII seguro**.
   - El botón **Imprimir ticket de prueba** imprime una línea de verificación con tildes y eñes (`ÁÉÍÓÚ áéíóú ñÑ ¿¡`) para validar al instante la configuración de la impresora física.
2. **Apertura de turno en cero (Inicio)**
   - Al pulsar **Abrir turno**, el cuadro muestra `Efectivo inicial` en **0** para que el usuario escriba exactamente el fondo con el que abre ese turno (o deje `0`).
3. **Cierre de turno valorado según configuración (Cierre de turno, Ticket y PDF)**
   - Si el negocio usa **Precio de venta**, tanto las bajas/consumos (`Retiro dueño`, `Consumo trabajador`, `Merma`, `Deterioro`) como las diferencias del conteo físico muestran e impactan según el **precio de venta vigente**; si usa **Costo de compra**, continúan valorándose al costo promedio.
   - Tanto el ticket térmico como el PDF indican explícitamente el criterio aplicado (`al costo` o `a precio de venta`) junto a los totales.
4. **Corte rápido editable por porcentaje (Ventas)**
   - Visible en **Ventas** únicamente mientras hay un turno abierto.
   - Al abrir el diálogo **Imprimir corte de ventas**, muestra los productos reales vendidos en el turno actual, atajos de porcentaje (`10%`, `25%`, `50%`, `100%`) y campo editable de porcentaje.
   - Al aplicar el porcentaje (ej. `10%` de `100,000`), selecciona/escala cantidades de los productos reales vendidos para aproximar el valor al porcentaje solicitado y permite editar manualmente cada línea, el monto en efectivo/transferencia y las notas antes de pulsar **Imprimir ticket**.
5. **Estado de Inventario disponible (Inventario)**
   - En la pestaña **Productos** de **Inventario**, un botón **Imprimir / PDF** abre un modal con vista previa del catálogo filtrado estrictamente a `stock > 0`, resumen de artículos, unidades totales y valor total según el método de valoración configurado, con acciones de **Imprimir ticket (58/80 mm)**, **Guardar PDF**, **Compartir PDF** e **Imprimir PDF**.

---

## 3. Key Product Decisions & Trade-Offs

- **Aislamiento de lectura en el Corte por Porcentaje (Ventas)**
  - *Enfoque elegido*: Calcular y editar el corte por porcentaje exclusivamente en memoria al momento de previsualizar e imprimir.
  - *Por qué*: Garantiza integridad absoluta del historial real de ventas, cuadre de caja e inventario sin alterar ninguna cifra contable guardada.
- **Compatibilidad de páginas de código ESC/POS**
  - *Enfoque elegido*: Comando explícito `ESC t 19` (PC858) por defecto con tabla de conversión segura byte a byte + alternativa configurable en Ajustes (`WPC1252` o `ASCII`).
  - *Por qué*: Distintas impresoras Bluetooth económicas usan distintas ROM de fábrica; dar el valor correcto por defecto con cambio en un toque evita dañar impresoras que ya funcionan bien.
- **Persistencia histórica en cierres ya guardados**
  - *Enfoque elegido*: Almacenar el método de valoración y el valor calculado dentro del resumen del cierre al momento de cerrar el turno.
  - *Por qué*: Cambiar la configuración futura del negocio no altera retroactivamente los reportes de turnos ya cerrados.

---

## 4. Technical Architecture & Data Strategy

```
┌─────────────────────────── Configuración y Preferencias ───────────────────────────┐
│ BusinessConfig (inventoryValuationMethod)   SessionPreferences (printerEncoding)   │
└──────────────┬───────────────────────────────────────────────┬─────────────────────┘
               │                                               │
               ▼                                               ▼
┌────────────────────────────── Núcleo de Negocio e Impresión ───────────────────────┐
│ Repository                                  TicketPrinter & PdfGenerator           │
│ • openShift() -> respeta 0 exacto           • ESC t (PC858 / 1252 / ASCII)         │
│ • closeShift() -> valora bajas + conteo     • Ticket cierre + Inventario (stock>0) │
│   según COST_PRICE o SALE_PRICE             • Ticket corte % editable en memoria   │
└──────────────┬───────────────────────────────────────────────┬─────────────────────┘
               │                                               │
               ▼                                               ▼
┌─────────────────────────────── Pantallas Compose ──────────────────────────────────┐
│ Inicio: Apertura en 0   │ Ventas (turno abierto): Corte % │ Inventario: Stock > 0  │
│ Cierre: Impacto unif.   │ Ajustes: Selector codificación + prueba tildes/ñ         │
└────────────────────────────────────────────────────────────────────────────────────┘
```

- **Modelo y Estado**: No requiere migraciones nuevas de base de datos; aprovecha el campo existente `inventoryValuationMethod` en la configuración del negocio y una nueva preferencia simple para codificación de impresora en `SessionPreferences`.
- **Cálculo de corte porcentual**: Toma las líneas reales agregadas por producto de las ventas netas del turno activo, ordena y distribuye cantidades proporcionales para acercarse al monto objetivo (`ventas_reales * %`) y expone un estado editable previo a `TicketPrinter.printText(...)`.
- **Reporte de Inventario disponible**: Filtra productos activos con `stock > 0`, ordenados alfabéticamente, reutilizando la infraestructura de vista previa 58/80 mm en `TicketPrinter` y generación multipágina con logo en `PdfGenerator`.

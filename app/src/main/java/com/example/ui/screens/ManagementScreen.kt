package com.example.ui.screens

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.Formatters
import com.example.core.LegalContent
import com.example.core.TicketPrinter
import com.example.core.ServerUiLabels
import com.example.core.SUPPORTED_CURRENCIES
import com.example.core.SUPPORTED_DATE_FORMATS
import com.example.data.local.PrinterTextEncoding
import com.example.data.remote.ServerConnectionStatus
import com.example.data.remote.ServerRoleDto
import com.example.data.remote.ServerUserDto
import com.example.ui.NexoAppState
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalNexoColors

private enum class MgmtTabKind(val label: String, val tag: String) {
  REPORTS("Informes", "mgmt_tab_reports"),
  SETTINGS("Configuración", "mgmt_tab_settings"),
  USERS("Usuarios", "mgmt_tab_users"),
}

@Composable
fun ManagementScreen(
  state: NexoAppState,
  isBusy: Boolean,
  initialSubTab: Int,
  onOpenReports: () -> Unit,
  printerMac: String?,
  printerPaperWidthMm: Int = 58,
  printerEncoding: PrinterTextEncoding = PrinterTextEncoding.PC858,
  onSelectPrinter: (String?, () -> Unit) -> Unit,
  onSelectPrinterPaperWidthMm: (Int) -> Unit = {},
  onSelectPrinterEncoding: (PrinterTextEncoding) -> Unit = {},
  onPrintTestTicket: () -> Unit,
  systemNotificationsEnabled: Boolean = true,
  onToggleSystemNotifications: (Boolean, Context) -> Unit = { _, _ -> },
  onSaveSettings: (
    businessName: String,
    ownerName: String,
    currencyCode: String,
    currencySymbol: String,
    dateFormatPattern: String,
    reportHeaderInfo: String,
    reportFooterNote: String,
    inventoryValuationMethod: String,
  ) -> Unit,
  onChangePassword: (currentPwd: String, newPwd: String, onDone: () -> Unit) -> Unit,
  onCreateSeller: (displayName: String, username: String, password: String, onDone: () -> Unit) -> Unit = { _, _, _, cb -> cb() },
  onCreateServerUser: (displayName: String, username: String, password: String, roleCode: String, onDone: () -> Unit) -> Unit = { d, u, p, _, cb ->
    onCreateSeller(d, u, p, cb)
  },
  onUpdateServerUserRole: (userId: Long, roleCode: String, onDone: () -> Unit) -> Unit = { _, _, cb -> cb() },
  onUpdateRolePermissions: (roleId: Long, permissions: List<String>, onDone: () -> Unit) -> Unit = { _, _, cb -> cb() },
  onSyncNow: () -> Unit = {},
  onDisconnectServer: () -> Unit = {},
  onCheckAppUpdates: () -> Unit = {},
  onSetUserActive: (userId: Long, active: Boolean) -> Unit = { _, _ -> },
  onResetUserPassword: (userId: Long, newPassword: String, onDone: () -> Unit) -> Unit = { _, _, cb -> cb() },
  onLogout: () -> Unit,
) {
  val tabs = remember(state.isServerMode, state.canReadAllReports, state.canManageUsers, state.canManageRoles) {
    if (!state.isServerMode) {
      listOf(MgmtTabKind.REPORTS, MgmtTabKind.SETTINGS, MgmtTabKind.USERS)
    } else {
      buildList {
        if (state.canReadAllReports) add(MgmtTabKind.REPORTS)
        add(MgmtTabKind.SETTINGS)
        if (state.canManageUsers || state.canManageRoles) add(MgmtTabKind.USERS)
      }
    }
  }
  val defaultKind = when {
    initialSubTab == 3 && MgmtTabKind.USERS in tabs -> MgmtTabKind.USERS
    initialSubTab == 2 -> MgmtTabKind.SETTINGS
    initialSubTab == 0 && MgmtTabKind.REPORTS in tabs -> MgmtTabKind.REPORTS
    else -> MgmtTabKind.SETTINGS
  }
  var selectedTab by remember(tabs, initialSubTab) {
    mutableIntStateOf(tabs.indexOf(defaultKind).coerceAtLeast(0))
  }
  val safeSelected = selectedTab.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))

  Column(modifier = Modifier.fillMaxSize()) {
    ScrollableTabRow(
      selectedTabIndex = safeSelected,
      edgePadding = 8.dp,
    ) {
      tabs.forEachIndexed { idx, tab ->
        Tab(
          selected = safeSelected == idx,
          onClick = { selectedTab = idx },
          text = { Text(tab.label, maxLines = 1, softWrap = false) },
          modifier = Modifier.testTag(tab.tag),
        )
      }
    }

    when (tabs[safeSelected]) {
      MgmtTabKind.REPORTS -> ReportsOverviewTab(onOpenReports = onOpenReports)
      MgmtTabKind.SETTINGS -> SettingsTab(
        state = state,
        isBusy = isBusy,
        printerMac = printerMac,
        printerPaperWidthMm = printerPaperWidthMm,
        printerEncoding = printerEncoding,
        onSelectPrinter = onSelectPrinter,
        onSelectPrinterPaperWidthMm = onSelectPrinterPaperWidthMm,
        onSelectPrinterEncoding = onSelectPrinterEncoding,
        onPrintTestTicket = onPrintTestTicket,
        systemNotificationsEnabled = systemNotificationsEnabled,
        onToggleSystemNotifications = onToggleSystemNotifications,
        onSaveSettings = onSaveSettings,
        onChangePassword = onChangePassword,
        onSyncNow = onSyncNow,
        onDisconnectServer = onDisconnectServer,
        onCheckAppUpdates = onCheckAppUpdates,
        onLogout = onLogout,
      )
      MgmtTabKind.USERS -> UsersManagementTab(
        state = state,
        isBusy = isBusy,
        onCreateSeller = onCreateSeller,
        onCreateServerUser = onCreateServerUser,
        onUpdateServerUserRole = onUpdateServerUserRole,
        onUpdateRolePermissions = onUpdateRolePermissions,
        onSetUserActive = onSetUserActive,
        onResetUserPassword = onResetUserPassword,
      )
    }
  }
}

@Composable
private fun ReportsOverviewTab(
  onOpenReports: () -> Unit,
) {
  val nexo = LocalNexoColors.current

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Card(
        onClick = onOpenReports,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = nexo.navy),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(16.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.Outlined.Assessment, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
          Spacer(Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Informes y Exportación PDF",
              style = MaterialTheme.typography.titleMedium,
              color = Color.White,
            )
            Text(
              text = "8 informes completos con gráficos, fechas y exportación PDF.",
              style = MaterialTheme.typography.bodySmall,
              color = Color(0xFFCBD5E1),
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SettingsTab(
  state: NexoAppState,
  isBusy: Boolean,
  printerMac: String?,
  printerPaperWidthMm: Int,
  printerEncoding: PrinterTextEncoding,
  onSelectPrinter: (String?, () -> Unit) -> Unit,
  onSelectPrinterPaperWidthMm: (Int) -> Unit,
  onSelectPrinterEncoding: (PrinterTextEncoding) -> Unit,
  onPrintTestTicket: () -> Unit,
  systemNotificationsEnabled: Boolean,
  onToggleSystemNotifications: (Boolean, Context) -> Unit,
  onSaveSettings: (String, String, String, String, String, String, String, String) -> Unit,
  onChangePassword: (String, String, () -> Unit) -> Unit,
  onSyncNow: () -> Unit,
  onDisconnectServer: () -> Unit,
  onCheckAppUpdates: () -> Unit,
  onLogout: () -> Unit,
) {
  val nexo = LocalNexoColors.current
  val config = state.config ?: return
  val minPwdLen = if (state.isServerMode) 8 else 4
  val context = LocalContext.current
  var hasBtPermission by remember {
    mutableStateOf(
      Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    )
  }
  val btPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    hasBtPermission = granted
  }
  var hasNotifPermission by remember {
    mutableStateOf(com.example.core.NexoNotificationHelper.hasPermission(context))
  }
  val notifPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasNotifPermission = granted
    if (granted) {
      onToggleSystemNotifications(true, context)
    }
  }

  val bondedPrinters = remember(hasBtPermission) {
    if (!hasBtPermission) {
      emptyList()
    } else {
      runCatching {
        BluetoothAdapter.getDefaultAdapter()?.bondedDevices?.map { it.address to (it.name ?: it.address) } ?: emptyList()
      }.getOrDefault(emptyList())
    }
  }

  var businessName by remember(config.businessName) { mutableStateOf(config.businessName) }
  var ownerName by remember(config.ownerName) { mutableStateOf(config.ownerName) }
  var selectedCurrency by remember(config.currencyCode) {
    mutableStateOf(
      SUPPORTED_CURRENCIES.firstOrNull { it.code == config.currencyCode }
        ?: SUPPORTED_CURRENCIES.first()
    )
  }
  var currencyExpanded by remember { mutableStateOf(false) }
  var selectedDateFormat by remember(config.dateFormatPattern) { mutableStateOf(config.dateFormatPattern) }
  var dateFmtExpanded by remember { mutableStateOf(false) }
  var reportHeader by remember(config.reportHeaderInfo) { mutableStateOf(config.reportHeaderInfo) }
  var reportFooter by remember(config.reportFooterNote) { mutableStateOf(config.reportFooterNote) }
  var valuationMethod by remember(config.inventoryValuationMethod) {
    mutableStateOf(config.inventoryValuationMethod)
  }
  var valuationExpanded by remember { mutableStateOf(false) }

  var showPasswordDialog by remember { mutableStateOf(false) }
  var showCurrencyWarningDialog by remember { mutableStateOf(false) }
  var showLegalDialog by remember { mutableStateOf(false) }
  var showTestPreview by remember { mutableStateOf(false) }
  var legalTab by remember { mutableIntStateOf(0) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (state.isServerMode) {
      item {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
          border = BorderStroke(1.dp, nexo.mediumBlue.copy(alpha = 0.35f)),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Outlined.CloudDone, contentDescription = null, tint = nexo.mediumBlue)
                Spacer(Modifier.width(8.dp))
                Column {
                  Text("Servidor LAN conectado", style = MaterialTheme.typography.titleSmall)
                  Text(
                    text = state.serverBaseUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              StatusPill(
                text = when (state.connectionStatus) {
                  ServerConnectionStatus.ONLINE -> "En línea"
                  ServerConnectionStatus.CONNECTING -> "Conectando"
                  ServerConnectionStatus.RECONNECTING -> "Reconectando"
                  ServerConnectionStatus.DISCONNECTED -> "Sin enlace"
                },
                color = if (state.connectionStatus == ServerConnectionStatus.ONLINE) nexo.profit else nexo.loss,
                containerColor = if (state.connectionStatus == ServerConnectionStatus.ONLINE) nexo.profitContainer else nexo.lossContainer,
              )
            }
            if (state.pendingSyncCount > 0) {
              Text(
                text = "Operaciones pendientes de envío: ${state.pendingSyncCount}",
                style = MaterialTheme.typography.labelSmall,
                color = nexo.warning,
              )
            }
            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
              maxItemsInEachRow = 2,
            ) {
              Button(
                onClick = onSyncNow,
                enabled = !isBusy && !state.isSyncing,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).widthIn(min = 136.dp).heightIn(min = 48.dp).testTag("settings_sync_now_button"),
              ) {
                Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                  text = if (state.isSyncing) "Actualizando..." else "Actualizar ahora",
                  maxLines = 2,
                  textAlign = TextAlign.Center,
                )
              }
              OutlinedButton(
                onClick = onDisconnectServer,
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).widthIn(min = 136.dp).heightIn(min = 48.dp).testTag("settings_disconnect_server_button"),
              ) {
                Icon(Icons.Outlined.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp), tint = nexo.loss)
                Spacer(Modifier.width(6.dp))
                Text("Cambiar servidor", color = nexo.loss, maxLines = 2, textAlign = TextAlign.Center)
              }
            }
          }
        }
      }
    }

    if (!state.isServerMode || state.isAdmin) {
      item {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, nexo.cardBorder),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Outlined.Settings, contentDescription = null, tint = nexo.mediumBlue)
              Spacer(Modifier.width(8.dp))
              Text("Configuración del Negocio", style = MaterialTheme.typography.titleMedium)
            }

          OutlinedTextField(
            value = businessName,
            onValueChange = { businessName = it },
            label = { Text("Nombre del negocio") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("settings_business_name"),
          )
          OutlinedTextField(
            value = ownerName,
            onValueChange = { ownerName = it },
            label = { Text("Propietario") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("settings_owner_name"),
          )

          ExposedDropdownMenuBox(
            expanded = currencyExpanded,
            onExpandedChange = { currencyExpanded = !currencyExpanded },
          ) {
            OutlinedTextField(
              value = selectedCurrency.label,
              onValueChange = {},
              readOnly = true,
              label = { Text("Moneda del negocio") },
              trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = currencyExpanded) },
              modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded = currencyExpanded, onDismissRequest = { currencyExpanded = false }) {
              SUPPORTED_CURRENCIES.forEach { option ->
                DropdownMenuItem(
                  text = { Text(option.label) },
                  onClick = { selectedCurrency = option; currencyExpanded = false },
                )
              }
            }
          }

          ExposedDropdownMenuBox(
            expanded = dateFmtExpanded,
            onExpandedChange = { dateFmtExpanded = !dateFmtExpanded },
          ) {
            OutlinedTextField(
              value = selectedDateFormat,
              onValueChange = {},
              readOnly = true,
              label = { Text("Formato de fecha") },
              trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dateFmtExpanded) },
              modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded = dateFmtExpanded, onDismissRequest = { dateFmtExpanded = false }) {
              SUPPORTED_DATE_FORMATS.forEach { fmt ->
                DropdownMenuItem(
                  text = { Text(fmt) },
                  onClick = { selectedDateFormat = fmt; dateFmtExpanded = false },
                )
              }
            }
          }

          Text("Método de valoración de mercancía", style = MaterialTheme.typography.labelMedium)
          ExposedDropdownMenuBox(
            expanded = valuationExpanded,
            onExpandedChange = { valuationExpanded = !valuationExpanded },
          ) {
            OutlinedTextField(
              value = if (valuationMethod == "COST_PRICE") "Costo de compra" else "Precio de venta",
              onValueChange = {},
              readOnly = true,
              label = { Text("Valoración") },
              trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = valuationExpanded) },
              modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded = valuationExpanded, onDismissRequest = { valuationExpanded = false }) {
              listOf("SALE_PRICE" to "Precio de venta", "COST_PRICE" to "Costo de compra").forEach { (value, label) ->
                DropdownMenuItem(
                  text = { Text(label) },
                  onClick = { valuationMethod = value; valuationExpanded = false },
                  modifier = Modifier.testTag("valuation_$value"),
                )
              }
            }
          }

          OutlinedTextField(
            value = reportHeader,
            onValueChange = { reportHeader = it },
            label = { Text("Dirección / teléfono en comprobantes e informes") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = reportFooter,
            onValueChange = { reportFooter = it },
            label = { Text("Mensaje pie de comprobante") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          Button(
            onClick = {
              val currencyChanged = selectedCurrency.code != config.currencyCode
              if (currencyChanged && state.hasMovements) {
                showCurrencyWarningDialog = true
              } else {
                onSaveSettings(
                  businessName,
                  ownerName,
                  selectedCurrency.code,
                  selectedCurrency.symbol,
                  selectedDateFormat,
                  reportHeader,
                  reportFooter,
                  valuationMethod,
                )
              }
            },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_save_button"),
          ) {
            Text("Guardar configuración")
          }
        }
      }
    }
    }

    item {
      Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, nexo.cardBorder),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Seguridad y Sesión", style = MaterialTheme.typography.titleMedium)
          OutlinedButton(
            onClick = { showPasswordDialog = true },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          ) {
            Icon(Icons.Outlined.Lock, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
              text = if (state.isServerMode) "Cambiar mi contraseña (mín. 8)" else "Cambiar contraseña / PIN administrador",
              textAlign = TextAlign.Center,
            )
          }
          OutlinedButton(
            onClick = onLogout,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_logout_button"),
          ) {
            Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, tint = nexo.loss)
            Spacer(Modifier.width(8.dp))
            Text("Cerrar sesión", color = nexo.loss)
          }
        }
      }
    }

    item {
      Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, nexo.cardBorder),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
              Icon(Icons.Outlined.Notifications, contentDescription = null, tint = nexo.mediumBlue)
              Spacer(Modifier.width(8.dp))
              Column {
                Text("Notificaciones del sistema", style = MaterialTheme.typography.titleMedium)
                Text(
                  text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                    "Requiere permiso de notificaciones de Android"
                  } else if (systemNotificationsEnabled) {
                    "Avisos activos para cierres de turno y stock 0 / bajo"
                  } else {
                    "Avisos en la barra del teléfono desactivados"
                  },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Spacer(Modifier.width(8.dp))
            Switch(
              checked = systemNotificationsEnabled && hasNotifPermission,
              onCheckedChange = { checked ->
                if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                  notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                  onToggleSystemNotifications(checked, context)
                }
              },
              modifier = Modifier.testTag("settings_notifications_switch"),
            )
          }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
            OutlinedButton(
              onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_notifications_permission_btn"),
            ) {
              Text("Conceder permiso de notificaciones")
            }
          }
        }
      }
    }

    item {
      Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, nexo.cardBorder),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Impresora de ticket", style = MaterialTheme.typography.titleMedium)
          Text(
            text = if (printerMac.isNullOrBlank()) "No hay impresora seleccionada." else "Impresora: $printerMac",
            style = MaterialTheme.typography.bodySmall,
          )
          Text("Ancho del papel térmico:", style = MaterialTheme.typography.labelMedium)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = printerPaperWidthMm < 80,
              onClick = { onSelectPrinterPaperWidthMm(58) },
              label = { Text("58 mm (32 col.)") },
              modifier = Modifier.testTag("printer_width_58"),
            )
            FilterChip(
              selected = printerPaperWidthMm >= 80,
              onClick = { onSelectPrinterPaperWidthMm(80) },
              label = { Text("80 mm (48 col.)") },
              modifier = Modifier.testTag("printer_width_80"),
            )
          }
          Text("Codificación (tildes y ñ):", style = MaterialTheme.typography.labelMedium)
          Text(
            text = "Pulsa 'Imprimir ticket de prueba': probará PC850, PC858, W1252, UTF-8 y ASCII en el mismo papel para elegir la que mejor imprima.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            PrinterTextEncoding.entries.forEach { enc ->
              FilterChip(
                selected = printerEncoding == enc,
                onClick = { onSelectPrinterEncoding(enc) },
                label = { Text(enc.label, maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag("printer_encoding_${enc.name.lowercase()}"),
              )
            }
          }
          if (!hasBtPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            OutlinedButton(
              onClick = { btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("printer_grant_bt_button"),
            ) {
              Text("Permitir acceso a Bluetooth", textAlign = TextAlign.Center)
            }
          } else if (bondedPrinters.isEmpty()) {
            Text(
              text = "No hay dispositivos vinculados. Empareja la impresora desde Ajustes > Bluetooth de Android.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            bondedPrinters.forEach { (mac, name) ->
              OutlinedButton(
                onClick = { onSelectPrinter(mac) {} },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
              ) {
                Text(
                  text = if (mac == printerMac) "$name (seleccionada)" else name,
                  textAlign = TextAlign.Center,
                )
              }
            }
          }
          OutlinedButton(
            onClick = { onSelectPrinter(null) {} },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          ) {
            Text("Desvincular impresora", textAlign = TextAlign.Center)
          }
          Button(
            onClick = {
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
              ) {
                btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
              } else {
                showTestPreview = true
              }
            },
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = !isBusy,
          ) {
            Text(
              text = "Imprimir ticket de prueba ($printerPaperWidthMm mm)",
              textAlign = TextAlign.Center,
            )
          }
        }
      }
    }

    item {
      Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, nexo.cardBorder),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.SystemUpdate, contentDescription = null, tint = nexo.mediumBlue)
            Spacer(Modifier.width(8.dp))
            Text("Versión y Actualizaciones", style = MaterialTheme.typography.titleMedium)
          }
          Text(
            text = "Versión instalada: v${BuildConfig.VERSION_NAME} (código ${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Las actualizaciones oficiales se descargan directamente desde GitHub sin perder tus datos.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedButton(
            onClick = onCheckAppUpdates,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_check_update_button"),
          ) {
            Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Buscar actualización ahora", maxLines = 2, textAlign = TextAlign.Center)
          }
        }
      }
    }

    item {
      Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, nexo.cardBorder),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Información legal", style = MaterialTheme.typography.titleMedium)
          Text(
            text = "Nexo Contable Pro — Software de gestión para pequeños negocios.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 2,
          ) {
            OutlinedButton(
              onClick = { legalTab = 0; showLegalDialog = true },
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
              modifier = Modifier.weight(1f).widthIn(min = 136.dp).heightIn(min = 48.dp).testTag("settings_about_button"),
            ) {
              Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Sobre nosotros", maxLines = 2, textAlign = TextAlign.Center)
            }
            OutlinedButton(
              onClick = { legalTab = 1; showLegalDialog = true },
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
              modifier = Modifier.weight(1f).widthIn(min = 136.dp).heightIn(min = 48.dp).testTag("settings_privacy_button"),
            ) {
              Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Política de privacidad", maxLines = 2, textAlign = TextAlign.Center)
            }
          }
          Text(
            text = "Contacto y soporte: +53 54344906",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }

  if (showPasswordDialog) {
    var currentPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var confirmPwd by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    AlertDialog(
      onDismissRequest = { showPasswordDialog = false },
      title = { Text("Cambiar Contraseña / PIN") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = currentPwd,
            onValueChange = { currentPwd = it; err = null },
            label = { Text("Contraseña actual") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = newPwd,
            onValueChange = { newPwd = it; err = null },
            label = { Text("Nueva contraseña / PIN (mín. $minPwdLen)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = confirmPwd,
            onValueChange = { confirmPwd = it; err = null },
            label = { Text("Confirmar nueva contraseña") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (err != null) Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      },
      confirmButton = {
        Button(
          onClick = {
            when {
              newPwd.length < minPwdLen -> err = "Mínimo $minPwdLen caracteres."
              newPwd != confirmPwd -> err = "Las nuevas contraseñas no coinciden."
              else -> onChangePassword(currentPwd, newPwd) { showPasswordDialog = false }
            }
          },
          enabled = !isBusy,
        ) { Text("Actualizar") }
      },
      dismissButton = { TextButton(onClick = { showPasswordDialog = false }) { Text("Cancelar") } },
    )
  }

  if (showCurrencyWarningDialog) {
    AlertDialog(
      onDismissRequest = { showCurrencyWarningDialog = false },
      icon = { Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = nexo.warning) },
      title = { Text("Cambio de Moneda Principal") },
      text = {
        Text(
          "Ya existen movimientos registrados en ${config.currencyCode}. Cambiar la moneda principal a ${selectedCurrency.code} NO realizará conversiones automáticas ni alterará los importes históricos; aplicará solo como moneda principal actual y en nuevas operaciones. ¿Deseas continuar?"
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showCurrencyWarningDialog = false
            onSaveSettings(
              businessName,
              ownerName,
              selectedCurrency.code,
              selectedCurrency.symbol,
              selectedDateFormat,
              reportHeader,
              reportFooter,
              valuationMethod,
            )
          },
          modifier = Modifier.testTag("confirm_currency_change_button"),
        ) {
          Text("Cambiar moneda")
        }
      },
      dismissButton = {
        TextButton(onClick = { showCurrencyWarningDialog = false }) { Text("Cancelar") }
      },
    )
  }

  if (showLegalDialog) {
    val legalTabs = listOf("Sobre nosotros", "Privacidad", "Derechos", "Uso", "Contacto")
    val legalText = when (legalTab) {
      0 -> LegalContent.ABOUT
      1 -> LegalContent.PRIVACY
      2 -> LegalContent.COPYRIGHT
      3 -> LegalContent.TERMS
      else -> LegalContent.CONTACT
    }
    AlertDialog(
      onDismissRequest = { showLegalDialog = false },
      icon = { Icon(Icons.Outlined.Info, contentDescription = null, tint = nexo.mediumBlue) },
      title = { Text("Nexo Contable Pro — Información legal") },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 260.dp, max = 440.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ScrollableTabRow(selectedTabIndex = legalTab, edgePadding = 8.dp) {
            legalTabs.forEachIndexed { index, label ->
              Tab(
                selected = legalTab == index,
                onClick = { legalTab = index },
                text = { Text(label, maxLines = 1) },
              )
            }
          }
          Text(
            text = legalText,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f)
              .verticalScroll(rememberScrollState()),
          )
        }
      },
      confirmButton = { TextButton(onClick = { showLegalDialog = false }) { Text("Cerrar") } },
    )
  }

  if (showTestPreview) {
    AlertDialog(
      onDismissRequest = { showTestPreview = false },
      title = { Text("Ticket de prueba ($printerPaperWidthMm mm)") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = "Se imprimirán líneas con PC850, PC858, W1252, UTF-8 y ASCII. Selecciona arriba la tabla donde 'áéíóú ñÑ' salgan nítidas.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = TicketPrinter.testPreview(config, printerPaperWidthMm),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
          )
        }
      },
      confirmButton = {
        TextButton(onClick = {
          showTestPreview = false
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
          ) {
            btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
          } else {
            onPrintTestTicket()
          }
        }) { Text("Imprimir") }
      },
      dismissButton = { TextButton(onClick = { showTestPreview = false }) { Text("Cancelar") } },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsersManagementTab(
  state: NexoAppState,
  isBusy: Boolean,
  onCreateSeller: (displayName: String, username: String, password: String, onDone: () -> Unit) -> Unit,
  onCreateServerUser: (displayName: String, username: String, password: String, roleCode: String, onDone: () -> Unit) -> Unit,
  onUpdateServerUserRole: (userId: Long, roleCode: String, onDone: () -> Unit) -> Unit,
  onUpdateRolePermissions: (roleId: Long, permissions: List<String>, onDone: () -> Unit) -> Unit,
  onSetUserActive: (userId: Long, active: Boolean) -> Unit,
  onResetUserPassword: (userId: Long, newPassword: String, onDone: () -> Unit) -> Unit,
) {
  val nexo = LocalNexoColors.current
  val minPwdLen = if (state.isServerMode) 8 else 4
  var showNewSellerDialog by remember { mutableStateOf(false) }
  var resetTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
  var roleTarget by remember { mutableStateOf<ServerUserDto?>(null) }
  var editingRole by remember { mutableStateOf<ServerRoleDto?>(null) }

  val roleOptions = remember(state.serverRoles) {
    state.serverRoles.map { it.code }.ifEmpty { listOf("SELLER", "WAREHOUSE", "CASHIER", "ADMIN", "OWNER") }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("mgmt_users_list"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (!state.isServerMode || state.canManageUsers) {
      item {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, nexo.cardBorder),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = nexo.mediumBlue)
              Spacer(Modifier.width(8.dp))
              Text(
                text = if (state.isServerMode) "Usuarios del Servidor" else "Cuentas de Vendedores",
                style = MaterialTheme.typography.titleMedium,
              )
            }
            Text(
              text = if (state.isServerMode) {
                "Crea usuarios individuales (Dueño, Admin, Almacenero, Vendedor, Cajero) para operar desde sus teléfonos con su propio turno y contraseña (mínimo 8 caracteres)."
              } else {
                "Los vendedores pueden abrir turno, vender, aplicar corte rápido, procesar devoluciones y registrar gastos del turno, sin ver costos, ganancias ni cerrar turno."
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
              onClick = { showNewSellerDialog = true },
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("users_new_seller_button"),
            ) {
              Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text(if (state.isServerMode) "Crear usuario" else "Crear vendedor")
            }
          }
        }
      }
    }

    if (state.isServerMode) {
      state.serverUsers.forEach { user ->
        val isOwner = user.role.equals("OWNER", ignoreCase = true) || user.role.equals("ADMIN", ignoreCase = true)
        item(key = "srv_u_${user.id}") {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
            modifier = Modifier.testTag("user_card_${user.username}"),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = user.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = "Usuario: ${user.username}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  StatusPill(
                    text = ServerUiLabels.roleSpanishName(user.role),
                    color = if (isOwner) Color(0xFF064E3B) else nexo.navy,
                    containerColor = if (isOwner) nexo.profitContainer else Color(0xFFE0E7FF),
                  )
                  StatusPill(
                    text = if (user.isActive) "Activo" else "Inactivo",
                    color = if (user.isActive) nexo.profit else nexo.loss,
                    containerColor = if (user.isActive) nexo.profitContainer else nexo.lossContainer,
                  )
                }
              }
              if (state.canManageUsers) {
                FlowRow(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                  maxItemsInEachRow = 2,
                ) {
                  OutlinedButton(
                    onClick = { roleTarget = user },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 132.dp).heightIn(min = 48.dp).testTag("user_change_role_${user.username}"),
                  ) {
                    Text("Cambiar rol", maxLines = 2, textAlign = TextAlign.Center)
                  }
                  OutlinedButton(
                    onClick = { resetTarget = user.id to user.displayName },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 132.dp).heightIn(min = 48.dp).testTag("user_reset_password_${user.username}"),
                  ) {
                    Text("Nueva clave", maxLines = 2, textAlign = TextAlign.Center)
                  }
                }
              }
            }
          }
        }
      }

      if (state.canManageRoles && state.serverRoles.isNotEmpty()) {
        item(key = "roles_header") {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ManageAccounts, contentDescription = null, tint = nexo.mediumBlue)
                Spacer(Modifier.width(8.dp))
                Text("Roles y Permisos del Servidor", style = MaterialTheme.typography.titleMedium)
              }
              Text(
                text = "Personaliza qué acciones puede ejecutar cada rol. Los cambios se aplican al instante y cada 12 segundos en los demás teléfonos.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              state.serverRoles.forEach { role ->
                val roleTitle = ServerUiLabels.roleSpanishName(role.code, role.name)
                Card(
                  shape = MaterialTheme.shapes.small,
                  colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(roleTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                      Text(
                        text = "${role.permissions.size} permiso(s)" + if (role.description.isNotBlank()) " • ${role.description}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    OutlinedButton(
                      onClick = { editingRole = role },
                      enabled = !isBusy,
                      shape = RoundedCornerShape(12.dp),
                      contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                      modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                      Text("Permisos", maxLines = 1)
                    }
                  }
                }
              }
            }
          }
        }
      }
    } else {
      state.users.forEach { user ->
        val isOwner = user.role.equals("OWNER", ignoreCase = true)
        val isAdmin = isOwner || user.role.equals("ADMIN", ignoreCase = true)
        item(key = user.id) {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, nexo.cardBorder),
            modifier = Modifier.testTag("user_card_${user.username}"),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = user.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = "Usuario: ${user.username}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  StatusPill(
                    text = if (isOwner) "Dueño" else if (isAdmin) "Administrador" else "Vendedor",
                    color = if (isAdmin) Color(0xFF064E3B) else nexo.navy,
                    containerColor = if (isAdmin) nexo.profitContainer else Color(0xFFE0E7FF),
                  )
                  StatusPill(
                    text = if (user.isActive) "Activo" else "Inactivo",
                    color = if (user.isActive) nexo.profit else nexo.loss,
                    containerColor = if (user.isActive) nexo.profitContainer else nexo.lossContainer,
                  )
                }
              }
              if (!isAdmin) {
                FlowRow(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                  maxItemsInEachRow = 2,
                ) {
                  OutlinedButton(
                    onClick = { onSetUserActive(user.id, !user.isActive) },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 132.dp).heightIn(min = 48.dp).testTag("user_toggle_active_${user.username}"),
                  ) {
                    Text(if (user.isActive) "Desactivar" else "Reactivar", maxLines = 2, textAlign = TextAlign.Center)
                  }
                  OutlinedButton(
                    onClick = { resetTarget = user.id to user.displayName },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).widthIn(min = 132.dp).heightIn(min = 48.dp).testTag("user_reset_password_${user.username}"),
                  ) {
                    Text("Cambiar PIN", maxLines = 2, textAlign = TextAlign.Center)
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  if (showNewSellerDialog) {
    var displayName by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf("SELLER") }
    var err by remember { mutableStateOf<String?>(null) }

    AlertDialog(
      onDismissRequest = { showNewSellerDialog = false },
      title = { Text(if (state.isServerMode) "Crear Usuario" else "Crear Vendedor") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it; err = null },
            label = { Text(if (state.isServerMode) "Nombre completo" else "Nombre del vendedor") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("seller_display_name_input"),
          )
          OutlinedTextField(
            value = username,
            onValueChange = { username = it; err = null },
            label = { Text("Usuario de acceso") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("seller_username_input"),
          )
          if (state.isServerMode) {
            Text("Rol inicial:", style = MaterialTheme.typography.labelLarge)
            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              roleOptions.forEach { code ->
                val serverRoleName = state.serverRoles.firstOrNull { it.code.equals(code, ignoreCase = true) }?.name
                FilterChip(
                  selected = selectedRole.equals(code, ignoreCase = true),
                  onClick = { selectedRole = code },
                  label = { Text(ServerUiLabels.roleSpanishName(code, serverRoleName), maxLines = 1) },
                )
              }
            }
          }
          OutlinedTextField(
            value = password,
            onValueChange = { password = it; err = null },
            label = { Text("Contraseña o PIN (mín. $minPwdLen)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("seller_password_input"),
          )
          OutlinedTextField(
            value = confirmPassword,
            onValueChange = { confirmPassword = it; err = null },
            label = { Text("Confirmar contraseña o PIN") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("seller_confirm_password_input"),
          )
          if (err != null) {
            Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            when {
              displayName.isBlank() -> err = "Ingresa el nombre."
              username.trim().length < 3 -> err = "El usuario debe tener al menos 3 caracteres."
              password.length < minPwdLen -> err = "La contraseña o PIN debe tener al menos $minPwdLen caracteres."
              password != confirmPassword -> err = "Las contraseñas no coinciden."
              state.isServerMode -> onCreateServerUser(displayName, username, password, selectedRole) {
                showNewSellerDialog = false
              }
              else -> onCreateSeller(displayName, username, password) { showNewSellerDialog = false }
            }
          },
          enabled = !isBusy,
          modifier = Modifier.testTag("seller_save_button"),
        ) { Text("Crear") }
      },
      dismissButton = { TextButton(onClick = { showNewSellerDialog = false }) { Text("Cancelar") } },
    )
  }

  roleTarget?.let { target ->
    var selectedRole by remember(target.id) { mutableStateOf(target.role) }
    AlertDialog(
      onDismissRequest = { roleTarget = null },
      title = { Text("Cambiar rol: ${target.displayName}") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Usuario: ${target.username}", style = MaterialTheme.typography.bodySmall)
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            roleOptions.forEach { code ->
              val serverRoleName = state.serverRoles.firstOrNull { it.code.equals(code, ignoreCase = true) }?.name
              FilterChip(
                selected = selectedRole.equals(code, ignoreCase = true),
                onClick = { selectedRole = code },
                label = { Text(ServerUiLabels.roleSpanishName(code, serverRoleName), maxLines = 1) },
              )
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onUpdateServerUserRole(target.id, selectedRole) { roleTarget = null }
          },
          enabled = !isBusy,
        ) { Text("Guardar rol") }
      },
      dismissButton = { TextButton(onClick = { roleTarget = null }) { Text("Cancelar") } },
    )
  }

  editingRole?.let { role ->
    val roleTitle = ServerUiLabels.roleSpanishName(role.code, role.name)
    var selectedPerms by remember(role.id) { mutableStateOf(role.permissions.toSet()) }
    AlertDialog(
      onDismissRequest = { editingRole = null },
      title = { Text("Permisos: $roleTitle") },
      text = {
        Column(
          modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          if (state.serverPermissions.isEmpty()) {
            Text("No hay catálogo de permisos disponible.", style = MaterialTheme.typography.bodySmall)
          } else {
            state.serverPermissions.forEach { perm ->
              val checked = perm.code in selectedPerms
              val spanishTitle = ServerUiLabels.permissionSpanishTitle(perm.code, perm.description)
              val extraDesc = perm.description.trim()
                .takeIf { it.isNotEmpty() && !it.equals(spanishTitle, ignoreCase = true) }
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Checkbox(
                  checked = checked,
                  onCheckedChange = { isChecked ->
                    selectedPerms = if (isChecked) selectedPerms + perm.code else selectedPerms - perm.code
                  },
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(spanishTitle, style = MaterialTheme.typography.labelLarge)
                  if (extraDesc != null) {
                    Text(
                      text = extraDesc,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onUpdateRolePermissions(role.id, selectedPerms.toList()) { editingRole = null }
          },
          enabled = !isBusy,
        ) { Text("Guardar y aplicar") }
      },
      dismissButton = { TextButton(onClick = { editingRole = null }) { Text("Cancelar") } },
    )
  }

  resetTarget?.let { (targetId, targetName) ->
    var newPwd by remember(targetId) { mutableStateOf("") }
    var confirmPwd by remember(targetId) { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    AlertDialog(
      onDismissRequest = { resetTarget = null },
      title = { Text(if (state.isServerMode) "Nueva contraseña: $targetName" else "Cambiar PIN: $targetName") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = newPwd,
            onValueChange = { newPwd = it; err = null },
            label = { Text("Nueva contraseña / PIN (mín. $minPwdLen)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("reset_password_input"),
          )
          OutlinedTextField(
            value = confirmPwd,
            onValueChange = { confirmPwd = it; err = null },
            label = { Text("Confirmar contraseña / PIN") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (err != null) {
            Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            when {
              newPwd.length < minPwdLen -> err = "Mínimo $minPwdLen caracteres."
              newPwd != confirmPwd -> err = "Las contraseñas no coinciden."
              else -> onResetUserPassword(targetId, newPwd) { resetTarget = null }
            }
          },
          enabled = !isBusy,
          modifier = Modifier.testTag("reset_password_confirm_button"),
        ) { Text("Guardar") }
      },
      dismissButton = { TextButton(onClick = { resetTarget = null }) { Text("Cancelar") } },
    )
  }
}

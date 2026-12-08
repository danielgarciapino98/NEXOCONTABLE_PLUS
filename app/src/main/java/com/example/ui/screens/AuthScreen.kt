package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.data.remote.DiscoveredLanServer
import com.example.data.remote.LanServerDiscovery
import com.example.ui.AuthGateState
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.NexoLogoImage
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.MediumBlue
import com.example.ui.theme.NavyDark

@Composable
fun AuthScreen(
  authState: AuthGateState,
  isBusy: Boolean,
  onLogin: (username: String, password: String) -> Unit,
  isScanningLan: Boolean = false,
  discoveredServers: List<DiscoveredLanServer> = emptyList(),
  connectionError: String? = null,
  onScanLanServers: () -> Unit = {},
  onPairWithServer: (rawUrlOrQr: String) -> Unit = {},
  onDisconnectServer: () -> Unit = {},
) {
  val nexo = LocalNexoColors.current
  var showQrScanner by remember { mutableStateOf(false) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          colors = listOf(NavyDark, Color(0xFF14365C), MaterialTheme.colorScheme.background),
          startY = 0f,
          endY = 720f,
        )
      )
      .imePadding(),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .widthIn(max = 520.dp)
        .verticalScroll(rememberScrollState())
        .padding(20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Spacer(Modifier.height(12.dp))
      NexoLogoImage(size = 76.dp)
      Spacer(Modifier.height(12.dp))
      Text(
        text = "Nexo Contable Pro",
        style = MaterialTheme.typography.headlineMedium,
        color = Color.White,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text = "Control multiusuario en red local",
        style = MaterialTheme.typography.bodyMedium,
        color = Color(0xFFCBD5E1),
      )
      Spacer(Modifier.height(20.dp))

      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
      ) {
        Column(
          modifier = Modifier.padding(22.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          when (authState) {
            AuthGateState.NeedsServerPairing -> {
              val context = LocalContext.current
              var manualHost by remember { mutableStateOf("") }
              var pairingError by remember { mutableStateOf<String?>(null) }
              val localIps = remember {
                runCatching { LanServerDiscovery(context).detectLocalIpv4Addresses() }.getOrDefault(emptyList())
              }
              var hasNearbyWifiPermission by remember {
                mutableStateOf(
                  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(
                      context,
                      Manifest.permission.NEARBY_WIFI_DEVICES,
                    ) == PackageManager.PERMISSION_GRANTED
                  } else {
                    true
                  }
                )
              }
              val nearbyWifiLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
              ) { granted ->
                hasNearbyWifiPermission = granted
              }

              Text(
                text = "Conectar al Servidor PC (v${BuildConfig.VERSION_NAME})",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Conecta al servidor de Windows en la misma red Wi-Fi buscando automáticamente, escaneando el QR o escribiendo la IP.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )

              if (localIps.isNotEmpty()) {
                Text(
                  text = "IP Wi-Fi de este móvil: ${localIps.joinToString()}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }

              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNearbyWifiPermission) {
                OutlinedButton(
                  onClick = { nearbyWifiLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES) },
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("pair_nearby_wifi_permission_button"),
                ) {
                  Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(8.dp))
                  Text("Permitir acceso a red local")
                }
              }

              Button(
                onClick = onScanLanServers,
                enabled = !isBusy && !isScanningLan,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(50.dp)
                  .testTag("pair_scan_lan_button"),
              ) {
                if (isScanningLan) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                  )
                  Spacer(Modifier.width(8.dp))
                  Text("Buscando servidor en Wi-Fi...")
                } else {
                  Icon(Icons.Outlined.WifiFind, contentDescription = null, modifier = Modifier.size(20.dp))
                  Spacer(Modifier.width(8.dp))
                  Text("Buscar servidor automáticamente")
                }
              }

              OutlinedButton(
                onClick = { showQrScanner = true },
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(48.dp)
                  .testTag("pair_scan_qr_button"),
              ) {
                Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Escanear QR del servidor")
              }

              if (discoveredServers.isNotEmpty()) {
                Text(
                  text = "Servidores encontrados (toca para conectar):",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                )
                discoveredServers.forEach { srv ->
                  Surface(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, nexo.cardBorder),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                    modifier = Modifier
                      .fillMaxWidth()
                      .clickable(enabled = !isBusy) { onPairWithServer(srv.baseUrl) },
                  ) {
                    Row(
                      modifier = Modifier.padding(12.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Icon(Icons.Outlined.Dns, contentDescription = null, tint = MediumBlue)
                      Spacer(Modifier.width(10.dp))
                      Column(modifier = Modifier.weight(1f)) {
                        Text(
                          text = srv.serviceName,
                          style = MaterialTheme.typography.titleSmall,
                          fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                          text = "${srv.baseUrl} • ${srv.productsCount} productos • ${srv.latencyMs} ms",
                          style = MaterialTheme.typography.bodySmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                  }
                }
              }

              HorizontalDivider()

              OutlinedTextField(
                value = manualHost,
                onValueChange = { manualHost = it; pairingError = null },
                label = { Text("IP o URL del servidor (ej: 192.168.0.102)") },
                leadingIcon = { Icon(Icons.Outlined.Lan, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("pair_manual_url_input"),
              )

              val effectiveError = pairingError ?: connectionError
              if (!effectiveError.isNullOrBlank()) {
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                  modifier = Modifier.fillMaxWidth().testTag("pair_error_banner"),
                ) {
                  Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(
                      text = effectiveError,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                      onClick = {
                        runCatching {
                          val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}"),
                          ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                          context.startActivity(intent)
                        }
                      },
                      modifier = Modifier.testTag("pair_open_app_settings_button"),
                    ) {
                      Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(6.dp))
                      Text("Abrir permisos de la app")
                    }
                  }
                }
              }

              OutlinedButton(
                onClick = {
                  if (manualHost.isBlank()) {
                    pairingError = "Ingresa la IP o URL del servidor."
                  } else {
                    onPairWithServer(manualHost)
                  }
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(48.dp)
                  .testTag("pair_manual_connect_button"),
              ) {
                Text("Conectar con esta IP")
              }
            }

            is AuthGateState.NeedsLogin -> {
              var username by remember(authState.usernameHint) { mutableStateOf(authState.usernameHint) }
              var password by remember { mutableStateOf("") }
              var showPassword by remember { mutableStateOf(false) }

              Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    if (authState.isServerLogin) Icons.Outlined.Dns else Icons.Outlined.Storefront,
                    contentDescription = null,
                    tint = MediumBlue,
                  )
                  Spacer(Modifier.width(10.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = authState.businessName,
                      style = MaterialTheme.typography.titleMedium,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = if (authState.isServerLogin) {
                        "Servidor: ${authState.serverBaseUrl}"
                      } else {
                        "Propietario: ${authState.ownerName}"
                      },
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }

              Text(
                text = "Iniciar Sesión",
                style = MaterialTheme.typography.titleLarge,
              )

              OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Usuario") },
                leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("login_username"),
              )

              OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Contraseña") },
                leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                trailingIcon = {
                  IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                      if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                      contentDescription = "Mostrar contraseña",
                    )
                  }
                },
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("login_password"),
              )

              if (authState.isServerLogin) {
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text(
                    text = "Servidor nuevo desde cero: entra con usuario admin y contraseña inicial 12345678 para configurar tu negocio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  )
                }
              }

              Button(
                onClick = { onLogin(username, password) },
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(50.dp)
                  .testTag("login_submit_button"),
              ) {
                Text("Iniciar sesión")
              }

              if (authState.isServerLogin) {
                TextButton(
                  onClick = onDisconnectServer,
                  enabled = !isBusy,
                  modifier = Modifier.align(Alignment.CenterHorizontally).testTag("change_server_button"),
                ) {
                  Text("Cambiar servidor")
                }
              }
            }

            else -> Unit
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
          ) {
            Icon(
              imageVector = Icons.Outlined.Shield,
              contentDescription = null,
              tint = nexo.profit,
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = "Sincronización LAN • v${BuildConfig.VERSION_NAME}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }

  if (showQrScanner) {
    BarcodeScannerDialog(
      title = "Escanear QR del Servidor",
      onDismiss = { showQrScanner = false },
      onCodeScanned = { code ->
        showQrScanner = false
        onPairWithServer(code)
      },
    )
  }
}

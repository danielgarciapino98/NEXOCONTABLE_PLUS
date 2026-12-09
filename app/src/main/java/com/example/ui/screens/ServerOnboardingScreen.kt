package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.SUPPORTED_CURRENCIES
import com.example.core.ServerUiLabels
import com.example.data.remote.ServerStoreDto
import com.example.data.remote.ServerUserDto
import com.example.ui.AuthGateState
import com.example.ui.components.NexoLogoImage
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.MediumBlue
import com.example.ui.theme.NavyDark

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ServerOnboardingScreen(
  onboardingState: AuthGateState.NeedsServerOnboarding,
  serverUsers: List<ServerUserDto>,
  stores: List<ServerStoreDto> = emptyList(),
  isBusy: Boolean,
  onSubmitAccount: (displayName: String, newUsername: String, newPassword: String, onSuccess: () -> Unit) -> Unit,
  onSubmitBusiness: (
    businessName: String,
    ownerName: String,
    currencyCode: String,
    currencySymbol: String,
    reportHeaderInfo: String,
    onSuccess: () -> Unit,
  ) -> Unit,
  onAddWorker: (
    displayName: String,
    username: String,
    password: String,
    roleCode: String,
    assignedStoreIds: List<Long>,
    onSuccess: () -> Unit,
  ) -> Unit,
  onFinishOnboarding: () -> Unit,
  onLogout: () -> Unit,
) {
  val nexo = LocalNexoColors.current
  var currentStep by rememberSaveable { mutableIntStateOf(0) }
  var configuredOwnerName by rememberSaveable {
    mutableStateOf(
      onboardingState.currentDisplayName
        .takeIf { it.isNotBlank() && !it.equals("admin", ignoreCase = true) && !it.equals("Administrador", ignoreCase = true) }
        .orEmpty()
    )
  }

  BackHandler(enabled = currentStep > 0) {
    currentStep = (currentStep - 1).coerceAtLeast(0)
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          colors = listOf(NavyDark, Color(0xFF14365C), MaterialTheme.colorScheme.background),
          startY = 0f,
          endY = 740f,
        )
      )
      .imePadding(),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .widthIn(max = 560.dp)
        .verticalScroll(rememberScrollState())
        .padding(20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Spacer(Modifier.height(8.dp))
      NexoLogoImage(size = 64.dp)
      Spacer(Modifier.height(10.dp))
      Text(
        text = "Configuración Inicial del Servidor",
        style = MaterialTheme.typography.headlineSmall,
        color = Color.White,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text = onboardingState.serverBaseUrl,
        style = MaterialTheme.typography.bodySmall,
        color = Color(0xFFCBD5E1),
      )
      Spacer(Modifier.height(14.dp))

      OnboardingStepIndicator(
        currentStep = currentStep,
        labels = listOf("1. Cuenta", "2. Negocio", "3. Trabajadores"),
      )

      Spacer(Modifier.height(16.dp))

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
          when (currentStep) {
            0 -> {
              var displayName by rememberSaveable { mutableStateOf(configuredOwnerName) }
              var newUsername by rememberSaveable {
                mutableStateOf(
                  if (onboardingState.currentUsername.equals("admin", ignoreCase = true)) "" else onboardingState.currentUsername
                )
              }
              var newPassword by rememberSaveable { mutableStateOf("") }
              var confirmPassword by rememberSaveable { mutableStateOf("") }
              var showPassword by remember { mutableStateOf(false) }
              var localError by remember { mutableStateOf<String?>(null) }

              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = "Acceso inicial detectado (${onboardingState.currentUsername}). Crea tu nuevo usuario administrador y cambia la contraseña inicial 12345678.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.padding(12.dp),
                )
              }

              Text(
                text = "Paso 1: Nuevo Usuario y Contraseña",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
              )

              OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it; localError = null },
                label = { Text("Tu nombre completo") },
                leadingIcon = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("onboarding_display_name"),
              )

              OutlinedTextField(
                value = newUsername,
                onValueChange = { newUsername = it; localError = null },
                label = { Text("Nuevo usuario (ej. carlos)") },
                leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("onboarding_username"),
              )

              OutlinedTextField(
                value = newPassword,
                onValueChange = { newPassword = it; localError = null },
                label = { Text("Nueva contraseña (mín. 8 caracteres)") },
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
                modifier = Modifier.fillMaxWidth().testTag("onboarding_password"),
              )

              OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it; localError = null },
                label = { Text("Confirmar nueva contraseña") },
                leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("onboarding_confirm_password"),
              )

              if (localError != null) {
                Text(
                  text = localError!!,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.error,
                )
              }

              Button(
                onClick = {
                  val cleanUser = newUsername.trim()
                  when {
                    displayName.isBlank() -> localError = "Ingresa tu nombre completo."
                    cleanUser.length < 3 -> localError = "El usuario debe tener al menos 3 caracteres."
                    cleanUser.any { it.isWhitespace() } -> localError = "El usuario no puede tener espacios."
                    newPassword.length < 8 -> localError = "La contraseña debe tener al menos 8 caracteres."
                    newPassword == "12345678" -> localError = "Debes elegir una contraseña distinta a 12345678."
                    newPassword != confirmPassword -> localError = "Las contraseñas no coinciden."
                    else -> {
                      onSubmitAccount(displayName.trim(), cleanUser, newPassword) {
                        configuredOwnerName = displayName.trim()
                        currentStep = 1
                      }
                    }
                  }
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(50.dp)
                  .testTag("onboarding_step1_submit"),
              ) {
                Text("Guardar cuenta y continuar")
              }
            }

            1 -> {
              val initialBiz = remember(onboardingState.businessName) {
                if (onboardingState.businessName.equals("Nexo Contable Pro", ignoreCase = true)) {
                  ""
                } else {
                  onboardingState.businessName
                }
              }
              var businessName by rememberSaveable { mutableStateOf(initialBiz) }
              var ownerName by rememberSaveable {
                mutableStateOf(
                  configuredOwnerName.ifBlank {
                    onboardingState.ownerName.takeUnless {
                      it.equals("Administrador", ignoreCase = true) || it.equals("admin", ignoreCase = true)
                    }.orEmpty()
                  }
                )
              }
              var reportHeaderInfo by rememberSaveable { mutableStateOf("") }
              var selectedCurrency by remember {
                mutableStateOf(
                  SUPPORTED_CURRENCIES.firstOrNull { it.code == onboardingState.currencyCode }
                    ?: SUPPORTED_CURRENCIES.first()
                )
              }
              var currencyExpanded by remember { mutableStateOf(false) }
              var localError by remember { mutableStateOf<String?>(null) }

              Text(
                text = "Paso 2: Nombre del Negocio",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = "Este nombre aparecerá en los tickets, comprobantes PDF y reportes del servidor.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )

              OutlinedTextField(
                value = businessName,
                onValueChange = { businessName = it; localError = null },
                label = { Text("Nombre del negocio") },
                placeholder = { Text("Ej. Tienda La Esquina") },
                leadingIcon = { Icon(Icons.Outlined.Storefront, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("onboarding_business_name"),
              )

              OutlinedTextField(
                value = ownerName,
                onValueChange = { ownerName = it; localError = null },
                label = { Text("Propietario o responsable") },
                leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("onboarding_owner_name"),
              )

              ExposedDropdownMenuBox(
                expanded = currencyExpanded,
                onExpandedChange = { currencyExpanded = !currencyExpanded },
                modifier = Modifier.fillMaxWidth(),
              ) {
                OutlinedTextField(
                  value = selectedCurrency.label,
                  onValueChange = {},
                  readOnly = true,
                  label = { Text("Moneda principal") },
                  trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = currencyExpanded) },
                  modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
                )
                ExposedDropdownMenu(
                  expanded = currencyExpanded,
                  onDismissRequest = { currencyExpanded = false },
                ) {
                  SUPPORTED_CURRENCIES.forEach { option ->
                    DropdownMenuItem(
                      text = { Text(option.label) },
                      onClick = {
                        selectedCurrency = option
                        currencyExpanded = false
                      },
                    )
                  }
                }
              }

              OutlinedTextField(
                value = reportHeaderInfo,
                onValueChange = { reportHeaderInfo = it },
                label = { Text("Dirección o teléfono para recibos (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("onboarding_business_header"),
              )

              if (localError != null) {
                Text(
                  text = localError!!,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.error,
                )
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                OutlinedButton(
                  onClick = { currentStep = 0 },
                  enabled = !isBusy,
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("onboarding_step2_back"),
                ) {
                  Text("Atrás")
                }
                Button(
                  onClick = {
                    when {
                      businessName.isBlank() -> localError = "Ingresa el nombre del negocio."
                      ownerName.isBlank() -> localError = "Ingresa el nombre del propietario."
                      else -> {
                        onSubmitBusiness(
                          businessName.trim(),
                          ownerName.trim(),
                          selectedCurrency.code,
                          selectedCurrency.symbol,
                          reportHeaderInfo.trim(),
                        ) {
                          currentStep = 2
                        }
                      }
                    }
                  },
                  enabled = !isBusy,
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier
                    .weight(1.5f)
                    .height(48.dp)
                    .testTag("onboarding_step2_submit"),
                ) {
                  Text("Guardar y continuar")
                }
              }
            }

            2 -> {
              var workerDisplayName by rememberSaveable { mutableStateOf("") }
              var workerUsername by rememberSaveable { mutableStateOf("") }
              var workerPassword by rememberSaveable { mutableStateOf("") }
              var selectedRole by rememberSaveable { mutableStateOf("SELLER") }
              var selectedStoreIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
              var showWorkerPassword by remember { mutableStateOf(false) }
              var localError by remember { mutableStateOf<String?>(null) }

              val workersList = serverUsers.filter {
                !it.isBootstrap &&
                  !it.username.equals(onboardingState.currentUsername, ignoreCase = true) &&
                  !it.username.equals("admin", ignoreCase = true)
              }

              Text(
                text = "Paso 3: Configurar Trabajadores",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = "Crea las cuentas de tus vendedores, almaceneros o contadores para que inicien sesión desde sus teléfonos.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )

              if (workersList.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Text(
                    text = "Trabajadores registrados (${workersList.size}):",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                  )
                  workersList.forEach { user ->
                    Surface(
                      shape = RoundedCornerShape(10.dp),
                      border = BorderStroke(1.dp, nexo.cardBorder),
                      color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f),
                      modifier = Modifier.fillMaxWidth(),
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        Icon(
                          Icons.Outlined.Person,
                          contentDescription = null,
                          tint = MediumBlue,
                          modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                          Text(
                            text = user.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                          )
                          Text(
                            text = "@${user.username} • ${ServerUiLabels.roleSpanishName(user.role)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                          )
                        }
                      }
                    }
                  }
                }
              }

              Surface(
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, nexo.cardBorder),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(
                  modifier = Modifier.padding(14.dp),
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                      Icons.Outlined.GroupAdd,
                      contentDescription = null,
                      tint = MediumBlue,
                      modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                      text = "Agregar trabajador",
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                    )
                  }

                  OutlinedTextField(
                    value = workerDisplayName,
                    onValueChange = { workerDisplayName = it; localError = null },
                    label = { Text("Nombre del trabajador") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("onboarding_worker_name"),
                  )

                  OutlinedTextField(
                    value = workerUsername,
                    onValueChange = { workerUsername = it; localError = null },
                    label = { Text("Usuario (ej. ana_ventas)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("onboarding_worker_username"),
                  )

                  OutlinedTextField(
                    value = workerPassword,
                    onValueChange = { workerPassword = it; localError = null },
                    label = { Text("Contraseña (mín. 8 caracteres)") },
                    trailingIcon = {
                      IconButton(onClick = { showWorkerPassword = !showWorkerPassword }) {
                        Icon(
                          if (showWorkerPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                          contentDescription = "Mostrar contraseña",
                        )
                      }
                    },
                    visualTransformation = if (showWorkerPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("onboarding_worker_password"),
                  )

                  Text(
                    text = "Rol en el negocio:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    val roleOptions = listOf(
                      "SELLER" to "Vendedor",
                      "WAREHOUSE" to "Almacenero",
                      "ACCOUNTANT" to "Contador",
                      "OWNER" to "Dueño",
                    )
                    roleOptions.forEach { (code, label) ->
                      FilterChip(
                        selected = selectedRole == code,
                        onClick = { selectedRole = code },
                        label = { Text(label) },
                        modifier = Modifier.testTag("onboarding_role_${code.lowercase()}"),
                      )
                    }
                  }

                  if (selectedRole == "SELLER" && stores.isNotEmpty()) {
                    Text(
                      text = "Tiendas asignadas (opcional):",
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                      verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      stores.filter { it.isActive }.forEach { store ->
                        val isPicked = store.id in selectedStoreIds
                        FilterChip(
                          selected = isPicked,
                          onClick = {
                            selectedStoreIds = if (isPicked) selectedStoreIds - store.id else selectedStoreIds + store.id
                          },
                          label = { Text(store.name) },
                        )
                      }
                    }
                  }

                  if (localError != null) {
                    Text(
                      text = localError!!,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.error,
                    )
                  }

                  OutlinedButton(
                    onClick = {
                      val cleanUser = workerUsername.trim()
                      when {
                        workerDisplayName.isBlank() -> localError = "Ingresa el nombre del trabajador."
                        cleanUser.length < 3 -> localError = "El usuario debe tener al menos 3 caracteres."
                        cleanUser.any { it.isWhitespace() } -> localError = "El usuario no puede tener espacios."
                        workerPassword.length < 8 -> localError = "La contraseña debe tener al menos 8 caracteres."
                        else -> {
                          onAddWorker(
                            workerDisplayName.trim(),
                            cleanUser,
                            workerPassword,
                            selectedRole,
                            if (selectedRole == "SELLER") selectedStoreIds.toList() else emptyList(),
                          ) {
                            workerDisplayName = ""
                            workerUsername = ""
                            workerPassword = ""
                            selectedStoreIds = emptySet()
                            localError = null
                          }
                        }
                      }
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(48.dp)
                      .testTag("onboarding_add_worker_button"),
                  ) {
                    Text("Agregar trabajador")
                  }
                }
              }

              HorizontalDivider()

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                OutlinedButton(
                  onClick = { currentStep = 1 },
                  enabled = !isBusy,
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("onboarding_step3_back"),
                ) {
                  Text("Atrás")
                }
                Button(
                  onClick = onFinishOnboarding,
                  enabled = !isBusy,
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier
                    .weight(1.6f)
                    .height(48.dp)
                    .testTag("onboarding_finish_button"),
                ) {
                  Text("Finalizar y entrar")
                }
              }
            }
          }

          TextButton(
            onClick = onLogout,
            enabled = !isBusy,
            modifier = Modifier
              .align(Alignment.CenterHorizontally)
              .testTag("onboarding_logout_button"),
          ) {
            Text("Cerrar sesión o cambiar servidor")
          }
        }
      }
    }
  }
}

@Composable
private fun OnboardingStepIndicator(
  currentStep: Int,
  labels: List<String>,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    labels.forEachIndexed { idx, label ->
      val isCompleted = idx < currentStep
      val isCurrent = idx == currentStep
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = when {
          isCurrent -> MaterialTheme.colorScheme.primary
          isCompleted -> Color(0xFF16A34A)
          else -> Color.White.copy(alpha = 0.16f)
        },
        modifier = Modifier.weight(1f),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          if (isCompleted) {
            Box(
              modifier = Modifier
                .size(16.dp)
                .background(Color.White.copy(alpha = 0.25f), CircleShape),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(12.dp),
              )
            }
            Spacer(Modifier.width(4.dp))
          }
          Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
          )
        }
      }
    }
  }
}

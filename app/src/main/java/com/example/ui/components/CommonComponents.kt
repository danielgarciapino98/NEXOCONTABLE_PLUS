package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.request.ImageRequest
import com.example.R
import com.example.data.remote.ServerStoreDto
import com.example.ui.theme.LocalNexoColors
import kotlin.math.abs

@Composable
fun NexoLogoImage(
  size: Dp = 44.dp,
  modifier: Modifier = Modifier,
) {
  Image(
    painter = painterResource(id = R.drawable.ic_launcher_logo),
    contentDescription = stringResource(id = R.string.logo_description),
    contentScale = ContentScale.Fit,
    modifier = modifier
      .size(size)
      .clip(RoundedCornerShape(12.dp)),
  )
}

@Composable
fun rememberNexoImageRequest(
  pathOrUrl: String?,
  serverBaseUrl: String = "",
  authToken: String = "",
  sizePx: Int = 256,
): ImageRequest? {
  val context = LocalContext.current
  return remember(pathOrUrl, serverBaseUrl, authToken, sizePx, context) {
    val raw = pathOrUrl?.trim().orEmpty()
    if (raw.isEmpty()) {
      null
    } else if (raw.startsWith("data:image", ignoreCase = true)) {
      val b64 = raw.substringAfter(",", "").trim()
      val bytes = if (b64.isNotEmpty()) {
        runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT) }.getOrNull()
      } else {
        null
      }
      if (bytes != null && bytes.isNotEmpty()) {
        ImageRequest.Builder(context)
          .data(bytes)
          .size(sizePx)
          .crossfade(false)
          .build()
      } else {
        null
      }
    } else {
      val localFile = java.io.File(raw)
      if (localFile.exists() && localFile.isFile) {
        ImageRequest.Builder(context)
          .data(localFile)
          .size(sizePx)
          .crossfade(false)
          .build()
      } else {
        val resolvedUrl = com.example.data.remote.ServerJsonParser.resolveMediaUrl(serverBaseUrl, raw)
        if (!resolvedUrl.isNullOrBlank() && (resolvedUrl.startsWith("http://", ignoreCase = true) || resolvedUrl.startsWith("https://", ignoreCase = true))) {
          val builder = ImageRequest.Builder(context)
            .data(resolvedUrl)
            .size(sizePx)
            .crossfade(false)
          val cleanBase = serverBaseUrl.trim().trimEnd('/')
          if (authToken.isNotBlank() && (cleanBase.isEmpty() || resolvedUrl.startsWith(cleanBase, ignoreCase = true))) {
            builder.addHeader("Authorization", "Bearer $authToken")
          }
          builder.build()
        } else {
          null
        }
      }
    }
  }
}

@Composable
fun ProductThumbnail(
  imagePath: String?,
  contentDescription: String,
  size: Dp = 48.dp,
  modifier: Modifier = Modifier,
  serverBaseUrl: String = "",
  authToken: String = "",
) {
  val pxSize = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(96) }
  val request = rememberNexoImageRequest(
    pathOrUrl = imagePath,
    serverBaseUrl = serverBaseUrl,
    authToken = authToken,
    sizePx = pxSize,
  )
  Box(
    modifier = modifier
      .size(size)
      .clip(RoundedCornerShape(10.dp))
      .background(MaterialTheme.colorScheme.surfaceVariant),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      imageVector = Icons.Outlined.Inventory2,
      contentDescription = if (request == null) contentDescription else null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(size * 0.48f),
    )
    if (request != null) {
      coil.compose.AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize(),
      )
    }
  }
}

@Composable
fun KpiCard(
  title: String,
  value: String,
  subtitle: String? = null,
  icon: ImageVector,
  accentColor: Color,
  containerColor: Color = MaterialTheme.colorScheme.surface,
  modifier: Modifier = Modifier,
) {
  val nexo = LocalNexoColors.current
  Card(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = containerColor),
    border = BorderStroke(1.dp, nexo.cardBorder),
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Box(
          modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(accentColor.copy(alpha = 0.14f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = icon,
            contentDescription = title,
            tint = accentColor,
            modifier = Modifier.size(16.dp),
          )
        }
      }
      AutoShrinkSingleLineText(
        text = value,
        style = MaterialTheme.typography.titleLarge,
        color = accentColor,
        fontWeight = FontWeight.Bold,
        minFontSize = 10.sp,
      )
      if (!subtitle.isNullOrBlank()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
fun AutoShrinkSingleLineText(
  text: String,
  style: TextStyle,
  color: Color,
  fontWeight: FontWeight? = style.fontWeight,
  textAlign: TextAlign? = null,
  minFontSize: TextUnit = 10.sp,
  modifier: Modifier = Modifier,
) {
  val baseFontSize = if (style.fontSize != TextUnit.Unspecified) style.fontSize else 16.sp
  val textMeasurer = rememberTextMeasurer()
  BoxWithConstraints(modifier = modifier) {
    val maxWidthPx = constraints.maxWidth
    val fittedFontSize = remember(text, style, fontWeight, baseFontSize, minFontSize, maxWidthPx) {
      if (!constraints.hasBoundedWidth || maxWidthPx <= 0 || text.isEmpty()) {
        baseFontSize
      } else {
        var sizeSp = baseFontSize.value
        val minSp = minFontSize.value.coerceAtMost(sizeSp)
        while (sizeSp > minSp) {
          val measured = textMeasurer.measure(
            text = AnnotatedString(text),
            style = style.copy(fontSize = sizeSp.sp, fontWeight = fontWeight),
            maxLines = 1,
            softWrap = false,
          )
          if (measured.size.width <= maxWidthPx) break
          sizeSp = (sizeSp * 0.90f).coerceAtLeast(minSp)
        }
        sizeSp.sp
      }
    }
    Text(
      text = text,
      style = style.copy(fontSize = fittedFontSize),
      color = color,
      fontWeight = fontWeight,
      textAlign = textAlign,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
      modifier = if (textAlign != null) Modifier.fillMaxWidth() else Modifier,
    )
  }
}

@Composable
fun StatusPill(
  text: String,
  color: Color,
  containerColor: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(50),
    color = containerColor,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      color = color,
      fontWeight = FontWeight.SemiBold,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}

data class BarChartDatum(
  val label: String,
  val value: Long,
  val color: Color,
  val formattedValue: String,
)

@Composable
fun NativeBarChart(
  title: String,
  data: List<BarChartDatum>,
  modifier: Modifier = Modifier,
) {
  val nexo = LocalNexoColors.current
  val gridColor = MaterialTheme.colorScheme.outlineVariant
  Card(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, nexo.cardBorder),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(Modifier.height(14.dp))
      if (data.isEmpty() || data.all { it.value == 0L }) {
        Text(
          text = "Sin movimientos registrados en este período para graficar.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 20.dp),
        )
      } else {
        val maxVal = data.maxOf { abs(it.value) }.coerceAtLeast(1L)
        Canvas(
          modifier = Modifier
            .fillMaxWidth()
            .height(140.dp),
        ) {
          val h = size.height
          val w = size.width
          // Subtle horizontal grid lines
          for (i in 0..3) {
            val y = h * (i / 3f)
            drawLine(
              color = gridColor,
              start = Offset(0f, y),
              end = Offset(w, y),
              strokeWidth = 1.dp.toPx(),
            )
          }
          val slotW = w / data.size
          val barW = (slotW * 0.48f).coerceAtMost(44.dp.toPx())
          data.forEachIndexed { index, item ->
            val ratio = (abs(item.value).toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
            val barH = (ratio * (h - 10.dp.toPx())).coerceAtLeast(6.dp.toPx())
            val left = slotW * index + (slotW - barW) / 2f
            drawRoundRect(
              color = item.color,
              topLeft = Offset(left, h - barH),
              size = Size(barW, barH),
              cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
          }
        }
        Spacer(Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
          data.forEach { item ->
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              modifier = Modifier.weight(1f),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                  modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(item.color),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                  text = item.label,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Text(
                text = item.formattedValue,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }
  }
}

data class DonutSegment(
  val label: String,
  val value: Long,
  val color: Color,
  val formattedValue: String,
)

@Composable
fun NativeDonutBreakdownCard(
  title: String,
  segments: List<DonutSegment>,
  modifier: Modifier = Modifier,
) {
  val nexo = LocalNexoColors.current
  val total = segments.sumOf { abs(it.value) }
  Card(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, nexo.cardBorder),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(Modifier.height(12.dp))
      if (total == 0L || segments.isEmpty()) {
        Text(
          text = "Sin datos registrados en este período.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Canvas(modifier = Modifier.size(96.dp)) {
            val strokeW = 16.dp.toPx()
            var startAngle = -90f
            segments.forEach { seg ->
              val sweep = (abs(seg.value).toFloat() / total.toFloat()) * 360f
              if (sweep > 0.5f) {
                drawArc(
                  color = seg.color,
                  startAngle = startAngle,
                  sweepAngle = (sweep - 2f).coerceAtLeast(1f),
                  useCenter = false,
                  style = Stroke(width = strokeW, cap = StrokeCap.Butt),
                )
              }
              startAngle += sweep
            }
          }
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            segments.take(5).forEach { seg ->
              val pct = ((abs(seg.value).toDouble() / total.toDouble()) * 100.0).toInt()
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.weight(1f),
                ) {
                  Box(
                    modifier = Modifier
                      .size(9.dp)
                      .clip(CircleShape)
                      .background(seg.color),
                  )
                  Spacer(Modifier.width(6.dp))
                  Text(
                    text = "${seg.label} ($pct%)",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                  text = seg.formattedValue,
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun EmptyStateCard(
  icon: ImageVector,
  title: String,
  description: String,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(36.dp),
      )
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun AdminAuthDialog(
  title: String,
  description: String,
  errorText: String?,
  onDismiss: () -> Unit,
  onConfirmPassword: (String) -> Unit,
) {
  var password by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
    title = { Text(title, style = MaterialTheme.typography.titleMedium) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(description, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
          value = password,
          onValueChange = { password = it },
          label = { Text("Contraseña o PIN administrador") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          isError = errorText != null,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_auth_password_input"),
        )
        if (errorText != null) {
          Text(
            text = errorText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirmPassword(password) },
        modifier = Modifier.testTag("admin_auth_confirm_button"),
      ) {
        Text("Autorizar")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancelar")
      }
    },
  )
}

/** Botón X para limpiar campos de texto y barras de búsqueda. */
@Composable
fun ClearTextButton(
  value: String,
  onClear: () -> Unit,
) {
  if (value.isNotEmpty()) {
    IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
      Icon(
        imageVector = Icons.Outlined.Close,
        contentDescription = "Limpiar",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun UserAvatar(
  avatarUrl: String?,
  serverBaseUrl: String,
  displayName: String,
  size: Dp = 40.dp,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val pxSize = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(80) }
  val resolvedUrl = remember(avatarUrl, serverBaseUrl) {
    val clean = avatarUrl?.trim().orEmpty()
    when {
      clean.isEmpty() || clean == "null" -> null
      clean.startsWith("http://", ignoreCase = true) ||
        clean.startsWith("https://", ignoreCase = true) -> clean
      serverBaseUrl.isBlank() -> null
      else -> "${serverBaseUrl.trimEnd('/')}/${clean.trimStart('/')}"
    }
  }
  val initials = remember(displayName) {
    displayName.trim()
      .split(Regex("\\s+"))
      .filter { it.isNotEmpty() }
      .take(2)
      .joinToString("") { it.first().uppercaseChar().toString() }
      .ifEmpty { "U" }
  }
  val request = remember(resolvedUrl, pxSize, context) {
    resolvedUrl?.let {
      ImageRequest.Builder(context)
        .data(it)
        .size(pxSize)
        .crossfade(false)
        .build()
    }
  }
  Box(
    modifier = modifier
      .size(size)
      .clip(CircleShape)
      .background(MaterialTheme.colorScheme.primaryContainer),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = initials,
      style = MaterialTheme.typography.labelLarge,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onPrimaryContainer,
      maxLines = 1,
    )
    if (request != null) {
      coil.compose.AsyncImage(
        model = request,
        contentDescription = "Foto de perfil de $displayName",
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize(),
      )
    }
  }
}

@Composable
fun StoreSelectorChips(
  stores: List<ServerStoreDto>,
  activeStoreId: Long?,
  onSelectStore: (Long) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (stores.isEmpty()) return
  Row(
    modifier = modifier
      .fillMaxWidth()
      .horizontalScroll(rememberScrollState()),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    stores.forEach { store ->
      val selected = store.id == activeStoreId
      FilterChip(
        selected = selected,
        onClick = { onSelectStore(store.id) },
        leadingIcon = {
          Icon(
            Icons.Outlined.Storefront,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
        },
        label = {
          Text(
            text = store.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        },
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("store_chip_${store.id}"),
      )
    }
  }
}

fun hasBluetoothPrintPermission(context: Context): Boolean {
  return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
      PackageManager.PERMISSION_GRANTED
  } else {
    true
  }
}

fun bluetoothPrintPermissions(): Array<String> {
  return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    arrayOf(
      Manifest.permission.BLUETOOTH_CONNECT,
      Manifest.permission.BLUETOOTH_SCAN,
    )
  } else {
    emptyArray()
  }
}

fun openAppPermissionSettings(context: Context) {
  val intent = Intent(
    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
    Uri.fromParts("package", context.packageName, null),
  ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  runCatching { context.startActivity(intent) }
}

class BluetoothPrintController(
  val hasPermission: Boolean,
  val requestOrRun: (action: () -> Unit) -> Unit,
  val openSettings: () -> Unit,
)

@Composable
fun rememberBluetoothPrintController(
  onPermissionDenied: (permanentlyDenied: Boolean) -> Unit = {},
): BluetoothPrintController {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var hasPermission by remember { mutableStateOf(hasBluetoothPrintPermission(context)) }
  var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

  DisposableEffect(lifecycleOwner, context) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        hasPermission = hasBluetoothPrintPermission(context)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val launcher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions(),
  ) { grants ->
    val granted = hasBluetoothPrintPermission(context) ||
      (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        grants[Manifest.permission.BLUETOOTH_CONNECT] == true)
    hasPermission = granted
    val action = pendingAction
    pendingAction = null
    if (granted) {
      action?.invoke()
    } else {
      val permanentlyDenied = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context as? Activity)?.let { act ->
          !ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.BLUETOOTH_CONNECT)
        } ?: false
      } else {
        false
      }
      onPermissionDenied(permanentlyDenied)
    }
  }

  return remember(hasPermission, context) {
    BluetoothPrintController(
      hasPermission = hasPermission,
      requestOrRun = { action ->
        val current = hasBluetoothPrintPermission(context)
        hasPermission = current
        if (current || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
          action()
        } else {
          pendingAction = action
          launcher.launch(bluetoothPrintPermissions())
        }
      },
      openSettings = { openAppPermissionSettings(context) },
    )
  }
}

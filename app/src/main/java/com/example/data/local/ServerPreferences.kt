package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.remote.PendingSyncOperation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.serverDataStore by preferencesDataStore(name = "nexo_server_prefs")

data class ServerSessionConfig(
  val serverBaseUrl: String = "",
  val authToken: String = "",
  val userId: Long = 0L,
  val username: String = "",
  val displayName: String = "",
  val userRole: String = "",
  val permissions: List<String> = emptyList(),
  val avatarUrl: String = "",
  val assignedStoreIds: List<Long> = emptyList(),
  val activeStoreId: Long? = null,
  val lastSyncMs: Long = 0L,
  val activeShiftId: Long? = null,
  val activeRegisterId: Long? = null,
  val activeShiftOpenedAt: Long = 0L,
  val activeShiftOpeningCashCents: Long = 0L,
  val pendingInitialSetup: Boolean = false,
  val completedSetupUrls: Set<String> = emptySet(),
) {
  val isPaired: Boolean get() = serverBaseUrl.isNotBlank()
  val isAuthenticated: Boolean get() = isPaired && authToken.isNotBlank() && username.isNotBlank()
  fun isSetupCompletedFor(url: String): Boolean {
    val clean = url.trim().trimEnd('/')
    return clean.isNotBlank() && clean in completedSetupUrls
  }
}

class ServerPreferences(private val context: Context) {
  private val keyServerUrl = stringPreferencesKey("server_base_url")
  private val keyAuthToken = stringPreferencesKey("auth_token")
  private val keyUserId = longPreferencesKey("user_id")
  private val keyUsername = stringPreferencesKey("username")
  private val keyDisplayName = stringPreferencesKey("display_name")
  private val keyUserRole = stringPreferencesKey("user_role")
  private val keyPermissionsJson = stringPreferencesKey("permissions_json")
  private val keyAvatarUrl = stringPreferencesKey("user_avatar_url")
  private val keyAssignedStoreIdsJson = stringPreferencesKey("assigned_store_ids_json")
  private val keyActiveStoreId = longPreferencesKey("active_store_id")
  private val keyLastSyncMs = longPreferencesKey("last_sync_ms")
  private val keyActiveShiftId = longPreferencesKey("active_shift_id")
  private val keyActiveRegisterId = longPreferencesKey("active_register_id")
  private val keyActiveShiftOpenedAt = longPreferencesKey("active_shift_opened_at")
  private val keyActiveShiftOpeningCash = longPreferencesKey("active_shift_opening_cash")
  private val keyDeviceId = stringPreferencesKey("device_id")
  private val keyPendingOpsJson = stringPreferencesKey("pending_sync_ops_json")
  private val keyPendingInitialSetup = booleanPreferencesKey("pending_initial_setup")
  private val keyCompletedSetupUrlsJson = stringPreferencesKey("completed_setup_urls_json")

  val configFlow: Flow<ServerSessionConfig> = context.serverDataStore.data.map { prefs ->
    val perms = runCatching {
      val arr = JSONArray(prefs[keyPermissionsJson] ?: "[]")
      buildList {
        for (i in 0 until arr.length()) {
          val p = arr.optString(i)
          if (p.isNotBlank()) add(p)
        }
      }
    }.getOrDefault(emptyList())
    val storeIds = runCatching {
      val arr = JSONArray(prefs[keyAssignedStoreIdsJson] ?: "[]")
      buildList {
        for (i in 0 until arr.length()) {
          val id = arr.optLong(i, 0L)
          if (id > 0L) add(id)
        }
      }
    }.getOrDefault(emptyList())
    val completedUrls = runCatching {
      val arr = JSONArray(prefs[keyCompletedSetupUrlsJson] ?: "[]")
      buildSet {
        for (i in 0 until arr.length()) {
          val u = arr.optString(i).trim().trimEnd('/')
          if (u.isNotBlank()) add(u)
        }
      }
    }.getOrDefault(emptySet())
    val shiftId = (prefs[keyActiveShiftId] ?: 0L).takeIf { it > 0L }
    val regId = (prefs[keyActiveRegisterId] ?: 0L).takeIf { it > 0L }
    val activeStId = (prefs[keyActiveStoreId] ?: 0L).takeIf { it > 0L } ?: regId
    ServerSessionConfig(
      serverBaseUrl = prefs[keyServerUrl].orEmpty(),
      authToken = prefs[keyAuthToken].orEmpty(),
      userId = prefs[keyUserId] ?: 0L,
      username = prefs[keyUsername].orEmpty(),
      displayName = prefs[keyDisplayName].orEmpty(),
      userRole = prefs[keyUserRole].orEmpty(),
      permissions = perms,
      avatarUrl = prefs[keyAvatarUrl].orEmpty(),
      assignedStoreIds = storeIds,
      activeStoreId = activeStId,
      lastSyncMs = prefs[keyLastSyncMs] ?: 0L,
      activeShiftId = shiftId,
      activeRegisterId = regId,
      activeShiftOpenedAt = prefs[keyActiveShiftOpenedAt] ?: 0L,
      activeShiftOpeningCashCents = prefs[keyActiveShiftOpeningCash] ?: 0L,
      pendingInitialSetup = prefs[keyPendingInitialSetup] ?: false,
      completedSetupUrls = completedUrls,
    )
  }

  val pendingOperationsFlow: Flow<List<PendingSyncOperation>> = context.serverDataStore.data.map { prefs ->
    parsePendingOps(prefs[keyPendingOpsJson])
  }

  suspend fun getConfig(): ServerSessionConfig = configFlow.first()

  suspend fun getOrCreateDeviceId(): String {
    val existing = context.serverDataStore.data.first()[keyDeviceId]
    if (!existing.isNullOrBlank()) return existing
    val generated = "android-" + UUID.randomUUID().toString()
    context.serverDataStore.edit { it[keyDeviceId] = generated }
    return generated
  }

  suspend fun setServerBaseUrl(baseUrl: String) {
    context.serverDataStore.edit { prefs ->
      prefs[keyServerUrl] = baseUrl.trim().trimEnd('/')
    }
  }

  suspend fun setPendingInitialSetup(pending: Boolean) {
    context.serverDataStore.edit { prefs ->
      prefs[keyPendingInitialSetup] = pending
    }
  }

  suspend fun markServerSetupCompleted(baseUrl: String) {
    val clean = baseUrl.trim().trimEnd('/')
    context.serverDataStore.edit { prefs ->
      prefs[keyPendingInitialSetup] = false
      if (clean.isNotBlank()) {
        val current = runCatching {
          val arr = JSONArray(prefs[keyCompletedSetupUrlsJson] ?: "[]")
          buildSet {
            for (i in 0 until arr.length()) {
              val item = arr.optString(i).trim().trimEnd('/')
              if (item.isNotBlank()) add(item)
            }
          }
        }.getOrDefault(emptySet())
        val updated = current + clean
        prefs[keyCompletedSetupUrlsJson] = JSONArray().apply { updated.forEach { put(it) } }.toString()
      }
    }
  }

  suspend fun saveAuthSession(
    token: String,
    userId: Long,
    username: String,
    displayName: String,
    role: String,
    permissions: List<String>,
    avatarUrl: String? = null,
    assignedStoreIds: List<Long> = emptyList(),
  ) {
    val permsJson = JSONArray().apply { permissions.forEach { put(it) } }.toString()
    val storesJson = JSONArray().apply { assignedStoreIds.forEach { put(it) } }.toString()
    context.serverDataStore.edit { prefs ->
      val prevUsername = prefs[keyUsername].orEmpty()
      prefs[keyAuthToken] = token
      prefs[keyUserId] = userId
      prefs[keyUsername] = username
      prefs[keyDisplayName] = displayName
      prefs[keyUserRole] = role
      prefs[keyPermissionsJson] = permsJson
      if (avatarUrl != null) prefs[keyAvatarUrl] = avatarUrl else prefs.remove(keyAvatarUrl)
      prefs[keyAssignedStoreIdsJson] = storesJson
      if (!prevUsername.equals(username, ignoreCase = true)) {
        prefs.remove(keyActiveShiftId)
        prefs.remove(keyActiveRegisterId)
        prefs.remove(keyActiveShiftOpenedAt)
        prefs.remove(keyActiveShiftOpeningCash)
        if (assignedStoreIds.isNotEmpty()) {
          prefs[keyActiveStoreId] = assignedStoreIds.first()
        } else {
          prefs.remove(keyActiveStoreId)
        }
        prefs[keyLastSyncMs] = 0L
      } else if ((prefs[keyActiveStoreId] ?: 0L) <= 0L && assignedStoreIds.isNotEmpty()) {
        prefs[keyActiveStoreId] = assignedStoreIds.first()
      }
    }
  }

  suspend fun setActiveStoreId(storeId: Long?) {
    context.serverDataStore.edit { prefs ->
      if (storeId == null || storeId <= 0L) {
        prefs.remove(keyActiveStoreId)
      } else {
        prefs[keyActiveStoreId] = storeId
      }
    }
  }

  suspend fun setLastSyncMs(timestampMs: Long) {
    context.serverDataStore.edit { prefs ->
      prefs[keyLastSyncMs] = timestampMs
    }
  }

  suspend fun saveActiveShift(
    shiftId: Long?,
    registerId: Long?,
    openedAt: Long = System.currentTimeMillis(),
    openingCashCents: Long = 0L,
  ) {
    context.serverDataStore.edit { prefs ->
      if (shiftId == null || shiftId <= 0L) {
        prefs.remove(keyActiveShiftId)
        prefs.remove(keyActiveRegisterId)
        prefs.remove(keyActiveShiftOpenedAt)
        prefs.remove(keyActiveShiftOpeningCash)
      } else {
        prefs[keyActiveShiftId] = shiftId
        if (registerId != null && registerId > 0L) {
          prefs[keyActiveRegisterId] = registerId
          prefs[keyActiveStoreId] = registerId
        } else {
          prefs.remove(keyActiveRegisterId)
        }
        prefs[keyActiveShiftOpenedAt] = openedAt
        prefs[keyActiveShiftOpeningCash] = openingCashCents
      }
    }
  }

  suspend fun clearAuthSession() {
    context.serverDataStore.edit { prefs ->
      prefs.remove(keyAuthToken)
      prefs.remove(keyUserId)
      prefs.remove(keyUsername)
      prefs.remove(keyDisplayName)
      prefs.remove(keyUserRole)
      prefs.remove(keyPermissionsJson)
      prefs.remove(keyAvatarUrl)
      prefs.remove(keyAssignedStoreIdsJson)
      prefs.remove(keyActiveStoreId)
      prefs.remove(keyActiveShiftId)
      prefs.remove(keyActiveRegisterId)
      prefs.remove(keyActiveShiftOpenedAt)
      prefs.remove(keyActiveShiftOpeningCash)
      prefs.remove(keyPendingInitialSetup)
    }
  }

  suspend fun disconnectServer() {
    context.serverDataStore.edit { prefs ->
      prefs.remove(keyServerUrl)
      prefs.remove(keyAuthToken)
      prefs.remove(keyUserId)
      prefs.remove(keyUsername)
      prefs.remove(keyDisplayName)
      prefs.remove(keyUserRole)
      prefs.remove(keyPermissionsJson)
      prefs.remove(keyAvatarUrl)
      prefs.remove(keyAssignedStoreIdsJson)
      prefs.remove(keyActiveStoreId)
      prefs.remove(keyLastSyncMs)
      prefs.remove(keyActiveShiftId)
      prefs.remove(keyActiveRegisterId)
      prefs.remove(keyActiveShiftOpenedAt)
      prefs.remove(keyActiveShiftOpeningCash)
      prefs.remove(keyPendingOpsJson)
      prefs.remove(keyPendingInitialSetup)
    }
  }

  suspend fun enqueuePendingOperation(op: PendingSyncOperation) {
    context.serverDataStore.edit { prefs ->
      val list = parsePendingOps(prefs[keyPendingOpsJson]).toMutableList()
      if (list.none { it.operationId == op.operationId }) {
        list.add(op)
        prefs[keyPendingOpsJson] = serializePendingOps(list)
      }
    }
  }

  suspend fun removePendingOperation(operationId: String) {
    context.serverDataStore.edit { prefs ->
      val list = parsePendingOps(prefs[keyPendingOpsJson]).filterNot { it.operationId == operationId }
      prefs[keyPendingOpsJson] = serializePendingOps(list)
    }
  }

  suspend fun getPendingOperations(): List<PendingSyncOperation> = pendingOperationsFlow.first()

  private fun parsePendingOps(raw: String?): List<PendingSyncOperation> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val o = arr.getJSONObject(i)
          add(
            PendingSyncOperation(
              operationId = o.getString("operationId"),
              operationType = o.getString("operationType"),
              payloadJson = o.getString("payloadJson"),
              createdAt = o.optLong("createdAt", 0L),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun serializePendingOps(list: List<PendingSyncOperation>): String {
    return JSONArray().apply {
      list.forEach { op ->
        put(
          JSONObject().apply {
            put("operationId", op.operationId)
            put("operationType", op.operationType)
            put("payloadJson", op.payloadJson)
            put("createdAt", op.createdAt)
          }
        )
      }
    }.toString()
  }
}

package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.data.repository.CashAuditSnapshot
import com.example.data.repository.InventoryAuditDraftLine
import com.example.ui.NexoAppState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditsScreen(
  state: NexoAppState,
  isBusy: Boolean,
  initialTab: Int = 0,
  onBack: () -> Unit,
  onComputeCashSnapshot: () -> CashAuditSnapshot,
  onSaveCashDenomination: (existingId: Long?, currencyCode: String, valueCents: Long, label: String, isCoin: Boolean, onDone: () -> Unit) -> Unit,
  onDeleteCashDenomination: (Long) -> Unit,
  onSaveCashAudit: (snapshot: CashAuditSnapshot, countedCashCents: Long, breakdownJson: String, notes: String, onDone: () -> Unit) -> Unit,
  onBuildInventoryAuditDraft: () -> List<InventoryAuditDraftLine>,
  onSaveInventoryAudit: (lines: List<InventoryAuditDraftLine>, applyAdjustments: Boolean, notes: String, onDone: () -> Unit) -> Unit,
  onSaveQrImageUri: (Uri, (String) -> Unit) -> Unit,
  onSavePaymentAccount: (
    existingId: Long?,
    holderName: String,
    bankName: String,
    accountOrCardNumber: String,
    phoneNumber: String,
    currencyCode: String,
    qrImagePath: String?,
    supportsTransfer: Boolean,
    supportsTransfermovil: Boolean,
    keepExistingQrWhenNull: Boolean,
    onDone: () -> Unit,
  ) -> Unit,
  onDeletePaymentAccount: (Long) -> Unit,
) {
  BackHandler(onBack = onBack)

  Scaffold(
    contentWindowInsets = WindowInsets(0),
    topBar = {
      TopAppBar(
        title = { Text("Tarjetas Transfermóvil y QR") },
        windowInsets = WindowInsets(0),
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("audits_back_button")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Volver")
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      PaymentAccountsTab(
        state = state,
        isBusy = isBusy,
        onSaveQrImageUri = onSaveQrImageUri,
        onSavePaymentAccount = onSavePaymentAccount,
        onDeletePaymentAccount = onDeletePaymentAccount,
      )
    }
  }
}

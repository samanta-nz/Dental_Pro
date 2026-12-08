package com.example.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.ui.DentalViewModel
import com.example.util.BankSmsEngine

@Composable
fun BankSmsParserDialogImpl(
    viewModel: DentalViewModel,
    isPersian: Boolean = true,
    initialSmsText: String? = null,
    onDismiss: () -> Unit
) {
    var text by rememberSaveable(initialSmsText) { mutableStateOf(initialSmsText.orEmpty()) }
    var review by remember(initialSmsText) { mutableStateOf<BankSmsTxnInfo?>(null) }
    var showInvalid by remember { mutableStateOf(false) }
    val info = review
    if (info != null) {
        BankSmsTransactionDialog(viewModel, isPersian, info, onDismiss)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isPersian) "پیامک بانکی" else "Bank SMS") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; showInvalid = false },
                label = { Text(if (isPersian) "متن پیامک" else "Message text") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 8,
                isError = showInvalid,
                supportingText = {
                    if (showInvalid) Text(if (isPersian) "مبلغ یا نوع تراکنش مشخص نیست" else "The amount or transaction type is unclear")
                }
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = {
                    val candidate = BankSmsEngine.evaluateSms(text)
                    if (candidate == null) {
                        showInvalid = true
                    } else {
                        review = BankSmsTxnInfo(
                            bankName = candidate.bankName,
                            type = candidate.transactionType,
                            amountTomans = candidate.amountTomans,
                            dateStr = candidate.dateStr,
                            timeStr = candidate.timeStr,
                            accountNumberRaw = candidate.accountNumberRaw,
                            rawText = candidate.rawSms,
                            score = candidate.score
                        )
                    }
                }
            ) { Text(if (isPersian) "بررسی و تخصیص" else "Review and allocate") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isPersian) "انصراف" else "Cancel") } }
    )
}

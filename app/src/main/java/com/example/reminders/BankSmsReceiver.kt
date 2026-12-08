package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.example.data.AppDatabase
import com.example.data.DentalRepository
import com.example.data.enqueueBankSms
import com.example.data.toQueueRow
import com.example.util.BankSmsEngine
import com.example.util.BankSmsPatternCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BankSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val pendingResult = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
                val first = messages.firstOrNull() ?: return@launch
                val sender = first.originatingAddress.orEmpty()
                if (messages.any { it.originatingAddress.orEmpty() != sender }) return@launch
                val text = messages.joinToString("") { it.displayMessageBody.orEmpty() }
                val prefs = app.getSharedPreferences("dental_pro_prefs", Context.MODE_PRIVATE)
                val wrongFormats = prefs.getStringSet("bank_sms_wrong_formats", emptySet()).orEmpty()
                if (wrongFormats.any { it.substringAfter("|", it) == bankSmsFormatKey(text) }) return@launch
                val candidate = BankSmsEngine.evaluateSms(
                    text, sender, first.timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    BankSmsPatternCatalog.load(app), requireBank = true
                ) ?: return@launch
                val db = AppDatabase.getDatabase(app)
                val queued = DentalRepository(db).enqueueBankSms(db.unregisteredBankSmsDao(), candidate.toQueueRow())
                if (queued.inserted) showBankSmsNotification(app, queued.row.id)
            } catch (e: Exception) {
                Log.e("BankSmsReceiver", "Could not queue bank SMS", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

internal fun bankSmsFormatKey(text: String): String = text
    .replace(Regex("[۰-۹0-9]"), "#")
    .replace(Regex("""\s+"""), " ").trim().take(500)

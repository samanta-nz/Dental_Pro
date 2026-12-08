package com.example.data

import com.example.util.PatternCheckCandidate
import com.example.util.normalizeBankSmsText
import java.security.MessageDigest

internal data class QueuedBankSms(val row: UnregisteredBankSms, val inserted: Boolean)

internal fun bankSmsNativeId(content: String, date: String, time: String): String {
    val canonical = listOf(date, time, normalizeBankSmsText(content)).joinToString("\u0000")
    val hash = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
    return "sms_" + hash.joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

internal fun legacyBankSmsIds(sms: UnregisteredBankSms): List<String> {
    val hash = "${sms.content}|${sms.amountTomans}|${sms.dateStr}|${sms.timeStr}".hashCode()
    return listOf("live_$hash", "auto_$hash", "manual_$hash")
}

internal fun PatternCheckCandidate.toQueueRow() = UnregisteredBankSms(
    smsNativeId = bankSmsNativeId(rawSms, dateStr, timeStr),
    sender = sender,
    content = rawSms,
    bankNameGuess = bankName,
    type = transactionType,
    amountTomans = amountTomans,
    accountNumberRaw = accountNumberRaw,
    dateStr = dateStr,
    timeStr = timeStr,
    score = score
)

internal suspend fun DentalRepository.enqueueBankSms(
    dao: UnregisteredBankSmsDao,
    row: UnregisteredBankSms,
    restoreIgnored: Boolean = false
): QueuedBankSms = inTransaction {
    val existing = dao.getByNativeId(row.smsNativeId)
        ?: legacyBankSmsIds(row).firstNotNullOfOrNull { id ->
            dao.getByNativeId(id)?.takeIf { it.content == row.content }
        }
    if (existing == null) {
        val id = upsertUnregisteredBankSms(row)
        QueuedBankSms(row.copy(id = id), inserted = true)
    } else {
        if (restoreIgnored && existing.status == "IGNORED" && !existing.isDeleted) {
            upsertUnregisteredBankSms(existing.copy(status = "PENDING"))
        }
        QueuedBankSms(existing, inserted = false)
    }
}

package com.example.util

import com.example.data.isCashFund
import com.example.data.BankAccount

/** Returns a suggestion only when one eligible account matches the digits in the SMS. */
internal fun matchBankSmsAccount(raw: String, accounts: List<BankAccount>): BankAccount? {
    val pattern = SmsNormalizer.toEnglishDigits(raw)
        .filter { it in '0'..'9' || it in "*Xx•" }
    val digits = pattern.filter { it in '0'..'9' }
    if (digits.length < 4) return null
    val masked = pattern != digits
    val matches = accounts.filter { account ->
        !account.isDeleted && !account.isCashFund &&
            listOf(account.accountNumber, account.cardNumber).any { value ->
                val number = SmsNormalizer.toEnglishDigits(value).filter { it in '0'..'9' }
                if (!masked) {
                    number == digits || (digits.length == 4 && number.endsWith(digits))
                } else {
                    val spans = pattern.split(Regex("""[*Xx•]+"""))
                    val expression = spans.joinToString("[0-9]+") { Regex.escape(it) }
                    number.matches(Regex(expression))
                }
            }
    }
    return matches.singleOrNull()
}

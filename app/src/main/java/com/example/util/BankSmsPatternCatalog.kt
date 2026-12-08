package com.example.util

import android.content.Context
import android.util.Log
import org.json.JSONArray
import java.util.Locale

/** The bundled rules suggest fields for review. Only rules with an unambiguous amount can match. */
internal class BankSmsPatternCatalog(json: String) {
    private val source = JSONArray(json)
    private val banks = (0 until source.length()).map { index ->
        val bank = source.getJSONObject(index)
        val name = bank.getString("Name")
        val numbers = bank.getJSONArray("Numbers")
        Bank(name, (0 until numbers.length()).map { bankSmsSenderKey(numbers.getString(it)) }.toSet(),
            bank.getJSONArray("TransactionTypes"))
    }

    fun namesForSender(sender: String): Set<String> =
        banks.filter { bankSmsSenderKey(sender) in it.senders }.map { it.name }.toSet()

    fun matches(text: String, sender: String): List<Fields> {
        return banks.asSequence()
            .filter { bankSmsSenderKey(sender) in it.senders }
            .flatMap { bank ->
                bank.patterns.asSequence().mapNotNull { pattern ->
                    val match = pattern.regex.matchEntire(text) ?: return@mapNotNull null
                    val amount = match.groups["amount"] ?: return@mapNotNull null
                    val direction = if (pattern.hasDirection) {
                        bankSmsDirection(match.groups["tType"]?.value.orEmpty()) ?: return@mapNotNull null
                    } else pattern.type
                    if (direction != pattern.type) return@mapNotNull null
                    val unit = bankSmsUnitAfter(text.substring(amount.range.last + 1))
                    val rials = bankSmsRials(amount.value, unit) ?: return@mapNotNull null
                    Fields(bank.name, direction, rials,
                        match.groupValue("accountNumber", pattern.fields),
                        match.groupValue("date", pattern.fields),
                        match.groupValue("time", pattern.fields))
                }
            }
            .distinct()
            .take(2)
            .toList()
    }

    data class Fields(
        val bank: String,
        val direction: String,
        val rials: Long,
        val account: String,
        val date: String,
        val time: String
    )

    private class Bank(val name: String, val senders: Set<String>, templates: JSONArray) {
        val patterns by lazy {
            (0 until templates.length()).mapNotNull { index ->
                val value = templates.getJSONObject(index)
                compile(value.getString("Template"), value.getInt("Type"))
            }
        }
    }

    private data class Template(val regex: Regex, val type: String, val fields: Set<String>) {
        val hasDirection: Boolean get() = "tType" in fields
    }

    private fun MatchResult.groupValue(name: String, fields: Set<String>): String =
        if (name in fields) groups[name]?.value.orEmpty() else ""

    companion object {
        private val token = Regex("""\[\[([a-zA-Z]+)]]""")
        private val fields = mapOf(
            "amount" to BANK_SMS_NUMBER,
            "accountNumber" to """[0-9*Xx•][0-9*Xx•.,/ -]{2,29}?""",
            "date" to """[0-9]{2,4}[-./][0-9]{1,2}[-./][0-9]{1,2}""",
            "time" to """[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?""",
            "tType" to """واریز|برداشت|خرید|کسر|بستانکار|بدهکار|[+\-]"""
        )

        private fun compile(raw: String, typeIndex: Int): Template? {
            val type = when (typeIndex) {
                0 -> "WITHDRAWAL"
                1 -> "DEPOSIT"
                else -> return null
            }
            val template = normalizeBankSmsText(raw)
            val literals = token.replace(template, "")
            if ("[[" in literals || "]]" in literals) return null
            // A run of adjacent free-text fields can't reliably say which token contained the amount.
            if (template.lineSequence().any { line ->
                token.findAll(line).count { it.groupValues[1] == "var" } > 2
            }) return null
            val seen = mutableSetOf<String>()
            val expression = StringBuilder()
            var start = 0
            for (match in token.findAll(template)) {
                expression.append(Regex.escape(template.substring(start, match.range.first)))
                val name = match.groupValues[1]
                if (name == "var") {
                    expression.append("""[^\n]{0,80}?""")
                } else {
                    val field = fields[name] ?: return null
                    if (!seen.add(name)) return null
                    expression.append("(?<").append(name).append('>').append(field).append(')')
                }
                start = match.range.last + 1
            }
            expression.append(Regex.escape(template.substring(start)))
            if ("amount" !in seen || ("tType" !in seen && bankSmsDirection(literals) != type)) return null
            return Template(Regex(expression.toString()), type, seen)
        }

        @Volatile private var instance: BankSmsPatternCatalog? = null

        fun load(context: Context): BankSmsPatternCatalog? = instance ?: synchronized(this) {
            instance ?: try {
                context.assets.open("bank-sms-patterns.json").bufferedReader(Charsets.UTF_8).use {
                    BankSmsPatternCatalog(it.readText())
                }.also { instance = it }
            } catch (e: Exception) {
                Log.e("BankSmsPatternCatalog", "Unable to load bundled bank SMS templates", e)
                null
            }
        }
    }
}

internal const val BANK_SMS_NUMBER = """(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,15})"""

internal fun normalizeBankSmsText(value: String): String =
    SmsNormalizer.fullNormalize(value)
        .replace('٬', ',').replace('،', ',').replace('−', '-')
        .lineSequence().joinToString("\n") { it.trim().replace(Regex("""[ \t]+"""), " ") }.trim()

internal fun bankSmsSenderKey(value: String): String {
    val sender = SmsNormalizer.fullNormalize(value).trim().lowercase(Locale.ROOT)
    if (!sender.matches(Regex("""\+?[0-9][0-9 -]*"""))) return sender
    val compact = sender.filterNot { it == ' ' || it == '-' }
    return when {
        compact.startsWith("+98") -> compact.removePrefix("+98")
        compact.startsWith("0098") -> compact.removePrefix("0098")
        compact.startsWith("098") -> compact.removePrefix("098")
        compact.startsWith("98") && compact.length >= 7 -> compact.removePrefix("98")
        else -> compact
    }
}

internal fun bankSmsDirection(text: String): String? {
    val normalized = text.trim()
    val deposit = normalized == "+" || smsDepositWord.containsMatchIn(normalized)
    val withdrawal = normalized == "-" || smsWithdrawalWord.containsMatchIn(normalized)
    return when {
        deposit && !withdrawal -> "DEPOSIT"
        withdrawal && !deposit -> "WITHDRAWAL"
        else -> null
    }
}

private val smsDepositWord = Regex("""(?<![\p{L}])(?:واریز|بستانکار)(?![\p{L}])""")
private val smsWithdrawalWord = Regex("""(?<![\p{L}])(?:برداشت|خرید|کسر|بدهکار)(?![\p{L}])""")
private val smsCurrency = Regex("""^[ \t]*(?:[+\-][ \t]*)?(ریال|تومان|تومن)(?![\p{L}])""")

internal fun bankSmsUnitAfter(value: String): String? = smsCurrency.find(value)?.groupValues?.get(1)

internal fun bankSmsRials(number: String, unit: String?): Long? {
    val digits = number.replace(",", "")
    val value = digits.takeIf { it.length <= 15 }?.toLongOrNull() ?: return null
    return when (unit) {
        "تومان", "تومن" -> value * 10
        null, "ریال" -> value
        else -> null
    }
}

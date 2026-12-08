package com.example

import com.example.data.BankAccount
import com.example.data.bankSmsNativeId
import com.example.util.BankSmsEngine
import com.example.util.BankSmsPatternCatalog
import com.example.util.matchBankSmsAccount
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class BankSmsReconstructionTest {
    @Test
    fun bundledPasargadRuleMatchesSenderAndExtractsFields() {
        val catalog = requireNotNull(BankSmsPatternCatalog.load(RuntimeEnvironment.getApplication()))
        val sample = "بانک پاسارگاد\nخدمات پیامک\nبرداشت از: 123.123.123.1\n" +
            "مبلغ: 2,000 ریال\n14:22_04/01/22\nموجودی: 90,000 ریال"
        val rules = catalog.matches(sample, "+98500019000")
        assertTrue(rules.isNotEmpty())
        val candidate = requireNotNull(BankSmsEngine.evaluateSms(sample, "+98500019000", 0, catalog, true))
        assertEquals("بانک پاسارگاد", candidate.bankName)
        assertEquals("WITHDRAWAL", candidate.transactionType)
        assertEquals(2_000L, candidate.amountRials)
        assertEquals("123.123.123.1", candidate.accountNumberRaw)
        assertEquals("1404/01/22", candidate.dateStr)
        assertTrue(catalog.matches(sample, "1098500019000").isEmpty())
    }

    @Test
    fun balanceAndAccountNumbersDoNotSupplyTheTransactionAmount() {
        assertNull(BankSmsEngine.evaluateSms("بانک ملت\nبرداشت از حساب 123456\nموجودی: ۹۰۰٬۰۰۰ ریال"))
        val candidate = requireNotNull(BankSmsEngine.evaluateSms(
            "بانک ملت\nبرداشت از حساب 123456\nمبلغ: ۶٬۰۰۰ ریال\nموجودی: ۹۰۰٬۰۰۰ تومان"
        ))
        assertEquals(600L, candidate.amountTomans)
        assertNull(BankSmsEngine.evaluateSms("بانک ملت\nمبلغ 2000 تومان\nانتقال وجه"))
        assertNull(BankSmsEngine.evaluateSms("بانک ملت\nواریز 25000 ریال ناموفق"))
    }

    @Test
    fun mismatchedDirectionAndFractionalAmountsNeedReview() {
        assertNull(BankSmsEngine.evaluateSms("واریز\n-2000 ریال"))
        assertNull(BankSmsEngine.evaluateSms("واریز 20.25 تومان"))
        assertNull(BankSmsEngine.evaluateSms("واریز 1234567890123456 ریال"))
    }

    @Test
    fun sameMinuteDoesNotImplyDuplicateSms() {
        val a = bankSmsNativeId("واریز ۱۲۰۰۰ تومان", "1404/05/01", "09:45")
        val b = bankSmsNativeId("واریز 12000 تومان", "1404/05/01", "09:45")
        val c = bankSmsNativeId("واریز 13000 تومان", "1404/05/01", "09:45")
        assertEquals(a, b)
        assertNotEquals(a, c)
    }

    @Test
    fun maskedAccountMustMatchExactlyOneEligibleAccount() {
        val first = BankAccount(id = 1, bankName = "ملت", cardNumber = "1234567890124411")
        val second = BankAccount(id = 2, bankName = "ملت", cardNumber = "9999999999994411")
        assertNull(matchBankSmsAccount("****4411", listOf(first, second)))
        assertEquals(1L, matchBankSmsAccount("۱۲۳۴****۴۴۱۱", listOf(first, second))?.id)
        assertNull(matchBankSmsAccount("", listOf(first)))
    }
}

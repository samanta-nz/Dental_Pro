package com.example.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.CancellationException
import java.util.Locale

/**
 * 1. نرمال‌سازی کامل متون، حروف، اعداد و کاراکترهای نامرئی (SmsNormalizer)
 */
object SmsNormalizer {
    private val BIDI_MARKS = Regex("""[\u061C\u202A-\u202E\u2066-\u2069\uFEFF]""")

    fun toEnglishDigits(text: String): String {
        return text.map { ch ->
            when (ch) {
                '۰', '٠' -> '0'; '۱', '١' -> '1'; '۲', '٢' -> '2'; '۳', '٣' -> '3'; '۴', '٤' -> '4'
                '۵', '٥' -> '5'; '۶', '٦' -> '6'; '۷', '٧' -> '7'; '۸', '٨' -> '8'; '۹', '٩' -> '9'
                else -> ch
            }
        }.joinToString("")
    }

    fun normalizeArabicPersianLetters(text: String): String {
        return text.replace('ك', 'ک').replace('ي', 'ی')
    }

    fun stripInvisibleMarks(text: String): String {
        return text.replace("\u200E", "")
            .replace("\u200F", "")
            .replace("\u200C", " ") // ZWNJ
            .replace("\u00A0", " ")
            .replace("\u202F", " ")
            .replace(BIDI_MARKS, "")
    }

    fun normalizeLineEndings(text: String): String {
        return text.replace("\r\n", "\n").replace("\r", "\n")
    }

    fun fullNormalize(text: String): String {
        return normalizeLineEndings(stripInvisibleMarks(normalizeArabicPersianLetters(toEnglishDigits(text))))
    }

    fun cleanAccountNumber(raw: String): String {
        return toEnglishDigits(raw).replace("*", "")
            .replace("-", "")
            .replace(".", "")
            .replace(",", "")
            .replace("/", "")
            .replace(" ", "")
            .trim()
    }
}

/**
 * 2. فیلتر پیامک‌های رمز، کد ورود، کارمزد و اخطار (PasswordSmsFilter)
 */
object PasswordSmsFilter {
    private val REJECT_KEYWORDS = listOf(
        "رمز", "رمز دوم", "کد ورود", "ورود", "هشدار", "اقساط قرارداد",
        "تایید مجوز برداشت", "شناسه تاييد برداشت", "مدت زمان اعتبار تراکنش",
        "جهت انتقال وجه", "با آبونمان", "کد تایید", "رمز پویا", "قبوض",
        "فعالسازی", "اعتبار سنجی", "تایید ورود",
        "آنلاین شدی", "شارژ شدی", "ناموفق", "انجام نشد", "لغو شد", "رد شد"
    )

    fun isPasswordOrFeeSms(content: String): Boolean {
        val normalized = SmsNormalizer.fullNormalize(content)
        
        // Fee SMS with validity expiration is rejected
        val hasFee = normalized.contains("کارمزد")
        val hasValidity = normalized.contains("مدت زمان اعتبار")
        if (hasFee && hasValidity) return true

        return REJECT_KEYWORDS.any { normalized.contains(SmsNormalizer.fullNormalize(it)) }
    }
}

/**
 * 3. ساختار الگوها و الگوریتم امتیازدهی ۵ بخشی (ScoringEngine)
 */
data class PatternCheckCandidate(
    val bankName: String,
    val transactionType: String, // "DEPOSIT" or "WITHDRAWAL"
    val amountTomans: Long,
    val amountRials: Long,
    val accountNumberRaw: String,
    val dateStr: String,
    val timeStr: String,
    val score: Int,
    val rawSms: String,
    val sender: String = ""
)

object BankSmsEngine {

    private val datePattern = Regex("""(?<!\d)([0-9]{2,4})[-./]([0-9]{1,2})[-./]([0-9]{1,2})(?!\d)""")
    private val timePattern = Regex("""(?<!\d)([0-9]{1,2}):([0-9]{2})(?::([0-9]{2}))?(?![:\d])""")
    private val amountPattern = Regex(
        """(?m)(?:(?<![\p{L}])(?:مبلغ|واریز|برداشت|خرید|کسر|بستانکار|بدهکار)[ \t]*[:=]?[ \t]*|^[ \t]*[+\-][ \t]*)($BANK_SMS_NUMBER)(?![0-9,٫./-][0-9]|[0-9,٫])"""
    )
    private val signedAmount = Regex("""(?m)^\s*([+\-])(?=[ \t]*[0-9])""")
    private val accountPattern = Regex("""(?:حساب|کارت|سپرده|شبا)[ \t]*[:=]?[ \t]*([0-9*Xx•][0-9*Xx•.,/\-]{3,29})(?![0-9*Xx•])""")

    fun smsDateTimeToTimestamp(dateStr: String, timeStr: String): Long? {
        val date = parseDate(SmsNormalizer.toEnglishDigits(dateStr)) ?: return null
        val time = parseTime(SmsNormalizer.toEnglishDigits(timeStr)) ?: LocalTime.MIDNIGHT
        val (year, month, day) = date
        return if (year in 1300..1599) {
            PersianCalendarHelper.jalaliToTimestamp(year, month, day, time.hour, time.minute)
        } else {
            LocalDate.of(year, month, day).atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
    }

    private fun parseDate(text: String): Triple<Int, Int, Int>? {
        val match = datePattern.matchEntire(text.trim()) ?: return null
        val rawYear = match.groupValues[1]
        val year = rawYear.toInt().let { if (rawYear.length == 2) it + if (it >= 97) 1300 else 1400 else it }
        val month = match.groupValues[2].toInt()
        val day = match.groupValues[3].toInt()
        if (month !in 1..12) return null
        val maxDay = when (year) {
            in 1300..1599 -> PersianCalendarHelper.getDaysInMonth(year, month)
            in 1900..2099 -> LocalDate.of(year, month, 1).lengthOfMonth()
            else -> return null
        }
        return Triple(year, month, day).takeIf { day in 1..maxDay }
    }

    private fun parseTime(text: String): LocalTime? {
        val match = timePattern.matchEntire(text.trim()) ?: return null
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        val second = match.groupValues[3].toIntOrNull() ?: 0
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        return LocalTime.of(hour, minute, second)
    }

    private val BANK_NUMBERS_MAP = mapOf(
        "بانک ملت" to listOf("b.mellat", "mellat", "20000", "9820000", "+9820000"),
        "بانک ملی ایران" to listOf("b.melli", "melli", "30000", "9830000", "+9830000"),
        "بانک صادرات ایران" to listOf("b.saderat", "saderat", "2000", "982000", "+982000"),
        "بانک تجارت" to listOf("b.tejarat", "tejarat", "200017", "98200017", "+98200017"),
        "بانک سپه" to listOf("b.sepah", "sepah", "500015", "98500015", "+98500015"),
        "بانک پاسارگاد" to listOf("b.pasargad", "pasargad", "500019000", "98500019000", "+98500019000"),
        "بانک سامان" to listOf("b.saman", "saman", "20008590", "9820008590"),
        "بلو بانک سامان" to listOf("blubank", "blue", "بلو", "30008590"),
        "بانک کشاورزی" to listOf("b.keshavarzi", "keshavarzi", "2000911", "982000911"),
        "بانک پارسیان" to listOf("b.parsian", "parsian", "30008030", "9830008030"),
        "بانک شهر" to listOf("b.shahr", "shahr", "2000490", "982000490"),
        "بانک رفاه کارگران" to listOf("b.refah", "refah", "30009000", "9830009000"),
        "بانک مسکن" to listOf("b.maskan", "maskan", "300025", "98300025"),
        "بانک سینا" to listOf("b.sina", "sina", "200022", "98200022"),
        "بانک دی" to listOf("b.dey", "dey", "300020", "98300020"),
        "بانک اقتصاد نوین" to listOf("b.en", "enbank", "200080", "98200080"),
        "بانک قرض‌الحسنه مهر ایران" to listOf("b.mehr", "mehriran", "30008000", "9830008000"),
        "بانک قرض‌الحسنه رسالت" to listOf("b.resalat", "resalat", "20004000", "9820004000"),
        "بانک آینده" to listOf("b.ayandeh", "ayandeh", "30008300", "9830008300"),
        "بانک گردشگری" to listOf("b.tourism", "gardeshgari", "30008100", "9830008100")
    )

    /** نام فارسی بانک در متن پیامک — جایگزین موتور موازی BankSmsProcessor */
    private val BANK_NAME_KEYWORDS = listOf(
        "اقتصاد نوین" to "بانک اقتصاد نوین",
        "مهر ایران" to "بانک قرض‌الحسنه مهر ایران",
        "رسالت" to "بانک قرض‌الحسنه رسالت",
        "پاسارگاد" to "بانک پاسارگاد",
        "گردشگری" to "بانک گردشگری",
        "کشاورزی" to "بانک کشاورزی",
        "پارسیان" to "بانک پارسیان",
        "صادرات" to "بانک صادرات ایران",
        "تجارت" to "بانک تجارت",
        "آینده" to "بانک آینده",
        "سامان" to "بانک سامان",
        "رفاه" to "بانک رفاه کارگران",
        "مسکن" to "بانک مسکن",
        "سینا" to "بانک سینا",
        "ملت" to "بانک ملت",
        "ملی" to "بانک ملی ایران",
        "سپه" to "بانک سپه",
        "شهر" to "بانک شهر",
        "بلو" to "بلو بانک سامان",
        "بانک دی" to "بانک دی"
    )

    private val bankNamesBySender = BANK_NUMBERS_MAP.flatMap { (name, senders) ->
        senders.map { bankSmsSenderKey(it) to name }
    }.groupBy({ it.first }, { it.second }).mapValues { (_, names) -> names.distinct().singleOrNull() }

    fun isBankSender(senderAddress: String): Boolean = detectBankNameBySender(senderAddress) != "بانک"

    fun isBankSenderOrText(senderAddress: String, smsText: String): Boolean =
        detectBankNameBySenderOrText(senderAddress, smsText) != "بانک"

    fun detectBankNameBySender(senderAddress: String): String =
        bankNamesBySender[bankSmsSenderKey(senderAddress)] ?: "بانک"

    fun detectBankNameBySenderOrText(senderAddress: String, smsText: String): String {
        val bySender = detectBankNameBySender(senderAddress)
        if (bySender != "بانک") return bySender
        val firstLine = normalizeBankSmsText(smsText).substringBefore('\n').trim('*', ' ')
        for ((keyword, name) in BANK_NAME_KEYWORDS.sortedByDescending { it.first.length }) {
            for (prefix in listOf(keyword, "بانک $keyword")) {
                if (firstLine.startsWith(prefix) && firstLine.getOrNull(prefix.length)?.isLetter() != true) {
                    return name
                }
            }
        }
        return "بانک"
    }

    fun evaluateSms(smsText: String, senderAddress: String = ""): PatternCheckCandidate? =
        evaluateSms(smsText, senderAddress, System.currentTimeMillis(), null, requireBank = false)

    internal fun evaluateSms(
        smsText: String,
        senderAddress: String,
        receivedAt: Long,
        catalog: BankSmsPatternCatalog?,
        requireBank: Boolean
    ): PatternCheckCandidate? {
        if (smsText.length !in 1..640 || PasswordSmsFilter.isPasswordOrFeeSms(smsText)) return null
        val text = normalizeBankSmsText(smsText)
        val matches = catalog?.matches(text, senderAddress).orEmpty()
        if (matches.size > 1) return null
        val template = matches.singleOrNull()
        val detectedName = detectBankNameBySenderOrText(senderAddress, text)
        val bank = template?.bank ?: when {
            detectedName != "بانک" -> detectedName
            else -> catalog?.namesForSender(senderAddress)?.singleOrNull() ?: "بانک"
        }
        if (requireBank && bank == "بانک") return null

        val signedDirection = signedAmount.find(text)?.groupValues?.get(1)?.let(::bankSmsDirection)
        val wordDirection = bankSmsDirection(text)
        if (signedDirection != null && wordDirection != null && signedDirection != wordDirection) return null
        val direction = template?.direction ?: wordDirection ?: signedDirection ?: return null
        if (template != null && wordDirection != null && template.direction != wordDirection) return null

        val rials = template?.rials ?: amountPattern.findAll(text).mapNotNull { match ->
            val amount = match.groups[1] ?: return@mapNotNull null
            val unit = bankSmsUnitAfter(text.substring(amount.range.last + 1))
            bankSmsRials(amount.value, unit)
        }.distinct().toList().singleOrNull() ?: return null
        if (rials < 10 || rials % 10 != 0L) return null

        val account = template?.account?.takeIf { it.isNotBlank() }
            ?: accountPattern.find(text)?.groupValues?.get(1).orEmpty()
        val explicitDate = template?.date?.takeIf { it.isNotBlank() } ?: datePattern.find(text)?.value.orEmpty()
        val explicitTime = template?.time?.takeIf { it.isNotBlank() } ?: timePattern.find(text)?.value.orEmpty()
        val fallback = Instant.ofEpochMilli(receivedAt).atZone(ZoneId.systemDefault())
        val jalali = PersianCalendarHelper.timestampToJalali(receivedAt)
        val date = parseDate(explicitDate)
        val time = parseTime(explicitTime)
        val (year, month, day) = date ?: Triple(jalali.year, jalali.month, jalali.day)
        val actualTime = time ?: fallback.toLocalTime()
        return PatternCheckCandidate(
            if (bank == "بلو بانک") "بلو بانک سامان"
            else if (bank == "بانک" || bank.startsWith("بانک ") || bank == "بلو بانک سامان") bank
            else BANK_NAME_KEYWORDS.firstOrNull { it.first == bank }?.second ?: "بانک $bank",
            direction, rials / 10, rials, account,
            String.format(Locale.ROOT, "%04d/%02d/%02d", year, month, day),
            String.format(Locale.ROOT, "%02d:%02d", actualTime.hour, actualTime.minute),
            3 + listOf(account.isNotBlank(), date != null, time != null).count { it }, smsText, senderAddress
        )
    }

    /**
     * 4. اسکن تاریخچه پیامک‌های قبلی گوشی (Historical SMS Backfill)
     * با قابلیت محدودسازی بازهٔ زمانی بین ۱ هفته تا ۳ ماه
     *
     * [typeFilter] فیلتر نوع تراکنش برای اسکن و لیست‌کردن نتایج:
     *   null => همهٔ تراکنش‌ها، "DEPOSIT" => فقط واریزی‌ها، "WITHDRAWAL" => فقط برداشتی‌ها
     */
    suspend fun scanHistoricalSmsBackfill(
        context: Context,
        fromDaysAgo: Int = 90,
        toDaysAgo: Int = 0,
        typeFilter: String? = null,
        minAmountTomans: Long = 0L,
        onProgress: (scanned: Int, candidateCount: Int) -> Unit
    ): Pair<Int, List<PatternCheckCandidate>> {
        val now = System.currentTimeMillis()
        val fromMillis = now - fromDaysAgo.coerceIn(7, 90) * 24L * 60 * 60 * 1000
        val toMillis = now - toDaysAgo.coerceIn(0, 90) * 24L * 60 * 60 * 1000
        return scanHistoricalSmsInRange(context, fromMillis, toMillis, typeFilter, minAmountTomans, onProgress)
    }

    /**
     * اسکنِ تاریخچهٔ پیامک‌ها در بازهٔ دلخواهِ «از…تا…» بدونِ محدودیتِ طول (برخلافِ
     * [scanHistoricalSmsBackfill] که به ۷–۹۰ روزِ اخیر محدود است).
     * @param fromMillis ابتدای بازه (شامل).
     * @param toMillis انتهای بازه (شامل)؛ اگر کوچک‌تر از from باشد دو سر جابه‌جا می‌شوند.
     */
    suspend fun scanHistoricalSmsInRange(
        context: Context,
        fromMillis: Long,
        toMillis: Long,
        typeFilter: String? = null,
        minAmountTomans: Long = 0L,
        onProgress: (scanned: Int, candidateCount: Int) -> Unit
    ): Pair<Int, List<PatternCheckCandidate>> = withContext(Dispatchers.IO) {
        val candidates = mutableListOf<PatternCheckCandidate>()
        var scannedCount = 0

        try {
            val rangeStart = minOf(fromMillis, toMillis)
            val rangeEnd = maxOf(fromMillis, toMillis)

            val contentResolver: ContentResolver = context.contentResolver
            val uri = Uri.parse("content://sms/inbox")
            val projection = arrayOf("_id", "address", "body", "date")
            val cursor = contentResolver.query(
                uri,
                projection,
                "date >= ? AND date <= ?",
                arrayOf(rangeStart.toString(), rangeEnd.toString()),
                "date DESC"
            )

            cursor?.use { c ->
                val dateIdx = c.getColumnIndexOrThrow("date")
                val catalog = BankSmsPatternCatalog.load(context)
                val addrIdx = c.getColumnIndex("address")
                val bodyIdx = c.getColumnIndex("body")

                while (c.moveToNext()) {
                    scannedCount++
                    val address = if (addrIdx >= 0) c.getString(addrIdx) ?: "" else ""
                    val body = if (bodyIdx >= 0) c.getString(bodyIdx) ?: "" else ""

                    val result = evaluateSms(body, address, c.getLong(dateIdx), catalog, requireBank = true)
                    if (result != null && result.amountTomans >= minAmountTomans &&
                        (typeFilter == null || result.transactionType == typeFilter)
                    ) {
                        candidates.add(result)
                    }

                    if (scannedCount % 50 == 0) {
                        onProgress(scannedCount, candidates.size)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("BankSmsEngine", "Historical SMS backfill error: ${e.message}", e)
        }

        Pair(scannedCount, candidates)
    }
}
package com.example.util

import java.util.Locale

fun parseClinicMinute(text: String, allowEndOfDay: Boolean = false): Int? {
    val result = Regex("([0-9]{1,2}):([0-9]{2})").matchEntire(SmsNormalizer.toEnglishDigits(text.trim())) ?: return null
    val hour = result.groupValues[1].toInt()
    val minute = result.groupValues[2].toInt()
    if (allowEndOfDay && hour == 24 && minute == 0) return 1440
    return if (hour in 0..23 && minute in 0..59) hour * 60 + minute else null
}

fun formatClinicMinute(minute: Int): String = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)

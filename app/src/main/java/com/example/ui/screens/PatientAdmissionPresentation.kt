package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.SingleLineText

/** Each identity field owns its full row; numeric identifiers keep their LTR order in RTL. */
@Composable
internal fun PatientIdentityRows(phone: String, birthDate: String, age: Int, isPersian: Boolean) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        SingleLineText(
            text = (if (isPersian) "تلفن: " else "Phone: ") +
                if (phone.isBlank()) (if (isPersian) "ثبت نشده" else "Not recorded") else "\u2066$phone\u2069",
            modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp).testTag("patient_phone_row"),
            fontSize = 13.sp, minFontSize = 13.sp, color = color, scrollIfNeeded = true
        )
        if (birthDate.isNotBlank()) {
            SingleLineText(
                text = (if (isPersian) "تولد: " else "Born: ") + "\u2066${formatBirthDateYearFirst(birthDate)}\u2069",
                modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp).testTag("patient_birth_date_row"),
                fontSize = 13.sp, minFontSize = 13.sp, color = color, scrollIfNeeded = true
            )
        }
        if (age > 0) {
            SingleLineText(
                text = if (isPersian) "سن: $age سال" else "Age: $age years",
                modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp).testTag("patient_age_row"),
                fontSize = 13.sp, minFontSize = 13.sp, color = color, scrollIfNeeded = true
            )
        }
    }
}

/** Read-only admission signature preview. Never substitute an avatar for a signature. */
@Composable
internal fun AdmissionSignaturePreview(signatureFileId: String?, isPersian: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag("admission_signature_preview"),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SingleLineText(
                text = if (isPersian) "امضای دیجیتال پذیرش بیمار" else "Patient admission signature",
                modifier = Modifier.fillMaxWidth(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold
            )
            if (signatureFileId.isNullOrBlank()) {
                Text(
                    text = if (isPersian) "امضا ثبت نشده است." else "No signature recorded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                var state by remember(signatureFileId) { mutableStateOf(MediaLoadState.LOADING) }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color.White,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Box(modifier = Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        SmartImage(
                            fileId = signatureFileId,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                            contentDescription = if (isPersian) "امضای پذیرش" else "Admission signature",
                            onMediaState = { state = it }
                        )
                    }
                }
                Text(
                    text = when (state) {
                        MediaLoadState.LOADING -> if (isPersian) "در حال بارگیری امضا…" else "Loading signature…"
                        MediaLoadState.LOCAL -> if (isPersian) "ذخیره روی دستگاه؛ در انتظار همگام‌سازی" else "Saved on this device; waiting to sync"
                        MediaLoadState.SYNCED -> if (isPersian) "امضا همگام شده است" else "Signature synced"
                        MediaLoadState.UNAVAILABLE -> if (isPersian) "بازیابی امضا ممکن نشد" else "Could not load the signature"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

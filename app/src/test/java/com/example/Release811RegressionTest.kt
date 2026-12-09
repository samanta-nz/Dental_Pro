package com.example

import com.example.data.Patient
import com.example.data.PatientAccountTotals
import com.example.data.PatientRegistrationConflict
import com.example.data.Payment
import com.example.data.SignedConsentArchive
import com.example.data.Treatment
import com.example.data.registrationConflict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Release811RegressionTest {
    @Test
    fun signedConsentRoundTripPreservesTheExactTextAndActualSigner() {
        val archive = SignedConsentArchive(
            documentId = "consent-1", patientSyncId = "patient-1", patientName = "بیمار آزمایشی",
            templateId = "general", templateVersion = 1, title = "رضایت‌نامه",
            text = "متن ثبت‌شده  با فاصله\n\nو سطر دوم", signerName = "سرپرست آزمایشی",
            signerNationalId = "test-id", signerFatherName = "آزمایشی", signerRole = "سرپرست",
            formCreatedAt = 100L, signedAt = 200L, signatureSha256 = "synthetic-hash"
        )
        assertEquals(archive, SignedConsentArchive.decode(archive.encode()))
        assertNull(SignedConsentArchive.decode("امضای قدیمی"))
    }

    @Test
    fun duplicateNationalIdIncludesArchivedRecordsButSharedPhoneIsOnlyAnAdvisory() {
        val existing = listOf(Patient(
            name = "بیمار آزمایشی", phone = "09121234567", nationalId = "1234567891",
            patientCode = "Legacy-1", isArchived = true
        ))
        assertEquals(PatientRegistrationConflict.NATIONAL_ID, existing.registrationConflict("۱۲۳۴۵۶۷۸۹۱"))
        assertEquals(PatientRegistrationConflict.SHARED_PHONE, existing.registrationConflict("", "+989121234567"))
        assertEquals(PatientRegistrationConflict.CASE_CODE, existing.registrationConflict("", caseCode = "legacy-1"))
        assertNull(existing.registrationConflict(""))
    }

    @Test
    fun statementTotalsSeparateEstimatesDiscountsAndUnpostedCheques() {
        val settled = Treatment(patientId = 1, title = "Synthetic", status = "COMPLETED", cost = 900L, discount = 200L)
        val planned = settled.copy(status = "PLANNED", cost = 2000L)
        val deleted = settled.copy(isDeleted = true)
        val cash = Payment(patientId = 1, amount = 100L, type = "CASH")
        val pending = cash.copy(type = "CHEQUE", chequeStatus = "PENDING")
        val bounced = cash.copy(type = "CHEQUE", chequeStatus = "BOUNCED")
        val cleared = cash.copy(type = "CHEQUE", chequeStatus = "CLEARED")
        val totals = PatientAccountTotals.from(listOf(settled, planned, deleted), listOf(cash, pending, bounced, cleared))
        assertEquals(900L, totals.gross)
        assertEquals(200L, totals.discount)
        assertEquals(700L, totals.billed)
        assertEquals(200L, totals.posted)
        assertEquals(500L, totals.balance)
    }
}

package com.example.data

import com.example.util.IranMobile
import com.example.util.NationalIdValidator

internal enum class PatientRegistrationConflict { NATIONAL_ID, CASE_CODE, SHARED_PHONE }

internal fun List<Patient>.registrationConflict(
    nationalId: String,
    phone: String = "",
    caseCode: String = ""
): PatientRegistrationConflict? {
    if (NationalIdValidator.isValid(nationalId)) {
        val normalized = NationalIdValidator.padded(nationalId)
        if (any { NationalIdValidator.padded(it.nationalId) == normalized }) {
            return PatientRegistrationConflict.NATIONAL_ID
        }
    }
    if (caseCode.isNotBlank() && any { it.patientCode.trim().equals(caseCode.trim(), ignoreCase = true) }) {
        return PatientRegistrationConflict.CASE_CODE
    }
    val normalizedPhone = IranMobile.normalize(phone)
    if (normalizedPhone.isNotBlank() && any { IranMobile.normalize(it.phone) == normalizedPhone }) {
        return PatientRegistrationConflict.SHARED_PHONE
    }
    return null
}

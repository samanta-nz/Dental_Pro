package com.example.feature.auth

data class RolePermissions(
    val canAccessPatients: Boolean = true,
    val canAccessAppointments: Boolean = true,
    val canAccessTreatments: Boolean = true,
    val canAccessFinancial: Boolean = true,
    val canAccessExpenses: Boolean = true,
    val canAccessLabs: Boolean = true,
    val canAccessMaintenance: Boolean = true,
    val canAccessReports: Boolean = true,
    val canAccessBankAccounts: Boolean = true,
    val canAccessCheques: Boolean = true,
    val canAccessSettings: Boolean = true,
    val canDeleteRecords: Boolean = true
) {
    fun toBitMask(): Int = listOf(
        canAccessPatients, canAccessAppointments, canAccessTreatments,
        canAccessFinancial, canAccessExpenses, canAccessLabs, canAccessMaintenance,
        canAccessReports, canAccessBankAccounts, canAccessCheques,
        canAccessSettings, canDeleteRecords
    ).foldIndexed(0) { index, mask, allowed -> if (allowed) mask or (1 shl index) else mask }

    companion object {
        fun fromBitMask(mask: Int): RolePermissions = RolePermissions(
            canAccessPatients = mask and (1 shl 0) != 0,
            canAccessAppointments = mask and (1 shl 1) != 0,
            canAccessTreatments = mask and (1 shl 2) != 0,
            canAccessFinancial = mask and (1 shl 3) != 0,
            canAccessExpenses = mask and (1 shl 4) != 0,
            canAccessLabs = mask and (1 shl 5) != 0,
            canAccessMaintenance = mask and (1 shl 6) != 0,
            canAccessReports = mask and (1 shl 7) != 0,
            canAccessBankAccounts = mask and (1 shl 8) != 0,
            canAccessCheques = mask and (1 shl 9) != 0,
            canAccessSettings = mask and (1 shl 10) != 0,
            canDeleteRecords = mask and (1 shl 11) != 0
        )
    }
}

enum class UserRole(val code: String, val titleFa: String, val titleEn: String) {
    DOCTOR("DOCTOR", "پزشک (مدیر درمان)", "Doctor (Clinical Lead)"),
    ASSISTANT("ASSISTANT", "منشی / دستیار", "Secretary / Assistant");

    val canAccessClinical: Boolean
        get() = this == DOCTOR || this == ASSISTANT

    val canEditTreatmentsAndRx: Boolean
        get() = this == DOCTOR

    val canAccessFinancial: Boolean
        get() = this == DOCTOR

    val canAccessAppointments: Boolean
        get() = this == DOCTOR || this == ASSISTANT

    val canAccessSettings: Boolean
        get() = this == DOCTOR

    val canDeleteRecords: Boolean
        get() = this == DOCTOR

    companion object {
        fun fromCode(code: String): UserRole {
            // Unknown or corrupted role values must fail closed, never grant doctor access.
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ASSISTANT
        }

        fun defaultPermissionsFor(role: UserRole): RolePermissions {
            return when (role) {
                DOCTOR -> RolePermissions(
                    canAccessPatients = true,
                    canAccessAppointments = true,
                    canAccessTreatments = true,
                    canAccessFinancial = true,
                    canAccessExpenses = true,
                    canAccessLabs = true,
                    canAccessMaintenance = true,
                    canAccessReports = true,
                    canAccessBankAccounts = true,
                    canAccessCheques = true,
                    canAccessSettings = true,
                    canDeleteRecords = true
                )
                ASSISTANT -> RolePermissions(
                    canAccessPatients = true,
                    canAccessAppointments = true,
                    canAccessTreatments = false,
                    canAccessFinancial = false,
                    canAccessExpenses = false,
                    canAccessLabs = false,
                    canAccessMaintenance = false,
                    canAccessReports = false,
                    canAccessBankAccounts = false,
                    canAccessCheques = false,
                    canAccessSettings = false,
                    canDeleteRecords = false
                )
            }
        }
    }
}

enum class StaffAction(val titleFa: String, val titleEn: String) {
    VIEW("مشاهده", "View"),
    CREATE("ثبت", "Create"),
    EDIT("ویرایش", "Edit"),
    DELETE("حذف یا لغو", "Delete or cancel"),
    EXPORT("خروجی", "Export")
}

enum class StaffModule(val key: String, val titleFa: String, val titleEn: String) {
    PATIENTS("patients", "بیماران", "Patients"),
    APPOINTMENTS("appointments", "نوبت‌ها", "Appointments"),
    TREATMENTS("treatments", "درمان و نسخه", "Treatment and prescriptions"),
    FINANCIAL("financial", "حساب بیماران", "Patient accounts"),
    EXPENSES("expenses", "هزینه‌ها", "Expenses"),
    LABS("labs", "لابراتوار", "Labs"),
    MAINTENANCE("maintenance", "تعمیرات", "Maintenance"),
    REPORTS("reports", "گزارش‌ها", "Reports"),
    BANK("bank", "بانک و صندوق", "Bank and cash"),
    CHEQUES("cheques", "چک‌ها", "Cheques"),
    SETTINGS("settings", "تنظیمات", "Settings");

    val bit: Int get() = 1 shl ordinal

    companion object {
        fun fromKey(key: String) = when (key) {
            "clinical", "templates", "drug_templates" -> TREATMENTS
            "calendar" -> APPOINTMENTS
            "billing", "payments", "invoices", "personal", "vendors", "vendor_invoices" -> FINANCIAL
            "lab" -> LABS
            "exclusive_settings" -> SETTINGS
            else -> entries.firstOrNull { it.key == key }
        }
        val mask: Int get() = entries.fold(0) { result, module -> result or module.bit }
    }
}

fun RolePermissions.allowsModule(key: String): Boolean =
    key == "dashboard" || StaffModule.fromKey(key)?.let { toBitMask() and it.bit != 0 } == true

data class StaffAccessPolicy(private val actionMasks: List<Int>) {
    fun permits(module: StaffModule, action: StaffAction): Boolean =
        actionMasks[StaffAction.VIEW.ordinal] and module.bit != 0 &&
            actionMasks[action.ordinal] and module.bit != 0

    fun with(module: StaffModule, action: StaffAction, enabled: Boolean): StaffAccessPolicy {
        val masks = actionMasks.toMutableList()
        val bit = module.bit
        if (enabled) {
            masks[StaffAction.VIEW.ordinal] = masks[StaffAction.VIEW.ordinal] or bit
            masks[action.ordinal] = masks[action.ordinal] or bit
        } else if (action == StaffAction.VIEW) {
            return StaffAccessPolicy(masks.map { it and bit.inv() })
        } else {
            masks[action.ordinal] = masks[action.ordinal] and bit.inv()
        }
        return StaffAccessPolicy(masks)
    }

    fun permissions(): RolePermissions = RolePermissions.fromBitMask(
        actionMasks[StaffAction.VIEW.ordinal] or
            (if (actionMasks[StaffAction.DELETE.ordinal] != 0) 1 shl 11 else 0)
    )

    fun encode(): String = actionMasks.joinToString(",")

    companion object {
        val none = StaffAccessPolicy(List(StaffAction.entries.size) { 0 })

        fun fromDefaults(permissions: RolePermissions): StaffAccessPolicy {
            val view = permissions.toBitMask() and StaffModule.mask
            return StaffAccessPolicy(listOf(view, view, view, if (permissions.canDeleteRecords) view else 0, view))
        }

        fun decode(value: String, role: UserRole): StaffAccessPolicy {
            if (value.isBlank()) return fromDefaults(UserRole.defaultPermissionsFor(role))
            val parts = value.split(",").map { it.toIntOrNull() }
            if (parts.size != StaffAction.entries.size || parts.any { it == null || it !in 0..StaffModule.mask }) return none
            val masks = parts.filterNotNull()
            return StaffAccessPolicy(masks.map { it and masks.first() })
        }
    }
}

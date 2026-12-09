package com.example.data

/** All monetary values are integer tomans. Cheques move cash only on confirmed clearing. */
val Payment.cashBankDelta: Long
    get() = when {
        isDeleted || bankAccountId == null -> 0L
        type != "CHEQUE" -> amount
        chequeStatus == "CLEARED" -> amount
        else -> 0L
    }

val ExpensePayment.cashBankDelta: Long
    get() = when {
        isDeleted || bankAccountId == null -> 0L
        method == "CHEQUE_TRANSFER" -> 0L
        method == "CHEQUE" && chequeStatus != "CLEARED" -> 0L
        else -> Math.negateExact(amount)
    }

val PersonalTransaction.cashBankDelta: Long
    get() = when {
        isDeleted || bankAccountId == null || paymentMethod == "CHEQUE_TRANSFER" -> 0L
        type == "INCOME" -> amount
        // DRAW is money withdrawn FROM the clinic, so the linked clinic account decreases.
        else -> Math.negateExact(amount)
    }

val ExpensePayment.postedDelta: Long
    get() = if (countsAsPartyPayment()) Math.negateExact(amount) else 0L

val PersonalTransaction.postedDelta: Long
    get() = if (isDeleted) 0L else if (type == "INCOME") amount else Math.negateExact(amount)


val Treatment.billedCost: Long
    get() = if (!isDeleted && status == "COMPLETED") netCost else 0L

internal data class PatientAccountTotals(val gross: Long, val billed: Long, val posted: Long) {
    val discount: Long get() = Math.subtractExact(gross, billed)
    val balance: Long get() = Math.subtractExact(billed, posted)

    companion object {
        fun from(treatments: List<Treatment>, payments: List<Payment>): PatientAccountTotals {
            val completed = treatments.filter { it.status == "COMPLETED" && !it.isDeleted }
            val gross = completed.fold(0L) { total, treatment ->
                Math.addExact(total, treatment.cost.coerceAtLeast(0L))
            }
            val billed = completed.fold(0L) { total, treatment -> Math.addExact(total, treatment.billedCost) }
            return PatientAccountTotals(gross, billed, payments.postedTotal())
        }
    }
}

val Payment.receiptDate: Long
    get() = if (type == "CHEQUE") settledAt ?: transferDate ?: date else date

fun Payment.isCashReceipt(): Boolean =
    isEffectivelyPaid && (type != "CHEQUE" || chequeStatus == "CLEARED")

fun String.isBankTransferMethod(): Boolean = this in setOf("CARD", "CARD_TRANSFER", "INTERNET")


fun unbilledMaintenance(expenses: List<ClinicExpense>, maintenance: List<EquipmentMaintenance>): List<EquipmentMaintenance> {
    val linked = expenses.filterNot(ClinicExpense::isDeleted)
    val ids = linked.mapNotNull(ClinicExpense::maintenanceId).toSet()
    val syncIds = linked.map(ClinicExpense::maintenanceSyncId).filter(String::isNotBlank).toSet()
    return maintenance.filter { !it.isDeleted && it.id !in ids && it.syncId !in syncIds }
}

fun outstandingExpenseAmounts(expenses: List<ClinicExpense>, payments: List<ExpensePayment>): Map<Long, Long> {
    val invoices = expenses.filterNot(ClinicExpense::isDeleted)
    val eligible = payments.filter(ExpensePayment::countsAsPartyPayment)
    val direct = eligible.filter { it.clinicExpenseId > 0L }.groupBy(ExpensePayment::clinicExpenseId)
        .mapValues { (_, rows) -> rows.sumOf(ExpensePayment::amount) }
    val credit = eligible.filter { it.clinicExpenseId == 0L && it.partyAccountId != null }.groupBy { it.partyAccountId!! }
        .mapValues { (_, rows) -> rows.sumOf(ExpensePayment::amount) }.toMutableMap()
    for (invoice in invoices) {
        val party = invoice.partyAccountId ?: continue
        val excess = ((direct[invoice.id] ?: 0L) - invoice.amount).coerceAtLeast(0L)
        if (excess > 0L) credit[party] = Math.addExact(credit[party] ?: 0L, excess)
    }
    return invoices.sortedWith(compareBy<ClinicExpense> { it.dueDate ?: it.date }.thenBy { it.id }).associate { invoice ->
        val due = (invoice.amount - (direct[invoice.id] ?: 0L)).coerceAtLeast(0L)
        val party = invoice.partyAccountId
        val allocated = if (party == null) 0L else minOf(due, (credit[party] ?: 0L).coerceAtLeast(0L))
        if (party != null && allocated > 0L) credit[party] = credit.getValue(party) - allocated
        invoice.id to due - allocated
    }
}

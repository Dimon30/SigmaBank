package ru.smartcredit.mocks.sources

import java.time.LocalDate
import java.util.UUID

import ru.smartcredit.mocks.registry.CompanyProfile
internal object CreditHistoryReport {
    fun build(request: BkiRequest, p: CompanyProfile): BkiReport {
        val h = p.creditHistory
        val obligations = h.obligations.map {
            BkiObligation(it.kind, it.creditor, it.amount, "RUB", it.openedAt, it.termMonths, it.outstanding,
                it.monthlyPayment, it.currentOverdue, it.worstOverdueDays, if (it.closed) "CLOSED" else "ACTIVE")
        }
        val active = obligations.filter { it.status == "ACTIVE" }
        return BkiReport(
            reportId = UUID.nameUUIDFromBytes((request.inn + LocalDate.now()).toByteArray()).toString(),
            generatedAt = LocalDate.now(),
            subjectInn = request.inn,
            subjectName = p.extract.shortName ?: p.extract.fullName,
            obligations = obligations,
            summary = BkiSummary(
                activeObligations = active.size,
                totalOutstanding = active.sumOf { it.outstanding },
                monthlyPayments = active.sumOf { it.monthlyPayment },
                currentOverdue = active.sumOf { it.currentOverdue },
                worstOverdueDays24m = obligations.maxOfOrNull { it.worstOverdueDays24m } ?: 0,
            ),
            inquiries30d = h.inquiries30d,
            inquiries180d = h.inquiries180d,
            rejections180d = h.rejections180d,
        )
    }
}

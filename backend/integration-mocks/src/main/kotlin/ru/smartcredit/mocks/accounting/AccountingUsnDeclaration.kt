package ru.smartcredit.mocks.accounting

import ru.smartcredit.fns.reports.ReportPdf
import ru.smartcredit.fns.reports.UsnDeclarationForm
import ru.smartcredit.mocks.registry.CompanyProfile
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal object AccountingUsnDeclaration {
    fun render(p: CompanyProfile): ByteArray {
        val e = p.extract
        val total = p.taxpayer.incomeLastYear
        val start = maxOf(LocalDate.of(YEAR, 1, 1), e.registeredAt)
        val end = LocalDate.of(YEAR, 12, 31)
        val activeDays = ChronoUnit.DAYS.between(start, end) + 1
        val cumulative = listOf(3, 6, 9).map { month ->
            val periodEnd = LocalDate.of(YEAR, month, 1).withDayOfMonth(LocalDate.of(YEAR, month, 1).lengthOfMonth())
            val days = if (periodEnd.isBefore(start)) 0 else ChronoUnit.DAYS.between(start, periodEnd) + 1
            total.multiply(BigDecimal(days)).divide(BigDecimal(activeDays), -3, RoundingMode.HALF_UP).toLong()
        } + total.toLong()
        val form = UsnDeclarationForm(e.inn, e.fullName, YEAR, cumulative, BigDecimal("6.0"))
        return ReportPdf.usnDeclaration(form, AccountingSigner.initials(e.head), "20.04.${YEAR + 1}")
    }

    private val YEAR = LocalDate.now().year - 1
}

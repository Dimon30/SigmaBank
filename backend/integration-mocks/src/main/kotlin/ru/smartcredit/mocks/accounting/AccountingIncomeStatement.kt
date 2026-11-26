package ru.smartcredit.mocks.accounting

import ru.smartcredit.fns.reports.IncomeStatementForm
import ru.smartcredit.fns.reports.IncomeStatementLines
import ru.smartcredit.fns.reports.ReportPdf
import ru.smartcredit.fns.reports.ReportUnit
import ru.smartcredit.mocks.registry.CompanyProfile
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

internal object AccountingIncomeStatement {
    fun render(p: CompanyProfile): ByteArray {
        val f = p.financials!!
        val beforeTax = if (p.taxpayer.taxRegime == "ОСНО") f.netProfit.divide(BigDecimal("0.8"), 0, RoundingMode.HALF_UP) else f.netProfit
        val salesProfit = beforeTax.add(f.interestPayable)
        val lines = mapOf(
            IncomeStatementLines.REVENUE to thousands(f.revenue),
            IncomeStatementLines.COST_OF_SALES to -thousands(f.costOfSales),
            IncomeStatementLines.SALES_PROFIT to thousands(salesProfit),
            IncomeStatementLines.INTEREST_PAYABLE to -thousands(f.interestPayable),
            IncomeStatementLines.PROFIT_BEFORE_TAX to thousands(beforeTax),
            IncomeStatementLines.NET_PROFIT to thousands(f.netProfit),
        )
        val e = p.extract
        val form = IncomeStatementForm(e.inn, e.kpp, e.shortName ?: e.fullName, e.mainActivity?.code, f.year, ReportUnit.THOUSAND, lines)
        return ReportPdf.incomeStatement(form, AccountingSigner.initials(e.head), "28 марта ${f.year + 1} г.")
    }

    private fun thousands(rub: BigDecimal): Long = rub.divide(BigDecimal(1000), 0, RoundingMode.HALF_UP).toLong()

    private val YEAR = LocalDate.now().year - 1
}

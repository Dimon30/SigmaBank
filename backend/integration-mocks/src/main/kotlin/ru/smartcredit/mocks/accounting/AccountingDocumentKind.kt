package ru.smartcredit.mocks.accounting

import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.reports.ReportKind
import ru.smartcredit.mocks.registry.CompanyProfile

internal object AccountingDocumentKind {
    fun of(p: CompanyProfile): ReportKind? = when {
        p.extract.kind == EntityKind.UL && p.financials != null -> ReportKind.INCOME_STATEMENT
        p.extract.kind == EntityKind.IP && p.taxpayer.taxRegime == "УСН" -> ReportKind.USN_DECLARATION
        else -> null
    }

}

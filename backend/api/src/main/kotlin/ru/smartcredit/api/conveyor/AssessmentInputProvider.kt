package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.AssessmentInput
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.document.DocumentQueryService
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.fns.Okved
import java.math.BigDecimal
import java.time.LocalDate
import java.time.Period

/** Собирает снимок данных для оценки; расчёт и запись результата выполняются отдельно. */
@Component
class AssessmentInputProvider(
    private val companies: CompanyRepository,
    private val products: ProductRepository,
    private val assessments: AssessmentRepository,
    private val documents: DocumentQueryService,
    private val json: Jsonb,
) {
    /** Снимок всего, что известно к моменту оценки: заявка, компания, ответы источников. */
    fun build(app: Application, today: LocalDate = LocalDate.now()): AssessmentInput {
        val company = companies.findById(app.companyId)!!
        val product = products.findById(app.productId!!)!!
        val stored = assessments.sources(app.id).associateBy { it.source }
        fun <T> ok(source: SourceCode, type: Class<T>): T? =
            stored[source]?.takeIf { it.status == "OK" }?.payload?.let { json.read(it, type) }
        val form = json.tree(app.form)
        fun num(path: String): BigDecimal? = form.at(path).takeIf { it.isNumber }?.decimalValue()
        val bkiStatus = stored[SourceCode.BKI]?.status
        val evidence = documents.evidence(app)
        return AssessmentInput(
            productCode = product.code,
            amount = app.amount!!,
            termMonths = app.termMonths!!,
            declaredRevenue = num("/finance/annualRevenue") ?: BigDecimal.ZERO,
            declaredProfit = num("/finance/netProfit"),
            declaredMonthlyPayments = num("/finance/monthlyLoanPayments") ?: BigDecimal.ZERO,
            collateralValue = num("/collateral/value"),
            companyKind = company.kind,
            companyStatus = company.status,
            businessAgeMonths = company.registeredAt?.let { Period.between(it, today).toTotalMonths().toInt() } ?: 0,
            okvedSection = company.okvedMain?.let(Okved::sectionOf),
            taxpayer = ok(SourceCode.PB, TaxpayerData::class.java),
            statements = ok(SourceCode.GIRBO, StatementsData::class.java),
            bki = ok(SourceCode.BKI, BkiReportData::class.java),
            bkiAvailable = bkiStatus == "OK" || bkiStatus == "NOT_FOUND",
            turnover = ok(SourceCode.ABS, TurnoverData::class.java),
            documentsProvided = assessments.documentsProvided(app.id),
            documentRevenue = evidence.revenue,
            documentInnMismatch = evidence.innMismatch,
        )
    }
}

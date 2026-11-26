package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.AssessmentInput
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.document.query.DocumentQueryService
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
    private val assessments: CreditDecisionRepository,
    private val sources: AssessmentSourceQueryService,
    private val documents: DocumentQueryService,
    private val json: Jsonb,
) {
    /** Снимок всего, что известно к моменту оценки: заявка, компания, ответы источников. */
    fun build(app: Application, today: LocalDate = LocalDate.now()): AssessmentInput {
        val company = companies.findById(app.companyId)!!
        val product = products.findById(app.productId!!)!!
        val sourceData = sources.read(app.id)
        val form = json.tree(app.form)
        fun num(path: String): BigDecimal? = form.at(path).takeIf { it.isNumber }?.decimalValue()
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
            taxpayer = sourceData.taxpayer,
            statements = sourceData.statements,
            bki = sourceData.creditReport,
            bkiAvailable = sourceData.bkiAvailable,
            turnover = sourceData.turnover,
            documentsProvided = assessments.documentsProvided(app.id),
            documentRevenue = evidence.revenue,
            documentInnMismatch = evidence.innMismatch,
        )
    }
}

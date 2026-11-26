package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.AssessmentInput
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.document.query.DocumentEvidenceQuery
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.fns.Okved
import java.math.BigDecimal
import java.time.LocalDate
import java.time.Period

import ru.smartcredit.api.assessment.*
@Component
internal class AssessmentRequestQuery(private val products: ProductRepository, private val json: Jsonb) {
    fun read(app: Application): AssessmentRequestData {
        val product = products.findById(app.productId!!)!!
        val form = json.tree(app.form)
        fun num(path: String): BigDecimal? = form.at(path).takeIf { it.isNumber }?.decimalValue()
        return AssessmentRequestData(product.code, app.amount!!, app.termMonths!!,
            num("/finance/annualRevenue") ?: BigDecimal.ZERO, num("/finance/netProfit"),
            num("/finance/monthlyLoanPayments") ?: BigDecimal.ZERO, num("/collateral/value"))
    }
}
@Component
internal class AssessmentBusinessQuery(private val companies: CompanyRepository) {
    fun read(app: Application, today: LocalDate): AssessmentBusinessData {
        val company = companies.findById(app.companyId)!!
        return AssessmentBusinessData(company.kind, company.status,
            company.registeredAt?.let { Period.between(it, today).toTotalMonths().toInt() } ?: 0,
            company.okvedMain?.let(Okved::sectionOf))
    }
}
@Component
internal class AssessmentExternalQuery(private val sources: AssessmentSourceQueryService) {
    fun read(app: Application): AssessmentExternalData {
        val data = sources.read(app.id)
        return AssessmentExternalData(data.taxpayer, data.statements, data.creditReport, data.bkiAvailable, data.turnover)
    }
}
@Component
internal class AssessmentDocumentQuery(private val assessments: CreditDecisionRepository, private val documents: DocumentEvidenceQuery) {
    fun read(app: Application): AssessmentDocumentData {
        val evidence = documents.evidence(app)
        return AssessmentDocumentData(assessments.documentsProvided(app.id), evidence.revenue, evidence.innMismatch)
    }
}

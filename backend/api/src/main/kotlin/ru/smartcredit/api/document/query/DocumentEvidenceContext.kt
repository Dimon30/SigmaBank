package ru.smartcredit.api.document.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.document.DocumentEvidencePolicy
import java.math.BigDecimal
import java.util.UUID

import ru.smartcredit.api.document.*
import java.time.LocalDate
internal data class DocumentCompanySnapshot(val inn: String, val registeredAt: LocalDate?, val year: Int, val evidenceId: UUID?)
internal data class DocumentFinancialSnapshot(val declared: BigDecimal?, val girbo: BigDecimal?)

@Service
internal class DocumentCompanyEvidence(private val companies: CompanyRepository, private val evidencePolicy: DocumentEvidencePolicy) {
    fun read(app: Application, docs: List<StoredDocument>): DocumentCompanySnapshot {
        val company = companies.findById(app.companyId)!!
        val year = DocumentEvidencePolicy.latestYear()
        val evidence = evidencePolicy.evidence(docs, company.inn, company.registeredAt, year).revenue
        return DocumentCompanySnapshot(company.inn, company.registeredAt, year, evidence?.documentId)
    }
}
@Service
internal class DocumentFinancialContext(private val sources: AssessmentSourceQueryService, private val json: Jsonb) {
    fun read(app: Application): DocumentFinancialSnapshot = DocumentFinancialSnapshot(declaredRevenue(app), sources.read(app.id).statements?.revenue)
    private fun declaredRevenue(app: Application): BigDecimal? =
        json.tree(app.form).at("/finance/annualRevenue").takeIf { it.isNumber }?.decimalValue()?.takeIf { it.signum() > 0 }

}

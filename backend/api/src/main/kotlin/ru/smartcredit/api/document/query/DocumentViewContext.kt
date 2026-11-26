package ru.smartcredit.api.document.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.fns.reports.IncomeStatementLines
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentEvidence
import ru.smartcredit.api.document.DocumentEvidencePolicy
import ru.smartcredit.api.document.DocumentFile
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.DocumentStatus
import ru.smartcredit.api.document.DocumentStorage
import ru.smartcredit.api.document.DocumentView
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

import ru.smartcredit.api.document.*
import java.time.LocalDate
internal data class DocumentViewContext(val inn: String, val registeredAt: LocalDate?, val year: Int,
    val declared: BigDecimal?, val girbo: BigDecimal?, val evidenceId: UUID?, val canDelete: Boolean)

@Service
internal class DocumentViewContextQuery(private val companies: DocumentCompanyEvidence,
    private val financial: DocumentFinancialContext) {
    fun read(app: Application, viewer: CurrentUser?, docs: List<StoredDocument>): DocumentViewContext {
        val company = companies.read(app, docs)
        val finance = financial.read(app)
        val canDelete = viewer != null && !viewer.isEmployee && DocumentModificationPolicy.allowed(app)
        return DocumentViewContext(company.inn, company.registeredAt, company.year, finance.declared, finance.girbo, company.evidenceId, canDelete)
    }
}

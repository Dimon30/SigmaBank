package ru.smartcredit.api.document.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.auth.CurrentUser
import java.math.BigDecimal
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

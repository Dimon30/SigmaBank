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
@Service
class DocumentFileQuery(private val documents: DocumentRepository, private val storage: DocumentStorage, private val access: DocumentAccess) {
    fun file(user: CurrentUser, applicationId: UUID, documentId: UUID): DocumentFile {
        val app = access.loadForDownload(user, applicationId)
        val doc = documents.findById(documentId)?.takeIf { it.applicationId == app.id } ?: throw NotFoundException("Документ не найден")
        return DocumentFile(doc.fileName, doc.contentType, storage.get(doc.storageKey))
    }

}

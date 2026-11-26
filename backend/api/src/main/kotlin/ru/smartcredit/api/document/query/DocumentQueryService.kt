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

/** Чтение файлов, сверка документов и подтверждение выручки без команд загрузки и удаления. */
@Service
class DocumentQueryService(
    private val documents: DocumentRepository,
    private val storage: DocumentStorage,
    private val evidencePolicy: DocumentEvidencePolicy,
    private val companies: CompanyRepository,
    private val sources: AssessmentSourceQueryService,
    private val json: Jsonb,
    private val access: DocumentAccess,
) {
    fun list(user: CurrentUser, applicationId: UUID): List<DocumentView> =
        views(access.loadForClient(user, applicationId), user)

    /** Имена документов, приложенных после запроса банка, включая точный момент запроса. */
    fun uploadedFileNamesSince(applicationId: UUID, since: OffsetDateTime): List<String> =
        documents.fileNamesSince(applicationId, since)

    /** Файл документа: клиенту — только своей компании, сотруднику банка — любой. */
    fun file(user: CurrentUser, applicationId: UUID, documentId: UUID): DocumentFile {
        val app = access.loadForDownload(user, applicationId)
        val doc = documents.findById(documentId)?.takeIf { it.applicationId == app.id } ?: throw NotFoundException("Документ не найден")
        return DocumentFile(doc.fileName, doc.contentType, storage.get(doc.storageKey))
    }

    /** Документы заявки со сверкой. [viewer] — клиент (может удалять в черновике) или сотрудник банка. */
    fun views(app: Application, viewer: CurrentUser?): List<DocumentView> {
        val docs = documents.listByApplication(app.id)
        if (docs.isEmpty()) return emptyList()
        val company = companies.findById(app.companyId)!!
        val girbo = sources.read(app.id).statements
        val declared = declaredRevenue(app)
        val year = DocumentEvidencePolicy.latestYear()
        val evidence = evidencePolicy.evidence(docs, company.inn, company.registeredAt, year).revenue
        val canDelete = viewer != null && !viewer.isEmployee && access.canModify(app)
        return docs.map { d ->
            val revenue = evidencePolicy.revenue(d)
            val annual = evidencePolicy.annualize(d, company.registeredAt)
            DocumentView(
                id = d.id, fileName = d.fileName, contentType = d.contentType, sizeBytes = d.sizeBytes, uploadedAt = d.createdAt,
                status = d.status, statusTitle = STATUS_TITLES.getValue(d.status), method = d.method?.title,
                kind = d.kind, kindTitle = d.kind?.title, inn = d.docInn, year = d.docYear, revenue = revenue,
                revenueLine = d.kind?.let(DocumentEvidencePolicy::revenueLine), netProfit = d.lines[IncomeStatementLines.NET_PROFIT],
                annualizedRevenue = annual?.takeIf { it.activeDays != null }?.amount,
                usedAsEvidence = evidence?.documentId == d.id,
                checks = evidencePolicy.checks(d, company.inn, company.registeredAt, year, declared, girbo?.revenue),
                recognitionMs = d.recognitionMs, canDelete = canDelete,
            )
        }
    }

    /** Что документы дают оценке заявки: подтверждённая выручка и признак «чужого» документа. */
    fun evidence(app: Application): DocumentEvidence {
        val docs = documents.listByApplication(app.id)
        val company = companies.findById(app.companyId)!!
        return evidencePolicy.evidence(docs, company.inn, company.registeredAt, DocumentEvidencePolicy.latestYear())
    }

    private fun declaredRevenue(app: Application): BigDecimal? =
        json.tree(app.form).at("/finance/annualRevenue").takeIf { it.isNumber }?.decimalValue()?.takeIf { it.signum() > 0 }

    companion object {
        private val STATUS_TITLES = mapOf(
            DocumentStatus.RECOGNIZED to "Распознан",
            DocumentStatus.UNRECOGNIZED to "Не распознан",
            DocumentStatus.FAILED to "Не удалось прочитать",
        )
    }
}

package ru.smartcredit.api.document

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.integration.IntegrationHttp
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.fns.reports.IncomeStatementLines
import ru.smartcredit.fns.reports.ReportKind
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.HexFormat
import java.util.UUID

data class DocumentView(
    val id: UUID,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val uploadedAt: OffsetDateTime,
    val status: DocumentStatus,
    val statusTitle: String,
    val method: String?,
    val kind: ReportKind?,
    val kindTitle: String?,
    val inn: String?,
    val year: Int?,
    /** Выручка (стр. 2110) или доходы за налоговый период (стр. 113), рубли — как в документе. */
    val revenue: BigDecimal?,
    val revenueLine: String?,
    val netProfit: BigDecimal?,
    /** Выручка в годовом выражении, если бизнес работал не весь отчётный год. */
    val annualizedRevenue: BigDecimal?,
    /** Документ принят как подтверждение выручки для оценки заявки. */
    val usedAsEvidence: Boolean,
    val checks: List<DocumentCheck>,
    val recognitionMs: Int?,
    val canDelete: Boolean,
)

class DocumentFile(val fileName: String, val contentType: String, val bytes: ByteArray)

data class DemoDocument(val form: String, val title: String, val year: Int, val formats: List<String>)

@Service
class DocumentService(
    private val documents: DocumentRepository,
    private val storage: DocumentStorage,
    private val recognition: ReportRecognitionService,
    private val evidencePolicy: DocumentEvidencePolicy,
    private val applications: ApplicationRepository,
    private val companies: CompanyRepository,
    private val events: EventRepository,
    private val assessments: AssessmentRepository,
    private val props: AppProperties,
    private val json: Jsonb,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Загрузка документа: проверка формата, распознавание, сохранение файла и событие в журнал заявки. */
    fun upload(user: CurrentUser, applicationId: UUID, originalName: String?, bytes: ByteArray): DocumentView {
        val app = loadForClient(user, applicationId)
        if (app.status !in UPLOAD_STATUSES) {
            throw ConflictException("UPLOAD_NOT_ALLOWED", "Документы можно приложить к черновику или в ответ на запрос банка")
        }
        if (bytes.isEmpty()) throw BadRequestException("EMPTY_FILE", "Файл пустой")
        val type = FileType.detect(bytes)
            ?: throw ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_TYPE", "Загрузите PDF, PNG или JPEG")
        val existing = documents.listByApplication(app.id)
        val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        // Повторная загрузка того же файла не создаёт дубликат
        existing.firstOrNull { it.sha256 == sha }?.let { return views(app, user).first { v -> v.id == it.id } }
        if (existing.size >= props.documents.maxPerApplication) {
            throw UnprocessableException("TOO_MANY_DOCUMENTS", "К заявке можно приложить не больше ${props.documents.maxPerApplication} документов")
        }

        val id = UUID.randomUUID()
        val fileName = safeName(originalName, type)
        val stored = recognition.recognize(bytes, type).let { r ->
            StoredDocument(
                id = id, applicationId = app.id, companyId = app.companyId, uploadedBy = user.id, fileName = fileName,
                contentType = type.contentType, sizeBytes = bytes.size.toLong(), sha256 = sha,
                storageKey = "${app.id}/$id.${type.extension}", status = r.status, method = r.method, kind = r.parsed?.kind,
                docInn = r.parsed?.inn, docYear = r.parsed?.year, unit = r.parsed?.unit, lines = r.parsed?.lines.orEmpty(),
                recognitionMs = r.millis, error = r.error, createdAt = OffsetDateTime.now(),
            )
        }
        storage.put(stored.storageKey, bytes)
        tx.executeWithoutResult {
            documents.insert(stored)
            events.append(app, EventTypes.DOCUMENT_UPLOADED, ActorType.CLIENT, user.id, user.name, payload = mapOf(
                "documentId" to id, "fileName" to fileName, "kind" to stored.kind?.name, "kindTitle" to stored.kind?.title,
                "year" to stored.docYear, "status" to stored.status.name,
            ))
        }
        log.info("Документ {} к заявке {}: {} ({}, {} мс)", id, app.id, stored.status, stored.method, stored.recognitionMs)
        return views(app, user).first { it.id == id }
    }

    fun list(user: CurrentUser, applicationId: UUID): List<DocumentView> = views(loadForClient(user, applicationId), user)

    fun delete(user: CurrentUser, applicationId: UUID, documentId: UUID) {
        val app = loadForClient(user, applicationId)
        val doc = documents.findById(documentId)?.takeIf { it.applicationId == app.id } ?: throw NotFoundException("Документ не найден")
        if (app.status !in UPLOAD_STATUSES) throw ConflictException("DELETE_NOT_ALLOWED", "Заявка уже на рассмотрении — документ удалить нельзя")
        tx.executeWithoutResult {
            documents.delete(doc.id)
            events.append(app, EventTypes.DOCUMENT_REMOVED, ActorType.CLIENT, user.id, user.name,
                payload = mapOf("documentId" to doc.id, "fileName" to doc.fileName))
        }
        storage.delete(doc.storageKey)
    }

    /** Файл документа: клиенту — только своей компании, сотруднику банка — любой. */
    fun file(user: CurrentUser, applicationId: UUID, documentId: UUID): DocumentFile {
        val app = applications.findById(applicationId) ?: throw NotFoundException("Документ не найден")
        if (!user.isEmployee && app.companyId != user.companyId) throw NotFoundException("Документ не найден")
        val doc = documents.findById(documentId)?.takeIf { it.applicationId == app.id } ?: throw NotFoundException("Документ не найден")
        return DocumentFile(doc.fileName, doc.contentType, storage.get(doc.storageKey))
    }

    /** Документы заявки со сверкой. [viewer] — клиент (может удалять в черновике) или сотрудник банка. */
    fun views(app: Application, viewer: CurrentUser?): List<DocumentView> {
        val docs = documents.listByApplication(app.id)
        if (docs.isEmpty()) return emptyList()
        val company = companies.findById(app.companyId)!!
        val girbo = assessments.sources(app.id).lastOrNull { it.source == SourceCode.GIRBO && it.status == "OK" }
            ?.payload?.let { json.read(it, StatementsData::class.java) }
        val declared = declaredRevenue(app)
        val year = latestYear()
        val evidence = evidencePolicy.evidence(docs, company.inn, company.registeredAt, year).revenue
        val canDelete = viewer != null && !viewer.isEmployee && app.status in UPLOAD_STATUSES
        return docs.map { d ->
            val revenue = evidencePolicy.revenue(d)
            val annual = evidencePolicy.annualize(d, company.registeredAt)
            DocumentView(
                id = d.id, fileName = d.fileName, contentType = d.contentType, sizeBytes = d.sizeBytes, uploadedAt = d.createdAt,
                status = d.status, statusTitle = STATUS_TITLES.getValue(d.status), method = d.method?.title,
                kind = d.kind, kindTitle = d.kind?.title, inn = d.docInn, year = d.docYear, revenue = revenue,
                revenueLine = d.kind?.let(::revenueLine), netProfit = d.lines[IncomeStatementLines.NET_PROFIT],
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
        return evidencePolicy.evidence(docs, company.inn, company.registeredAt, latestYear())
    }

    private fun loadForClient(user: CurrentUser, applicationId: UUID): Application {
        val app = applications.findById(applicationId) ?: throw NotFoundException("Заявка не найдена")
        if (user.isEmployee || app.companyId != user.companyId) throw NotFoundException("Заявка не найдена")
        return app
    }

    private fun declaredRevenue(app: Application): BigDecimal? =
        json.tree(app.form).at("/finance/annualRevenue").takeIf { it.isNumber }?.decimalValue()?.takeIf { it.signum() > 0 }

    private fun safeName(original: String?, type: FileType): String {
        val base = original?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.filter { it >= ' ' && it !in "<>:\"|?*" }?.trim()?.take(120)
        return if (base.isNullOrBlank()) "document.${type.extension}" else base
    }

    companion object {
        private val UPLOAD_STATUSES = setOf(ApplicationStatus.DRAFT, ApplicationStatus.INFO_REQUESTED)
        private val STATUS_TITLES = mapOf(
            DocumentStatus.RECOGNIZED to "Распознан",
            DocumentStatus.UNRECOGNIZED to "Не распознан",
            DocumentStatus.FAILED to "Не удалось прочитать",
        )
        fun revenueLine(kind: ReportKind): String = DocumentEvidencePolicy.revenueLine(kind)

        /** Последний завершённый год: в 2026 году это отчётность за 2025-й. */
        fun latestYear(): Int = LocalDate.now().year - 1
    }
}

/**
 * Документы из бухгалтерии клиента — смоделированы в integration-mocks (демо-режим): клиент скачивает
 * свою декларацию или отчётность и прикладывает её к заявке, как сделал бы с файлом из учётной программы.
 */
@Component
class AccountingClient(private val http: IntegrationHttp) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun list(inn: String): List<DemoDocument> = try {
        http.client.get().uri("/accounting/v1/documents?inn={inn}", inn).retrieve()
            .body(Array<DemoDocument>::class.java)?.toList().orEmpty()
    } catch (e: Exception) {
        log.warn("Бухгалтерия (симулятор) недоступна: {}", e.message)
        emptyList()
    }

    fun download(inn: String, form: String, format: String): ByteArray =
        http.client.get().uri("/accounting/v1/documents/{form}?inn={inn}&format={format}", form, inn, format).retrieve()
            .onStatus(HttpStatusCode::isError) { _, r ->
                throw NotFoundException(if (r.statusCode.value() == 404) "Такого документа нет" else "Бухгалтерия недоступна")
            }
            .body(ByteArray::class.java) ?: throw NotFoundException("Такого документа нет")
}

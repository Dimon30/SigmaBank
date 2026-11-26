package ru.smartcredit.api.document.usecase

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.DocumentStorage
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.document.FileType
import ru.smartcredit.api.document.ReportRecognitionService
import ru.smartcredit.api.document.StoredDocument
import ru.smartcredit.api.document.query.DocumentQueryService
import java.security.MessageDigest
import java.time.OffsetDateTime
import java.util.HexFormat
import java.util.UUID

/** Команды загрузки и удаления; распознавание и файловое хранилище остаются вне транзакции БД. */
@Service
class DocumentService(
    private val documents: DocumentRepository,
    private val storage: DocumentStorage,
    private val recognition: ReportRecognitionService,
    private val events: EventRepository,
    private val props: AppProperties,
    private val access: DocumentAccess,
    private val queries: DocumentQueryService,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Загрузка документа: проверка формата, распознавание, сохранение файла и событие в журнал заявки. */
    fun upload(user: CurrentUser, applicationId: UUID, originalName: String?, bytes: ByteArray): DocumentView {
        val app = access.loadForClient(user, applicationId)
        if (!access.canModify(app)) {
            throw ConflictException("UPLOAD_NOT_ALLOWED", "Документы можно приложить к черновику или в ответ на запрос банка")
        }
        if (bytes.isEmpty()) throw BadRequestException("EMPTY_FILE", "Файл пустой")
        val type = FileType.detect(bytes)
            ?: throw ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_TYPE", "Загрузите PDF, PNG или JPEG")
        val existing = documents.listByApplication(app.id)
        val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        // Повторная загрузка того же файла не создаёт дубликат
        existing.firstOrNull { it.sha256 == sha }?.let { return queries.views(app, user).first { v -> v.id == it.id } }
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
        return queries.views(app, user).first { it.id == id }
    }

    fun delete(user: CurrentUser, applicationId: UUID, documentId: UUID) {
        val app = access.loadForClient(user, applicationId)
        val doc = documents.findById(documentId)?.takeIf { it.applicationId == app.id } ?: throw NotFoundException("Документ не найден")
        if (!access.canModify(app)) throw ConflictException("DELETE_NOT_ALLOWED", "Заявка уже на рассмотрении — документ удалить нельзя")
        tx.executeWithoutResult {
            documents.delete(doc.id)
            events.append(app, EventTypes.DOCUMENT_REMOVED, ActorType.CLIENT, user.id, user.name,
                payload = mapOf("documentId" to doc.id, "fileName" to doc.fileName))
        }
        storage.delete(doc.storageKey)
    }

    private fun safeName(original: String?, type: FileType): String {
        val base = original?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.filter { it >= ' ' && it !in "<>:\"|?*" }?.trim()?.take(120)
        return if (base.isNullOrBlank()) "document.${type.extension}" else base
    }
}

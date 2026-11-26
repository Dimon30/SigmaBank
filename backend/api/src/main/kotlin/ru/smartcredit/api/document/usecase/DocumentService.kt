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
import ru.smartcredit.api.document.query.DocumentViewsQuery
import java.security.MessageDigest
import java.time.OffsetDateTime
import java.util.HexFormat
import java.util.UUID

import ru.smartcredit.api.document.*
import ru.smartcredit.fns.reports.ParsedReport
@Service
class DocumentService internal constructor(private val preparation: UploadPreparationQuery, private val pipeline: DocumentUploadPipeline, private val queries: DocumentViewsQuery) {
    private val log = LoggerFactory.getLogger(javaClass)
    fun upload(user: CurrentUser, applicationId: UUID, originalName: String?, bytes: ByteArray): DocumentView {
        val prepared = preparation.prepare(user, applicationId, bytes)
        prepared.duplicateId?.let { id -> return queries.views(prepared.application, user).first { it.id == id } }
        val request = DocumentUpload(prepared, user, originalName, bytes)
        val documentId = pipeline.persist(request)
        return queries.views(prepared.application, user).first { it.id == documentId }
    }
}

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
internal class UploadPreparationQuery(private val access: DocumentAccess, private val documents: DocumentRepository, private val limits: UploadDocumentLimits) {
    fun prepare(user: CurrentUser, applicationId: UUID, bytes: ByteArray): UploadPreparation {
        val app = access.loadForUpload(user, applicationId)
        val type = UploadFileValidation.detect(bytes)
        val existing = documents.listByApplication(app.id)
        val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        // Повторная загрузка того же файла не создаёт дубликат
        existing.firstOrNull { it.sha256 == sha }?.let { return UploadPreparation(app, type, sha, it.id) }
        limits.check(existing.size)

        return UploadPreparation(app, type, sha, null)
    }
}

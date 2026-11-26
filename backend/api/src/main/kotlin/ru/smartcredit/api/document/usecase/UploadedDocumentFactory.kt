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
internal class UploadedDocumentFactory(private val recognition: ReportRecognitionService) {
    fun create(u: DocumentUpload): StoredDocument {
        val type = u.type
        val bytes = u.bytes
        val id = UUID.randomUUID()
        val fileName = safeName(u.name, type)
        return recognition.recognize(bytes, type).let { r ->
            StoredDocument(
                id = id, applicationId = u.applicationId, companyId = u.companyId, uploadedBy = u.userId, fileName = fileName,
                contentType = type.contentType, sizeBytes = bytes.size.toLong(), sha256 = u.sha,
                storageKey = "${u.applicationId}/$id.${type.extension}", status = r.status, method = r.method, kind = r.parsed?.kind,
                docInn = r.parsed?.inn, docYear = r.parsed?.year, unit = r.parsed?.unit, lines = r.parsed?.lines.orEmpty(),
                recognitionMs = r.millis, error = r.error, createdAt = OffsetDateTime.now(),
            )
        }
    }
    private fun safeName(original: String?, type: FileType): String {
        val base = original?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.filter { it >= ' ' && it !in "<>:\"|?*" }?.trim()?.take(120)
        return if (base.isNullOrBlank()) "document.${type.extension}" else base
    }
}

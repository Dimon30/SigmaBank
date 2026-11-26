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
internal object UploadFileValidation {
    fun detect(bytes: ByteArray): FileType {
        if (bytes.isEmpty()) throw BadRequestException("EMPTY_FILE", "Файл пустой")
        return FileType.detect(bytes)
            ?: throw ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_TYPE", "Загрузите PDF, PNG или JPEG")
    }
}

@Service
internal class UploadDocumentLimits(private val props: AppProperties) {
    fun check(count: Int) {
        if (count >= props.documents.maxPerApplication) {
            throw UnprocessableException("TOO_MANY_DOCUMENTS", "К заявке можно приложить не больше ${props.documents.maxPerApplication} документов")
        }
    }
}

package ru.smartcredit.api.document.usecase

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.document.FileType

import ru.smartcredit.api.document.*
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

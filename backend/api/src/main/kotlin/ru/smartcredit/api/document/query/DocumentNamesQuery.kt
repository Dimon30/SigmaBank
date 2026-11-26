package ru.smartcredit.api.document.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.document.DocumentRepository
import java.time.OffsetDateTime
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
class DocumentNamesQuery(private val documents: DocumentRepository) {
    fun uploadedFileNamesSince(applicationId: UUID, since: OffsetDateTime): List<String> = documents.fileNamesSince(applicationId, since)
}

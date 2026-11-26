package ru.smartcredit.api.document.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentFile
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.DocumentStorage
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
class DocumentFileQuery(private val documents: DocumentRepository, private val storage: DocumentStorage, private val access: DocumentAccess) {
    fun file(user: CurrentUser, applicationId: UUID, documentId: UUID): DocumentFile {
        val app = access.loadForDownload(user, applicationId)
        val doc = documents.findById(documentId)?.takeIf { it.applicationId == app.id } ?: throw NotFoundException("Документ не найден")
        return DocumentFile(doc.fileName, doc.contentType, storage.get(doc.storageKey))
    }

}

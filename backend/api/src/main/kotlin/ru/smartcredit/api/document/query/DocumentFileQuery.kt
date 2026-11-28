package ru.smartcredit.api.document.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentFile
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.DocumentStorage
import ru.smartcredit.api.document.DocumentVault
import ru.smartcredit.api.document.DocumentReadAudit
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
class DocumentFileQuery(private val documents: DocumentRepository, private val storage: DocumentStorage,
    private val access: DocumentAccess, private val vault: DocumentVault, private val audit: DocumentReadAudit) {
    fun file(user: CurrentUser, applicationId: UUID, documentId: UUID): DocumentFile {
        val app = try { access.loadForDownload(user, applicationId) } catch (error: NotFoundException) {
            audit.record(user, applicationId, documentId, "DENIED")
            throw error
        }
        val doc = documents.findById(documentId)?.takeIf { it.applicationId == app.id } ?: run {
            audit.record(user, applicationId, documentId, "DENIED")
            throw NotFoundException("Документ не найден")
        }
        try {
            val bytes = storage.get(doc.storageKey)
            val plaintext = doc.wrappedFileKey?.let { vault.openFile(bytes, it) } ?: bytes
            audit.record(user, applicationId, documentId, "ALLOWED")
            return DocumentFile(doc.fileName, doc.contentType, plaintext)
        } catch (error: Exception) {
            audit.record(user, applicationId, documentId, "FAILED")
            throw error
        }
    }

}

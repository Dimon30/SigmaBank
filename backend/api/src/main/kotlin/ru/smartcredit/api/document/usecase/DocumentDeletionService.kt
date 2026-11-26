package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.DocumentStorage
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
class DocumentDeletionService(private val documents: DocumentRepository, private val access: DocumentAccess, private val storage: DocumentStorage, private val writer: DocumentDeletionWriter) {
    fun delete(user: CurrentUser, applicationId: UUID, documentId: UUID) {
        val app = access.loadForClient(user, applicationId)
        val doc = documents.findById(documentId)?.takeIf { it.applicationId == app.id } ?: throw NotFoundException("Документ не найден")
        if (!DocumentModificationPolicy.allowed(app)) throw ConflictException("DELETE_NOT_ALLOWED", "Заявка уже на рассмотрении — документ удалить нельзя")
        writer.remove(app, user, doc)
        storage.delete(doc.storageKey)
    }
}

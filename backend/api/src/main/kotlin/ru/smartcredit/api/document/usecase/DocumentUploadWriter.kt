package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.StoredDocument

import ru.smartcredit.api.document.*
@Service
internal class DocumentUploadWriter(private val documents: DocumentRepository, private val events: EventRepository, private val tx: TransactionTemplate) {
    fun save(u: DocumentUpload, stored: StoredDocument) {
        val app = u.prepared.application
        val user = u.user
        tx.executeWithoutResult {
            documents.insert(stored)
            events.append(app, EventTypes.DOCUMENT_UPLOADED, ActorType.CLIENT, user.id, user.name, payload = UploadedDocumentEvent.payload(stored))
        }
    }
}

package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.StoredDocument

import ru.smartcredit.api.document.*
@Service
class DocumentDeletionWriter(private val documents: DocumentRepository, private val events: EventRepository, private val tx: TransactionTemplate) {
    fun remove(app: ru.smartcredit.api.application.Application, user: CurrentUser, doc: StoredDocument) {
        tx.executeWithoutResult {
            documents.delete(doc.id)
            events.append(app, EventTypes.DOCUMENT_REMOVED, ActorType.CLIENT, user.id, user.name,
                payload = mapOf("documentId" to doc.id, "fileName" to doc.fileName))
        }
    }
}

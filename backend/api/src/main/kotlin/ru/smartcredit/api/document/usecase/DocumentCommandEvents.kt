package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.StoredDocument

@Component
class DocumentCommandEvents(private val events: EventRepository) {
    fun uploaded(app: Application, user: CurrentUser, document: StoredDocument) {
        events.append(app, EventTypes.DOCUMENT_UPLOADED, ActorType.CLIENT, user.id, user.name, payload = UploadedDocumentEvent.payload(document))
    }
    fun removed(app: Application, user: CurrentUser, document: StoredDocument) {
        events.append(app, EventTypes.DOCUMENT_REMOVED, ActorType.CLIENT, user.id, user.name,
            payload = mapOf("documentId" to document.id, "fileName" to document.fileName))
    }
}

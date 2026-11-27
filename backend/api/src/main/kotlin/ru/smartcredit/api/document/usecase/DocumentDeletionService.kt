package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

@Service
class DocumentDeletionService(private val writer: DocumentDeletionWriter) {
    fun delete(user: CurrentUser, applicationId: UUID, documentId: UUID) { writer.remove(user, applicationId, documentId) }
}

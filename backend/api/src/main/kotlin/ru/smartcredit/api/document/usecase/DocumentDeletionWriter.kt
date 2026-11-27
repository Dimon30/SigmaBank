package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentFileCleanup
import ru.smartcredit.api.document.DocumentFileTasks
import ru.smartcredit.api.document.DocumentRepository
import java.util.UUID

@Service
class DocumentDeletionWriter(private val documents: DocumentRepository, private val access: DocumentAccess,
    private val events: DocumentCommandEvents, private val files: DocumentFileTasks,
    private val cleanup: DocumentFileCleanup, private val tx: TransactionTemplate) {
    fun remove(user: CurrentUser, applicationId: UUID, documentId: UUID) = tx.executeWithoutResult {
        val app = access.lockForDeletion(user, applicationId)
        val document = documents.findById(documentId)?.takeIf { it.applicationId == app.id } ?: throw NotFoundException("Документ не найден")
        documents.delete(document.id)
        events.removed(app, user, document)
        files.enqueueDeletion(document.storageKey)
        cleanup.afterCommit(document.storageKey)
    }
}

package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentFileTasks
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.StoredDocument
import java.util.UUID

@Service
internal class DocumentUploadWriter(private val documents: DocumentRepository, private val access: DocumentAccess,
    private val limits: UploadDocumentLimits, private val events: DocumentCommandEvents,
    private val files: DocumentFileTasks, private val jobs: ru.smartcredit.api.runtime.BackgroundJobs, private val tx: TransactionTemplate) {
    fun save(upload: DocumentUpload, stored: StoredDocument): UUID = tx.execute {
        val app = access.lockForUpload(upload.user, upload.applicationId)
        val existing = documents.listByApplication(app.id)
        existing.firstOrNull { it.sha256 == stored.sha256 }?.let { return@execute it.id }
        limits.check(existing.size)
        files.keepUpload(stored.storageKey)
        documents.insert(stored)
        if (stored.status == ru.smartcredit.api.document.DocumentStatus.UPLOADED) jobs.enqueue("DOCUMENT", "document:${stored.id}", "{\"id\":\"${stored.id}\"}")
        events.uploaded(app, upload.user, stored)
        stored.id
    }
}

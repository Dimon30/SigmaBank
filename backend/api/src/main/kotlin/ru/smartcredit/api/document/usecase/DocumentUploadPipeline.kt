package ru.smartcredit.api.document.usecase

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import ru.smartcredit.api.document.DocumentStorage
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
internal class DocumentUploadPipeline(private val factory: UploadedDocumentFactory, private val storage: DocumentStorage,
    private val writer: DocumentUploadWriter, private val files: DocumentFileTasks, private val cleanup: DocumentFileCleanup) {
    private val log = LoggerFactory.getLogger(javaClass)
    fun persist(request: DocumentUpload): UUID {
        val stored = factory.create(request)
        files.stageUpload(stored.storageKey)
        try {
            storage.put(stored.storageKey, request.bytes)
            val savedId = writer.save(request, stored)
            if (savedId != stored.id) cleanup.discardUpload(stored.storageKey)
            log.info("Документ {} к заявке {} сохранён", savedId, request.applicationId)
            return savedId
        } catch (error: Exception) {
            cleanup.discardUpload(stored.storageKey)
            throw error
        }
    }
}

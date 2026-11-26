package ru.smartcredit.api.document.usecase

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import ru.smartcredit.api.document.DocumentStorage
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
internal class DocumentUploadPipeline(private val factory: UploadedDocumentFactory, private val storage: DocumentStorage,
    private val writer: DocumentUploadWriter) {
    private val log = LoggerFactory.getLogger(javaClass)
    fun persist(request: DocumentUpload): UUID {
        val stored = factory.create(request)
        storage.put(stored.storageKey, request.bytes)
        writer.save(request, stored)
        log.info("Документ {} к заявке {}: {} ({}, {} мс)", stored.id, request.applicationId, stored.status, stored.method, stored.recognitionMs)
        return stored.id
    }
}

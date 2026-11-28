package ru.smartcredit.api.document.usecase

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.document.DocumentStorage
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
internal class DocumentUploadPipeline(private val factory: UploadedDocumentFactory, private val storage: DocumentStorage,
    private val writer: DocumentUploadWriter, private val files: DocumentFileTasks, private val cleanup: DocumentFileCleanup,
    private val vault: DocumentVault, private val json: Jsonb, private val gate: DocumentMutationGate) {
    private val log = LoggerFactory.getLogger(javaClass)
    fun persist(request: DocumentUpload): UUID = gate.withMutation { persistLocked(request) }

    private fun persistLocked(request: DocumentUpload): UUID {
        val original = factory.create(request)
        val metadata = json.write(mapOf(
            "fileName" to original.fileName, "sha256" to original.sha256, "method" to original.method?.name,
            "kind" to original.kind?.name, "docInn" to original.docInn, "docYear" to original.docYear,
            "unit" to original.unit?.name, "lines" to original.lines, "recognitionMs" to original.recognitionMs,
            "error" to original.error,
        )).encodeToByteArray()
        val sealed = vault.seal(request.bytes, metadata)
        val stored = original.copy(wrappedFileKey = sealed.wrappedKey, encryptedMetadata = sealed.metadata)
        files.stageUpload(stored.storageKey)
        try {
            storage.put(stored.storageKey, sealed.file)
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

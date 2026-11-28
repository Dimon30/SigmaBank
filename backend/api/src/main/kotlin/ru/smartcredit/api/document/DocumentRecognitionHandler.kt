package ru.smartcredit.api.document

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import ru.smartcredit.api.runtime.*
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.ActorType
import java.util.UUID

@Component
class DocumentRecognitionHandler(private val jobs: BackgroundJobs, private val documents: DocumentRepository,
    private val storage: DocumentStorage, private val recognition: ReportRecognitionService, private val jdbc: JdbcClient,
    private val json: Jsonb, private val applications: ApplicationRepository, private val events: EventRepository,
    private val vault: DocumentVault) : BackgroundHandler {
    override val kind="DOCUMENT"
    override val role="document"
    override fun lockParentForFailure(job: BackgroundJob) {
        val id = UUID.fromString(json.tree(job.payload).path("id").asString())
        documents.findById(id)?.let { applications.lockById(it.applicationId) }
    }

    override fun exhausted(job: BackgroundJob) {
        val id=UUID.fromString(json.tree(job.payload).path("id").asString())
        documents.markRecognitionFailed(id, "Обработка временно недоступна — загрузите документ повторно")
        documents.findById(id)?.let { doc -> applications.findById(doc.applicationId)?.let { app ->
            events.append(app,"DOCUMENT_RECOGNIZED",ActorType.SYSTEM,null,null,payload=mapOf("documentId" to id))
        } }
    }
    override fun execute(job: BackgroundJob) {
        val id=UUID.fromString(json.tree(job.payload).path("id").asString())
        val doc=documents.findById(id) ?: run { jobs.complete(job); return }
        jdbc.sql("update documents set status='PROCESSING' where id=:id and status='UPLOADED'").param("id",id).update()
        val bytes=vault.openFile(storage.get(doc.storageKey), requireNotNull(doc.wrappedFileKey) { "Document encryption key is missing" })
        val type=FileType.entries.first { it.contentType==doc.contentType }
        val result=recognition.recognize(bytes,type)
        // Uploads and deletion also lock the application before changing its documents.
        jobs.complete(job, lockParent = { applications.lockById(doc.applicationId) }) {
            val changed=documents.updateRecognition(doc, result)
            if (changed==1) applications.findById(doc.applicationId)?.let { app ->
                events.append(app,"DOCUMENT_RECOGNIZED",ActorType.SYSTEM,null,null,payload=mapOf("documentId" to id))
            }
        }
    }
}

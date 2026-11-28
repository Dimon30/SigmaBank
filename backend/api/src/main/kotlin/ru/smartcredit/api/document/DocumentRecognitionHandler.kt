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
    private val json: Jsonb, private val applications: ApplicationRepository, private val events: EventRepository) : BackgroundHandler {
    override val kind="DOCUMENT"
    override val role="document"
    override fun exhausted(job: BackgroundJob) {
        val id=UUID.fromString(json.tree(job.payload).path("id").asString())
        jdbc.sql("update documents set status='FAILED',error='Обработка временно недоступна — загрузите документ повторно' where id=:id")
            .param("id",id).update()
        documents.findById(id)?.let { doc -> applications.findById(doc.applicationId)?.let { app ->
            events.append(app,"DOCUMENT_RECOGNIZED",ActorType.SYSTEM,null,null,payload=mapOf("documentId" to id))
        } }
    }
    override fun execute(job: BackgroundJob) {
        val id=UUID.fromString(json.tree(job.payload).path("id").asString())
        val doc=documents.findById(id) ?: run { jobs.complete(job); return }
        jdbc.sql("update documents set status='PROCESSING' where id=:id and status='UPLOADED'").param("id",id).update()
        val bytes=storage.get(doc.storageKey)
        val type=FileType.entries.first { it.contentType==doc.contentType }
        val result=recognition.recognize(bytes,type)
        jobs.complete(job) {
            val changed=jdbc.sql("""update documents set status=:status,method=:method,kind=:kind,doc_inn=:inn,doc_year=:year,
                unit=:unit,lines=cast(:lines as jsonb),recognition_ms=:ms,error=:error where id=:id""")
                .param("id",id).param("status",result.status.name).param("method",result.method?.name)
                .param("kind",result.parsed?.kind?.name).param("inn",result.parsed?.inn).param("year",result.parsed?.year)
                .param("unit",result.parsed?.unit?.name).param("lines",json.write(result.parsed?.lines.orEmpty()))
                .param("ms",result.millis).param("error",result.error).update()
            if (changed==1) applications.findById(doc.applicationId)?.let { app ->
                events.append(app,"DOCUMENT_RECOGNIZED",ActorType.SYSTEM,null,null,payload=mapOf("documentId" to id))
            }
        }
    }
}

package ru.smartcredit.api.document.usecase

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.document.query.DocumentViewsQuery
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
class DocumentService internal constructor(private val preparation: UploadPreparationQuery, private val pipeline: DocumentUploadPipeline, private val queries: DocumentViewsQuery, private val jobs: ru.smartcredit.api.runtime.BackgroundJobs) {
    fun upload(user: CurrentUser, applicationId: UUID, originalName: String?, bytes: ByteArray): DocumentView {
        val prepared = preparation.prepare(user, applicationId, bytes)
        prepared.duplicateId?.let { id ->
            if (jobs.state("document:$id")=="FAILED") jobs.enqueue("DOCUMENT","document:$id","{\"id\":\"$id\"}")
            return queries.views(prepared.application, user).first { it.id == id }
        }
        val request = DocumentUpload(prepared, user, originalName, bytes)
        val documentId = pipeline.persist(request)
        return queries.views(prepared.application, user).first { it.id == documentId }
    }
}

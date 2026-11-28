package ru.smartcredit.api.document.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.DocumentAccess
import ru.smartcredit.api.document.DocumentRepository
import ru.smartcredit.api.document.DocumentView
import java.util.UUID

import ru.smartcredit.api.document.*
@Service
class DocumentViewsQuery internal constructor(private val documents: DocumentRepository, private val access: DocumentAccess, private val context: DocumentViewContextQuery, private val projector: DocumentViewProjector) {
    fun list(user: CurrentUser, applicationId: UUID): List<DocumentView> = views(access.loadForClient(user, applicationId), user)
    fun canSeeMetadata(user: CurrentUser, app: Application): Boolean = access.canSeeDocumentMetadata(user, app)
    fun views(app: Application, viewer: CurrentUser?): List<DocumentView> {
        if (viewer?.isEmployee == true && !access.canSeeDocumentMetadata(viewer, app)) return emptyList()
        val docs = documents.listByApplication(app.id)
        if (docs.isEmpty()) return emptyList()
        return projector.project(docs, context.read(app, viewer, docs))
    }
}

package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.Dossier
import java.util.UUID
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.document.query.DocumentViewsQuery

@Service
class BankDossierQueryService(private val context: DossierContextQuery, private val sources: DossierSourcesQuery,
    private val credit: DossierCreditQuery, private val timeline: BankTimelineQueryService,
    private val applications: ApplicationRepository, private val documents: DocumentViewsQuery) {
    fun dossier(user: CurrentUser, id: UUID): Dossier {
        val context = context.read(user, id)
        val app = applications.findById(id) ?: throw NotFoundException("Заявка не найдена")
        val canSeeDocuments = documents.canSeeMetadata(user, app)
        val events = timeline.list(id).filterNot { !canSeeDocuments && it.type in setOf("DOCUMENT_UPLOADED", "DOCUMENT_REMOVED", "DOCUMENT_RECOGNIZED") }
        return Dossier(context, sources.read(id), credit.read(id), events)
    }
}

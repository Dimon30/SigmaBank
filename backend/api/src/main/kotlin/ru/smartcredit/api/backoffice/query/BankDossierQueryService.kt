package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.Dossier
import java.util.UUID

@Service
class BankDossierQueryService(private val context: DossierContextQuery, private val sources: DossierSourcesQuery,
    private val credit: DossierCreditQuery, private val timeline: BankTimelineQueryService) {
    fun dossier(user: CurrentUser, id: UUID): Dossier {
        val context = context.read(user, id)
        return Dossier(context, sources.read(id), credit.read(id), timeline.list(id))
    }
}

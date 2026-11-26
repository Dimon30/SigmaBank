package ru.smartcredit.api.assistant

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.query.BankDossierQueryService
import java.util.UUID

internal data class ExplanationInput(val template: String, val facts: Map<String, Any?>)
internal data class SummaryInput(val key: String, val template: DossierSummary, val facts: Map<String, Any?>)
@Service
internal class ApplicationExplanationContext(private val applications: ApplicationQueryService) {
    fun read(user: CurrentUser, id: UUID): ExplanationInput {
        val app = applications.view(user, id)
        return ExplanationInput(ApplicationExplanationTemplate.render(app), ApplicationAssistantFacts.read(app))
    }
}
@Service
internal class DossierSummaryContext(private val bank: BankDossierQueryService) {
    fun read(user: CurrentUser, id: UUID): SummaryInput {
        val dossier = bank.dossier(user, id)
        val key = "$id:${dossier.timeline.lastOrNull()?.id}:${dossier.documents.size}"
        return SummaryInput(key, DossierSummaryTemplate.render(dossier), DossierAssistantFacts.read(dossier))
    }
}

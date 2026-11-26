package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.Dossier
import java.util.UUID

/** Собирает досье из независимых проекций; вызывающая команда сохраняет свою транзакцию. */
@Service
class BankDossierQueryService(
    private val context: DossierContextQuery,
    private val sources: DossierSourcesQuery,
    private val timeline: BankTimelineQueryService,
    private val assessmentView: DossierAssessmentQuery,
    private val scoringView: DossierScoringQuery,
    private val contractView: DossierContractQuery,
) {
    fun dossier(user: CurrentUser, id: UUID): Dossier {
        val context = context.read(user, id)
        val sourceData = sources.read(id)
        val assessmentView = assessmentView.read(id)

        return Dossier(
            application = context.application,
            company = context.company,
            taxpayer = sourceData.taxpayer,
            statements = sourceData.statements,
            creditReport = sourceData.creditReport,
            turnover = sourceData.turnover,
            sources = sourceData.states,
            scoring = scoringView.read(id),
            decisions = assessmentView.decisions,
            recommendedOffer = assessmentView.recommendedOffer,
            offer = assessmentView.offer,
            infoRequest = assessmentView.infoRequest,
            contract = contractView.read(id),
            documents = context.documents,
            timeline = timeline.list(id),
            actions = context.actions,
        )
    }
}

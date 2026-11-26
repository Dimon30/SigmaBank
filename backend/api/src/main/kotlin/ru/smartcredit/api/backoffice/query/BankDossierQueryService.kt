package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.Dossier
import ru.smartcredit.api.backoffice.DossierActionPolicy
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyService
import ru.smartcredit.api.document.query.DocumentQueryService
import java.util.UUID

/** Собирает досье из независимых проекций; вызывающая команда сохраняет свою транзакцию. */
@Service
class BankDossierQueryService(
    private val applications: ApplicationRepository,
    private val companyService: CompanyService,
    private val sources: DossierSourcesQuery,
    private val documents: DocumentQueryService,
    private val timeline: BankTimelineQueryService,
    private val applicationView: DossierApplicationQuery,
    private val assessmentView: DossierAssessmentQuery,
    private val scoringView: DossierScoringQuery,
    private val contractView: DossierContractQuery,
    private val actions: DossierActionPolicy,
) {
    fun dossier(user: CurrentUser, id: UUID): Dossier {
        val app = applications.findById(id)?.takeIf { it.status != ApplicationStatus.DRAFT } ?: throw NotFoundException("Заявка не найдена")
        val sourceData = sources.read(app.id)
        val assessmentView = assessmentView.read(app.id)

        return Dossier(
            application = applicationView.read(app),
            company = companyService.view(app.companyId),
            taxpayer = sourceData.taxpayer,
            statements = sourceData.statements,
            creditReport = sourceData.creditReport,
            turnover = sourceData.turnover,
            sources = sourceData.states,
            scoring = scoringView.read(app.id),
            decisions = assessmentView.decisions,
            recommendedOffer = assessmentView.recommendedOffer,
            offer = assessmentView.offer,
            infoRequest = assessmentView.infoRequest,
            contract = contractView.read(app.id),
            documents = documents.views(app, user),
            timeline = timeline.list(app.id),
            actions = actions.actions(app, user),
        )
    }
}

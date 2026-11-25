package ru.smartcredit.api.backoffice

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.query.AssessmentSourceQueryService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyService
import ru.smartcredit.api.document.DocumentQueryService
import java.util.UUID

/** Собирает досье из независимых проекций; вызывающая команда сохраняет свою транзакцию. */
@Service
class BankDossierQueryService(
    private val applications: ApplicationRepository,
    private val companyService: CompanyService,
    private val sources: AssessmentSourceQueryService,
    private val documents: DocumentQueryService,
    private val timeline: BankTimelineQueryService,
    private val applicationView: DossierApplicationQuery,
    private val assessmentView: DossierAssessmentQuery,
    private val scoringView: DossierScoringQuery,
    private val contractView: DossierContractQuery,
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
            sources = sourceData.states.map {
                SourceView(it.source, it.source.title, it.status, SOURCE_STATUS[it.status] ?: it.status, it.latencyMs, it.error, it.createdAt)
            },
            scoring = scoringView.read(app.id),
            decisions = assessmentView.decisions,
            recommendedOffer = assessmentView.recommendedOffer,
            offer = assessmentView.offer,
            infoRequest = assessmentView.infoRequest,
            contract = contractView.read(app.id),
            documents = documents.views(app, user),
            timeline = timeline.list(app.id),
            actions = DossierActions(
                canAssign = app.status == ApplicationStatus.MANUAL_REVIEW && app.assigneeId != user.id,
                canDecide = app.status == ApplicationStatus.MANUAL_REVIEW,
                canRequestInfo = Transitions.allowed(app.status, ApplicationStatus.INFO_REQUESTED, ActorType.EMPLOYEE),
                decisionLimit = if (user.role == Role.HEAD) null else EmployeeDecisionPolicy.ANALYST_LIMIT,
            ),
        )
    }


    companion object { private val SOURCE_STATUS = mapOf("OK" to "получены", "NOT_FOUND" to "нет данных", "UNAVAILABLE" to "недоступен") }
}

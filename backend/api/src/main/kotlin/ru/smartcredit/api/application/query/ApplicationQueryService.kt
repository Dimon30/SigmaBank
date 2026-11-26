package ru.smartcredit.api.application.query

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.EventRepository
import org.springframework.stereotype.Service
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.query.DocumentQueryService
import java.util.UUID

/** Представления заявки для клиента; может вызываться внутри транзакции команды. */
@Service
class ApplicationQueryService(
    private val events: EventRepository,
    private val productTerms: ApplicationTermsQuery,
    private val presentation: ApplicationPresentationQuery,
    private val assessment: ApplicationAssessmentQuery,
    private val contract: ApplicationContractQuery,
    private val documents: DocumentQueryService,
    private val access: ApplicationAccess,
) {
    fun view(user: CurrentUser, id: UUID): ApplicationView {
        val app = load(user, id)
        val terms = productTerms.read(app)
        val presentation = presentation.read(app)
        return ApplicationView(
            id = app.id,
            number = app.number,
            status = app.status,
            statusTitle = app.status.title,
            stage = presentation.stage,
            progress = presentation.progress,
            product = terms.product,
            amount = app.amount,
            termMonths = app.termMonths,
            purpose = terms.purpose,
            purposeDescription = app.purposeDescription,
            form = presentation.form,
            bkiConsent = app.bkiConsentAt != null,
            requiredDocuments = terms.requiredDocuments,
            estimate = terms.estimate,
            canEdit = presentation.canEdit,
            canCancel = presentation.canCancel,
            version = app.version,
            createdAt = app.createdAt,
            updatedAt = app.updatedAt,
            submittedAt = app.submittedAt,
            decision = assessment.decision(app),
            offer = assessment.offer(app, terms.requestedProduct),
            infoRequest = assessment.infoRequest(app),
            contract = contract.view(app.id),
            documents = documents.views(app, user),
            timeline = events.listByApplication(app.id).mapNotNull(ClientTimeline::clientTimelineItem),
        )
    }

    private fun load(user: CurrentUser, id: UUID): Application = access.load(user, id)
}

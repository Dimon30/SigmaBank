package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.query.DossierReadAccess
import ru.smartcredit.api.common.BadRequestException
import java.util.UUID

/** Запрос информации внутри транзакции BankService. */
@Component
internal class BankInformationCommand(
    private val dossierAccess: DossierReadAccess,
    private val transitions: ApplicationTransitions,
    private val assessments: CreditDecisionRepository,
) {
    fun requestInfo(user: CurrentUser, id: UUID, question: String, requiredDocuments: List<String>) {
        val app = dossierAccess.loadForReview(user, id)
        Transitions.check(app.status, ApplicationStatus.INFO_REQUESTED, ActorType.EMPLOYEE)
        if (question.isBlank()) throw BadRequestException("NO_QUESTION", "Сформулируйте вопрос клиенту")
        assessments.saveInfoRequest(app.id, "EMPLOYEE", user.id,
            InfoRequestDraft("SPECIALIST_QUESTION", question.trim(), requiredDocuments.filter { it.isNotBlank() }))
        transitions.transition(app, ApplicationStatus.INFO_REQUESTED, ActorType.EMPLOYEE, user, EventTypes.STATUS_CHANGED,
            mapOf("message" to "Специалист банка задал вопрос по заявке", "employee" to user.name))
    }
}

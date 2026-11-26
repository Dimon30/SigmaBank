package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.assessment.Reason

import ru.smartcredit.api.application.Application
import java.util.UUID
internal data class TechnicalReviewDecision(val id: Long, val message: String)
@Component
internal class FailedConveyorAccess(private val applications: ApplicationRepository) {
    fun load(task: ConveyorTask): Application? {
        val app = applications.findById(task.applicationId)
            ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")
        if (!Transitions.allowed(app.status, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM)) return null
        return app
    }
}
@Component
internal class TechnicalDecisionWriter(private val assessments: CreditDecisionRepository) {
    fun save(applicationId: UUID, reason: String): TechnicalReviewDecision {
        val decision = PolicyDecision(Outcome.MANUAL_REVIEW,
            listOf(Reason("TECHNICAL", "Техническая ошибка конвейера: $reason", "Заявку рассмотрит специалист банка")),
            "Заявку рассмотрит специалист банка — обычно это занимает до одного рабочего дня.", null, null, null, emptyMap())
        val id = assessments.saveDecision(applicationId, decision, "SYSTEM", null, null)
        return TechnicalReviewDecision(id, decision.clientMessage)
    }
}
@Component
internal class TechnicalReviewTransition(private val transitions: ApplicationTransitions) {
    fun apply(app: Application, result: TechnicalReviewDecision) {
        transitions.transition(app, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to result.id, "message" to result.message))
    }
}

package ru.smartcredit.api.conveyor

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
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

/** Передача специалисту после исчерпания технических повторов этапа. */
@Component
class ConveyorFailureHandler(
    private val applications: ApplicationRepository,
    private val transitions: ApplicationTransitions,
    private val assessments: CreditDecisionRepository,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun escalate(task: ConveyorTask, reason: String) = tx.executeWithoutResult {
        val app = applications.findById(task.applicationId)
            ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")
        if (!Transitions.allowed(app.status, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM)) return@executeWithoutResult
        val decision = PolicyDecision(Outcome.MANUAL_REVIEW,
            listOf(Reason("TECHNICAL", "Техническая ошибка конвейера: $reason", "Заявку рассмотрит специалист банка")),
            "Заявку рассмотрит специалист банка — обычно это занимает до одного рабочего дня.", null, null, null, emptyMap())
        val id = assessments.saveDecision(app.id, decision, "SYSTEM", null, null)
        transitions.transition(app, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to id, "message" to decision.clientMessage))
        log.warn("Заявка {} передана специалисту после сбоев этапа {}", app.id, task.stage)
    }
}

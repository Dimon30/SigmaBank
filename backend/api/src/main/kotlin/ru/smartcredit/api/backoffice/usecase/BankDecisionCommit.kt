package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.assessment.Reason

@Component
internal class EmployeeDecisionFactory {
    fun create(context: EmployeeDecisionContext, terms: EmployeeOfferPreparation): PolicyDecision {
        val request = context.request
        return PolicyDecision(request.outcome,
            listOf(Reason("EMPLOYEE_DECISION", request.comment?.takeIf { it.isNotBlank() } ?: "Решение специалиста", request.clientMessage.trim())),
            request.clientMessage.trim(), terms.offer, null, null, mapOf("decidedBy" to context.user.name))
    }
}

@Component
internal class EmployeeDecisionWriter(private val decisions: CreditDecisionRepository, private val factory: EmployeeDecisionFactory) {
    fun write(context: EmployeeDecisionContext, terms: EmployeeOfferPreparation): CommittedEmployeeDecision {
        val decision = factory.create(context, terms)
        val id = decisions.saveDecision(context.application.id, decision, "EMPLOYEE", context.user.id,
            terms.scoringId, context.request.comment)
        terms.offer?.let { decisions.saveOffer(context.application.id, id, terms.productId, it) }
        return CommittedEmployeeDecision(id, decision.clientMessage)
    }
}

@Component
internal class EmployeeDecisionTransition(private val transitions: ApplicationTransitions) {
    fun apply(context: EmployeeDecisionContext, decision: CommittedEmployeeDecision) {
        transitions.transition(context.application, context.target, ActorType.EMPLOYEE, context.user, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to decision.id, "message" to decision.clientMessage, "employee" to context.user.name))
    }
}

package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.ScoringResultRepository
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.EmployeeDecisionPolicy
import ru.smartcredit.api.backoffice.EmployeeDecisionRequest
import ru.smartcredit.api.backoffice.EmployeeInfoRequest
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Idempotency
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.product.ProductRepository
import java.math.BigDecimal
import java.util.UUID

/** Команды сотрудника банка. Фасад дополняет результат актуальным досье в той же транзакции. */
@Service
@Transactional
class BankDecisionService(
    private val applications: ApplicationRepository,
    private val transitions: ApplicationTransitions,
    private val events: EventRepository,
    private val assessments: CreditDecisionRepository,
    private val scoringResults: ScoringResultRepository,
    private val products: ProductRepository,
    private val idempotency: Idempotency,
) {
    fun assign(user: CurrentUser, id: UUID) {
        val app = load(id)
        if (app.status != ApplicationStatus.MANUAL_REVIEW) throw ConflictException("NOT_IN_REVIEW", "Взять в работу можно только заявку на ручном рассмотрении")
        applications.assign(id, user.id)
        events.append(app, EventTypes.ASSIGNED, ActorType.EMPLOYEE, user.id, user.name, payload = mapOf("assignee" to user.name))
    }

    fun decide(user: CurrentUser, id: UUID, r: EmployeeDecisionRequest, idempotencyKey: String) {
        if (!idempotency.claim(user.id, idempotencyKey, "decide:$id")) return
        val app = load(id)
        val target = when (r.outcome) {
            Outcome.APPROVED -> ApplicationStatus.APPROVED
            Outcome.COUNTER_OFFER -> ApplicationStatus.COUNTER_OFFER
            Outcome.REJECTED -> ApplicationStatus.REJECTED
            else -> throw BadRequestException("BAD_OUTCOME", "Специалист может одобрить, предложить иные условия или отказать")
        }
        Transitions.check(app.status, target, ActorType.EMPLOYEE)
        if (r.clientMessage.isBlank()) throw BadRequestException("NO_CLIENT_MESSAGE", "Напишите объяснение для клиента")
        val product = products.findById(app.productId!!)!!

        val offer: OfferTerms? = if (target == ApplicationStatus.REJECTED) null else {
            val grade = scoringResults.latestScoring(app.id)?.grade?.let(Grade::valueOf)
            EmployeeDecisionPolicy.offer(product, r.amount ?: app.amount!!, r.termMonths ?: app.termMonths!!,
                r.rate, grade, user.role)
        }

        val decision = PolicyDecision(
            outcome = r.outcome,
            reasons = listOf(Reason("EMPLOYEE_DECISION", r.comment?.takeIf { it.isNotBlank() } ?: "Решение специалиста", r.clientMessage.trim())),
            clientMessage = r.clientMessage.trim(),
            offer = offer, infoRequest = null, recommendation = null,
            metrics = mapOf("decidedBy" to user.name),
        )
        val decisionId = assessments.saveDecision(app.id, decision, "EMPLOYEE", user.id, scoringResults.latestScoring(app.id)?.id, r.comment)
        offer?.let { assessments.saveOffer(app.id, decisionId, product.id, it) }
        transitions.transition(app, target, ActorType.EMPLOYEE, user, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to decisionId, "message" to decision.clientMessage, "employee" to user.name))
    }

    fun requestInfo(user: CurrentUser, id: UUID, r: EmployeeInfoRequest) {
        val app = load(id)
        Transitions.check(app.status, ApplicationStatus.INFO_REQUESTED, ActorType.EMPLOYEE)
        if (r.question.isBlank()) throw BadRequestException("NO_QUESTION", "Сформулируйте вопрос клиенту")
        assessments.saveInfoRequest(app.id, "EMPLOYEE", user.id,
            InfoRequestDraft("SPECIALIST_QUESTION", r.question.trim(), r.requiredDocuments.filter { it.isNotBlank() }))
        transitions.transition(app, ApplicationStatus.INFO_REQUESTED, ActorType.EMPLOYEE, user, EventTypes.STATUS_CHANGED,
            mapOf("message" to "Специалист банка задал вопрос по заявке", "employee" to user.name))
    }

    private fun load(id: UUID): Application = applications.findById(id) ?: throw NotFoundException("Заявка не найдена")

    companion object {
        /** Лимит решения кредитного аналитика; выше — только руководитель. */
        val ANALYST_LIMIT: BigDecimal = EmployeeDecisionPolicy.ANALYST_LIMIT
    }
}

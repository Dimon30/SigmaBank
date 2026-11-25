package ru.smartcredit.api.backoffice

import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationService
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Idempotency
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.common.UnprocessableException
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.ProductRepository
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

/** Команды сотрудника банка. Фасад дополняет результат актуальным досье в той же транзакции. */
@Service
@Transactional
class BankDecisionService(
    private val applications: ApplicationRepository,
    private val applicationService: ApplicationService,
    private val events: EventRepository,
    private val assessments: AssessmentRepository,
    private val products: ProductRepository,
    private val idempotency: Idempotency,
    private val jdbc: JdbcClient,
) {
    fun assign(user: CurrentUser, id: UUID) {
        val app = load(id)
        if (app.status != ApplicationStatus.MANUAL_REVIEW) throw ConflictException("NOT_IN_REVIEW", "Взять в работу можно только заявку на ручном рассмотрении")
        jdbc.sql("update applications set assignee_id = :user, updated_at = now() where id = :id").param("user", user.id).param("id", id).update()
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
            val grade = assessments.latestScoring(app.id)?.grade?.let(Grade::valueOf)
            val amount = r.amount ?: app.amount!!
            val term = r.termMonths ?: app.termMonths!!
            val rate = r.rate ?: product.baseRate.add(grade?.ratePremium ?: BigDecimal.ZERO)
            val problems = buildList {
                if (amount < product.minAmount || amount > product.maxAmount) add("Сумма вне лимитов продукта: ${CreditPolicy.rub(product.minAmount)} — ${CreditPolicy.rub(product.maxAmount)}")
                if (term < product.minTermMonths || term > product.maxTermMonths) add("Срок вне лимитов продукта: ${product.minTermMonths}–${product.maxTermMonths} мес.")
                if (rate < product.baseRate) add("Ставка не может быть ниже базовой ставки продукта ${product.baseRate}%")
            }
            if (problems.isNotEmpty()) throw UnprocessableException("BAD_TERMS", problems.joinToString("; "))
            if (user.role != Role.HEAD && amount > ANALYST_LIMIT) {
                throw ApiException(HttpStatus.FORBIDDEN, "ABOVE_ANALYST_LIMIT",
                    "Сумма выше лимита аналитика ${CreditPolicy.rub(ANALYST_LIMIT)} — нужно решение руководителя")
            }
            OfferTerms(product.code, amount, term, rate.setScale(2, RoundingMode.HALF_UP), LoanMath.annuityPayment(amount, rate, term))
        }

        val decision = PolicyDecision(
            outcome = r.outcome,
            reasons = listOf(Reason("EMPLOYEE_DECISION", r.comment?.takeIf { it.isNotBlank() } ?: "Решение специалиста", r.clientMessage.trim())),
            clientMessage = r.clientMessage.trim(),
            offer = offer, infoRequest = null, recommendation = null,
            metrics = mapOf("decidedBy" to user.name),
        )
        val decisionId = assessments.saveDecision(app.id, decision, "EMPLOYEE", user.id, assessments.latestScoring(app.id)?.id, r.comment)
        offer?.let { assessments.saveOffer(app.id, decisionId, product.id, it) }
        applicationService.transition(app, target, ActorType.EMPLOYEE, user, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to decisionId, "message" to decision.clientMessage, "employee" to user.name))
    }

    fun requestInfo(user: CurrentUser, id: UUID, r: EmployeeInfoRequest) {
        val app = load(id)
        Transitions.check(app.status, ApplicationStatus.INFO_REQUESTED, ActorType.EMPLOYEE)
        if (r.question.isBlank()) throw BadRequestException("NO_QUESTION", "Сформулируйте вопрос клиенту")
        assessments.saveInfoRequest(app.id, "EMPLOYEE", user.id,
            InfoRequestDraft("SPECIALIST_QUESTION", r.question.trim(), r.requiredDocuments.filter { it.isNotBlank() }))
        applicationService.transition(app, ApplicationStatus.INFO_REQUESTED, ActorType.EMPLOYEE, user, EventTypes.STATUS_CHANGED,
            mapOf("message" to "Специалист банка задал вопрос по заявке", "employee" to user.name))
    }

    private fun load(id: UUID): Application = applications.findById(id) ?: throw NotFoundException("Заявка не найдена")

    companion object {
        /** Лимит решения кредитного аналитика; выше — только руководитель. */
        val ANALYST_LIMIT: BigDecimal = BigDecimal(30_000_000)
    }
}

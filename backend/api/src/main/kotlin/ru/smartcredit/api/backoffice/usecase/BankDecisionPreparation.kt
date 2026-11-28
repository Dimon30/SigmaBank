package ru.smartcredit.api.backoffice.usecase

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.ScoringResultRepository
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.EmployeeDecisionPolicy
import ru.smartcredit.api.backoffice.EmployeeDecisionRequest
import ru.smartcredit.api.backoffice.query.DossierReadAccess
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.product.ProductRepository
import java.util.UUID

@Component
internal class BankDecisionGuard {
    fun target(app: Application, request: EmployeeDecisionRequest): ApplicationStatus {
        val target = when (request.outcome) {
            Outcome.APPROVED -> ApplicationStatus.APPROVED
            Outcome.COUNTER_OFFER -> ApplicationStatus.COUNTER_OFFER
            Outcome.REJECTED -> ApplicationStatus.REJECTED
            else -> throw BadRequestException("BAD_OUTCOME", "Специалист может одобрить, предложить иные условия или отказать")
        }
        Transitions.check(app.status, target, ActorType.EMPLOYEE)
        if (request.clientMessage.isBlank()) throw BadRequestException("NO_CLIENT_MESSAGE", "Напишите объяснение для клиента")
        return target
    }
}

@Component
internal class EmployeeDecisionContextQuery(private val access: DossierReadAccess, private val guard: BankDecisionGuard) {
    fun read(user: CurrentUser, id: UUID, request: EmployeeDecisionRequest): EmployeeDecisionContext {
        val app = access.loadForReview(user, id)
        return EmployeeDecisionContext(app, user, request, guard.target(app, request))
    }
}

@Component
internal class EmployeeOfferFactsQuery(private val products: ProductRepository, private val scoring: ScoringResultRepository) {
    fun read(request: EmployeeOfferRequest): EmployeeOfferFacts {
        val product = products.findById(request.productId!!)!!
        val score = scoring.latestScoring(request.applicationId)
        val grade = if (request.createsOffer) score?.grade?.let(Grade::valueOf) else null
        return EmployeeOfferFacts(product, grade, score?.id)
    }
}

@Component
internal class EmployeeOfferCalculator {
    fun calculate(request: EmployeeOfferRequest, facts: EmployeeOfferFacts): EmployeeOfferPreparation {
        val offer = if (request.createsOffer) EmployeeDecisionPolicy.offer(facts.product, request.amount!!,
            request.termMonths!!, request.rate, facts.grade, request.role) else null
        return EmployeeOfferPreparation(facts.product.id, offer, facts.scoringId)
    }
}

@Component
internal class EmployeeOfferPreparationQuery(private val facts: EmployeeOfferFactsQuery, private val calculator: EmployeeOfferCalculator) {
    fun read(context: EmployeeDecisionContext): EmployeeOfferPreparation {
        val request = context.offerRequest
        return calculator.calculate(request, facts.read(request))
    }
}

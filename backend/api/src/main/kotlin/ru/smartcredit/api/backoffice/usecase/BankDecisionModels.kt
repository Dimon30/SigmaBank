package ru.smartcredit.api.backoffice.usecase

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.backoffice.EmployeeDecisionRequest
import ru.smartcredit.api.product.Product
import java.math.BigDecimal
import java.util.UUID

internal data class EmployeeOfferRequest(val applicationId: UUID, val productId: UUID?, val amount: BigDecimal?,
    val termMonths: Int?, val rate: BigDecimal?, val role: Role, val createsOffer: Boolean)
internal data class EmployeeDecisionContext(val application: Application, val user: CurrentUser,
    val request: EmployeeDecisionRequest, val target: ApplicationStatus) {
    val offerRequest: EmployeeOfferRequest get() = EmployeeOfferRequest(application.id, application.productId,
        request.amount ?: application.amount, request.termMonths ?: application.termMonths, request.rate,
        user.role, target != ApplicationStatus.REJECTED)
}
internal data class EmployeeOfferFacts(val product: Product, val grade: Grade?, val scoringId: Long?)
internal data class EmployeeOfferPreparation(val productId: UUID, val offer: OfferTerms?, val scoringId: Long?)
internal data class CommittedEmployeeDecision(val id: Long, val clientMessage: String)

package ru.smartcredit.api.application.usecase

import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.Idempotency
import java.time.OffsetDateTime
import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

/** Ответ клиента на предложение банка внутри транзакции ApplicationService. */
@Component
internal class ApplicationOfferCommands(
    private val access: ApplicationAccess,
    private val assessments: CreditDecisionRepository,
    private val transitions: ApplicationTransitions,
    private val idempotency: Idempotency,
) {
    fun acceptOffer(user: CurrentUser, id: UUID, idempotencyKey: String) {
        if (!idempotency.claim(user.id, idempotencyKey, "accept:$id")) return
        val app = access.load(user, id)
        Transitions.check(app.status, ApplicationStatus.OFFER_ACCEPTED, ActorType.CLIENT)
        val offer = assessments.latestOffer(app.id)?.takeIf { it.state == "ACTIVE" }
            ?: throw ConflictException("NO_ACTIVE_OFFER", "Нет действующего предложения")
        if (offer.expiresAt.isBefore(OffsetDateTime.now())) {
            assessments.setOfferState(offer.id, "ACTIVE", "EXPIRED")
            throw ConflictException("OFFER_EXPIRED", "Срок действия предложения истёк — подайте заявку заново")
        }
        assessments.setOfferState(offer.id, "ACTIVE", "ACCEPTED")
        transitions.transition(app, ApplicationStatus.OFFER_ACCEPTED, ActorType.CLIENT, user, EventTypes.OFFER_ACCEPTED,
            mapOf("offerId" to offer.id, "amount" to offer.amount, "termMonths" to offer.termMonths, "rate" to offer.rate))
    }

    fun declineOffer(user: CurrentUser, id: UUID) {
        val app = access.load(user, id)
        Transitions.check(app.status, ApplicationStatus.DECLINED, ActorType.CLIENT)
        assessments.latestOffer(app.id)?.takeIf { it.state == "ACTIVE" }?.let { assessments.setOfferState(it.id, "ACTIVE", "DECLINED") }
        transitions.transition(app, ApplicationStatus.DECLINED, ActorType.CLIENT, user, EventTypes.OFFER_DECLINED)
    }

}

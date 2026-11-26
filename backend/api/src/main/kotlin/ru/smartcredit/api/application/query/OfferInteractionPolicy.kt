package ru.smartcredit.api.application.query

import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.StoredOffer
import ru.smartcredit.api.product.Product
import java.time.OffsetDateTime

/** Клиент получает разрешения и вид предложения по тем же состояниям, которые проверяют команды. */
internal object OfferInteractionPolicy {
    fun read(app: Application, requested: Product?, offer: StoredOffer, product: Product,
        now: OffsetDateTime = OffsetDateTime.now()): OfferPresentation {
        val active = offer.state == "ACTIVE"
        val expired = offer.state == "EXPIRED" || (active && offer.expiresAt.isBefore(now))
        return OfferPresentation(
            isCounterOffer = counter(app, requested, offer, product),
            canAccept = active && !expired && allowed(app, ApplicationStatus.OFFER_ACCEPTED),
            canDecline = allowed(app, ApplicationStatus.DECLINED),
            canSign = offer.state == "ACCEPTED" && allowed(app, ApplicationStatus.SIGNED),
            expired = expired,
        )
    }

    private fun allowed(app: Application, target: ApplicationStatus) = Transitions.allowed(app.status, target, ActorType.CLIENT)

    private fun counter(app: Application, requested: Product?, offer: StoredOffer, product: Product): Boolean =
        app.status == ApplicationStatus.COUNTER_OFFER ||
            (app.amount != null && offer.amount.compareTo(app.amount) != 0) ||
            (app.termMonths != null && offer.termMonths != app.termMonths) ||
            (requested != null && product.id != requested.id)
}

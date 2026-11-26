package ru.smartcredit.api.assessment

import org.springframework.stereotype.Component
import ru.smartcredit.api.common.ConflictException
import java.time.OffsetDateTime
import java.util.UUID

/** Переходы предложения используют транзакцию клиентской команды. */
@Component
class OfferLifecycle(private val offers: CreditDecisionRepository) {
    fun accept(applicationId: UUID): StoredOffer {
        val offer = offers.latestOffer(applicationId)?.takeIf { it.state == "ACTIVE" }
            ?: throw ConflictException("NO_ACTIVE_OFFER", "Нет действующего предложения")
        if (offer.expiresAt.isBefore(OffsetDateTime.now())) {
            offers.setOfferState(offer.id, "ACTIVE", "EXPIRED")
            throw ConflictException("OFFER_EXPIRED", "Срок действия предложения истёк — подайте заявку заново")
        }
        offers.setOfferState(offer.id, "ACTIVE", "ACCEPTED")
        return offer
    }

    fun decline(applicationId: UUID) {
        offers.latestOffer(applicationId)?.takeIf { it.state == "ACTIVE" }?.let { offers.setOfferState(it.id, "ACTIVE", "DECLINED") }
    }
}

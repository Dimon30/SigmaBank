package ru.smartcredit.api.application

import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.smartcredit.api.application.query.OfferInteractionPolicy
import ru.smartcredit.api.assessment.StoredOffer
import ru.smartcredit.api.product.Product
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

class OfferInteractionPolicyTest {
    private val now = OffsetDateTime.parse("2026-11-27T12:00:00Z")
    private val product = mockk<Product> { every { id } returns UUID.randomUUID() }
    private val app = mockk<Application> {
        every { status } returns ApplicationStatus.APPROVED
        every { amount } returns BigDecimal("1000000")
        every { termMonths } returns 72
    }
    private val offer = mockk<StoredOffer> {
        every { state } returns "ACTIVE"
        every { expiresAt } returns now.plusDays(1)
        every { amount } returns BigDecimal("1000000")
        every { termMonths } returns 72
    }

    @Test fun `истёкшее предложение нельзя принять но можно закрыть заявку отказом`() {
        every { offer.expiresAt } returns now.minusNanos(1)
        val result = OfferInteractionPolicy.read(app, product, offer, product, now)
        assertThat(result.expired).isTrue()
        assertThat(result.canAccept).isFalse()
        assertThat(result.canDecline).isTrue()
        assertThat(result.canSign).isFalse()
    }

    @Test fun `сохранённое состояние EXPIRED также позволяет закрыть открытую заявку`() {
        every { offer.state } returns "EXPIRED"
        val result = OfferInteractionPolicy.read(app, product, offer, product, now)
        assertThat(result.expired).isTrue()
        assertThat(result.canAccept).isFalse()
        assertThat(result.canDecline).isTrue()
    }

    @Test fun `момент истечения согласован с проверкой команды принятия`() {
        every { offer.expiresAt } returns now
        assertThat(OfferInteractionPolicy.read(app, product, offer, product, now).canAccept).isTrue()
    }

    @Test fun `изменение срока определяется по данным а не формулировке причины`() {
        assertThat(OfferInteractionPolicy.read(app, product, offer, product, now).isCounterOffer).isFalse()
        every { offer.termMonths } returns 60
        assertThat(OfferInteractionPolicy.read(app, product, offer, product, now).isCounterOffer).isTrue()
    }

    @Test fun `подписание доступно только принятому предложению на разрешённом этапе`() {
        every { app.status } returns ApplicationStatus.OFFER_ACCEPTED
        every { offer.state } returns "ACCEPTED"
        val ready = OfferInteractionPolicy.read(app, product, offer, product, now)
        assertThat(ready.canSign).isTrue()
        assertThat(ready.canAccept).isFalse()
        assertThat(ready.canDecline).isFalse()
        every { app.status } returns ApplicationStatus.SIGNED
        assertThat(OfferInteractionPolicy.read(app, product, offer, product, now).canSign).isFalse()
    }
}

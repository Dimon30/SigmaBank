package ru.smartcredit.api.purchaseoptions

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.security.oauth2.jwt.Jwt
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.purchaseoptions.conversation.PurchaseOptionAdvisor
import ru.smartcredit.api.purchaseoptions.web.PurchaseOptionsController
import java.util.UUID

class PurchaseOptionsControllerTest {
    private val jwt = Jwt.withTokenValue("test").header("alg", "none").subject(UUID.randomUUID().toString())
        .claim("role", "CLIENT").claim("name", "Покупатель").claim("companyId", UUID.randomUUID().toString()).build()
    private val buyer = CurrentUser.from(jwt)
    private val application = UUID.randomUUID()
    private val purchases = mockk<PurchaseOptionsQuery>()
    private val advisor = mockk<PurchaseOptionAdvisor>()
    private val controller = PurchaseOptionsController(purchases, advisor)
    private val first = PurchaseOption("base", "Станок", "", emptyList(), 17.toBigDecimal(), 2.toBigDecimal(), 0.toBigDecimal())
    private val full = first.copy(id = "full", title = "Комплект", totalRub = 22.toBigDecimal(), ownFundsRub = 7.toBigDecimal())
    private val quote = PurchaseOptionsView(available = true, revision = "1", options = listOf(first, full), canSelect = true)

    @Test fun `offer change during ranking returns only the recommendations for the latest revision`() {
        val revised = quote.copy(revision = "2")
        every { purchases.raw(buyer, application) } returnsMany listOf(quote, revised, revised)
        every { advisor.rank(buyer, application, quote) } returns quote.copy(options = listOf(full))
        every { advisor.rank(buyer, application, revised) } returns revised.copy(options = listOf(first))

        val result = controller.options(jwt, application)
        assertThat(result.revision).isEqualTo("2")
        assertThat(result.options).containsExactly(first)
    }

    @Test fun `second concurrent change requires a fresh GET instead of returning unfiltered candidates`() {
        every { purchases.raw(buyer, application) } returnsMany listOf(quote, quote.copy(revision = "2"), quote.copy(revision = "3"))
        every { advisor.rank(buyer, application, any()) } answers { thirdArg<PurchaseOptionsView>().copy(options = listOf(first)) }

        assertThat(assertThrows<ConflictException> { controller.options(jwt, application) }.code).isEqualTo("PURCHASE_OPTIONS_CHANGED")
        verify(exactly = 2) { advisor.rank(buyer, application, any()) }
    }

    @Test fun `successful selection returns ranked cards and includes a previously agreed option excluded by preferences`() {
        val saved = quote.copy(revision = "2", selectedId = full.id)
        val key = UUID.randomUUID()
        val request = PurchaseSelectionRequest("1", full.id)
        every { purchases.select(buyer, application, key, request) } returns saved
        every { purchases.raw(buyer, application) } returns saved
        every { advisor.rank(buyer, application, saved) } returns saved.copy(options = listOf(first))

        val result = controller.select(jwt, application, key, request)
        assertThat(result.selectedId).isEqualTo(full.id)
        assertThat(result.options).containsExactly(first, full)

        every { advisor.rank(buyer, application, saved) } returns saved.copy(options = listOf(full))
        assertThat(controller.select(jwt, application, key, request).options).containsExactly(full)
    }

    @Test fun `rapid updates after a committed selection preserve the current receipt without allowing stale picks`() {
        val saved = quote.copy(selectedId = first.id)
        val key = UUID.randomUUID()
        val request = PurchaseSelectionRequest("1", first.id)
        every { purchases.select(buyer, application, key, request) } returns saved
        every { purchases.raw(buyer, application) } returnsMany listOf(saved.copy(revision = "2"), saved.copy(revision = "3"))
        every { advisor.rank(buyer, application, any()) } answers { thirdArg<PurchaseOptionsView>() }

        val result = controller.select(jwt, application, key, request)
        assertThat(result.options).containsExactly(first)
        assertThat(result.canSelect).isFalse()
        assertThat(result.revision).isEqualTo("3")
    }
}

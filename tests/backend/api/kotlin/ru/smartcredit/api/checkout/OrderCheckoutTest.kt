package ru.smartcredit.api.checkout

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.checkout.usecase.OrderReferralFlow
import ru.smartcredit.api.checkout.usecase.OrderCheckout
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.salesagent.Referrals
import java.util.UUID

class OrderCheckoutTest : ApiTest() {
    @Autowired private lateinit var flow: OrderReferralFlow
    @Autowired private lateinit var checkout: OrderCheckout
    @Autowired private lateinit var referrals: Referrals
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var jdbc: JdbcClient

    private val full = OrderSelection(listOf(SelectedSku("CNC_BASE", 1), SelectedSku("FEEDER", 1)))
    private val base = OrderSelection(listOf(SelectedSku("CNC_BASE", 1)))
    private val funds = "2000000.00".toBigDecimal()

    @Test
    fun `both entrances bind one verified quote and keep merchant and bank stages independent`() {
        val agent = user("demo-agent")
        val buyer = user("demo-coffee")
        val key = UUID.randomUUID()
        val storeLink = checkout.fromStore(key, full)
        assertThat(storeLink.order.totalRub).isEqualByComparingTo("22000000")
        assertThat(storeLink.order.source).isEqualTo(OrderSource.SHOP)
        assertThat(checkout.fromStore(key, OrderSelection(full.items.reversed()))).isEqualTo(storeLink)
        error("ORDER_CHANGED") { checkout.fromStore(key, base) }
        val sellerLink = checkout.fromAgent(agent, key, full)
        assertThat(sellerLink.order.source).isEqualTo(OrderSource.AGENT)
        assertThat(sellerLink.order.id).isNotEqualTo(storeLink.order.id)
        assertThat(checkout.invitation(agent, sellerLink.order.id)).isEqualTo(sellerLink)
        assertThat(checkout.list(agent).map { it.id }).contains(sellerLink.order.id, storeLink.order.id)

        assertThat(flow.publicPreview(sellerLink.token).order).isEqualTo(sellerLink.order)
        val accepted = flow.accept(buyer, sellerLink.token, funds, 60)
        assertThat(flow.accept(buyer, sellerLink.token)).isEqualTo(accepted)
        val draft = requireNotNull(applications.findById(accepted.applicationId))
        assertThat(draft.purpose).isEqualTo(Purpose.EQUIPMENT)
        assertThat(draft.amount).isEqualByComparingTo("20000000")
        assertThat(draft.termMonths).isEqualTo(60)
        assertThat(draft.purposeDescription).contains(sellerLink.order.number, "Станок", "Модуль")
        assertThat(checkout.forApplication(buyer, draft.id)).isEqualTo(ApplicationOrder(sellerLink.order, funds))
        val paid = checkout.confirmPayment(agent, sellerLink.order.id)
        assertThat(paid.paymentStatus).isEqualTo(PaymentStatus.PAID)
        assertThat(checkout.confirmPayment(agent, paid.id)).isEqualTo(paid)
        assertThat(checkout.forApplication(buyer, draft.id).order).isEqualTo(paid)
        assertThat(applications.findById(draft.id)?.status).isEqualTo(ApplicationStatus.DRAFT)
    }

    @Test
    fun `invalid cart or financing input never replaces prices or creates an application`() {
        val key = UUID.randomUUID()
        for (invalid in listOf(emptyList(), listOf(SelectedSku("FEEDER", 1)),
            listOf(SelectedSku("CNC_BASE", 6)), listOf(SelectedSku("CNC_BASE", 0)),
            base.items + base.items, base.items + SelectedSku("FAKE", 1))) {
            error("BAD_ORDER") { checkout.fromStore(key, OrderSelection(invalid)) }
        }
        val quote = checkout.fromStore(key, base)
        val buyer = user("demo-market")
        error("BAD_CONTRIBUTION") { flow.accept(buyer, quote.token) }
        error("BAD_CONTRIBUTION") { flow.accept(buyer, quote.token, "0.001".toBigDecimal(), 60) }
        error("BAD_AMOUNT") { flow.accept(buyer, quote.token, quote.order.totalRub, 60) }
        error("BAD_TERM") { flow.accept(buyer, quote.token, funds, 90) }
        assertThat(flow.preview(buyer, quote.token).applicationId).isNull()

        checkout.confirmPayment(user("demo-agent"), quote.order.id)
        error("ORDER_PAID") { flow.accept(buyer, quote.token, funds, 60) }
        assertThat(flow.preview(buyer, quote.token).applicationId).isNull()
    }

    @Test
    fun `receipt and referral data are restricted to the right merchant and applicant`() {
        val buyer = user("demo-market")
        val quote = checkout.fromStore(UUID.randomUUID(), full)
        val otherSeller = user("demo-agent-internal")
        val id = flow.accept(buyer, quote.token, funds, 60).applicationId
        assertThat(checkout.list(otherSeller).map { it.id }).doesNotContain(quote.order.id)
        error("NOT_FOUND") { checkout.invitation(otherSeller, quote.order.id) }
        error("NOT_FOUND") { checkout.confirmPayment(otherSeller, quote.order.id) }
        error("NOT_FOUND") { checkout.forApplication(user("demo-coffee"), id) }
        error("NOT_FOUND") { flow.accept(user("demo-coffee"), quote.token, funds, 60) }
        error("ACCESS_DENIED") { checkout.confirmPayment(buyer, quote.order.id) }
        mvc.get("/api/v1/client/applications/{id}/order", id).andExpect { status { isUnauthorized() } }
        val publicFields = mapper.readTree(mapper.writeValueAsString(checkout.preview(quote.token))).propertyNames()
        assertThat(publicFields).doesNotContain("applicationId", "acceptedBy", "ownFundsRub", "rewardRub", "stage")
        jdbc.sql("""update sales_referrals set created_at = now() - interval '31 days', expires_at = now() - interval '1 day'
            where id = :id""").param("id", quote.order.id).update()
        error("NOT_FOUND") { checkout.preview(quote.token) }
        assertThat(checkout.forApplication(buyer, id).order?.id).isEqualTo(quote.order.id)
        assertThat(flow.accept(buyer, quote.token).applicationId).isEqualTo(id)

        val direct = referrals.create(user("demo-agent"), UUID.randomUUID())
        val ordinaryApp = flow.accept(buyer, direct.token).applicationId
        assertThat(checkout.forApplication(buyer, ordinaryApp)).isEqualTo(ApplicationOrder(null, null))
    }

    private fun user(login: String) = requireNotNull(users.findByLogin(login)).let {
        CurrentUser(it.id, it.role, it.companyId, it.fullName)
    }

    private fun error(code: String, action: () -> Unit) =
        assertThat(assertThrows<ApiException> { action() }.code).isEqualTo(code)
}

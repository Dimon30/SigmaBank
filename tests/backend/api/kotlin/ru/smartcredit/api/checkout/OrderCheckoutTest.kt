package ru.smartcredit.api.checkout

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.checkout.usecase.OrderReferralFlow
import ru.smartcredit.api.checkout.usecase.OrderCheckout
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.salesagent.legacyReferral
import ru.smartcredit.api.salesagent.ReferralPortfolioQuery
import ru.smartcredit.api.salesagent.ReferralStage
import java.util.UUID

class OrderCheckoutTest : ApiTest() {
    @Autowired private lateinit var flow: OrderReferralFlow
    @Autowired private lateinit var checkout: OrderCheckout
    @Autowired private lateinit var portfolio: ReferralPortfolioQuery
    @Autowired private lateinit var orders: OrderRepository
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var jdbc: JdbcClient

    private val full = OrderSelection(listOf(SelectedSku("CNC_BASE", 1), SelectedSku("FEEDER", 1)))
    private val base = OrderSelection(listOf(SelectedSku("CNC_BASE", 1)))
    private val funds = "2000000.00".toBigDecimal()

    @Test
    fun `overview counts a merchant payment once for both order sources and keeps its credit stage and commission`() {
        val agent = user("demo-agent")
        val historical = legacyAgentOrder(agent, UUID.randomUUID(), base)
        val shop = checkout.fromStore(UUID.randomUUID(), full)
        val ordinary = legacyReferral(jdbc, agent)
        val ids = setOf(historical.order.id, shop.order.id, ordinary.id)
        fun items() = portfolio.list(agent).items.filter { it.id in ids }.associateBy { it.id }
        assertThat(items().keys).containsExactly(ordinary.id)
        assertThat(checkout.list(agent).map { it.id }).doesNotContain(historical.order.id, shop.order.id)
        error("NOT_FOUND") { checkout.confirmPayment(agent, historical.order.id) }

        val buyer = user("demo-coffee")
        val previousApplication = flow.accept(buyer, historical.token, funds, 60).applicationId
        val shopApplication = flow.accept(buyer, shop.token, funds, 60).applicationId
        jdbc.sql("update applications set status = 'REJECTED' where id = :id").param("id", previousApplication).update()
        jdbc.sql("""update sales_referrals set created_at = now() - interval '31 days', expires_at = now() - interval '1 day'
            where id = :id""").param("id", historical.order.id).update()

        val before = items()
        assertThat(before).hasSize(3)
        assertThat(before.values).noneMatch { it.orderPaid }
        assertThat(before.getValue(historical.order.id).stage).isEqualTo(ReferralStage.CLOSED)
        assertThat(before.getValue(shop.order.id).stage).isEqualTo(ReferralStage.DRAFT)
        assertThat(checkout.list(agent).map { it.id }).contains(historical.order.id, shop.order.id)

        checkout.confirmPayment(agent, historical.order.id)
        checkout.confirmPayment(agent, historical.order.id)
        assertThat(items()).isEqualTo(before + (historical.order.id to before.getValue(historical.order.id).copy(orderPaid = true)))
        checkout.confirmPayment(agent, shop.order.id)
        assertThat(items().values.filter { it.orderPaid }.map { it.id }).containsExactlyInAnyOrder(historical.order.id, shop.order.id)
        assertThat(items().getValue(shop.order.id)).isEqualTo(before.getValue(shop.order.id).copy(orderPaid = true))
        jdbc.sql("update applications set status = 'SIGNED' where id = :id").param("id", shopApplication).update()
        assertThat(items().getValue(shop.order.id).stage).isEqualTo(ReferralStage.SIGNED)
        assertThat(checkout.list(agent).map { it.id }).contains(shop.order.id)
        assertThat(portfolio.list(user("demo-agent-internal")).items).noneMatch { it.id in ids }
    }

    @Test
    fun `a previously shared agent order remains available to its buyer and can be paid`() {
        val agent = user("demo-agent")
        val buyer = user("demo-coffee")
        val key = UUID.randomUUID()
        val storeLink = checkout.fromStore(key, full)
        assertThat(storeLink.order.totalRub).isEqualByComparingTo("22000000")
        assertThat(storeLink.order.source).isEqualTo(OrderSource.SHOP)
        assertThat(checkout.fromStore(key, OrderSelection(full.items.reversed()))).isEqualTo(storeLink)
        error("ORDER_CHANGED") { checkout.fromStore(key, base) }
        val sellerLink = legacyAgentOrder(agent, key, full)
        assertThat(sellerLink.order.source).isEqualTo(OrderSource.AGENT)
        assertThat(sellerLink.order.id).isNotEqualTo(storeLink.order.id)
        assertThat(checkout.list(agent).map { it.id }).doesNotContain(sellerLink.order.id, storeLink.order.id)

        assertThat(flow.publicPreview(sellerLink.token).order).isEqualTo(sellerLink.order)
        val accepted = flow.accept(buyer, sellerLink.token, funds, 60)
        assertThat(flow.accept(buyer, sellerLink.token)).isEqualTo(accepted)
        assertThat(checkout.list(agent).map { it.id }).contains(sellerLink.order.id).doesNotContain(storeLink.order.id)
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
        assertThat(portfolio.list(agent).items.single { it.id == paid.id }.orderPaid).isTrue()
        assertThat(applications.findById(draft.id)?.status).isEqualTo(ApplicationStatus.DRAFT)
    }

    @Test
    fun `agent can list and settle a store order but cannot create an order or invitation`() {
        val agent = user("demo-agent")
        val bearer = tokenFor("demo-agent")
        val link = checkout.fromStore(UUID.randomUUID(), base)
        val order = link.order
        mvc.post("/api/v1/sales/orders/{id}/payment-confirmation", order.id) { header("Authorization", "Bearer $bearer") }
            .andExpect { status { isNotFound() }; jsonPath("$.code") { value("NOT_FOUND") } }
        assertThat(checkout.preview(link.token)).isEqualTo(order)
        flow.accept(user("demo-coffee"), link.token, funds, 60)
        val before = checkout.list(agent)
        for (path in listOf("/api/v1/sales/orders", "/api/v1/sales/referrals")) {
            mvc.post(path) {
                header("Authorization", "Bearer $bearer")
                header("Idempotency-Key", UUID.randomUUID().toString())
                contentType = MediaType.APPLICATION_JSON
                content = mapper.writeValueAsString(base)
            }.andExpect {
                status { isMethodNotAllowed() }
                jsonPath("$.code") { value("METHOD_NOT_ALLOWED") }
            }
        }
        mvc.post("/api/v1/sales/orders/{id}/invitation", order.id) { header("Authorization", "Bearer $bearer") }
            .andExpect { status { isNotFound() } }
        assertThat(checkout.list(agent)).isEqualTo(before)
        assertThat(before.map { it.id }).containsOnlyOnce(order.id)
        mvc.post("/api/v1/sales/orders/{id}/payment-confirmation", order.id) { header("Authorization", "Bearer $bearer") }
            .andExpect { status { isOk() }; jsonPath("$.paymentStatus") { value("PAID") } }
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

        // Before the agent visibility filter, an order could already have been paid without financing.
        jdbc.sql("update sales_orders set paid_at = now() where referral_id = :id").param("id", quote.order.id).update()
        val agent = user("demo-agent")
        assertThat(checkout.list(agent).map { it.id }).doesNotContain(quote.order.id)
        assertThat(portfolio.list(agent).items.map { it.id }).doesNotContain(quote.order.id)
        assertThat(checkout.preview(quote.token).paymentStatus).isEqualTo(PaymentStatus.PAID)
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

        val direct = legacyReferral(jdbc, user("demo-agent"))
        val ordinaryApp = flow.accept(buyer, direct.token).applicationId
        assertThat(checkout.forApplication(buyer, ordinaryApp)).isEqualTo(ApplicationOrder(null, null))
    }

    private fun legacyAgentOrder(agent: CurrentUser, key: UUID, selection: OrderSelection): OrderInvitation {
        val referral = legacyReferral(jdbc, agent, key, agentOrder = true)
        orders.save(referral.id, OrderSource.AGENT, EquipmentStore.merchant, EquipmentStore.resolve(selection))
        return OrderInvitation(referral.token, requireNotNull(orders.byReferral(referral.id)))
    }

    private fun user(login: String) = requireNotNull(users.findByLogin(login)).let {
        CurrentUser(it.id, it.role, it.companyId, it.fullName)
    }

    private fun error(code: String, action: () -> Unit) =
        assertThat(assertThrows<ApiException> { action() }.code).isEqualTo(code)
}

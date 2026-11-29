package ru.smartcredit.api.purchaseoptions

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.usecase.ApplicationService
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.checkout.OrderSelection
import ru.smartcredit.api.checkout.SelectedSku
import ru.smartcredit.api.checkout.usecase.OrderCheckout
import ru.smartcredit.api.checkout.usecase.OrderReferralFlow
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.contract.signing.ContractSigningService
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class PurchaseOptionsTest : ApiTest() {
    @Autowired private lateinit var query: PurchaseOptionsQuery
    @Autowired private lateinit var checkout: OrderCheckout
    @Autowired private lateinit var flow: OrderReferralFlow
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var decisions: CreditDecisionRepository
    @Autowired private lateinit var application: ApplicationService
    @Autowired private lateinit var signing: ContractSigningService

    @Test
    fun `choice changes buyer invoice and seller receipt together and preserves original offer and order`() {
        val f = partial()
        val view = query.raw(f.owner, f.id)
        assertThat(view.available && view.canSelect).isTrue()
        assertThat(view.options.map { it.ownFundsRub.toInt() }).containsExactly(2_000_000,7_000_000)
        val shared = query.list(f.owner).single { it.applicationId == f.id }
        assertThat(shared.orderNumber).isEqualTo(checkout.forApplication(f.owner, f.id).order!!.number)
        val chosen = view.options.first()
        val request = PurchaseSelectionRequest(requireNotNull(view.revision), chosen.id)
        val key = UUID.randomUUID()
        val confirmed = query.select(f.owner, f.id, key, request)
        assertThat(confirmed.selectedId).isEqualTo(chosen.id)
        assertThat(query.select(f.owner, f.id, key, request)).isEqualTo(confirmed)
        code("REQUEST_CHANGED") { query.select(f.owner, f.id, key, request.copy(optionId = view.options.last().id)) }
        code("PURCHASE_OPTIONS_CHANGED") { query.select(f.owner, f.id, UUID.randomUUID(), request) }
        val order = checkout.forApplication(f.owner, f.id)
        assertThat(order.order!!.items).isEqualTo(chosen.items)
        assertThat(order.ownFundsRub).isEqualByComparingTo("2000000")
        val sellerOrder = checkout.list(f.seller).single { it.id == order.order.id }
        assertThat(sellerOrder.totalRub).isEqualByComparingTo("17000000")
        assertThat(sellerOrder.hasInvitation).isFalse()
        code("NOT_FOUND") { checkout.invitation(f.seller, sellerOrder.id) }
        code("NOT_FOUND") { checkout.preview(f.token) }
        code("NOT_FOUND") { flow.publicPreview(f.token) }
        assertThat(flow.preview(f.owner, f.token).order!!.totalRub).isEqualByComparingTo("17000000")
        val original = jdbc.sql("select total_rub from sales_orders where referral_id=:id")
            .param("id", sellerOrder.id).query(BigDecimal::class.java).single()
        assertThat(original).isEqualByComparingTo("22000000")
        assertThat(decisions.latestOffer(f.id)!!.id).isEqualTo(f.offer)
        assertThat(decisions.latestOffer(f.id)!!.state).isEqualTo("ACTIVE")
        code("ORDER_CHANGED") { checkout.confirmPayment(f.seller, sellerOrder.id, 0) }
        checkout.confirmPayment(f.seller, sellerOrder.id, sellerOrder.compositionVersion)
        val history = query.raw(f.owner, f.id)
        assertThat(history.available).isFalse()
        assertThat(history.canSelect).isFalse()
        assertThat(history.options.single().items).isEqualTo(chosen.items)
        assertThat(history.options.single().deferredItems).isEqualTo(chosen.deferredItems)
        assertThat(chosen.deferredItems.map { it.sku to it.quantity }).containsExactly("FEEDER" to 1)
    }

    @Test
    fun `signing for the revised invoice keeps bank terms and one commission on the credit principal`() {
        val f = partial()
        val before = query.raw(f.owner, f.id)
        query.select(f.owner, f.id, UUID.randomUUID(), PurchaseSelectionRequest(before.revision!!, before.options.first().id))
        application.acceptOffer(f.owner, f.id, UUID.randomUUID().toString())
        val signKey = UUID.randomUUID().toString()
        signing.sign(f.owner, f.id, "demo1234", signKey)
        signing.sign(f.owner, f.id, "demo1234", signKey)
        val record = jdbc.sql("""select c.offer_id, o.amount, r.amount_rub from contracts c join offers o on o.id=c.offer_id
            join sales_referral_rewards r on r.contract_id=c.id where c.application_id=:app""")
            .param("app", f.id).query { rs, _ -> Triple(rs.getLong(1),rs.getBigDecimal(2),rs.getBigDecimal(3)) }.single()
        assertThat(record.first).isEqualTo(f.offer)
        assertThat(record.second).isEqualByComparingTo("15000000")
        assertThat(record.third).isEqualByComparingTo("75000")
        assertThat(checkout.forApplication(f.owner, f.id).order!!.totalRub).isEqualByComparingTo("17000000")
        assertThat(query.raw(f.owner, f.id).canSelect).isFalse()
    }

    @Test
    fun `replacement offer invalidates unconfirmed options and uses the last confirmed composition`() {
        val f = partial()
        val state = query.raw(f.owner, f.id)
        val chosen = state.options.first()
        val old = PurchaseSelectionRequest(state.revision!!, chosen.id)
        query.select(f.owner, f.id, UUID.randomUUID(), old)
        val offer = requireNotNull(decisions.latestOffer(f.id))
        val terms = OfferTerms("INVESTMENT", 13_000_000.toBigDecimal(), 60, 19.toBigDecimal(), 350_000.toBigDecimal())
        decisions.saveOffer(f.id, offer.decisionId, offer.productId, terms)
        code("PURCHASE_OPTIONS_CHANGED") { query.select(f.owner, f.id, UUID.randomUUID(), old) }
        val fresh = query.raw(f.owner, f.id)
        assertThat(fresh.revision).isNotEqualTo(state.revision)
        assertThat(fresh.originalTotalRub).isEqualByComparingTo("17000000")
        assertThat(fresh.options.single().ownFundsRub).isEqualByComparingTo("4000000")
        assertThat(fresh.options.single().items).isEqualTo(chosen.items)
    }

    @Test
    fun `stale terms under the same offer cannot confirm a previous quote`() {
        val f = partial()
        val previous = query.raw(f.owner, f.id)
        val request = PurchaseSelectionRequest(previous.revision!!, previous.options.first().id)
        jdbc.sql("update offers set expires_at = expires_at - interval '1 minute' where id=:id")
            .param("id", f.offer).update()
        assertThat(query.raw(f.owner, f.id).revision).isNotEqualTo(previous.revision)
        code("PURCHASE_OPTIONS_CHANGED") { query.select(f.owner, f.id, UUID.randomUUID(), request) }
    }

    @Test
    fun `only verified company representatives see the purchase and revocation and expiry take effect`() {
        val f = partial()
        val peer = colleague(f.owner)
        assertThat(query.list(peer)).isEmpty()
        code("NOT_FOUND") { query.raw(peer, f.id) }
        status(peer, "CONFIRMED")
        assertThat(query.list(peer).map { it.applicationId }).contains(f.id)
        val view = query.raw(peer, f.id)
        assertThat(view.available).isTrue()
        assertThat(view.canSelect).isFalse()
        val request = PurchaseSelectionRequest(view.revision!!, view.options.first().id)
        code("NOT_FOUND") { query.select(peer, f.id, UUID.randomUUID(), request) }
        code("NOT_FOUND") { query.raw(user("demo-market"), f.id) }
        code("NOT_FOUND") { query.raw(f.seller, f.id) }
        status(peer, "REVOKED")
        code("NOT_FOUND") { query.raw(peer, f.id) }
        jdbc.sql("update offers set expires_at=now()-interval '1 minute' where id=:id").param("id",f.offer).update()
        assertThat(query.raw(f.owner, f.id).available).isFalse()
        code("PURCHASE_OPTIONS_CHANGED") { query.select(f.owner, f.id, UUID.randomUUID(), request) }
    }

    @Test
    fun `two different selections sharing one revision cannot overwrite each other`() {
        val f = partial()
        val state = query.raw(f.owner, f.id)
        val gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val submissions = state.options.map { option -> pool.submit(Callable {
                gate.await()
                try {
                    query.select(f.owner, f.id, UUID.randomUUID(), PurchaseSelectionRequest(state.revision!!, option.id))
                    "SELECTED"
                } catch (e: ApiException) { e.code }
            }) }
            gate.countDown()
            assertThat(submissions.map { it.get() }).containsExactlyInAnyOrder("SELECTED","PURCHASE_OPTIONS_CHANGED")
        } finally { pool.shutdownNow() }
    }

    @Test fun `rejected unpaid order compares actual items with zero financing and cannot be confirmed`() {
        val owner = user("demo-coffee")
        val seller = user("demo-agent")
        val order = checkout.fromAgent(seller, UUID.randomUUID(),
            OrderSelection(listOf(SelectedSku("CNC_BASE", 1), SelectedSku("FEEDER", 1))))
        val id = flow.accept(owner, order.token, 2_000_000.toBigDecimal(), 60).applicationId
        val direct = application.createDraft(owner, CreateDraftRequest()).id
        jdbc.sql("update applications set status='REJECTED',submitted_at=now() where id in (:ids)")
            .param("ids", listOf(id, direct)).update()

        val view = query.raw(owner, id)
        assertThat(view.mode).isEqualTo(PurchaseOptionsMode.SELF_FUNDED)
        assertThat(view.available).isTrue()
        assertThat(view.canSelect).isFalse()
        assertThat(view.offerAmountRub).isNull()
        assertThat(view.selectedId).isNull()
        assertThat(view.options.map { it.totalRub.toInt() }).containsExactly(17_000_000, 22_000_000)
        assertThat(view.options.map { it.extraOwnRub.toInt() }).containsExactly(15_000_000, 20_000_000)
        assertThat(view.options).allMatch { it.totalRub.compareTo(it.ownFundsRub) == 0 && it.items.any { line -> line.sku == "CNC_BASE" } }
        assertThat(query.list(owner).map { it.applicationId }).contains(id).doesNotContain(direct)
        code("NOT_FOUND") { query.raw(owner, direct) }
        code("NOT_FOUND") { query.raw(user("demo-market"), id) }
        code("PURCHASE_OPTIONS_CHANGED") { query.select(owner, id, UUID.randomUUID(), PurchaseSelectionRequest(view.revision!!, view.options.first().id)) }
        assertThat(checkout.forApplication(owner, id).order!!.totalRub).isEqualByComparingTo("22000000")
        assertThat(decisions.latestOffer(id)).isNull()
        assertThat(jdbc.sql("select count(*) from purchase_option_selections where application_id=:app").param("app", id)
            .query(Long::class.java).single()).isZero()
    }

    @Test fun `old credit selection cannot be replayed after rejection and comparisons use the actual invoice`() {
        val f = partial()
        val before = query.raw(f.owner, f.id)
        val submitted = PurchaseSelectionRequest(before.revision!!, before.options.first().id)
        val key = UUID.randomUUID()
        query.select(f.owner, f.id, key, submitted)
        jdbc.sql("update applications set status='REJECTED' where id=:id").param("id", f.id).update()

        val cash = query.raw(f.owner, f.id)
        assertThat(cash.mode).isEqualTo(PurchaseOptionsMode.SELF_FUNDED)
        assertThat(cash.offerAmountRub).isNull()
        assertThat(cash.options.single().totalRub).isEqualByComparingTo("17000000")
        assertThat(cash.options.single().extraOwnRub).isEqualByComparingTo("15000000")
        code("PURCHASE_OPTIONS_CHANGED") { query.select(f.owner, f.id, key, submitted) }
        val invoice = checkout.forApplication(f.owner, f.id).order!!
        assertThat(invoice.totalRub).isEqualByComparingTo("17000000")
        checkout.confirmPayment(f.seller, invoice.id, invoice.compositionVersion)
        assertThat(query.raw(f.owner, f.id).options).isEmpty()
        assertThat(query.list(f.owner).map { it.applicationId }).doesNotContain(f.id)
    }

    private data class Fixture(val id: UUID, val offer: Long, val token: String, val owner: CurrentUser, val seller: CurrentUser)
    private fun partial(): Fixture {
        val owner = user("demo-coffee")
        val seller = user("demo-agent")
        val order = checkout.fromAgent(seller, UUID.randomUUID(), OrderSelection(listOf(SelectedSku("CNC_BASE",1),SelectedSku("FEEDER",1))))
        val id = flow.accept(owner, order.token, 2_000_000.toBigDecimal(), 60).applicationId
        val product = jdbc.sql("update applications set status='COUNTER_OFFER',submitted_at=now() where id=:id returning product_id")
            .param("id", id).query(UUID::class.java).single()
        val terms = OfferTerms("INVESTMENT", 15_000_000.toBigDecimal(), 60, 19.toBigDecimal(), 400_000.toBigDecimal())
        val decision = decisions.saveDecision(id, PolicyDecision(Outcome.COUNTER_OFFER, emptyList(), "Предложение", terms, null, null, emptyMap()),
            "SYSTEM", null, null)
        val offer = decisions.saveOffer(id, decision, product, terms)
        return Fixture(id, offer, order.token, owner, seller)
    }

    private fun colleague(owner: CurrentUser): CurrentUser {
        val id = UUID.randomUUID()
        jdbc.sql("""insert into users(id,login,role,password_hash,full_name,company_id)
            values (:id,:login,'CLIENT','test','Представитель',:company)""")
            .param("id", id).param("login", "option-$id").param("company",owner.companyId).update()
        return CurrentUser(id, Role.CLIENT, owner.companyId, "Представитель")
    }

    private fun status(user: CurrentUser, value: String) {
        jdbc.sql("update company_authorities set status=:status where representative_id=:id")
            .param("id", user.id).param("status", value).update()
    }

    private fun user(login: String) = requireNotNull(users.findByLogin(login)).let { CurrentUser(it.id,it.role,it.companyId,it.fullName) }
    private fun code(expected: String, block: () -> Unit) = assertThat(assertThrows<ApiException> { block() }.code).isEqualTo(expected)
}

package ru.smartcredit.api.purchaseoptions.conversation

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.oauth2.jwt.Jwt
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.assessment.*
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.checkout.OrderSelection
import ru.smartcredit.api.checkout.SelectedSku
import ru.smartcredit.api.checkout.usecase.OrderCheckout
import ru.smartcredit.api.checkout.usecase.OrderReferralFlow
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.purchaseoptions.PurchaseSelectionRequest
import ru.smartcredit.api.purchaseoptions.PurchaseOptionsQuery
import ru.smartcredit.api.purchaseoptions.PurchaseOptionsMode
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class PurchaseConversationTest : ApiTest() {
    @Autowired private lateinit var chat: ConversationController
    @Autowired private lateinit var purchases: PurchaseOptionsQuery
    @Autowired private lateinit var advisor: PurchaseOptionAdvisor
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var checkout: OrderCheckout
    @Autowired private lateinit var flow: OrderReferralFlow
    @Autowired private lateinit var decisions: CreditDecisionRepository
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var retention: ConversationRetention

    @Test fun `same company chat preserves an encrypted conversation and rechecks revoked rights`() {
        val (id, owner) = partial()
        val peer = peer(owner)
        val question = "Без автоподачи цех не запустим"
        val request = ConversationRequest(UUID.randomUUID(), question, 0)
        assertThat(chat.history(jwt(owner), id).messages).isEmpty()
        val initial = chat.ask(jwt(owner), id, request)
        assertThat(initial.version).isEqualTo(1)
        assertThat(initial.messages.map { it.authorName }).containsExactly(owner.name, "Интеллектуальный помощник")
        assertThat(chat.ask(jwt(owner), id, request)).isEqualTo(initial)
        val ciphertext = jdbc.sql("select ciphertext from purchase_option_turns where application_id=:id")
            .param("id", id).query(ByteArray::class.java).single()
        assertThat(ciphertext.toString(Charsets.UTF_8)).doesNotContain(question, owner.name, "автоподач")

        assertThat(chat.history(jwt(peer), id)).isEqualTo(initial)
        val openQuote = purchases.raw(owner, id)
        val oldChoice = PurchaseSelectionRequest(requireNotNull(openQuote.revision), openQuote.options.last().id)
        val second = chat.ask(jwt(peer), id, ConversationRequest(UUID.randomUUID(), "Могу вложить максимум 3 млн ₽ своих", 1))
        assertThat(second.messages).hasSize(4).noneMatch { it.stale }
        val staleSelection = assertThrows<ApiException> { purchases.select(owner, id, UUID.randomUUID(), oldChoice) }
        assertThat(staleSelection.code).isEqualTo("PURCHASE_OPTIONS_CHANGED")
        assertThat(purchases.raw(owner, id).selectedId).isNull()
        assertThat(second.messages[2].authorName).isEqualTo(peer.name)
        assertThat(second.messages.last().text.replace(' ', ' ')).contains("4 000 000")
        assertThat(advisor.rank(owner, id, purchases.raw(owner, id)).options).isEmpty()
        assertThat(chat.ask(jwt(owner), id, request.copy(version = 2)).messages).hasSize(4)
        assertThrows<ApiException> { chat.ask(jwt(owner), id, request.copy(text = "Изменённый запрос")) }
        listOf(user("demo-market"), user("demo-agent")).forEach { outsider ->
            assertThrows<ApiException> { chat.history(jwt(outsider), id) }
        }
        jdbc.sql("update company_authorities set status='REVOKED' where representative_id=:id").param("id", peer.id).update()
        assertThrows<ApiException> { chat.history(jwt(peer), id) }
        assertThrows<ApiException> { chat.ask(jwt(peer), id, request) }
        jdbc.sql("update offers set expires_at=now()-interval '1 day' where application_id=:id").param("id", id).update()
        val archived = chat.history(jwt(owner), id)
        assertThat(archived.writable).isFalse()
        assertThat(archived.messages).hasSize(4).allMatch { it.stale }
        assertThrows<ApiException> { chat.ask(jwt(owner), id, ConversationRequest(UUID.randomUUID(), "Ещё", 2)) }
    }

    @Test fun `new priorities change recommendations after confirmation without changing the agreed invoice`() {
        val (id, owner) = partial()
        val before = purchases.raw(owner, id)
        val whole = before.options.single { it.items.size == 2 }
        purchases.select(owner, id, UUID.randomUUID(), PurchaseSelectionRequest(before.revision!!, whole.id))
        assertThat(chat.history(jwt(owner), id).writable).isTrue()

        val reply = chat.ask(jwt(owner), id, ConversationRequest(UUID.randomUUID(), "Своих максимум два миллиона рублей", 0))
        assertThat(reply.writable).isTrue()
        val fresh = purchases.raw(owner, id)
        val recommendation = advisor.rank(owner, id, fresh)
        assertThat(recommendation.selectedId).isEqualTo(whole.id)
        val withinBudget = recommendation.options.single()
        assertThat(withinBudget.id).isNotEqualTo(whole.id)
        assertThat(withinBudget.ownFundsRub).isEqualByComparingTo("2000000")
        assertThat(checkout.forApplication(owner, id).order!!.totalRub).isEqualByComparingTo("22000000")

        purchases.select(owner, id, UUID.randomUUID(), PurchaseSelectionRequest(fresh.revision!!, withinBudget.id))
        assertThat(checkout.forApplication(owner, id).order!!.totalRub).isEqualByComparingTo("17000000")
        jdbc.sql("update offers set expires_at=now()-interval '1 day' where application_id=:id").param("id", id).update()
        val closed = purchases.raw(owner, id)
        assertThat(advisor.rank(owner, id, closed)).isEqualTo(closed)
        assertThat(closed.canSelect).isFalse()
        assertThat(chat.history(jwt(owner), id).writable).isFalse()
    }

    @Test fun `two simultaneous deliveries of one turn share a version and inactive turns expire independently of purchase`() {
        val (id, owner) = partial()
        val pool = Executors.newFixedThreadPool(3)
        try {
            repeat(4) { version ->
                val request = ConversationRequest(UUID.randomUUID(), "Покажи варианты", version.toLong())
                val gate = CountDownLatch(1)
                val results = (1..3).map { pool.submit(Callable { gate.await(); chat.ask(jwt(owner), id, request) }) }
                gate.countDown()
                assertThat(results.map { it.get().version }).containsOnly(version + 1L)
            }
        } finally { pool.shutdownNow() }
        assertThat(chat.history(jwt(owner), id).messages).hasSize(8)
        assertThat(purchases.raw(owner, id).historyAvailable).isTrue()
        jdbc.sql("update purchase_option_turns set created_at=now()-interval '100 days' where application_id=:id and turn_no < 4")
            .param("id", id).update()
        retention.expire()
        assertThat(chat.history(jwt(owner), id).messages).hasSize(8)
        jdbc.sql("update purchase_option_turns set created_at=now()-interval '100 days' where application_id=:id").param("id", id).update()
        retention.expire()
        assertThat(chat.history(jwt(owner), id).messages).isEmpty()
        assertThat(purchases.raw(owner, id).historyAvailable).isFalse()
        assertThat(purchases.raw(owner, id).options).hasSize(2)
    }

    @Test fun `rejected order shares cash comparisons with a representative and archives the chat after payment`() {
        val owner = user("demo-coffee")
        val seller = user("demo-agent")
        val order = checkout.fromAgent(seller, UUID.randomUUID(),
            OrderSelection(listOf(SelectedSku("CNC_BASE", 1), SelectedSku("FEEDER", 1))))
        val id = flow.accept(owner, order.token, 2_000_000.toBigDecimal(), 60).applicationId
        jdbc.sql("update applications set status='REJECTED', submitted_at=now() where id=:id").param("id", id).update()
        val representative = peer(owner)
        val raw = purchases.raw(representative, id)
        val comparison = advisor.rank(representative, id, raw)
        assertThat(comparison.mode).isEqualTo(PurchaseOptionsMode.SELF_FUNDED)
        assertThat(comparison.options.map { it.extraOwnRub.toInt() }).containsExactly(15_000_000, 20_000_000)
        assertThat(comparison.advice).isNotBlank()

        val reply = chat.ask(jwt(representative), id, ConversationRequest(UUID.randomUUID(), "Своих максимум 18 млн рублей", 0))
        val updated = advisor.rank(owner, id, purchases.raw(owner, id))
        assertThat(updated.plannedOwnRub).isEqualByComparingTo("18000000")
        assertThat(updated.options.single().totalRub).isEqualByComparingTo("17000000")
        assertThat(updated.options.single().extraOwnRub).isEqualByComparingTo("0")
        assertThat(chat.history(jwt(owner), id)).isEqualTo(reply)
        assertThat(reply.messages.last().text).contains("Цена за свои средства", "укладывается")
        assertThat(decisions.latestOffer(id)).isNull()
        val invoice = checkout.forApplication(owner, id)
        assertThat(invoice.ownFundsRub).isEqualByComparingTo("2000000")
        assertThat(invoice.order!!.totalRub).isEqualByComparingTo("22000000")

        chat.ask(jwt(owner), id, ConversationRequest(UUID.randomUUID(), "Могу доплатить ещё 4 млн рублей", 1))
        val increased = advisor.rank(owner, id, purchases.raw(owner, id))
        assertThat(increased.plannedOwnRub).isEqualByComparingTo("22000000")
        assertThat(increased.options).hasSize(2).allMatch { it.extraOwnRub.signum() == 0 }
        val unavailable = chat.ask(jwt(owner), id, ConversationRequest(UUID.randomUUID(), "Своих максимум два миллиона рублей", 2))
        assertThat(unavailable.messages.last().text.replace(' ',' ')).contains("15 000 000")
        checkout.confirmPayment(seller, order.order.id)
        val archived = purchases.raw(owner, id)
        assertThat(archived.available).isFalse()
        assertThat(archived.historyAvailable).isTrue()
        assertThat(archived.options).isEmpty()
        assertThat(chat.history(jwt(owner), id).messages).hasSize(6).allMatch { it.stale }
        assertThrows<ApiException> { chat.ask(jwt(owner), id, ConversationRequest(UUID.randomUUID(), "Варианты", 3)) }
    }

    private fun jwt(user: CurrentUser) = Jwt.withTokenValue("test").header("alg", "none").subject(user.id.toString())
        .claim("role", user.role.name).claim("name", user.name).apply { user.companyId?.let { claim("companyId", it.toString()) } }.build()

    private fun partial(): Pair<UUID, CurrentUser> {
        val owner = user("demo-coffee")
        val order = checkout.fromAgent(user("demo-agent"), UUID.randomUUID(),
            OrderSelection(listOf(SelectedSku("CNC_BASE", 1), SelectedSku("FEEDER", 1))))
        val id = flow.accept(owner, order.token, 2_000_000.toBigDecimal(), 60).applicationId
        val product = jdbc.sql("update applications set status='COUNTER_OFFER',submitted_at=now() where id=:id returning product_id")
            .param("id", id).query(UUID::class.java).single()
        val terms = OfferTerms("INVESTMENT", 15_000_000.toBigDecimal(), 60, 19.toBigDecimal(), 400_000.toBigDecimal())
        val decision = decisions.saveDecision(id, PolicyDecision(Outcome.COUNTER_OFFER, emptyList(), "Предложение", terms, null, null, emptyMap()),
            "SYSTEM", null, null)
        decisions.saveOffer(id, decision, product, terms)
        return id to owner
    }

    private fun user(login: String) = requireNotNull(users.findByLogin(login)).let { CurrentUser(it.id, it.role, it.companyId, it.fullName) }

    private fun peer(owner: CurrentUser): CurrentUser {
        val id = UUID.randomUUID()
        jdbc.sql("""insert into users(id,login,role,password_hash,full_name,company_id)
            values (:id,:login,'CLIENT','test','Коллега',:company)""").param("id", id)
            .param("login", "chat-$id").param("company", owner.companyId).update()
        jdbc.sql("update company_authorities set status='CONFIRMED' where representative_id=:id").param("id", id).update()
        return CurrentUser(id, Role.CLIENT, owner.companyId, "Коллега")
    }
}

package ru.smartcredit.api.salesagent

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.post
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.backoffice.query.BankDossierQueryService
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.UpdateDraftRequest
import ru.smartcredit.api.application.usecase.ApplicationService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.User
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.checkout.OrderSelection
import ru.smartcredit.api.checkout.SelectedSku
import ru.smartcredit.api.checkout.usecase.OrderCheckout
import ru.smartcredit.api.checkout.usecase.OrderReferralFlow
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.demo.SalesDemo
import ru.smartcredit.api.product.Purpose
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SalesReferralsTest : ApiTest() {
    @Autowired private lateinit var queries: ApplicationQueryService
    @Autowired private lateinit var dossiers: BankDossierQueryService
    @Autowired private lateinit var referrals: Referrals
    @Autowired private lateinit var checkout: OrderCheckout
    @Autowired private lateinit var orderFlow: OrderReferralFlow
    @Autowired private lateinit var portfolio: ReferralPortfolioQuery
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var service: ApplicationService
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var tx: TransactionTemplate
    @Autowired private lateinit var demo: SalesDemo

    private fun agent(program: ReferralProgram = ReferralProgram.EXTERNAL): CurrentUser {
        val id = UUID.randomUUID()
        val user = User(id, "ref-test-$id", "test", Role.SALES_AGENT, "Тестовый агент", null, null, null, null)
        users.insert(user)
        jdbc.sql("insert into sales_agent_profiles(agent_id, program) values (:id, :program)")
            .param("id", id).param("program", program.name).update()
        return CurrentUser(id, user.role, null, user.fullName)
    }

    private fun client(login: String = "demo-coffee") = users.findByLogin(login)!!.let { CurrentUser(it.id, it.role, it.companyId, it.fullName) }
    private fun invite(agent: CurrentUser) = legacyReferral(jdbc, agent)

    @Test
    fun `guest sees only inviter name and must sign in to claim the link`() {
        val inviter = agent()
        val link = invite(inviter)
        val owner = client()
        fun postToken(path: String, token: String = link.token) = mvc.post(path) {
            contentType = MediaType.APPLICATION_JSON
            content = mapper.writeValueAsString(ReferralTokenRequest(token))
        }
        val publicPath = "/api/v1/public/referrals/preview"
        fun expectLanding() = postToken(publicPath).andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(1) }
            jsonPath("$.agentName") { value(inviter.name) }
        }
        expectLanding()
        for (operation in listOf("preview", "accept")) {
            postToken("/api/v1/client/referrals/$operation").andExpect { status { isUnauthorized() } }
        }
        assertThat(referrals.preview(owner, link.token).applicationId).isNull()

        val draft = referrals.accept(owner, link.token)
        expectLanding()
        expire(link.id)
        for (token in listOf(link.token, "A".repeat(43), "invalid")) {
            postToken(publicPath, token).andExpect {
                status { isNotFound() }
                jsonPath("$.message") { value("Приглашение недоступно") }
            }
        }
        assertThat(referrals.preview(owner, link.token).applicationId).isEqualTo(draft.applicationId)
    }

    @Test
    fun `restarting demo seeding preserves both portfolios and the accepted client's draft`() {
        val anna = users.findByLogin("demo-agent")!!
        val pavel = users.findByLogin("demo-agent-internal")!!
        val agents = listOf(anna, pavel).map { CurrentUser(it.id, it.role, it.companyId, it.fullName) }
        val before = agents.map(portfolio::list)
        val company = client("demo-market").requireCompany()
        val drafts = applications.listByCompany(company).map { it.id }
        demo.seed(anna.passwordHash)
        assertThat(agents.map(portfolio::list)).isEqualTo(before)
        assertThat(applications.listByCompany(company).map { it.id }).isEqualTo(drafts)
        assertThat(before.map { it.program }).containsExactly(ReferralProgram.EXTERNAL, ReferralProgram.INTERNAL)
    }

    @Test
    @Transactional
    fun `legacy demo examples stay hidden until a customer advances them`() {
        val external = client("demo-agent")
        val internal = client("demo-agent-internal")
        val externalKey = UUID.fromString("3ee97a7f-8880-4e2e-903c-31a6ac5a3e4a")
        val internalKey = UUID.fromString("17aa7e1c-489d-4277-8ab6-d45b0f4f486a")
        val owner = client("demo-market")
        assertThat(jdbc.sql("""select count(*) from sales_referrals
            where (agent_id = :external and request_hash = :externalKey)
               or (agent_id = :internal and request_hash = :internalKey)""")
            .param("external", external.id).param("externalKey", ReferralTokens.hash(externalKey.toString()))
            .param("internal", internal.id).param("internalKey", ReferralTokens.hash(internalKey.toString()))
            .query(Long::class.java).single()).isZero()

        val externalExample = legacyReferral(jdbc, external, externalKey)
        val internalExample = legacyReferral(jdbc, internal, internalKey)
        val draft = referrals.accept(owner, internalExample.token)
        val genuine = legacyReferral(jdbc, external, internalKey)
        val otherAgent = agent()
        val sameRequest = legacyReferral(jdbc, otherAgent, externalKey)

        assertThat(portfolio.list(external).items.map { it.id }).contains(genuine.id).doesNotContain(externalExample.id)
        assertThat(portfolio.list(internal).items.map { it.id }).doesNotContain(internalExample.id)
        assertThat(portfolio.list(otherAgent).items.map { it.id }).contains(sameRequest.id)
        assertThat(referrals.preview(owner, externalExample.token).applicationId).isNull()
        assertThat(referrals.preview(owner, internalExample.token).applicationId).isEqualTo(draft.applicationId)
        referrals.accept(owner, externalExample.token)
        assertThat(portfolio.list(external).items.single { it.id == externalExample.id }.stage).isEqualTo(ReferralStage.DRAFT)
        jdbc.sql("update applications set status='SUBMITTED', submitted_at=now() where id=:app")
            .param("app", draft.applicationId).update()
        assertThat(portfolio.list(internal).items.single { it.id == internalExample.id }.stage).isEqualTo(ReferralStage.IN_PROGRESS)
    }

    @Test
    fun `concurrent checkouts of one cart create a single order and referral for the store agent`() {
        val key = UUID.randomUUID()
        val cart = OrderSelection(listOf(SelectedSku("CNC_BASE", 1)))
        val attempts = together(List(4) { { checkout.fromStore(key, cart) } })
        val order = attempts.distinct().single()
        assertThat(order.token).matches("[A-Za-z0-9_-]{43}")
        val merchant = client("demo-agent")
        assertThat(checkout.list(merchant).map { it.id }).doesNotContain(order.order.id)
        assertThat(portfolio.list(merchant).items.map { it.id }).doesNotContain(order.order.id)
        orderFlow.accept(client(), order.token, "2000000".toBigDecimal(), 60)
        assertThat(checkout.list(merchant).map { it.id }).containsOnlyOnce(order.order.id)
        assertThat(portfolio.list(merchant).items.map { it.id }).containsOnlyOnce(order.order.id)
    }

    @Test
    fun `agent portfolios keep historic referrals and rewards isolated`() {
        val first = agent()
        val second = agent(ReferralProgram.INTERNAL)
        val key = UUID.randomUUID()
        val invitation = legacyReferral(jdbc, first, key)
        val another = legacyReferral(jdbc, second, key)
        assertThat(another.token).isNotEqualTo(invitation.token)
        assertThat(invite(first).token).isNotEqualTo(invitation.token)
        val list = portfolio.list(first)
        assertThat(list.items.map { it.id }).hasSize(2).contains(invitation.id).doesNotContain(another.id)
        assertThat(list.items.all { it.stage == ReferralStage.INVITED && it.rewardStatus == RewardStatus.PENDING }).isTrue()
        val card = mapper.readTree(mapper.writeValueAsString(list.items.first()))
        assertThat(card.propertyNames()).containsExactlyInAnyOrder("id", "createdAt", "expiresAt", "stage", "program", "rewardRub", "rewardStatus",
            "rewardRatePercent", "rewardCapRub", "orderPaid")
        denied { referrals.accept(first, another.token) }
        denied { portfolio.list(client()) }
    }

    @Test
    fun `preview and acceptance preserve the original program and reward across a tariff change`() {
        val agent = agent()
        val owner = client()
        val other = client("demo-market")
        val first = invite(agent)
        val promised = portfolio.list(agent).items.single()
        assertThat(promised.rewardRatePercent).isEqualByComparingTo("0.5")
        assertThat(promised.rewardCapRub).isEqualByComparingTo("100000")
        val preview = referrals.preview(owner, first.token)
        assertThat(preview.agentName).isEqualTo(agent.name)
        assertThat(preview.applicationId).isNull()
        assertThat(promised.stage).isEqualTo(ReferralStage.INVITED)

        jdbc.sql("update sales_agent_profiles set program = 'INTERNAL' where agent_id = :id").param("id", agent.id).update()
        val next = legacyReferral(jdbc, agent, rate = "0.75".toBigDecimal(), cap = "15000".toBigDecimal())
        val newOffer = portfolio.list(agent).items.single { it.id == next.id }
        assertThat(newOffer.program).isEqualTo(ReferralProgram.INTERNAL)
        assertThat(newOffer.rewardRub).isNull()
        assertThat(newOffer.rewardRatePercent).isEqualByComparingTo("0.75")
        assertThat(newOffer.rewardCapRub).isEqualByComparingTo("15000")
        assertThat(referrals.preview(owner, first.token).program).isEqualTo(ReferralProgram.EXTERNAL)
        val results = together(List(4) { { tx.execute { referrals.accept(owner, first.token) }!! } })
        val accepted = results.distinct().single()
        val app = applications.findById(accepted.applicationId)!!
        assertThat(app.applicantId).isEqualTo(owner.id)
        assertThat(app.companyId).isEqualTo(owner.companyId)
        assertThat(app.status).isEqualTo(ApplicationStatus.DRAFT)
        val acceptedEvent = events.listByApplication(app.id).single { it.type == EventTypes.REFERRAL_ACCEPTED }
        assertThat(acceptedEvent.actorId).isEqualTo(owner.id)
        assertThat(acceptedEvent.actorType).isEqualTo(ActorType.CLIENT)
        val payload = mapper.readTree(acceptedEvent.payload)
        assertThat(payload.propertyNames()).containsExactly("message")
        assertThat(payload.get("message").asString()).isEqualTo(agent.name)
        assertThat(referrals.preview(owner, first.token).applicationId).isEqualTo(app.id)
        unavailable { referrals.preview(other, first.token) }
        unavailable { referrals.accept(other, first.token) }

        val card = portfolio.list(agent).items.single { it.id == first.id }
        assertThat(card.program).isEqualTo(ReferralProgram.EXTERNAL)
        assertThat(card.rewardRub).isNull()
        assertThat(card.rewardRatePercent).isEqualByComparingTo("0.5")
        assertThat(card.rewardCapRub).isEqualByComparingTo("100000")
        assertThat(card.stage).isEqualTo(ReferralStage.DRAFT)
        expire(first.id)
        assertThat(referrals.accept(owner, first.token)).isEqualTo(accepted)
        assertThat(referrals.preview(owner, first.token).program).isEqualTo(ReferralProgram.EXTERNAL)
    }

    @Test
    fun `two clients racing one invitation cannot obtain the same application`() {
        val agent = agent()
        val link = invite(agent)
        val clients = listOf(client(), client("demo-market"))
        val result = together(clients.map { user -> {
            try {
                referrals.accept(user, link.token).applicationId
            } catch (e: ApiException) {
                assertThat(e.code).isEqualTo("NOT_FOUND")
                null
            }
        } })
        assertThat(result.filterNotNull()).hasSize(1)
        val winner = result.indexOfFirst { it != null }
        assertThat(applications.findById(requireNotNull(result[winner]))!!.applicantId).isEqualTo(clients[winner].id)
        unavailable { referrals.preview(clients[1 - winner], link.token) }
    }

    @Test
    fun `expired and unknown tokens are indistinguishable and an interrupted acceptance leaves no orphan draft`() {
        val agent = agent()
        val owner = client()
        val link = invite(agent)
        val rolledBack = tx.execute { status ->
            val app = referrals.accept(owner, link.token)
            status.setRollbackOnly()
            app.applicationId
        }!!
        assertThat(applications.findById(rolledBack)).isNull()
        assertThat(events.listByApplication(rolledBack)).isEmpty()
        assertThat(referrals.preview(owner, link.token).applicationId).isNull()

        expire(link.id)
        unavailable { referrals.preview(owner, link.token) }
        unavailable { referrals.accept(owner, link.token) }
        unavailable { referrals.accept(owner, "not-a-token") }
        unavailable { referrals.preview(owner, "A".repeat(43)) }
        val card = portfolio.list(agent).items.single()
        assertThat(card.stage).isEqualTo(ReferralStage.EXPIRED)
        assertThat(card.rewardStatus).isEqualTo(RewardStatus.CANCELLED)
    }

    @Test
    fun `the referral appears in client history immediately and in the bank dossier only after submission`() {
        val agent = agent()
        val owner = client()
        val analyst = client("head")
        val id = referrals.accept(owner, invite(agent).token).applicationId
        val view = queries.view(owner, id)
        val clientEvent = view.timeline.single { it.type == EventTypes.REFERRAL_ACCEPTED }
        assertThat(clientEvent.title).isEqualTo("Заявка начата по приглашению агента")
        assertThat(clientEvent.description).isEqualTo(agent.name)
        assertThat(assertThrows<ApiException> { dossiers.dossier(analyst, id) }.code).isEqualTo("NOT_FOUND")
        val form = mapper.readTree("""{"finance":{"annualRevenue":9600000,"netProfit":1450000,"monthlyLoanPayments":38000},
            "confirmations":{"dataAccurate":true}}""")
        service.updateDraft(owner, id, view.version, UpdateDraftRequest(productCode = "EXPRESS", amount = 1000000.toBigDecimal(),
            termMonths = 24, purpose = Purpose.WORKING_CAPITAL, form = form, bkiConsent = true))
        service.submit(owner, id, UUID.randomUUID().toString())
        val bankEvent = dossiers.dossier(analyst, id).timeline.single { it.type == EventTypes.REFERRAL_ACCEPTED }
        assertThat(bankEvent.title).isEqualTo(clientEvent.title)
        assertThat(bankEvent.description).isEqualTo(agent.name)
        assertThat(events.listSince(clientEvent.id - 1, null, 500).none { it.id == clientEvent.id }).isTrue()
    }

    @Test
    fun `existing legacy draft can be submitted independently and does not earn a referral reward`() {
        val owner = client()
        val agent = agent()
        val draft = service.createDraft(owner, CreateDraftRequest("EXPRESS", 1000000.toBigDecimal(), 24, Purpose.WORKING_CAPITAL))
        val form = mapper.readTree("""{"finance":{"annualRevenue":9600000,"netProfit":1450000,"monthlyLoanPayments":38000},
            "confirmations":{"dataAccurate":true}}""")
        service.updateDraft(owner, draft.id, draft.version, UpdateDraftRequest(form = form, bkiConsent = true))
        jdbc.sql("insert into sales_agent_grants(application_id, agent_id, granted_by) values(:app, :agent, :owner)")
            .param("app", draft.id).param("agent", agent.id).param("owner", owner.id).update()
        val submitted = service.submit(owner, draft.id, UUID.randomUUID().toString())
        assertThat(submitted.status).isEqualTo(ApplicationStatus.SUBMITTED)
        assertThat(submitted.timeline.none { it.type == EventTypes.REFERRAL_ACCEPTED }).isTrue()
        assertThat(portfolio.list(agent).items).isEmpty()
        assertThat(jdbc.sql("select count(*) from sales_referrals where application_id = :app")
            .param("app", draft.id).query(Long::class.java).single()).isZero()
    }

    private fun expire(id: UUID) {
        jdbc.sql("""update sales_referrals set created_at = now() - interval '31 days',
                expires_at = now() - interval '1 day' where id = :id""").param("id", id).update()
    }

    private fun denied(action: () -> Unit) = assertThat(assertThrows<ApiException> { action() }.code).isEqualTo("ACCESS_DENIED")
    private fun unavailable(action: () -> Unit) = assertThat(assertThrows<ApiException> { action() }.message).isEqualTo("Приглашение недоступно")

    private fun <T> together(tasks: List<() -> T>): List<T> {
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(tasks.size)
        return try {
            val futures = tasks.map { task -> pool.submit<T> { start.await(); task() } }
            start.countDown()
            futures.map { it.get(10, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }
}

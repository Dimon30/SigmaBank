package ru.smartcredit.api.salesagent

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.UpdateDraftRequest
import ru.smartcredit.api.application.usecase.ApplicationService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.product.Purpose
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SalesDelegationTest : ApiTest() {
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var service: ApplicationService
    @Autowired private lateinit var grants: ClientSalesGrants
    @Autowired private lateinit var drafts: SalesAgentDrafts
    @Autowired private lateinit var portfolio: SalesPortfolio
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var jdbc: JdbcClient

    private fun user(login: String) = users.findByLogin(login)!!.let { CurrentUser(it.id, it.role, it.companyId, it.fullName) }
    private val client get() = user("demo-coffee")
    private val agent get() = user("demo-agent")

    private fun draft(owner: CurrentUser = client): UUID {
        val app = service.createDraft(owner, CreateDraftRequest("EXPRESS", BigDecimal("1000000"), 24, Purpose.WORKING_CAPITAL))
        val form = mapper.readTree("""{"finance":{"annualRevenue":9600000,"netProfit":1450000,"monthlyLoanPayments":38000},
            "confirmations":{"dataAccurate":true}}""")
        service.updateDraft(owner, app.id, app.version, UpdateDraftRequest(form = form, bkiConsent = true))
        return app.id
    }

    private fun fails(code: String, action: () -> Unit) {
        assertThat(assertThrows<ApiException> { action() }.code).isEqualTo(code)
    }

    @Test
    fun `owner reviews the prepared version, returns a correction and submits once`() {
        val id = draft()
        val key = UUID.randomUUID().toString()
        val granted = grants.grant(client, id, "demo-agent")
        assertThat(granted.grant!!.agentName).isEqualTo(agent.name)
        assertThat(grants.grant(client, id, "demo-agent")).isEqualTo(granted)
        fails("SALES_AGENT_EDITING") { service.submit(client, id, key, granted.version) }
        val edited = drafts.update(agent, id, SalesDraftPatch(granted.version, BigDecimal("1200000"), 18, "Кофемашина"))
        assertThat(edited.termMonths).isEqualTo(18)
        fails("VERSION_CONFLICT") { drafts.handoff(agent, id, granted.version) }
        val review = drafts.handoff(agent, id, edited.version)
        assertThat(review.canEdit).isFalse()
        fails("AGENT_READ_ONLY") { drafts.update(agent, id, SalesDraftPatch(review.version, termMonths = 12)) }
        fails("BAD_COMMENT") { grants.returnDraft(client, id, ReturnDraftRequest(review.version, " ")) }
        val returned = grants.returnDraft(client, id, ReturnDraftRequest(review.version, "Включите доставку"))
        assertThat(portfolio.card(agent, id).comment).isEqualTo("Включите доставку")
        val corrected = drafts.update(agent, id, SalesDraftPatch(returned.version, amount = BigDecimal("1250000")))
        val final = drafts.handoff(agent, id, corrected.version)
        fails("VERSION_CONFLICT") { service.submit(client, id, key) }
        fails("VERSION_CONFLICT") { service.submit(client, id, key, review.version) }
        assertThat(service.submit(client, id, key, final.version).status).isEqualTo(ApplicationStatus.SUBMITTED)
        assertThat(service.submit(client, id, key, final.version).status).isEqualTo(ApplicationStatus.SUBMITTED)
        assertThat(portfolio.card(agent, id).canEdit).isFalse()
        assertThat(events.listByApplication(id).filter { it.type == EventTypes.SALES_DRAFT_HANDED_OFF })
            .allMatch { it.actorId == agent.id && it.actorType == ActorType.SALES_AGENT }
        val submittedVersion = grants.get(client, id).version
        assertThat(grants.revoke(client, id)).isEqualTo(ClientSalesAccess(null, submittedVersion))
        fails("NOT_FOUND") { portfolio.card(agent, id) }
    }

    @Test
    fun `only the applicant can grant access and only the assigned agent can view it`() {
        val id = draft()
        val unrelated = draft()
        val colleague = client.copy(id = UUID.randomUUID())
        fails("NOT_FOUND") { grants.grant(colleague, id, "demo-agent") }
        fails("NOT_FOUND") { grants.grant(client, id, "demo-coffee") }
        fails("NOT_FOUND") { grants.grant(client, id, "demo-") }
        fails("ACCESS_DENIED") { portfolio.portfolio(client) }
        val grant = grants.grant(client, id, "demo-agent")
        val otherAgent = agent.copy(id = UUID.randomUUID())
        assertThat(portfolio.portfolio(otherAgent)).isEmpty()
        fails("NOT_FOUND") { drafts.handoff(otherAgent, id, grant.version) }
        fails("NOT_FOUND") { portfolio.card(agent, unrelated) }
        assertThat(portfolio.portfolio(agent).map { it.id }).contains(id).doesNotContain(unrelated)
        val revoked = grants.revoke(client, id)
        assertThat(grants.revoke(client, id)).isEqualTo(revoked)
        assertThat(portfolio.portfolio(agent).map { it.id }).doesNotContain(id)
        fails("NOT_FOUND") { drafts.update(agent, id, SalesDraftPatch(grant.version, termMonths = 18)) }
        assertThat(service.submit(client, id, UUID.randomUUID().toString()).status).isEqualTo(ApplicationStatus.SUBMITTED)
    }

    @Test
    fun `expired access disappears from the portfolio and owner can regrant or submit independently`() {
        val id = draft()
        grants.grant(client, id, "demo-agent")
        jdbc.sql("""update sales_agent_grants set granted_at = now() - interval '31 days',
                expires_at = now() - interval '1 day' where application_id = :id""").param("id", id).update()
        assertThat(grants.get(client, id).grant).isNull()
        assertThat(portfolio.portfolio(agent).map { it.id }).doesNotContain(id)
        fails("NOT_FOUND") { drafts.handoff(agent, id, 0) }
        val renewed = grants.grant(client, id, "demo-agent")
        assertThat(portfolio.card(agent, id).expiresAt).isEqualTo(renewed.grant!!.expiresAt)
        grants.revoke(client, id)
        assertThat(service.submit(client, id, UUID.randomUUID().toString()).status).isEqualTo(ApplicationStatus.SUBMITTED)
    }

    @Test
    fun `concurrent edits to a single version have one winner and one history event`() {
        val id = draft()
        val version = grants.grant(client, id, "demo-agent").version
        fails("BAD_AMOUNT") { drafts.update(agent, id, SalesDraftPatch(version, BigDecimal("1200.123"))) }
        fails("BAD_TERM") { drafts.update(agent, id, SalesDraftPatch(version, termMonths = -1)) }
        fails("EMPTY_PATCH") { drafts.update(agent, id, SalesDraftPatch(version)) }
        val currentAgent = agent
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val writes = listOf(12, 18).map { term ->
                pool.submit<String> {
                    start.await(5, TimeUnit.SECONDS)
                    try {
                        drafts.update(currentAgent, id, SalesDraftPatch(version, termMonths = term))
                        "OK"
                    } catch (conflict: ApiException) {
                        conflict.code
                    }
                }
            }
            start.countDown()
            assertThat(writes.map { it.get(10, TimeUnit.SECONDS) }).containsExactlyInAnyOrder("OK", "VERSION_CONFLICT")
        } finally {
            pool.shutdownNow()
        }
        assertThat(portfolio.card(agent, id).version).isEqualTo(version + 1)
        assertThat(events.listByApplication(id).count { it.type == EventTypes.SALES_DRAFT_UPDATED }).isEqualTo(1)
    }
}

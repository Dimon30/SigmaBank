package ru.smartcredit.api.inperson

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import ru.smartcredit.api.auth.AccessTokenIssuer
import ru.smartcredit.api.auth.UserPresentation
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.application.UpdateDraftRequest
import ru.smartcredit.api.application.usecase.ApplicationService
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.User
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.ApiException
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.TaxpayerId
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class InPersonDraftsTest : ApiTest() {
    @Autowired private lateinit var drafts: InPersonDrafts
    @Autowired private lateinit var issuer: AccessTokenIssuer
    @Autowired private lateinit var presentation: UserPresentation
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var companies: CompanyRepository
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var service: ApplicationService
    @Autowired private lateinit var jdbc: JdbcClient

    @Test
    fun `creation validates passport tax id product and request without registering a recipient`() {
        val agent = agent()
        val request = request()
        val key = UUID.randomUUID()
        fun create(r: InPersonDraftRequest) = drafts.create(agent, key, r)
        fails("PASSPORT_CHECK_REQUIRED") { create(request.copy(passportChecked = false)) }
        val wrongCheckDigit = (request.inn.last().digitToInt() + 1) % 10
        fails("BAD_INN") { create(request.copy(inn = request.inn.dropLast(1) + wrongCheckDigit)) }
        fails("BAD_AMOUNT") { create(request.copy(amount = "1000000.001".toBigDecimal())) }
        fails("BAD_TERM") { create(request.copy(termMonths = 0)) }
        assertThat(drafts.forAgent(agent)).isEmpty()
        val results = concurrently { create(request) }
        val draft = results.first()
        assertThat(results).allMatch { it.id == draft.id }
        assertThat(create(request.copy(amount = "1000000.00".toBigDecimal())).id).isEqualTo(draft.id)
        fails("DRAFT_REQUEST_CHANGED") { create(request.copy(termMonths = 18)) }
        assertThat(companies.findByInn(request.inn)).isNull()
        assertThat(drafts.forAgent(agent).single().status).isEqualTo(InPersonDraftStatus.PENDING)
        val other = agent()
        assertThat(drafts.forAgent(other)).isEmpty()
        assertThat(drafts.create(other, key, request).id).isNotEqualTo(draft.id)
        assertThat(applications.findById(draft.id)).isNull()
        assertThat(jdbc.sql("select count(*) from sales_referrals where id=:id").param("id", draft.id)
            .query(Long::class.java).single()).isZero()
    }

    @Test
    fun `client visibility and decisions require the confirmed representative for the matching company`() {
        val agent = agent()
        val request = request()
        val id = drafts.create(agent, UUID.randomUUID(), request).id
        val owner = representative(request.inn)
        assertThat(drafts.forClient(owner)).isEqualTo(PossibleApplications(false, emptyList()))
        fails("AUTHORITY_REQUIRED") { drafts.accept(owner, id) }
        fails("AUTHORITY_REQUIRED") { drafts.decline(owner, id) }
        val other = representative(request().inn)
        setAuthority(other, "CONFIRMED")
        assertThat(drafts.forClient(other)).isEqualTo(PossibleApplications(true, emptyList()))
        fails("NOT_FOUND") { drafts.accept(other, id) }
        fails("NOT_FOUND") { drafts.decline(other, id) }
        setAuthority(owner, "CONFIRMED")
        assertThat(drafts.forClient(owner).items.single().id).isEqualTo(id)
        assertThat(applications.listByCompany(owner.requireCompany())).isEmpty()
        drafts.decline(owner, id)
        drafts.decline(owner, id)
        fails("DRAFT_DECLINED") { drafts.accept(owner, id) }
        assertThat(drafts.forClient(owner).items).isEmpty()
        assertThat(drafts.forAgent(agent).single().status).isEqualTo(InPersonDraftStatus.DECLINED)
        assertThat(applications.listByCompany(owner.requireCompany())).isEmpty()
    }

    @Test
    fun `concurrent acceptance creates one ordinary draft with agent attribution and no public claim`() {
        val agent = agent()
        val request = request()
        val id = drafts.create(agent, UUID.randomUUID(), request).id
        val owner = representative(request.inn)
        setAuthority(owner, "CONFIRMED")
        val results = concurrently { drafts.accept(owner, id).applicationId }
        val appId = results.first()
        assertThat(results).allMatch { it == appId }
        val app = applications.listByCompany(owner.requireCompany()).single()
        assertThat(app.id).isEqualTo(appId)
        assertThat(app.applicantId).isEqualTo(owner.id)
        assertThat(app.status).isEqualTo(ApplicationStatus.DRAFT)
        assertThat(app.amount).isEqualByComparingTo(request.amount)
        assertThat(app.termMonths).isEqualTo(request.termMonths)
        assertThat(app.purposeDescription).isEqualTo(request.description)
        assertThat(app.submittedAt).isNull()
        assertThat(app.bkiConsentAt).isNull()
        assertThat(drafts.forAgent(agent).single().status).isEqualTo(InPersonDraftStatus.ACCEPTED)
        assertThat(drafts.forClient(owner).items).isEmpty()
        fails("DRAFT_ALREADY_ACCEPTED") { drafts.decline(owner, id) }
        assertThat(jdbc.sql("""select exists(select 1 from sales_referrals f join in_person_drafts d on d.id=f.id
            where f.id=:id and f.agent_id=:agent and f.accepted_by=:owner and f.application_id=:app
            and f.reward_rate_percent=d.reward_rate_percent and f.reward_cap_rub=d.reward_cap_rub
            and f.token_seed is null and f.token_hash is null
            and not exists(select 1 from sales_referral_rewards where referral_id=f.id))""")
            .param("id", id).param("agent", agent.id).param("owner", owner.id).param("app", app.id)
            .query(Boolean::class.javaObjectType).single()).isTrue()
    }

    @Test
    fun `revoked authority forbids submitting and replaying in-person drafts while direct application rules stay unchanged`() {
        val request = request()
        val owner = representative(request.inn)
        setAuthority(owner, "CONFIRMED")
        val id = drafts.create(agent(), UUID.randomUUID(), request).id
        val app = drafts.accept(owner, id).applicationId
        val key = UUID.randomUUID().toString()
        setAuthority(owner, "REVOKED")
        fails("AUTHORITY_REQUIRED") { service.submit(owner, app, key) }
        assertThat(applications.findById(app)!!.submittedAt).isNull()
        val normal = service.createDraft(owner, CreateDraftRequest())
        fails("INCOMPLETE_APPLICATION") { service.submit(owner, normal.id, key) }
        setAuthority(owner, "CONFIRMED")
        val form = mapper.readTree("""{"finance":{"annualRevenue":9600000,"netProfit":1450000,"monthlyLoanPayments":38000},
            "confirmations":{"dataAccurate":true}}""")
        service.updateDraft(owner, app, applications.findById(app)!!.version, UpdateDraftRequest(form = form, bkiConsent = true))
        assertThat(service.submit(owner, app, key).status).isEqualTo(ApplicationStatus.SUBMITTED)
        assertThat(service.submit(owner, app, key).id).isEqualTo(app)
        fails("INVALID_TRANSITION") { service.submit(owner, app, UUID.randomUUID().toString()) }
        assertThat(events.listByApplication(app).count { it.type == EventTypes.SUBMITTED }).isEqualTo(1)
        setAuthority(owner, "REVOKED")
        fails("AUTHORITY_REQUIRED") { service.submit(owner, app, key) }
    }

    @Test
    fun `accepted personal copy is inaccessible in the ordinary cabinet after revocation and for other representatives`() {
        val request = request()
        val owner = representative(request.inn)
        val colleague = representative(request.inn)
        setAuthority(owner, "CONFIRMED")
        setAuthority(colleague, "CONFIRMED")
        val ordinary = service.createDraft(owner, CreateDraftRequest()).id
        val prepared = drafts.create(agent(), UUID.randomUUID(), request)
        val id = drafts.accept(owner, prepared.id).applicationId
        fails("NOT_FOUND") { drafts.accept(colleague, prepared.id) }
        fails("NOT_FOUND") { drafts.decline(colleague, prepared.id) }

        fun token(user: CurrentUser): String {
            val account = users.findById(user.id)!!
            return issuer.issue(account, presentation.view(account)).accessToken
        }
        fun listAndFeed(bearer: String, visible: Boolean) {
            for (path in listOf("/api/v1/client/applications", "/api/v1/client/feed")) {
                val response = mvc.get(path) { header("Authorization", "Bearer $bearer") }
                    .andExpect { status { isOk() } }.andReturn().response.contentAsString
                assertThat(response).contains(ordinary.toString())
                assertThat(response.contains(id.toString())).isEqualTo(visible)
            }
        }
        val visible = token(owner)
        listAndFeed(visible, true)
        val path = "/api/v1/client/applications/$id"
        mvc.get(path) { header("Authorization", "Bearer $visible") }.andExpect { status { isOk() } }
        setAuthority(owner, "REVOKED")
        for (bearer in listOf(visible, token(colleague))) {
            listAndFeed(bearer, false)
            val auth = "Bearer $bearer"
            for (suffix in listOf("", "/signing", "/order", "/explanation")) {
                mvc.get(path + suffix) { header("Authorization", auth) }.andExpect { status { isNotFound() } }
            }
            mvc.patch(path) {
                header("Authorization", auth); header("If-Match", "0")
                contentType = MediaType.APPLICATION_JSON; content = """{"amount":1100000}"""
            }.andExpect { status { isNotFound() } }
            for ((endpoint, body) in listOf("$path/cancel" to "{}", "$path/sign" to """{"password":"test"}""",
                "$path/assistant/proposal" to """{"text":"Измените сумму кредита"}""",
                "/api/v1/client/analytics/applications/$id/events" to """{"type":"DRAFT_OPENED"}""")) {
                mvc.post(endpoint) {
                    header("Authorization", auth); header("Idempotency-Key", UUID.randomUUID().toString())
                    contentType = MediaType.APPLICATION_JSON; content = body
                }.andExpect { status { isNotFound() } }
            }
            mvc.get("/api/v1/client/applications/$ordinary") { header("Authorization", auth) }.andExpect { status { isOk() } }
        }
        assertThat(applications.findById(id)!!.status).isEqualTo(ApplicationStatus.DRAFT)
        assertThat(applications.findById(id)!!.amount).isEqualByComparingTo(request.amount)
        assertThat(jdbc.sql("select count(*) from product_events where application_id=:app").param("app", id)
            .query(Long::class.java).single()).isZero()
        setAuthority(owner, "CONFIRMED")
        listAndFeed(visible, true)
        fails("NOT_FOUND") { service.submit(colleague, id, UUID.randomUUID().toString()) }
    }

    @Test
    fun `replayed purchase order preserves all negotiated terms and records no passport check`() {
        val order = InPersonPurchaseOrder("  Партия материалов  ", "1250000".toBigDecimal(), "250000".toBigDecimal())
        val request = request().copy(purchaseOrder = order, passportChecked = false)
        val agent = agent()
        val key = UUID.randomUUID()
        val attempts = concurrently { drafts.create(agent, key, request) }
        val draft = attempts.first()
        assertThat(attempts).allMatch { it.id == draft.id }
        assertThat(draft.purchaseOrder!!.item).isEqualTo("Партия материалов")
        assertThat(draft.purchaseOrder.price).isEqualByComparingTo(order.price)
        assertThat(drafts.forAgent(agent).single()).isEqualTo(draft)
        assertThat(drafts.forAgent(agent())).isEmpty()
        assertThat(companies.findByInn(request.inn)).isNull()
        assertThat(jdbc.sql("select (created_at is not null and passport_checked_at is null) from in_person_drafts where id=:id")
            .param("id", draft.id).query(Boolean::class.javaObjectType).single()).isTrue()
        val equivalent = order.copy(item = order.item.trim(), price = "1250000.00".toBigDecimal(), ownContribution = "250000.00".toBigDecimal())
        assertThat(drafts.create(agent, key, request.copy(purchaseOrder = equivalent)).id).isEqualTo(draft.id)
        for (change in listOf(
            request.copy(purchaseOrder = order.copy(item = "Другой заказ")),
            request.copy(purchaseOrder = order.copy(price = "1300000".toBigDecimal(), ownContribution = "300000".toBigDecimal())),
            request.copy(purchaseOrder = null, passportChecked = true),
            request.copy(termMonths = 18),
        )) fails("DRAFT_REQUEST_CHANGED") { drafts.create(agent, key, change) }
        assertThat(drafts.forAgent(agent)).containsExactly(draft)
    }

    @Test
    fun `only an authorized matching representative sees the order and explicitly creates a bank credit draft`() {
        val order = InPersonPurchaseOrder("Три холодильные витрины", 1_000_000.toBigDecimal(), 0.toBigDecimal())
        val request = request().copy(purchaseOrder = order, passportChecked = false, description = "Доставка включена")
        val agent = agent()
        val prepared = drafts.create(agent, UUID.randomUUID(), request)
        val director = representative(request.inn)
        val other = representative(request().inn)
        setAuthority(other, "CONFIRMED")
        assertThat(drafts.forClient(other).items).isEmpty()
        fails("NOT_FOUND") { drafts.accept(other, prepared.id) }
        assertThat(drafts.forClient(director).items).isEmpty()
        fails("AUTHORITY_REQUIRED") { drafts.accept(director, prepared.id) }

        setAuthority(director, "CONFIRMED")
        assertThat(drafts.forClient(director).items.single()).isEqualTo(prepared)
        assertThat(applications.listByCompany(director.requireCompany())).isEmpty()
        assertThat(jdbc.sql("select count(*) from sales_referrals where id=:id")
            .param("id", prepared.id).query(Long::class.java).single()).isZero()

        val ids = concurrently { drafts.accept(director, prepared.id).applicationId }
        val app = applications.listByCompany(director.requireCompany()).single()
        assertThat(ids).allMatch { it == app.id }
        assertThat(app.status).isEqualTo(ApplicationStatus.DRAFT)
        assertThat(app.applicantId).isEqualTo(director.id)
        assertThat(app.amount).isEqualByComparingTo(request.amount)
        assertThat(jdbc.sql("select items -> 0 ->> 'sku' from sales_orders where referral_id = :id")
            .param("id", prepared.id).query(String::class.java).single()).isEqualTo("IN_PERSON_ITEM")
        assertThat(app.purposeDescription).contains(order.item, "1000000.00 ₽", "0.00 ₽", "Доставка включена")
        assertThat(app.submittedAt).isNull()
        assertThat(drafts.forClient(director).items).isEmpty()
        assertThat(drafts.forAgent(agent).single().status).isEqualTo(InPersonDraftStatus.ACCEPTED)
        assertThat(jdbc.sql("select count(*) from sales_referrals where id=:id and agent_id=:agent and application_id=:app")
            .param("id", prepared.id).param("agent", agent.id).param("app", app.id).query(Long::class.java).single()).isOne()
    }

    private companion object {
        val nextCompanyNumber = AtomicInteger(60_000)
    }

    private fun request(): InPersonDraftRequest {
        val inn = TaxpayerId.completeCompany("0199" + nextCompanyNumber.getAndIncrement())
        return InPersonDraftRequest(inn, true, "EXPRESS", Purpose.WORKING_CAPITAL, 1_000_000.toBigDecimal(), 24, "Оборотные средства")
    }

    private fun agent(): CurrentUser {
        val agent = newUser(Role.SALES_AGENT, null)
        jdbc.sql("insert into sales_agent_profiles(agent_id,program) values (:id,'EXTERNAL')").param("id", agent.id).update()
        return agent
    }

    private fun representative(inn: String): CurrentUser {
        val companyId = companies.insertIfAbsent(UUID.randomUUID(), inn, EntityKind.UL, "Тестовая компания")
        return newUser(Role.CLIENT, companyId)
    }

    private fun newUser(role: Role, companyId: UUID?): CurrentUser {
        val id = UUID.randomUUID()
        val user = User(id, "in-person-$id", "test", role, "Тест", null, companyId, null, null)
        users.insert(user)
        return CurrentUser(id, role, companyId, user.fullName)
    }

    private fun setAuthority(owner: CurrentUser, status: String) {
        assertThat(jdbc.sql("update company_authorities set status=:status where representative_id=:id")
            .param("status", status).param("id", owner.id).update()).isOne()
    }

    private fun fails(code: String, action: () -> Unit) {
        assertThat(assertThrows<ApiException> { action() }.code).isEqualTo(code)
    }

    private fun <T> concurrently(action: () -> T): List<T> {
        val gate = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val attempts = List(2) { executor.submit<T> { gate.await(); action() } }
            gate.countDown()
            return attempts.map { it.get(10, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
    }
}

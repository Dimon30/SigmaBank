package ru.smartcredit.api.contract

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.reset
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.patch
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationProcessQueue
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.contract.disbursement.LoanDisbursementService
import ru.smartcredit.api.contract.signing.ContractSigningService
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.salesagent.CreatedReferral
import ru.smartcredit.api.salesagent.Referrals
import java.math.BigDecimal
import java.util.UUID

/** Без внешней тестовой транзакции: проверяются реальные commit/rollback и границы внешних вызовов. */
class ContractTransactionTest : ApiTest() {
    @Autowired private lateinit var signing: ContractSigningService
    @Autowired private lateinit var disbursement: LoanDisbursementService
    @Autowired private lateinit var contracts: ContractRepository
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var assessments: CreditDecisionRepository
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var referrals: Referrals
    @Autowired private lateinit var companies: CompanyRepository
    @Autowired private lateinit var jdbc: JdbcClient
    @MockitoSpyBean private lateinit var queue: ApplicationProcessQueue
    @MockitoSpyBean private lateinit var clients: ContractClients
    @MockitoSpyBean private lateinit var transitions: ApplicationTransitions
    private val signedHashes = mutableListOf<String>()

    @BeforeEach
    fun signatureIsRequestedOutsideTransaction() {
        doAnswer { invocation ->
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse()
            signedHashes += invocation.getArgument<String>(0)
            invocation.callRealMethod()
        }.`when`(clients).sign(anyString(), anyString(), anyString(), anyString())
    }

    @Test
    fun `сбой очереди откатывает договор статус событие и ключ а повтор не дублирует подпись`() {
        val invitation = referrals.create(account("demo-agent"), UUID.randomUUID())
        val app = acceptedApplication(invitation)
        assertThat(rewardCount(app.id)).isZero()
        val user = owner()
        val key = UUID.randomUUID().toString()
        val history = events.listByApplication(app.id)
        val failure = IllegalStateException("Не удалось поставить выдачу в очередь")
        doAnswer { invocation ->
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue()
            invocation.callRealMethod()
            assertThat(contracts.findByApplication(app.id)!!.signedAt).isNotNull()
            assertThat(applications.findById(app.id)!!.status).isEqualTo(ApplicationStatus.SIGNED)
            assertThat(events.listByApplication(app.id)).hasSize(history.size + 1)
            assertThat(taskCount(app.id)).isEqualTo(1)
            assertThat(keyCount(user, key)).isEqualTo(1)
            assertThat(rewardCount(app.id)).isEqualTo(1)
            throw failure
        }.`when`(queue).enqueueDisbursement(app.id)

        assertThatThrownBy { signing.sign(user, app.id, "demo1234", key) }.isSameAs(failure)
        assertThat(applications.findById(app.id)).isEqualTo(app)
        assertThat(contracts.findByApplication(app.id)).isNull()
        assertThat(events.listByApplication(app.id)).isEqualTo(history)
        assertThat(taskCount(app.id)).isZero()
        assertThat(keyCount(user, key)).isZero()
        assertThat(rewardCount(app.id)).isZero()

        reset(queue)
        signing.sign(user, app.id, "demo1234", key)
        val saved = contracts.findByApplication(app.id)!!
        assertThat(saved.documentHash).isEqualTo(signedHashes.last()).hasSize(64)
        assertThat(applications.findById(app.id)!!.status).isEqualTo(ApplicationStatus.SIGNED)
        assertThat(taskCount(app.id)).isEqualTo(1)
        assertThat(keyCount(user, key)).isEqualTo(1)
        assertThat(rewardCount(app.id)).isEqualTo(1)
        val matchesSignedContract = jdbc.sql("""
            select exists(select 1 from sales_referral_rewards w join sales_referrals r on r.id = w.referral_id
                join contracts c on c.id = w.contract_id and c.application_id = w.application_id
                where r.id = :invitation and w.contract_id = :contract and r.application_id = :app
                  and w.amount_rub = r.reward_rub and w.accrued_at = c.signed_at)
            """).param("invitation", invitation.id).param("contract", saved.id).param("app", app.id)
            .query(Boolean::class.java).single()
        assertThat(matchesSignedContract).isTrue()
        signing.sign(user, app.id, "demo1234", key)
        assertThat(contracts.findByApplication(app.id)).isEqualTo(saved)
        assertThat(events.listByApplication(app.id)).hasSize(history.size + 1)
        assertThat(taskCount(app.id)).isEqualTo(1)
        assertThat(signedHashes).hasSize(2)
        assertThat(rewardCount(app.id)).isEqualTo(1)
    }

    @Test
    fun `ошибка перехода откатывает счета и график а повтор выдачи записывает один результат`() {
        val accepted = acceptedApplication()
        assertThat(rewardCount(accepted.id)).isZero()
        signing.sign(owner(), accepted.id, "demo1234", UUID.randomUUID().toString())
        assertThat(rewardCount(accepted.id)).isZero()
        val app = applications.findById(accepted.id)!!
        val signed = contracts.findByApplication(app.id)!!
        val history = events.listByApplication(app.id)
        val offer = assessments.latestOffer(app.id)!!
        val company = companies.findById(app.companyId)!!
        var externalCalls = 0
        doAnswer { invocation ->
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse()
            externalCalls++
            invocation.callRealMethod()
        }.`when`(clients).disburse(signed.number, company.inn, offer.amount, offer.termMonths)
        val failure = IllegalStateException("Не удалось завершить выдачу")
        val resultMessage = mapOf("message" to "${MoneyFormat.rub(offer.amount)} зачислены на расчётный счёт 40802810000000000001",
            "loanAccount" to "45406810000000000001")
        doAnswer { invocation ->
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue()
            assertThat(contracts.findByApplication(app.id)!!.disbursedAt).isNotNull()
            invocation.callRealMethod()
            assertThat(applications.findById(app.id)!!.status).isEqualTo(ApplicationStatus.ISSUED)
            assertThat(events.listByApplication(app.id)).hasSize(history.size + 1)
            throw failure
        }.`when`(transitions).transition(app, ApplicationStatus.ISSUED, ActorType.SYSTEM, null,
            EventTypes.STATUS_CHANGED, resultMessage)

        assertThatThrownBy { disbursement.disburse(app) }.isSameAs(failure)
        assertThat(applications.findById(app.id)).isEqualTo(app)
        assertThat(contracts.findByApplication(app.id)).isEqualTo(signed)
        assertThat(events.listByApplication(app.id)).isEqualTo(history)

        reset(transitions)
        disbursement.disburse(app)
        val issued = contracts.findByApplication(app.id)!!
        assertThat(issued.disbursedAt).isNotNull()
        assertThat(apiJson(issued.schedule).size()).isEqualTo(offer.termMonths)
        assertThat(applications.findById(app.id)!!.status).isEqualTo(ApplicationStatus.ISSUED)
        // Повтор устаревшей задачи может вызвать АБС, но не записывает выдачу и историю повторно.
        disbursement.disburse(app)
        assertThat(contracts.findByApplication(app.id)).isEqualTo(issued)
        assertThat(events.listByApplication(app.id)).hasSize(history.size + 1)
        assertThat(externalCalls).isEqualTo(3)
    }

    private fun owner(): CurrentUser = account("demo-coffee")

    private fun account(login: String): CurrentUser = users.findByLogin(login)!!.let {
        CurrentUser(it.id, it.role, it.companyId, it.fullName)
    }

    private fun acceptedApplication(invitation: CreatedReferral? = null): Application {
        val authorization = "Bearer ${tokenFor("demo-coffee")}"
        val termsJson = """{"productCode":"EXPRESS","amount":1000000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        val id = if (invitation == null) {
            val body = mvc.post("/api/v1/client/applications") {
                header("Authorization", authorization)
                contentType = MediaType.APPLICATION_JSON
                content = termsJson
            }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
            UUID.fromString(apiJson(body).get("id").asString())
        } else {
            val draft = referrals.accept(owner(), invitation.token).applicationId
            mvc.patch("/api/v1/client/applications/$draft") {
                header("Authorization", authorization)
                header("If-Match", applications.findById(draft)!!.version.toString())
                contentType = MediaType.APPLICATION_JSON
                content = termsJson
            }.andExpect { status { isOk() } }
            draft
        }
        jdbc.sql("update applications set status = 'OFFER_ACCEPTED' where id = :id").param("id", id).update()
        val app = applications.findById(id)!!
        val amount = BigDecimal("1000000")
        val rate = BigDecimal("25.9")
        val terms = OfferTerms("EXPRESS", amount, 24, rate, LoanMath.annuityPayment(amount, rate, 24))
        val decisionId = assessments.saveDecision(id, PolicyDecision(Outcome.APPROVED, emptyList(), "Одобрено",
            terms, null, null, emptyMap()), "SYSTEM", null, null)
        val offerId = assessments.saveOffer(id, decisionId, app.productId!!, terms)
        assessments.setOfferState(offerId, "ACTIVE", "ACCEPTED")
        return app
    }

    private fun taskCount(id: UUID): Long = jdbc.sql("select count(*) from process_tasks where application_id = :id")
        .param("id", id).query(Long::class.java).single()

    private fun rewardCount(id: UUID): Long = jdbc.sql("select count(*) from sales_referral_rewards where application_id = :id")
        .param("id", id).query(Long::class.java).single()

    private fun keyCount(user: CurrentUser, key: String): Long =
        jdbc.sql("select count(*) from idempotency_keys where user_id = :user and key = :key")
            .param("user", user.id).param("key", key).query(Long::class.java).single()
}

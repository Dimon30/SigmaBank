package ru.smartcredit.api.application

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.reset
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.query.ApplicationQueryService
import ru.smartcredit.api.application.usecase.ApplicationService
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.product.ProductRepository
import java.math.BigDecimal
import java.util.UUID

/** Без внешней тестовой транзакции: проверяем настоящую транзакционную границу публичного сервиса. */
class ApplicationCommandTransactionTest : ApiTest() {
    @Autowired private lateinit var service: ApplicationService
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var assessments: CreditDecisionRepository
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var products: ProductRepository
    @Autowired private lateinit var jdbc: JdbcClient
    @MockitoSpyBean private lateinit var queries: ApplicationQueryService

    enum class Command(val initial: ApplicationStatus, val result: ApplicationStatus) {
        UPDATE(ApplicationStatus.DRAFT, ApplicationStatus.DRAFT),
        SUBMIT(ApplicationStatus.DRAFT, ApplicationStatus.SUBMITTED),
        ACCEPT(ApplicationStatus.APPROVED, ApplicationStatus.OFFER_ACCEPTED),
        DECLINE(ApplicationStatus.APPROVED, ApplicationStatus.DECLINED),
        ANSWER(ApplicationStatus.INFO_REQUESTED, ApplicationStatus.CHECKING),
        CANCEL(ApplicationStatus.DRAFT, ApplicationStatus.CANCELLED),
    }

    @ParameterizedTest
    @EnumSource(Command::class)
    fun `ошибка чтения результата откатывает команду и разрешает успешный повтор`(command: Command) {
        val app = preparedApplication(command)
        val user = CurrentUser(app.applicantId, Role.CLIENT, app.companyId, "Тестовый клиент")
        val key = UUID.randomUUID().toString()
        val history = events.listByApplication(app.id)
        val offer = assessments.latestOffer(app.id)
        val request = assessments.latestInfoRequest(app.id)
        val failure = IllegalStateException("Не удалось прочитать результат команды")

        doAnswer {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue()
            assertThat(applications.findById(app.id)!!.status).isEqualTo(command.result)
            if (command == Command.UPDATE) assertThat(applications.findById(app.id)!!.amount).isEqualByComparingTo("2000000")
            if (command == Command.ACCEPT) assertThat(assessments.latestOffer(app.id)!!.state).isEqualTo("ACCEPTED")
            if (command == Command.DECLINE) assertThat(assessments.latestOffer(app.id)!!.state).isEqualTo("DECLINED")
            if (command == Command.ANSWER) assertThat(assessments.latestInfoRequest(app.id)!!.state).isEqualTo("ANSWERED")
            throw failure
        }.`when`(queries).view(user, app.id)

        assertThatThrownBy { execute(command, user, app, key) }.isSameAs(failure)
        assertThat(applications.findById(app.id)).isEqualTo(app)
        assertThat(events.listByApplication(app.id)).isEqualTo(history)
        assertThat(assessments.latestOffer(app.id)).isEqualTo(offer)
        assertThat(assessments.latestInfoRequest(app.id)).isEqualTo(request)
        assertThat(taskCount(app.id)).isZero()
        assertThat(jdbc.sql("select count(*) from idempotency_keys where user_id = :user and key = :key")
            .param("user", user.id).param("key", key).query(Long::class.java).single()).isZero()

        reset(queries)
        val result = execute(command, user, app, key)
        assertThat(result.status).isEqualTo(command.result)
        assertThat(applications.findById(app.id)!!.status).isEqualTo(command.result)
        assertThat(taskCount(app.id)).isEqualTo(if (command in setOf(Command.SUBMIT, Command.ANSWER)) 1L else 0L)
        val after = events.listByApplication(app.id)
        assertThat(after).hasSize(history.size + if (command == Command.UPDATE) 0 else 1)
        if (command in setOf(Command.SUBMIT, Command.ACCEPT)) {
            assertThat(execute(command, user, app, key).status).isEqualTo(command.result)
            assertThat(events.listByApplication(app.id)).isEqualTo(after)
        }
    }

    private fun execute(command: Command, user: CurrentUser, app: Application, key: String) = when (command) {
        Command.UPDATE -> service.updateDraft(user, app.id, app.version, UpdateDraftRequest(amount = BigDecimal("2000000")))
        Command.SUBMIT -> service.submit(user, app.id, key)
        Command.ACCEPT -> service.acceptOffer(user, app.id, key)
        Command.DECLINE -> service.declineOffer(user, app.id)
        Command.ANSWER -> service.answerInfoRequest(user, app.id, "Сведения подтверждены")
        Command.CANCEL -> service.cancel(user, app.id)
    }

    private fun preparedApplication(command: Command): Application {
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer ${tokenFor("demo-coffee")}")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"EXPRESS","amount":1000000,"termMonths":24,"purpose":"WORKING_CAPITAL"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val id = UUID.fromString(mapper.readTree(body).get("id").asString())
        jdbc.sql("""update applications set status = :status, bki_consent_at = now(),
            form = '{"finance":{"annualRevenue":9600000,"netProfit":1450000,"monthlyLoanPayments":38000},
                "confirmations":{"dataAccurate":true}}'::jsonb where id = :id""")
            .param("status", command.initial.name).param("id", id).update()
        if (command in setOf(Command.ACCEPT, Command.DECLINE)) {
            val product = products.findByCode("EXPRESS")!!
            val terms = OfferTerms(product.code, BigDecimal("1000000"), 24, product.baseRate, BigDecimal("60000"))
            val decision = assessments.saveDecision(id,
                PolicyDecision(Outcome.APPROVED, emptyList(), "Одобрено", terms, null, null, emptyMap()),
                "SYSTEM", null, null)
            assessments.saveOffer(id, decision, product.id, terms)
        }
        if (command == Command.ANSWER) {
            assessments.saveInfoRequest(id, "EMPLOYEE", null, InfoRequestDraft("TEST", "Уточните сведения", emptyList()))
        }
        return applications.findById(id)!!
    }

    private fun taskCount(id: UUID): Long = jdbc.sql("select count(*) from process_tasks where application_id = :id")
        .param("id", id).query(Long::class.java).single()
}

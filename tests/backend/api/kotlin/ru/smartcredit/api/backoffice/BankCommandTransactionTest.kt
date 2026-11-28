package ru.smartcredit.api.backoffice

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
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.backoffice.query.BankDossierQueryService
import ru.smartcredit.api.backoffice.usecase.BankService
import java.util.UUID

/** Без внешней тестовой транзакции: проверяется реальная граница команды и чтения досье. */
class BankCommandTransactionTest : ApiTest() {
    @Autowired private lateinit var service: BankService
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var assessments: CreditDecisionRepository
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var jdbc: JdbcClient
    @MockitoSpyBean private lateinit var queries: BankDossierQueryService

    enum class Command(val result: ApplicationStatus) {
        ASSIGN(ApplicationStatus.MANUAL_REVIEW),
        DECIDE(ApplicationStatus.APPROVED),
        REQUEST_INFO(ApplicationStatus.INFO_REQUESTED),
    }

    @ParameterizedTest
    @EnumSource(Command::class)
    fun `ошибка чтения досье откатывает команду и допускает успешный повтор`(command: Command) {
        val app = applicationInReview(command)
        val employee = users.findByLogin("analyst")!!
        val user = CurrentUser(employee.id, employee.role, employee.companyId, employee.fullName)
        val key = UUID.randomUUID().toString()
        val history = events.listByApplication(app.id)
        val decisions = assessments.decisions(app.id)
        val offer = assessments.latestOffer(app.id)
        val request = assessments.latestInfoRequest(app.id)
        val failure = IllegalStateException("Не удалось собрать досье")

        doAnswer {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue()
            assertThat(applications.findById(app.id)!!.status).isEqualTo(command.result)
            assertThat(events.listByApplication(app.id)).hasSize(history.size + 1)
            when (command) {
                Command.ASSIGN -> assertThat(applications.findById(app.id)!!.assigneeId).isEqualTo(user.id)
                Command.DECIDE -> {
                    assertThat(assessments.decisions(app.id)).hasSize(decisions.size + 1)
                    assertThat(assessments.latestOffer(app.id)!!.state).isEqualTo("ACTIVE")
                }
                Command.REQUEST_INFO -> assertThat(assessments.latestInfoRequest(app.id)!!.state).isEqualTo("OPEN")
            }
            throw failure
        }.`when`(queries).dossier(user, app.id)

        assertThatThrownBy { execute(command, user, app.id, key) }.isSameAs(failure)
        assertThat(applications.findById(app.id)).isEqualTo(app)
        assertThat(events.listByApplication(app.id)).isEqualTo(history)
        assertThat(assessments.decisions(app.id)).isEqualTo(decisions)
        assertThat(assessments.latestOffer(app.id)).isEqualTo(offer)
        assertThat(assessments.latestInfoRequest(app.id)).isEqualTo(request)
        assertThat(jdbc.sql("select count(*) from idempotency_keys where user_id = :user and key = :key")
            .param("user", user.id).param("key", key).query(Long::class.java).single()).isZero()

        reset(queries)
        val result = execute(command, user, app.id, key)
        assertThat(result.application.status).isEqualTo(command.result)
        assertThat(applications.findById(app.id)!!.status).isEqualTo(command.result)
        val savedHistory = events.listByApplication(app.id)
        assertThat(savedHistory).hasSize(history.size + 1)
        if (command == Command.DECIDE) {
            assertThat(execute(command, user, app.id, key).application.status).isEqualTo(command.result)
            assertThat(events.listByApplication(app.id)).isEqualTo(savedHistory)
            assertThat(assessments.decisions(app.id)).hasSize(decisions.size + 1)
        }
    }

    private fun execute(command: Command, user: CurrentUser, id: UUID, key: String): Dossier = when (command) {
        Command.ASSIGN -> service.assign(user, id)
        Command.DECIDE -> service.decide(user, id,
            EmployeeDecisionRequest(Outcome.APPROVED, clientMessage = "Заявка одобрена после проверки специалистом"), key)
        Command.REQUEST_INFO -> service.requestInfo(user, id, EmployeeInfoRequest("Уточните годовую выручку", listOf("ОФР")))
    }

    private fun applicationInReview(command: Command): Application {
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer ${tokenFor("demo-metal")}")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"INVESTMENT","amount":20000000,"termMonths":60,"purpose":"EQUIPMENT"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val id = UUID.fromString(apiJson(body).get("id").asString())
        jdbc.sql("update applications set status = 'MANUAL_REVIEW', submitted_at = now() where id = :id").param("id", id).update()
        if (command != Command.ASSIGN) jdbc.sql("update applications set assignee_id = :user where id = :id")
            .param("user", users.findByLogin("analyst")!!.id).param("id", id).update()
        return applications.findById(id)!!
    }
}

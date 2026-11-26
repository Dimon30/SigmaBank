package ru.smartcredit.api.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.post
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.backoffice.usecase.BankDecisionService
import java.util.UUID

class BankAssignmentTest : ApiTest() {
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var users: UserRepository
    @Autowired private lateinit var decisions: BankDecisionService
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var transactionManager: PlatformTransactionManager

    @Test
    fun `назначение сохраняет специалиста и историю без смены статуса и версии заявки`() {
        val app = applicationInReview()
        val analyst = users.findByLogin("analyst")!!
        val token = tokenFor("analyst")

        mvc.post("/api/v1/bank/applications/${app.id}/assign") {
            header("Authorization", "Bearer $token")
        }.andExpect { status { isOk() } }

        val saved = applications.findById(app.id)!!
        assertThat(saved.assigneeId).isEqualTo(analyst.id)
        assertThat(saved.status).isEqualTo(ApplicationStatus.MANUAL_REVIEW)
        assertThat(saved.version).isEqualTo(app.version)
        val event = events.listByApplication(app.id).last()
        assertThat(event.type).isEqualTo(EventTypes.ASSIGNED)
        assertThat(event.actorId).isEqualTo(analyst.id)
        assertThat(mapper.readTree(event.payload).get("assignee").asString()).isEqualTo(analyst.fullName)
    }

    @Test
    fun `ошибка следующей операции откатывает назначение вместе с историей`() {
        val app = applicationInReview()
        val analyst = users.findByLogin("analyst")!!
        val user = CurrentUser(analyst.id, analyst.role, analyst.companyId, analyst.fullName)
        val before = events.listByApplication(app.id)

        assertThatThrownBy {
            TransactionTemplate(transactionManager).executeWithoutResult {
                decisions.assign(user, app.id)
                assertThat(applications.findById(app.id)!!.assigneeId).isEqualTo(analyst.id)
                assertThat(events.listByApplication(app.id)).hasSize(before.size + 1)
                throw IllegalStateException("следующая операция не удалась")
            }
        }.isInstanceOf(IllegalStateException::class.java).hasMessage("следующая операция не удалась")

        assertThat(applications.findById(app.id)).isEqualTo(app)
        assertThat(events.listByApplication(app.id)).isEqualTo(before)
    }

    private fun applicationInReview(): Application {
        val client = tokenFor("demo-metal")
        val response = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $client")
            contentType = MediaType.APPLICATION_JSON
            content = """{"productCode":"INVESTMENT","amount":20000000,"termMonths":60,"purpose":"EQUIPMENT"}"""
        }.andExpect { status { isCreated() } }.andReturn().response
        val id = UUID.fromString(mapper.readTree(response.contentAsString).get("id").asString())
        jdbc.sql("update applications set status = 'MANUAL_REVIEW' where id = :id").param("id", id).update()
        return applications.findById(id)!!
    }
}

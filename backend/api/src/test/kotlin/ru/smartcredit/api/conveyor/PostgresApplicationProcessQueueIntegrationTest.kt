package ru.smartcredit.api.conveyor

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
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationProcessQueue
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import java.util.UUID

/** Проверяет настоящий SQL адаптера и общую транзакцию задач, статуса и истории. */
class PostgresApplicationProcessQueueIntegrationTest : ApiTest() {
    @Autowired private lateinit var processQueue: ApplicationProcessQueue
    @Autowired private lateinit var props: ConveyorProperties
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var transitions: ApplicationTransitions
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var transactionManager: PlatformTransactionManager

    @Test
    fun `адаптер сохраняет нужные этапы с настроенной задержкой`() {
        val id = draftId()

        TransactionTemplate(transactionManager).executeWithoutResult {
            processQueue.enqueueCheck(id)
            processQueue.enqueueDisbursement(id)
            val rows = jdbc.sql("""
                select stage, state, extract(epoch from run_at - created_at)::float8 as delay
                from process_tasks where application_id = :id order by id
            """).param("id", id).query { rs, _ ->
                Triple(rs.getString("stage"), rs.getString("state"), rs.getDouble("delay"))
            }.list()

            assertThat(rows).containsExactly(
                Triple("CHECK", "PENDING", props.stageDelay.toMillis() / 1000.0),
                Triple("DISBURSE", "PENDING", props.stageDelay.toMillis() / 1000.0),
            )
        }

        assertThat(taskCount(id)).isEqualTo(2)
    }

    @Test
    fun `ошибка сценария откатывает задачи вместе со статусом и историей`() {
        val id = draftId()
        val app = applications.findById(id)!!
        val before = events.listByApplication(id)

        assertThatThrownBy {
            TransactionTemplate(transactionManager).executeWithoutResult {
                transitions.transition(app, ApplicationStatus.CANCELLED, ActorType.CLIENT, null, EventTypes.CANCELLED)
                processQueue.enqueueCheck(id)
                processQueue.enqueueDisbursement(id)
                assertThat(taskCount(id)).isEqualTo(2)
                assertThat(events.listByApplication(id)).hasSize(before.size + 1)
                throw IllegalStateException("следующая операция не удалась")
            }
        }.isInstanceOf(IllegalStateException::class.java).hasMessage("следующая операция не удалась")

        assertThat(taskCount(id)).isZero()
        assertThat(applications.findById(id)).isEqualTo(app)
        assertThat(events.listByApplication(id)).isEqualTo(before)
    }

    private fun taskCount(id: UUID): Long = jdbc.sql("select count(*) from process_tasks where application_id = :id")
        .param("id", id).query(Long::class.java).single()

    private fun draftId(): UUID {
        val token = tokenFor("demo-coffee")
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return UUID.fromString(mapper.readTree(body).get("id").asString())
    }
}

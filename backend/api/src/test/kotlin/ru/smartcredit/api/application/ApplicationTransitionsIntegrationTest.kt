package ru.smartcredit.api.application

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.web.servlet.post
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.ApiTest
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.observability.RuntimeMetrics
import java.util.UUID

/** Реальные изменения БД и afterCommit; отдельный registry изолирует счётчики от других API-тестов. */
class ApplicationTransitionsIntegrationTest : ApiTest() {
    @Autowired private lateinit var applications: ApplicationRepository
    @Autowired private lateinit var events: EventRepository
    @Autowired private lateinit var jdbc: JdbcClient
    @Autowired private lateinit var transactionManager: PlatformTransactionManager

    private val registry = SimpleMeterRegistry()
    private val metrics by lazy { RuntimeMetrics(registry, jdbc, "test") }
    private val transitions by lazy { ApplicationTransitions(applications, events, metrics) }
    private val tx by lazy { TransactionTemplate(transactionManager) }

    @AfterEach
    fun closeRegistry() = registry.close()

    @Test
    fun `статус и событие фиксируются вместе а метрики появляются после commit`() {
        val app = draft()
        val before = events.listByApplication(app.id).size
        val user = user(app)

        tx.executeWithoutResult {
            transitions.transition(app, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user, EventTypes.SUBMITTED,
                mapOf("source" to "test"))
            assertThat(applications.findById(app.id)!!.status).isEqualTo(ApplicationStatus.SUBMITTED)
            assertThat(events.listByApplication(app.id)).hasSize(before + 1)
            assertThat(count("conveyor.status.residence", "DRAFT")).isZero()
        }

        val saved = applications.findById(app.id)!!
        assertThat(saved.status).isEqualTo(ApplicationStatus.SUBMITTED)
        assertThat(saved.version).isEqualTo(app.version + 1)
        val event = events.listByApplication(app.id).last()
        assertThat(event.fromStatus).isEqualTo(ApplicationStatus.DRAFT)
        assertThat(event.toStatus).isEqualTo(ApplicationStatus.SUBMITTED)
        assertThat(event.actorId).isEqualTo(user.id)
        assertThat(event.actorName).isEqualTo(user.name)
        assertThat(mapper.readTree(event.payload).get("source").asString()).isEqualTo("test")
        assertThat(count("conveyor.status.residence", "DRAFT")).isEqualTo(1)
    }

    @Test
    fun `ошибка вызывающего сценария откатывает статус событие и публикацию метрик`() {
        val app = draft()
        val before = events.listByApplication(app.id)

        assertThatThrownBy {
            tx.executeWithoutResult {
                transitions.transition(app, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user(app), EventTypes.SUBMITTED)
                assertThat(applications.findById(app.id)!!.status).isEqualTo(ApplicationStatus.SUBMITTED)
                assertThat(events.listByApplication(app.id)).hasSize(before.size + 1)
                throw IllegalStateException("следующая операция сценария не удалась")
            }
        }.isInstanceOf(IllegalStateException::class.java)

        assertThat(applications.findById(app.id)).isEqualTo(app)
        assertThat(events.listByApplication(app.id)).isEqualTo(before)
        assertThat(count("conveyor.status.residence", "DRAFT")).isZero()
    }

    @Test
    fun `ошибка журнала откатывает уже изменённый статус в реальной БД`() {
        val app = draft()
        val before = events.listByApplication(app.id)
        val unavailableEvents = mockk<EventRepository>()
        every { unavailableEvents.append(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            assertThat(applications.findById(app.id)!!.status).isEqualTo(ApplicationStatus.SUBMITTED)
            throw IllegalStateException("журнал недоступен")
        }
        val withUnavailableEvents = ApplicationTransitions(applications, unavailableEvents, metrics)

        assertThatThrownBy {
            tx.executeWithoutResult {
                withUnavailableEvents.transition(app, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user(app), EventTypes.SUBMITTED)
            }
        }.isInstanceOf(IllegalStateException::class.java).hasMessage("журнал недоступен")

        assertThat(applications.findById(app.id)).isEqualTo(app)
        assertThat(events.listByApplication(app.id)).isEqualTo(before)
        assertThat(count("conveyor.status.residence", "DRAFT")).isZero()
    }

    @Test
    fun `устаревшая версия не меняет статус и не дописывает историю`() {
        val stale = draft()
        jdbc.sql("update applications set version = version + 1 where id = :id").param("id", stale.id).update()
        val current = applications.findById(stale.id)!!
        val before = events.listByApplication(stale.id)

        assertThatThrownBy {
            tx.executeWithoutResult {
                transitions.transition(stale, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user(stale), EventTypes.SUBMITTED)
            }
        }.isInstanceOf(ConflictException::class.java).hasMessage("Заявку уже изменили — обновите страницу")

        assertThat(applications.findById(stale.id)).isEqualTo(current)
        assertThat(events.listByApplication(stale.id)).isEqualTo(before)
        assertThat(count("conveyor.status.residence", "DRAFT")).isZero()
    }

    @Test
    fun `автоматическое решение публикует длительности только после фиксации`() {
        val app = draft()
        tx.executeWithoutResult {
            transitions.transition(app, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user(app), EventTypes.SUBMITTED)
        }
        // Снимок перед оценкой; задача не создаётся, проверяем жизненный цикл без фонового конвейера.
        jdbc.sql("update applications set status = 'SCORING' where id = :id").param("id", app.id).update()
        val scoring = applications.findById(app.id)!!

        tx.executeWithoutResult {
            transitions.transition(scoring, ApplicationStatus.APPROVED, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
            assertThat(count("conveyor.status.residence", "SCORING")).isZero()
            assertThat(count("conveyor.application.total", "APPROVED")).isZero()
            assertThat(count("conveyor.automatic.cycle", "APPROVED")).isZero()
        }

        assertThat(count("conveyor.status.residence", "SCORING")).isEqualTo(1)
        assertThat(count("conveyor.application.total", "APPROVED")).isEqualTo(1)
        assertThat(count("conveyor.automatic.cycle", "APPROVED")).isEqualTo(1)
    }

    private fun count(name: String, component: String): Long = registry.find(name).tag("component", component).timer()?.count() ?: 0

    private fun user(app: Application) = CurrentUser(app.applicantId, Role.CLIENT, app.companyId, "Тестовый клиент")

    private fun draft(): Application {
        val token = tokenFor("demo-coffee")
        val body = mvc.post("/api/v1/client/applications") {
            header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        val id = UUID.fromString(mapper.readTree(body).get("id").asString())
        return applications.findById(id)!!
    }
}

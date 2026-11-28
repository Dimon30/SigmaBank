package ru.smartcredit.api.application

import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.http.HttpStatus
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.observability.RuntimeMetrics
import java.math.BigDecimal
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

class ApplicationTransitionsTest {
    private val applications = mockk<ApplicationRepository>()
    private val events = mockk<EventRepository>()
    private val metrics = mockk<RuntimeMetrics>(relaxed = true)
    private val transitions = ApplicationTransitions(applications, events, metrics)
    private val committed = slot<() -> Unit>()
    private val created = OffsetDateTime.parse("2020-01-01T10:00:00Z")
    private val app = Application(
        id = UUID.randomUUID(), number = "TEST-1", companyId = UUID.randomUUID(), applicantId = UUID.randomUUID(),
        productId = UUID.randomUUID(), status = ApplicationStatus.DRAFT, amount = BigDecimal("1000000"),
        termMonths = 24, purpose = null, purposeDescription = null, form = "{}", bkiConsentAt = created,
        submittedAt = null, decidedAt = null, assigneeId = null, version = 7, createdAt = created, updatedAt = created,
    )
    private val user = CurrentUser(app.applicantId, Role.CLIENT, app.companyId, "Тестовый клиент")

    @BeforeEach
    fun prepare() {
        every { applications.updateStatus(any(), any(), any()) } returns true
        every { events.append(any(), any(), any(), any(), any(), any(), any(), any()) } returns 1L
        every { metrics.committed(capture(committed)) } returns Unit
    }

    @Test
    fun `недопустимый переход отклоняется до изменения состояния и истории`() {
        val error = assertThrows<ConflictException> {
            transitions.transition(app, ApplicationStatus.ISSUED, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
        }

        assertThat(error.status).isEqualTo(HttpStatus.CONFLICT)
        assertThat(error.code).isEqualTo("INVALID_TRANSITION")
        assertThat(error.details).isEqualTo(mapOf(
            "from" to ApplicationStatus.DRAFT, "to" to ApplicationStatus.ISSUED, "actor" to ActorType.SYSTEM,
        ))
        verify { applications wasNot Called }
        verify { events wasNot Called }
        verify { metrics wasNot Called }
    }

    @Test
    fun `конфликт версии не создаёт событие и не планирует метрики`() {
        every { applications.updateStatus(app.id, app.version, ApplicationStatus.SUBMITTED) } returns false

        val error = assertThrows<ConflictException> {
            transitions.transition(app, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user, EventTypes.SUBMITTED)
        }

        assertThat(error.status).isEqualTo(HttpStatus.CONFLICT)
        assertThat(error.code).isEqualTo("VERSION_CONFLICT")
        assertThat(error.message).isEqualTo("Заявку уже изменили — обновите страницу")
        verify(exactly = 1) { applications.updateStatus(app.id, 7, ApplicationStatus.SUBMITTED) }
        verify { events wasNot Called }
        verify { metrics wasNot Called }
    }

    @Test
    fun `событие сохраняет автора прежний статус и payload после успешного изменения версии`() {
        val payload = mapOf<String, Any?>("source" to "client", "optional" to null, "details" to listOf("a", "b"))

        transitions.transition(app, ApplicationStatus.SUBMITTED, ActorType.CLIENT, user, EventTypes.SUBMITTED, payload)

        verifyOrder {
            applications.updateStatus(app.id, 7, ApplicationStatus.SUBMITTED)
            events.append(
                app, EventTypes.SUBMITTED, ActorType.CLIENT, user.id, user.name,
                ApplicationStatus.DRAFT, ApplicationStatus.SUBMITTED, payload,
            )
            metrics.committed(any())
        }
        // Этот unit-тест проверяет регистрацию callback; настоящий afterCommit проверяет интеграционный тест.
        verify(exactly = 0) { metrics.duration(any(), any(), any()) }
        verify(exactly = 0) { metrics.automaticCycle(any(), any(), any()) }
        committed.captured.invoke()
        verify(exactly = 1) { metrics.duration("conveyor.status.residence", "DRAFT", any()) }
        verify(exactly = 0) { metrics.automaticCycle(any(), any(), any()) }
    }

    @ParameterizedTest
    @CsvSource(
        "SCORING, APPROVED, SYSTEM, true, true",
        "SCORING, COUNTER_OFFER, SYSTEM, true, true",
        "SCORING, REJECTED, SYSTEM, true, true",
        "SCORING, INFO_REQUESTED, SYSTEM, true, true",
        "SCORING, MANUAL_REVIEW, SYSTEM, true, true",
        "SCORING, APPROVED, SYSTEM, false, true",
        "APPROVED, OFFER_ACCEPTED, CLIENT, true, false",
        "MANUAL_REVIEW, APPROVED, EMPLOYEE, true, false",
        "SIGNED, ISSUED, SYSTEM, true, false",
    )
    fun `метрики автоматического результата зависят от роли исхода и наличия первой отправки`(
        from: ApplicationStatus, to: ApplicationStatus, actor: ActorType, submitted: Boolean, automatic: Boolean,
    ) {
        val submittedAt = if (submitted) created.plusMinutes(5) else null
        val current = app.copy(status = from, submittedAt = submittedAt, updatedAt = created.plusMinutes(10))

        transitions.transition(current, to, actor, null, EventTypes.STATUS_CHANGED)
        verify {
            events.append(current, EventTypes.STATUS_CHANGED, actor, null, null, from, to, emptyMap())
        }
        verify(exactly = 0) { metrics.duration(any(), any(), any()) }

        committed.captured.invoke()

        val residence = slot<Duration>()
        verify(exactly = 1) { metrics.duration("conveyor.status.residence", from.name, capture(residence)) }
        verify(exactly = if (automatic) 1 else 0) { metrics.automaticCycle(any(), any(), any()) }
        verify(exactly = if (automatic && submitted) 1 else 0) {
            metrics.duration("conveyor.application.total", any(), any())
        }
        if (automatic) {
            val at = slot<OffsetDateTime>()
            verify { metrics.automaticCycle(app.id, to.name, capture(at)) }
            assertThat(residence.captured).isEqualTo(Duration.between(current.updatedAt, at.captured))
            if (submitted) {
                verify { metrics.duration("conveyor.application.total", to.name, Duration.between(submittedAt, at.captured)) }
            }
        }
    }
}

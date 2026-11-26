package ru.smartcredit.api.conveyor

import io.mockk.Called
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationSubmissionValidator
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.common.FieldProblem
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

class CheckingStageTest {
    private val applications = mockk<ApplicationRepository>()
    private val submissionValidator = mockk<ApplicationSubmissionValidator>()
    private val transitions = mockk<ApplicationTransitions>()
    private val assessments = mockk<CreditDecisionRepository>()
    private val tasks = mockk<TaskRepository>()
    private val manager = mockk<PlatformTransactionManager>()
    private val props = ConveyorProperties(stageDelay = Duration.ofSeconds(2))
    private val stage = CheckingStage(applications, submissionValidator, CheckingProgress(transitions, IncompleteApplicationRequest(assessments), tasks, props), TransactionTemplate(manager))
    private val appId = UUID.randomUUID()
    private val task = ConveyorTask(1, appId, Stage.CHECK, 1)
    private val now = OffsetDateTime.parse("2026-11-25T10:00:00Z")
    private val checking = Application(
        id = appId, number = "TEST-1", companyId = UUID.randomUUID(), applicantId = UUID.randomUUID(), productId = null,
        status = ApplicationStatus.CHECKING, amount = null, termMonths = null, purpose = null, purposeDescription = null,
        form = "{}", bkiConsentAt = null, submittedAt = now, decidedAt = null, assigneeId = null,
        version = 1, createdAt = now, updatedAt = now,
    )

    @BeforeEach
    fun defaults() {
        every { manager.getTransaction(any()) } returns SimpleTransactionStatus()
        every { manager.commit(any()) } just Runs
        every { manager.rollback(any()) } just Runs
        every { transitions.transition(any(), any(), ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED, any()) } just Runs
        every { submissionValidator.validate(any()) } returns emptyList()
        every { tasks.enqueue(any(), any(), any()) } just Runs
    }

    @ParameterizedTest
    @EnumSource(value = ApplicationStatus::class, names = ["SUBMITTED", "CHECKING"], mode = EnumSource.Mode.EXCLUDE)
    fun `повтор задачи вне проверки не меняет заявку и не создаёт следующую задачу`(status: ApplicationStatus) {
        every { applications.findById(appId) } returns checking.copy(status = status)

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verify { submissionValidator wasNot Called }
        verify { transitions wasNot Called }
        verify { assessments wasNot Called }
        verify { tasks wasNot Called }
    }

    @Test
    fun `отправленная заявка перечитывается после перехода а следующая задача фиксируется в той же транзакции`() {
        val submitted = checking.copy(status = ApplicationStatus.SUBMITTED, version = 0)
        every { applications.findById(appId) } returnsMany listOf(submitted, checking)

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verifyOrder {
            manager.getTransaction(any())
            transitions.transition(submitted, ApplicationStatus.CHECKING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED, any())
            submissionValidator.validate(checking)
            transitions.transition(checking, ApplicationStatus.ENRICHMENT, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED, any())
            tasks.enqueue(appId, Stage.ENRICH, props.stageDelay)
            manager.commit(any())
        }
        verify(exactly = 2) { applications.findById(appId) }
        verify { assessments wasNot Called }
    }

    @Test
    fun `после перечитывания учитывается актуальный статус заявки`() {
        val submitted = checking.copy(status = ApplicationStatus.SUBMITTED, version = 0)
        every { applications.findById(appId) } returnsMany listOf(submitted, checking.copy(status = ApplicationStatus.CANCELLED))

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verify(exactly = 0) { submissionValidator.validate(any()) }
        verify { assessments wasNot Called }
        verify { tasks wasNot Called }
    }

    @Test
    fun `неполная заявка запрашивает уточнения вместо обогащения`() {
        every { applications.findById(appId) } returns checking
        every { submissionValidator.validate(checking) } returns listOf(
            FieldProblem("amount", "Укажите сумму кредита"),
            FieldProblem("bkiConsent", "Нужно согласие на запрос в бюро кредитных историй"),
        )
        val request = slot<InfoRequestDraft>()
        every { assessments.saveInfoRequest(appId, "SYSTEM", null, capture(request)) } returns 1L

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        assertThat(request.captured).isEqualTo(InfoRequestDraft(
            "DATA_INCOMPLETE", "Уточните, пожалуйста: укажите сумму кредита; нужно согласие на запрос в бюро кредитных историй.", emptyList(),
        ))
        verifyOrder {
            manager.getTransaction(any())
            assessments.saveInfoRequest(appId, "SYSTEM", null, any())
            transitions.transition(checking, ApplicationStatus.INFO_REQUESTED, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
                mapOf("message" to "Нужно уточнить данные заявки"))
            manager.commit(any())
        }
        verify { tasks wasNot Called }
    }

    @Test
    fun `ошибка постановки следующей задачи откатывает транзакцию и передаётся воркеру`() {
        every { applications.findById(appId) } returns checking
        every { tasks.enqueue(appId, Stage.ENRICH, props.stageDelay) } throws IllegalStateException("queue unavailable")

        assertThatThrownBy { stage.run(task) }.isInstanceOf(IllegalStateException::class.java).hasMessage("queue unavailable")

        verify(exactly = 1) { manager.rollback(any()) }
        verify(exactly = 0) { manager.commit(any()) }
    }

    @Test
    fun `отсутствующая заявка возвращает прежнюю ошибку без дальнейшей обработки`() {
        every { applications.findById(appId) } returns null

        assertThatThrownBy { stage.run(task) }.isInstanceOf(IllegalStateException::class.java).hasMessage("Заявка $appId не найдена")

        verify { submissionValidator wasNot Called }
        verify { transitions wasNot Called }
        verify { tasks wasNot Called }
        verify(exactly = 1) { manager.rollback(any()) }
    }
}

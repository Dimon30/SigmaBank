package ru.smartcredit.api.conveyor

import io.mockk.Called
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.contract.disbursement.LoanDisbursementService
import ru.smartcredit.api.integration.SourceUnavailableException
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

class DisbursementStageTest {
    private val applications = mockk<ApplicationRepository>()
    private val contracts = mockk<LoanDisbursementService>()
    private val props = ConveyorProperties(retryBackoff = Duration.ofSeconds(3))
    private val stage = DisbursementStage(applications, contracts, props)
    private val appId = UUID.randomUUID()
    private val task = ConveyorTask(1, appId, Stage.DISBURSE, 3)
    private val now = OffsetDateTime.parse("2026-11-25T10:00:00Z")
    private val signed = Application(
        id = appId, number = "TEST-1", companyId = UUID.randomUUID(), applicantId = UUID.randomUUID(), productId = null,
        status = ApplicationStatus.SIGNED, amount = null, termMonths = null, purpose = null, purposeDescription = null,
        form = "{}", bkiConsentAt = null, submittedAt = now, decidedAt = null, assigneeId = null,
        version = 1, createdAt = now, updatedAt = now,
    )

    @ParameterizedTest
    @EnumSource(value = ApplicationStatus::class, names = ["SIGNED"], mode = EnumSource.Mode.EXCLUDE)
    fun `выдача не вызывается если заявка ещё не подписана или уже завершена`(status: ApplicationStatus) {
        every { applications.findById(appId) } returns signed.copy(status = status)

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verify { contracts wasNot Called }
    }

    @Test
    fun `подписанная заявка передаётся на выдачу`() {
        every { applications.findById(appId) } returns signed
        every { contracts.disburse(signed) } just Runs

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verify(exactly = 1) { contracts.disburse(signed) }
    }

    @Test
    fun `недоступность АБС планирует повтор с задержкой по номеру попытки`() {
        every { applications.findById(appId) } returns signed
        every { contracts.disburse(signed) } throws SourceUnavailableException("ABS", "АБС временно недоступна")

        assertThat(stage.run(task)).isEqualTo(StageOutcome.RetryLater("АБС временно недоступна", Duration.ofSeconds(9)))
    }

    @Test
    fun `неожиданная ошибка выдачи передаётся воркеру а не маскируется как недоступность источника`() {
        every { applications.findById(appId) } returns signed
        every { contracts.disburse(signed) } throws IllegalStateException("contract missing")

        assertThatThrownBy { stage.run(task) }.isInstanceOf(IllegalStateException::class.java).hasMessage("contract missing")
    }

    @Test
    fun `отсутствующая заявка не вызывает выдачу`() {
        every { applications.findById(appId) } returns null

        assertThatThrownBy { stage.run(task) }.isInstanceOf(IllegalStateException::class.java).hasMessage("Заявка $appId не найдена")

        verify { contracts wasNot Called }
    }
}

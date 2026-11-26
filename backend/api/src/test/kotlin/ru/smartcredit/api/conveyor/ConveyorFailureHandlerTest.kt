package ru.smartcredit.api.conveyor

import io.mockk.Called
import io.mockk.every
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
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.common.ConflictException
import java.util.UUID

class ConveyorFailureHandlerTest {
    private val applications = mockk<ApplicationRepository>()
    private val transitions = mockk<ApplicationTransitions>(relaxed = true)
    private val assessments = mockk<CreditDecisionRepository>(relaxed = true)
    private val transactions = mockk<PlatformTransactionManager>(relaxed = true)
    private val handler = ConveyorFailureHandler(FailedConveyorAccess(applications), TechnicalDecisionWriter(assessments), TechnicalReviewTransition(transitions), TransactionTemplate(transactions))
    private val appId = UUID.randomUUID()
    private val app = mockk<Application> {
        every { id } returns appId
        every { status } returns ApplicationStatus.SCORING
    }
    private val task = ConveyorTask(1, appId, Stage.ASSESS, 5)
    private val savedDecision = slot<PolicyDecision>()

    @BeforeEach
    fun defaults() {
        every { transactions.getTransaction(any()) } answers { SimpleTransactionStatus() }
        every { applications.findById(appId) } returns app
        every { assessments.saveDecision(appId, capture(savedDecision), "SYSTEM", null, null) } returns 41L
    }

    @ParameterizedTest
    @EnumSource(value = ApplicationStatus::class, names = ["ENRICHMENT", "SCORING"])
    fun `технический сбой обработки передаёт заявку специалисту с понятным сообщением`(status: ApplicationStatus) {
        every { app.status } returns status

        handler.escalate(task, "Источник не ответил")

        val decision = savedDecision.captured
        assertThat(decision.outcome).isEqualTo(Outcome.MANUAL_REVIEW)
        assertThat(decision.reasons.single().code).isEqualTo("TECHNICAL")
        assertThat(decision.reasons.single().title).isEqualTo("Техническая ошибка конвейера: Источник не ответил")
        assertThat(decision.reasons.single().clientText).isEqualTo("Заявку рассмотрит специалист банка")
        assertThat(decision.clientMessage).isEqualTo("Заявку рассмотрит специалист банка — обычно это занимает до одного рабочего дня.")
        assertThat(decision.offer).isNull()
        assertThat(decision.infoRequest).isNull()
        verify(exactly = 1) { assessments.saveDecision(appId, decision, "SYSTEM", null, null) }
        verify(exactly = 1) { transactions.getTransaction(any()) }
        verifyOrder {
            transactions.getTransaction(any())
            assessments.saveDecision(appId, decision, "SYSTEM", null, null)
            transitions.transition(app, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM, null,
                EventTypes.STATUS_CHANGED, mapOf("decisionId" to 41L, "message" to decision.clientMessage))
            transactions.commit(any())
        }
        verify(exactly = 0) { assessments.saveOffer(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { assessments.saveInfoRequest(any(), any(), any(), any()) }
    }

    @ParameterizedTest
    @EnumSource(value = ApplicationStatus::class, names = ["ISSUED", "REJECTED", "CANCELLED", "MANUAL_REVIEW"])
    fun `сбой устаревшей задачи не меняет завершённую или уже переданную специалисту заявку`(status: ApplicationStatus) {
        every { app.status } returns status

        handler.escalate(task, "Поздний ответ источника")

        verify { listOf(assessments, transitions) wasNot Called }
    }

    @Test
    fun `конфликт статуса отменяет фиксацию технического решения`() {
        val conflict = ConflictException("VERSION_CONFLICT", "Заявку уже изменили")
        every { transitions.transition(app, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM, null,
            EventTypes.STATUS_CHANGED, any()) } throws conflict

        assertThatThrownBy { handler.escalate(task, "Источник не ответил") }.isSameAs(conflict)

        verify(exactly = 1) { assessments.saveDecision(appId, any(), "SYSTEM", null, null) }
        verify(exactly = 1) { transactions.rollback(any()) }
        verify(exactly = 0) { transactions.commit(any()) }
    }
}

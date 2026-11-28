package ru.smartcredit.api.conveyor

import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import io.mockk.verifyOrder
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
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
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.AssessmentInput
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.ScoringResultRepository
import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.assessment.Grade
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.assessment.OfferTerms
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.assessment.ScoreResult
import ru.smartcredit.api.assessment.Scorecard
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import java.math.BigDecimal
import java.util.UUID

class AssessmentStageTest {
    private val applications = mockk<ApplicationRepository>()
    private val transitions = mockk<ApplicationTransitions>(relaxed = true)
    private val events = mockk<EventRepository>(relaxed = true)
    private val assessments = mockk<CreditDecisionRepository>(relaxed = true)
    private val scoringResults = mockk<ScoringResultRepository>(relaxed = true)
    private val products = mockk<ProductRepository>()
    private val inputProvider = mockk<AssessmentInputProvider>()
    private val transactions = mockk<PlatformTransactionManager>(relaxed = true)
    private val stage = AssessmentStage(AssessmentProcessing(AssessmentAccess(applications, products, inputProvider),
        ScoringProcessing(ScoringCommit(scoringResults, events)),
        AssessmentDecisionProcessing(AssessmentDecisionWriter(assessments), AssessmentDecisionTransition(transitions))), TransactionTemplate(transactions))
    private val appId = UUID.randomUUID()
    private val productId = UUID.randomUUID()
    private val app = mockk<Application> {
        every { id } returns appId
        every { productId } returns this@AssessmentStageTest.productId
        every { status } returns ApplicationStatus.SCORING
    }
    private val input = mockk<AssessmentInput> {
        every { amount } returns BigDecimal("1500000")
        every { termMonths } returns 24
    }
    private val product = mockk<Product> {
        every { id } returns productId
        every { baseRate } returns BigDecimal("22.90")
    }
    private val score = ScoreResult("test-scorecard", 720, Grade.A, emptyList(), BigDecimal("0.10"))
    private val task = ConveyorTask(1, appId, Stage.ASSESS, 1)

    @BeforeEach
    fun defaults() {
        mockkObject(Scorecard, CreditPolicy)
        every { transactions.getTransaction(any()) } answers { SimpleTransactionStatus() }
        every { applications.findById(appId) } returns app
        every { inputProvider.build(app) } returns input
        every { products.findById(productId) } returns product
        every { Scorecard.score(input, any()) } returns score
        every { scoringResults.saveScoring(appId, score, input) } returns 11L
        every { assessments.saveDecision(appId, any(), "SYSTEM", null, 11L) } returns 21L
    }

    @AfterEach
    fun restorePolicyObjects() {
        unmockkObject(Scorecard, CreditPolicy)
    }

    @ParameterizedTest
    @EnumSource(Outcome::class)
    fun `решение сохраняет правильный результат и только относящиеся к нему данные`(outcome: Outcome) {
        val decision = decision(outcome)
        every { CreditPolicy.decide(input, product, score) } returns decision
        val target = ApplicationStatus.valueOf(outcome.name)

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verify(exactly = 1) { scoringResults.saveScoring(appId, score, input) }
        verify(exactly = 1) { assessments.saveDecision(appId, decision, "SYSTEM", null, 11L) }
        verify(exactly = 1) {
            events.append(app, EventTypes.SCORING_COMPLETED, ActorType.SYSTEM, null, null,
                payload = mapOf("score" to 720, "grade" to "A", "model" to "test-scorecard"))
        }
        verify(exactly = 1) {
            transitions.transition(app, target, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
                mapOf("decisionId" to 21L, "message" to decision.clientMessage,
                    "reasons" to decision.reasons.map { it.clientText }))
        }
        if (decision.offer != null) {
            verify(exactly = 1) { assessments.saveOffer(appId, 21L, productId, decision.offer) }
        } else {
            verify(exactly = 0) { assessments.saveOffer(any(), any(), any(), any(), any()) }
        }
        if (decision.infoRequest != null) {
            verify(exactly = 1) { assessments.saveInfoRequest(appId, "SYSTEM", null, decision.infoRequest) }
        } else {
            verify(exactly = 0) { assessments.saveInfoRequest(any(), any(), any(), any()) }
        }
        // Снимок оценки, решение и переход статуса должны принадлежать одной транзакции.
        verify(exactly = 1) { transactions.getTransaction(any()) }
        verifyOrder {
            transactions.getTransaction(any())
            scoringResults.saveScoring(appId, score, input)
            assessments.saveDecision(appId, decision, "SYSTEM", null, 11L)
            transitions.transition(app, target, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED, any())
            transactions.commit(any())
        }
        verify(exactly = 0) { transactions.rollback(any()) }
    }

    @ParameterizedTest
    @EnumSource(value = ApplicationStatus::class, names = ["APPROVED", "CANCELLED"])
    fun `повторная или устаревшая задача не пересчитывает уже изменённую заявку`(status: ApplicationStatus) {
        every { app.status } returns status

        assertThat(stage.run(task)).isEqualTo(StageOutcome.Done)

        verify { listOf(inputProvider, products, assessments, events, transitions) wasNot Called }
    }

    @Test
    fun `конфликт перехода статуса запрашивает откат вместо фиксации частичного решения`() {
        val decision = decision(Outcome.APPROVED)
        every { CreditPolicy.decide(input, product, score) } returns decision
        val conflict = ConflictException("VERSION_CONFLICT", "Заявку уже изменили")
        every { transitions.transition(app, ApplicationStatus.APPROVED, ActorType.SYSTEM, null,
            EventTypes.STATUS_CHANGED, any()) } throws conflict

        assertThatThrownBy { stage.run(task) }.isSameAs(conflict)

        verifyOrder {
            transactions.getTransaction(any())
            scoringResults.saveScoring(appId, score, input)
            assessments.saveDecision(appId, decision, "SYSTEM", null, 11L)
            transactions.rollback(any())
        }
        verify(exactly = 1) { transactions.rollback(any()) }
        verify(exactly = 0) { transactions.commit(any()) }
    }

    private fun decision(outcome: Outcome) = PolicyDecision(
        outcome = outcome,
        reasons = listOf(Reason("TEST_REASON", "Причина для банка", "Причина для клиента")),
        clientMessage = "Результат рассмотрения: $outcome",
        offer = if (outcome in setOf(Outcome.APPROVED, Outcome.COUNTER_OFFER)) {
            OfferTerms("EXPRESS", BigDecimal(if (outcome == Outcome.COUNTER_OFFER) "1000000" else "1500000"),
                24, BigDecimal("22.90"), BigDecimal("80000"))
        } else null,
        infoRequest = if (outcome == Outcome.INFO_REQUESTED) {
            InfoRequestDraft("DOCUMENTS_REQUIRED", "Пришлите отчётность", listOf("ОФР"))
        } else null,
        recommendation = null,
        metrics = emptyMap(),
    )
}

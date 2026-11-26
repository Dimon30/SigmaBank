package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.ScoringResultRepository
import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.Scorecard
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.ProductRepository

/** Скоринг и решение: снимок входных данных, результаты и статус сохраняются в одной транзакции. */
@Component
class AssessmentStage(
    private val applications: ApplicationRepository,
    private val transitions: ApplicationTransitions,
    private val events: EventRepository,
    private val assessments: CreditDecisionRepository,
    private val scoringResults: ScoringResultRepository,
    private val products: ProductRepository,
    private val inputProvider: AssessmentInputProvider,
    private val tx: TransactionTemplate,
) {
    fun run(task: ConveyorTask): StageOutcome = tx.execute<StageOutcome> {
        val app = applications.findById(task.applicationId)
            ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")
        if (app.status != ApplicationStatus.SCORING) return@execute StageOutcome.Done
        val input = inputProvider.build(app)
        val product = products.findById(app.productId!!)!!

        val score = Scorecard.score(input, LoanMath.annuityPayment(input.amount, product.baseRate, input.termMonths))
        val scoringId = scoringResults.saveScoring(app.id, score, input)
        events.append(app, EventTypes.SCORING_COMPLETED, ActorType.SYSTEM, null, null,
            payload = mapOf("score" to score.score, "grade" to score.grade.name, "model" to score.modelVersion))

        val decision = CreditPolicy.decide(input, product, score)
        val decisionId = assessments.saveDecision(app.id, decision, "SYSTEM", null, scoringId)
        when (decision.outcome) {
            Outcome.APPROVED, Outcome.COUNTER_OFFER -> assessments.saveOffer(app.id, decisionId, product.id, decision.offer!!)
            Outcome.INFO_REQUESTED -> assessments.saveInfoRequest(app.id, "SYSTEM", null, decision.infoRequest!!)
            else -> Unit
        }
        transitions.transition(app, statusOf(decision.outcome), ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to decisionId, "message" to decision.clientMessage, "reasons" to decision.reasons.map { it.clientText }))
        StageOutcome.Done
    }

    private fun statusOf(outcome: Outcome) = when (outcome) {
        Outcome.APPROVED -> ApplicationStatus.APPROVED
        Outcome.COUNTER_OFFER -> ApplicationStatus.COUNTER_OFFER
        Outcome.REJECTED -> ApplicationStatus.REJECTED
        Outcome.INFO_REQUESTED -> ApplicationStatus.INFO_REQUESTED
        Outcome.MANUAL_REVIEW -> ApplicationStatus.MANUAL_REVIEW
    }
}

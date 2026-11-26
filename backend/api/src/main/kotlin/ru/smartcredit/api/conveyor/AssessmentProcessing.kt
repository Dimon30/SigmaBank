package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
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

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.*
import ru.smartcredit.api.product.Product
internal data class AssessmentContext(val application: Application, val input: AssessmentInput, val product: Product)
internal data class ScoringRecord(val application: Application, val input: AssessmentInput, val score: ScoreResult)
internal data class CompletedScoring(val context: AssessmentContext, val score: ScoreResult, val scoringId: Long)
internal data class AssessedDecision(val context: AssessmentContext, val decision: PolicyDecision) {
    val application get() = context.application
    val applicationId get() = context.application.id
    val productId get() = context.product.id
}
@Component
internal class AssessmentAccess(private val applications: ApplicationRepository, private val products: ProductRepository,
    private val inputProvider: AssessmentInputProvider) {
    fun load(task: ConveyorTask): AssessmentContext? {
        val app = applications.findById(task.applicationId) ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")
        if (app.status != ApplicationStatus.SCORING) return null
        val input = inputProvider.build(app)
        val product = products.findById(app.productId!!)!!
        return AssessmentContext(app, input, product)
    }
}
@Component
internal class ScoringCommit(private val scoringResults: ScoringResultRepository, private val events: EventRepository) {
    fun save(record: ScoringRecord): Long {
        val app = record.application
        val score = record.score
        val id = scoringResults.saveScoring(app.id, score, record.input)
        events.append(app, EventTypes.SCORING_COMPLETED, ActorType.SYSTEM, null, null,
            payload = mapOf("score" to score.score, "grade" to score.grade.name, "model" to score.modelVersion))
        return id
    }
}
@Component
internal class ScoringProcessing(private val writer: ScoringCommit) {
    fun run(context: AssessmentContext): CompletedScoring {
        val input = context.input
        val score = Scorecard.score(input, LoanMath.annuityPayment(input.amount, context.product.baseRate, input.termMonths))
        val id = writer.save(ScoringRecord(context.application, input, score))
        return CompletedScoring(context, score, id)
    }
}
@Component
internal class AssessmentDecisionWriter(private val assessments: CreditDecisionRepository) {
    fun save(result: AssessedDecision, scoringId: Long): Long {
        val decision = result.decision
        val id = assessments.saveDecision(result.applicationId, decision, "SYSTEM", null, scoringId)
        when (decision.outcome) {
            Outcome.APPROVED, Outcome.COUNTER_OFFER -> assessments.saveOffer(result.applicationId, id, result.productId, decision.offer!!)
            Outcome.INFO_REQUESTED -> assessments.saveInfoRequest(result.applicationId, "SYSTEM", null, decision.infoRequest!!)
            else -> Unit
        }
        return id
    }
}
@Component
internal class AssessmentDecisionTransition(private val transitions: ApplicationTransitions) {
    fun apply(result: AssessedDecision, id: Long) {
        val decision = result.decision
        transitions.transition(result.application, statusOf(decision.outcome), ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to id, "message" to decision.clientMessage, "reasons" to decision.reasons.map { it.clientText }))
    }
    private fun statusOf(outcome: Outcome) = when (outcome) {
        Outcome.APPROVED -> ApplicationStatus.APPROVED
        Outcome.COUNTER_OFFER -> ApplicationStatus.COUNTER_OFFER
        Outcome.REJECTED -> ApplicationStatus.REJECTED
        Outcome.INFO_REQUESTED -> ApplicationStatus.INFO_REQUESTED
        Outcome.MANUAL_REVIEW -> ApplicationStatus.MANUAL_REVIEW
    }
}
@Component
internal class AssessmentDecisionProcessing(private val writer: AssessmentDecisionWriter, private val transition: AssessmentDecisionTransition) {
    fun run(scored: CompletedScoring) {
        val context = scored.context
        val decision = CreditPolicy.decide(context.input, context.product, scored.score)
        val result = AssessedDecision(context, decision)
        transition.apply(result, writer.save(result, scored.scoringId))
    }
}
@Component
internal class AssessmentProcessing(private val access: AssessmentAccess, private val scoring: ScoringProcessing,
    private val decisions: AssessmentDecisionProcessing) {
    fun run(task: ConveyorTask): StageOutcome {
        val context = access.load(task) ?: return StageOutcome.Done
        decisions.run(scoring.run(context))
        return StageOutcome.Done
    }
}

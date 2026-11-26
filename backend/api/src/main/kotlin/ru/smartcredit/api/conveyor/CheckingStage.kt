package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationSubmissionValidator
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.InfoRequestDraft

/** Проверка полноты заявки: запрос уточнений либо передача на обогащение в одной транзакции. */
@Component
class CheckingStage(
    private val applications: ApplicationRepository,
    private val submissionValidator: ApplicationSubmissionValidator,
    private val transitions: ApplicationTransitions,
    private val assessments: CreditDecisionRepository,
    private val tasks: TaskRepository,
    private val props: ConveyorProperties,
    private val tx: TransactionTemplate,
) {
    fun run(task: ConveyorTask): StageOutcome = tx.execute {
        var app = load(task)
        if (app.status == ApplicationStatus.SUBMITTED) {
            transitions.transition(app, ApplicationStatus.CHECKING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
            app = load(task)
        }
        if (app.status != ApplicationStatus.CHECKING) return@execute StageOutcome.Done

        val problems = submissionValidator.validate(app)
        if (problems.isNotEmpty()) {
            assessments.saveInfoRequest(app.id, "SYSTEM", null, InfoRequestDraft("DATA_INCOMPLETE",
                "Уточните, пожалуйста: ${problems.joinToString("; ") { it.message.replaceFirstChar(Char::lowercase) }}.", emptyList()))
            transitions.transition(app, ApplicationStatus.INFO_REQUESTED, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
                mapOf("message" to "Нужно уточнить данные заявки"))
            return@execute StageOutcome.Done
        }
        transitions.transition(app, ApplicationStatus.ENRICHMENT, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
        tasks.enqueue(app.id, Stage.ENRICH, props.stageDelay)
        StageOutcome.Done
    }

    private fun load(task: ConveyorTask) = applications.findById(task.applicationId)
        ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")
}

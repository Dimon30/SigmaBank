package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.assessment.InfoRequestDraft

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.common.FieldProblem
@Component
internal class IncompleteApplicationRequest(private val assessments: CreditDecisionRepository) {
    fun save(app: Application, problems: List<FieldProblem>) {
            assessments.saveInfoRequest(app.id, "SYSTEM", null, InfoRequestDraft("DATA_INCOMPLETE",
                "Уточните, пожалуйста: ${problems.joinToString("; ") { it.message.replaceFirstChar(Char::lowercase) }}.", emptyList()))
    }
}
@Component
internal class CheckingProgress(private val transitions: ApplicationTransitions, private val requests: IncompleteApplicationRequest,
    private val tasks: TaskRepository, private val props: ConveyorProperties) {
    fun start(app: Application) { transitions.transition(app, ApplicationStatus.CHECKING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED) }
    fun incomplete(app: Application, problems: List<FieldProblem>) {
        requests.save(app, problems)
            transitions.transition(app, ApplicationStatus.INFO_REQUESTED, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
                mapOf("message" to "Нужно уточнить данные заявки"))
    }
    fun advance(app: Application) {
        transitions.transition(app, ApplicationStatus.ENRICHMENT, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
        tasks.enqueue(app.id, Stage.ENRICH, props.stageDelay)
    }
}

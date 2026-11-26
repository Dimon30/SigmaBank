package ru.smartcredit.api.conveyor

import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.StoredSourceResult
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationTransitions
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes

/** Обогащение заявки: внешние источники вызываются вне транзакции, переход этапа фиксируется атомарно. */
@Component
class EnrichmentStage(
    private val applications: ApplicationRepository,
    private val transitions: ApplicationTransitions,
    private val events: EventRepository,
    private val tasks: TaskRepository,
    private val sources: EnrichmentSources,
    private val props: ConveyorProperties,
    private val tx: TransactionTemplate,
) {
    fun run(task: ConveyorTask): StageOutcome {
        val app = load(task)
        if (app.status != ApplicationStatus.ENRICHMENT) return StageOutcome.Done
        val stored = sources.collect(app)
        retryUnavailable(task, app, stored)?.let { return it }

        return inTx {
            val fresh = load(task)
            if (fresh.status != ApplicationStatus.ENRICHMENT) return@inTx StageOutcome.Done
            events.append(fresh, EventTypes.SOURCES_COLLECTED, ActorType.SYSTEM, null, null, payload = mapOf(
                "sources" to stored.map { mapOf("source" to it.source.name, "title" to it.source.title, "status" to it.status) },
            ))
            transitions.transition(fresh, ApplicationStatus.SCORING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
            tasks.enqueue(fresh.id, Stage.ASSESS, props.stageDelay)
            StageOutcome.Done
        }
    }

    /** Решение о повторе и запись его параметров должны оставаться согласованными. */
    private fun retryUnavailable(task: ConveyorTask, app: Application, stored: List<StoredSourceResult>): StageOutcome? {
        val unavailable = stored.filter { it.status == "UNAVAILABLE" }
        if (unavailable.isNotEmpty() && task.attempts < props.sourceAttempts) {
            val delay = props.retryBackoff.multipliedBy(task.attempts.toLong())
            inTx {
                events.append(app, EventTypes.SOURCE_RETRY, ActorType.SYSTEM, null, null, payload = mapOf(
                    "sources" to unavailable.map { it.source.title },
                    "attempt" to task.attempts, "maxAttempts" to props.sourceAttempts, "nextInSeconds" to delay.toSeconds(),
                ))
            }
            return StageOutcome.RetryLater("Недоступны: ${unavailable.joinToString { it.source.name }}", delay)
        }
        return null
    }

    private fun load(task: ConveyorTask) = applications.findById(task.applicationId)
        ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")

    private fun <T> inTx(block: () -> T): T = tx.execute { block() }
}

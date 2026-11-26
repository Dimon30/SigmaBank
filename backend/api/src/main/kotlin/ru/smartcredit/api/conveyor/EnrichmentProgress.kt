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

import java.time.Duration

@Component
internal class EnrichmentAccess(private val applications: ApplicationRepository) {
    fun load(task: ConveyorTask): Application? {
        val app = applications.findById(task.applicationId) ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")
        return app.takeIf { it.status == ApplicationStatus.ENRICHMENT }
    }
}
@Component
internal class EnrichmentEvents(private val events: EventRepository) {
    fun collected(app: Application, stored: List<StoredSourceResult>) {
        events.append(app, EventTypes.SOURCES_COLLECTED, ActorType.SYSTEM, null, null, payload = mapOf(
            "sources" to stored.map { mapOf("source" to it.source.name, "title" to it.source.title, "status" to it.status) },
        ))
    }
    fun retry(app: Application, task: ConveyorTask, unavailable: List<StoredSourceResult>, delay: Duration, maxAttempts: Int) {
                events.append(app, EventTypes.SOURCE_RETRY, ActorType.SYSTEM, null, null, payload = mapOf(
                    "sources" to unavailable.map { it.source.title },
                    "attempt" to task.attempts, "maxAttempts" to maxAttempts, "nextInSeconds" to delay.toSeconds(),
                ))
    }
}
@Component
internal class EnrichmentRetry(private val events: EnrichmentEvents, private val props: ConveyorProperties, private val tx: TransactionTemplate) {
    /** Решение о повторе и запись его параметров должны оставаться согласованными. */
    fun plan(task: ConveyorTask, app: Application, stored: List<StoredSourceResult>): StageOutcome? {
        val unavailable = stored.filter { it.status == "UNAVAILABLE" }
        if (unavailable.isNotEmpty() && task.attempts < props.sourceAttempts) {
            val delay = props.retryBackoff.multipliedBy(task.attempts.toLong())
            tx.executeWithoutResult {
                events.retry(app, task, unavailable, delay, props.sourceAttempts)
            }
            return StageOutcome.RetryLater("Недоступны: ${unavailable.joinToString { it.source.name }}", delay)
        }
        return null
    }

}
@Component
internal class EnrichmentCompletion(private val access: EnrichmentAccess, private val events: EnrichmentEvents,
    private val transition: EnrichmentScoringTransition, private val tasks: TaskRepository,
    private val props: ConveyorProperties, private val tx: TransactionTemplate) {
    fun complete(task: ConveyorTask, stored: List<StoredSourceResult>): StageOutcome = tx.execute {
        val fresh = access.load(task) ?: return@execute StageOutcome.Done
        events.collected(fresh, stored)
        transition.apply(fresh)
        tasks.enqueue(fresh.id, Stage.ASSESS, props.stageDelay)
        StageOutcome.Done
    }
}

@Component
internal class EnrichmentScoringTransition(private val transitions: ApplicationTransitions) {
    fun apply(app: Application) {
        transitions.transition(app, ApplicationStatus.SCORING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
    }
}

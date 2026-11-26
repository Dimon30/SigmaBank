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
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.SourceClients
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceResult
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.api.observability.RuntimeMetrics
import ru.smartcredit.fns.EntityKind
import java.time.OffsetDateTime
import java.time.LocalDate
import java.time.ZoneId

/** Обогащение заявки: внешние источники вызываются вне транзакции, переход этапа фиксируется атомарно. */
@Component
class EnrichmentStage(
    private val applications: ApplicationRepository,
    private val transitions: ApplicationTransitions,
    private val events: EventRepository,
    private val tasks: TaskRepository,
    private val companies: CompanyRepository,
    private val registry: RegistryClient,
    private val sources: SourceClients,
    private val assessments: AssessmentRepository,
    private val props: ConveyorProperties,
    private val tx: TransactionTemplate,
    private val metrics: RuntimeMetrics,
) {
    fun run(task: ConveyorTask): StageOutcome {
        val app = load(task)
        if (app.status != ApplicationStatus.ENRICHMENT) return StageOutcome.Done
        val company = companies.findById(app.companyId)!!
        val cached = assessments.sources(app.id).associateBy { it.source }
        val consent = consentDate(app.bkiConsentAt)

        fun fetch(source: SourceCode, call: () -> SourceResult<Any>) {
            if (cached[source]?.status in setOf("OK", "NOT_FOUND")) return
            val started = System.nanoTime()
            val result = call()
            val latency = (System.nanoTime() - started) / 1_000_000
            metrics.elapsed("integration.source", source.name, when (result) {
                is SourceResult.Ok -> "ok"
                is SourceResult.NotFound -> "not_found"
                is SourceResult.Unavailable -> "unavailable"
            }, started)
            when (result) {
                is SourceResult.Ok -> assessments.saveSource(app.id, source, "OK", result.data, latency, null)
                is SourceResult.NotFound -> assessments.saveSource(app.id, source, "NOT_FOUND", null, latency, result.message)
                is SourceResult.Unavailable -> assessments.saveSource(app.id, source, "UNAVAILABLE", null, latency, result.message)
            }
        }

        fetch(SourceCode.EGRUL) {
            try {
                val extract = registry.extract(company.inn)
                companies.applyRegistry(company.id, extract)
                SourceResult.Ok(mapOf("status" to extract.status, "okved" to extract.mainActivity?.code, "registeredAt" to extract.registeredAt))
            } catch (e: SourceUnavailableException) {
                SourceResult.Unavailable(e.message ?: "ЕГРЮЛ недоступен")
            } catch (e: SourceDataException) {
                SourceResult.Unavailable(e.message ?: "ЕГРЮЛ вернул данные не по формату")
            }
        }
        fetch(SourceCode.PB) { sources.taxpayer(company.inn) }
        if (company.kind == EntityKind.UL) {
            fetch(SourceCode.GIRBO) { sources.statements(company.inn) }
        } else if (cached[SourceCode.GIRBO] == null) {
            assessments.saveSource(app.id, SourceCode.GIRBO, "NOT_FOUND", null, 0, "ИП не сдают бухгалтерскую отчётность в ГИР БО")
        }
        fetch(SourceCode.BKI) { sources.creditReport(company.inn, consent) }
        fetch(SourceCode.ABS) { sources.turnover(company.inn) }

        val stored = assessments.sources(app.id)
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

    private fun consentDate(at: OffsetDateTime?): LocalDate =
        at?.atZoneSameInstant(ZoneId.systemDefault())?.toLocalDate() ?: LocalDate.now()

    private fun load(task: ConveyorTask) = applications.findById(task.applicationId)
        ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")

    private fun <T> inTx(block: () -> T): T = tx.execute { block() }
}

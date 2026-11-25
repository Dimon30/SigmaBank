package ru.smartcredit.api.conveyor

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationService
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.Transitions
import ru.smartcredit.api.assessment.AssessmentInput
import ru.smartcredit.api.assessment.AssessmentRepository
import ru.smartcredit.api.assessment.CreditPolicy
import ru.smartcredit.api.assessment.InfoRequestDraft
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.PolicyDecision
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.assessment.Scorecard
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.company.CompanyRepository
import ru.smartcredit.api.contract.ContractService
import ru.smartcredit.api.document.DocumentService
import ru.smartcredit.api.integration.BkiReportData
import ru.smartcredit.api.integration.RegistryClient
import ru.smartcredit.api.integration.SourceClients
import ru.smartcredit.api.integration.SourceCode
import ru.smartcredit.api.integration.SourceDataException
import ru.smartcredit.api.integration.SourceResult
import ru.smartcredit.api.integration.SourceUnavailableException
import ru.smartcredit.api.integration.StatementsData
import ru.smartcredit.api.integration.TaxpayerData
import ru.smartcredit.api.integration.TurnoverData
import ru.smartcredit.api.product.LoanMath
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.fns.EntityKind
import ru.smartcredit.fns.Okved
import java.math.BigDecimal
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import ru.smartcredit.api.observability.RuntimeMetrics

/**
 * Этапы кредитного конвейера. Каждый этап идемпотентен: если заявка уже не в ожидаемом статусе,
 * задача просто завершается. Смена статуса, событие и следующая задача — в одной транзакции.
 */
@Service
class ConveyorStages(
    private val applications: ApplicationRepository,
    private val applicationService: ApplicationService,
    private val events: EventRepository,
    private val tasks: TaskRepository,
    private val companies: CompanyRepository,
    private val registry: RegistryClient,
    private val sources: SourceClients,
    private val assessments: AssessmentRepository,
    private val products: ProductRepository,
    private val props: ConveyorProperties,
    private val tx: TransactionTemplate,
    private val json: Jsonb,
    private val contracts: ContractService,
    private val documents: DocumentService,
    private val metrics: RuntimeMetrics,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun run(task: ConveyorTask): StageOutcome = when (task.stage) {
        Stage.CHECK -> check(task)
        Stage.ENRICH -> enrich(task)
        Stage.ASSESS -> assess(task)
        Stage.DISBURSE -> disburse(task)
    }

    // ---------------------------------------------------------------- выдача кредита

    private fun disburse(task: ConveyorTask): StageOutcome {
        val app = load(task)
        if (app.status != ApplicationStatus.SIGNED) return StageOutcome.Done
        return try {
            contracts.disburse(app)
            StageOutcome.Done
        } catch (e: SourceUnavailableException) {
            StageOutcome.RetryLater(e.message ?: "АБС недоступна", props.retryBackoff.multipliedBy(task.attempts.toLong()))
        }
    }

    // ---------------------------------------------------------------- проверка полноты и корректности

    private fun check(task: ConveyorTask): StageOutcome = inTx {
        var app = load(task)
        if (app.status == ApplicationStatus.SUBMITTED) {
            applicationService.transition(app, ApplicationStatus.CHECKING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
            app = load(task)
        }
        if (app.status != ApplicationStatus.CHECKING) return@inTx StageOutcome.Done

        val problems = applicationService.validateForSubmit(app)
        if (problems.isNotEmpty()) {
            assessments.saveInfoRequest(app.id, "SYSTEM", null, InfoRequestDraft("DATA_INCOMPLETE",
                "Уточните, пожалуйста: ${problems.joinToString("; ") { it.message.replaceFirstChar(Char::lowercase) }}.", emptyList()))
            applicationService.transition(app, ApplicationStatus.INFO_REQUESTED, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
                mapOf("message" to "Нужно уточнить данные заявки"))
            return@inTx StageOutcome.Done
        }
        applicationService.transition(app, ApplicationStatus.ENRICHMENT, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
        tasks.enqueue(app.id, Stage.ENRICH, props.stageDelay)
        StageOutcome.Done
    }

    // ---------------------------------------------------------------- обогащение из источников

    private fun enrich(task: ConveyorTask): StageOutcome {
        val app = load(task)
        if (app.status != ApplicationStatus.ENRICHMENT) return StageOutcome.Done
        val company = companies.findById(app.companyId)!!
        val cached = assessments.sources(app.id).associateBy { it.source }
        val consent = app.bkiConsentAt?.atZoneSameInstant(ZoneId.systemDefault())?.toLocalDate() ?: LocalDate.now()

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

        return inTx {
            val fresh = load(task)
            if (fresh.status != ApplicationStatus.ENRICHMENT) return@inTx StageOutcome.Done
            events.append(fresh, EventTypes.SOURCES_COLLECTED, ActorType.SYSTEM, null, null, payload = mapOf(
                "sources" to stored.map { mapOf("source" to it.source.name, "title" to it.source.title, "status" to it.status) },
            ))
            applicationService.transition(fresh, ApplicationStatus.SCORING, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED)
            tasks.enqueue(fresh.id, Stage.ASSESS, props.stageDelay)
            StageOutcome.Done
        }
    }

    // ---------------------------------------------------------------- скоринг и решение

    private fun assess(task: ConveyorTask): StageOutcome = inTx {
        val app = load(task)
        if (app.status != ApplicationStatus.SCORING) return@inTx StageOutcome.Done
        val input = buildInput(app)
        val product = products.findById(app.productId!!)!!

        val score = Scorecard.score(input, LoanMath.annuityPayment(input.amount, product.baseRate, input.termMonths))
        val scoringId = assessments.saveScoring(app.id, score, input)
        events.append(app, EventTypes.SCORING_COMPLETED, ActorType.SYSTEM, null, null,
            payload = mapOf("score" to score.score, "grade" to score.grade.name, "model" to score.modelVersion))

        val decision = CreditPolicy.decide(input, product, score)
        val decisionId = assessments.saveDecision(app.id, decision, "SYSTEM", null, scoringId)
        when (decision.outcome) {
            Outcome.APPROVED, Outcome.COUNTER_OFFER -> assessments.saveOffer(app.id, decisionId, product.id, decision.offer!!)
            Outcome.INFO_REQUESTED -> assessments.saveInfoRequest(app.id, "SYSTEM", null, decision.infoRequest!!)
            else -> Unit
        }
        applicationService.transition(app, statusOf(decision.outcome), ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to decisionId, "message" to decision.clientMessage, "reasons" to decision.reasons.map { it.clientText }))
        StageOutcome.Done
    }

    /** Снимок всего, что известно к моменту оценки: заявка, компания, ответы источников. */
    fun buildInput(app: Application): AssessmentInput {
        val company = companies.findById(app.companyId)!!
        val product = products.findById(app.productId!!)!!
        val stored = assessments.sources(app.id).associateBy { it.source }
        fun <T> ok(source: SourceCode, type: Class<T>): T? =
            stored[source]?.takeIf { it.status == "OK" }?.payload?.let { json.read(it, type) }
        val form = json.tree(app.form)
        fun num(path: String): BigDecimal? = form.at(path).takeIf { it.isNumber }?.decimalValue()
        val bkiStatus = stored[SourceCode.BKI]?.status
        val evidence = documents.evidence(app)
        return AssessmentInput(
            productCode = product.code,
            amount = app.amount!!,
            termMonths = app.termMonths!!,
            declaredRevenue = num("/finance/annualRevenue") ?: BigDecimal.ZERO,
            declaredProfit = num("/finance/netProfit"),
            declaredMonthlyPayments = num("/finance/monthlyLoanPayments") ?: BigDecimal.ZERO,
            collateralValue = num("/collateral/value"),
            companyKind = company.kind,
            companyStatus = company.status,
            businessAgeMonths = company.registeredAt?.let { Period.between(it, LocalDate.now()).toTotalMonths().toInt() } ?: 0,
            okvedSection = company.okvedMain?.let(Okved::sectionOf),
            taxpayer = ok(SourceCode.PB, TaxpayerData::class.java),
            statements = ok(SourceCode.GIRBO, StatementsData::class.java),
            bki = ok(SourceCode.BKI, BkiReportData::class.java),
            bkiAvailable = bkiStatus == "OK" || bkiStatus == "NOT_FOUND",
            turnover = ok(SourceCode.ABS, TurnoverData::class.java),
            documentsProvided = assessments.documentsProvided(app.id),
            documentRevenue = evidence.revenue,
            documentInnMismatch = evidence.innMismatch,
        )
    }

    /** Если этап раз за разом падает по технической причине — заявку разбирает специалист, клиент не «висит». */
    fun escalate(task: ConveyorTask, reason: String) = inTx {
        val app = load(task)
        if (!Transitions.allowed(app.status, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM)) return@inTx
        val decision = PolicyDecision(Outcome.MANUAL_REVIEW,
            listOf(Reason("TECHNICAL", "Техническая ошибка конвейера: $reason", "Заявку рассмотрит специалист банка")),
            "Заявку рассмотрит специалист банка — обычно это занимает до одного рабочего дня.", null, null, null, emptyMap())
        val id = assessments.saveDecision(app.id, decision, "SYSTEM", null, null)
        applicationService.transition(app, ApplicationStatus.MANUAL_REVIEW, ActorType.SYSTEM, null, EventTypes.STATUS_CHANGED,
            mapOf("decisionId" to id, "message" to decision.clientMessage))
        log.warn("Заявка {} передана специалисту после сбоев этапа {}", app.id, task.stage)
    }

    private fun statusOf(outcome: Outcome) = when (outcome) {
        Outcome.APPROVED -> ApplicationStatus.APPROVED
        Outcome.COUNTER_OFFER -> ApplicationStatus.COUNTER_OFFER
        Outcome.REJECTED -> ApplicationStatus.REJECTED
        Outcome.INFO_REQUESTED -> ApplicationStatus.INFO_REQUESTED
        Outcome.MANUAL_REVIEW -> ApplicationStatus.MANUAL_REVIEW
    }

    private fun load(task: ConveyorTask) = applications.findById(task.applicationId)
        ?: throw IllegalStateException("Заявка ${task.applicationId} не найдена")

    private fun <T> inTx(block: () -> T): T = tx.execute { block() } as T
}

package ru.smartcredit.api.backoffice

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.smartcredit.api.integration.SourceCode
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime

data class DashboardNow(
    val inConveyor: Int,
    val waitingSpecialist: Int,
    /** Ждут специалиста дольше SLA (8 часов). */
    val overdue: Int,
    val waitingClient: Int,
)

data class FunnelStep(val title: String, val count: Int)

data class ProductStat(val name: String, val applications: Int, val approved: Int, val requestedAmount: BigDecimal, val averageRate: BigDecimal?)

data class SourceStat(
    val source: SourceCode,
    val title: String,
    val calls: Int,
    val answered: Int,
    val unavailable: Int,
    /** Доля заявок, по которым источник ответил (данные или «нет данных»). */
    val availability: BigDecimal?,
    val averageLatencyMs: Int?,
)

data class ReasonStat(val code: String, val title: String, val count: Int)

/** Воронка и SLA за период: когорта — заявки, отправленные в банк за последние [days] дней. */
data class Dashboard(
    val days: Int,
    val generatedAt: OffsetDateTime,
    val submitted: Int,
    val decided: Int,
    val autoDecided: Int,
    val approved: Int,
    val counterOffers: Int,
    val rejected: Int,
    /** Доля решений, принятых конвейером без участия специалиста. */
    val autoDecisionShare: BigDecimal?,
    /** Доля одобрений (включая предложения на других условиях) среди решений. */
    val approvalShare: BigDecimal?,
    val medianAutoDecisionSeconds: Int?,
    val medianManualDecisionMinutes: Int?,
    val issuedCount: Int,
    val issuedAmount: BigDecimal,
    val now: DashboardNow,
    val funnel: List<FunnelStep>,
    /** Когорта заявок, созданных за период: каждый шаг считает уникальные заявки той же когорты. */
    val productFunnel: List<FunnelStep>,
    val declineReasons: List<ReasonStat>,
    val products: List<ProductStat>,
    val sources: List<SourceStat>,
    val reasons: List<ReasonStat>,
)

@Service
class DashboardService internal constructor(
    private val cohorts: DashboardCohortQuery,
    private val queue: DashboardQueueQuery,
    private val journeys: DashboardJourneyQuery,
    private val breakdowns: DashboardBreakdownQuery,
) {
    fun dashboard(days: Int): Dashboard {
        val period = days.coerceIn(1, 365)
        val since = OffsetDateTime.now().minusDays(period.toLong())
        val cohort = cohorts.load(since)
        val decisions = cohort.decisions
        val journey = journeys.load(since)
        val breakdown = breakdowns.load(since)
        return Dashboard(
            days = period,
            generatedAt = OffsetDateTime.now(),
            submitted = cohort.submitted,
            decided = decisions.decided,
            autoDecided = decisions.auto,
            approved = decisions.approved,
            counterOffers = decisions.counter,
            rejected = decisions.rejected,
            autoDecisionShare = dashboardShare(decisions.auto, decisions.decided),
            approvalShare = dashboardShare(decisions.approved, decisions.decided),
            medianAutoDecisionSeconds = decisions.medianAuto,
            medianManualDecisionMinutes = decisions.medianManual,
            issuedCount = cohort.issuedCount,
            issuedAmount = cohort.issuedAmount,
            now = queue.current(),
            funnel = cohort.funnel,
            productFunnel = journey.funnel,
            declineReasons = journey.declineReasons,
            products = breakdown.products,
            sources = breakdown.sources,
            reasons = breakdown.reasons,
        )
    }
}

internal fun dashboardShare(part: Int, total: Int): BigDecimal? =
    if (total == 0) null else BigDecimal(part).divide(BigDecimal(total), 3, RoundingMode.HALF_UP)

@RestController
@RequestMapping("/api/v1/bank/dashboard")
@Tag(name = "bank", description = "Рабочее место сотрудника банка")
class DashboardController(private val service: DashboardService) {

    @GetMapping
    @Operation(summary = "Воронка, доля автоматических решений, время до решения, SLA, продукты, источники и причины — за период")
    fun dashboard(@RequestParam(defaultValue = "30") days: Int) = service.dashboard(days)
}

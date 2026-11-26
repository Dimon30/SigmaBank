package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.backoffice.Dashboard
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime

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

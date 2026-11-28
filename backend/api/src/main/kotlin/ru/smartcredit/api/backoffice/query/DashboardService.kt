package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.backoffice.Dashboard
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.NotFoundException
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
    fun dashboard(user: CurrentUser, days: Int): Dashboard {
        if (user.role != Role.HEAD) throw NotFoundException("Данные не найдены")
        val period = days.coerceIn(1, 365)
        val since = OffsetDateTime.now().minusDays(period.toLong())
        val cohort = cohorts.load(since, user.id)
        val decisions = cohort.decisions
        val journey = journeys.load(since, user.id)
        val breakdown = breakdowns.load(since, user.id)
        return Dashboard(
            days = period,
            generatedAt = OffsetDateTime.now(),
            submitted = cohort.submitted,
            decided = decisions.decided,
            autoDecided = decisions.auto,
            approved = decisions.approved,
            counterOffers = decisions.counter,
            rejected = decisions.rejected,
            autoDecisionShare = cohort.autoDecisionShare,
            approvalShare = cohort.approvalShare,
            medianAutoDecisionSeconds = decisions.medianAuto,
            medianManualDecisionMinutes = decisions.medianManual,
            issuedCount = cohort.issuedCount,
            issuedAmount = cohort.issuedAmount,
            now = queue.current(user.id),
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

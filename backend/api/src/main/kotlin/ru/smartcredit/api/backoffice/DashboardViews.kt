package ru.smartcredit.api.backoffice

import ru.smartcredit.api.integration.SourceCode
import java.math.BigDecimal
import java.time.OffsetDateTime

data class DashboardNow(
    val inConveyor: Int,
    val waitingSpecialist: Int,
    /** Ждут специалиста дольше SLA (8 часов). */
    val overdue: Int,
    val waitingClient: Int,
    val specialistSlaHours: Int = ReviewSla.HOURS,
)

data class FunnelStep(val title: String, val count: Int, val share: BigDecimal? = null)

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

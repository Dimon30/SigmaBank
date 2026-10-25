package ru.smartcredit.api.backoffice

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.jdbc.core.simple.JdbcClient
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
class DashboardService(private val jdbc: JdbcClient) {

    fun dashboard(days: Int): Dashboard {
        val period = days.coerceIn(1, 365)
        val since = OffsetDateTime.now().minusDays(period.toLong())

        // Первое итоговое решение по каждой заявке когорты
        val decisions = jdbc.sql(
            """
            with first_final as (
                select distinct on (d.application_id) d.application_id, d.outcome, d.decided_by, d.created_at
                from decisions d join applications a on a.id = d.application_id
                where a.submitted_at >= :since and d.outcome in ('APPROVED', 'COUNTER_OFFER', 'REJECTED')
                order by d.application_id, d.id
            )
            select
                count(*) as decided,
                count(*) filter (where f.decided_by = 'SYSTEM') as auto_decided,
                count(*) filter (where f.outcome in ('APPROVED', 'COUNTER_OFFER')) as approved,
                count(*) filter (where f.outcome = 'COUNTER_OFFER') as counter_offers,
                count(*) filter (where f.outcome = 'REJECTED') as rejected,
                percentile_cont(0.5) within group (order by extract(epoch from f.created_at - a.submitted_at))
                    filter (where f.decided_by = 'SYSTEM') as median_auto,
                percentile_cont(0.5) within group (order by extract(epoch from f.created_at - a.submitted_at))
                    filter (where f.decided_by = 'EMPLOYEE') as median_manual
            from first_final f join applications a on a.id = f.application_id
            """,
        ).param("since", since).query { rs, _ ->
            mapOf(
                "decided" to rs.getInt("decided"), "auto" to rs.getInt("auto_decided"), "approved" to rs.getInt("approved"),
                "counter" to rs.getInt("counter_offers"), "rejected" to rs.getInt("rejected"),
                "medianAuto" to rs.getObject("median_auto")?.let { (it as Number).toInt() },
                "medianManual" to rs.getObject("median_manual")?.let { (it as Number).toDouble().div(60).toInt() },
            )
        }.single()

        val submitted = count("select count(*) from applications where submitted_at >= :since", since)
        val issued = jdbc.sql(
            "select count(*) as n, coalesce(sum(o.amount), 0) as amount from contracts c join offers o on o.id = c.offer_id where c.disbursed_at >= :since",
        ).param("since", since).query { rs, _ -> rs.getInt("n") to rs.getBigDecimal("amount") }.single()

        val now = jdbc.sql(
            """
            select
                count(*) filter (where a.status in ('SUBMITTED', 'CHECKING', 'ENRICHMENT', 'SCORING')) as in_conveyor,
                count(*) filter (where a.status = 'MANUAL_REVIEW') as waiting_specialist,
                count(*) filter (where a.status = 'MANUAL_REVIEW' and coalesce(
                    (select max(e.created_at) from application_events e where e.application_id = a.id and e.to_status = 'MANUAL_REVIEW'),
                    a.updated_at) < now() - interval '8 hours') as overdue,
                count(*) filter (where a.status in ('INFO_REQUESTED', 'APPROVED', 'COUNTER_OFFER', 'OFFER_ACCEPTED')) as waiting_client
            from applications a
            """,
        ).query { rs, _ ->
            DashboardNow(rs.getInt("in_conveyor"), rs.getInt("waiting_specialist"), rs.getInt("overdue"), rs.getInt("waiting_client"))
        }.single()

        fun reached(status: String) = count(
            """
            select count(*) from applications a where a.submitted_at >= :since
              and exists (select 1 from application_events e where e.application_id = a.id and e.to_status = '$status')
            """, since,
        )
        val funnel = listOf(
            FunnelStep("Отправлены в банк", submitted),
            FunnelStep("Проверены и обогащены данными", reached("SCORING")),
            FunnelStep("Получили решение", decisions["decided"] as Int),
            FunnelStep("Одобрены, в том числе на других условиях", decisions["approved"] as Int),
            FunnelStep("Клиент принял предложение", reached("OFFER_ACCEPTED")),
            FunnelStep("Договор подписан", reached("SIGNED")),
            FunnelStep("Кредит выдан", reached("ISSUED")),
        )

        val productCounts = jdbc.sql(
            """select count(*) as drafts,
                count(*) filter (where exists (select 1 from product_events e where e.application_id = a.id
                    and e.event_type = 'FORM_STEP_VIEWED' and e.step = 'review')) as review,
                count(*) filter (where a.submitted_at is not null) as submitted,
                count(*) filter (where exists (select 1 from decisions d where d.application_id = a.id
                    and d.outcome in ('APPROVED', 'COUNTER_OFFER', 'REJECTED'))) as decided,
                count(*) filter (where exists (select 1 from offers o where o.application_id = a.id)) as offered,
                count(*) filter (where exists (select 1 from contracts c where c.application_id = a.id
                    and c.disbursed_at is not null)) as issued
               from applications a where a.created_at >= :since""",
        ).param("since", since).query { rs, _ ->
            listOf("drafts", "review", "submitted", "decided", "offered", "issued").map { rs.getInt(it) }
        }.single()
        val productFunnel = listOf(
            FunnelStep("Создали черновик", productCounts[0]),
            FunnelStep("Открыли проверку", productCounts[1]),
            FunnelStep("Отправили заявку", productCounts[2]),
            FunnelStep("Получили итоговое решение", productCounts[3]),
            FunnelStep("Получили предложение", productCounts[4]),
            FunnelStep("Кредит выдан", productCounts[5]),
        )
        val declineReasons = jdbc.sql(
            """select step, count(distinct application_id) as n from product_events
               where created_at >= :since and event_type = 'OFFER_DECLINE_REASON' group by step order by n desc""",
        ).param("since", since).query { rs, _ ->
            val code = rs.getString("step")
            ReasonStat(code, DECLINE_TITLES[code] ?: code, rs.getInt("n"))
        }.list()

        val products = jdbc.sql(
            """
            select p.name, count(*) as applications,
                   count(*) filter (where exists (select 1 from offers o where o.application_id = a.id)) as approved,
                   coalesce(sum(a.amount), 0) as requested,
                   (select avg(o.rate) from offers o join applications x on x.id = o.application_id
                     where x.product_id = p.id and x.submitted_at >= :since) as avg_rate
            from applications a join products p on p.id = a.product_id
            where a.submitted_at >= :since
            group by p.id, p.name, p.sort_order
            order by p.sort_order
            """,
        ).param("since", since).query { rs, _ ->
            ProductStat(rs.getString("name"), rs.getInt("applications"), rs.getInt("approved"), rs.getBigDecimal("requested"),
                rs.getBigDecimal("avg_rate")?.setScale(1, RoundingMode.HALF_UP))
        }.list()

        val sources = jdbc.sql(
            """
            select source, count(*) as calls,
                   count(*) filter (where status in ('OK', 'NOT_FOUND')) as answered,
                   count(*) filter (where status = 'UNAVAILABLE') as unavailable,
                   avg(latency_ms) filter (where status = 'OK') as latency
            from integration_results where created_at >= :since group by source
            """,
        ).param("since", since).query { rs, _ ->
            val source = SourceCode.valueOf(rs.getString("source"))
            val calls = rs.getInt("calls")
            val answered = rs.getInt("answered")
            SourceStat(source, source.title, calls, answered, rs.getInt("unavailable"),
                share(answered, calls), rs.getObject("latency")?.let { (it as Number).toInt() })
        }.list().sortedBy { it.source.ordinal }

        val reasons = jdbc.sql(
            """
            select r.value ->> 'code' as code, count(distinct d.application_id) as n
            from decisions d join applications a on a.id = d.application_id
            cross join lateral jsonb_array_elements(d.reasons) r
            where a.submitted_at >= :since and d.decided_by = 'SYSTEM'
            group by 1 order by n desc
            """,
        ).param("since", since).query { rs, _ -> rs.getString("code") to rs.getInt("n") }.list()
            .mapNotNull { (code, n) -> REASON_TITLES[code]?.let { ReasonStat(code, it, n) } }

        val decided = decisions["decided"] as Int
        return Dashboard(
            days = period,
            generatedAt = OffsetDateTime.now(),
            submitted = submitted,
            decided = decided,
            autoDecided = decisions["auto"] as Int,
            approved = decisions["approved"] as Int,
            counterOffers = decisions["counter"] as Int,
            rejected = decisions["rejected"] as Int,
            autoDecisionShare = share(decisions["auto"] as Int, decided),
            approvalShare = share(decisions["approved"] as Int, decided),
            medianAutoDecisionSeconds = decisions["medianAuto"] as Int?,
            medianManualDecisionMinutes = decisions["medianManual"] as Int?,
            issuedCount = issued.first,
            issuedAmount = issued.second,
            now = now,
            funnel = funnel,
            productFunnel = productFunnel,
            declineReasons = declineReasons,
            products = products,
            sources = sources,
            reasons = reasons,
        )
    }

    private fun count(sql: String, since: OffsetDateTime): Int =
        jdbc.sql(sql).param("since", since).query(Int::class.java).single()

    private fun share(part: Int, total: Int): BigDecimal? =
        if (total == 0) null else BigDecimal(part).divide(BigDecimal(total), 3, RoundingMode.HALF_UP)

    companion object {
        private val DECLINE_TITLES = mapOf(
            "amount" to "Не подошла сумма", "rate" to "Высокая ставка", "term" to "Не подошёл срок",
            "no_need" to "Деньги уже не нужны", "other" to "Другая причина",
        )
        /** Причины, по которым заявка не получила автоматического одобрения, — для разбора узких мест. */
        private val REASON_TITLES = mapOf(
            "ABOVE_AUTO_LIMIT" to "Сумма выше лимита автоматического решения",
            "SOURCE_UNAVAILABLE" to "Бюро кредитных историй не ответило",
            "DOCUMENTS_REQUIRED" to "Нужны документы для подтверждения выручки",
            "DEBT_LOAD" to "Нагрузка выше 25% выручки",
            "CURRENT_OVERDUE" to "Текущая просрочка",
            "OVERDUE_90" to "Просрочка 90+ дней за два года",
            "LOW_SCORE" to "Грейд E",
            "GRADE_D" to "Грейд D — нужна экспертиза",
            "FNS_FLAGS" to "Признаки риска по данным ФНС",
            "REVENUE_DISCREPANCY" to "Расхождение заявленной и подтверждённой выручки",
            "REVENUE_NOT_CONFIRMED" to "Выручка не подтверждена документами",
            "DOCUMENT_INN_MISMATCH" to "Документ выписан на другой ИНН",
            "COMPANY_NOT_ACTIVE" to "Компания не действует",
            "NO_CAPACITY" to "Текущие платежи уже выше порога нагрузки",
            "BELOW_MIN" to "Доступная сумма меньше минимальной",
            "TECHNICAL" to "Техническая ошибка конвейера",
        )
    }
}

@RestController
@RequestMapping("/api/v1/bank/dashboard")
@Tag(name = "bank", description = "Рабочее место сотрудника банка")
class DashboardController(private val service: DashboardService) {

    @GetMapping
    @Operation(summary = "Воронка, доля автоматических решений, время до решения, SLA, продукты, источники и причины — за период")
    fun dashboard(@RequestParam(defaultValue = "30") days: Int) = service.dashboard(days)
}

package ru.smartcredit.api.backoffice.query

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.backoffice.FunnelStep
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

internal data class DashboardDecisions(
    val decided: Int, val auto: Int, val approved: Int, val counter: Int, val rejected: Int,
    val medianAuto: Int?, val medianManual: Int?,
)

internal data class DashboardCohort(
    val submitted: Int, val decisions: DashboardDecisions, val issuedCount: Int,
    val issuedAmount: BigDecimal, val funnel: List<FunnelStep>,
    val autoDecisionShare: BigDecimal?, val approvalShare: BigDecimal?,
)

/** Когорта по дате отправки: первое решение и достигнутые этапы. Выдачи — по дате зачисления. */
@Service
internal class DashboardCohortQuery(private val jdbc: JdbcClient) {
    fun load(since: OffsetDateTime, headId: UUID): DashboardCohort {
        // Первое итоговое решение по каждой заявке когорты
        val decisions = jdbc.sql(
            """
            with first_final as (
                select distinct on (d.application_id) d.application_id, d.outcome, d.decided_by, d.created_at
                from decisions d join applications a on a.id = d.application_id
                where a.submitted_at >= :since and d.outcome in ('APPROVED', 'COUNTER_OFFER', 'REJECTED')
                  and exists(select 1 from head_company_portfolio hp where hp.company_id=a.company_id and hp.head_id=:head and hp.revoked_at is null)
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
        ).param("since", since).param("head", headId).query { rs, _ ->
            DashboardDecisions(
                rs.getInt("decided"), rs.getInt("auto_decided"), rs.getInt("approved"),
                rs.getInt("counter_offers"), rs.getInt("rejected"),
                rs.getObject("median_auto")?.let { (it as Number).toInt() },
                rs.getObject("median_manual")?.let { (it as Number).toDouble().div(60).toInt() },
            )
        }.single()

        val submitted = count("select count(*) from applications a where submitted_at >= :since and exists(select 1 from head_company_portfolio hp where hp.company_id=a.company_id and hp.head_id=:head and hp.revoked_at is null)", since, headId)
        val issued = jdbc.sql(
            """select count(*) as n, coalesce(sum(o.amount), 0) as amount from contracts c join offers o on o.id = c.offer_id
               join applications a on a.id=o.application_id where c.disbursed_at >= :since
               and exists(select 1 from head_company_portfolio hp where hp.company_id=a.company_id and hp.head_id=:head and hp.revoked_at is null)""",
        ).param("since", since).param("head", headId).query { rs, _ -> rs.getInt("n") to rs.getBigDecimal("amount") }.single()

        fun reached(status: String) = count(
            """
            select count(*) from applications a where a.submitted_at >= :since
              and exists(select 1 from head_company_portfolio hp where hp.company_id=a.company_id and hp.head_id=:head and hp.revoked_at is null)
              and exists (select 1 from application_events e where e.application_id = a.id and e.to_status = '$status')
            """, since, headId,
        )
        val funnel = listOf(
            FunnelStep("Отправлены в банк", submitted),
            FunnelStep("Проверены и обогащены данными", reached("SCORING")),
            FunnelStep("Получили решение", decisions.decided),
            FunnelStep("Одобрены, в том числе на других условиях", decisions.approved),
            FunnelStep("Клиент принял предложение", reached("OFFER_ACCEPTED")),
            FunnelStep("Договор подписан", reached("SIGNED")),
            FunnelStep("Кредит выдан", reached("ISSUED")),
        )

        return DashboardCohort(submitted, decisions, issued.first, issued.second, FunnelShares.apply(funnel), share(decisions.auto, decisions.decided), share(decisions.approved, decisions.decided))
    }

    private fun share(part: Int, total: Int): BigDecimal? =
        if (total == 0) null else BigDecimal(part).divide(BigDecimal(total), 3, java.math.RoundingMode.HALF_UP)

    private fun count(sql: String, since: OffsetDateTime, headId: UUID): Int =
        jdbc.sql(sql).param("since", since).param("head", headId).query(Int::class.java).single()

}

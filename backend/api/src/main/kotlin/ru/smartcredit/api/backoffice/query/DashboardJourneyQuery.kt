package ru.smartcredit.api.backoffice.query

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.backoffice.FunnelStep
import ru.smartcredit.api.backoffice.ReasonStat
import java.time.OffsetDateTime
import java.util.UUID

internal data class DashboardJourney(val funnel: List<FunnelStep>, val declineReasons: List<ReasonStat>)

/** Продуктовая воронка по дате создания и причины отказа от предложения. */
@Service
internal class DashboardJourneyQuery(private val jdbc: JdbcClient) {
    fun load(since: OffsetDateTime, headId: UUID): DashboardJourney {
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
               from applications a where a.created_at >= :since
                 and exists(select 1 from head_company_portfolio hp where hp.company_id=a.company_id and hp.head_id=:head and hp.revoked_at is null)""",
        ).param("since", since).param("head", headId).query { rs, _ ->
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
            """select pe.step, count(distinct pe.application_id) as n from product_events pe
               where pe.created_at >= :since and pe.event_type = 'OFFER_DECLINE_REASON'
                 and exists(select 1 from head_company_portfolio hp where hp.company_id=pe.company_id and hp.head_id=:head and hp.revoked_at is null)
               group by pe.step order by n desc""",
        ).param("since", since).param("head", headId).query { rs, _ ->
            val code = rs.getString("step")
            ReasonStat(code, DECLINE_TITLES[code] ?: code, rs.getInt("n"))
        }.list()

        return DashboardJourney(FunnelShares.apply(productFunnel), declineReasons)
    }

    companion object {
        private val DECLINE_TITLES = mapOf(
            "amount" to "Не подошла сумма", "rate" to "Высокая ставка", "term" to "Не подошёл срок",
            "no_need" to "Деньги уже не нужны", "other" to "Другая причина",
        )
    }
}

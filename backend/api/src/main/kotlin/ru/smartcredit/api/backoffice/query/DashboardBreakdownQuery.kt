package ru.smartcredit.api.backoffice.query

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.backoffice.ProductStat
import ru.smartcredit.api.backoffice.ReasonStat
import ru.smartcredit.api.backoffice.SourceStat
import ru.smartcredit.api.integration.SourceCode
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import java.util.UUID

internal data class DashboardBreakdown(
    val products: List<ProductStat>, val sources: List<SourceStat>, val reasons: List<ReasonStat>,
)

/** Срезы по продуктам, источникам и причинам системных решений за период. */
@Service
internal class DashboardBreakdownQuery(private val jdbc: JdbcClient) {
    fun load(since: OffsetDateTime, headId: UUID): DashboardBreakdown {
        val products = jdbc.sql(
            """
            select p.name, count(*) as applications,
                   count(*) filter (where exists (select 1 from offers o where o.application_id = a.id)) as approved,
                   coalesce(sum(a.amount), 0) as requested,
                   (select avg(o.rate) from offers o join applications x on x.id = o.application_id
                     where x.product_id = p.id and x.submitted_at >= :since
                       and exists(select 1 from head_company_portfolio hp where hp.company_id=x.company_id and hp.head_id=:head and hp.revoked_at is null)) as avg_rate
            from applications a join products p on p.id = a.product_id
            where a.submitted_at >= :since
              and exists(select 1 from head_company_portfolio hp where hp.company_id=a.company_id and hp.head_id=:head and hp.revoked_at is null)
            group by p.id, p.name, p.sort_order
            order by p.sort_order
            """,
        ).param("since", since).param("head", headId).query { rs, _ ->
            ProductStat(rs.getString("name"), rs.getInt("applications"), rs.getInt("approved"), rs.getBigDecimal("requested"),
                rs.getBigDecimal("avg_rate")?.setScale(1, RoundingMode.HALF_UP))
        }.list()

        val sources = jdbc.sql(
            """
            select source, count(*) as calls,
                   count(*) filter (where ir.status in ('OK', 'NOT_FOUND')) as answered,
                   count(*) filter (where ir.status = 'UNAVAILABLE') as unavailable,
                   avg(latency_ms) filter (where ir.status = 'OK') as latency
            from integration_results ir join applications a on a.id=ir.application_id
            where ir.created_at >= :since and exists(select 1 from head_company_portfolio hp where hp.company_id=a.company_id and hp.head_id=:head and hp.revoked_at is null)
            group by source
            """,
        ).param("since", since).param("head", headId).query { rs, _ ->
            val source = SourceCode.valueOf(rs.getString("source"))
            val calls = rs.getInt("calls")
            val answered = rs.getInt("answered")
            SourceStat(source, source.title, calls, answered, rs.getInt("unavailable"),
                dashboardShare(answered, calls), rs.getObject("latency")?.let { (it as Number).toInt() })
        }.list().sortedBy { it.source.ordinal }

        val reasons = jdbc.sql(
            """
            select r.value ->> 'code' as code, count(distinct d.application_id) as n
            from decisions d join applications a on a.id = d.application_id
            cross join lateral jsonb_array_elements(d.reasons) r
            where a.submitted_at >= :since and d.decided_by = 'SYSTEM'
              and exists(select 1 from head_company_portfolio hp where hp.company_id=a.company_id and hp.head_id=:head and hp.revoked_at is null)
            group by 1 order by n desc
            """,
        ).param("since", since).param("head", headId).query { rs, _ -> rs.getString("code") to rs.getInt("n") }.list()
            .mapNotNull { (code, n) -> REASON_TITLES[code]?.let { ReasonStat(code, it, n) } }

        return DashboardBreakdown(products, sources, reasons)
    }

    companion object {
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

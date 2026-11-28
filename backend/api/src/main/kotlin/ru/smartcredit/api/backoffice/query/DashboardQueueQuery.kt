package ru.smartcredit.api.backoffice.query

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.backoffice.DashboardNow
import ru.smartcredit.api.backoffice.ReviewSla

/** Очередь и SLA на текущий момент, независимо от периода когорты. */
@Service
internal class DashboardQueueQuery(private val jdbc: JdbcClient) {
    fun current(headId: java.util.UUID): DashboardNow {
        return jdbc.sql(
            """
            select
                count(*) filter (where a.status in ('SUBMITTED', 'CHECKING', 'ENRICHMENT', 'SCORING')) as in_conveyor,
                count(*) filter (where a.status = 'MANUAL_REVIEW') as waiting_specialist,
                count(*) filter (where a.status = 'MANUAL_REVIEW' and coalesce(
                    (select max(e.created_at) from application_events e where e.application_id = a.id and e.to_status = 'MANUAL_REVIEW'),
                    a.updated_at) < now() - interval '${ReviewSla.HOURS} hours') as overdue,
                count(*) filter (where a.status in ('INFO_REQUESTED', 'APPROVED', 'COUNTER_OFFER', 'OFFER_ACCEPTED')) as waiting_client
            from applications a
            where exists(select 1 from head_company_portfolio hp where hp.company_id=a.company_id and hp.head_id=:head and hp.revoked_at is null)
            """,
        ).param("head", headId).query { rs, _ ->
            DashboardNow(rs.getInt("in_conveyor"), rs.getInt("waiting_specialist"), rs.getInt("overdue"), rs.getInt("waiting_client"))
        }.single()
    }
}

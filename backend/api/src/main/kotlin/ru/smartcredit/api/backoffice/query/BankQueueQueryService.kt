package ru.smartcredit.api.backoffice.query

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.QueueGroup
import ru.smartcredit.api.backoffice.QueueItem
import ru.smartcredit.api.backoffice.QueueResponse
import ru.smartcredit.api.backoffice.ReviewSla
import java.time.Duration
import ru.smartcredit.api.common.Jsonb
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID

/** SQL-проекция очереди, фильтры и SLA; чтение досье выполняется отдельно. */
@Service
class BankQueueQueryService(private val jdbc: JdbcClient, private val json: Jsonb) {
    fun queue(group: QueueGroup?, mine: Boolean, query: String?, user: CurrentUser): QueueResponse {
        val rows = rows(OffsetDateTime.now())

        val filtered = rows.filter { (item, assigneeId) ->
            matches(item, assigneeId, group, mine, query, user)
        }.map { it.first }
            .sortedWith(compareByDescending<QueueItem> { it.status == ApplicationStatus.MANUAL_REVIEW }.thenByDescending { it.updatedAt })
        val counts = QueueGroup.entries.associateWith { g -> rows.count { it.first.group == g } }
        return QueueResponse(filtered, counts)
    }


    private fun rows(asOf: OffsetDateTime): List<Pair<QueueItem, UUID?>> {
        return jdbc.sql(
            """
            select a.id, a.number, a.status, a.amount, a.term_months, a.submitted_at, a.updated_at, a.assignee_id,
                   coalesce(c.brand, c.short_name, c.full_name, c.inn) as company_name, c.inn,
                   p.name as product_name, u.full_name as assignee_name,
                   s.score, s.grade, d.recommendation, d.reasons,
                   (select max(e.created_at) from application_events e where e.application_id = a.id and e.to_status = a.status) as status_since
            from applications a
            join companies c on c.id = a.company_id
            left join products p on p.id = a.product_id
            left join users u on u.id = a.assignee_id
            left join lateral (select score, grade from scoring_results where application_id = a.id order by id desc limit 1) s on true
            left join lateral (select recommendation, reasons from decisions where application_id = a.id order by id desc limit 1) d on true
            where a.status <> 'DRAFT' and a.submitted_at is not null
            order by a.updated_at desc
            limit 500
            """,
        ).query { rs, _ -> row(rs, asOf) }.list()
    }

    private fun row(rs: ResultSet, asOf: OffsetDateTime): Pair<QueueItem, UUID?> {
            val status = ApplicationStatus.valueOf(rs.getString("status"))
            val since = rs.getObject("status_since", OffsetDateTime::class.java) ?: rs.getObject("updated_at", OffsetDateTime::class.java)
            val due = when (status) {
                ApplicationStatus.MANUAL_REVIEW -> since.plusHours(ReviewSla.HOURS.toLong())
                in QueueGroup.PIPELINE.statuses -> since.plusMinutes(ReviewSla.PIPELINE_MINUTES.toLong())
                else -> null
            }
            val reasons = json.readList(rs.getString("reasons"), Reason::class.java)
            return QueueItem(
                id = rs.getObject("id", UUID::class.java),
                number = rs.getString("number"),
                companyName = rs.getString("company_name"),
                inn = rs.getString("inn"),
                productName = rs.getString("product_name"),
                amount = rs.getBigDecimal("amount"),
                termMonths = rs.getObject("term_months", Integer::class.java)?.toInt(),
                status = status,
                statusTitle = status.title,
                group = QueueGroup.entries.first { status in it.statuses },
                score = rs.getObject("score", Integer::class.java)?.toInt(),
                grade = rs.getString("grade"),
                recommendation = rs.getString("recommendation")?.let(Outcome::valueOf),
                flags = if (status == ApplicationStatus.MANUAL_REVIEW) reasons.mapNotNull { FLAG_TITLES[it.code] } else emptyList(),
                assignee = rs.getString("assignee_name"),
                submittedAt = rs.getObject("submitted_at", OffsetDateTime::class.java),
                updatedAt = rs.getObject("updated_at", OffsetDateTime::class.java),
                slaDueAt = due,
                slaOverdue = due != null && due.isBefore(asOf),
                slaRemainingMinutes = due?.let { Math.round(Duration.between(asOf, it).toMillis() / 60_000.0) },
            ) to rs.getObject("assignee_id", UUID::class.java)
    }

    private fun matches(item: QueueItem, assigneeId: UUID?, group: QueueGroup?, mine: Boolean, query: String?, user: CurrentUser): Boolean =
            (group == null || item.group == group) &&
                (!mine || assigneeId == user.id) &&
                (query.isNullOrBlank() || item.number.contains(query, true) || item.companyName.contains(query, true) || item.inn.contains(query))

    companion object {
        private val FLAG_TITLES = mapOf(
            "ABOVE_AUTO_LIMIT" to "Сумма выше авто-лимита",
            "SOURCE_UNAVAILABLE" to "БКИ недоступно",
            "GRADE_D" to "Грейд D",
            "FNS_FLAGS" to "Риски по данным ФНС",
            "REVENUE_DISCREPANCY" to "Расхождение выручки",
            "REVENUE_NOT_CONFIRMED" to "Выручка не подтверждена",
            "DOCUMENT_INN_MISMATCH" to "Документ на чужой ИНН",
            "TECHNICAL" to "Техническая ошибка",
        )
    }
}

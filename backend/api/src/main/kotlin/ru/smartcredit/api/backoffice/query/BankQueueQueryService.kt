package ru.smartcredit.api.backoffice.query

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.assessment.Outcome
import ru.smartcredit.api.assessment.Reason
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.backoffice.QueueGroup
import ru.smartcredit.api.backoffice.QueueItem
import ru.smartcredit.api.backoffice.QueueResponse
import ru.smartcredit.api.backoffice.ReviewSla
import java.time.Duration
import ru.smartcredit.api.common.BadRequestException
import ru.smartcredit.api.common.Jsonb
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID

/** SQL-проекция очереди, фильтры и SLA; чтение досье выполняется отдельно. */
@Service
class BankQueueQueryService(private val jdbc: JdbcClient, private val json: Jsonb) {
    fun queue(group: QueueGroup?, mine: Boolean, query: String?, user: CurrentUser, page: Int = 0, size: Int = 100): QueueResponse {
        if (page !in 0..100000 || size !in 1..500) {
            throw BadRequestException("INVALID_PAGE", "Некорректный номер страницы или размер выборки")
        }
        val accessFilter = when (user.role) {
            // Свободные заявки ручного рассмотрения доступны аналитикам для взятия в работу.
            Role.UNDERWRITER -> "and (a.assignee_id = :user or (a.assignee_id is null and a.status = 'MANUAL_REVIEW'))"
            Role.HEAD -> "and exists(select 1 from head_company_portfolio hp where hp.company_id = a.company_id and hp.head_id = :user and hp.revoked_at is null)"
            Role.CLIENT, Role.SALES_AGENT -> "and 1 = 0"
        }
        val countsByStatus = jdbc.sql("select a.status, count(*) as n from applications a where $BANK_VISIBLE $accessFilter group by a.status")
            .param("user", user.id).query { rs, _ -> ApplicationStatus.valueOf(rs.getString("status")) to rs.getInt("n") }.list().toMap()
        val counts = QueueGroup.entries.associateWith { g -> g.statuses.sumOf { countsByStatus[it] ?: 0 } }
        val groupFilter = if (group == null) "" else "and a.status in (:statuses)"
        val statement = jdbc.sql(
            """
            select a.id, a.number, a.status, a.amount, a.term_months, a.submitted_at, a.updated_at,
                   coalesce(c.brand, c.short_name, c.full_name, c.inn) as company_name, c.inn,
                   p.name as product_name, u.full_name as assignee_name, s.score, s.grade, d.recommendation, d.reasons,
                   (select max(e.created_at) from application_events e
                    where e.application_id = a.id and e.to_status = a.status) as status_since
            from applications a
            join companies c on c.id = a.company_id
            left join products p on p.id = a.product_id
            left join users u on u.id = a.assignee_id
            left join lateral (select score, grade from scoring_results where application_id = a.id order by id desc limit 1) s on true
            left join lateral (select recommendation, reasons from decisions where application_id = a.id order by id desc limit 1) d on true
            where $BANK_VISIBLE $accessFilter $groupFilter
              and (:mine = false or a.assignee_id = :user)
              and (:query = '' or strpos(lower(a.number), :query) > 0
                   or strpos(lower(coalesce(c.brand, c.short_name, c.full_name, c.inn)), :query) > 0 or strpos(c.inn, :query) > 0)
            order by (a.status = 'MANUAL_REVIEW') desc, a.updated_at desc, a.id desc
            limit :limit offset :offset
            """,
        ).param("mine", mine).param("user", user.id).param("query", query?.trim()?.lowercase().orEmpty())
            .param("limit", size + 1).param("offset", page.toLong() * size)
        if (group != null) statement.param("statuses", group.statuses.map { it.name })
        val asOf = OffsetDateTime.now()
        val items = statement.query { rs, _ -> row(rs, asOf) }.list()
        return QueueResponse(items.take(size), counts, page = page, pageSize = size, hasMore = items.size > size)
    }

    private fun row(rs: ResultSet, asOf: OffsetDateTime): QueueItem {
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
        )
    }

    companion object {
        private const val BANK_VISIBLE = "a.submitted_at is not null and a.status <> 'DRAFT'"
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

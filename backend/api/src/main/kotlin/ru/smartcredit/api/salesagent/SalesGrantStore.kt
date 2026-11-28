package ru.smartcredit.api.salesagent

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.DraftSubmissionReview
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.ConflictException
import ru.smartcredit.api.common.NotFoundException
import java.time.OffsetDateTime
import java.util.UUID

@Repository
class SalesGrantStore(private val jdbc: JdbcClient) : DraftSubmissionReview {
    internal fun active(id: UUID): ClientGrant? = jdbc.sql(
        """select u.login, u.full_name, g.phase, g.comment, g.expires_at
           from sales_agent_grants g join users u on u.id = g.agent_id
           where g.application_id = :id and g.expires_at > clock_timestamp()""",
    ).param("id", id).query { rs, _ ->
        ClientGrant(rs.getString("full_name"), rs.getString("login"), SalesPhase.valueOf(rs.getString("phase")),
            rs.getString("comment"), rs.getObject("expires_at", OffsetDateTime::class.java))
    }.optional().orElse(null)

    // Все изменения полномочий и передача выполняются под блокировкой строки заявки.
    internal fun grant(id: UUID, agent: UUID, owner: UUID) {
        remove(id)
        jdbc.sql("insert into sales_agent_grants(application_id, agent_id, granted_by) values (:id, :agent, :owner)")
            .param("id", id).param("agent", agent).param("owner", owner).update()
    }

    internal fun remove(id: UUID) {
        jdbc.sql("delete from sales_agent_grants where application_id = :id").param("id", id).update()
    }

    internal fun setPhase(id: UUID, phase: SalesPhase, comment: String?) {
        jdbc.sql("update sales_agent_grants set phase = :phase, comment = :comment where application_id = :id")
            .param("phase", phase.name).param("comment", comment).param("id", id).update()
    }

    internal fun bumpVersion(id: UUID) {
        jdbc.sql("update applications set version = version + 1, updated_at = now() where id = :id").param("id", id).update()
    }

    override fun check(user: CurrentUser, app: Application, expectedVersion: Long?) {
        val grant = active(app.id)
        if (grant != null) {
            if (app.applicantId != user.id) throw NotFoundException("Подтвердить заявку может её владелец")
            if (grant.phase == SalesPhase.EDITING) {
                throw ConflictException("SALES_AGENT_EDITING", "Дождитесь передачи черновика или отзовите доступ агента")
            }
        }
        if (grant != null || expectedVersion != null) checkVersion(app.version, expectedVersion)
    }
}

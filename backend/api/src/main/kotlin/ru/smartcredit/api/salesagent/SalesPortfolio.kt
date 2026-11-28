package ru.smartcredit.api.salesagent

import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.application.ClientStages
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.NotFoundException
import java.time.OffsetDateTime
import java.util.UUID

/** Проекция для кабинета агента продаж и подсказок по выбранной заявке. */
@Service
class SalesPortfolio(private val jdbc: JdbcClient) {
    fun portfolio(user: CurrentUser): List<SalesCard> {
        user.requireRole(Role.SALES_AGENT)
        return jdbc.sql("$SELECT order by a.updated_at desc, a.id").param("agent", user.id).query(mapper).list()
    }

    fun card(user: CurrentUser, id: UUID): SalesCard {
        user.requireRole(Role.SALES_AGENT)
        return jdbc.sql("$SELECT and a.id = :id").param("agent", user.id).param("id", id)
            .query(mapper).optional().orElseThrow { NotFoundException("Заявка недоступна") }
    }

    private val mapper = RowMapper { rs, _ ->
        val status = ApplicationStatus.valueOf(rs.getString("status"))
        val phase = SalesPhase.valueOf(rs.getString("phase"))
        val stage = ClientStages.of(status)
        val nextStep = when {
            status == ApplicationStatus.DRAFT && phase == SalesPhase.EDITING -> "Подготовьте условия и передайте черновик клиенту"
            status == ApplicationStatus.DRAFT -> "Клиент проверяет условия и отправляет заявку"
            stage.actionRequired -> "Следующее действие выполняет клиент. ${stage.nextStep.orEmpty()}"
            else -> stage.nextStep ?: stage.description
        }
        SalesCard(
            id = rs.getObject("id", UUID::class.java), number = rs.getString("number"),
            companyName = rs.getString("company_name"), status = status, statusTitle = stage.title,
            phase = phase, version = rs.getLong("version"), amount = rs.getBigDecimal("amount"),
            termMonths = rs.getObject("term_months", Int::class.javaObjectType),
            purposeDescription = rs.getString("purpose_description"), comment = rs.getString("comment"),
            expiresAt = rs.getObject("expires_at", OffsetDateTime::class.java), nextStep = nextStep,
        )
    }

    private companion object {
        const val SELECT = """
            select a.id, a.number, coalesce(c.brand, c.short_name, c.full_name, 'Компания') as company_name,
                   a.status, a.version, a.amount, a.term_months, a.purpose_description, g.phase, g.comment, g.expires_at
            from sales_agent_grants g join applications a on a.id = g.application_id
                 join companies c on c.id = a.company_id
            where g.agent_id = :agent and g.expires_at > clock_timestamp()
        """
    }
}

package ru.smartcredit.api.salesagent

import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.common.ApiException

@Component
internal class ReferralAccess(private val jdbc: JdbcClient) {
    fun agentProgram(user: CurrentUser): ReferralProgram {
        if (user.role != Role.SALES_AGENT) forbidden()
        val name = jdbc.sql("""select p.program from sales_agent_profiles p join users u on u.id = p.agent_id
            where p.agent_id = :id and u.role = 'SALES_AGENT'""").param("id", user.id)
            .query(String::class.java).optional().orElseThrow { denied() }
        return ReferralProgram.valueOf(name)
    }

    fun client(user: CurrentUser) {
        if (user.role != Role.CLIENT) forbidden()
        val current = jdbc.sql("""select exists(select 1 from users
            where id = :id and role = 'CLIENT' and company_id = :company)""")
            .param("id", user.id).param("company", user.requireCompany()).query(Boolean::class.java).single()
        if (!current) forbidden()
    }

    private fun denied() = ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Это действие недоступно для вашей учётной записи")
    private fun forbidden(): Nothing = throw denied()
}

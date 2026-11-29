package ru.smartcredit.api.demo

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.auth.User
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.salesagent.ReferralProgram
import java.util.UUID

@Component
class SalesDemo(private val users: UserRepository, private val jdbc: JdbcClient) {
    @Transactional
    fun seed(passwordHash: String) {
        agent("demo-agent", "Анна Орлова", ReferralProgram.EXTERNAL, 51, passwordHash)
        agent("demo-agent-internal", "Павел Соколов", ReferralProgram.INTERNAL, 52, passwordHash)
    }

    private fun agent(login: String, name: String, program: ReferralProgram, order: Int, passwordHash: String) {
        val position = if (program == ReferralProgram.INTERNAL) "Сотрудник банка" else "Внешний партнёр"
        val scenario = "Очные встречи, заказы и вознаграждения по подписанным договорам"
        users.insert(User(UUID.randomUUID(), login, passwordHash, Role.SALES_AGENT, name, position, null, scenario, order))
        val user = requireNotNull(users.findByLogin(login))
        check(user.role == Role.SALES_AGENT && user.demoOrder != null) { "Демо-логин $login занят другой учётной записью" }
        // Обновляем описание у демо-персоны из ранних версий.
        jdbc.sql("""update users set position = :position, demo_scenario = :scenario, demo_order = :order
            where id = :id and (position, demo_scenario, demo_order) is distinct from (:position, :scenario, :order)""")
            .param("position", position).param("scenario", scenario).param("order", order).param("id", user.id).update()
        jdbc.sql("insert into sales_agent_profiles(agent_id, program) values (:agent, :program) on conflict (agent_id) do nothing")
            .param("agent", user.id).param("program", program.name).update()
    }
}

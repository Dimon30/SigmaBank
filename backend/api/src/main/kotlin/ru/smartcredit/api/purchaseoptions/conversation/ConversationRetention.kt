package ru.smartcredit.api.purchaseoptions.conversation

import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.runtime.RuntimeRole
import java.util.UUID

@Component
internal class ConversationRetention(
    private val jdbc: JdbcClient, private val runtime: RuntimeRole,
    @Value("\${app.purchase-options.chat-retention-days:\${PURCHASE_CHAT_RETENTION_DAYS:90}}") private val days: Int,
) {
    init { require(days > 0) { "Chat retention must be at least one day" } }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 10_000)
    @Transactional
    fun expire() {
        if (!runtime.runs("assistant")) return
        val ids = jdbc.sql("""select a.id from applications a join (
            select application_id from purchase_option_turns group by application_id
            having max(created_at) < now() - make_interval(days => :days)
        ) dormant on a.id=dormant.application_id order by a.id limit 200 for update of a skip locked""")
            .param("days", days).query(UUID::class.java).list().filterNotNull()
        if (ids.isEmpty()) return
        jdbc.sql("""delete from purchase_option_turns t where t.application_id in (:ids)
            and not exists (select 1 from purchase_option_turns recent where recent.application_id=t.application_id
                and recent.created_at >= now() - make_interval(days => :days))""")
            .param("ids", ids).param("days", days).update()
    }
}

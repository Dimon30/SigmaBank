package ru.smartcredit.api.salesagent

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser
import java.util.UUID

internal data class StoreReferral(val id: UUID, val token: String)

@Component
internal class ReferralIssuer(private val jdbc: JdbcClient, private val access: ReferralAccess, private val tariff: ReferralTariff) {
    fun issueForStore(agent: CurrentUser, requestId: UUID): StoreReferral {
        val program = access.agentProgram(agent)
        val id = UUID.randomUUID()
        val seed = ReferralTokens.newSeed()
        val keyHash = ReferralTokens.hash("order/SHOP/$requestId")
        val token = ReferralTokens.issue(seed, id)
        jdbc.sql("""insert into sales_referrals(id, agent_id, request_hash, token_seed, token_hash, program, reward_rate_percent, reward_cap_rub)
                values (:id, :agent, :request, :seed, :token, :program, :rate, :cap)
                on conflict(agent_id, request_hash) do nothing""")
            .param("id", id).param("agent", agent.id).param("request", keyHash)
            .param("seed", seed).param("token", ReferralTokens.hash(token)).param("program", program.name)
            .param("rate", tariff.ratePercent).param("cap", tariff.capRub).update()
        return jdbc.sql("""select id, token_seed from sales_referrals
            where agent_id = :agent and request_hash = :request""").param("agent", agent.id).param("request", keyHash)
            .query { rs, _ ->
                val referralId = rs.getObject("id", UUID::class.java)
                StoreReferral(referralId, ReferralTokens.issue(rs.getBytes("token_seed"), referralId))
            }.single()
    }
}

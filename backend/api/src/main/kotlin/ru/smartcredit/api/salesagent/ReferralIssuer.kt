package ru.smartcredit.api.salesagent

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.CurrentUser
import java.time.OffsetDateTime
import java.util.UUID

@Component
internal class ReferralIssuer(private val jdbc: JdbcClient, private val access: ReferralAccess, private val tariff: ReferralTariff) {
    /** Existing unscoped invitations keep their original request hash and token derivation. */
    fun issue(agent: CurrentUser, requestId: UUID, scope: String? = null): CreatedReferral {
        val program = access.agentProgram(agent)
        val id = UUID.randomUUID()
        val seed = ReferralTokens.newSeed()
        val keyHash = ReferralTokens.hash(if (scope == null) requestId.toString() else "$scope/$requestId")
        val token = ReferralTokens.issue(seed, if (scope == null) requestId else id)
        jdbc.sql("""insert into sales_referrals(id, agent_id, request_hash, token_seed, token_hash, program, reward_rate_percent, reward_cap_rub)
                values (:id, :agent, :request, :seed, :token, :program, :rate, :cap)
                on conflict(agent_id, request_hash) do nothing""")
            .param("id", id).param("agent", agent.id).param("request", keyHash)
            .param("seed", seed).param("token", ReferralTokens.hash(token)).param("program", program.name)
            .param("rate", tariff.ratePercent).param("cap", tariff.capRub).update()
        return jdbc.sql("""select id, token_seed, expires_at, reward_rub, reward_rate_percent, reward_cap_rub from sales_referrals
            where agent_id = :agent and request_hash = :request""").param("agent", agent.id).param("request", keyHash)
            .query { rs, _ ->
                val referralId = rs.getObject("id", UUID::class.java)
                CreatedReferral(referralId, ReferralTokens.issue(rs.getBytes("token_seed"), if (scope == null) requestId else referralId),
                    rs.getObject("expires_at", OffsetDateTime::class.java), rs.getBigDecimal("reward_rub"),
                    rs.getBigDecimal("reward_rate_percent"), rs.getBigDecimal("reward_cap_rub"))
            }.single()
    }
}

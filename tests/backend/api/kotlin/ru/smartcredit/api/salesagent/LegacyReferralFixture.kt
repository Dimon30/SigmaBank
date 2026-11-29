package ru.smartcredit.api.salesagent

import org.springframework.jdbc.core.simple.JdbcClient
import ru.smartcredit.api.auth.CurrentUser
import java.math.BigDecimal
import java.util.UUID

internal data class LegacyReferral(val id: UUID, val token: String)

/** Rows as stored by the retired agent invitation and agent order endpoints. */
internal fun legacyReferral(
    jdbc: JdbcClient,
    agent: CurrentUser,
    key: UUID = UUID.randomUUID(),
    agentOrder: Boolean = false,
    rate: BigDecimal = BigDecimal("0.5"),
    cap: BigDecimal = BigDecimal("100000"),
): LegacyReferral {
    val id = UUID.randomUUID()
    val seed = ReferralTokens.newSeed()
    val token = ReferralTokens.issue(seed, if (agentOrder) id else key)
    val request = if (agentOrder) "order/AGENT/$key" else key.toString()
    val count = jdbc.sql("""insert into sales_referrals
        (id, agent_id, request_hash, token_seed, token_hash, program, reward_rate_percent, reward_cap_rub)
        select :id, agent_id, :request, :seed, :token, program, :rate, :cap
        from sales_agent_profiles where agent_id = :agent""")
        .param("id", id).param("agent", agent.id).param("request", ReferralTokens.hash(request))
        .param("seed", seed).param("token", ReferralTokens.hash(token)).param("rate", rate).param("cap", cap).update()
    check(count == 1)
    return LegacyReferral(id, token)
}

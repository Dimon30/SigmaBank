package ru.smartcredit.api.salesagent

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.auth.CurrentUser
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

internal data class DirectReferralTerms(val program: ReferralProgram, val rate: BigDecimal, val cap: BigDecimal)

@Component
internal class DirectReferralAttribution(
    private val jdbc: JdbcClient,
    private val access: ReferralAccess,
    private val tariff: ReferralTariff,
    private val events: EventRepository,
) {
    fun requireAgent(agent: CurrentUser) = access.agentProgram(agent)

    fun terms(agent: CurrentUser) = DirectReferralTerms(requireAgent(agent), tariff.ratePercent, tariff.capRub)

    fun record(id: UUID, agentId: UUID, agentName: String, createdAt: OffsetDateTime, terms: DirectReferralTerms,
               client: CurrentUser, app: Application) {
        jdbc.sql("""insert into sales_referrals (id, agent_id, request_hash, created_at, accepted_at,
                accepted_by, application_id, program, reward_rate_percent, reward_cap_rub)
            values (:id, :agent, :request, :created, now(), :client, :app, :program, :rate, :cap)""")
            .param("id", id).param("agent", agentId).param("request", ReferralTokens.hash("in-person/$id"))
            .param("created", createdAt).param("client", client.id).param("app", app.id)
            .param("program", terms.program.name).param("rate", terms.rate).param("cap", terms.cap).update()
        events.append(app, EventTypes.IN_PERSON_DRAFT_ACCEPTED, ActorType.CLIENT, client.id, client.name,
            payload = mapOf("message" to agentName))
    }
}

package ru.smartcredit.api.salesagent

import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.application.ActorType
import ru.smartcredit.api.application.EventRepository
import ru.smartcredit.api.application.EventTypes
import ru.smartcredit.api.application.ClientDraftCreation
import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.NotFoundException
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@Service
class Referrals internal constructor(
    private val jdbc: JdbcClient,
    private val access: ReferralAccess,
    private val drafts: ClientDraftCreation,
    private val events: EventRepository,
    @Value("\${app.sales.reward-rub:5000}") private val rewardRub: BigDecimal,
) {
    init {
        require(rewardRub.signum() >= 0 && rewardRub.stripTrailingZeros().scale() <= 2 && rewardRub < BigDecimal("10000000000000000")) {
            "Размер вознаграждения должен быть неотрицательной суммой в рублях с точностью до копеек"
        }
    }

    @Transactional
    fun create(agent: CurrentUser, requestId: UUID): CreatedReferral {
        val program = access.agentProgram(agent)
        val seed = ReferralTokens.newSeed()
        val keyHash = ReferralTokens.hash(requestId.toString())
        val token = ReferralTokens.issue(seed, requestId)
        jdbc.sql("""insert into sales_referrals(id, agent_id, request_hash, token_seed, token_hash, program, reward_rub)
                values (:id, :agent, :request, :seed, :token, :program, :reward)
                on conflict(agent_id, request_hash) do nothing""")
            .param("id", UUID.randomUUID()).param("agent", agent.id).param("request", keyHash)
            .param("seed", seed).param("token", ReferralTokens.hash(token)).param("program", program.name)
            .param("reward", rewardRub).update()
        return jdbc.sql("""select id, token_seed, expires_at, reward_rub from sales_referrals
            where agent_id = :agent and request_hash = :request""").param("agent", agent.id).param("request", keyHash)
            .query { rs, _ -> CreatedReferral(rs.getObject("id", UUID::class.java),
                ReferralTokens.issue(rs.getBytes("token_seed"), requestId), rs.getObject("expires_at", OffsetDateTime::class.java),
                rs.getBigDecimal("reward_rub")) }.single()
    }

    @Transactional(readOnly = true)
    fun preview(client: CurrentUser, token: String): ReferralPreview {
        access.client(client)
        val row = invitation(client, token, lock = false)
        return ReferralPreview(row.agentName, row.program, row.expiresAt, row.applicationId)
    }

    @Transactional
    fun accept(client: CurrentUser, token: String): AcceptedReferral {
        access.client(client)
        val row = invitation(client, token, lock = true)
        row.applicationId?.let { return AcceptedReferral(it) }
        val app = drafts.createDraft(client, CreateDraftRequest())
        val saved = jdbc.sql("""update sales_referrals f
            set accepted_by = :client, accepted_at = clock_timestamp(), application_id = :app
            from users agent
            where f.agent_id = agent.id and agent.role = 'SALES_AGENT' and f.id = :id
              and f.application_id is null and f.expires_at > clock_timestamp()""")
            .param("client", client.id).param("app", app.id).param("id", row.id).update()
        if (saved != 1) throw unavailable()
        events.append(app, EventTypes.REFERRAL_ACCEPTED, ActorType.CLIENT, client.id, client.name,
            payload = mapOf("message" to row.agentName))
        return AcceptedReferral(app.id)
    }

    private data class Invitation(
        val id: UUID, val agentName: String, val program: ReferralProgram,
        val expiresAt: OffsetDateTime, val applicationId: UUID?,
    )

    private fun invitation(client: CurrentUser, token: String, lock: Boolean): Invitation {
        if (!ReferralTokens.valid(token)) throw unavailable()
        val locking = if (lock) "for update of f" else ""
        val row = jdbc.sql("""select f.id, u.full_name, f.expires_at, f.application_id, f.program
            from sales_referrals f join users u on u.id = f.agent_id
            where f.token_hash = :hash and
                (f.accepted_by = :client or (f.accepted_by is null and f.expires_at > clock_timestamp() and u.role = 'SALES_AGENT'))
            $locking""")
            .param("hash", ReferralTokens.hash(token)).param("client", client.id)
            .query { rs, _ -> Invitation(rs.getObject("id", UUID::class.java), rs.getString("full_name"),
                ReferralProgram.valueOf(rs.getString("program")), rs.getObject("expires_at", OffsetDateTime::class.java),
                rs.getObject("application_id", UUID::class.java)) }.optional().orElseThrow { unavailable() }
        if (row.applicationId != null) {
            // Отдельное чтение после блокировки также видит черновик, созданный конкурентным принятием.
            val owned = jdbc.sql("""select exists(select 1 from applications where id = :app
                and applicant_id = :client and company_id = :company)""")
                .param("app", row.applicationId).param("client", client.id).param("company", client.requireCompany())
                .query(Boolean::class.java).single()
            if (!owned) throw unavailable()
        }
        return row
    }

    private fun unavailable() = NotFoundException("Приглашение недоступно")
}

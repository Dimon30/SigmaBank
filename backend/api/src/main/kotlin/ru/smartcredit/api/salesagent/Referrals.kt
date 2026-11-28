package ru.smartcredit.api.salesagent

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
import java.time.OffsetDateTime
import java.util.UUID

@Service
class Referrals internal constructor(
    private val jdbc: JdbcClient,
    private val access: ReferralAccess,
    private val drafts: ClientDraftCreation,
    private val events: EventRepository,
    private val issuer: ReferralIssuer,
) {
    @Transactional
    fun create(agent: CurrentUser, requestId: UUID) = issuer.issue(agent, requestId)

    @Transactional(readOnly = true)
    fun publicPreview(token: String): Inviter {
        if (!ReferralTokens.valid(token)) throw unavailable()
        return jdbc.sql("""select f.id, u.full_name from sales_referrals f
            join users u on u.id = f.agent_id
            where f.token_hash = :hash and f.expires_at > clock_timestamp() and u.role = 'SALES_AGENT'""")
            .param("hash", ReferralTokens.hash(token))
            .query { rs, _ -> Inviter(rs.getObject("id", UUID::class.java), rs.getString("full_name")) }
            .optional().orElseThrow { unavailable() }
    }

    @Transactional(readOnly = true)
    fun preview(client: CurrentUser, token: String): ReferralInvitation {
        access.client(client)
        return invitation(client, token, lock = false)
    }

    /** Build the draft only for a first acceptance, after ownership and expiration checks under the referral lock. */
    @Transactional
    fun accept(client: CurrentUser, token: String, prepare: (UUID) -> CreateDraftRequest = { CreateDraftRequest() }): AcceptedReferral {
        access.client(client)
        val row = invitation(client, token, lock = true)
        row.applicationId?.let { return AcceptedReferral(it) }
        val app = drafts.createDraft(client, prepare(row.id))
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

    private fun invitation(client: CurrentUser, token: String, lock: Boolean): ReferralInvitation {
        if (!ReferralTokens.valid(token)) throw unavailable()
        val locking = if (lock) "for update of f" else ""
        val row = jdbc.sql("""select f.id, u.full_name, f.expires_at, f.application_id, f.program
            from sales_referrals f join users u on u.id = f.agent_id
            where f.token_hash = :hash and
                (f.accepted_by = :client or (f.accepted_by is null and f.expires_at > clock_timestamp() and u.role = 'SALES_AGENT'))
            $locking""")
            .param("hash", ReferralTokens.hash(token)).param("client", client.id)
            .query { rs, _ -> ReferralInvitation(rs.getObject("id", UUID::class.java), rs.getString("full_name"),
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

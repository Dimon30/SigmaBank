package ru.smartcredit.api.salesagent

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.auth.CurrentUser
import java.time.OffsetDateTime
import java.util.UUID

@Service
class ReferralPortfolioQuery internal constructor(
    private val jdbc: JdbcClient,
    private val access: ReferralAccess,
    private val tariff: ReferralTariff,
) {
    // Ключи двух персональных ссылок, которые создавал прежний демонстрационный сидер.
    private val legacyExternalExample = ReferralTokens.hash("3ee97a7f-8880-4e2e-903c-31a6ac5a3e4a")
    private val legacyInternalExample = ReferralTokens.hash("17aa7e1c-489d-4277-8ab6-d45b0f4f486a")

    fun list(agent: CurrentUser): ReferralPortfolio {
        val program = access.agentProgram(agent)
        val items = jdbc.sql(
            """select f.id, f.created_at, f.expires_at, f.program, a.status, f.expires_at <= clock_timestamp() as expired,
                      f.reward_rate_percent, f.reward_cap_rub, coalesce(r.amount_rub, f.reward_rub) as reward,
                      r.referral_id is not null as accrued, o.paid_at is not null as order_paid
               from sales_referrals f
               join users u on u.id = f.agent_id
               left join applications a on a.id = f.application_id
               left join sales_referral_rewards r on r.referral_id = f.id
               left join sales_orders o on o.referral_id = f.id
               where f.agent_id = :agent
                 and (o.referral_id is null or f.application_id is not null)
                 and not (u.demo_order is not null and o.referral_id is null and r.referral_id is null
                     and a.submitted_at is null and (
                     (u.login = 'demo-agent' and f.request_hash = :externalExample and f.application_id is null)
                     or (u.login = 'demo-agent-internal' and f.request_hash = :internalExample
                         and (a.status is null or a.status = 'DRAFT'))
                 ))
               order by f.created_at desc, f.id""",
        ).param("agent", agent.id)
            .param("externalExample", legacyExternalExample).param("internalExample", legacyInternalExample)
            .query { rs, _ ->
                val stage = stage(rs.getString("status")?.let(ApplicationStatus::valueOf), rs.getBoolean("expired"))
                val reward = when {
                    rs.getBoolean("accrued") -> RewardStatus.ACCRUED
                    stage in setOf(ReferralStage.EXPIRED, ReferralStage.CLOSED) -> RewardStatus.CANCELLED
                    else -> RewardStatus.PENDING
                }
                ReferralItem(rs.getObject("id", UUID::class.java), rs.getObject("created_at", OffsetDateTime::class.java),
                    rs.getObject("expires_at", OffsetDateTime::class.java), stage, ReferralProgram.valueOf(rs.getString("program")),
                    rs.getBigDecimal("reward"), rs.getBigDecimal("reward_rate_percent"), rs.getBigDecimal("reward_cap_rub"), reward,
                    rs.getBoolean("order_paid"))
            }.list()
        return ReferralPortfolio(program, items, tariff.ratePercent, tariff.capRub)
    }

    private fun stage(status: ApplicationStatus?, expired: Boolean): ReferralStage = when (status) {
        null -> if (expired) ReferralStage.EXPIRED else ReferralStage.INVITED
        ApplicationStatus.DRAFT -> ReferralStage.DRAFT
        ApplicationStatus.SUBMITTED, ApplicationStatus.CHECKING, ApplicationStatus.ENRICHMENT,
        ApplicationStatus.SCORING, ApplicationStatus.MANUAL_REVIEW -> ReferralStage.IN_PROGRESS
        ApplicationStatus.INFO_REQUESTED -> ReferralStage.ACTION_REQUIRED
        ApplicationStatus.APPROVED, ApplicationStatus.COUNTER_OFFER, ApplicationStatus.OFFER_ACCEPTED -> ReferralStage.APPROVED
        ApplicationStatus.SIGNED -> ReferralStage.SIGNED
        ApplicationStatus.ISSUED -> ReferralStage.ISSUED
        ApplicationStatus.CANCELLED, ApplicationStatus.DECLINED, ApplicationStatus.REJECTED -> ReferralStage.CLOSED
    }
}

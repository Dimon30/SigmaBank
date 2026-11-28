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
    fun list(agent: CurrentUser): ReferralPortfolio {
        val program = access.agentProgram(agent)
        val items = jdbc.sql(
            """select f.id, f.created_at, f.expires_at, f.program, a.status, f.expires_at <= clock_timestamp() as expired,
                      f.reward_rate_percent, f.reward_cap_rub, coalesce(r.amount_rub, f.reward_rub) as reward, r.referral_id is not null as accrued
               from sales_referrals f
               left join applications a on a.id = f.application_id
               left join sales_referral_rewards r on r.referral_id = f.id
               where f.agent_id = :agent
               order by f.created_at desc, f.id""",
        ).param("agent", agent.id).query { rs, _ ->
            val stage = stage(rs.getString("status")?.let(ApplicationStatus::valueOf), rs.getBoolean("expired"))
            val reward = when {
                rs.getBoolean("accrued") -> RewardStatus.ACCRUED
                stage in setOf(ReferralStage.EXPIRED, ReferralStage.CLOSED) -> RewardStatus.CANCELLED
                else -> RewardStatus.PENDING
            }
            ReferralItem(rs.getObject("id", UUID::class.java), rs.getObject("created_at", OffsetDateTime::class.java),
                rs.getObject("expires_at", OffsetDateTime::class.java), stage, ReferralProgram.valueOf(rs.getString("program")),
                rs.getBigDecimal("reward"), rs.getBigDecimal("reward_rate_percent"), rs.getBigDecimal("reward_cap_rub"), reward)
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

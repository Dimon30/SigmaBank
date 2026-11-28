package ru.smartcredit.api.referralreward

import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import ru.smartcredit.api.contract.ContractSigned

@Component
class ReferralRewardAccrual(private val jdbc: JdbcClient) {
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    fun onSigned(event: ContractSigned) {
        jdbc.sql(
            """
            insert into sales_referral_rewards(referral_id, application_id, contract_id, amount_rub, accrued_at)
            select r.id, c.application_id, c.id,
                   coalesce(r.reward_rub, least(round(o.amount * r.reward_rate_percent / 100, 2), r.reward_cap_rub)),
                   c.signed_at
            from sales_referrals r join contracts c on c.application_id = r.application_id
            join offers o on o.id = c.offer_id
            where r.application_id = :app and c.signed_at is not null and c.signature_id is not null
            on conflict (referral_id) do nothing
            """,
        ).param("app", event.applicationId).update()
    }
}

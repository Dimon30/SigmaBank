package ru.smartcredit.api.salesagent

import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

enum class ReferralProgram { EXTERNAL, INTERNAL }
enum class ReferralStage { INVITED, EXPIRED, DRAFT, IN_PROGRESS, ACTION_REQUIRED, APPROVED, SIGNED, ISSUED, CLOSED }
enum class RewardStatus { PENDING, ACCRUED, CANCELLED }

data class ReferralItem(
    val id: UUID,
    val createdAt: OffsetDateTime,
    val expiresAt: OffsetDateTime,
    val stage: ReferralStage,
    val program: ReferralProgram,
    val rewardRub: BigDecimal?,
    val rewardRatePercent: BigDecimal?,
    val rewardCapRub: BigDecimal?,
    val rewardStatus: RewardStatus,
    val orderPaid: Boolean,
)
data class ReferralPortfolio(
    val program: ReferralProgram,
    val items: List<ReferralItem>,
    val rewardRatePercent: BigDecimal,
    val rewardCapRub: BigDecimal,
)
data class CreatedReferral(
    val id: UUID,
    val token: String,
    val expiresAt: OffsetDateTime,
    val rewardRub: BigDecimal?,
    val rewardRatePercent: BigDecimal?,
    val rewardCapRub: BigDecimal?,
)
data class ReferralTokenRequest(val token: String)
data class Inviter(val id: UUID, val agentName: String)
data class ReferralInvitation(
    val id: UUID, val agentName: String, val program: ReferralProgram,
    val expiresAt: OffsetDateTime, val applicationId: UUID?,
)
data class AcceptedReferral(val applicationId: UUID)

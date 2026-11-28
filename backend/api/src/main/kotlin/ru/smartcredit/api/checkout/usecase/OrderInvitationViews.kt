package ru.smartcredit.api.checkout.usecase

import ru.smartcredit.api.checkout.PurchaseOrder

import com.fasterxml.jackson.annotation.JsonInclude
import ru.smartcredit.api.salesagent.ReferralProgram
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class AcceptReferralRequest(val token: String, val ownFundsRub: BigDecimal? = null, val termMonths: Int? = null)
data class PublicReferralPreview(val agentName: String, @get:JsonInclude(JsonInclude.Include.NON_NULL) val order: PurchaseOrder? = null)
data class ReferralPreview(val agentName: String, val program: ReferralProgram, val expiresAt: OffsetDateTime, val applicationId: UUID?,
    @get:JsonInclude(JsonInclude.Include.NON_NULL) val order: PurchaseOrder? = null)

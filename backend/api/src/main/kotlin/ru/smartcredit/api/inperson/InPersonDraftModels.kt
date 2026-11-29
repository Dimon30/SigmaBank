package ru.smartcredit.api.inperson

import ru.smartcredit.api.application.CreateDraftRequest
import ru.smartcredit.api.product.Purpose
import ru.smartcredit.api.salesagent.DirectReferralTerms
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class InPersonDraftRequest(
    val inn: String,
    val passportChecked: Boolean,
    val productCode: String,
    val purpose: Purpose,
    val amount: BigDecimal,
    val termMonths: Int,
    val description: String? = null,
    val purchaseOrder: InPersonPurchaseOrder? = null,
)

enum class InPersonDraftStatus { PENDING, ACCEPTED, DECLINED }

data class InPersonDraftView(
    val id: UUID,
    val inn: String,
    val agentName: String,
    val productCode: String,
    val purpose: Purpose,
    val amount: BigDecimal,
    val termMonths: Int,
    val description: String?,
    val createdAt: OffsetDateTime,
    val status: InPersonDraftStatus,
    val purchaseOrder: InPersonPurchaseOrder? = null,
)

data class PossibleApplications(val authorityConfirmed: Boolean, val items: List<InPersonDraftView>)

internal data class InPersonDraftRecord(
    val view: InPersonDraftView,
    val agentId: UUID,
    val terms: DirectReferralTerms,
    val applicationId: UUID?,
    val acceptedBy: UUID?,
) {
    fun applicationTerms(): CreateDraftRequest {
        val order = view.purchaseOrder
        val description = when {
            order == null -> view.description
            view.purpose == Purpose.OTHER -> listOfNotNull(view.description, order.purposeDescription(null)).joinToString("\n")
            else -> order.purposeDescription(view.description)
        }
        return CreateDraftRequest(view.productCode, view.amount, view.termMonths, view.purpose, description)
    }

    fun matches(r: InPersonDraftRequest) = view.inn == r.inn && view.productCode == r.productCode &&
        view.purpose == r.purpose && view.amount.compareTo(r.amount) == 0 &&
        view.termMonths == r.termMonths && view.description == r.description &&
        (view.purchaseOrder?.sameTerms(r.purchaseOrder) ?: (r.purchaseOrder == null))
}

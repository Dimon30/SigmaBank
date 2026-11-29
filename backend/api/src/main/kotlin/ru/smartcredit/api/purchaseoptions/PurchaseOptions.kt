package ru.smartcredit.api.purchaseoptions

import com.fasterxml.jackson.annotation.JsonIgnore
import ru.smartcredit.api.checkout.OrderLine
import ru.smartcredit.api.checkout.AdjustmentRole
import java.math.BigDecimal
import java.util.UUID

enum class PurchaseOptionsMode { CREDIT_OFFER, SELF_FUNDED }

data class SharedPurchase(val applicationId: UUID, val orderNumber: String)

data class PurchaseOption(
    val id: String,
    val title: String,
    val reason: String,
    val items: List<OrderLine>,
    val totalRub: BigDecimal,
    val ownFundsRub: BigDecimal,
    val extraOwnRub: BigDecimal,
    val deferredItems: List<OrderLine> = emptyList(),
)

data class PurchaseItemRule(val adjustmentRole: AdjustmentRole, val requiresSkus: Set<String> = emptySet())

data class PurchaseOptionsView(
    val available: Boolean = false,
    val revision: String? = null,
    val offerAmountRub: BigDecimal? = null,
    val plannedOwnRub: BigDecimal? = null,
    val originalTotalRub: BigDecimal? = null,
    val options: List<PurchaseOption> = emptyList(),
    val selectedId: String? = null,
    val canSelect: Boolean = false,
    val historyAvailable: Boolean = false,
    val advice: String? = null,
    val itemRules: Map<String, PurchaseItemRule> = emptyMap(),
    @get:JsonIgnore val termsRevision: String? = revision,
    val mode: PurchaseOptionsMode = PurchaseOptionsMode.CREDIT_OFFER,
)

data class PurchaseSelectionRequest(val revision: String, val optionId: String)

package ru.smartcredit.api.checkout

import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

internal fun purchaseOrderNumber(number: Long) = "СЗ-" + number.toString().padStart(6, '0')

enum class OrderSource { SHOP, AGENT }
enum class PaymentStatus { AWAITING_PAYMENT, PAID }

enum class AdjustmentRole { PLEDGED, OPTIONAL, FIXED }
data class CatalogItem(val sku: String, val name: String, val unitPriceRub: BigDecimal,
                       val adjustmentRole: AdjustmentRole = AdjustmentRole.FIXED,
                       val requiresSkus: Set<String> = emptySet())
data class StoreCatalog(val merchantName: String, val items: List<CatalogItem>)
data class SelectedSku(val sku: String, val quantity: Int)
data class OrderSelection(val items: List<SelectedSku>)
data class OrderLine(val sku: String, val name: String, val unitPriceRub: BigDecimal, val quantity: Int)
data class PurchaseOrder(
    val id: UUID,
    val number: String,
    val merchantName: String,
    val source: OrderSource,
    val items: List<OrderLine>,
    val totalRub: BigDecimal,
    val expiresAt: OffsetDateTime,
    val paymentStatus: PaymentStatus,
    val hasInvitation: Boolean = true,
    val compositionVersion: Long = 0,
) {
    val paymentReference get() = "Оплата заказа $number"
    val paymentAccount get() = "00000000000000000001"
    val paymentBic get() = "000000000"
    val paymentBank get() = "SigmaBank · учебные реквизиты"
}

data class OrderInvitation(val token: String, val order: PurchaseOrder)
data class ApplicationOrder(val order: PurchaseOrder?, val ownFundsRub: BigDecimal?)

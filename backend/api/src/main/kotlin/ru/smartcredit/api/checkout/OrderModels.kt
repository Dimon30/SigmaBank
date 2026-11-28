package ru.smartcredit.api.checkout

import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

enum class OrderSource { SHOP, AGENT }
enum class PaymentStatus { AWAITING_PAYMENT, PAID }

data class CatalogItem(val sku: String, val name: String, val unitPriceRub: BigDecimal)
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
) {
    val paymentReference get() = "Оплата заказа $number"
    val paymentAccount get() = "00000000000000000001"
    val paymentBic get() = "000000000"
    val paymentBank get() = "SigmaBank · учебные реквизиты"
}

data class OrderInvitation(val token: String, val order: PurchaseOrder)
data class ApplicationOrder(val order: PurchaseOrder?, val ownFundsRub: BigDecimal?)

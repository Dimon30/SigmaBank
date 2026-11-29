package ru.smartcredit.api.checkout

import org.springframework.stereotype.Service
import ru.smartcredit.api.common.ConflictException
import java.math.BigDecimal
import java.util.UUID

@Service
internal class InPersonOrderCheckout(private val orders: OrderRepository) {
    fun catalogSnapshot(submitted: List<OrderLine>, quotedTotal: BigDecimal): List<OrderLine> {
        val serverLines = EquipmentStore.resolve(OrderSelection(submitted.map { SelectedSku(it.sku, it.quantity) }))
        val quoted = submitted.associateBy { it.sku }
        val total = serverLines.sumOf { it.unitPriceRub * it.quantity.toBigDecimal() }
        if (total.compareTo(quotedTotal) != 0 || serverLines.any {
                val line = quoted.getValue(it.sku)
                line.name != it.name || line.unitPriceRub.compareTo(it.unitPriceRub) != 0
            }) {
            throw ConflictException("CATALOG_CHANGED", "Цены или состав каталога изменились. Обновите комплектацию.")
        }
        return serverLines
    }

    fun attach(referral: UUID, merchant: String, items: List<OrderLine>, ownFunds: BigDecimal) {
        orders.save(referral, OrderSource.AGENT, merchant, items)
        orders.recordOwnFunds(referral, ownFunds)
    }
}

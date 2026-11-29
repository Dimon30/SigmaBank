package ru.smartcredit.api.inperson

import ru.smartcredit.api.common.BadRequestException
import java.math.BigDecimal

data class InPersonPurchaseOrder(
    val item: String,
    val price: BigDecimal,
    val ownContribution: BigDecimal,
) {
    internal fun validate(creditAmount: BigDecimal) {
        if (item.isBlank() || item.length > 300)
            throw BadRequestException("BAD_ORDER_ITEM", "Укажите предмет покупки длиной до 300 символов")
        if (price <= BigDecimal.ZERO || !fitsMoney(price))
            throw BadRequestException("BAD_ORDER_PRICE", "Укажите положительную цену с точностью до копейки")
        if (!fitsMoney(ownContribution) || ownContribution < BigDecimal.ZERO || ownContribution >= price)
            throw BadRequestException("BAD_ORDER_CONTRIBUTION", "Собственные средства должны быть от нуля до цены покупки, с точностью до копейки")
        if (creditAmount.compareTo(price - ownContribution) != 0)
            throw BadRequestException("ORDER_AMOUNT_MISMATCH", "Сумма кредита должна равняться цене покупки за вычетом собственных средств")
    }

    internal fun sameTerms(other: InPersonPurchaseOrder?) = other != null && item == other.item &&
        price.compareTo(other.price) == 0 && ownContribution.compareTo(other.ownContribution) == 0

    internal fun purposeDescription(note: String?): String {
        val order = "Покупка — $item. Цена ${price.toPlainString()} ₽, собственные средства ${ownContribution.toPlainString()} ₽."
        return if (note == null) order else "$order\n$note"
    }

    private fun fitsMoney(amount: BigDecimal): Boolean =
        amount.abs() < MONEY_LIMIT && amount.stripTrailingZeros().scale() <= 2

    private companion object {
        val MONEY_LIMIT = BigDecimal.TEN.pow(16)
    }
}

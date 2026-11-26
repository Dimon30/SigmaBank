package ru.smartcredit.api.application.query

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.StoredOffer
import ru.smartcredit.api.common.MoneyFormat
import ru.smartcredit.api.product.Product
import java.math.BigDecimal

internal object ClientOfferChanges {
    fun describe(app: Application, requested: Product?, o: StoredOffer, product: Product): List<String> = buildList {
        if (app.amount != null && o.amount.compareTo(app.amount) != 0) add("Сумма: ${rub(o.amount)} вместо ${rub(app.amount)}")
        if (app.termMonths != null && o.termMonths != app.termMonths) add("Срок: ${o.termMonths} мес. вместо ${app.termMonths}")
        addAll(productChanges(requested, product, o.rate))
    }

    private fun productChanges(requested: Product?, product: Product, rate: BigDecimal): List<String> {
        if (requested == null) return emptyList()
        return buildList {
            if (product.id != requested.id) add("Продукт: ${product.name} вместо ${requested.name}")
            if (rate.compareTo(requested.baseRate) != 0) {
                add("Ставка ${rate.stripTrailingZeros().toPlainString()}% (базовая — ${requested.baseRate.stripTrailingZeros().toPlainString()}%)")
            }
        }
    }

    private fun rub(value: BigDecimal) = MoneyFormat.rub(value)
}

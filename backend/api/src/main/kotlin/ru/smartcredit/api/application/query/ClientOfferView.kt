package ru.smartcredit.api.application.query

import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.StoredOffer
import ru.smartcredit.api.product.Product
import java.math.BigDecimal
import java.math.RoundingMode

internal object ClientOfferView {
    fun create(app: Application, requested: Product?, o: StoredOffer, product: Product): OfferView {
        val total = o.monthlyPayment.multiply(BigDecimal(o.termMonths)).setScale(0, RoundingMode.HALF_UP)
        val changes = ClientOfferChanges.describe(app, requested, o, product)
        return OfferView(o.id, product.code, product.name, o.amount, o.termMonths, o.rate,
            o.monthlyPayment.setScale(0, RoundingMode.HALF_UP), total, total.subtract(o.amount), o.state, o.expiresAt, changes,
            OfferInteractionPolicy.read(app, requested, o, product))
    }
}

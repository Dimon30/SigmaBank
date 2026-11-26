package ru.smartcredit.api.application.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import java.math.BigDecimal
import java.math.RoundingMode

@Service
class ApplicationOfferQuery(private val assessments: CreditDecisionRepository, private val products: ProductRepository) {
    fun offer(app: Application, requested: Product?): OfferView? {
        val o = assessments.latestOffer(app.id)?.takeIf { it.state != "WITHDRAWN" } ?: return null
        val product = products.findById(o.productId) ?: return null
        val total = o.monthlyPayment.multiply(BigDecimal(o.termMonths)).setScale(0, RoundingMode.HALF_UP)
        val changes = ClientOfferChanges.describe(app, requested, o, product)
        return OfferView(o.id, product.code, product.name, o.amount, o.termMonths, o.rate,
            o.monthlyPayment.setScale(0, RoundingMode.HALF_UP), total, total.subtract(o.amount), o.state, o.expiresAt, changes)
    }
}

package ru.smartcredit.api.application.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository

@Service
class ApplicationOfferQuery(private val assessments: CreditDecisionRepository, private val products: ProductRepository) {
    fun offer(app: Application, requested: Product?): OfferView? {
        val o = assessments.latestOffer(app.id)?.takeIf { it.state != "WITHDRAWN" } ?: return null
        val product = products.findById(o.productId) ?: return null
        return ClientOfferView.create(app, requested, o, product)
    }
}

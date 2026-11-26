package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.assessment.CreditDecisionRepository
import ru.smartcredit.api.backoffice.DossierOffer
import ru.smartcredit.api.product.ProductRepository
import java.util.UUID

@Component
class DossierOfferQuery(private val assessments: CreditDecisionRepository, private val products: ProductRepository) {
    fun read(id: UUID): DossierOffer? = assessments.latestOffer(id)?.takeIf { it.state != "WITHDRAWN" }?.let {
        DossierOffer(products.findById(it.productId)?.name ?: "—", it.amount, it.termMonths, it.rate, it.monthlyPayment, it.state, it.expiresAt)
    }
}

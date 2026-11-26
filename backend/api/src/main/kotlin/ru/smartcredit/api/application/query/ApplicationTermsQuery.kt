package ru.smartcredit.api.application.query

import com.fasterxml.jackson.annotation.JsonIgnore
import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.product.Product
import ru.smartcredit.api.product.ProductRepository
import ru.smartcredit.api.product.ProductService
import ru.smartcredit.api.product.PurposeView
import java.math.BigDecimal
import java.math.RoundingMode

data class ApplicationTermsView(
    @get:JsonIgnore val requestedProduct: Product?,
    val product: ProductBrief?,
    val purpose: PurposeView?,
    val requiredDocuments: List<String>,
    val estimate: Estimate?,
)

/** Условия выбранного продукта, документы и предварительный расчёт по базовой ставке. */
@Service
class ApplicationTermsQuery(private val products: ProductRepository, private val estimates: ApplicationEstimateQuery) {
    fun read(app: Application): ApplicationTermsView {
        val product = app.productId?.let(products::findById)
        return ApplicationTermsView(
            requestedProduct = product,
            product = product?.let { ProductBrief(it.code, it.name, it.baseRate, it.repayment) },
            purpose = app.purpose?.let { PurposeView(it, it.title, it.hint) },
            requiredDocuments = if (product != null && app.amount != null) product.documentsNeeded(app.amount) else emptyList(),
            estimate = estimates.read(product, app),
        )
    }
}

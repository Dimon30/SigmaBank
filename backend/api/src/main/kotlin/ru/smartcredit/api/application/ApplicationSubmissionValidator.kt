package ru.smartcredit.api.application

import org.springframework.stereotype.Component
import ru.smartcredit.api.common.FieldProblem
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.product.ProductRepository

/** Загружает продукт и разбирает форму перед проверкой полноты заявки. */
@Component
class ApplicationSubmissionValidator(
    private val products: ProductRepository,
    private val json: Jsonb,
    private val policy: ApplicationSubmissionPolicy,
) {
    fun validate(app: Application): List<FieldProblem> {
        val product = app.productId?.let(products::findById)
        val form = json.tree(app.form)
        return policy.validate(app, product, form)
    }
}

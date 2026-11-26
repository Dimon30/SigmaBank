package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.auth.UserRepository
import ru.smartcredit.api.backoffice.DossierApplication
import ru.smartcredit.api.common.Jsonb
import ru.smartcredit.api.product.ProductRepository

@Service
class DossierApplicationQuery(private val products: ProductRepository, private val users: UserRepository, private val json: Jsonb) {
    fun read(app: Application): DossierApplication {
        val product = app.productId?.let(products::findById)
        val assignee = app.assigneeId?.let(users::findById)
        return DossierApplication(
                app.id, app.number, app.status, app.status.title, product?.code, product?.name, product?.baseRate,
                product?.minAmount, product?.maxAmount, product?.minTermMonths, product?.maxTermMonths, product?.autoDecisionLimit,
                app.amount, app.termMonths, app.purpose?.title, app.purposeDescription, json.tree(app.form), app.bkiConsentAt,
                app.submittedAt, assignee?.fullName, app.assigneeId, app.version,
            )
    }
}

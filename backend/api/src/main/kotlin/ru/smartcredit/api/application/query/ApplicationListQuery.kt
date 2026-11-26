package ru.smartcredit.api.application.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ClientStages
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.product.ProductRepository

/** Краткий список заявок своей компании без загрузки решений, документов и договора. */
@Service
class ApplicationListQuery(private val applications: ApplicationRepository, private val products: ProductRepository) {
    fun list(user: CurrentUser): List<ApplicationSummary> {
        val productNames = products.findActive().associate { it.id to it.name }
        return applications.listByCompany(user.requireCompany()).map {
            ApplicationSummary(it.id, it.number, it.status, it.status.title, ClientStages.of(it.status),
                it.productId?.let(productNames::get), it.amount, it.termMonths, it.createdAt, it.updatedAt)
        }
    }
}

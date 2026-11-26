package ru.smartcredit.api.application.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationAccess
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.document.query.DocumentQueryService
import ru.smartcredit.api.product.Product
import java.util.UUID

data class ApplicationCreditSubject(val application: Application, val product: Product?)
data class ApplicationContext(val details: ApplicationDetails, val terms: ApplicationTermsView,
    val application: Application, val documents: List<DocumentView>) {
    val subject: ApplicationCreditSubject get() = ApplicationCreditSubject(application, terms.requestedProduct)
}

@Component
class ApplicationContextQuery(private val access: ApplicationAccess, private val details: ApplicationDetailsQuery,
    private val terms: ApplicationTermsQuery, private val documents: DocumentQueryService) {
    fun read(user: CurrentUser, id: UUID): ApplicationContext {
        val app = access.load(user, id)
        val terms = terms.read(app)
        return ApplicationContext(details.read(app), terms, app, documents.views(app, user))
    }
}

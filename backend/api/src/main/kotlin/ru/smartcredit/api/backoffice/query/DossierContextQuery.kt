package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.backoffice.DossierContext
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.DossierActions
import ru.smartcredit.api.backoffice.DossierApplication
import ru.smartcredit.api.company.CompanyService
import ru.smartcredit.api.company.CompanyView
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.document.query.DocumentQueryService
import java.util.UUID

/** Проверяет видимость заявки и строит разделы, зависящие от её снимка и текущего сотрудника. */
@Service
class DossierContextQuery(
    private val access: DossierReadAccess,
    private val applicationView: DossierApplicationSectionQuery,
    private val companies: CompanyService,
    private val documents: DocumentQueryService,
) {
    fun read(user: CurrentUser, id: UUID): DossierContext {
        val app = access.load(id)
        return DossierContext(applicationView.read(app, user), companies.view(app.companyId), documents.views(app, user))
    }
}

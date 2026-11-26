package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Service
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.backoffice.DossierActionPolicy
import ru.smartcredit.api.backoffice.DossierActions
import ru.smartcredit.api.backoffice.DossierApplication
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.company.CompanyService
import ru.smartcredit.api.company.CompanyView
import ru.smartcredit.api.document.DocumentView
import ru.smartcredit.api.document.query.DocumentQueryService
import java.util.UUID

data class DossierContext(
    val application: DossierApplication,
    val company: CompanyView,
    val documents: List<DocumentView>,
    val actions: DossierActions,
)

/** Проверяет видимость заявки и строит разделы, зависящие от её снимка и текущего сотрудника. */
@Service
class DossierContextQuery(
    private val applications: ApplicationRepository,
    private val applicationView: DossierApplicationQuery,
    private val companies: CompanyService,
    private val documents: DocumentQueryService,
    private val actions: DossierActionPolicy,
) {
    fun read(user: CurrentUser, id: UUID): DossierContext {
        val app = applications.findById(id)?.takeIf { it.status != ApplicationStatus.DRAFT }
            ?: throw NotFoundException("Заявка не найдена")
        return DossierContext(applicationView.read(app), companies.view(app.companyId),
            documents.views(app, user), actions.actions(app, user))
    }
}

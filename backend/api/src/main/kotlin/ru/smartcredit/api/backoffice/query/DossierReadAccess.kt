package ru.smartcredit.api.backoffice.query

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.common.NotFoundException
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.auth.Role
import ru.smartcredit.api.document.DocumentPermissionRepository
import java.util.UUID

@Component
class DossierReadAccess(private val applications: ApplicationRepository, private val permissions: DocumentPermissionRepository) {
    fun load(user: CurrentUser, id: UUID): Application {
        val app = applications.findById(id)?.takeIf { it.status != ApplicationStatus.DRAFT && it.submittedAt != null }
            ?: throw NotFoundException("Заявка не найдена")
        val allowed = when (user.role) {
            Role.UNDERWRITER -> app.assigneeId == user.id ||
                (app.assigneeId == null && app.status == ApplicationStatus.MANUAL_REVIEW)
            Role.HEAD -> permissions.inHeadPortfolio(app.companyId, user.id)
            Role.CLIENT, Role.SALES_AGENT -> false
        }
        if (!allowed) throw NotFoundException("Заявка не найдена")
        return app
    }

    /** Чтение свободного ручного рассмотрения не означает право принять решение до назначения. */
    fun loadForReview(user: CurrentUser, id: UUID): Application = load(user, id).also { app ->
        if (user.role == Role.UNDERWRITER && app.assigneeId != user.id) {
            throw NotFoundException("Заявка не найдена")
        }
    }
}

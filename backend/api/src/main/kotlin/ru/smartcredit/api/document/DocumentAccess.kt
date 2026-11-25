package ru.smartcredit.api.document

import org.springframework.stereotype.Component
import ru.smartcredit.api.application.Application
import ru.smartcredit.api.application.ApplicationRepository
import ru.smartcredit.api.application.ApplicationStatus
import ru.smartcredit.api.auth.CurrentUser
import ru.smartcredit.api.common.NotFoundException
import java.util.UUID

/** Проверки доступа к заявке в сценариях документов. */
@Component
class DocumentAccess(private val applications: ApplicationRepository) {
    fun loadForClient(user: CurrentUser, applicationId: UUID): Application {
        val app = applications.findById(applicationId) ?: throw NotFoundException("Заявка не найдена")
        if (user.isEmployee || app.companyId != user.companyId) throw NotFoundException("Заявка не найдена")
        return app
    }

    fun loadForDownload(user: CurrentUser, applicationId: UUID): Application {
        val app = applications.findById(applicationId) ?: throw NotFoundException("Документ не найден")
        if (!user.isEmployee && app.companyId != user.companyId) throw NotFoundException("Документ не найден")
        return app
    }

    fun canModify(app: Application): Boolean = when (app.status) {
        ApplicationStatus.DRAFT, ApplicationStatus.INFO_REQUESTED -> true
        else -> false
    }
}

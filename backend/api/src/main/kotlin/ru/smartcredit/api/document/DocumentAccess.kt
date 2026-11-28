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
        return requireClient(user, applications.findById(applicationId))
    }

    fun lockForClient(user: CurrentUser, applicationId: UUID): Application =
        requireClient(user, applications.lockById(applicationId))

    fun lockForUpload(user: CurrentUser, applicationId: UUID): Application = lockForClient(user, applicationId).also {
        if (!DocumentModificationPolicy.allowed(it)) throw ru.smartcredit.api.common.ConflictException(
            "UPLOAD_NOT_ALLOWED", "Документы можно приложить к черновику или в ответ на запрос банка")
    }

    fun lockForDeletion(user: CurrentUser, applicationId: UUID): Application = lockForClient(user, applicationId).also {
        if (!DocumentModificationPolicy.allowed(it)) throw ru.smartcredit.api.common.ConflictException(
            "DELETE_NOT_ALLOWED", "Заявка уже на рассмотрении — документ удалить нельзя")
    }

    private fun requireClient(user: CurrentUser, found: Application?): Application {
        val app = found ?: throw NotFoundException("Заявка не найдена")
        if (user.isEmployee || app.companyId != user.companyId) throw NotFoundException("Заявка не найдена")
        return app
    }

    fun loadForUpload(user: CurrentUser, applicationId: UUID): Application {
        val app = loadForClient(user, applicationId)
        if (!DocumentModificationPolicy.allowed(app)) throw ru.smartcredit.api.common.ConflictException(
            "UPLOAD_NOT_ALLOWED", "Документы можно приложить к черновику или в ответ на запрос банка")
        return app
    }

    fun loadForDownload(user: CurrentUser, applicationId: UUID): Application {
        val app = applications.findById(applicationId) ?: throw NotFoundException("Документ не найден")
        if (user.isEmployee && (app.status == ApplicationStatus.DRAFT || app.submittedAt == null)) throw NotFoundException("Документ не найден")
        if (!user.isEmployee && app.companyId != user.companyId) throw NotFoundException("Документ не найден")
        return app
    }

}

object DocumentModificationPolicy {
    fun allowed(app: Application): Boolean = when (app.status) {
        ApplicationStatus.DRAFT, ApplicationStatus.INFO_REQUESTED -> true
        else -> false
    }
}
